package com.vbm.logger.json;

import com.vbm.logger.util.BodyTruncation;

import java.util.regex.Pattern;

/**
 * Parses a captured body into a {@link JsonNode} tree for the tree viewer.
 *
 * <p>A body cut short by {@link BodyTruncation} is still parsed: everything up to the cut becomes
 * the tree, and the values the cut went through are flagged {@link JsonNode#isIncomplete()}.
 */
public final class JsonTreeParser {

    /** Guards against stack overflow on pathologically deep input. */
    private static final int MAX_DEPTH = 500;

    private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?");

    /** Outcome of a parse: the tree, or null if the body isn't a JSON object/array. */
    public static final class Result {
        private final JsonNode root;
        private final boolean truncated;
        private final String truncationNote;

        Result(JsonNode root, boolean truncated, String truncationNote) {
            this.root = root;
            this.truncated = truncated;
            this.truncationNote = truncationNote;
        }

        public JsonNode getRoot() {
            return root;
        }

        public boolean isTruncated() {
            return truncated;
        }

        /** The "... [truncated, N chars total]" marker text, or null. */
        public String getTruncationNote() {
            return truncationNote;
        }
    }

    private static final class ParseError extends Exception {
        ParseError() {
            super(null, null, false, false);
        }
    }

    /** Thrown internally when a truncated body runs out mid-value. */
    private static final class EndOfInput extends Exception {
        EndOfInput() {
            super(null, null, false, false);
        }
    }

    private final String text;
    private final boolean truncated;
    private int pos;
    private long nextId;

    private JsonTreeParser(String text, boolean truncated) {
        this.text = text;
        this.truncated = truncated;
    }

    /** Parses {@code raw}; returns null when it isn't a JSON object or array. */
    public static Result parse(String raw) {
        if (raw == null) {
            return null;
        }
        int markerStart = BodyTruncation.markerStart(raw);
        boolean truncated = markerStart >= 0;
        String body = truncated ? raw.substring(0, markerStart) : raw;

        JsonTreeParser parser = new JsonTreeParser(body, truncated);
        JsonNode root = parser.parseRoot();
        if (root == null) {
            return null;
        }
        return new Result(root, truncated, truncated ? raw.substring(markerStart).trim() : null);
    }

    private JsonNode parseRoot() {
        skipWhitespace();
        if (pos >= text.length()) {
            return null;
        }
        char first = text.charAt(pos);
        if (first != '{' && first != '[') {
            return null;
        }
        JsonNode root = new JsonNode(nextId++, first == '{' ? JsonNode.Type.OBJECT : JsonNode.Type.ARRAY, null, -1, null);
        try {
            parseContainer(root);
            skipWhitespace();
            if (pos < text.length()) {
                return null; // Trailing content after the top-level value.
            }
        } catch (ParseError e) {
            return null;
        } catch (EndOfInput e) {
            if (!truncated) {
                return null; // Unclosed JSON that wasn't cut by the logger is malformed.
            }
            // Each level the cut went through has already flagged itself incomplete.
        }
        return root;
    }

    private void parseContainer(JsonNode node) throws ParseError, EndOfInput {
        if (node.getDepth() > MAX_DEPTH) {
            throw new ParseError();
        }
        int start = pos;
        boolean isObject = node.getType() == JsonNode.Type.OBJECT;
        char close = isObject ? '}' : ']';
        pos++; // Opening bracket.

        try {
            skipWhitespace();
            if (peek() == close) {
                pos++;
                node.setRawSource(text.substring(start, pos));
                return;
            }
            int index = 0;
            while (true) {
                skipWhitespace();
                String key = null;
                if (isObject) {
                    if (peek() != '"') {
                        throw new ParseError();
                    }
                    key = readString();
                    skipWhitespace();
                    if (peek() != ':') {
                        throw new ParseError();
                    }
                    pos++;
                    skipWhitespace();
                }
                parseValue(node, key, isObject ? -1 : index++);

                skipWhitespace();
                char c = peek();
                if (c == ',') {
                    pos++;
                } else if (c == close) {
                    pos++;
                    break;
                } else {
                    throw new ParseError();
                }
            }
            node.setRawSource(text.substring(start, pos));
        } catch (EndOfInput e) {
            node.setRawSource(text.substring(start));
            node.setIncomplete(true);
            throw e;
        }
    }

