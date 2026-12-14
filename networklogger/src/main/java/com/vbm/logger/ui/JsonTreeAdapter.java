package com.vbm.logger.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.vbm.logger.R;
import com.vbm.logger.json.JsonNode;
import com.vbm.logger.json.JsonTreeModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Rows of the JSON tree viewer: one per visible {@link JsonNode}, with indent guides, a type
 * badge and syntax colors. Updates are diffed so expanding/collapsing animates rows in and out.
 */
class JsonTreeAdapter extends RecyclerView.Adapter<JsonTreeAdapter.NodeViewHolder> {

    interface Listener {
        void onNodeClick(JsonNode node, int position);

        void onNodeLongClick(JsonNode node);
    }

    /** Rebinds a row in place (text, highlight, chevron) without a cross-fade. */
    private static final Object PAYLOAD_REFRESH = new Object();

    /** Past this depth rows stop indenting further, so deep bodies keep room for text. */
    private static final int MAX_INDENT_LEVELS = 16;
    /** Above this many rows (old + new) diffing costs more than it's worth; rebind everything. */
    private static final int MAX_DIFF_ROWS = 2500;
    private static final long CHEVRON_ANIM_MS = 200;
    private static final long PULSE_ANIM_MS = 700;

    private final Listener listener;
    private final Colors colors;
    private final int startPx;
    private final int indentPx;
    private final int guideOffsetPx;
    private final List<JsonNode> rows = new ArrayList<>();
    private JsonTreeModel model;
    private long pulseNodeId = -1;

    JsonTreeAdapter(Context context, Listener listener) {
        this.listener = listener;
        this.colors = new Colors(context);
        float density = context.getResources().getDisplayMetrics().density;
        this.startPx = Math.round(6 * density);
        this.indentPx = Math.round(18 * density);
        this.guideOffsetPx = Math.round(10 * density); // Centre of the 20dp chevron.
        setHasStableIds(true);
    }

    /**
     * Re-reads the model's visible rows; call after any expand, collapse or search change.
     * Rows that appear or disappear are animated; rows that stay are rebound in place.
     */
    void refresh(JsonTreeModel model) {
        this.model = model;
        List<JsonNode> newRows = new ArrayList<>(model.getVisibleNodes());
        if (rows.isEmpty() || rows.size() + newRows.size() > MAX_DIFF_ROWS) {
            rows.clear();
            rows.addAll(newRows);
            notifyDataSetChanged();
            return;
        }
        List<JsonNode> oldRows = new ArrayList<>(rows);
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return oldRows.size();
            }

            @Override
            public int getNewListSize() {
                return newRows.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return oldRows.get(oldPosition) == newRows.get(newPosition);
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return false; // Highlight and expand state live outside the node list; always rebind.
            }

