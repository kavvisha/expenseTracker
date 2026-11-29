package com.kavvisha.smsexpensetracker.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.kavvisha.smsexpensetracker.core.db.ByteSource
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Storage Access Framework access: one-off files from the system picker and
 * a persisted backup folder for Refresh. Files are streamed straight from the
 * provider; no copy of the SMS is left behind.
 */
object BackupFiles {

    /** Human name for a file/content URI, e.g. 'sms-20261027150000.xml'. */
    fun displayName(uri: Uri): String {
        val last = (uri.lastPathSegment ?: uri.toString()).trimEnd('/')
        // SAF document ids look like 'primary:Backups/SMS/sms-2026.xml'.
        return last.split('/', ':').lastOrNull { it.isNotEmpty() } ?: last
    }

    /** A picked document as an import source, with its real name and size when the provider knows them. */
    fun byteSource(context: Context, uri: Uri, knownName: String? = null, knownSize: Long? = null): ByteSource {
        var name = knownName
        var size = knownSize
        if (name == null || size == null) {
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { c ->
                        if (c.moveToFirst()) {
                            if (name == null) name = c.getString(0)
                            if (size == null && !c.isNull(1)) size = c.getLong(1)
                        }
                    }
            } catch (_: Exception) {
                // Name and size are only cosmetic.
            }
        }
        val finalName = name ?: displayName(uri)
        val finalSize = size?.takeIf { it > 0 }
        return object : ByteSource {
            override val name = finalName
            override val size = finalSize
            override fun open(): InputStream =
                context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException("Cannot open $finalName")
        }
    }

    fun readText(context: Context, uri: Uri): String =
        (context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException("Cannot open the file"))
            .use { it.readBytes().toString(Charsets.UTF_8) }

    data class PickedFolder(val uri: String, val name: String)

    /** Keeps read access to the folder across restarts, so Refresh keeps working. */
    fun persistFolder(context: Context, treeUri: Uri): PickedFolder {
        context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val name = docId.split('/', ':').lastOrNull { it.isNotEmpty() } ?: docId
        return PickedFolder(treeUri.toString(), name)
    }

    fun releaseFolder(context: Context, treeUri: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            // Already gone.
        }
    }

    data class BackupFileInfo(val uri: Uri, val name: String, val size: Long?, val modifiedMs: Long?)

    /** Newest SMS backup in the folder ('sms-*.xml' preferred, else any .xml that is not a call log). */
    fun newestBackupInFolder(context: Context, folderUri: String): BackupFileInfo? {
        val tree = Uri.parse(folderUri)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val xml = mutableListOf<BackupFileInfo>()
        val cursor = context.contentResolver.query(children, columns, null, null, null)
            ?: throw FileNotFoundException("The backup folder is not available")
        cursor.use { c ->
            while (c.moveToNext()) {
                if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) continue
                val name = c.getString(1) ?: continue
                if (!name.endsWith(".xml", ignoreCase = true)) continue
                xml.add(
                    BackupFileInfo(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)),
                        name = name,
                        size = if (c.isNull(4)) null else c.getLong(4),
                        modifiedMs = if (c.isNull(3)) null else c.getLong(3),
                    ),
                )
            }
        }
        val sms = xml.filter { it.name.startsWith("sms", ignoreCase = true) }
        val pool = sms.ifEmpty { xml.filterNot { it.name.startsWith("calls", ignoreCase = true) } }
        return pool.sortedWith(compareByDescending<BackupFileInfo> { it.modifiedMs ?: 0L }.thenByDescending { it.name }).firstOrNull()
    }
}
