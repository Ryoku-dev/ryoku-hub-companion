package dev.ryoku.hub.link

import dev.ryoku.hub.tr
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream

internal typealias Progress = (Long, Long) -> Unit

internal fun transfer(
    input: InputStream,
    output: OutputStream,
    size: Long,
    checkActive: () -> Unit,
    progress: Progress
) {
    val buffer = ByteArray(64 * 1024)
    var sent = 0L
    var reportAt = 0L
    progress(0, size)
    while (true) {
        checkActive()
        val n = input.read(buffer)
        if (n < 0) break
        sent += n
        checkSize(sent)
        if (size >= 0 && sent > size) throw LinkException(tr("The file changed during transfer."))
        output.write(buffer, 0, n)
        val now = System.nanoTime()
        if (now >= reportAt && sent != size) {
            progress(sent, size)
            reportAt = now + 80_000_000L
        }
    }
    if (size >= 0 && sent != size) throw LinkException(tr("Incomplete transfer. Please send the file again."))
    checkActive()
    progress(sent, if (size < 0) sent else size)
}

private fun Uri.requireContent() {
    if (scheme != ContentResolver.SCHEME_CONTENT || authority.isNullOrEmpty()) {
        throw LinkException(tr("Choose a file from the system picker."))
    }
}

data class UploadInfo(val name: String, val size: Long) {
    internal fun validate(expected: UploadInfo?) {
        if (size >= 0) checkSize(size)
        if (expected != null && this != expected) throw LinkException(tr("The file changed. Choose it again to review it."))
    }
}

internal fun ContentResolver.uploadInfo(uri: Uri): UploadInfo {
    uri.requireContent()
    var name = "Shared file"
    var size = -1L
    val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    query(uri, columns, null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val n = cursor.getColumnIndex(columns[0])
            val s = cursor.getColumnIndex(columns[1])
            if (n >= 0 && !cursor.isNull(n)) name = safeName(cursor.getString(n))
            if (s >= 0 && !cursor.isNull(s)) size = cursor.getLong(s).coerceAtLeast(-1)
        }
    }
    return UploadInfo(name,size)
}

internal suspend fun Bridge.upload(resolver: ContentResolver, uri: Uri, progress: Progress, expected: UploadInfo?): String {
    val (name,size) = resolver.uploadInfo(uri).apply { validate(expected) }
    return upload(name, size, progress) { resolver.openInputStream(uri) }
}

// landing is called just before the last bytes are written: cut before that, the desktop keeps nothing.
internal suspend fun Bridge.upload(name: String, size: Long, progress: Progress, landing: () -> Unit = {},
                                   open: () -> InputStream?): String =
    request("files?name=${Uri.encode(name)}", "POST", write = { connection, check ->
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/octet-stream")
        if (size >= 0) connection.setFixedLengthStreamingMode(size)
        else connection.setChunkedStreamingMode(64 * 1024)
        val source = open() ?: throw LinkException(tr("Can’t read the selected file."))
        if (size == 0L) landing()
        LastBytes(source, size, landing).use { input ->
            connection.outputStream.use { output ->
                try {
                    transfer(input, output, size, check, progress)
                } catch (error: Exception) {
                    connection.disconnect()
                    throw error
                }
            }
        }
    }) { response, _ -> response.json().getString("name") }

private class LastBytes(source: InputStream, private var left: Long, private val landing: () -> Unit) : FilterInputStream(source) {
    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
        val n = super.read(buffer, off, len)
        if (n > 0 && left > 0) {
            left -= n
            if (left <= 0) landing()
        }
        return n
    }
}

internal enum class DownloadSource(val acknowledge: Boolean) {
    Inbox(true), Kit(false);

    fun path(id: String): String {
        if (!validId.matches(id)) throw LinkException(tr("Invalid file. Refresh and try again."))
        return if (this == Inbox) "files/$id" else "kit/downloads/$id/file"
    }
}

internal suspend fun Bridge.download(
    context: Context,
    file: RemoteFile,
    destination: Uri?,
    progress: Progress,
    source: DownloadSource = DownloadSource.Inbox
): Uri {
    checkSize(file.size)
    destination?.requireContent()
    val resolver = context.contentResolver
    val path = source.path(file.id)
    val saved = request(path, "GET") { input, check ->
        fun copy(uri: Uri) {
            val output = resolver.openOutputStream(uri, "wt") ?: throw LinkException(tr("Unable to save that file."))
            output.use { transfer(input, it, file.size, check, progress) }
        }
        if (destination != null) return@request destination.also { copy(it) }
        val name = safeName(file.name)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Ryoku Hub/")
            put(MediaStore.Downloads.MIME_TYPE, MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw LinkException(tr("Unable to save this file in Downloads."))
        try {
            copy(uri)
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            if (resolver.update(uri, values, null, null) != 1) throw LinkException(tr("Unable to finish saving."))
            uri
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }
    if (!source.acknowledge) return saved
    // An acknowledgement failure must never undo a completed local save.
    try {
        json(path, method = "DELETE")
    } catch (_: java.io.IOException) { }
    return saved
}
