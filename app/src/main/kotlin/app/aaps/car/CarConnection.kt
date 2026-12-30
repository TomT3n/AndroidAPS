package app.aaps.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

/**
 * Whether Android Auto shows this phone on the screen of a car now. Android Auto tells it in the way that the `CarConnection` of
 * the car library reads. The library is not used, because this is all that is needed of it.
 */
object CarConnection {

    private const val ACTION = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
    private const val COLUMN = "CarConnectionState"
    private const val ON_THE_CAR_SCREEN = 2
    private val address = Uri.parse("content://androidx.car.app.connection")

    fun watch(context: Context): Flow<Boolean> = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(Unit)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_EXPORTED)
        trySend(Unit)
        awaitClose { context.unregisterReceiver(receiver) }
    }.map { isConnected(context) }.distinctUntilChanged().flowOn(Dispatchers.IO)

    /** A phone without Android Auto has nobody that answers: not connected. */
    private fun isConnected(context: Context): Boolean = runCatching {
        context.contentResolver.query(address, arrayOf(COLUMN), null, null, null)?.use { answer ->
            val column = answer.getColumnIndex(COLUMN)
            column >= 0 && answer.moveToNext() && answer.getInt(column) == ON_THE_CAR_SCREEN
        } == true
    }.getOrDefault(false)
}
