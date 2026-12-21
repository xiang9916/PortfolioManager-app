package io.portfoliomanager.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class SimpleJsonTest {
    @Test
    fun parseAndStringifyRoundTripScalarsAndEscapes() {
        val source = "{\"text\":\"line1\\nline2 \\\"quoted\\\" \\\\ slash \\/ tab\\t snow \\u2603\",\"neg\":-12.5,\"sci\":6.02e2,\"zero\":0,\"flag\":true,\"none\":null}"
        val parsed = SimpleJson.parse(source)
        val obj = parsed.obj()!!
        assertEquals("line1\nline2 \"quoted\" \\ slash / tab\t snow \u2603", obj.str("text"))
        assertEquals(-12.5, obj.dbl("neg")!!, 0.0)
        assertEquals(602.0, obj.dbl("sci")!!, 0.0)
        assertEquals(0L, obj.lng("zero"))
        assertEquals(JsonValue.JsonBool(true), obj.entries["flag"])
        assertEquals(JsonValue.JsonNull, obj.entries["none"])
        assertNull(obj.str("none"))
        val encoded = SimpleJson.stringify(parsed, pretty = false)
        assertEquals(parsed, SimpleJson.parse(encoded))
        assertTrue(encoded.contains("\\\"quoted\\\""))
        assertFalse(encoded.contains("\\u2603"))
    }

    @Test
    fun stringifySortsKeysAndUsesTwoSpaceIndentAndIntegerNumbers() {
        val value = jsonObject(
            "z" to jsonArray(JsonValue.JsonNumber("2.0", 2.0, null), JsonValue.JsonString("x")),
            "a" to JsonValue.JsonNumber("1", 1.0, 1L),
            "m" to jsonObject("b" to JsonValue.JsonBool(false), "a" to JsonValue.JsonNull),
        )
        val pretty = SimpleJson.stringify(value)
        assertEquals(
            "{\n" +
                "  \"a\": 1,\n" +
                "  \"m\": {\n" +
                "    \"a\": null,\n" +
                "    \"b\": false\n" +
                "  },\n" +
                "  \"z\": [\n" +
                "    2,\n" +
                "    \"x\"\n" +
                "  ]\n" +
                "}",
            pretty,
        )
        val unsorted = SimpleJson.stringify(jsonObject("b" to JsonValue.JsonNumber("1", 1.0, 1L), "a" to JsonValue.JsonNumber("2", 2.0, 2L)), pretty = false, sortKeys = false)
        assertEquals("{\"b\":1,\"a\":2}", unsorted)
        assertEquals("[]", SimpleJson.stringify(JsonValue.JsonArray(emptyList()), pretty = true))
        assertEquals("{}", SimpleJson.stringify(JsonValue.JsonObject(emptyMap()), pretty = true))
    }

    @Test
    fun parseHandlesUnicodeSurrogatesNumbersAndWhitespace() {
        val parsed = SimpleJson.parse(" \r\n\t [ \"\\ud83d\\ude00\", 1e-3, -0, 9223372036854775807 ] \n")
        val arr = parsed.arr()!!
        assertEquals("\uD83D\uDE00", arr.items[0].str())
        assertEquals(0.001, arr.items[1].dbl()!!, 0.0)
        assertEquals(0L, arr.items[2].lng())
        assertEquals(-0.0, arr.items[2].dbl()!!, 0.0)
        assertEquals(9223372036854775807L, arr.items[3].lng())
    }

    @Test
    fun rejectsIllegalJsonWithClearIllegalArgumentException() {
        val invalid = listOf(
            "", "   ", "{", "[] trailing", "{1:2}", "{'a':1}", "{\"a\":}",
            "[1,]", "{\"a\":1,}", "[1 2]", "01", "+1", ".5", "1.", "1e",
            "\"unterminated", "\"bad\\xescape\"", "\"\\u12zz\"", "\"line\nbreak\"",
            "tru", "nul", "NaN", "Infinity", "-Infinity", "[1,,2]",
        )
        for (text in invalid) {
            try {
                SimpleJson.parse(text)
                throw AssertionError("expected failure for: $text")
            } catch (e: IllegalArgumentException) {
                assertTrue("message should be non-empty for: $text", e.message!!.isNotBlank())
            }
        }
        try {
            SimpleJson.parse("[1] extra")
            throw AssertionError("trailing input accepted")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("index", ignoreCase = true) || e.message!!.contains("trailing", ignoreCase = true))
        }
    }

    @Test
    fun objectReadersAreTypeSafeAndNullWhenMissingOrWrongType() {
        val obj = SimpleJson.parse("{\"s\":\"ok\",\"n\":4,\"d\":1.25,\"b\":true,\"a\":[],\"o\":{}}").obj()!!
        assertEquals("ok", obj.str("s"))
        assertEquals(4L, obj.lng("n"))
        assertEquals(1.25, obj.dbl("d")!!, 0.0)
        assertEquals(true, obj.bool("b"))
        assertEquals(0, obj.arr("a")!!.items.size)
        assertEquals(0, obj.obj("o")!!.entries.size)
        assertNull(obj.str("n"))
        assertNull(obj.dbl("s"))
        assertNull(obj.lng("b"))
        assertNull(obj.bool("missing"))
        assertNull(obj.arr("missing"))
        assertNull(obj.obj("s"))
        assertNull(JsonValue.JsonNull.obj())
        assertNull(JsonValue.JsonString("x").arr())
    }
}
