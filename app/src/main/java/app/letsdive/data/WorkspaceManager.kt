package app.letsdive.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.provider.DocumentsContract
import app.letsdive.core.memory.WorkspaceLayout

/**
 * LETSDIVE_HOME via Storage Access Framework (spec §7.2/§7.3). The owner
 * picks a folder; we persist the URI permission and create the structure
 * inside it. No broad storage permission, no pretending app-private files
 * are in the public folder. Revoked/moved access is reported, not hidden.
 * Uses DocumentsContract directly — no new dependency.
 */
object WorkspaceManager {

    data class Status(
        val uri: String?,
        val accessible: Boolean,
        val detail: String,
    )

    fun persistPermission(context: Context, treeUri: Uri) {
        context.contentResolver.takePersistableUriPermission(
            treeUri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    }

    fun status(context: Context, uriString: String?): Status {
        if (uriString.isNullOrBlank()) {
            return Status(null, false, "No LETSDIVE_HOME folder chosen yet.")
        }
        val uri = uriString.toUri()
        val persisted = context.contentResolver.persistedUriPermissions
            .any { it.uri == uri && it.isReadPermission && it.isWritePermission }
        if (!persisted) {
            return Status(
                uriString, false,
                "Folder access was revoked or moved. Pick the folder again to restore it.",
            )
        }
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?: return Status(uriString, false, "Saved folder reference is unreadable.")
        val exists = runCatching {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(uri, rootId)
            context.contentResolver.query(
                docUri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null, null, null,
            )?.use { it.moveToFirst() } ?: false
        }.getOrDefault(false)
        return if (exists) {
            Status(uriString, true, "LETSDIVE_HOME connected (read/write).")
        } else {
            Status(uriString, false, "Folder not reachable — it may have been moved or deleted.")
        }
    }

    private fun childId(
        context: Context, treeUri: Uri, parentId: String, name: String,
    ): String? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        return runCatching {
            context.contentResolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                ),
                null, null, null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    if (cursor.getString(1) == name) return@use cursor.getString(0)
                }
                null
            }
        }.getOrNull()
    }

    private fun ensureDir(
        context: Context, treeUri: Uri, parentId: String, name: String,
    ): String? {
        childId(context, treeUri, parentId, name)?.let { return it }
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentId)
        val created = runCatching {
            DocumentsContract.createDocument(
                context.contentResolver, parentUri,
                DocumentsContract.Document.MIME_TYPE_DIR, name,
            )
        }.getOrNull() ?: return null
        return runCatching { DocumentsContract.getDocumentId(created) }.getOrNull()
    }

    private fun ensurePath(
        context: Context, treeUri: Uri, rootId: String, path: String,
    ): String? {
        var current = rootId
        for (part in path.split('/').filter { it.isNotBlank() }) {
            current = ensureDir(context, treeUri, current, part) ?: return null
        }
        return current
    }

    /**
     * Creates the full §7.2 folder structure + seed files (only when
     * absent). Returns a human summary; partial failures are named.
     */
    fun createStructure(context: Context, uriString: String): String {
        val uri = uriString.toUri()
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?: return "Could not read the chosen folder."
        var created = 0
        val failed = mutableListOf<String>()
        for (folder in WorkspaceLayout.folders) {
            if (ensurePath(context, uri, rootId, folder) != null) created++
            else failed += folder
        }
        for ((path, content) in WorkspaceLayout.seedFiles) {
            val dir = path.substringBeforeLast('/', "")
            val name = path.substringAfterLast('/')
            val parentId = if (dir.isEmpty()) rootId else ensurePath(context, uri, rootId, dir)
            if (parentId == null) {
                failed += path
                continue
            }
            if (childId(context, uri, parentId, name) != null) continue // never overwrite
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(uri, parentId)
            val fileUri = runCatching {
                DocumentsContract.createDocument(
                    context.contentResolver, parentUri, "text/markdown", name,
                )
            }.getOrNull()
            if (fileUri == null) {
                failed += path
            } else {
                runCatching {
                    context.contentResolver.openOutputStream(fileUri)?.use {
                        it.write(content.toByteArray(Charsets.UTF_8))
                    }
                }
            }
        }
        return if (failed.isEmpty()) {
            "LETSDIVE_HOME ready: $created folders verified/created, seed files present."
        } else {
            "Created $created folders; could not create: ${failed.joinToString(", ")}. " +
                "Check folder write access and retry."
        }
    }

    /** Writes a backup zip into 10_BACKUPS inside LETSDIVE_HOME. */
    fun writeBackup(context: Context, uriString: String, bytes: ByteArray, fileName: String): String {
        val uri = uriString.toUri()
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?: return "Could not read the chosen folder."
        val backupsId = ensurePath(context, uri, rootId, "10_BACKUPS")
            ?: return "Could not create 10_BACKUPS in LETSDIVE_HOME."
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(uri, backupsId)
        val fileUri = runCatching {
            DocumentsContract.createDocument(
                context.contentResolver, parentUri, "application/zip", fileName,
            )
        }.getOrNull() ?: return "Could not create backup file in LETSDIVE_HOME."
        val ok = runCatching {
            context.contentResolver.openOutputStream(fileUri)?.use { it.write(bytes) }
            true
        }.getOrDefault(false)
        return if (ok) "Backup written to LETSDIVE_HOME/10_BACKUPS/$fileName"
        else "Backup write failed — check folder access."
    }

    /**
     * Writes/overwrites a text file at a relative path inside LETSDIVE_HOME
     * (Phase 7 project artefacts: projects/<slug>/…). Creates folders.
     * Returns a human-readable destination or failure; never pretends.
     */
    fun writeTextFile(
        context: Context, uriString: String, relativePath: String, content: String,
    ): String {
        val uri = uriString.toUri()
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
            ?: return "LETSDIVE_HOME unreadable; file not written to workspace."
        val dir = relativePath.substringBeforeLast('/', "")
        val name = relativePath.substringAfterLast('/')
        val parentId = if (dir.isEmpty()) rootId else ensurePath(context, uri, rootId, dir)
            ?: return "Could not create $dir in LETSDIVE_HOME."
        val existingId = childId(context, uri, parentId, name)
        val fileUri = if (existingId != null) {
            DocumentsContract.buildDocumentUriUsingTree(uri, existingId)
        } else {
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(uri, parentId)
            runCatching {
                DocumentsContract.createDocument(
                    context.contentResolver, parentUri, "text/markdown", name,
                )
            }.getOrNull() ?: return "Could not create $relativePath in LETSDIVE_HOME."
        }
        val ok = runCatching {
            context.contentResolver.openOutputStream(fileUri, "wt")?.use {
                it.write(content.toByteArray(Charsets.UTF_8))
            } ?: error("no stream")
            true
        }.getOrDefault(false)
        return if (ok) "LETSDIVE_HOME/$relativePath"
        else "Write to LETSDIVE_HOME/$relativePath failed — check folder access."
    }
}
