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

    @Test fun callingXiaojuPreviewsTheSameRouteAsSend() {
        for (text in listOf("小橘", "小橘在吗", " 小橘，周末去哪？", "嘿小橘", "你好，小橘！", "明天去哪里，小橘？",
                "@小橘推荐一下", "＠小橘", "@ai 查一下", "@AI，早")) {
            assertTrue(text, ChatUiState(input = text).asksAi)
        }
        for (text in listOf("", "我问过小橘了", "买点小橘子", "小橘子好甜", "test@air.com")) {
            assertFalse(text, ChatUiState(input = text).asksAi)
        }
        val call = ChatUiState(input = "小橘，你好")
        assertFalse(call.copy(aiEnabled = false).asksAi)
        assertFalse(call.toggleAsk().asksAi)
        assertFalse(call.toggleAsk().withInput("小橘，你好啊").asksAi)
        assertTrue(call.toggleAsk().withInput("").withInput("小橘").asksAi)
        assertTrue(ChatUiState(input = "你好").toggleAsk().asksAi)
    }

    @Test fun companionConsentIsIndependentAndStickerUsesTheAiIdentity() {
        val active = book.copy(companion = true, permissions = both.map { it.copy(mode = "companion") })
        assertTrue(active.joint("companion"))
        assertFalse(ChatUiState(memory = active).recentChat)
        assertFalse(ChatUiState(memory = active).smartAsk)
        val consent = active.consent("companion", true, 0)
        assertEquals("scope-1", consent.getValue("scope").jsonPrimitive.content)
        assertFalse(consent.containsKey("since"))
        val sticker = Wire.message(Wire.frame("""{"from":"ai","kind":"sticker","ts":123,"stickerId":"hug","ai":{"model":"陪伴 · 本地表情"}}""")!!)
        assertEquals("ai", sticker?.from)
        assertEquals("hug", sticker?.stickerId)
        assertNull(sticker?.aiBy)
    }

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

    @Test fun recentChatNeedsSeparateJointConsentAndNewServer() {
        val chat = both.map { it.copy(mode = "recent") }
        val active = book.copy(conversation = true, permissions = chat)
        assertTrue(ChatUiState(memory = active).recentChat)
        assertFalse(ChatUiState(memory = active.copy(conversation = false)).recentChat)
        assertFalse(ChatUiState(memory = active.copy(bound = false)).recentChat)
        assertFalse(ChatUiState(memory = active.copy(permissions = chat.take(1))).recentChat)
        assertFalse(ChatUiState(memory = active.copy(permissions = both)).recentChat)
        assertEquals("scope-1", book.consent("recent", true).getValue("scope").jsonPrimitive.content)
        assertFalse(book.consent("recent", true, 100).containsKey("since"))
        val plain = Wire.ask("a", "第二个呢？", null)
        assertTrue(plain.containsKey("conversation"))
        assertFalse(plain.containsKey("recent"))
        assertTrue(Wire.ask("b", "聊到哪了？", null, recent = true).containsKey("recent"))
        for (frame in listOf(Wire.ask("c", "查一下", null, smart = "lookup", recent = true),
                Wire.ask("d", "几点？", "42", recent = true))) {
            assertFalse(frame.containsKey("conversation"))
            assertFalse(frame.containsKey("recent"))
        }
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
