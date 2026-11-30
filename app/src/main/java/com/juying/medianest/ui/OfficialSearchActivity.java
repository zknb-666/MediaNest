package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.ui.ImageLoader;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.policy.QualityBadges;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.util.ArrayList;
import java.util.List;

/**
 * Holo 电视搜索页。
 *
 * 左侧 666px：搜索框、清空、退格、6×6 字母数字键盘、系统键盘。
 * 右侧 1254px：搜索历史（含清空历史）或结果网格（4 列 Holo 海报卡片）。
 * 尺寸全部来自 1920×1080 设计像素；输入即时请求 /v/api/v1/search/list。
 */
public final class OfficialSearchActivity extends HoloActivity {

    private static final String KEYS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890";
    private static final int KEYBOARD_COLUMNS = 6;
    private static final int DEFAULT_KEY_POSITION = 14;

    private final Handler handler = new Handler();
    private final List<MediaItem> results = new ArrayList<MediaItem>();
    private final List<String> history = new ArrayList<String>();
    private final StringBuilder query = new StringBuilder();

    private ConfigRepository store;
    private ServerConfig cfg;
    private MediaUseCases api;
    private ImageLoader imageLoader;
    private SharedPreferences prefs;

    private TextView input;
    private GridView keyboard;
    private View clearButton;

    private FrameLayout root;
    private FrameLayout historyPanel;
    private TextView historyTitle;
    private View historyClear;
    private LinearLayout chipRow;
    private View historyEmpty;
    private HorizontalScrollView chipScroll;

    private FrameLayout resultsPanel;
    private TextView countLabel;
    private GridView resultsGrid;
    private ResultAdapter resultAdapter;
    private View resultsEmpty;

    private AlertDialog errorDialog;

    private int searchSeq;
    private Runnable pendingSearch;
    private boolean destroyed;
    /** 键盘最后聚焦的键位；历史与结果左缘回到这个键。 */
    private int lastKeyPos = DEFAULT_KEY_POSITION;
    private EditText imeInput;
    private boolean suppressIme;

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        ConfigCodec.ConfigBundle bundle = store.load();
        cfg = bundle.server;
        api = App.from(this).useCases(cfg);
        imageLoader = new ImageLoader(this);
        prefs = getSharedPreferences("official_search", Context.MODE_PRIVATE);
        loadHistory();

