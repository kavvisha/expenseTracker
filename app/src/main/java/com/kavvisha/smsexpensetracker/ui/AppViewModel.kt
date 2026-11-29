package com.kavvisha.smsexpensetracker.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.kavvisha.smsexpensetracker.BuildConfig
import com.kavvisha.smsexpensetracker.core.BugReport
import com.kavvisha.smsexpensetracker.core.CreatedIssue
import com.kavvisha.smsexpensetracker.core.Diagnostics
import com.kavvisha.smsexpensetracker.core.ISSUES_REPO
import com.kavvisha.smsexpensetracker.core.bugReportBody
import com.kavvisha.smsexpensetracker.core.bugReportTitle
import com.kavvisha.smsexpensetracker.core.bugReportUrl
import com.kavvisha.smsexpensetracker.core.sendToBugRelay
import com.kavvisha.smsexpensetracker.core.db.dataStats
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kavvisha.smsexpensetracker.core.db.ByteSource
import com.kavvisha.smsexpensetracker.core.db.ImportMode
import com.kavvisha.smsexpensetracker.core.db.ImportProgress
import com.kavvisha.smsexpensetracker.core.db.ImportResult
import com.kavvisha.smsexpensetracker.core.db.SqlDb
import com.kavvisha.smsexpensetracker.core.db.StateKeys
import com.kavvisha.smsexpensetracker.core.CategoryGroup
import com.kavvisha.smsexpensetracker.core.db.CategoryNameError
import com.kavvisha.smsexpensetracker.core.db.SeenSender
import com.kavvisha.smsexpensetracker.core.db.addUserCategory
import com.kavvisha.smsexpensetracker.core.db.deleteUserCategory
import com.kavvisha.smsexpensetracker.core.db.rebuildIfRulesChanged
import com.kavvisha.smsexpensetracker.core.db.updateUserCategory
import com.kavvisha.smsexpensetracker.core.db.clearMerchantCategory
import com.kavvisha.smsexpensetracker.core.db.deleteAllData
import com.kavvisha.smsexpensetracker.core.db.deleteSenderChoice
import com.kavvisha.smsexpensetracker.core.db.saveSenderChoice
import com.kavvisha.smsexpensetracker.core.db.scanSenders
import com.kavvisha.smsexpensetracker.core.db.getState
import com.kavvisha.smsexpensetracker.core.db.getWatermark
import com.kavvisha.smsexpensetracker.core.db.importBackup
import com.kavvisha.smsexpensetracker.core.db.loadRules
import com.kavvisha.smsexpensetracker.core.db.rebuildAll
import com.kavvisha.smsexpensetracker.core.db.saveRulesOverride
import com.kavvisha.smsexpensetracker.core.db.setMerchantCategory
import com.kavvisha.smsexpensetracker.core.db.setMonthVerified
import com.kavvisha.smsexpensetracker.core.db.setState
import com.kavvisha.smsexpensetracker.core.formatDateTime
import com.kavvisha.smsexpensetracker.core.formatNumber
import com.kavvisha.smsexpensetracker.core.monthLabel
import com.kavvisha.smsexpensetracker.core.rules.CompiledRules
import com.kavvisha.smsexpensetracker.data.AndroidSqlDb
import com.kavvisha.smsexpensetracker.data.BackupFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class BusyState(
    val title: String,
    val detail: String? = null,
    /** 0..1, or null for indeterminate. */
    val progress: Float? = null,
)

/** A message box; with onConfirm it asks before doing something. */
data class DialogState(
    val title: String,
    val message: String,
    val confirmLabel: String = "OK",
    val dismissLabel: String? = null,
    val destructive: Boolean = false,
    val onConfirm: (() -> Unit)? = null,
)

data class RulesState(val rules: CompiledRules, val overridden: Boolean, val error: String?)

sealed interface Startup {
    data object Loading : Startup
    data class Ready(val db: SqlDb) : Startup
    data class Failed(val message: String) : Startup
}

private fun megabytes(bytes: Long) = String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)

