package com.juying.medianest.core.policy;

import com.juying.medianest.core.model.MediaItem;

import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 排序面板的本地排序：标题 / 发行日期 / 评分可直接比较；
 * 添加日期与收藏时间没有对应字段，用服务端原始顺序（降序为默认）。
 */
public final class MediaSorter {

    public static void sort(List<MediaItem> items, final String field, final boolean ascending) {
        if (items == null || items.size() < 2) {
            return;
        }
        final String f = field == null ? ViewRules.SORT_ADDED : field;
        final int sign = ascending ? 1 : -1;
        if (ViewRules.SORT_ADDED.equals(f) || ViewRules.SORT_FAVORITE.equals(f)) {
            if (ascending) {
                Collections.reverse(items);
            }
            return;
        }
        Collections.sort(items, new Comparator<MediaItem>() {
            public int compare(MediaItem a, MediaItem b) {
                int c;
                if (ViewRules.SORT_TITLE.equals(f)) {
                    c = safe(a.title).compareTo(safe(b.title));
                } else if (ViewRules.SORT_RELEASE.equals(f)) {
                    c = safe(a.year).compareTo(safe(b.year));
                } else if (ViewRules.SORT_RATING.equals(f)) {
                    c = Double.compare(a.voteAverage, b.voteAverage);
                } else {
                    c = 0;
                }
                return c * sign;
            }
        });
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private MediaSorter() {
    }
}
