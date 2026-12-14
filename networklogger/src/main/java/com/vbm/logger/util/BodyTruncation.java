package com.vbm.logger.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Truncates captured bodies to the configured limit and recognizes the marker it appends, so the
 * viewer can still format the part that was kept (a cut-off JSON body is otherwise unparseable).
 */
public final class BodyTruncation {

    private static final Pattern MARKER = Pattern.compile("\\.\\.\\. \\[truncated, \\d+ chars total]$");

    private BodyTruncation() {
    }

    /** Returns {@code body} unchanged if it fits, otherwise its first {@code maxLength} chars plus a marker. */
    public static String truncate(String body, int maxLength) {
        if (body == null || maxLength <= 0 || body.length() <= maxLength) {
            return body;
        }
        int end = maxLength;
        // Never split a surrogate pair: half an emoji would render as a replacement character.
        if (Character.isHighSurrogate(body.charAt(end - 1))) {
            end--;
        }
        return body.substring(0, end) + "... [truncated, " + body.length() + " chars total]";
    }

    /** Index where the truncation marker starts in {@code body}, or -1 if it was not truncated. */
    public static int markerStart(String body) {
        if (body == null) {
            return -1;
        }
        Matcher matcher = MARKER.matcher(body);
        return matcher.find() ? matcher.start() : -1;
    }
}
