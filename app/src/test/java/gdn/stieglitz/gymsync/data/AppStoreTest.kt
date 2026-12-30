package gdn.stieglitz.gymsync.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One test, because the DataStore lives as long as the process. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class AppStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val plain = object : TokenCipher {
        override fun encrypt(plain: String) = plain
        override fun decrypt(encoded: String) = encoded
    }
    private val store = AppStore(context, LedgerStore(context), plain)
    private fun report(at: Long, vararg sources: SourceId) = SyncReport(at, true, SyncOutcome.SUCCESS, sources = sources.map { SourceReport(it, SyncOutcome.SUCCESS) })
    private suspend fun vicoach() = store.results.first()[SourceId.VICOACH]

    @Test fun `the last result of a service is kept until it is disconnected or deleted`() = runBlocking {
        store.saveToken(SourceId.LANISTA, "a")
        store.saveToken(SourceId.VICOACH, "b")
        store.saveReport(report(1, SourceId.LANISTA, SourceId.VICOACH))
        store.saveReport(report(2, SourceId.LANISTA))
        assertEquals(1L, vicoach()!!.finishedAtEpochMs)
        assertFalse(vicoach()!!.again)

        // Deleting failed, and a sync that was still running reports late
        store.startDisconnecting(SourceId.VICOACH)
        store.saveReport(report(3, SourceId.LANISTA, SourceId.VICOACH))
        store.cancelDisconnecting(SourceId.VICOACH)
        assertTrue(vicoach()!!.again)

        store.disconnect(SourceId.VICOACH)
        assertEquals(null, vicoach())
        store.saveReport(report(4, SourceId.LANISTA, SourceId.VICOACH))
        assertEquals("a late report does not bring it back", null, vicoach())
        store.saveToken(SourceId.VICOACH, "c")
        assertEquals("nor does the last report after a new login", null, vicoach())

        store.saveReport(report(5, SourceId.LANISTA, SourceId.VICOACH))
        store.forgetResults()
        assertTrue(store.results.first().isEmpty())
    }
}
