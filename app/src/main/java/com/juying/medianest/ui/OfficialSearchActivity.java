package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import com.juying.medianest.core.model.ConfigCodec;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.util.ArrayList;
import java.util.List;

/**
 * 电视搜索页：系统 EditText + 系统输入法 + 原生 ListView/GridView。
 * 输入经 260ms 防抖后请求 /v/api/v1/search/list，代际序号丢弃过期响应。
 */
public final class OfficialSearchActivity extends PlatformActivity {

    private final Handler handler = new Handler();
    private final List<MediaItem> results = new ArrayList<MediaItem>();
    private final List<String> history = new ArrayList<String>();
    private final StringBuilder query = new StringBuilder();

    private ConfigRepository store;
    private ServerConfig cfg;
    private MediaUseCases api;
    private ImageLoader imageLoader;
    private SharedPreferences prefs;

    private EditText imeInput;
    private ListView historyList;
    private GridView resultsGrid;
    private HistoryAdapter historyAdapter;
    private ResultAdapter resultAdapter;
    private TextView countLabel;
    private TextView resultsEmpty;

    private AlertDialog errorDialog;

    private int searchSeq;
    private Runnable pendingSearch;
    private boolean destroyed;

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = App.from(this).config();
        ConfigCodec.ConfigBundle bundle = store.load();
        cfg = bundle.server;
        api = App.from(this).useCases(cfg);
        imageLoader = new ImageLoader(this);
        prefs = getSharedPreferences("official_search", Context.MODE_PRIVATE);
        loadHistory();

        setContentView(R.layout.activity_search_native);
        enableActionBar(true);
        getActionBar().setTitle(R.string.search);
        bindInput();
        showHistory(true);
    }

    protected void onPause() {
        cancelPendingSearch();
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

    // ---------------- 输入与列表 ----------------

    private void bindInput() {
        imeInput = (EditText) findViewById(R.id.search_input);
        historyList = (ListView) findViewById(R.id.search_history);
        resultsGrid = (GridView) findViewById(R.id.search_results);
        countLabel = (TextView) findViewById(R.id.search_count);
        resultsEmpty = (TextView) findViewById(R.id.search_empty);
        historyAdapter = new HistoryAdapter(this, history);
        historyList.setAdapter(historyAdapter);
        resultAdapter = new ResultAdapter();
        resultsGrid.setAdapter(resultAdapter);

        imeInput.setFilters(new InputFilter[] {
                new InputFilter.LengthFilter(SearchPolicy.MAX_QUERY_LENGTH)
        });
        imeInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            public void afterTextChanged(Editable value) {
                query.setLength(0);
                for (int i = 0; i < value.length(); i++) {
                    SearchPolicy.append(query, value.charAt(i));
                }
                if (query.length() == 0) {
                    cancelPendingSearch();
                    showHistory(true);
                } else {
                    requestSearch();
                }
            }
        });
        imeInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                requestSearch();
                return true;
            }
        });
        findViewById(R.id.search_clear).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                imeInput.setText("");
                showHistory(true);
            }
        });
        findViewById(R.id.search_clear_history).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                history.clear();
                saveHistory();
                historyAdapter.notifyDataSetChanged();
            }
        });
        historyList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                imeInput.setText(history.get(position));
                imeInput.setSelection(imeInput.getText().length());
                requestSearch();
            }
        });
        resultsGrid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                openResult(position);
            }
        });
        showSystemKeyboard();
    }

    private void showSystemKeyboard() {
        imeInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(imeInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private final class HistoryAdapter extends ArrayAdapter<String> {
        private final LayoutInflater inflater;

        HistoryAdapter(Context context, List<String> values) {
            super(context, R.layout.item_search_history, values);
            inflater = LayoutInflater.from(context);
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            View row = convertView == null
                    ? inflater.inflate(R.layout.item_search_history, parent, false) : convertView;
            ((TextView) row.findViewById(R.id.search_history_text)).setText(getItem(position));
            return row;
        }
    }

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
            View row = convertView == null
                    ? LayoutInflater.from(OfficialSearchActivity.this)
                            .inflate(R.layout.item_media_grid, parent, false)
                    : convertView;
            final MediaItem media = results.get(position);
            final int clickedPosition = position;
            ImageView image = (ImageView) row.findViewById(R.id.card_image);
            imageLoader.clear(image);
            if (SearchPolicy.hasPoster(media.posterPath)) {
                imageLoader.load(api.imageUrl(cfg, media.posterPath, 400), image,
                        api.authorizationHeader(cfg), 0);
            }
            ((TextView) row.findViewById(R.id.card_title)).setText(media.title);
            String detail = media.subtitle == null || media.subtitle.length() == 0
                    ? media.year : media.subtitle;
            ((TextView) row.findViewById(R.id.card_subtitle)).setText(detail == null ? "" : detail);
            row.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    openResult(clickedPosition);
                }
            });
            return row;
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
        boolean empty = results.isEmpty();
        resultsGrid.setVisibility(empty ? View.GONE : View.VISIBLE);
        resultsEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        countLabel.setVisibility(empty ? View.GONE : View.VISIBLE);
        countLabel.setText("共 " + results.size() + " 个结果");
    }

    private void showHistory(boolean show) {
        if (show) {
            hideErrorDialog();
        }
        historyList.setVisibility(show ? View.VISIBLE : View.GONE);
        resultsGrid.setVisibility(show ? View.GONE : View.VISIBLE);
        countLabel.setVisibility(View.GONE);
        resultsEmpty.setVisibility(View.GONE);
    }

    // ---------------- 网络异常弹窗 ----------------

    private void showErrorDialog() {
        if (destroyed || errorDialog != null && errorDialog.isShowing()) {
            return;
        }
        errorDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.search)
                .setMessage("网络异常\n请检查网络设置后重试")
                .setPositiveButton(R.string.dialog_retry, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        requestSearch();
                    }
                })
                .setNegativeButton(R.string.close, null)
                .create();
        errorDialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            public void onDismiss(DialogInterface dialog) {
                errorDialog = null;
                if (!destroyed && imeInput != null) {
                    imeInput.requestFocus();
                }
            }
        });
        errorDialog.show();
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
        historyAdapter.notifyDataSetChanged();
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
}
