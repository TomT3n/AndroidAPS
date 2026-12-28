package app.aaps.receivers

import android.content.Context
import android.content.Intent
import android.os.Bundle
import app.aaps.core.interfaces.receivers.Intents
import app.aaps.core.interfaces.utils.fabric.FabricPrivacy
import app.aaps.core.utils.receivers.DataInbox
import app.aaps.core.utils.receivers.Inbox
import app.aaps.implementation.maintenance.KeepAliveRunner
import app.aaps.plugins.source.XdripInbox
import app.aaps.shared.tests.TestBase
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mock
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class DataReceiverTest : TestBase() {

    // The System Under Test
    private lateinit var dataReceiver: DataReceiver

    // Mocks for dependencies
    @Mock private lateinit var dataInbox: DataInbox
    @Mock private lateinit var fabricPrivacy: FabricPrivacy
    @Mock private lateinit var keepAliveRunner: KeepAliveRunner
    @Mock private lateinit var context: Context
    @Mock private lateinit var bundle: Bundle

    @BeforeEach
    fun setUp() {
        // Manually inject mocks into the receiver instance
        dataReceiver = DataReceiver().also {
            it.aapsLogger = aapsLogger
            it.dataInbox = dataInbox
            it.fabricPrivacy = fabricPrivacy
            it.keepAliveRunner = keepAliveRunner
        }
    }

    private fun createIntent(action: String): Intent {
        val intent = mock<Intent>()
        whenever(intent.action).thenReturn(action)
        whenever(intent.extras).thenReturn(bundle)
        return intent
    }

    // ---- Inbox routing ----

    @Test
    fun `xdrip BG estimate routes to XdripInbox`() {
        dataReceiver.processIntent(context, createIntent(Intents.ACTION_NEW_BG_ESTIMATE))
        verify(dataInbox).putAndEnqueue(eq(XdripInbox), eq(bundle))
    }

    /** Sources this app does not have. Another app can still send them. */
    @Test
    fun `the broadcast of another source is ignored`() {
        listOf(Intents.DEXCOM_BG, Intents.POCTECH_BG, Intents.GLIMP_BG).forEach { dataReceiver.processIntent(context, createIntent(it)) }
        verify(dataInbox, never()).putAndEnqueue(any(), any())
    }

    // ---- Guard rails ----

    @Test
    fun `no bundle is a no-op`() {
        // Intent with no extras attached
        dataReceiver.processIntent(context, Intent(Intents.ACTION_NEW_BG_ESTIMATE))
        verify(dataInbox, never()).putAndEnqueue(any(), any())
    }

    @Test
    fun `unknown action does not touch the inbox`() {
        dataReceiver.processIntent(context, createIntent("some.unknown.ACTION"))
        verify(dataInbox, never()).putAndEnqueue(any(), any())
    }
}
