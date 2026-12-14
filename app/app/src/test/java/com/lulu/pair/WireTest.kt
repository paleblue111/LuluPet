package com.lulu.pair

import com.lulu.pair.data.LocationPoint
import com.lulu.pair.data.Message
import com.lulu.pair.data.MsgKind
import com.lulu.pair.data.StickerSearch
import com.lulu.pair.data.Wire
import com.lulu.pair.ui.Stickers as UiStickers
import com.lulu.pair.ui.formatCode
import com.lulu.pair.ui.isValidCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 纯逻辑单测：和服务端 / 原项目的规则对齐。 */
class WireTest {

    @Test
    fun `文字按 UTF-16 截断，不切开 emoji`() {
        assertEquals(500, Wire.clampText("a".repeat(600)).length)
        val cut = Wire.clampText("😀".repeat(300))   // 600 个 code unit
        assertEquals(500, cut.length)
        assertFalse(cut.last().isHighSurrogate())
    }

    @Test
    fun `id 字段超长视为无效`() {
        assertNull(Wire.clampField("x".repeat(65)))
        assertEquals("hug", Wire.clampField("hug"))
        assertNull(Wire.clampField(""))
    }

    @Test
    fun `解析服务器消息，缺字段不崩`() {
        val raw = """{"id":"7","from":"lumei","kind":"text","ts":1700000000000,"text":"你好"}"""
        val m = Wire.message(Wire.json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonObject)!!
        assertEquals("lumei", m.from)
        assertEquals(MsgKind.TEXT, m.kind)
        assertEquals("你好", m.text)

        assertNull(Wire.message(kotlinx.serialization.json.JsonObject(emptyMap())))
    }

    @Test
    fun `发出去的帧只带该有的字段`() {
        val frame = Wire.outgoing(Message(from = "lulu", kind = MsgKind.TEXT, ts = 1, text = " hi "))
        assertEquals("text", frame["kind"]!!.toString().trim('"'))
        assertTrue(frame.containsKey("text"))
        assertFalse(frame.containsKey("stickerId"))
    }

    @Test
    fun `发送帧保留顶层 clientId 并将消息放进 msg`() {
        val base = Message(from = "lulu", kind = MsgKind.TEXT, ts = 1)
        for (msg in listOf(
            base.copy(text = "你好"),
            base.copy(kind = MsgKind.STICKER, stickerId = "hug"),
            base.copy(kind = MsgKind.HEART),
            base.copy(kind = MsgKind.REMIND, remind = "water"),
            base.copy(kind = MsgKind.ACK, ackOf = "1", answer = "done"),
        )) {
            val frame = Wire.send("c1", msg)
            assertEquals(setOf("t", "clientId", "msg"), frame.keys)
            assertEquals("\"send\"", frame["t"].toString())
            assertEquals("\"c1\"", frame["clientId"].toString())
            assertEquals(Wire.outgoing(msg), frame["msg"])
        }
    }

    @Test
    fun `位置请求不含坐标，快照能解码并拒绝越界经纬度`() {
        val point = LocationPoint(30.12, 120.34, 12.5f, 12345L)
        val request = Message(from = "lulu", kind = MsgKind.LOCATION_REQUEST, ts = 1, location = point)
        assertEquals(setOf("kind"), Wire.outgoing(request).keys)
        val snapshot = Wire.outgoing(request.copy(kind = MsgKind.LOCATION))
        fun decode(lat: Double) = Wire.message(kotlinx.serialization.json.JsonObject(snapshot + mapOf(
            "from" to kotlinx.serialization.json.JsonPrimitive("lulu"),
            "ts" to kotlinx.serialization.json.JsonPrimitive(1),
            "lat" to kotlinx.serialization.json.JsonPrimitive(lat),
        )))
        assertEquals(point, decode(point.lat)?.location)
        assertNull(decode(91.0))
    }

    @Test
    fun `配对码每 4 位一组，只留合法字符`() {
        assertEquals("K7M2 9PQA", formatCode("k7m2-9pqa"))
        assertEquals("", formatCode("IO01"))   // 易混字符被滤掉
        assertTrue(isValidCode("K7M2 9PQA XR4T 8WND 3HFJ 6LBC"))
        assertFalse(isValidCode("K7M2"))
    }

    @Test
    fun `搜表情：全拼和首字母都能搜到`() {
        val groups = UiStickers.groupTitles
        val bb = StickerSearch.search("bb", UiStickers.all, groups)!!
        assertTrue(bb.any { it.id == "hug" })
        val baobao = StickerSearch.search("baobao", UiStickers.all, groups)!!
        assertEquals("hug", baobao.first().id)
        val xnl = StickerSearch.search("xnl", UiStickers.all, groups)!!
        assertEquals("missyou", xnl.first().id)
        assertNull(StickerSearch.search("  ", UiStickers.all, groups))
    }
}
