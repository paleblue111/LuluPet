package com.lulu.pair

import com.lulu.pair.data.*
import com.lulu.pair.ui.ChatUiState
import com.lulu.pair.ui.parseReminder
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class NestTest {
    @Test fun explicitQuoteOnly() {
        val frame = Wire.ask("q-1", "几点去？", "82")
        assertEquals(setOf("t", "clientId", "text", "sourceId"), frame.keys)
        assertEquals("q-1", frame.getValue("clientId").jsonPrimitive.content)
        assertFalse(Wire.ask("q-2", "你好", null).containsKey("sourceId"))
        assertNotNull(ChatUiState(conn = ConnState.Online, aiConfigured = true).askBlock)
        assertNull(ChatUiState(conn = ConnState.Online, aiConfigured = true, nestSupported = true).askBlock)
    }

    @Test fun longAnswerDoesNotExpandOrdinaryMessages() {
        val text = "橘".repeat(900)
        fun decode(from: String) = Wire.message(Wire.frame("""{"id":"2","ts":10,"kind":"text","from":"$from","text":"$text","sourceId":"1"}""")!!)
        assertEquals(text, decode("ai")?.text)
        assertEquals("1", decode("ai")?.sourceId)
        assertEquals(500, decode("lulu")?.text?.length)
    }

    @Test fun eachParticipantAcknowledgesOnlyTheirOwnNotice() {
        val item = Wire.json.decodeFromString<NestItem>("""{"id":"a","kind":"task","author":"lumei","title":"看海","revision":3,"done":false,"joined":false,"fired":true,"seen":0}""")
        assertTrue(item.needsNotice(Seat.LUMEI))
        assertFalse(item.needsNotice(Seat.LULU))
        assertTrue(item.copy(joined = true, seen = 2).needsNotice(Seat.LULU))
        assertFalse(item.copy(joined = true, seen = 2).needsNotice(Seat.LUMEI))
        assertEquals("3", item.action("seen").getValue("revision").jsonPrimitive.content)
        val draft = NestDraft("wish")
        assertEquals(draft.save("旅行", null), draft.save("旅行", null))
    }

    @Test fun strictLocalTime() {
        val ny = ZoneId.of("America/New_York")
        assertNull(parseReminder("2027-02-29 00:00", ny))
        assertNull(parseReminder("2027-03-14 02:15", ny))
        assertNull(parseReminder("2027-11-07 01:30", ny))
        assertEquals(0L, parseReminder("1970-01-01 08:00", ZoneId.of("Asia/Shanghai")))
    }
}
