package com.luxpower.widget.data.remote

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TelemetryParserTest {

    @Test
    fun parsesDirectRuntimePayload() {
        val json = JSONObject(
            """
            {"soc":82,"vBat":506,"pCharge":1248,"pDisCharge":0,"pinv":0,"peps":0,
             "pToUser":1740,"pToGrid":0,"prec":1373,"vacr":2374,"fac":5000,"batCapacity":"150"}
            """.trimIndent()
        )
        val raw = TelemetryParser.fromJson(json)
        assertEquals(82, raw.soc)
        assertEquals(50.6, raw.voltageVolts!!, 0.001)
        assertEquals(237.4, raw.gridVoltageVolts, 0.001)
        assertTrue(raw.gridOnline)
        assertEquals(1248, raw.pChargeW)
        // Home load = pToUser + pinv - prec - pToGrid = 1740 - 1373
        assertEquals(367, raw.homeLoadW)
    }

    @Test
    fun offlineEpsPayload() {
        val json = JSONObject("""{"soc":"45%","vBat":512,"pDisCharge":900,"peps":850,"vacr":0}""")
        val raw = TelemetryParser.fromJson(json)
        assertEquals(45, raw.soc)
        assertFalse(raw.gridOnline)
        assertEquals(850, raw.homeLoadW)
    }

    @Test
    fun unloginPayloadThrowsAuthExpired() {
        try {
            TelemetryParser.fromJson(JSONObject("""{"msg":"UNLOGIN_ERROR"}"""))
            fail("expected AuthExpiredException")
        } catch (_: AuthExpiredException) {
        }
        assertTrue(TelemetryParser.isUnloginBody("""{"msg":"UNLOGIN_ERROR"}"""))
        assertTrue(TelemetryParser.isUnloginBody("<html>login</html>"))
    }
}
