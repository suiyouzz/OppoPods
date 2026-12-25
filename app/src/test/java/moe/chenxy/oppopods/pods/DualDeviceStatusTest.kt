package moe.chenxy.oppopods.pods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DualDeviceStatusTest {
    private fun status(vararg payload: Byte) = requireNotNull(
        GameModeParser.parseStatus(OppoPackets.buildPacketFixedSeq(Cmd.QUERY_STATUS_RESPONSE, payload = payload))
    )

    @Test
    fun `dual device on survives both game switches off`() {
        val result = status(0, 3, 0x11, 1, 0x06, 0, 0x28, 0)
        assertEquals(true, result.dualDevice)
        assertEquals(false, result.gameModeFor(GameModeFeature.LOW_LATENCY))
        assertEquals(false, result.gameModeFor(GameModeFeature.MAIN))
    }

    @Test
    fun `explicit off differs from an absent dual device switch`() {
        assertEquals(false, status(0, 2, 0x06, 1, 0x11, 0).dualDevice)
        assertNull(status(0, 1, 0x06, 1).dualDevice)
    }
}
