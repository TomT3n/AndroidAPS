package app.aaps.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import app.aaps.R
import app.aaps.core.interfaces.alerts.Alert
import app.aaps.core.interfaces.alerts.AlertChoice
import app.aaps.core.interfaces.alerts.AlertSeverity
import app.aaps.core.interfaces.alerts.Alerts
import app.aaps.core.interfaces.alerts.BgAlert
import app.aaps.core.interfaces.alerts.choiceAt
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.webui.WebUiPrefs
import app.aaps.webui.WebUiRules
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The glucose on the screen of the car.
 *
 * Android Auto has no place for an app like this one, so the app stands there as a music player that never makes a sound: the
 * glucose is the picture of the song. The idea is from GlucoDataAuto by Michael Pach (MIT licence, `THIRD_PARTY.md`).
 *
 * It asks for no audio focus and plays nothing, so the music goes on, and the phone keeps its media buttons with the app that
 * did play. It only reads the glucose and the alerts. The one thing it can change is the answer to an alert, in the same way
 * as the notification on the phone.
 */
@SingleIn(AppScope::class)
@Inject
class CarTile(
    private val context: Context,
    private val alerts: Alerts,
    private val prefs: WebUiPrefs,
    private val rh: ResourceHelper,
    private val dateUtil: DateUtil,
    private val aapsLogger: AAPSLogger
) {

    private val audio get() = context.getSystemService(AudioManager::class.java)
    private val glance = MutableStateFlow<Glance?>(null)
    private val choices = MutableStateFlow(0)

    /** Another app did something with its sound, and may have taken the screen. */
    private val taken = Channel<Unit>(Channel.CONFLATED)

    // Only the main thread touches these
    private var mediaSession: MediaSession? = null
    private var inCar = false
    private var alert: Alert? = null
    private var opened = false
    private var spotifyTellsAt = 0L
    private var passedOnAt = 0L

    val isOn: Boolean get() = prefs.carTile

    /** The session lives as long as the app: the service can hand it out one time only. Active only in the car. */
    @MainThread
    fun session(): MediaSession = mediaSession ?: MediaSession(context, "Blodsukker").also {
        it.setCallback(answers)
        mediaSession = it
    }

    /** A new reading, or the same one a minute later. */
    fun show(now: Glance) {
        glance.value = now
    }

    /** The user changed a choice of the car. */
    fun choicesChanged() {
        choices.value++
    }

    /** Runs until it is cancelled. */
    suspend fun watch() = combine(CarConnection.watch(context), choices) { connected, _ -> connected && isOn }.distinctUntilChanged().collectLatest { shown ->
        if (!shown) return@collectLatest
        aapsLogger.info(LTag.CORE, "The glucose is on the screen of the car")
        try {
            withContext(Dispatchers.Main) { drive() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never more than this: the pod and the sensor run in the same process
            aapsLogger.error(LTag.CORE, "The car screen failed", e)
        }
    }

    /** One drive. On the main thread, because the session answers there. */
    private suspend fun drive(): Unit = coroutineScope {
        inCar = true
        val session = session()
        val playback = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
                taken.trySend(Unit)
            }
        }
        val spotify = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                spotifyTellsAt = dateUtil.now()
                taken.trySend(Unit)
            }
        }
        try {
            audio.registerAudioPlaybackCallback(playback, null)
            ContextCompat.registerReceiver(context, spotify, IntentFilter().apply { SPOTIFY.forEach { addAction(it) } }, ContextCompat.RECEIVER_EXPORTED)
            session.isActive = true
            launch { glance.collectLatest { now -> now?.let { picture(it) } } }
            launch {
                // With the screen of the phone off, nothing else counts the minutes of the last reading
                while (true) {
                    delay(MINUTE_MS)
                    glance.value = glance.value?.copy(now = dateUtil.now())
                }
            }
            launch { choices.collectLatest { if (prefs.carHold) claim() else state() } }
            launch { alerts.active.collectLatest { while (true) { look(); delay(LOOK_MS) } } }
            launch {
                for (one in taken) {
                    // A new song comes as several messages. The last word shall be ours
                    withTimeoutOrNull(SETTLE_MS) { while (withTimeoutOrNull(QUIET_AFTER_MS) { taken.receive() } != null) Unit }
                    if (prefs.carHold || alert != null) claim()
                }
            }
            launch {
                while (true) {
                    delay(TICK_MS)
                    // Spotify tells when the song changes, if the user lets it. Without that there is only the clock
                    if (prefs.carHold && dateUtil.now() - spotifyTellsAt > QUIET_MS && audio.isMusicActive) claim()
                }
            }
            awaitCancellation()
        } finally {
            inCar = false
            alert = null
            opened = false
            runCatching { audio.unregisterAudioPlaybackCallback(playback) }
            runCatching { context.unregisterReceiver(spotify) }
            state()
            session.isActive = false
        }
    }

    /** The alert that waits for an answer: the worst one, and of those the newest. */
    private suspend fun look() {
        val now = dateUtil.now()
        val waits = waiting(alerts, now)
        val before = alert
        alert = waits
        if (waits?.source == before?.source && waits?.key == before?.key && waits?.raisedAt == before?.raisedAt) return
        glance.value?.let { picture(it) }
        if (waits != null) claim() else state()
    }

    private suspend fun picture(latest: Glance) {
        val waits = alert
        val now = latest.copy(alerted = waits?.let(::stateOf))
        val picture = withContext(Dispatchers.Default) { GlucosePicture.forCar(now) }
        val (title, line) = CarText.of(now, waits?.let { it.notificationTitle ?: rh.gs(it.title) })
        session().setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, ITEM)
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, line)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, picture)
                .build()
        )
        state()
    }

    /** Android Auto shows the player that started last, so a start is what brings the glucose back on the screen. */
    private suspend fun claim() {
        play(false)
        delay(RESTART_MS)
        play(true)
    }

    private fun state() = play(inCar && (alert != null || opened || prefs.carHold))

    private fun play(playing: Boolean) {
        val state = PlaybackState.Builder()
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY_FROM_MEDIA_ID)
        if (alert != null) state.addCustomAction(PlaybackState.CustomAction.Builder(RECEIVED, "Mottatt", R.drawable.ic_car_received).build())
        session().setPlaybackState(state.build())
    }

    private val answers = object : MediaSession.Callback() {

        override fun onCustomAction(action: String, extras: Bundle?) {
            if (action == RECEIVED) answer()
        }

        // While an alert waits, the large button of the player answers it too
        override fun onPlay() = when {
            alert != null && fromCar() -> answer()
            opened || prefs.carHold    -> passOn(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            else                       -> open()
        }

        override fun onPause() = when {
            alert != null && fromCar()              -> answer()
            prefs.carHold || audio.isMusicActive    -> passOn(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            else                                    -> { opened = false; state() }
        }

        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) = open()
        override fun onSkipToNext() = passOn(KeyEvent.KEYCODE_MEDIA_NEXT)
        override fun onSkipToPrevious() = passOn(KeyEvent.KEYCODE_MEDIA_PREVIOUS)

        /** A button of the car or of a headset is always for the music, and never an answer to an alert. */
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val event = IntentCompat.getParcelableExtra(mediaButtonIntent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java) ?: return false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) passOn(event.keyCode)
            return true
        }
    }

    private fun open() {
        opened = true
        state()
    }

    /** Received: the same as on the notification of the phone, so it stops there too. */
    private fun answer() {
        if (!fromCar()) return
        val waits = alert ?: return
        aapsLogger.info(LTag.NOTIFICATION, "Alert ${waits.source}/${waits.key} answered in the car")
        if (waits.canDismiss) alerts.dismiss(waits.source, waits.key) else alerts.silence(waits.source, waits.key)
        alert = null
        state()
        glance.value = glance.value?.copy(now = dateUtil.now())
    }

    /** Only the car may answer: another app on the phone can also press the buttons of a player. */
    private fun fromCar(): Boolean = runCatching { mediaSession?.currentControllerInfo?.packageName }.getOrNull() == CarTileService.ANDROID_AUTO

    /** Gives a button to the app that plays the music. The system finds it, because it is the last one that made a sound. */
    private fun passOn(key: Int) {
        val now = SystemClock.uptimeMillis()
        // It came back to this app: there is no music to steer
        if (now - passedOnAt < BACK_MS) return
        passedOnAt = now
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        state()
    }

    companion object {

        const val ITEM = "glucose"
        private const val RECEIVED = "received"
        private const val MINUTE_MS = 60_000L
        private const val LOOK_MS = 3_000L
        private const val SETTLE_MS = 1_000L
        private const val QUIET_AFTER_MS = 300L
        private const val RESTART_MS = 150L
        private const val TICK_MS = 20_000L
        private const val QUIET_MS = 15 * 60_000L
        private const val BACK_MS = 400L
        private val SPOTIFY = listOf("com.spotify.music.metadatachanged", "com.spotify.music.playbackstatechanged", "com.spotify.music.queuechanged")

        /** What the picture says while [alert] waits. Null for an alert that is not about the glucose now. */
        internal fun stateOf(alert: Alert): Glance.State? = when (alert.kind) {
            BgAlert.URGENT_LOW                    -> Glance.State.VERY_LOW
            BgAlert.LOW                           -> Glance.State.LOW
            BgAlert.HIGH, BgAlert.PERSISTENT_HIGH -> Glance.State.HIGH
            else                                  -> null
        }

        /** What rings on this phone and has no answer yet, as the notifications of the phone show it. */
        internal fun waiting(alerts: Alerts, now: Long): Alert? = alerts.active.value
            .filter { it.severity != AlertSeverity.INFO && alerts.silencedUntil(it.source, it.key) == 0L && (alerts.nightChoice(it.kind, now) ?: alerts.choiceAt(it.kind, now)).let { choice -> choice.rings || it.answeredByAction && choice != AlertChoice.OFF } }
            .sortedWith(compareBy<Alert> { it.severity != AlertSeverity.CRITICAL }.thenByDescending { it.raisedAt })
            .firstOrNull()
    }
}

/** The two lines that Android Auto writes under the picture. The picture has the value and its word, so they are not said again here. */
internal object CarText {

    /** The age of the reading alone. An alert that the picture does not show, for example of the pod, comes first with its name. */
    fun of(glance: Glance, alert: String?): Pair<String, String> =
        if (alert != null && (glance.alerted == null || glance.state != glance.alerted)) alert to glance.since else glance.since to ""
}
