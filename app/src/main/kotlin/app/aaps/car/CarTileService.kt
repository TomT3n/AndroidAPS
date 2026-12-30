package app.aaps.car

import android.content.pm.ApplicationInfo
import android.media.MediaDescription
import android.media.browse.MediaBrowser
import android.os.Bundle
import android.service.media.MediaBrowserService
import app.aaps.core.interfaces.di.injectMetroMembers
import dev.zacsweers.metro.Inject

/** Where Android Auto finds the [CarTile]. It holds nothing itself, and only Android Auto may read from it. */
class CarTileService : MediaBrowserService() {

    @Inject lateinit var tile: CarTile

    override fun onCreate() {
        injectMetroMembers(this)
        super.onCreate()
        sessionToken = tile.session().sessionToken
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? =
        if (tile.isOn && isAndroidAuto(clientPackageName, clientUid)) BrowserRoot(ROOT, null) else null

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        val item = MediaDescription.Builder().setMediaId(CarTile.ITEM).setTitle("Blodsukker").build()
        result.sendResult(if (parentId == ROOT) mutableListOf(MediaBrowser.MediaItem(item, MediaBrowser.MediaItem.FLAG_PLAYABLE)) else mutableListOf())
    }

    /** The name belongs to the app with [uid], and that app came with the phone: nobody can install another one with this name. */
    private fun isAndroidAuto(name: String, uid: Int): Boolean =
        name == ANDROID_AUTO && packageManager.getPackagesForUid(uid)?.contains(name) == true &&
            runCatching { packageManager.getApplicationInfo(name, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 }.getOrDefault(false)

    companion object {

        const val ANDROID_AUTO = "com.google.android.projection.gearhead"
        private const val ROOT = "root"
    }
}
