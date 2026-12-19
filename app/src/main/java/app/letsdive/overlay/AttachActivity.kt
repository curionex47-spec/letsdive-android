package app.letsdive.overlay

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import app.letsdive.domain.AttachmentRef

/**
 * Transparent trampoline so the overlay composer can attach ANY file
 * type via the system picker (services cannot receive activity
 * results). Picks, takes persistable read permission, hands the refs
 * back through [onPicked], and finishes. No UI of its own.
 */
class AttachActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
            )
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_PICK)
    }

    @Deprecated("Trampoline activity; result handled here")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_PICK && resultCode == RESULT_OK && data != null) {
            val uris = mutableListOf<Uri>()
            data.data?.let { uris += it }
            data.clipData?.let { clip ->
                for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { uris += it }
            }
            val refs = uris.map { uri ->
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                var name = uri.lastPathSegment ?: "attachment"
                var size: Long? = null
                runCatching {
                    contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null, null, null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                                size = cursor.getLong(sizeIdx)
                            }
                        }
                    }
                }
                AttachmentRef(
                    uri = uri.toString(),
                    displayName = name,
                    mimeType = runCatching { contentResolver.getType(uri) }.getOrNull(),
                    sizeBytes = size,
                )
            }
            onPicked?.invoke(refs)
        }
        finish()
    }

    companion object {
        private const val REQUEST_PICK = 7101

        /** Set by FloatingAssistantService before launching. */
        @Volatile
        var onPicked: ((List<AttachmentRef>) -> Unit)? = null
    }
}
