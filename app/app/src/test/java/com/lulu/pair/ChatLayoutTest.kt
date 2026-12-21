package com.lulu.pair

import androidx.compose.ui.text.AnnotatedString
import com.lulu.pair.ui.PairCodeGroups
import com.lulu.pair.ui.Stickers
import com.lulu.pair.ui.formatCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLayoutTest {
    @Test fun `分组只改变配对码显示且所有输入位置都能往返`() {
        val code = "K7M29PQAXR4T8WND3HFJ6LBC"
        for (length in 0..code.length) {
            val input = code.take(length)
            val result = PairCodeGroups.filter(AnnotatedString(input))
            assertEquals(formatCode(input), result.text.text)
            val offsets = result.offsetMapping
            for (cursor in 0..length) {
                val display = offsets.originalToTransformed(cursor)
                assertTrue(display in 0..result.text.length)
                assertEquals(cursor, offsets.transformedToOriginal(display))
            }
            for (cursor in 0..result.text.length) {
                assertEquals(result.text.text.take(cursor).count { it != ' ' }, offsets.transformedToOriginal(cursor))
            }
        }
    }

    @Test fun `表情宽高比和原图一致且不改变正方形默认值`() {
        assertEquals(554f / 340f, Stickers.aspectRatios.getValue("dance"), 0.001f)
        assertEquals(1f, Stickers.aspectRatios["wowowo"] ?: 1f)
        assertTrue(Stickers.aspectRatios.all { (id, ratio) -> id in Stickers.byId && ratio.isFinite() && ratio > 0 })
    }
}