        setContentView(buildRoot());
        enableActionBar(true);
        installActionBarInset();
        getActionBar().setTitle(R.string.search);
        refreshInput();
        showHistory(true);
        handler.post(new Runnable() {
            public void run() {
                focusDefaultKey();
            }
        });
    }

    protected void onPause() {
        cancelPendingSearch();
        if (imeInput != null) {
            imeInput.setVisibility(View.GONE);
            imeInput.setFocusable(false);
            imeInput.setFocusableInTouchMode(false);
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null && imeInput != null) {
            imm.hideSoftInputFromWindow(imeInput.getWindowToken(), 0);
        }
        super.onPause();
    }

    protected void onDestroy() {
        destroyed = true;
        cancelPendingSearch();
        handler.removeCallbacksAndMessages(null);
        if (errorDialog != null) {
            errorDialog.setOnDismissListener(null);
            errorDialog.dismiss();
            errorDialog = null;
        }
        super.onDestroy();
    }

    // ---------------- 布局 ----------------

    private int s(int designPx) {
        return designPx;
    }

    private float sf(int designPx) {
        return designPx;
    }

    private View buildRoot() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(HoloWidgets.color(this, R.attr.holoBackground));
        this.root = root;

        root.addView(buildKeyboardPanel(), new FrameLayout.LayoutParams(s(666),
                FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(buildHistoryPanel(), panelParams());
        root.addView(buildResultsPanel(), panelParams());
        return root;
    }

    private FrameLayout.LayoutParams panelParams() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                s(1254), FrameLayout.LayoutParams.MATCH_PARENT);
        lp.leftMargin = s(666);
        return lp;
    }

    private View buildKeyboardPanel() {
        FrameLayout panel = new FrameLayout(this);

        FrameLayout inputBox = new FrameLayout(this);
        HoloWidgets.setBackground(inputBox, R.attr.holoInputBackground);
        TextView icon = glyph("⌕", 46, HoloWidgets.color(this, R.attr.holoTextSecondary));
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(s(48), s(48));
        iconLp.leftMargin = s(42);
        iconLp.topMargin = s(20);
        inputBox.addView(icon, iconLp);
        input = new TextView(this);
        input.setId(R.id.search_input);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(36));
        input.setTextColor(HoloWidgets.color(this, R.attr.holoText));
        input.setSingleLine(true);
        input.setEllipsize(TextUtils.TruncateAt.END);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setFocusable(false);
        FrameLayout.LayoutParams inputLp = new FrameLayout.LayoutParams(s(376), s(48));
        inputLp.leftMargin = s(121);
        inputLp.topMargin = s(20);
        inputBox.addView(input, inputLp);
        FrameLayout.LayoutParams inputBoxLp = new FrameLayout.LayoutParams(s(520), s(88));
        inputBoxLp.leftMargin = s(96);
        inputBoxLp.topMargin = s(96);
        panel.addView(inputBox, inputBoxLp);

        clearButton = buildActionButton("×", "清空", new View.OnClickListener() {
            public void onClick(View v) {
                query.setLength(0);
                refreshInput();
                cancelPendingSearch();
                showHistory(true);
            }
        });
        FrameLayout.LayoutParams clearLp = new FrameLayout.LayoutParams(s(253), s(64));
        clearLp.leftMargin = s(96);
        clearLp.topMargin = s(224);
        panel.addView(clearButton, clearLp);

        View backspace = buildActionButton("⌫", "退格", new View.OnClickListener() {
            public void onClick(View v) {
                if (query.length() > 0) {
                    query.setLength(query.length() - 1);
                }
                refreshInput();
                if (query.length() == 0) {
                    cancelPendingSearch();
                    showHistory(true);
                } else {
                    requestSearch();
                }
            }
        });
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(s(253), s(64));
        backLp.leftMargin = s(363);
        backLp.topMargin = s(224);
        panel.addView(backspace, backLp);

        keyboard = new GridView(this);
        keyboard.setId(R.id.search_keyboard);
        keyboard.setNumColumns(KEYBOARD_COLUMNS);
        keyboard.setColumnWidth(s(76));
        keyboard.setHorizontalSpacing(s(12));
        keyboard.setVerticalSpacing(s(12));
        keyboard.setStretchMode(GridView.NO_STRETCH);
        keyboard.setSelector(new ColorDrawable(Color.TRANSPARENT));
        keyboard.setClipChildren(false);
        keyboard.setFocusable(true);
        keyboard.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        keyboard.setAdapter(new KeyAdapter());
        FrameLayout.LayoutParams keyLp = new FrameLayout.LayoutParams(s(520), s(528));
        keyLp.leftMargin = s(96);
        keyLp.topMargin = s(328);
        panel.addView(keyboard, keyLp);

        TextView system = new TextView(this);
        system.setText("系统键盘");
        system.setGravity(Gravity.CENTER);
        system.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(34));
        system.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        system.setFocusable(true);
        system.setClickable(true);
        HoloWidgets.setBackground(system, R.attr.holoButtonBackground);
        system.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showSystemKeyboard();
            }
        });
        FrameLayout.LayoutParams sysLp = new FrameLayout.LayoutParams(s(520), s(88));
        sysLp.leftMargin = s(96);
        sysLp.topMargin = s(896);
        panel.addView(system, sysLp);
        return panel;
    }

    private View buildActionButton(String glyphText, String labelText,
                                   View.OnClickListener click) {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER);
        box.setFocusable(true);
        box.setClickable(true);
        int secondary = HoloWidgets.color(this, R.attr.holoTextSecondary);
        final TextView icon = glyph(glyphText, 36, secondary);
        final TextView label = new TextView(this);
        label.setText(labelText);
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(40));
        label.setTextColor(secondary);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(s(36), s(37));
        box.addView(icon, iconLp);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelLp.leftMargin = s(16);
        box.addView(label, labelLp);
        HoloWidgets.setBackground(box, R.attr.holoButtonBackground);
        box.setOnClickListener(click);
        return box;
    }

    private View buildHistoryPanel() {
        historyPanel = new FrameLayout(this);
        historyPanel.setId(R.id.search_history);
        historyPanel.setFocusable(false);

        historyTitle = new TextView(this);
        historyTitle.setText("搜索历史");
        historyTitle.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        historyTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(44));
        historyTitle.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(s(400), s(63));
        titleLp.leftMargin = s(30);
        titleLp.topMargin = s(96);
        historyPanel.addView(historyTitle, titleLp);

        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setGravity(Gravity.CENTER);
        clear.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(38));
        clear.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        clear.setFocusable(true);
        clear.setClickable(true);
        HoloWidgets.setBackground(clear, R.attr.holoButtonBackground);
        clear.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                history.clear();
                saveHistory();
                fillChips();
                focusKey(lastKeyPos);
            }
        });
        FrameLayout.LayoutParams clearLp = new FrameLayout.LayoutParams(s(148), s(64));
        clearLp.leftMargin = s(1010);
        clearLp.topMargin = s(96);
        historyPanel.addView(clear, clearLp);
        historyClear = clear;

        chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.setClipChildren(false);
        chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setClipChildren(false);
        chipScroll.addView(chipRow, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams chipLp = new FrameLayout.LayoutParams(s(1128), s(96));
        chipLp.leftMargin = s(30);
        chipLp.topMargin = s(195);
        historyPanel.addView(chipScroll, chipLp);

        historyEmpty = HoloWidgets.state(this, android.R.drawable.ic_menu_search, R.string.no_data);
        FrameLayout.LayoutParams emptyLp = new FrameLayout.LayoutParams(s(600), s(500));
        emptyLp.gravity = Gravity.CENTER;
        historyPanel.addView(historyEmpty, emptyLp);
        fillChips();
        return historyPanel;
    }

    private View buildResultsPanel() {
        resultsPanel = new FrameLayout(this);
        resultsPanel.setFocusable(false);

        countLabel = new TextView(this);
        countLabel.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        countLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(40));
        countLabel.setGravity(Gravity.BOTTOM | Gravity.LEFT);
        countLabel.setPadding(0, 0, 0, s(20));
        FrameLayout.LayoutParams countLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, s(169));
        countLp.leftMargin = s(33);
        resultsPanel.addView(countLabel, countLp);

        resultsGrid = new GridView(this);
        resultsGrid.setId(R.id.search_results);
        resultsGrid.setNumColumns(4);
        resultsGrid.setColumnWidth(s(252));
        resultsGrid.setHorizontalSpacing(s(40));
        resultsGrid.setVerticalSpacing(s(48));
        resultsGrid.setStretchMode(GridView.NO_STRETCH);
        resultsGrid.setSelector(new ColorDrawable(Color.TRANSPARENT));
        resultsGrid.setPadding(s(30), s(40), s(96), s(40));
        resultsGrid.setClipChildren(false);
        resultsGrid.setClipToPadding(false);
        resultsGrid.setFocusable(true);
        resultsGrid.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        resultAdapter = new ResultAdapter();
        resultsGrid.setAdapter(resultAdapter);
        FrameLayout.LayoutParams gridLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        gridLp.topMargin = s(169);
        resultsPanel.addView(resultsGrid, gridLp);

        resultsEmpty = HoloWidgets.state(this, android.R.drawable.ic_menu_search, R.string.no_data);
        FrameLayout.LayoutParams emptyLp = new FrameLayout.LayoutParams(s(600), s(500));
        emptyLp.gravity = Gravity.CENTER;
        resultsEmpty.setVisibility(View.GONE);
        resultsPanel.addView(resultsEmpty, emptyLp);
        resultsPanel.setVisibility(View.GONE);
        return resultsPanel;
    }

    private TextView glyph(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(size));
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        view.setIncludeFontPadding(false);
        view.setFocusable(false);
        return view;
    }

    // ---------------- 键盘 ----------------

    private final class KeyAdapter extends BaseAdapter {
        public int getCount() {
            return KEYS.length();
        }

        public Object getItem(int position) {
            return String.valueOf(KEYS.charAt(position));
        }

        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(final int position, View convertView, ViewGroup parent) {
            TextView key = convertView == null
                    ? (TextView) LayoutInflater.from(OfficialSearchActivity.this)
                            .inflate(R.layout.item_search_key, parent, false)
                    : (TextView) convertView;
            key.setText(String.valueOf(KEYS.charAt(position)));
            key.setContentDescription(String.valueOf(KEYS.charAt(position)));
            key.setTag(Integer.valueOf(position));
            key.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    appendKey(KEYS.charAt(position));
                }
            });
            key.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                public void onFocusChange(View v, boolean hasFocus) {
                    if (hasFocus) {
                        lastKeyPos = position;
                    }
                }
            });
            key.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (event.getAction() != KeyEvent.ACTION_DOWN) {
                        return false;
                    }
                    int column = position % KEYBOARD_COLUMNS;
                    if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                            && column == KEYBOARD_COLUMNS - 1) {
                        if (SearchPolicy.shouldFocusResults(
                                historyPanel.getVisibility() == View.VISIBLE,
                                resultsPanel.getVisibility() == View.VISIBLE,
                                results.size())) {
                            return focusResult(0);
                        }
                        return true;
                    }
                    return keyCode == KeyEvent.KEYCODE_DPAD_LEFT && column == 0;
                }
            });
            return key;
        }
    }

    private void focusDefaultKey() {
        focusDefaultKey(0);
    }

    /** GridView 的子项要等布局完成才存在，这里重试几次直到焦点落在第 15 个键（O）。 */
    private void focusDefaultKey(final int attempt) {
        if (destroyed || attempt > 8) {
            return;
        }
        if (isKeyFocused(DEFAULT_KEY_POSITION)) {
            return;
        }
        focusKey(DEFAULT_KEY_POSITION);
        handler.postDelayed(new Runnable() {
            public void run() {
                focusDefaultKey(attempt + 1);
            }
        }, 80L);
    }

    /** 聚焦键盘上指定位置的键（GridView 子项可能还没创建）。 */
    private void focusKey(final int position) {
        focusKey(position, 0);
    }

    private void focusKey(final int position, final int attempt) {
        if (destroyed || attempt > 3) {
            return;
        }
        if (isKeyFocused(position)) {
            return;
        }
        for (int i = 0; i < keyboard.getChildCount(); i++) {
            View child = keyboard.getChildAt(i);
            Object t = child.getTag();
            if (t instanceof Integer && ((Integer) t).intValue() == position) {
                keyboard.setSelection(position);
                child.requestFocus();
                break;
            }
        }
        handler.postDelayed(new Runnable() {
            public void run() {
                focusKey(position, attempt + 1);
            }
        }, 60L);
    }

    private boolean isKeyFocused(int position) {
        View focused = getCurrentFocus();
        if (focused == null || focused.getParent() != keyboard) {
            return false;
        }
        Object tag = focused.getTag();
        return tag instanceof Integer && ((Integer) tag).intValue() == position;
    }

    private void appendKey(char c) {
        if (!SearchPolicy.append(query, c)) {
            return;
        }
        refreshInput();
        requestSearch();
    }

    private void refreshInput() {
        if (query.length() == 0) {
            input.setText("首字母 或 关键字");
            input.setTextColor(HoloWidgets.color(this, R.attr.holoTextSecondary));
        } else {
            input.setText(query.toString());
            input.setTextColor(HoloWidgets.color(this, R.attr.holoText));
        }
    }

    private void showSystemKeyboard() {
        if (imeInput == null) {
            imeInput = new EditText(this);
            imeInput.setBackground(null);
            imeInput.setVisibility(View.GONE);
            imeInput.setFilters(new InputFilter[] {
                    new InputFilter.LengthFilter(SearchPolicy.MAX_QUERY_LENGTH)
            });
            imeInput.addTextChangedListener(new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                }

                public void onTextChanged(CharSequence s, int start, int before, int count) {
                }

                public void afterTextChanged(android.text.Editable s) {
                    if (suppressIme) {
                        return;
                    }
                    query.setLength(0);
                    query.append(s.toString());
                    refreshInput();
                    if (query.length() == 0) {
                        cancelPendingSearch();
                        showHistory(true);
                    } else {
                        requestSearch();
                    }
                }
            });
            FrameLayout root = (FrameLayout) findViewById(android.R.id.content);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(1, 1);
            root.addView(imeInput, lp);
        }
        suppressIme = true;
        imeInput.setText(query.toString());
        imeInput.setSelection(imeInput.getText().length());
        suppressIme = false;
        imeInput.setVisibility(View.VISIBLE);
        imeInput.setFocusable(true);
        imeInput.setFocusableInTouchMode(true);
        imeInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(imeInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    // ---------------- 搜索 ----------------

    private void cancelPendingSearch() {
        if (pendingSearch != null) {
            handler.removeCallbacks(pendingSearch);
            pendingSearch = null;
        }
        searchSeq++;
    }

    private void requestSearch() {
        if (destroyed) {
            return;
        }
        cancelPendingSearch();
        final int seq = searchSeq;
        pendingSearch = new Runnable() {
            public void run() {
                if (pendingSearch == this) {
                    pendingSearch = null;
                }
                if (destroyed || seq != searchSeq) {
                    return;
                }
                final String q = query.toString();
                if (q.length() == 0) {
                    return;
                }
                new Thread(new Runnable() {
                    public void run() {
                        List<MediaItem> list = null;
                        try {
                            list = api.search(cfg, q);
                        } catch (RuntimeException ex) {
                            list = null;
                        } catch (com.juying.medianest.core.model.FnException ex) {
                            list = null;
                        }
                        final List<MediaItem> out = list;
                        runOnUiThread(new Runnable() {
                            public void run() {
                                if (!destroyed && seq == searchSeq) {
                                    if (out == null) {
                                        showErrorDialog();
                                    } else {
                                        applyResults(out);
                                    }
                                }
                            }
                        });
                    }
                }, "fntv-search").start();
            }
        };
        handler.postDelayed(pendingSearch, 260L);
    }

    private void applyResults(List<MediaItem> list) {
        hideErrorDialog();
        results.clear();
        results.addAll(list);
        resultAdapter.notifyDataSetChanged();
        showHistory(false);
        if (results.isEmpty()) {
            countLabel.setVisibility(View.GONE);
            resultsGrid.setVisibility(View.GONE);
            resultsEmpty.setVisibility(View.VISIBLE);
        } else {
            countLabel.setVisibility(View.VISIBLE);
            resultsGrid.setVisibility(View.VISIBLE);
            resultsEmpty.setVisibility(View.GONE);
            countLabel.setText("共 " + results.size() + " 个结果");
        }
    }

    private void showHistory(boolean show) {
        if (show) {
            hideErrorDialog();
        }
        historyPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        resultsPanel.setVisibility(show ? View.GONE : View.VISIBLE);
    }

    // ---------------- 网络异常弹窗 ----------------

    private void showErrorDialog() {
        if (destroyed || errorDialog != null && errorDialog.isShowing()) {
            return;
        }
        View focused = getCurrentFocus();
        if (focused != null) {
            focused.clearFocus();
        }
        root.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        errorDialog = HoloWidgets.dialog(this, R.string.search,
                "网络异常\n请检查网络设置后重试", R.string.dialog_retry,
                new Runnable() {
                    public void run() {
                        requestSearch();
                    }
                }, R.string.close, null);
        errorDialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface dialog) {
                errorDialog = null;
                if (destroyed) {
                    return;
                }
                root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                if (clearButton != null && clearButton.getVisibility() == View.VISIBLE
                        && clearButton.isFocusable()) {
                    clearButton.requestFocus();
                } else {
                    focusKey(lastKeyPos);
                }
            }
        });
    }

    private void hideErrorDialog() {
        if (errorDialog != null && errorDialog.isShowing()) {
            errorDialog.dismiss();
        }
    }

    public void onBackPressed() {
        if (errorDialog != null && errorDialog.isShowing()) {
            hideErrorDialog();
            return;
        }
        super.onBackPressed();
    }

    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    // ---------------- 搜索结果卡片 ----------------

    private final class ResultAdapter extends BaseAdapter {
        public int getCount() {
            return results.size();
        }

        public Object getItem(int position) {
            return results.get(position);
        }

        public long getItemId(int position) {
            return position;
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            MediaItem item = results.get(position);
            View card = convertView == null
                    ? LayoutInflater.from(OfficialSearchActivity.this)
                            .inflate(R.layout.card_poster, parent, false)
                    : convertView;
            card.setLayoutParams(new GridView.LayoutParams(s(252), s(481)));
            card.setTag(Integer.valueOf(position));
            HoloWidgets.setBackground(card, R.attr.holoCardBackground);

            ImageView image = (ImageView) card.findViewById(R.id.card_image);
            ViewGroup poster = (ViewGroup) image.getParent();
            poster.getLayoutParams().height = s(352);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            imageLoader.clear(image);
            if (SearchPolicy.hasPoster(item.posterPath)) {
                imageLoader.load(api.imageUrl(cfg, item.posterPath, 400), image,
                        api.authorizationHeader(cfg), 0);
            }

            TextView rating = (TextView) card.findViewById(R.id.card_rating);
            rating.setVisibility(View.GONE);
            addBadges((LinearLayout) card.findViewById(R.id.quality_badges), item);

            final TextView title = (TextView) card.findViewById(R.id.card_title);
            title.setText(item.title == null ? "" : item.title);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setHorizontallyScrolling(true);
            title.setMarqueeRepeatLimit(-1);
            title.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);

            TextView subtitle = (TextView) card.findViewById(R.id.card_subtitle);
            String detail = item.subtitle == null || item.subtitle.length() == 0
                    ? item.year : item.subtitle;
            subtitle.setText(detail == null ? "" : detail);
            subtitle.setVisibility(TextUtils.isEmpty(detail) ? View.GONE : View.VISIBLE);

            final int pos = position;
            card.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    openResult(pos);
                }
            });
            card.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (event.getAction() != KeyEvent.ACTION_DOWN) {
                        return false;
                    }
                    int direction = HoloFocus.direction(keyCode);
                    if (direction < 0) {
                        return false;
                    }
                    int columns = resultsGrid.getNumColumns();
                    if (direction == GridNavigation.LEFT && pos % columns == 0) {
                        focusKey(lastKeyPos);
                        return true;
                    }
                    int next = GridNavigation.moveWithoutRowWrap(pos, results.size(), columns, direction);
                    if (next < 0) {
                        return true;
                    }
                    return focusResult(next);
                }
            });
            card.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                public void onFocusChange(View v, boolean hasFocus) {
                    title.setEllipsize(hasFocus
                            ? TextUtils.TruncateAt.MARQUEE : TextUtils.TruncateAt.END);
                    title.setSelected(hasFocus);
                }
            });
            card.setFocusable(true);
            card.setClickable(true);
            return card;
        }
    }

    private boolean focusResult(final int position) {
        return focusResult(position, 0);
    }

    private boolean focusResult(final int position, final int attempt) {
        if (destroyed || position < 0 || position >= results.size()) {
            return false;
        }
        for (int i = 0; i < resultsGrid.getChildCount(); i++) {
            View child = resultsGrid.getChildAt(i);
            Object tag = child.getTag();
            if (tag instanceof Integer && ((Integer) tag).intValue() == position) {
                if (child.requestFocus()) {
                    resultsGrid.setSelection(position);
                    resultsGrid.post(new Runnable() {
                        public void run() {
                            child.requestFocus();
                        }
                    });
                    return true;
                }
                break;
            }
        }
        if (attempt < 3) {
            // Selection is needed only to materialize an off-screen target. Setting it for a
            // visible child makes GridView reclaim focus after requestFocus() on API 17.
            resultsGrid.setSelection(position);
            resultsGrid.post(new Runnable() {
                public void run() {
                    focusResult(position, attempt + 1);
                }
            });
            // The posted lookup owns this move; native GridView handling would race its selection.
            return true;
        }
        return false;
    }

    private void addBadges(LinearLayout box, MediaItem item) {
        box.removeAllViews();
        List<String> labels = QualityBadges.from(item.resolutions);
        for (int i = 0; i < labels.size(); i++) {
            TextView badge = new TextView(this);
            badge.setText(labels.get(i));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_PX, sf(24));
            badge.setTextColor(HoloWidgets.color(this, R.attr.holoText));
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(s(4), 0, s(4), 0);
            badge.setFocusable(false);
            HoloWidgets.setBackground(badge, R.attr.holoButtonBackground);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, s(30));
            if (i > 0) {
                lp.leftMargin = s(6);
            }
            box.addView(badge, lp);
        }
    }

    private void openResult(int position) {
        if (position < 0 || position >= results.size()) {
            return;
        }
        MediaItem item = results.get(position);
        if (query.length() > 0) {
            recordHistory(query.toString());
        }
        Intent i = new Intent(this, DetailActivity.class);
        i.putExtra("item", com.juying.medianest.core.util.Json.stringify(item.toJson()));
        startActivity(i);
    }

    // ---------------- 搜索历史 ----------------

    private void loadHistory() {
        history.clear();
        String raw = prefs.getString("history", "");
        if (raw == null || raw.length() == 0) {
            return;
        }
        String[] parts = raw.split("\n");
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].length() > 0) {
                history.add(parts[i]);
            }
        }
    }

    private void recordHistory(String value) {
        if (value == null || value.length() == 0) {
            return;
        }
        history.remove(value);
        history.add(0, value);
        while (history.size() > 12) {
            history.remove(history.size() - 1);
        }
        saveHistory();
        fillChips();
    }

    private void saveHistory() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < history.size(); i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(history.get(i));
        }
        prefs.edit().putString("history", out.toString()).commit();
    }

    private void fillChips() {
        chipRow.removeAllViews();
        for (int i = 0; i < history.size(); i++) {
            final String value = history.get(i);
            final TextView chip = (TextView) LayoutInflater.from(OfficialSearchActivity.this)
                    .inflate(R.layout.item_search_history, chipRow, false);
            chip.setText(value);
            chip.setContentDescription(value);
            chip.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    query.setLength(0);
                    query.append(value);
                    refreshInput();
                    requestSearch();
                }
            });
            chip.setOnKeyListener(new View.OnKeyListener() {
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN
                            && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        focusKey(lastKeyPos);
                        return true;
                    }
                    return false;
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, s(96));
            if (i > 0) {
                lp.leftMargin = s(20);
            }
            chipRow.addView(chip, lp);
        }
        historyEmpty.setVisibility(history.isEmpty() ? View.VISIBLE : View.GONE);
        chipScroll.setVisibility(history.isEmpty() ? View.GONE : View.VISIBLE);
        if (historyTitle != null) {
            historyTitle.setVisibility(history.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (historyClear != null) {
            historyClear.setVisibility(history.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return super.onKeyDown(keyCode, event);
    }
}
