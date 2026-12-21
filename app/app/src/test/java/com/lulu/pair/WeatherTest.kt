package com.lulu.pair

import com.lulu.pair.data.*
import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.Assert.*
import org.junit.Test

class WeatherTest {
    private val report = WeatherReport("Asia/Shanghai", 0, 12.0, 10.0, 75, 15.0, 0, false, emptyList())

    @Test fun weatherRequiresExplicitConsent() {
        val point = LocationPoint(30.1, 120.1, 10f, 1L)
        val msg = Message(from = "lulu", kind = MsgKind.LOCATION, ts = 1L, location = point)
        assertFalse(Wire.outgoing(msg).containsKey("weather"))
        assertEquals("true", Wire.outgoing(msg.copy(location = point.copy(weather = true)))["weather"].toString())
    }

    @Test fun timeUsesForecastZoneOrPartnerOffsetButNeverOurOwn() {
        assertEquals("08:00", localClock(0, partnerZone(-480, report)!!))
        assertEquals("05:45", localClock(0, partnerZone(345, null)!!))
        assertNull(partnerZone(null, null))
        assertNull(partnerZone(2000, report.copy(zone = "unknown")))
    }

    @Test fun staleReportDisappearsAndUnknownProbabilityIsNotZero() {
        val frame = Wire.frame("""{"t":"weather","status":"ok","expiresAt":5000,"report":{
            "zone":"Europe/London","observedAt":1000,"temp":9.4,"feels":5,"humidity":66,"wind":22,
            "code":0,"day":false,"hours":[{"time":4000,"temp":8,"code":1,"day":false,"rain":null}]}}""")!!
        val update = Wire.json.decodeFromJsonElement<WeatherUpdate>(frame)
        val current = update.current(2000)!!
        assertNull(current.hours.single().rain)
        assertEquals("🌙 晴", weatherLabel(current.code, current.day))
        assertNull(update.current(5000))
        assertNull(WeatherUpdate("unavailable").current(0))
    }

    @Test fun umbrellaOnlyForCurrentRainOrNextThreeForecasts() {
        val hours = (1L..7L).map { ForecastHour(it, 10.0, 2, true, if (it == 4L) 60 else 0) }
        val weather = report.copy(hours = hours)
        assertEquals(6, weather.upcoming(0).size)
        assertFalse(weather.needsUmbrella(0))
        assertTrue(weather.needsUmbrella(1))
        assertFalse(weather.needsUmbrella(4))
        assertTrue(report.copy(code = 95).needsUmbrella(0))
        assertFalse(report.copy(hours = listOf(ForecastHour(1, -5.0, 73, true, 90))).needsUmbrella(0))
    }
}
