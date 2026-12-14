package com.vbm.logger.json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One value in a parsed JSON body. Keeps the exact source text it came from, so numbers and
 * strings are shown (and copied) exactly as sent rather than as a parser re-serialized them.
 */
public final class JsonNode {

    public enum Type { OBJECT, ARRAY, STRING, NUMBER, BOOLEAN, NULL }

    private final long id;
    private final Type type;
    private final String key;
    private final int index;
    private final int depth;
    private final JsonNode parent;
    private final List<JsonNode> children;

    private String value;
    private String rawSource;
    private boolean incomplete;
    private boolean expanded;

    JsonNode(long id, Type type, String key, int index, JsonNode parent) {
        this.id = id;
        this.type = type;
        this.key = key;
        this.index = index;
        this.parent = parent;
        this.depth = parent == null ? 0 : parent.depth + 1;
        this.children = isContainer(type) ? new ArrayList<>() : Collections.emptyList();
    }

    private static boolean isContainer(Type type) {
        return type == Type.OBJECT || type == Type.ARRAY;
    }

    /** Unique within one parsed tree; used as a stable RecyclerView item id. */
    public long getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public boolean isContainer() {
        return isContainer(type);
    }

    /** The member name when this node is inside an object; null for the root and array items. */
    public String getKey() {
        return key;
    }

    /** Position inside the parent array, or -1 when the parent isn't an array. */
    public int getIndex() {
        return index;
    }

    public int getDepth() {
        return depth;
    }

    public JsonNode getParent() {
        return parent;
    }

    public List<JsonNode> getChildren() {
        return children;
    }

    /**
     * Display value for primitives: the decoded text for strings, the literal as written for
     * numbers/booleans/null. Null for objects and arrays.
     */
    public String getValue() {
        return value;
    }

    /** This node's exact text in the original body (cut short if the body was truncated). */
    public String getRawSource() {
        return rawSource;
    }

    /** True when the body was truncated before this value ended. */
    public boolean isIncomplete() {
        return incomplete;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean expanded) {
        this.expanded = expanded;
    }

    void addChild(JsonNode child) {
        children.add(child);
    }

    void setValue(String value) {
        this.value = value;
    }

    void setRawSource(String rawSource) {
        this.rawSource = rawSource;
    }

    void setIncomplete(boolean incomplete) {
        this.incomplete = incomplete;
    }
}
