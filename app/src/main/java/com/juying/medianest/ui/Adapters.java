package com.juying.medianest.ui;

import com.juying.medianest.app.R;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.List;

/** 大屏服务器列表适配器，行布局由平台 ListView 与原生控件组成。 */
public final class Adapters {

    public static final class ServerRow {
        public final String title;
        public final String meta;
        public final String badge;
        public final String baseUrl;
        public final int iconRes;

        public ServerRow(String title, String meta, String badge, String baseUrl, int iconRes) {
            this.title = title;
            this.meta = meta;
            this.badge = badge;
            this.baseUrl = baseUrl;
            this.iconRes = iconRes;
        }
    }

    public static final class ServerAdapter extends ArrayAdapter<ServerRow> {
        private final LayoutInflater inflater;

        public ServerAdapter(Context context, List<ServerRow> rows) {
            super(context, R.layout.item_server, rows);
            inflater = LayoutInflater.from(context);
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView == null
                    ? inflater.inflate(R.layout.item_server, parent, false) : convertView;
            ServerRow row = getItem(position);
            ((ImageView) view.findViewById(R.id.server_icon)).setImageResource(row.iconRes);
            ((TextView) view.findViewById(R.id.server_name)).setText(row.title);
            ((TextView) view.findViewById(R.id.server_meta)).setText(row.meta);
            ((TextView) view.findViewById(R.id.server_badge)).setText(row.badge);
            view.setTag(row.baseUrl);
            return view;
        }
    }

    private Adapters() {
    }
}
