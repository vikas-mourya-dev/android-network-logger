package com.vbm.logger.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.LinearSmoothScroller;
import androidx.recyclerview.widget.RecyclerView;
import androidx.transition.AutoTransition;
import androidx.transition.TransitionManager;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.vbm.logger.NetworkLogger;
import com.vbm.logger.R;
import com.vbm.logger.data.entity.NetworkLogEntity;
import com.vbm.logger.json.JsonNode;
import com.vbm.logger.json.JsonTreeModel;
import com.vbm.logger.json.JsonTreeParser;
import com.vbm.logger.util.AppExecutors;
import com.vbm.logger.util.JsonFormatter;

import java.util.Locale;

/**
 * Full-screen, collapsible tree view of one log's request or response JSON, with
 * expand/collapse all, search over keys and/or values, and per-node copy actions.
 */
public class JsonTreeActivity extends AppCompatActivity implements JsonTreeAdapter.Listener {

    private static final String EXTRA_LOG_ID = "extra_log_id";
    private static final String EXTRA_IS_REQUEST = "extra_is_request";
    private static final long SEARCH_DEBOUNCE_MS = 250;
    /** Jumps further than this many rows scroll instantly; nearer ones glide. */
    private static final int SMOOTH_SCROLL_MAX_ROWS = 40;

    public static Intent newIntent(Context context, long logId, boolean isRequest) {
        Intent intent = new Intent(context, JsonTreeActivity.class);
        intent.putExtra(EXTRA_LOG_ID, logId);
        intent.putExtra(EXTRA_IS_REQUEST, isRequest);
        return intent;
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable searchRunnable = this::runSearch;

    private JsonTreeModel model;
    private JsonTreeAdapter adapter;
    private LinearLayoutManager layoutManager;
    private String rawBody;

    private ViewGroup root;
    private Toolbar toolbar;
    private RecyclerView recycler;
    private EditText searchInput;
    private ChipGroup scopeGroup;
    private TextView matchCount;
    private ImageButton previousButton;
    private ImageButton nextButton;
    private View truncatedBanner;
    private TextView truncatedText;
    private View stateLayout;
    private View progress;
    private Menu menu;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_json_tree);

