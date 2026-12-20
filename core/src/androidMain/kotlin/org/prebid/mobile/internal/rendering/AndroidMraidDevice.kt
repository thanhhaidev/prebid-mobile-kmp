package org.prebid.mobile.internal.rendering

import android.Manifest
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.CalendarContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.prebid.mobile.internal.PrebidLog
import org.prebid.mobile.PrebidMobile
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone

/** MRAID `createCalendarEvent` and `storePicture` on Android, as the native SDK: the calendar app, the Pictures folder. */
internal object AndroidMraidDevice {
    private const val EVENT_TYPE = "vnd.android.cursor.item/event"
    private const val MAX_PICTURE_BYTES = 20 * 1024 * 1024

    /** A calendar app takes new events (the manifest's `<queries>` makes it visible). */
    fun canCreateCalendarEvents(context: Context): Boolean =
        Intent(Intent.ACTION_INSERT).setType(EVENT_TYPE).resolveActivity(context.packageManager) != null

    /** Android 10 and later save to the Pictures folder without a permission; before, with the storage permission. */
    fun canStorePictures(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** The calendar app's screen to add the event, which the user saves. */
    fun createCalendarEvent(context: Context, event: MraidCalendarEvent): Boolean {
        val resolved = event.resolve(System.currentTimeMillis()) { TimeZone.getDefault().getOffset(it) }
        val intent = Intent(Intent.ACTION_INSERT).setType(EVENT_TYPE)
            .putExtra(CalendarContract.Events.TITLE, resolved.title)
            .putExtra(CalendarContract.Events.DESCRIPTION, resolved.notes)
            .putExtra(CalendarContract.Events.EVENT_LOCATION, resolved.location)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, resolved.startMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, resolved.endMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
            .putExtra(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE)
        resolved.rrule?.let { intent.putExtra(CalendarContract.Events.RRULE, it) }
        if (resolved.alarmOffsetMillis != null) intent.putExtra(CalendarContract.Events.HAS_ALARM, true)
        val activity = context.findActivity()
        if (activity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { (activity ?: context).startActivity(intent) }
            .onFailure { PrebidLog.error("MRAID", "createCalendarEvent: ${it.message}") }
            .isSuccess
    }

    /**
     * As Android: the user is asked "Save image?", then the picture is downloaded to the Pictures folder. Unlike
     * Android, a refusal is an MRAID error too, as MRAID asks. [onFailed] runs on the main thread.
     */
    fun storePicture(context: Context, url: String, onFailed: (String) -> Unit): Boolean {
        val activity = context.findActivity()?.takeUnless { it.isFinishing } ?: return false
        AlertDialog.Builder(activity)
            .setTitle("Save image?")
            .setMessage("Would you like to save this image? $url")
            .setPositiveButton(android.R.string.ok) { _, _ -> save(activity.applicationContext, url, onFailed) }
            .setNegativeButton(android.R.string.cancel) { _, _ -> onFailed("The user did not save the picture") }
            .setOnCancelListener { onFailed("The user did not save the picture") }
            .show()
        return true
    }

    private fun save(context: Context, url: String, onFailed: (String) -> Unit) {
        PrebidMobile.scope.launch(Dispatchers.IO) {
            val failure = runCatching { download(context, url) }.exceptionOrNull() ?: return@launch
            PrebidLog.error("MRAID", "storePicture: ${failure.message}")
            withContext(Dispatchers.Main) { onFailed("Failed to store picture") }
        }
    }

    private fun download(context: Context, url: String) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
            val mime = connection.contentType?.substringBefore(';')?.trim()?.lowercase()
                ?.takeIf { it.startsWith("image/") }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(url))
                ?: error("not a picture")
            check(mime.startsWith("image/")) { "not a picture: $mime" }
            val bytes = connection.inputStream.use { it.readBytes() }
            check(bytes.isNotEmpty() && bytes.size <= MAX_PICTURE_BYTES) { "${bytes.size} bytes" }
            val name = fileName(url, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(context, name, mime, bytes)
            else saveToPictures(context, name, mime, bytes)
        } finally {
            connection.disconnect()
        }
    }

    /** The URL's own file name, else one from its hash, with the extension of its type. */
    private fun fileName(url: String, mime: String): String {
        val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
        val last = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            .filter { it.isLetterOrDigit() || it in "._-" }.take(64)
        return when {
            last.contains('.') -> last
            last.isNotEmpty() -> "$last.$extension"
            else -> "prebid-${url.hashCode().toUInt()}.$extension"
        }
    }

    private fun saveToMediaStore(context: Context, name: String, mime: String, bytes: ByteArray) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("MediaStore refused the picture")
        try {
            (resolver.openOutputStream(uri) ?: error("no output stream")).use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveToPictures(context: Context, name: String, mime: String, bytes: ByteArray) {
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).apply { mkdirs() }
        val file = File(folder, name)
        file.writeBytes(bytes)
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime), null)
    }
}
