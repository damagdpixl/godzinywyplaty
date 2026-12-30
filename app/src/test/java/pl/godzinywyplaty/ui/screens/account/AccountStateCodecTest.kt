package pl.godzinywyplaty.ui.screens.account

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountStateCodecTest {

    @Test
    fun doneRoundTripsWithTimestamp() {
        assertEquals(
            SyncUi.Done(1700000000000L),
            decodeSyncUi(encodeSyncUi(SyncUi.Done(1700000000000L))),
        )
    }

    @Test
    fun failedRoundTripsBothKinds() {
        assertEquals(SyncUi.Failed(offline = true), decodeSyncUi(encodeSyncUi(SyncUi.Failed(offline = true))))
        assertEquals(SyncUi.Failed(offline = false), decodeSyncUi(encodeSyncUi(SyncUi.Failed(offline = false))))
    }

    @Test
    fun inFlightOrIdleRunRestoresIdle() {
        assertEquals(SyncUi.Idle, decodeSyncUi(encodeSyncUi(SyncUi.Running)))
        assertEquals(SyncUi.Idle, decodeSyncUi(encodeSyncUi(SyncUi.Idle)))
    }

    @Test
    fun garbageFallsBackToIdle() {
        assertEquals(SyncUi.Idle, decodeSyncUi("nonsense"))
        assertEquals(SyncUi.Idle, decodeSyncUi("done:nan"))
    }
}