private fun summarise(r: ImportResult, watermarkBefore: Long?): String {
    val lines = mutableListOf(
        "${formatNumber(r.newSms)} new bank SMS added.",
        "${formatNumber(r.bankSms)} bank SMS in the file (${formatNumber(r.scanned)} messages scanned).",
    )
    if (r.skippedOld > 0) lines.add("${formatNumber(r.skippedOld)} older than the last import were skipped.")
    if (r.newSms == 0 && watermarkBefore != null && (r.newestMs ?: 0) <= watermarkBefore) {
        lines.add("Nothing newer than ${formatDateTime(watermarkBefore)} in this file.")
    }
    if (r.rebuild.unverifiedMonths.isNotEmpty()) {
        lines.add("Changed after you verified them (now unverified): ${r.rebuild.unverifiedMonths.joinToString(", ") { monthLabel(it) }}.")
    }
    if (r.warnings.isNotEmpty()) lines.add("${r.warnings.size} XML warning(s); affected text was kept as-is.")
    return lines.joinToString("\n")
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val context get() = getApplication<Application>()

    private val _startup = MutableStateFlow<Startup>(Startup.Loading)
    val startup: StateFlow<Startup> = _startup.asStateFlow()

    private val _rules = MutableStateFlow<RulesState?>(null)
    val rules: StateFlow<RulesState?> = _rules.asStateFlow()

    /** Incremented whenever stored data changes; screens reload on change. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val _busy = MutableStateFlow<BusyState?>(null)
    val busy: StateFlow<BusyState?> = _busy.asStateFlow()

    private val _dialog = MutableStateFlow<DialogState?>(null)
    val dialog: StateFlow<DialogState?> = _dialog.asStateFlow()

    private lateinit var db: SqlDb

    init {
        viewModelScope.launch {
            try {
                val opened = withContext(Dispatchers.IO) { AndroidSqlDb.open(context) }
                val loaded = withContext(Dispatchers.IO) { loadRules(opened) }
                db = opened
                _rules.value = RulesState(loaded.rules, loaded.overridden, loaded.error)
                _startup.value = Startup.Ready(opened)
                // An app update with new built-in rules (categories, keywords) re-derives stored transactions once.
                _busy.value = BusyState("Updating transactions for the new rules…")
                try {
                    if (withContext(Dispatchers.IO) { rebuildIfRulesChanged(opened, loaded) }) bump()
                } finally {
                    _busy.value = null
                }
            } catch (e: Exception) {
                _startup.value = Startup.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private val currentRules: CompiledRules get() = _rules.value!!.rules

    fun bump() {
        _version.value++
    }

    fun showDialog(state: DialogState) {
        _dialog.value = state
    }

    fun dismissDialog() {
        _dialog.value = null
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    /** Runs a read on the IO thread. */
    suspend fun <T> read(block: (SqlDb) -> T): T = io { block(db) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // -----------------------------------------------------------------------
    // Import / refresh
    // -----------------------------------------------------------------------

    private suspend fun runImport(source: ByteSource, mode: ImportMode) {
        val watermarkBefore = io { getWatermark(db) }
        _busy.value = BusyState("Reading ${source.name}", progress = 0f)
        try {
            val result = io {
                importBackup(db, currentRules, source, mode, onProgress = { p ->
                    _busy.value = if (p.phase == ImportProgress.Phase.REBUILDING) {
                        BusyState("Rebuilding transactions…", "${formatNumber(p.bankSms)} bank SMS")
                    } else {
                        val total = p.totalBytes
                        BusyState(
                            title = "Reading ${source.name}",
                            detail = (if (total != null) "${megabytes(p.bytesRead)} of ${megabytes(total)} · " else "") +
                                "${formatNumber(p.scanned)} messages",
                            progress = total?.let { (p.bytesRead.toFloat() / it).coerceIn(0f, 1f) },
                        )
                    }
                })
            }
            if (mode == ImportMode.FOLDER) io { setState(db, StateKeys.LAST_REFRESH_AT, System.currentTimeMillis().toString()) }
            _busy.value = null
            bump()
            showDialog(DialogState("Import finished", summarise(result, watermarkBefore)))
        } catch (e: Exception) {
            _busy.value = null
            bump()
            showDialog(DialogState("Import failed", e.message ?: e.javaClass.simpleName))
        }
    }

    fun importUri(uri: Uri, mode: ImportMode) = launch {
        runImport(BackupFiles.byteSource(context, uri), mode)
    }

    /** Saves the picked folder; with refreshAfter it also reads the newest backup there. */
    fun chooseFolder(treeUri: Uri, refreshAfter: Boolean) = launch {
        try {
            val previous = io { getState(db, StateKeys.FOLDER_URI) }
            val folder = io { BackupFiles.persistFolder(context, treeUri) }
            io {
                setState(db, StateKeys.FOLDER_URI, folder.uri)
                setState(db, StateKeys.FOLDER_NAME, folder.name)
            }
            if (previous != null && previous != folder.uri) io { BackupFiles.releaseFolder(context, previous) }
            bump()
            if (refreshAfter) refreshFromFolderNow()
        } catch (e: Exception) {
            showDialog(DialogState("Cannot use this folder", e.message ?: e.javaClass.simpleName))
        }
    }

    /** True when a folder is set and the refresh started; false when the UI should pick one first. */
    suspend fun hasFolder(): Boolean = io { getState(db, StateKeys.FOLDER_URI) } != null

    fun refreshFromFolder() = launch { refreshFromFolderNow() }

    private suspend fun refreshFromFolderNow() {
        val uri = io { getState(db, StateKeys.FOLDER_URI) } ?: return
        val newest = try {
            io { BackupFiles.newestBackupInFolder(context, uri) }
        } catch (e: Exception) {
            showDialog(
                DialogState(
                    "Cannot read the backup folder",
                    "${e.message ?: e.javaClass.simpleName}\n\nChoose the folder again in Settings (Android may have revoked access).",
                ),
            )
            return
        }
        if (newest == null) {
            showDialog(DialogState("No backup found", "The backup folder has no .xml files yet."))
            return
        }
        runImport(BackupFiles.byteSource(context, newest.uri, newest.name, newest.size), ImportMode.FOLDER)
    }

    fun forgetFolder() = launch {
        val uri = io { getState(db, StateKeys.FOLDER_URI) }
        io {
            setState(db, StateKeys.FOLDER_URI, null)
            setState(db, StateKeys.FOLDER_NAME, null)
        }
        if (uri != null) io { BackupFiles.releaseFolder(context, uri) }
        bump()
    }

    // -----------------------------------------------------------------------
    // Rules
    // -----------------------------------------------------------------------

    private suspend fun reloadRules(): CompiledRules {
        val loaded = io { loadRules(db) }
        _rules.value = RulesState(loaded.rules, loaded.overridden, loaded.error)
        return loaded.rules
    }

    private suspend fun rebuildWith(rules: CompiledRules) {
        _busy.value = BusyState("Rebuilding transactions…")
        try {
            val summary = io { rebuildAll(db, rules) }
            _busy.value = null
            bump()
            val unverified = if (summary.unverifiedMonths.isNotEmpty()) {
                "\n${summary.unverifiedMonths.size} verified month(s) changed and were un-verified."
            } else {
                ""
            }
            showDialog(
                DialogState("Rebuilt", "${formatNumber(summary.txnCount)} messages processed, ${summary.gapCount} balance gap(s).$unverified"),
            )
        } catch (e: Exception) {
            _busy.value = null
            showDialog(DialogState("Rebuild failed", e.message ?: e.javaClass.simpleName))
        }
    }

    fun rebuildNow() = launch { rebuildWith(currentRules) }

    fun loadRulesFile(uri: Uri) = launch {
        try {
            val text = io { BackupFiles.readText(context, uri) }
            io { saveRulesOverride(db, text) }
        } catch (e: Exception) {
            showDialog(DialogState("Rules not loaded", "${e.message ?: e.javaClass.simpleName}\n\nThe previous rules are still active."))
            return@launch
        }
        rebuildWith(reloadRules())
    }

    fun resetRules() = launch {
        io { saveRulesOverride(db, null) }
        rebuildWith(reloadRules())
    }

    // -----------------------------------------------------------------------
    // SMS senders
    // -----------------------------------------------------------------------

    /** Reloads the rules with the new sender choices and re-derives every month (no summary dialog). */
    private suspend fun applySenderChange() {
        _busy.value = BusyState("Updating transactions…")
        try {
            val rules = reloadRules()
            io { rebuildAll(db, rules) }
        } catch (e: Exception) {
            showDialog(DialogState("Could not update", e.message ?: e.javaClass.simpleName))
        } finally {
            _busy.value = null
        }
        bump()
    }

    /** Turns a sender on or off, or adds one for a bank. */
    fun setSender(address: String, bankId: String?, enabled: Boolean) = launch {
        io { saveSenderChoice(db, address, bankId, enabled) }
        applySenderChange()
    }

    /** Back to the default: a built-in sender is on again, an added one is no longer read. */
    fun forgetSender(address: String) = launch {
        io { deleteSenderChoice(db, address) }
        applySenderChange()
    }

    class SenderScan(val fileName: String, val source: ByteSource, val senders: List<SeenSender>)

    private suspend fun scan(source: ByteSource): SenderScan? {
        _busy.value = BusyState("Finding senders in ${source.name}", progress = 0f)
        return try {
            val senders = io {
                scanSenders(source) { bytes ->
                    val total = source.size
                    _busy.value = BusyState(
                        "Finding senders in ${source.name}",
                        if (total != null) "${megabytes(bytes)} of ${megabytes(total)}" else megabytes(bytes),
                        total?.let { (bytes.toFloat() / it).coerceIn(0f, 1f) },
                    )
                }
            }
            SenderScan(source.name, source, senders)
        } catch (e: Exception) {
            showDialog(DialogState("Could not read the backup", e.message ?: e.javaClass.simpleName))
            null
        } finally {
            _busy.value = null
        }
    }

    /** Lists the senders in a backup file. Read in memory only; nothing is stored. */
    suspend fun scanFile(uri: Uri): SenderScan? = scan(BackupFiles.byteSource(context, uri))

    /** Same, for the newest backup in the chosen folder. */
    suspend fun scanFolder(): SenderScan? {
        val folder = io { getState(db, StateKeys.FOLDER_URI) } ?: return null
        val newest = try {
            io { BackupFiles.newestBackupInFolder(context, folder) }
        } catch (e: Exception) {
            showDialog(DialogState("Cannot read the backup folder", e.message ?: e.javaClass.simpleName))
            return null
        }
        if (newest == null) {
            showDialog(DialogState("No backup found", "The backup folder has no .xml files yet."))
            return null
        }
        return scan(BackupFiles.byteSource(context, newest.uri, newest.name, newest.size))
    }

    /** Reads every message of a scanned backup again, so senders added since are picked up. */
    fun importScanned(scan: SenderScan) = launch { runImport(scan.source, ImportMode.FULL) }

    // -----------------------------------------------------------------------
    // About / bug reports
    // -----------------------------------------------------------------------

    val appVersion: String by lazy {
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            "${info.versionName} (${info.longVersionCode})"
        } catch (_: Exception) {
            "unknown"
        }
    }

    /** App and phone details for a bug report. Counts only: no SMS text, amounts or vendors. */
    suspend fun diagnostics(): Diagnostics {
        val stats = io { dataStats(db) }
        return Diagnostics(
            appVersion = appVersion,
            androidVersion = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
            bankSmsStored = stats.sms,
            months = stats.months,
            customRules = _rules.value?.overridden == true,
        )
    }

    /** Repository that receives bug reports: the build setting, else the default. */
    val issuesRepo: String = BuildConfig.GITHUB_ISSUES_REPO.ifBlank { ISSUES_REPO }

    /** True when this build knows the bug relay, so reports are sent from the app. */
    val canSendIssues: Boolean = BuildConfig.BUG_RELAY_URL.isNotBlank() && BuildConfig.BUG_RELAY_KEY.isNotBlank()

    /** Sends the report to the bug relay, which creates the GitHub issue. Throws IssueSendError with a readable message. */
    suspend fun sendBugReport(report: BugReport): CreatedIssue = io {
        sendToBugRelay(BuildConfig.BUG_RELAY_URL, BuildConfig.BUG_RELAY_KEY, bugReportTitle(report), bugReportBody(report))
    }

    /** Opens GitHub's new-issue page with the report filled in; the reporter submits it in the browser. */
    fun openBugReport(report: BugReport) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(bugReportUrl(report, issuesRepo))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            showDialog(DialogState("No browser found", "Install or enable a web browser to send the report to GitHub."))
        }
    }

    // -----------------------------------------------------------------------
    // Months, categories, housekeeping
    // -----------------------------------------------------------------------

    fun setVerified(month: String, verified: Boolean) = launch {
        io { setMonthVerified(db, month, verified) }
        bump()
    }

    fun setCategory(merchantKey: String, category: String, onDone: () -> Unit = {}) = launch {
        io { setMerchantCategory(db, merchantKey, category) }
        onDone()
        bump()
    }

    /**
     * Saves vendor → category for every month and future imports, and updates
     * the stored transactions so totals recalculate. Returns how many changed.
     */
    suspend fun assignCategory(merchantKey: String, category: String): Int {
        val changed = io { setMerchantCategory(db, merchantKey, category) }
        bump()
        return changed
    }

    /**
     * Adds a category (id == null) or renames / regroups one of the user's own.
     * Returns its id, or a failure whose message explains a bad name.
     */
    suspend fun saveCategory(id: String?, name: String, group: CategoryGroup): Result<String> = try {
        val saved = io {
            if (id == null) {
                addUserCategory(db, currentRules, name, group)
            } else {
                updateUserCategory(db, currentRules, id, name, group)
                id
            }
        }
        reloadRules()
        bump()
        Result.success(saved)
    } catch (e: CategoryNameError) {
        Result.failure(e)
    }

    /** Deletes one of the user's categories; its vendors go back to automatic categories. */
    fun deleteCategory(id: String) = launch {
        _busy.value = BusyState("Updating categories…")
        try {
            io { deleteUserCategory(db, id) }
            val rules = reloadRules()
            io { rebuildAll(db, rules) }
        } finally {
            _busy.value = null
        }
        bump()
    }

    /** Removes a correction and recomputes categories from the rules. */
    fun resetCategory(merchantKey: String) = launch {
        _busy.value = BusyState("Recalculating categories…")
        try {
            io { clearMerchantCategory(db, merchantKey, currentRules) }
        } finally {
            _busy.value = null
        }
        bump()
    }

    fun deleteEverything() = launch {
        io { deleteAllData(db, keepSettings = true) }
        bump()
    }
}