            @Override
            public Object getChangePayload(int oldPosition, int newPosition) {
                return PAYLOAD_REFRESH;
            }
        }, false);
        rows.clear();
        rows.addAll(newRows);
        diff.dispatchUpdatesTo(this);
    }

    /** Briefly flashes the row of {@code node} the next time it's bound (used for search hits). */
    void pulse(JsonNode node) {
        pulseNodeId = node.getId();
        int position = rows.indexOf(node);
        if (position >= 0) {
            notifyItemChanged(position, PAYLOAD_REFRESH);
        }
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public long getItemId(int position) {
        return rows.get(position).getId();
    }

    @NonNull
    @Override
    public NodeViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_json_node, parent, false);
        return new NodeViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull NodeViewHolder holder, int position) {
        bind(holder, rows.get(position), false);
    }

    @Override
    public void onBindViewHolder(@NonNull NodeViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (payloads.isEmpty()) {
            onBindViewHolder(holder, position);
        } else {
            bind(holder, rows.get(position), true);
        }
    }

    private void bind(NodeViewHolder holder, JsonNode node, boolean animate) {
        int levels = Math.min(node.getDepth(), MAX_INDENT_LEVELS);
        holder.guides.setup(levels, startPx, indentPx, guideOffsetPx, colors.guide);

        boolean expandable = node.isContainer() && !node.getChildren().isEmpty();
        holder.toggleIcon.setVisibility(expandable ? View.VISIBLE : View.INVISIBLE);
        float rotation = node.isExpanded() ? 0f : -90f;
        holder.toggleIcon.animate().cancel();
        if (animate && holder.toggleIcon.getRotation() != rotation) {
            holder.toggleIcon.animate()
                    .rotation(rotation)
                    .setDuration(CHEVRON_ANIM_MS)
                    .setInterpolator(new FastOutSlowInInterpolator())
                    .start();
        } else {
            holder.toggleIcon.setRotation(rotation);
        }

        bindBadge(holder.badge, node);
        holder.text.setText(buildText(node));
        bindBackground(holder, node);

        holder.itemView.setOnClickListener(v -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) {
                listener.onNodeClick(rows.get(position), position);
            }
        });
        holder.itemView.setOnLongClickListener(v -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) {
                listener.onNodeLongClick(rows.get(position));
            }
            return true;
        });
    }

    private void bindBackground(NodeViewHolder holder, JsonNode node) {
        if (holder.pulse != null) {
            holder.pulse.cancel();
            holder.pulse = null;
        }
        int resting = model.isCurrentMatch(node) ? colors.currentRow : 0x00FFFFFF;
        if (node.getId() != pulseNodeId) {
            holder.itemView.setBackgroundColor(resting);
            return;
        }
        pulseNodeId = -1;
        ValueAnimator pulse = ValueAnimator.ofObject(new ArgbEvaluator(), colors.pulse, resting);
        pulse.setDuration(PULSE_ANIM_MS);
        pulse.setInterpolator(new FastOutSlowInInterpolator());
        pulse.addUpdateListener(a -> holder.itemView.setBackgroundColor((Integer) a.getAnimatedValue()));
        holder.pulse = pulse;
        pulse.start();
    }

    private void bindBadge(TextView badge, JsonNode node) {
        String glyph;
        int bg;
        int fg;
        switch (node.getType()) {
            case OBJECT:
                glyph = "{}";
                bg = colors.objectBg;
                fg = colors.objectFg;
                break;
            case ARRAY:
                glyph = "[]";
                bg = colors.arrayBg;
                fg = colors.arrayFg;
                break;
            case STRING:
                glyph = "ab";
                bg = colors.stringBg;
                fg = colors.stringFg;
                break;
            case NUMBER:
                glyph = "#";
                bg = colors.numberBg;
                fg = colors.numberFg;
                break;
            case BOOLEAN:
                glyph = "T/F";
                bg = colors.boolBg;
                fg = colors.boolFg;
                break;
            case NULL:
            default:
                glyph = "∅"; // ∅
                bg = colors.nullBg;
                fg = colors.nullFg;
                break;
        }
        badge.setText(glyph);
        badge.setTextColor(fg);
        badge.setBackgroundTintList(ColorStateList.valueOf(bg));
        badge.setContentDescription(node.getType().name().toLowerCase(Locale.ROOT));
    }

    private CharSequence buildText(JsonNode node) {
        SpannableStringBuilder sb = new SpannableStringBuilder();

        if (node.getKey() != null) {
            append(sb, node.getKey(), colors.key, model.keyMatches(node));
            append(sb, ": ", colors.meta, false);
        } else if (node.getIndex() >= 0) {
            append(sb, String.valueOf(node.getIndex()), colors.meta, false);
            append(sb, ": ", colors.meta, false);
        } else {
            append(sb, "root ", colors.meta, false);
        }

        boolean highlightValue = model.valueMatches(node);
        switch (node.getType()) {
            case OBJECT:
            case ARRAY:
                append(sb, JsonTreeModel.summary(node), colors.meta, false);
                break;
            case STRING:
                append(sb, "\"", colors.string, false);
                append(sb, escapeForDisplay(node.getValue()), colors.string, highlightValue);
                if (!node.isIncomplete()) {
                    append(sb, "\"", colors.string, false);
                }
                break;
            case NUMBER:
                append(sb, node.getValue(), colors.number, highlightValue);
                break;
            case BOOLEAN:
                append(sb, node.getValue(), colors.bool, highlightValue);
                break;
            case NULL:
                int start = sb.length();
                append(sb, node.getValue(), colors.nullValue, highlightValue);
                sb.setSpan(new StyleSpan(Typeface.ITALIC), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                break;
        }

        if (node.isIncomplete() && !node.isContainer()) {
            append(sb, " …truncated", colors.meta, false);
        }
        return sb;
    }

    private void append(SpannableStringBuilder sb, String text, int color, boolean highlight) {
        int start = sb.length();
        sb.append(text);
        sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (highlight) {
            highlightOccurrences(sb, start, text);
        }
    }

    private void highlightOccurrences(SpannableStringBuilder sb, int offset, String text) {
        String query = model.getQuery().toLowerCase(Locale.ROOT);
        String lower = text.toLowerCase(Locale.ROOT);
        if (query.isEmpty() || lower.length() != text.length()) {
            return; // Lower-casing changed the length (rare scripts): offsets wouldn't line up.
        }
        int from = 0;
        int at;
        while ((at = lower.indexOf(query, from)) >= 0) {
            sb.setSpan(new BackgroundColorSpan(colors.highlight), offset + at, offset + at + query.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            from = at + query.length();
        }
    }

    /** Keeps each string on its own row: control characters are shown as their JSON escapes. */
    private static String escapeForDisplay(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            String replacement;
            switch (c) {
                case '\n':
                    replacement = "\\n";
                    break;
                case '\r':
                    replacement = "\\r";
                    break;
                case '\t':
                    replacement = "\\t";
                    break;
                default:
                    replacement = null;
            }
            if (replacement != null && out == null) {
                out = new StringBuilder(value.length() + 8).append(value, 0, i);
            }
            if (out != null) {
                if (replacement != null) {
                    out.append(replacement);
                } else {
                    out.append(c);
                }
            }
        }
        return out == null ? value : out.toString();
    }

    static class NodeViewHolder extends RecyclerView.ViewHolder {
        final IndentGuideView guides;
        final ImageView toggleIcon;
        final TextView badge;
        final TextView text;
        ValueAnimator pulse;

        NodeViewHolder(@NonNull View itemView) {
            super(itemView);
            guides = itemView.findViewById(R.id.view_indent_guides);
            toggleIcon = itemView.findViewById(R.id.icon_toggle);
            badge = itemView.findViewById(R.id.text_type_badge);
            text = itemView.findViewById(R.id.text_node);
        }
    }

    private static final class Colors {
        final int key;
        final int string;
        final int number;
        final int bool;
        final int nullValue;
        final int meta;
        final int highlight;
        final int currentRow;
        final int pulse;
        final int guide;
        final int objectBg;
        final int objectFg;
        final int arrayBg;
        final int arrayFg;
        final int stringBg;
        final int stringFg;
        final int numberBg;
        final int numberFg;
        final int boolBg;
        final int boolFg;
        final int nullBg;
        final int nullFg;

        Colors(Context context) {
            key = color(context, R.color.nl_json_key);
            string = color(context, R.color.nl_json_string);
            number = color(context, R.color.nl_json_number);
            bool = color(context, R.color.nl_json_boolean);
            nullValue = color(context, R.color.nl_json_null);
            meta = color(context, R.color.nl_json_meta);
            highlight = color(context, R.color.nl_search_highlight);
            currentRow = color(context, R.color.nl_search_current_row);
            pulse = color(context, R.color.nl_match_pulse);
            guide = color(context, R.color.nl_indent_guide);
            objectBg = color(context, R.color.nl_badge_object_bg);
            objectFg = color(context, R.color.nl_badge_object_fg);
            arrayBg = color(context, R.color.nl_badge_array_bg);
            arrayFg = color(context, R.color.nl_badge_array_fg);
            stringBg = color(context, R.color.nl_badge_string_bg);
            stringFg = color(context, R.color.nl_badge_string_fg);
            numberBg = color(context, R.color.nl_badge_number_bg);
            numberFg = color(context, R.color.nl_badge_number_fg);
            boolBg = color(context, R.color.nl_badge_boolean_bg);
            boolFg = color(context, R.color.nl_badge_boolean_fg);
            nullBg = color(context, R.color.nl_badge_null_bg);
            nullFg = color(context, R.color.nl_badge_null_fg);
        }

        private static int color(Context context, int res) {
            return ContextCompat.getColor(context, res);
        }
    }
}
