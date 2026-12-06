package com.juying.medianest.ui;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.os.Handler;
import android.widget.ImageView;

import com.juying.medianest.core.util.L;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 极简异步图片加载器：只用标准库，不依赖 Glide/Picasso。
 *
 * 飞牛影视海报接口 /v/api/v1/sys/img 返回 webp，带 Authorization 头；
 * BitmapFactory 从 Android 4.0 起支持 webp（真机 4.2.1 已实测）。
 *
 * - 内存 LRU 缓存，命中直接设图，不重复请求
 * - 单线程串行下载，避免老设备并发连接池被 NAS 提前关闭
 * - 用 ImageView.setTag(cacheKey) 防止列表复用时旧请求覆盖新图
 */
public final class ImageLoader {

    private static final int MAX_CACHE = 48;
    private static final int DEFAULT_PLACEHOLDER = -1;
    private final Activity activity;
    private final Handler main;
    private final Map<String, Bitmap> cache;
    private final Bitmap placeholder;

    public ImageLoader(Activity activity) {
        this.activity = activity;
        this.main = new Handler(activity.getMainLooper());
        // 访问序 LinkedHashMap 的 get() 会改结构，必须整体加锁；
        // 旧实现只在 put 上加锁，UI 线程 get 与下载线程 put 并发时可能破坏链表。
        this.cache = Collections.synchronizedMap(
                new LinkedHashMap<String, Bitmap>(MAX_CACHE, 0.75f, true) {
                    protected boolean removeEldestEntry(Map.Entry<String, Bitmap> eldest) {
                        return size() > MAX_CACHE;
                    }
                });
        Bitmap ph = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        ph.eraseColor(0xFF2B3546);
        this.placeholder = ph;
    }

    /** 异步把 url 的图片加载到 iv；失败保留占位色块。 */
    public void load(final String url, final ImageView iv, final String token) {
        load(url, iv, token, DEFAULT_PLACEHOLDER);
    }

    /** 官方主题可指定原包占位素材；0 表示清空图片并露出 View 自身主题背景。 */
    public void load(final String url, final ImageView iv, final String token,
                     final int placeholderRes) {
        load(url, iv, token, placeholderRes, 0);
    }

    /** 保留透明 Logo 原色，根据整体亮度描边；参数是无法分析时使用的主题色。 */
    public void loadLogo(final String url, final ImageView iv, final String token,
                         final int themeOutlineColor) {
        load(url, iv, token, 0, themeOutlineColor);
    }

    private void load(final String url, final ImageView iv, final String token,
                      final int placeholderRes, final int themeOutlineColor) {
        if (url == null || url.length() == 0) {
            iv.setTag(null);
            setPlaceholder(iv, placeholderRes);
            return;
        }
        final String cacheKey = themeOutlineColor == 0 ? url
                : url + "#outline:" + Integer.toHexString(themeOutlineColor);
        iv.setTag(cacheKey);
        Bitmap hit = cache.get(cacheKey);
        if (hit != null) {
            iv.setImageBitmap(hit);
            return;
        }
        setPlaceholder(iv, placeholderRes);
        new Thread(new Runnable() {
            public void run() {
                Bitmap source = fetch(url, token);
                if (source == null) {
                    return;
                }
                final Bitmap bm = themeOutlineColor == 0 ? source
                        : addOutline(source, themeOutlineColor);
                synchronized (cache) {
                    cache.put(cacheKey, bm);
                }
                main.post(new Runnable() {
                    public void run() {
                        // 视图已被复用指向另一张图时，丢弃这次结果
                        Object tag = iv.getTag();
                        if (isCurrentLoad(tag, cacheKey)) {
                            iv.setImageBitmap(bm);
                        }
                    }
                });
            }
        }, "fntv-img").start();
    }

