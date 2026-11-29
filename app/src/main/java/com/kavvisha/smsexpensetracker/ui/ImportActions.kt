package com.kavvisha.smsexpensetracker.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.kavvisha.smsexpensetracker.core.db.ImportMode
import kotlinx.coroutines.launch

/** Import / refresh flows shared by the month list and settings screens (system pickers + view model). */
class ImportActions(
    val importFile: (ImportMode) -> Unit,
    val chooseFolder: () -> Unit,
    val refreshFromFolder: () -> Unit,
    val loadRulesFile: () -> Unit,
)

@Composable
fun rememberImportActions(vm: AppViewModel): ImportActions {
    var pendingMode by rememberSaveable { mutableStateOf(ImportMode.FILE) }
    var refreshAfterPick by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Many file managers label .xml as octet-stream, so accept any type.
    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importUri(uri, pendingMode)
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.chooseFolder(uri, refreshAfterPick)
    }
    val rulesLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadRulesFile(uri)
    }

    return remember(vm) {
        ImportActions(
            importFile = { mode ->
                pendingMode = mode
                fileLauncher.launch(arrayOf("*/*"))
            },
            chooseFolder = {
                refreshAfterPick = false
                folderLauncher.launch(null)
            },
            refreshFromFolder = {
                scope.launch {
                    if (vm.hasFolder()) {
                        vm.refreshFromFolder()
                    } else {
                        refreshAfterPick = true
                        folderLauncher.launch(null)
                    }
                }
            },
            loadRulesFile = { rulesLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
        )
    }
}
