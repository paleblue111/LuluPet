package com.lulu.pair

import com.lulu.pair.data.*
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class MemoryTest {
    private val card = Wire.json.decodeFromString<MemoryCard>("""{
        "id":"c","revision":3,"subject":"lumei","kind":"preference","title":"燕麦奶 ABC",
        "author":"lulu","createdAt":42,"sourceId":"8","status":"pending","confirmations":[],"allowed":[]
    }""")

    @Test fun speakerCannotConfirmForSomeoneElse() {
        assertFalse(card.canConfirm(Seat.LULU))
        assertTrue(card.canConfirm(Seat.LUMEI))
        val shared = card.copy(subject = "both", confirmations = listOf("lulu"))
        assertFalse(shared.canConfirm(Seat.LULU))
        assertTrue(shared.canConfirm(Seat.LUMEI))
        assertFalse(card.copy(status = "confirmed").canConfirm(Seat.LUMEI))
    }

    @Test fun searchHandlesShortChineseNamesDatesAndFullWidthText() {
        assertTrue(card.matches("燕麦 ａｂｃ", "lumei", "preference"))
        assertFalse(card.matches("奶", "lulu", ""))
        assertFalse(card.matches("奶", "", "fact"))
        assertTrue(card.copy(kind = "date", date = "2022-05-20").matches("05-20", "", "date"))
    }

    @Test fun askOnlyReferencesIdAndRevision() {
        val frame = Wire.ask("q-1", "喝什么", null, card.copy(status = "confirmed"))
        assertEquals("c", frame.getValue("memoryId").jsonPrimitive.content)
        assertEquals("3", frame.getValue("memoryRevision").jsonPrimitive.content)
        assertFalse(frame.containsKey("sourceId"))
        assertFalse(frame.toString().contains("燕麦奶"))
        val proposal = MemoryDraft(card).propose("更正", "both", "fact", "")
        assertEquals("correct", proposal.getValue("op").jsonPrimitive.content)
        assertEquals("8", proposal.getValue("sourceId").jsonPrimitive.content)
        assertFalse(proposal.containsKey("allowed"))
    }
}