    private static Bitmap addOutline(Bitmap source, int themeOutlineColor) {
        int width = source.getWidth();
        int height = source.getHeight();
        int outlineColor = outlineColorForLogo(source, themeOutlineColor);
        int radius = Math.max(2, Math.min(20, Math.round(height * 0.02f)));
        int padding = radius + 1;
        Bitmap result = Bitmap.createBitmap(width + padding * 2, height + padding * 2,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        outlinePaint.setColorFilter(new PorterDuffColorFilter(outlineColor,
                PorterDuff.Mode.SRC_IN));
        int diagonal = Math.max(1, Math.round(radius * 0.7071f));
        int[] dx = {-radius, radius, 0, 0, -diagonal, -diagonal, diagonal, diagonal};
        int[] dy = {0, 0, -radius, radius, -diagonal, diagonal, -diagonal, diagonal};
        for (int i = 0; i < dx.length; i++) {
            canvas.drawBitmap(source, padding + dx[i], padding + dy[i], outlinePaint);
        }
        Paint originalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.drawBitmap(source, padding, padding, originalPaint);
        return result;
    }

    private static int outlineColorForLogo(Bitmap source, int themeOutlineColor) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] pixels = new int[width * height];
        source.getPixels(pixels, 0, width, 0, 0, width, height);
        return outlineColorForPixels(pixels, themeOutlineColor);
    }

    static int outlineColorForPixels(int[] pixels, int themeOutlineColor) {
        long luminanceSum = 0;
        long alphaWeight = 0;
        for (int color : pixels) {
            int alpha = color >>> 24;
            if (alpha < 32) continue;
            int red = (color >>> 16) & 0xFF;
            int green = (color >>> 8) & 0xFF;
            int blue = color & 0xFF;
            int luminance = (red * 299 + green * 587 + blue * 114) / 1000;
            luminanceSum += luminance * alpha;
            alphaWeight += alpha;
        }
        return contrastingOutline(luminanceSum, alphaWeight, themeOutlineColor);
    }

    static int contrastingOutline(long luminanceSum, long alphaWeight, int themeOutlineColor) {
        if (alphaWeight <= 0) return themeOutlineColor;
        return luminanceSum / alphaWeight >= 128 ? 0xFF000000 : 0xFFFFFFFF;
    }

    /** 清除复用 View 的请求身份和图片，避免旧异步回包覆盖新占位状态。 */
    public void clear(final ImageView iv) {
        iv.setTag(null);
        iv.setImageDrawable(null);
    }

    static boolean isCurrentLoad(Object tag, String url) {
        return url != null && url.equals(tag);
    }

    private void setPlaceholder(ImageView iv, int placeholderRes) {
        if (placeholderRes == DEFAULT_PLACEHOLDER) {
            iv.setImageBitmap(placeholder);
        } else if (placeholderRes != 0) {
            iv.setImageResource(placeholderRes);
        } else {
            iv.setImageDrawable(null);
        }
    }

    /**
     * 老设备（Android 4.x）+ 公网/CDN 偶发 BoringSSL "Read error: Failure in SSL library"
     * （模拟器 API 16 实测，并发拉海报时少量失败）。与 HttpStack 的瞬态重试策略一致：失败重试一次。
     */
    private static Bitmap fetch(String url, String token) {
        Bitmap bm = fetchOnce(url, token);
        if (bm == null) {
            bm = fetchOnce(url, token);
        }
        return bm;
    }

    private static Bitmap fetchOnce(String url, String token) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            // 与 HttpStack 保持一致：老设备（Android 4.x）默认 TLS 1.2 关闭且缺现代根证书，
            // 不 apply 会 SSLHandshakeException（模拟器 API 16 实测，API 正常但海报全挂）。
            com.juying.medianest.data.api.TlsCompat.apply(conn);
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "FnTV/1.0 (Android TV Client)");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("Connection", "close");
            if (token != null && token.length() > 0) {
                conn.setRequestProperty("Authorization", token);
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                L.w("ImageLoader", "HTTP " + status + " @ " + shortUrl(url));
                return null;
            }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            try {
                while ((n = in.read(buf)) > 0 && total < 2 * 1024 * 1024) {
                    out.write(buf, 0, n);
                    total += n;
                }
            } finally {
                in.close();
            }
            Bitmap bm = BitmapFactory.decodeByteArray(out.toByteArray(), 0, total);
            return bm;
        } catch (Throwable t) {
            L.w("ImageLoader", "加载图片失败：" + t + " @ " + shortUrl(url));
            return null;
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String shortUrl(String url) {
        int q = url.indexOf('?');
        return q > 0 ? url.substring(0, q) : url;
    }
}
