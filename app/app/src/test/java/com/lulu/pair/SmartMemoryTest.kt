package com.lulu.pair

import com.lulu.pair.data.MemoryBook
import com.lulu.pair.data.MemoryPermission
import com.lulu.pair.data.Wire
import com.lulu.pair.ui.ChatUiState
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class SmartMemoryTest {
    private val book = MemoryBook(true, "test", "scope-1", emptyList(), smart = true)
    private val both = listOf("lulu", "lumei").map { MemoryPermission(it, "context", 100) }

    @Test fun smartRoutingRequiresBothAndBoundDevice() {
        val active = book.copy(permissions = both)
        assertTrue(ChatUiState(memory = active).smartAsk)
        assertFalse(ChatUiState(memory = active.copy(bound = false)).smartAsk)
        assertFalse(ChatUiState(memory = active.copy(smart = false)).smartAsk)
        assertFalse(ChatUiState(memory = active.copy(permissions = both.take(1))).smartAsk)
        assertFalse(ChatUiState(memory = active.copy(permissions = both.map { it.copy(mode = "extract") })).smartAsk)
    }

    @Test fun historyAndProviderConsentAreSeparate() {
        assertFalse(book.consent("history", true).containsKey("since"))
        assertEquals("100", book.consent("history", true, 100).getValue("since").jsonPrimitive.content)
        assertFalse(book.consent("history", false, 100).containsKey("since"))
        assertFalse(book.consent("extract", true, 100).containsKey("since"))
        assertEquals("scope-1", book.consent("context", true).getValue("scope").jsonPrimitive.content)
    }

    @Test fun neverMixManualAndAutomaticSources() {
        val local = Wire.ask("a", "上个月说过什么？", null, smart = "lookup")
        assertEquals("lookup", local.getValue("smart").jsonPrimitive.content)
        assertTrue(local.getValue("zone").jsonPrimitive.content.isNotBlank())
        assertFalse(Wire.ask("b", "去哪里？", "42", smart = "auto").containsKey("smart"))
        val answer = Wire.message(Wire.frame("""{"id":"123","kind":"text","from":"ai","ts":123,"ai":{"memoryCount":2,"sources":["15","38"]}}""")!!)
        assertEquals(listOf("15", "38"), answer?.sources)
        assertEquals(2, answer?.memoryCount)
    }
}
