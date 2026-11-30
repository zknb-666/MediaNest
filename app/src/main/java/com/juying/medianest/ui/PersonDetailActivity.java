package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import com.juying.medianest.app.App;
import com.juying.medianest.core.util.L;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.juying.medianest.core.util.Json;
import com.juying.medianest.ui.ImageLoader;
import com.juying.medianest.domain.repository.ConfigRepository;
import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.Person;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.domain.usecase.MediaUseCases;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 人物详情：平台 ScrollView 展示头像与人物资料，GridView 展示分组作品。
 *
 * <p>人物接口：GET /person/{guid} 补简介与原名，POST /person/item/list 取作品；
 * NAS 的 person/item/list 不返回逐条职务，因此分节标题取入口带过来的 job。
 */
public final class PersonDetailActivity extends PlatformActivity {

    private ServerConfig cfg;
    private MediaUseCases api;
    private ImageLoader imageLoader;
    private Person person;

    private TextView nameText;
    private TextView originalText;
    private TextView bioText;
    private ImageView poster;
    private LinearLayout root;
    private GridView worksGrid;

    public static void start(Context context, Person p) {
        Intent i = new Intent(context, PersonDetailActivity.class);
        i.putExtra("person", Json.stringify(p.toMap()));
        context.startActivity(i);
    }

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ConfigRepository store = App.from(this).config();
        cfg = store.load().server;
        api = App.from(this).useCases(cfg);
        imageLoader = new ImageLoader(this);
        person = Person.fromJson(Json.parseObject(getIntent().getStringExtra("person")));

        buildUi();
        applyPerson();
        loadData();
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void buildUi() {
        setContentView(R.layout.activity_person_native);
        root = (LinearLayout) findViewById(R.id.person_root);
        poster = (ImageView) findViewById(R.id.person_poster);
        nameText = (TextView) findViewById(R.id.person_name);
        originalText = (TextView) findViewById(R.id.person_original);
        bioText = (TextView) findViewById(R.id.person_bio);
        worksGrid = (GridView) findViewById(R.id.person_works);
        enableActionBar(true);
    }

    private void applyPerson() {
        getActionBar().setTitle(person.name);
        nameText.setText(person.name == null ? "" : person.name);
        // 原名与姓名相同时官方不重复显示
        String original = person.originalName == null ? "" : person.originalName;
        if (original.length() > 0 && !original.equals(person.name)) {
            originalText.setText(original);
            originalText.setVisibility(View.VISIBLE);
        } else {
            originalText.setVisibility(View.GONE);
        }
        String bio = person.biography == null ? "" : person.biography.trim();
        bioText.setText(bio);
        bioText.setVisibility(bio.length() > 0 ? View.VISIBLE : View.GONE);
        if (person.profilePath != null && person.profilePath.length() > 0) {
            imageLoader.load(api.imageUrl(cfg, person.profilePath, 600), poster, api.authorizationHeader(cfg));
        }
    }

    private void loadData() {
        final String guid = person.personGuid;
        if (guid == null || guid.length() == 0) {
            return;
        }
        new Thread(new Runnable() {
            public void run() {
                Person detail = null;
                try {
                    detail = api.loadPerson(cfg, guid);
                } catch (Throwable t) {
                    L.w("PersonDetail", "人物详情读取失败：" + t.getMessage());
                }
                final Person detailFinal = detail;
                List<MediaItem> works = new ArrayList<MediaItem>();
                try {
                    works = api.listPersonItems(cfg, guid);
                } catch (Throwable t) {
                    L.w("PersonDetail", "人物作品读取失败：" + t.getMessage());
                }
                final List<MediaItem> worksFinal = works;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (isFinishing()) {
                            return;
                        }
                        if (detailFinal != null) {
                            person.name = detailFinal.name.length() > 0
                                    ? detailFinal.name : person.name;
                            person.originalName = detailFinal.originalName;
                            person.biography = detailFinal.biography;
                            person.profilePath = detailFinal.profilePath;
                            applyPerson();
                        }
                        if (!worksFinal.isEmpty()) {
                            appendWorks(worksFinal);
                        }
                    }
                });
            }
        }, "fntv-person-detail").start();
    }

    private void appendWorks(List<MediaItem> works) {
        ((TextView) findViewById(R.id.person_works_header)).setText(person.sectionTitle());
        worksGrid.setAdapter(new ArrayAdapter<MediaItem>(this, R.layout.item_media_grid, works) {
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = convertView == null
                        ? LayoutInflater.from(PersonDetailActivity.this)
                                .inflate(R.layout.item_media_grid, parent, false)
                        : convertView;
                final MediaItem work = getItem(position);
                ImageView image = (ImageView) row.findViewById(R.id.card_image);
                imageLoader.clear(image);
                imageLoader.load(api.imageUrl(cfg, work.posterPath, 500), image,
                        api.authorizationHeader(cfg));
                ((TextView) row.findViewById(R.id.card_title)).setText(work.title);
                ((TextView) row.findViewById(R.id.card_subtitle)).setText(workMeta(work));
                row.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) {
                        Intent intent = new Intent(PersonDetailActivity.this, DetailActivity.class);
                        intent.putExtra("item", Json.stringify(work.toJson()));
                        startActivity(intent);
                    }
                });
                return row;
            }
        });
        configureGridHeight(worksGrid, 4, R.dimen.native_card_h);
    }

    private void configureGridHeight(GridView grid, int columns, int itemHeightRes) {
        int count = grid.getCount();
        int rows = (count + columns - 1) / columns;
        int spacing = (int) (12 * getResources().getDisplayMetrics().density + 0.5f);
        int height = rows * getResources().getDimensionPixelSize(itemHeightRes)
                + Math.max(0, rows - 1) * spacing;
        ViewGroup.LayoutParams params = grid.getLayoutParams();
        params.height = height;
        grid.setLayoutParams(params);
    }

    private String workMeta(MediaItem work) {
        StringBuilder sb = new StringBuilder();
        if (work.year != null && work.year.length() >= 4) {
            sb.append(work.year.substring(0, 4));
        }
        if (work.voteAverage > 0) {
            if (sb.length() > 0) {
                sb.append(" · ");
            }
            sb.append(String.format(Locale.US, "%.1f", work.voteAverage));
        }
        return sb.toString();
    }

}
