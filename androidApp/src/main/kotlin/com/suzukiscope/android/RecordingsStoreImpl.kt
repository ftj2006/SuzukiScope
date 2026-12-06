package com.suzukiscope.android

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.suzukiscope.ui.Recording
import com.suzukiscope.ui.RecordingsStore
import java.io.File

/**
 * Lists, previews, shares and deletes the files [ExportStore] saved under Documents/SuzukiScope. On Android 10+ they
 * are MediaStore entries the app owns (so no storage permission is needed); before that they are plain files in the
 * app's own documents folder. Sharing copies them to the cache first so one FileProvider covers both.
 */
class RecordingsStoreImpl(private val context: Context) : RecordingsStore {
    private val filesUri: Uri = MediaStore.Files.getContentUri("external")

    override fun list(): List<Recording> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listMediaStore() else listFiles()

    private fun listMediaStore(): List<Recording> {
        val out = ArrayList<Recording>()
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED, MediaStore.Files.FileColumns.RELATIVE_PATH,
        )
        context.contentResolver.query(
            filesUri, projection, "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?", arrayOf("${Environment.DIRECTORY_DOCUMENTS}/SuzukiScope/%"), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val parts = c.getString(4).trimEnd('/').split('/')
                out += Recording(
                    id = ContentUris.withAppendedId(filesUri, c.getLong(0)).toString(),
                    name = c.getString(1),
                    day = parts.lastOrNull().orEmpty(),
                    kind = parts.getOrNull(parts.size - 2).orEmpty(),
                    sizeBytes = c.getLong(2),
                    modifiedMs = c.getLong(3) * 1000,
                )
            }
        }
        return out
    }

    private fun listFiles(): List<Recording> {
        val root = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "SuzukiScope")
        return root.walkTopDown().filter { it.isFile }.map {
            Recording(it.absolutePath, it.name, it.parentFile?.name.orEmpty(), it.parentFile?.parentFile?.name.orEmpty(), it.length(), it.lastModified())
        }.toList()
    }

    override fun preview(id: String): String {
        val text = runCatching {
            val stream = if (id.startsWith("content:")) context.contentResolver.openInputStream(Uri.parse(id)) else File(id).inputStream()
            stream?.bufferedReader()?.use { r -> r.lineSequence().take(15).joinToString("\n") { it.take(160) } }
        }.getOrNull()
        return text.takeUnless { it.isNullOrBlank() } ?: "Couldn't read this file."
    }

    override fun share(ids: List<String>) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val names = list().associateBy { it.id }
        val uris = ids.mapNotNull { id ->
            val name = names[id]?.name ?: return@mapNotNull null
            val copy = File(dir, name)
            runCatching {
                val input = if (id.startsWith("content:")) context.contentResolver.openInputStream(Uri.parse(id)) else File(id).inputStream()
                input?.use { i -> copy.outputStream().use { o -> i.copyTo(o) } }
            }.getOrNull() ?: return@mapNotNull null
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", copy)
        }
        if (uris.isEmpty()) return
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/*"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            putExtra(Intent.EXTRA_SUBJECT, "SuzukiScope recordings")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share recordings").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun delete(ids: List<String>) {
        for (id in ids) runCatching {
            if (id.startsWith("content:")) context.contentResolver.delete(Uri.parse(id), null, null) else File(id).delete()
        }
    }
}
