package com.vbm.logger.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class JsonFormatterTest {

    @Test
    public void beautify_indentsObjectsAndArrays() {
        String raw = "{\"a\":1,\"b\":[true,null],\"c\":{\"d\":\"x\"}}";
        String expected = "{\n"
                + "  \"a\": 1,\n"
                + "  \"b\": [\n"
                + "    true,\n"
                + "    null\n"
                + "  ],\n"
                + "  \"c\": {\n"
                + "    \"d\": \"x\"\n"
                + "  }\n"
                + "}";
        assertEquals(expected, JsonFormatter.beautify(raw));
    }

    @Test
    public void minify_removesWhitespaceOutsideStrings() {
        String raw = "{\n  \"a b\" : [ 1 , 2 ],\n  \"c\" : \"  keep  \"\n}";
        assertEquals("{\"a b\":[1,2],\"c\":\"  keep  \"}", JsonFormatter.minify(raw));
    }

    @Test
    public void beautify_keepsSlashesUnescaped() {
        String raw = "{\"url\":\"https://example.com/a/b\"}";
        assertEquals("{\n  \"url\": \"https://example.com/a/b\"\n}", JsonFormatter.beautify(raw));
    }

    @Test
    public void beautify_keepsNumbersExactlyAsSent() {
        String raw = "{\"id\":12345678901234567890,\"price\":1.10,\"tiny\":1e-7}";
        String minified = JsonFormatter.minify(JsonFormatter.beautify(raw));
        assertEquals(raw, minified);
    }

    @Test
    public void beautify_keepsEscapesAndBracketsInsideStrings() {
        String raw = "{\"s\":\"a \\\"quoted\\\" {not: [json]} \\u00e9 \\\\\"}";
        assertEquals(raw, JsonFormatter.minify(JsonFormatter.beautify(raw)));
        assertTrue(JsonFormatter.beautify(raw).contains("\\u00e9"));
    }

    @Test
    public void beautify_keepsEmptyContainersOnOneLine() {
        assertEquals("{\n  \"a\": {},\n  \"b\": []\n}", JsonFormatter.beautify("{\"a\":{ },\"b\":[\n]}"));
        assertEquals("[]", JsonFormatter.beautify(" [ ] "));
    }

    @Test
    public void truncatedBody_isFormattedUpToTheCutAndKeepsMarker() {
        String raw = BodyTruncation.truncate("{\"items\":[{\"id\":1},{\"id\":2},{\"name\":\"long value\"}]}", 30);
        assertTrue(JsonFormatter.isJson(raw));

        String beautified = JsonFormatter.beautify(raw);
        assertTrue(beautified.startsWith("{\n  \"items\": [\n    {\n      \"id\": 1\n    },"));
        assertTrue(beautified.endsWith("\n... [truncated, 51 chars total]"));

        assertEquals("{\"items\":[{\"id\":1},{\"id\":2},{\" ... [truncated, 51 chars total]",
                JsonFormatter.minify(raw));
    }

    @Test
    public void truncatedBody_cutInsideALiteralIsAccepted() {
        String raw = "{\"ok\":tr... [truncated, 11 chars total]";
        assertTrue(JsonFormatter.isJson(raw));
    }

    @Test
    public void isJson_rejectsNonJson() {
        assertFalse(JsonFormatter.isJson(null));
        assertFalse(JsonFormatter.isJson(""));
        assertFalse(JsonFormatter.isJson("hello"));
        assertFalse(JsonFormatter.isJson("<html></html>"));
        assertFalse(JsonFormatter.isJson("\"just a string\""));
        assertFalse(JsonFormatter.isJson("42"));
    }

    @Test
    public void isJson_rejectsMalformedBodiesThatOnlyLookLikeJson() {
        assertFalse(JsonFormatter.isJson("{oops}"));
        assertFalse(JsonFormatter.isJson("{\"a\":1]"));
        assertFalse(JsonFormatter.isJson("{\"a\":1"));
        assertFalse(JsonFormatter.isJson("{\"a\":\"unterminated}"));
        assertFalse(JsonFormatter.isJson("{} {}"));
        assertFalse(JsonFormatter.isJson("[1, 01]"));
    }

    @Test
    public void nonJson_isReturnedUnchanged() {
        assertEquals("plain text", JsonFormatter.beautify("plain text"));
        assertEquals("{oops}", JsonFormatter.minify("{oops}"));
    }

    @Test
    public void truncate_leavesShortBodiesAloneAndNeverSplitsSurrogatePairs() {
        assertEquals("abc", BodyTruncation.truncate("abc", 10));
        assertEquals("abc", BodyTruncation.truncate("abc", 0));

        String emoji = "ab😀cd"; // "ab😀cd": the emoji is chars 2-3.
        assertEquals("ab... [truncated, 6 chars total]", BodyTruncation.truncate(emoji, 3));
    }
}
