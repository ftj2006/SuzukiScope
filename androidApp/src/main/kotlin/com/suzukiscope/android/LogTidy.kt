package com.suzukiscope.android

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.suzukiscope.core.session.exportFolder
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * One-off jobs on the files saved under Documents/SuzukiScope: moving files saved by older versions into today's
 * `<car>/<Logs|Debug>/<date>` layout, and reading raw logs back. Only files this app saved can be reached.
 */
object LogTidy {
    /** A saved file: its id (a content URI or a path) and name. */
    data class SavedFile(val id: String, val name: String)

    /**
     * Gives every file today's name ([com.suzukiscope.core.session.modernFileName]: no "pj-" prefix, the main car's tag
     * on untagged names) and moves it where [exportFolder] says; returns how many changed. Nothing is copied or deleted.
     */
    fun sortIntoCarFolders(context: Context, mainCar: String?): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) sortMediaStore(context, mainCar) else sortFiles(context, mainCar)

    private fun day(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    private fun sortMediaStore(context: Context, mainCar: String?): Int {
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.RELATIVE_PATH, MediaStore.Files.FileColumns.DATE_MODIFIED,
        )
        var moved = 0
        context.contentResolver.query(
            uri, projection, "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?", arrayOf("${Environment.DIRECTORY_DOCUMENTS}/SuzukiScope/%"), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val oldName = c.getString(1) ?: continue
                val name = com.suzukiscope.core.session.modernFileName(oldName, mainCar)
                val target = "${Environment.DIRECTORY_DOCUMENTS}/${exportFolder(name, day(c.getLong(3) * 1000), mainCar)}/"
                if (c.getString(2) == target && name == oldName) continue
                // Files from before a reinstall belong to the old install and can't be moved without asking; they stay.
                val updated = runCatching {
                    context.contentResolver.update(
                        ContentUris.withAppendedId(uri, c.getLong(0)),
                        ContentValues().apply {
                            put(MediaStore.Files.FileColumns.RELATIVE_PATH, target)
                            put(MediaStore.Files.FileColumns.DISPLAY_NAME, name)
                        },
                        null, null,
                    )
                }.getOrDefault(0)
                if (updated > 0) moved++
            }
        }
        return moved
    }

    private fun sortFiles(context: Context, mainCar: String?): Int {
        val docs = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: return 0
        val root = File(docs, "SuzukiScope")
        var moved = 0
        root.walkTopDown().filter { it.isFile }.toList().forEach { file ->
            val name = com.suzukiscope.core.session.modernFileName(file.name, mainCar)
            val target = File(docs, exportFolder(name, day(file.lastModified()), mainCar)).resolve(name)
            if (target.absolutePath == file.absolutePath || target.exists()) return@forEach
            target.parentFile?.mkdirs()
            if (file.renameTo(target)) moved++
        }
        // Folders the move left empty.
        root.walkBottomUp().filter { it.isDirectory && it != root && it.list()?.isEmpty() == true }.forEach { it.delete() }
        return moved
    }

    /** Every raw-reply log this app saved, oldest first. */
    fun rawLogs(context: Context): List<SavedFile> =
        RecordingsStoreImpl(context).list().filter { com.suzukiscope.core.drive.LegacyLogs.isRawLog(it.name) }
            .map { SavedFile(it.id, it.name) }.sortedBy { Regex("\\d{8}-\\d{6}|\\d{13}").find(it.name)?.value.orEmpty() }

    fun readLines(context: Context, file: SavedFile): List<String> = runCatching {
        val stream = if (file.id.startsWith("content:")) context.contentResolver.openInputStream(android.net.Uri.parse(file.id)) else File(file.id).inputStream()
        stream?.bufferedReader()?.use { it.readLines() }
    }.getOrNull().orEmpty()
}
