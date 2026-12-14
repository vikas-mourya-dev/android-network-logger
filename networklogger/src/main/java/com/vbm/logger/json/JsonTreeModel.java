package com.vbm.logger.json;

import com.vbm.logger.util.JsonFormatter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Expand/collapse and search state for the JSON tree viewer, kept free of Android types so it
 * can be unit-tested. The viewer shows {@link #getVisibleNodes()} as rows: every node whose
 * ancestors are all expanded.
 */
public final class JsonTreeModel {

    public enum SearchScope { ALL, KEYS, VALUES }

    /** Bodies with at most this many nodes open fully expanded; bigger ones open at the top level. */
    static final int AUTO_EXPAND_LIMIT = 300;

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");

    private final JsonNode root;
    private final int nodeCount;
    private final List<JsonNode> visible = new ArrayList<>();
    private final List<JsonNode> matches = new ArrayList<>();
    private final Map<JsonNode, Boolean> matchSet = new IdentityHashMap<>();

    private String query = "";
    private String queryLower = "";
    private SearchScope scope = SearchScope.ALL;
    private int currentMatch = -1;

    public JsonTreeModel(JsonNode root) {
        this.root = root;
        this.nodeCount = countNodes(root);
        if (nodeCount <= AUTO_EXPAND_LIMIT) {
            setAllExpanded(root, true);
        } else {
            root.setExpanded(true);
        }
        rebuildVisible();
    }

    public JsonNode getRoot() {
        return root;
    }

    /** Total number of values in the body, containers included. */
    public int getNodeCount() {
        return nodeCount;
    }

    /** Rows to display, in document order. */
    public List<JsonNode> getVisibleNodes() {
        return Collections.unmodifiableList(visible);
    }

    public void expandAll() {
        setAllExpanded(root, true);
        rebuildVisible();
    }

    /** Collapses everything below the top level, so the root's own members stay listed. */
    public void collapseAll() {
        setAllExpanded(root, false);
        root.setExpanded(true);
        rebuildVisible();
    }

    /** Expands or collapses {@code node} and everything inside it. */
    public void setSubtreeExpanded(JsonNode node, boolean expanded) {
        setAllExpanded(node, expanded);
        rebuildVisible();
    }

    public void toggle(JsonNode node) {
        if (!node.isContainer() || node.getChildren().isEmpty()) {
            return;
        }
        node.setExpanded(!node.isExpanded());
        rebuildVisible();
    }

    /**
     * Finds every node whose key and/or primitive value contains {@code query} (case-insensitive)
     * and expands the path to each one. An empty query clears the search.
     */
    public void search(String query, SearchScope scope) {
        this.query = query == null ? "" : query.trim();
        this.queryLower = this.query.toLowerCase(Locale.ROOT);
        this.scope = scope;
        matches.clear();
        matchSet.clear();
        currentMatch = -1;

        if (!this.query.isEmpty()) {
            collectMatches(root);
            for (JsonNode match : matches) {
                expandAncestors(match);
            }
            currentMatch = matches.isEmpty() ? -1 : 0;
        }
        rebuildVisible();
    }

    public String getQuery() {
        return query;
    }

    public int getMatchCount() {
        return matches.size();
    }

    /** Zero-based index of the focused match, or -1 when there are none. */
    public int getCurrentMatchIndex() {
        return currentMatch;
    }

    /** Moves focus to the next match (wrapping) and returns its row position, or -1. */
    public int nextMatch() {
        return moveMatch(1);
    }

    /** Moves focus to the previous match (wrapping) and returns its row position, or -1. */
    public int previousMatch() {
        return moveMatch(-1);
    }

    /** Row position of the focused match, or -1. */
    public int getCurrentMatchPosition() {
        if (currentMatch < 0) {
            return -1;
        }
        return indexOfVisible(matches.get(currentMatch));
    }

    public boolean isMatch(JsonNode node) {
        return matchSet.containsKey(node);
    }

    public boolean isCurrentMatch(JsonNode node) {
        return currentMatch >= 0 && matches.get(currentMatch) == node;
    }

    /** Whether the search query should be highlighted in this node's key. */
    public boolean keyMatches(JsonNode node) {
        return !queryLower.isEmpty() && scope != SearchScope.VALUES && contains(node.getKey());
    }

    /** Whether the search query should be highlighted in this node's value. */
    public boolean valueMatches(JsonNode node) {
        return !queryLower.isEmpty() && scope != SearchScope.KEYS && !node.isContainer()
                && contains(node.getValue());
    }

    /** "{3 keys}" / "[12 items]", with "+" when the body was truncated inside it. */
    public static String summary(JsonNode node) {
        int count = node.getChildren().size();
        String plus = node.isIncomplete() ? "+" : "";
        if (node.getType() == JsonNode.Type.OBJECT) {
            return "{" + count + plus + (count == 1 && plus.isEmpty() ? " key}" : " keys}");
        }
        return "[" + count + plus + (count == 1 && plus.isEmpty() ? " item]" : " items]");
    }

    /**
     * JSONPath-style location of {@code node}, e.g. {@code $.data[1].address.city}; keys that
     * aren't plain identifiers use bracket notation: {@code $["content-type"]}.
     */
    public static String path(JsonNode node) {
        if (node.getParent() == null) {
            return "$";
        }
        StringBuilder segment = new StringBuilder();
        if (node.getKey() == null) {
            segment.append('[').append(node.getIndex()).append(']');
        } else if (IDENTIFIER.matcher(node.getKey()).matches()) {
            segment.append('.').append(node.getKey());
        } else {
            segment.append("[\"")
                    .append(node.getKey().replace("\\", "\\\\").replace("\"", "\\\""))
                    .append("\"]");
        }
        return path(node.getParent()) + segment;
    }

    /** What a long-press copies: decoded text for strings, formatted JSON for objects/arrays. */
    public static String copyText(JsonNode node) {
        if (node.getType() == JsonNode.Type.STRING) {
            return node.getValue();
        }
        if (node.isContainer()) {
            return JsonFormatter.beautify(node.getRawSource());
        }
        return node.getRawSource();
    }

    private int moveMatch(int step) {
        if (matches.isEmpty()) {
            return -1;
        }
        currentMatch = (currentMatch + step + matches.size()) % matches.size();
        JsonNode match = matches.get(currentMatch);
        // The user may have collapsed the path since searching.
        if (expandAncestors(match)) {
            rebuildVisible();
        }
        return indexOfVisible(match);
    }

    private int indexOfVisible(JsonNode node) {
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i) == node) {
                return i;
            }
        }
        return -1;
    }

    private boolean contains(String text) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(queryLower);
    }

    private void collectMatches(JsonNode node) {
        if (keyMatches(node) || valueMatches(node)) {
            matches.add(node);
            matchSet.put(node, Boolean.TRUE);
        }
        for (JsonNode child : node.getChildren()) {
            collectMatches(child);
        }
    }

    /** Returns true if any ancestor had to be expanded. */
    private static boolean expandAncestors(JsonNode node) {
        boolean changed = false;
        for (JsonNode p = node.getParent(); p != null; p = p.getParent()) {
            if (!p.isExpanded()) {
                p.setExpanded(true);
                changed = true;
            }
        }
        return changed;
    }

    private void rebuildVisible() {
        visible.clear();
        addVisible(root);
    }

    private void addVisible(JsonNode node) {
        visible.add(node);
        if (node.isExpanded()) {
            for (JsonNode child : node.getChildren()) {
                addVisible(child);
            }
        }
    }

    private static void setAllExpanded(JsonNode node, boolean expanded) {
        if (!node.isContainer()) {
            return;
        }
        node.setExpanded(expanded);
        for (JsonNode child : node.getChildren()) {
            setAllExpanded(child, expanded);
        }
    }

    private static int countNodes(JsonNode node) {
        int count = 1;
        for (JsonNode child : node.getChildren()) {
            count += countNodes(child);
        }
        return count;
    }
}
