package com.vbm.logger.util;

import java.util.regex.Pattern;

/**
 * Detects and reformats JSON request/response bodies for display; a no-op for non-JSON text.
 *
 * <p>Works on the text itself instead of parsing into {@code org.json} objects, so the output is
 * the body exactly as sent, only re-indented: numbers keep every digit (no {@code long}/{@code
 * double} rounding), strings keep their original escapes ({@code /} is never rewritten as
 * {@code \/}), and key order is untouched. A body cut off by {@link BodyTruncation} is still
 * formatted up to the cut, with the truncation marker kept at the end.
 */
public final class JsonFormatter {

    private static final String INDENT = "  ";

    private static final Pattern NUMBER = Pattern.compile("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?");

    private JsonFormatter() {
    }

    /** Whether {@code raw} is a JSON object or array (or a truncated prefix of one). */
    public static boolean isJson(String raw) {
        return format(raw, true) != null;
    }

    /** Indented with two spaces per level; returns {@code raw} unchanged if it isn't JSON. */
    public static String beautify(String raw) {
        String formatted = format(raw, true);
        return formatted != null ? formatted : raw;
    }

    /** All insignificant whitespace removed; returns {@code raw} unchanged if it isn't JSON. */
    public static String minify(String raw) {
        String formatted = format(raw, false);
        return formatted != null ? formatted : raw;
    }

    private static String format(String raw, boolean pretty) {
        if (raw == null) {
            return null;
        }
        int markerStart = BodyTruncation.markerStart(raw);
        boolean truncated = markerStart >= 0;
        String body = truncated ? raw.substring(0, markerStart) : raw;

        String formatted = reformat(body, pretty, truncated);
        if (formatted == null) {
            return null;
        }
        if (!truncated) {
            return formatted;
        }
        return formatted + (pretty ? "\n" : " ") + raw.substring(markerStart);
    }

    /**
     * Re-emits {@code body} with normalized whitespace, or returns null if it isn't a JSON
     * object/array. With {@code incomplete}, input that simply stops mid-value (open strings,
     * unclosed brackets, a partial literal) is accepted and formatted as far as it goes.
     */
    private static String reformat(String body, boolean pretty, boolean incomplete) {
        int length = body.length();
        StringBuilder out = new StringBuilder(length + (pretty ? length / 4 : 0));
        StringBuilder stack = new StringBuilder();
        boolean started = false;
        boolean rootClosed = false;
        boolean inString = false;
        boolean escaped = false;

        int i = 0;
        while (i < length) {
            char c = body.charAt(i);

            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                i++;
                continue;
            }

            if (isWhitespace(c)) {
                i++;
                continue;
            }
            if (rootClosed) {
                return null; // Trailing content after the top-level value.
            }
            if (!started) {
                if (c != '{' && c != '[') {
                    return null; // Only objects and arrays get formatted.
                }
                started = true;
            }

            switch (c) {
                case '"':
                    inString = true;
                    out.append(c);
                    i++;
                    break;

                case '{':
                case '[': {
                    char close = c == '{' ? '}' : ']';
                    int next = skipWhitespace(body, i + 1);
                    if (next < length && body.charAt(next) == close) {
                        out.append(c).append(close); // Keep empty containers on one line.
                        i = next + 1;
                        rootClosed = stack.length() == 0;
                        break;
                    }
                    stack.append(c);
                    out.append(c);
                    newline(out, pretty, stack.length());
                    i++;
                    break;
                }

                case '}':
                case ']': {
                    int top = stack.length() - 1;
                    if (top < 0 || stack.charAt(top) != (c == '}' ? '{' : '[')) {
                        return null;
                    }
                    stack.setLength(top);
                    newline(out, pretty, top);
                    out.append(c);
                    rootClosed = top == 0;
                    i++;
                    break;
                }

                case ',':
                    if (stack.length() == 0) {
                        return null;
                    }
                    out.append(c);
                    newline(out, pretty, stack.length());
                    i++;
                    break;

                case ':':
                    if (stack.length() == 0 || stack.charAt(stack.length() - 1) != '{') {
                        return null;
                    }
                    out.append(pretty ? ": " : ":");
                    i++;
                    break;

                default: {
                    int end = i;
                    while (end < length && isLiteralChar(body.charAt(end))) {
                        end++;
                    }
                    if (end == i) {
                        return null; // A character that can't appear in JSON here.
                    }
                    String literal = body.substring(i, end);
                    boolean cutOff = incomplete && end == length;
                    if (!cutOff && !isLiteral(literal)) {
                        return null;
                    }
                    out.append(literal);
                    i = end;
                    break;
                }
            }
        }

        boolean complete = rootClosed && !inString;
        if (!started || (!complete && !incomplete)) {
            return null;
        }
        return out.toString();
    }

    private static void newline(StringBuilder out, boolean pretty, int depth) {
        if (!pretty) {
            return;
        }
        out.append('\n');
        for (int d = 0; d < depth; d++) {
            out.append(INDENT);
        }
    }

    private static int skipWhitespace(String s, int from) {
        int i = from;
        while (i < s.length() && isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean isWhitespace(char c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }

    private static boolean isLiteralChar(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || c == '-' || c == '+' || c == '.';
    }

    private static boolean isLiteral(String token) {
        return "true".equals(token) || "false".equals(token) || "null".equals(token)
                || NUMBER.matcher(token).matches();
    }
}