        boolean isRequest = getIntent().getBooleanExtra(EXTRA_IS_REQUEST, false);
        root = findViewById(R.id.layout_root);
        toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(isRequest ? "Request JSON" : "Response JSON");
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());

        recycler = findViewById(R.id.recycler_json);
        searchInput = findViewById(R.id.edit_search);
        scopeGroup = findViewById(R.id.chip_group_scope);
        matchCount = findViewById(R.id.text_match_count);
        previousButton = findViewById(R.id.button_previous_match);
        nextButton = findViewById(R.id.button_next_match);
        truncatedBanner = findViewById(R.id.layout_truncated);
        truncatedText = findViewById(R.id.text_truncated);
        stateLayout = findViewById(R.id.layout_state);
        progress = findViewById(R.id.progress);

        setupRecycler();
        setupSearch();
        findViewById(R.id.button_dismiss_truncated).setOnClickListener(v -> {
            animateLayoutChange();
            truncatedBanner.setVisibility(View.GONE);
        });
        setSearchEnabled(false);

        long logId = getIntent().getLongExtra(EXTRA_LOG_ID, -1);
        NetworkLogger.getInstance().getLogById(logId, entity -> onLogLoaded(entity, isRequest));
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(searchRunnable);
        super.onDestroy();
    }

    private void setupRecycler() {
        layoutManager = new LinearLayoutManager(this);
        recycler.setLayoutManager(layoutManager);
        adapter = new JsonTreeAdapter(this, this);
        recycler.setAdapter(adapter);

        DefaultItemAnimator animator = new DefaultItemAnimator();
        // Rows are rebound on every search keystroke; a cross-fade on each would flicker.
        animator.setSupportsChangeAnimations(false);
        animator.setAddDuration(180);
        animator.setRemoveDuration(140);
        animator.setMoveDuration(220);
        recycler.setItemAnimator(animator);

        recycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    hideKeyboard(); // Give the tree the whole screen while browsing.
                }
            }
        });
    }

    private void setupSearch() {
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                handler.removeCallbacks(searchRunnable);
                handler.postDelayed(searchRunnable, SEARCH_DEBOUNCE_MS);
            }
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) {
                return false;
            }
            handler.removeCallbacks(searchRunnable);
            runSearch();
            hideKeyboard();
            return true;
        });
        scopeGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            handler.removeCallbacks(searchRunnable);
            runSearch();
        });
        previousButton.setOnClickListener(v -> {
            if (model != null) {
                bump(v);
                showMatch(model.previousMatch());
            }
        });
        nextButton.setOnClickListener(v -> {
            if (model != null) {
                bump(v);
                showMatch(model.nextMatch());
            }
        });
    }

    private void onLogLoaded(NetworkLogEntity entity, boolean isRequest) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (entity == null) {
            showState(R.drawable.ic_error_outline_24, getString(R.string.network_logger_log_not_found),
                    "It may have been deleted or cleared.");
            return;
        }
        rawBody = isRequest ? entity.getRequestBody() : entity.getResponseBody();
        String body = rawBody;
        AppExecutors executors = AppExecutors.getInstance();
        executors.diskIO().execute(() -> {
            JsonTreeParser.Result result = JsonTreeParser.parse(body);
            JsonTreeModel parsedModel = result != null ? new JsonTreeModel(result.getRoot()) : null;
            executors.mainThread().execute(() -> onParsed(result, parsedModel));
        });
    }

    private void onParsed(JsonTreeParser.Result result, JsonTreeModel parsedModel) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (result == null) {
            showState(R.drawable.ic_error_outline_24, "Not valid JSON",
                    "This body can't be shown as a tree. Open it as text from the log detail screen.");
            return;
        }
        model = parsedModel;
        progress.setVisibility(View.GONE);
        toolbar.setSubtitle(describeSize(model.getNodeCount(), rawBody));

        if (result.isTruncated()) {
            truncatedText.setText("Only the first part of this body was captured (setLogBodyMaxLength). "
                    + "Counts with \"+\" and values marked \"truncated\" are incomplete.");
            truncatedBanner.setVisibility(View.VISIBLE);
            truncatedBanner.setAlpha(0f);
            truncatedBanner.setTranslationY(-dp(8));
            truncatedBanner.animate().alpha(1f).translationY(0f).setStartDelay(120).setDuration(250)
                    .setInterpolator(new FastOutSlowInInterpolator()).start();
        }

        setSearchEnabled(true);
        // Text typed (or restored) before the tree finished loading.
        if (searchInput.length() > 0) {
            runSearch();
        } else {
            adapter.refresh(model);
            updateMatchUi();
        }

        recycler.setAlpha(0f);
        recycler.setTranslationY(dp(16));
        recycler.animate().alpha(1f).translationY(0f).setDuration(280)
                .setInterpolator(new FastOutSlowInInterpolator()).start();
    }

    private void runSearch() {
        if (model == null) {
            return;
        }
        model.search(searchInput.getText().toString(), selectedScope());
        adapter.refresh(model);
        updateMatchUi();
        showMatch(model.getCurrentMatchPosition());
    }

    private JsonTreeModel.SearchScope selectedScope() {
        int checked = scopeGroup.getCheckedChipId();
        if (checked == R.id.chip_scope_keys) {
            return JsonTreeModel.SearchScope.KEYS;
        }
        if (checked == R.id.chip_scope_values) {
            return JsonTreeModel.SearchScope.VALUES;
        }
        return JsonTreeModel.SearchScope.ALL;
    }

    /** Re-renders (navigation may have expanded nodes), scrolls to the match and flashes it. */
    private void showMatch(int position) {
        adapter.refresh(model);
        updateMatchUi();
        if (position < 0) {
            return;
        }
        scrollToRow(position);
        adapter.pulse(model.getVisibleNodes().get(position));
    }

    private void scrollToRow(int position) {
        int first = layoutManager.findFirstVisibleItemPosition();
        int last = layoutManager.findLastVisibleItemPosition();
        boolean near = first != RecyclerView.NO_POSITION
                && Math.abs(position - (first + last) / 2) <= SMOOTH_SCROLL_MAX_ROWS;
        if (!near) {
            // A third of the way down, so the rows above give it context.
            layoutManager.scrollToPositionWithOffset(position, recycler.getHeight() / 3);
            return;
        }
        LinearSmoothScroller scroller = new LinearSmoothScroller(this) {
            @Override
            public int calculateDtToFit(int viewStart, int viewEnd, int boxStart, int boxEnd, int snapPreference) {
                int target = boxStart + (boxEnd - boxStart) / 3;
                return target - viewStart;
            }

            @Override
            protected float calculateSpeedPerPixel(DisplayMetrics displayMetrics) {
                return 60f / displayMetrics.densityDpi;
            }
        };
        scroller.setTargetPosition(position);
        layoutManager.startSmoothScroll(scroller);
    }

    private void updateMatchUi() {
        int count = model.getMatchCount();
        boolean searching = !model.getQuery().isEmpty();
        if (!searching) {
            if (matchCount.getVisibility() == View.VISIBLE) {
                matchCount.animate().alpha(0f).setDuration(120)
                        .withEndAction(() -> matchCount.setVisibility(View.GONE)).start();
            }
        } else {
            if (matchCount.getVisibility() != View.VISIBLE) {
                matchCount.setVisibility(View.VISIBLE);
                matchCount.setAlpha(0f);
                matchCount.setScaleX(0.85f);
                matchCount.setScaleY(0.85f);
                matchCount.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180).start();
            }
            if (count == 0) {
                matchCount.setText("No matches");
                matchCount.setTextColor(ContextCompat.getColor(this, R.color.nl_no_match));
            } else {
                matchCount.setText(String.format(Locale.US, "%d / %d", model.getCurrentMatchIndex() + 1, count));
                matchCount.setTextColor(ContextCompat.getColor(this, R.color.nl_on_primary_container));
            }
        }
        setButtonEnabled(previousButton, count > 0);
        setButtonEnabled(nextButton, count > 0);
    }

    private void setButtonEnabled(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.animate().alpha(enabled ? 1f : 0.35f).setDuration(150).start();
    }

    private void setSearchEnabled(boolean enabled) {
        searchInput.setEnabled(enabled);
        for (int i = 0; i < scopeGroup.getChildCount(); i++) {
            scopeGroup.getChildAt(i).setEnabled(enabled);
        }
        if (!enabled) {
            setButtonEnabled(previousButton, false);
            setButtonEnabled(nextButton, false);
        }
        updateMenuState();
    }

    private void showState(@DrawableRes int icon, String title, String message) {
        progress.setVisibility(View.GONE);
        recycler.setVisibility(View.GONE);
        ((ImageView) findViewById(R.id.image_state)).setImageResource(icon);
        ((TextView) findViewById(R.id.text_state_title)).setText(title);
        ((TextView) findViewById(R.id.text_state_message)).setText(message);
        stateLayout.setVisibility(View.VISIBLE);
        stateLayout.setAlpha(0f);
        stateLayout.setTranslationY(dp(12));
        stateLayout.animate().alpha(1f).translationY(0f).setDuration(250).start();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
        searchInput.clearFocus();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_json_tree, menu);
        this.menu = menu;
        updateMenuState();
        return true;
    }

    private void updateMenuState() {
        if (menu == null) {
            return;
        }
        boolean ready = model != null;
        for (int i = 0; i < menu.size(); i++) {
            MenuItem item = menu.getItem(i);
            item.setEnabled(ready);
            if (item.getIcon() != null) {
                item.getIcon().mutate().setAlpha(ready ? 255 : 100);
            }
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (model == null) {
            return super.onOptionsItemSelected(item);
        }
        int id = item.getItemId();
        if (id == R.id.action_expand_all) {
            model.expandAll();
            adapter.refresh(model);
            int position = model.getCurrentMatchPosition();
            if (position >= 0) {
                scrollToRow(position);
            }
            return true;
        }
        if (id == R.id.action_collapse_all) {
            model.collapseAll();
            adapter.refresh(model);
            recycler.smoothScrollToPosition(0);
            return true;
        }
        if (id == R.id.action_copy_all) {
            copy("JSON", JsonFormatter.beautify(rawBody), "Copied the whole JSON body");
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onNodeClick(JsonNode node, int position) {
        if (node.isContainer() && !node.getChildren().isEmpty()) {
            model.toggle(node);
            adapter.refresh(model);
        } else {
            showNodeActions(node);
        }
    }

    @Override
    public void onNodeLongClick(JsonNode node) {
        recycler.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        showNodeActions(node);
    }

    private void showNodeActions(JsonNode node) {
        BottomSheetDialog sheet = new BottomSheetDialog(this, R.style.NetworkLogger_BottomSheet);
        View view = getLayoutInflater().inflate(R.layout.sheet_json_node, null, false);
        sheet.setContentView(view);

        String path = JsonTreeModel.path(node);
        String value = JsonTreeModel.copyText(node);
        ((TextView) view.findViewById(R.id.text_sheet_path)).setText(path);
        ((TextView) view.findViewById(R.id.text_sheet_preview)).setText(
                node.getType() == JsonNode.Type.STRING ? "\"" + value + "\"" : value);

        view.findViewById(R.id.action_copy_value).setOnClickListener(v -> {
            sheet.dismiss();
            copy("JSON value", value, node.getKey() != null
                    ? "Copied value of \"" + node.getKey() + "\"" : "Copied value");
        });

        View copyKey = view.findViewById(R.id.action_copy_key);
        if (node.getKey() == null) {
            copyKey.setVisibility(View.GONE);
        } else {
            copyKey.setOnClickListener(v -> {
                sheet.dismiss();
                copy("JSON key", node.getKey(), "Copied key \"" + node.getKey() + "\"");
            });
        }

        view.findViewById(R.id.action_copy_path).setOnClickListener(v -> {
            sheet.dismiss();
            copy("JSON path", path, "Copied " + path);
        });

        boolean branch = node.isContainer() && !node.getChildren().isEmpty();
        View expand = view.findViewById(R.id.action_expand_branch);
        View collapse = view.findViewById(R.id.action_collapse_branch);
        expand.setVisibility(branch ? View.VISIBLE : View.GONE);
        collapse.setVisibility(branch ? View.VISIBLE : View.GONE);
        expand.setOnClickListener(v -> {
            sheet.dismiss();
            model.setSubtreeExpanded(node, true);
            adapter.refresh(model);
        });
        collapse.setOnClickListener(v -> {
            sheet.dismiss();
            model.setSubtreeExpanded(node, false);
            adapter.refresh(model);
        });

        sheet.show();
    }

    private void copy(String label, String text, String confirmation) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text));
        // Android 13+ shows its own clipboard preview; a second confirmation would just duplicate it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Snackbar.make(root, confirmation, Snackbar.LENGTH_SHORT).show();
        }
    }

    private void animateLayoutChange() {
        TransitionManager.beginDelayedTransition(root, new AutoTransition().setDuration(200));
    }

    /** A quick press "bump" so the match arrows feel responsive. */
    private static void bump(View v) {
        v.animate().cancel();
        v.setScaleX(0.85f);
        v.setScaleY(0.85f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(180)
                .setInterpolator(new FastOutSlowInInterpolator()).start();
    }

    private static String describeSize(int nodeCount, String body) {
        int chars = body == null ? 0 : body.length();
        String size = chars < 1024
                ? chars + " chars"
                : String.format(Locale.US, "%.1f K chars", chars / 1024f);
        return String.format(Locale.US, "%d %s · %s", nodeCount, nodeCount == 1 ? "value" : "values", size);
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
