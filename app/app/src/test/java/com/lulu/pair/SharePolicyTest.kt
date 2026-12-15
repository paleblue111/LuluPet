package com.lulu.pair

import com.lulu.pair.location.SharePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharePolicyTest {
    @Test fun batteryThresholds() {
        fun interval(level: Int) = SharePolicy.intervalMinutes(level, false, 12, false)
        assertNull(interval(9))
        assertEquals(120, interval(10))
        assertEquals(120, interval(19))
        assertEquals(60, interval(20))
        assertEquals(60, interval(Int.MIN_VALUE)) // 系统不支持读取电量
    }

    @Test fun nightStationaryAndCharging() {
        assertEquals(120, SharePolicy.intervalMinutes(80, false, 0, false))
        assertEquals(120, SharePolicy.intervalMinutes(80, false, 6, false))
        assertEquals(60, SharePolicy.intervalMinutes(80, false, 7, false))
        assertEquals(120, SharePolicy.intervalMinutes(80, false, 12, true))
        assertEquals(60, SharePolicy.intervalMinutes(5, true, 2, true))
    }

    @Test fun delayedWakeDoesNotCauseBackToBackMessages() {
        val last = 1_700_000_000_000L
        assertTrue(SharePolicy.due(last, 0, 120))
        assertFalse(SharePolicy.due(last + 60_000, last, 60))
        assertFalse(SharePolicy.due(last + 3_600_000, last, 120))
        assertTrue(SharePolicy.due(last + 7_200_000, last, 120))
        assertTrue(SharePolicy.due(last - 1, last, 60))
    }
}