    private void parseValue(JsonNode parent, String key, int index) throws ParseError, EndOfInput {
        char c = peek();
        int start = pos;
        if (c == '{' || c == '[') {
            JsonNode child = new JsonNode(nextId++, c == '{' ? JsonNode.Type.OBJECT : JsonNode.Type.ARRAY, key, index, parent);
            parent.addChild(child);
            parseContainer(child);
            return;
        }
        if (c == '"') {
            JsonNode child = new JsonNode(nextId++, JsonNode.Type.STRING, key, index, parent);
            try {
                child.setValue(readString());
                child.setRawSource(text.substring(start, pos));
            } catch (EndOfInput e) {
                child.setValue(decodePartial(text.substring(start + 1)));
                child.setRawSource(text.substring(start));
                child.setIncomplete(true);
                parent.addChild(child);
                throw e;
            }
            parent.addChild(child);
            return;
        }

        int end = pos;
        while (end < text.length() && isLiteralChar(text.charAt(end))) {
            end++;
        }
        if (end == pos) {
            throw new ParseError();
        }
        String literal = text.substring(pos, end);
        boolean cutOff = end == text.length();
        JsonNode.Type type = literalType(literal);
        if (type == null && !(cutOff && truncated)) {
            throw new ParseError();
        }
        JsonNode child = new JsonNode(nextId++, type != null ? type : guessLiteralType(literal), key, index, parent);
        child.setValue(literal);
        child.setRawSource(literal);
        parent.addChild(child);
        pos = end;
        if (cutOff) {
            // The literal may continue past the cut ("12" of "12345"), so it can't be trusted.
            child.setIncomplete(true);
            throw new EndOfInput();
        }
    }

    /** Reads a quoted string starting at {@code pos} and returns its decoded contents. */
    private String readString() throws ParseError, EndOfInput {
        pos++; // Opening quote.
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= text.length()) {
                throw new EndOfInput();
            }
            char c = text.charAt(pos++);
            if (c == '"') {
                return sb.toString();
            }
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (pos >= text.length()) {
                throw new EndOfInput();
            }
            char e = text.charAt(pos++);
            switch (e) {
                case '"':
                case '\\':
                case '/':
                    sb.append(e);
                    break;
                case 'b':
                    sb.append('\b');
                    break;
                case 'f':
                    sb.append('\f');
                    break;
                case 'n':
                    sb.append('\n');
                    break;
                case 'r':
                    sb.append('\r');
                    break;
                case 't':
                    sb.append('\t');
                    break;
                case 'u':
                    if (pos + 4 > text.length()) {
                        throw new EndOfInput();
                    }
                    try {
                        sb.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                    } catch (NumberFormatException ex) {
                        throw new ParseError();
                    }
                    pos += 4;
                    break;
                default:
                    throw new ParseError();
            }
        }
    }

    /** Best-effort decode of a string the cut went through (no closing quote). */
    private static String decodePartial(String partial) {
        JsonTreeParser p = new JsonTreeParser("\"" + partial + "\"", true);
        try {
            return p.readString();
        } catch (ParseError | EndOfInput e) {
            return partial;
        }
    }

    private char peek() throws EndOfInput {
        if (pos >= text.length()) {
            throw new EndOfInput();
        }
        return text.charAt(pos);
    }

    private void skipWhitespace() {
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (c != ' ' && c != '\n' && c != '\r' && c != '\t') {
                return;
            }
            pos++;
        }
    }

    private static boolean isLiteralChar(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || c == '-' || c == '+' || c == '.';
    }

    private static JsonNode.Type literalType(String literal) {
        switch (literal) {
            case "true":
            case "false":
                return JsonNode.Type.BOOLEAN;
            case "null":
                return JsonNode.Type.NULL;
            default:
                return NUMBER.matcher(literal).matches() ? JsonNode.Type.NUMBER : null;
        }
    }

    /** Type for a literal cut off mid-way, e.g. "tr" or "1.2e". */
    private static JsonNode.Type guessLiteralType(String partial) {
        if ("true".startsWith(partial) || "false".startsWith(partial)) {
            return JsonNode.Type.BOOLEAN;
        }
        if ("null".startsWith(partial)) {
            return JsonNode.Type.NULL;
        }
        return JsonNode.Type.NUMBER;
    }
}
