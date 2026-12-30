package app.aaps.webui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import app.aaps.core.interfaces.alerts.AlertKind
import app.aaps.core.interfaces.alerts.AlertSound
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.ui.rawRes
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import java.io.File

/**
 * The sound files that the user took in from the phone, and the player that lets the user hear a sound before choosing it.
 *
 * The files are copied into the app, so an alert does not depend on a file that the user may move. They are never a part of
 * the app itself. An alert whose file is gone plays the sound that it has without one.
 */
@SingleIn(AppScope::class)
@Inject
class OwnSounds(private val context: Context, private val aapsLogger: AAPSLogger) {

    /** [kind]: the alert that the name of the file belongs to, or null. */
    class Known(val file: File, val title: String, val kind: AlertKind?) {

        val sound: AlertSound.Ringtone get() = AlertSound.Ringtone(Uri.fromFile(file).toString(), title)
    }

    private val folder get() = File(context.filesDir, "sounds")
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private val stop = Runnable { stopNow() }

    fun all(): List<Known> = folder.listFiles().orEmpty().filter { it.isFile && it.extension in TYPES }.sortedBy { it.name }.map { known(it) }

    private fun known(file: File) = Known(file, titleOf(file.nameWithoutExtension), kindOf(file.nameWithoutExtension))

    /** Takes in one file. Null when the phone cannot play it, or when it is too long or too large for an alert. */
    fun take(name: String, content: ByteArray): Known? {
        val type = name.substringAfterLast('.', "").lowercase()
        val plain = plainName(name)
        if (type !in TYPES || plain.isEmpty() || content.isEmpty() || content.size > MOST_BYTES) return null
        val waiting = File(context.cacheDir, "sound.$type").apply { writeBytes(content) }
        val length = try {
            MediaMetadataRetriever().use { reader ->
                reader.setDataSource(waiting.path)
                reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            }
        } catch (e: RuntimeException) {
            aapsLogger.warn(LTag.UI, "The sound file $name cannot be read: ${e.message}")
            null
        }
        if (length == null || length !in 100L..MOST_MS) {
            waiting.delete()
            return null
        }
        folder.mkdirs()
        // The same sound in another format replaces the old one
        folder.listFiles().orEmpty().filter { it.nameWithoutExtension == plain }.forEach { it.delete() }
        val file = File(folder, "$plain.$type")
        waiting.copyTo(file, overwrite = true)
        waiting.delete()
        return known(file)
    }

    fun remove(uri: String) {
        all().firstOrNull { it.sound.uri == uri }?.file?.delete()
    }

    /** Plays [sound] one time, for [PREVIEW_MS] at most. A new one ends the one before. */
    fun preview(sound: AlertSound) = handler.post {
        stopNow()
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            when (sound) {
                is AlertSound.Bundled  -> context.resources.openRawResourceFd(sound.sound.rawRes).use { next.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                is AlertSound.Ringtone -> next.setDataSource(context, Uri.parse(sound.uri))
            }
            next.setOnCompletionListener { stopNow() }
            next.prepare()
            next.start()
            player = next
            handler.postDelayed(stop, PREVIEW_MS)
        } catch (e: Exception) {
            aapsLogger.warn(LTag.UI, "The sound cannot be played: ${e.message}")
            next.release()
        }
    }

    fun endPreview() = handler.post(stop)

    private fun stopNow() {
        handler.removeCallbacks(stop)
        player?.release()
        player = null
    }

    companion object {

        private val TYPES = setOf("wav", "mp3", "ogg", "m4a")
        private const val MOST_BYTES = 5_000_000
        private const val MOST_MS = 30_000L
        private const val PREVIEW_MS = 8_000L

        /** The files that the app knows by their name, the longer name first. */
        private val NAMES: List<Triple<String, AlertKind, String>> = listOf(
            Triple("urgent_low_soon", BgAlert.PREDICTED_LOW, "Snart svært lavt"),
            Triple("urgent_low", BgAlert.URGENT_LOW, "Svært lavt"),
            Triple("low_alert", BgAlert.LOW, "Lavt"),
            Triple("high_alert", BgAlert.HIGH, "Høyt"),
            Triple("rise_rate", BgAlert.RISING_FAST, "Stiger raskt"),
            Triple("fall_rate", BgAlert.FALLING_FAST, "Faller raskt"),
            Triple("signal_loss", BgAlert.STALE, "Signaltap")
        )

        /** The name of a file without what a download adds to it: "48bdea5f-Urgent Low (1).wav" is "urgent_low". */
        fun plainName(name: String): String = name.substringBeforeLast('.').lowercase()
            .replace(Regex("^[0-9a-f]{8}-"), "").replace(Regex("\\s*\\(\\d+\\)$"), "")
            .replace(Regex("[^a-z0-9æøå]+"), "_").trim('_')

        private fun match(plain: String) = NAMES.firstOrNull { plain.startsWith(it.first) }
        fun kindOf(plain: String): AlertKind? = match(plain)?.second

        /** What the user reads. A file that the app does not know keeps its name. */
        fun titleOf(plain: String): String = match(plain)?.third ?: plain.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
}
