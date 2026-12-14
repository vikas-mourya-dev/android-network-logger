package com.vbm.logger.json;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.vbm.logger.util.BodyTruncation;

import org.junit.Test;

import java.util.List;

public class JsonTreeParserTest {

    @Test
    public void parsesObjectsArraysAndPrimitives() {
        JsonTreeParser.Result result = JsonTreeParser.parse(
                "{\"id\": 12345678901234567890, \"price\": 1.10, \"ok\": true, \"none\": null,"
                        + " \"tags\": [\"a\", \"b\"], \"user\": {\"name\": \"Ann\"}}");
        JsonNode root = result.getRoot();

        assertEquals(JsonNode.Type.OBJECT, root.getType());
        assertFalse(result.isTruncated());
        List<JsonNode> members = root.getChildren();
        assertEquals(6, members.size());

        assertEquals("id", members.get(0).getKey());
        assertEquals(JsonNode.Type.NUMBER, members.get(0).getType());
        assertEquals("12345678901234567890", members.get(0).getValue());
        assertEquals("1.10", members.get(1).getValue());
        assertEquals(JsonNode.Type.BOOLEAN, members.get(2).getType());
        assertEquals(JsonNode.Type.NULL, members.get(3).getType());

        JsonNode tags = members.get(4);
        assertEquals(JsonNode.Type.ARRAY, tags.getType());
        assertEquals(1, tags.getChildren().get(1).getIndex());
        assertEquals("b", tags.getChildren().get(1).getValue());
        assertNull(tags.getChildren().get(1).getKey());

        JsonNode user = members.get(5);
        assertEquals("{\"name\": \"Ann\"}", user.getRawSource());
        assertEquals(2, user.getChildren().get(0).getDepth());
    }

    @Test
    public void decodesStringEscapesButKeepsRawSource() {
        JsonNode root = JsonTreeParser.parse("{\"s\":\"a\\/b \\\"q\\\" \\u00e9\\n\"}").getRoot();
        JsonNode s = root.getChildren().get(0);
        assertEquals("a/b \"q\" é\n", s.getValue());
        assertEquals("\"a\\/b \\\"q\\\" \\u00e9\\n\"", s.getRawSource());
    }

    @Test
    public void truncatedBody_keepsEverythingBeforeTheCut() {
        String raw = BodyTruncation.truncate("{\"items\":[{\"id\":1},{\"id\":2},{\"name\":\"long value\"}]}", 42);
        JsonTreeParser.Result result = JsonTreeParser.parse(raw);

        assertTrue(result.isTruncated());
        assertEquals("... [truncated, 51 chars total]", result.getTruncationNote());

        JsonNode root = result.getRoot();
        assertTrue(root.isIncomplete());
        JsonNode items = root.getChildren().get(0);
        assertTrue(items.isIncomplete());
        assertEquals(3, items.getChildren().size());
        assertFalse(items.getChildren().get(0).isIncomplete());

        JsonNode name = items.getChildren().get(2).getChildren().get(0);
        assertEquals("name", name.getKey());
        assertEquals("long ", name.getValue());
        assertTrue(name.isIncomplete());
    }

    @Test
    public void truncatedInsideAKey_dropsThePartialMember() {
        JsonNode root = JsonTreeParser.parse("{\"a\":1,\"na... [truncated, 20 chars total]").getRoot();
        assertEquals(1, root.getChildren().size());
        assertTrue(root.isIncomplete());
    }

    @Test
    public void returnsNullForNonJsonOrMalformedBodies() {
        assertNull(JsonTreeParser.parse(null));
        assertNull(JsonTreeParser.parse("hello"));
        assertNull(JsonTreeParser.parse("\"string\""));
        assertNull(JsonTreeParser.parse("{oops}"));
        assertNull(JsonTreeParser.parse("{\"a\" 1}"));
        assertNull(JsonTreeParser.parse("{\"a\":1"));
        assertNull(JsonTreeParser.parse("[1] [2]"));
        assertNull(JsonTreeParser.parse("[\"bad \\q escape\"]"));
    }

    @Test
    public void emptyContainers() {
        JsonNode root = JsonTreeParser.parse("{\"a\":{},\"b\":[ ]}").getRoot();
        assertEquals(0, root.getChildren().get(0).getChildren().size());
        assertEquals("[ ]", root.getChildren().get(1).getRawSource());
    }
}
