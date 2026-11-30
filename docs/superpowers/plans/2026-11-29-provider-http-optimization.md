# Provider HTTP Optimization Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在保持 MediaNest 现有媒体模型、双播放内核、字幕与 fnOS 媒体代理边界不变的前提下，保留 Jellyfin 既有 `HttpStack` 控制面与 `ImageLoader` 图片路径，落实官方直连播放与受控 AuthProxy 回退，并对 fnOS 控制面、图片和小型媒体元数据探测进行分阶段 OkHttp A/B。

**Architecture:** Jellyfin 控制面、字幕与探测保留 `HttpStack`，图片保留 `ImageLoader`；Task 7b 已拒绝 Jellyfin OkHttp 控制面采纳，图片 OkHttp 推迟到独立图片 A/B。Jellyfin 播放候选仍携带官方 `TranscodingUrl`、`RequiredHttpHeaders` 与直播打开元数据，内部播放器优先直连，外部播放器、HLS 子分片鉴权与真实直连失败才改走单一 AuthProxy。`OkHttpClients`/Conscrypt 基础设施保留给 fnOS A/B；fnOS 使用独立、禁用 gzip/redirect/retry 的固定长度 HTTP/1.1 传输层，签名和线上发送始终共用同一份 UTF-8 字节；原片/HLS 仍由 AuthProxy 转发，API<21 的 fnOS 直播仍由 LiveProxy 处理。

**Tech Stack:** Android TV，`minSdk 16`、`targetSdk 27`、`compileSdk 36`、Java 8、Gradle 9.6.1、AGP 9.5.1、OkHttp 3.12.13、Okio 1.15.0、Conscrypt 2.5.3、ExoPlayer 2.19.1、系统 MediaPlayer、JUnit 4.13.2、OkHttp MockWebServer 3.12.13、自定义 `android.app.Instrumentation` Provider A/B runner。

**Spec:** `docs/superpowers/specs/2026-11-29-holo-ui-redesign-design.md`，重点为第 4.5、4.6、9.1、9.2、9.4、10 节。

## Global Constraints

- 保持 `minSdk 16`、`targetSdk 27`、`compileSdk 36`、`armeabi-v7a`、NDK `16.1.4479499` 与现有双播放内核；不引入 AndroidX、Material、AppCompat 或 Media3。
- 网络依赖只允许 `com.squareup.okhttp3:okhttp:3.12.13` 与 `com.squareup.okio:okio:1.15.0`；继续强制 `com.google.guava:guava:31.1-android`。
- 本计划不改变 `MediaApi` 的领域契约、选流优先级、会话续期、410 处理、HLS 窗口、PTS 校正、字幕渲染、Surface 生命周期或 JNI。
- Jellyfin 控制面、图片、字幕文本与 PlaybackInfo 当前保留 `HttpStack`/`ImageLoader` 基线；Task 2/3/6 的 OkHttp 路径是未采纳候选，不重新启用运行时双栈开关。`OkHttpClients` 与 Conscrypt 仅保留给后续 fnOS A/B。认证头保持 `Authorization: MediaBrowser Token="<运行时 token>"`，401 由 `JellyfinApi` 重新登录并仅重放一次。
- Jellyfin 内部播放优先官方 `/Videos/{itemId}/stream`、`TranscodingUrl` 与 `RequiredHttpHeaders`；ExoPlayer 可向 HLS 子分片透传头，MediaPlayer 只保证初始请求带头。外部播放器、MediaPlayer HLS 子分片无法带头或真实直连失败时，才允许一次同源 AuthProxy 回退。
- Jellyfin 直播必须读取 `LiveStreamId`，发送 `AutoOpenLiveStream=true`，并检查 `RequiresOpening`；缺少必需直播流 ID 时返回明确错误，不静默生成空候选。
- fnOS 传输必须使用 HTTP/1.1、`Accept-Encoding: identity`、`Connection: close`、固定 `byte[]` body 与 UTF-8 `Content-Length`；非 GET 空体发送 `{}`，DELETE 保留 body。关闭透明 gzip、自动 redirect、自动 retry 与 CookieManager。
- fnOS 的 authx GET query 保持键排序、`%20`、UTF-8 与转义；JSON 保持紧凑格式、插入顺序、中文不转义和原数字格式。签名输入与发送字节必须逐字节一致。
- fnOS 保留 `X-Trim-Client`、`X-Trim-Client-Version`、`authx`、`Authorization`、Cookie、Range 语义，保留 512KB 响应上限、小写响应头、`NetUtil.decodeText`、异常映射与业务码 `-2` 单次重登；3xx/408/503 不静默重放。
- fnOS 原片/HLS 始终保留 AuthProxy；API<21 的 fnOS 直播始终保留 LiveProxy。OkHttp 不实现代理服务器，也不让常规媒体字节绕回应用层。
- 不启用任何 HTTP 日志拦截器；日志、测试输出、异常详情、截图与提交内容不得包含 token、authx、apiKey、密码、Cookie、完整敏感 URL 或真实内网地址。
- A/B 使用不同 Git 提交构建的 APK，不使用运行时双栈开关。每阶段达到稳定状态后才提交；失败分支保留该 Provider 的基线实现。
- A/B 采纳门槛：相同设备、账号、片源与网络下，目标操作 p50 至少降低 15%，p95 不高于基线 110%，失败数为 0，CPU、内存与 NAS 负载无持续恶化。未达到门槛不得扩大迁移范围。
- 每个 Task 完成后运行该 Task 的精确测试与 `:app:assembleDebug`，按 Task 末尾命令提交；不推送远端。本次计划撰写不执行这些提交。
- 所有命令从仓库根目录执行。设备、账号、密码、服务器地址与签名参数只从本地运行时环境读取，不写入源码、计划、Gradle 属性或测试资源。

## File Structure

| 路径 | 职责 | Tasks |
|---|---|---|
| `app/build.gradle` | 锁定 OkHttp/Okio、JVM 与 Instrumentation 测试依赖 | 1、7 |
| `app/src/main/java/com/juying/medianest/core/util/Sensitive.java` | URL 脱敏、敏感头/查询参数脱敏 | 1 |
| `app/src/main/java/com/juying/medianest/core/util/L.java` | 所有日志统一脱敏，不输出原始异常堆栈 | 1 |
| `app/src/main/java/com/juying/medianest/data/api/HttpStack.java` | 保留 fnOS/发现基线，并统一 URL 脱敏 | 1 |
| `app/src/main/java/com/juying/medianest/data/api/OkHttpClients.java` | 共享连接池/Dispatcher、超时客户端与 Conscrypt 初始化 | 2 |
| `app/src/main/java/com/juying/medianest/data/api/JellyfinHttpStack.java` | Task 7b 拒绝后删除；如未来重试须重新做 A/B | 2、7b |
| `app/src/main/java/com/juying/medianest/data/provider/jellyfin/JellyfinApi.java` | `HttpStack` 控制面、401 单次重登、官方播放与直播元数据 | 3、4、7b |
| `app/src/main/java/com/juying/medianest/core/model/StreamCandidate.java` | 运行时请求头、直连与官方 URL 标记；不序列化敏感头 | 4 |
| `app/src/main/java/com/juying/medianest/player/JellyfinDirectRoute.java` | 纯 JVM 直连/代理状态机 | 5 |
| `app/src/main/java/com/juying/medianest/player/PlaybackHeaders.java` | 合并 Authorization 与 RequiredHttpHeaders | 5 |
| `app/src/main/java/com/juying/medianest/player/AuthProxy.java` | 同源校验、附加 RequiredHttpHeaders、保留 fnOS 代理行为 | 5 |
| `app/src/main/java/com/juying/medianest/app/App.java` | Conscrypt 初始化与带头像的代理复用入口 | 2、5 |
| `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java` | Jellyfin 直连优先、一次性回退、fnOS LiveProxy 边界 | 5 |
| `app/src/main/java/com/juying/medianest/data/api/ProviderImageHttp.java` | Task 7b 推迟并删除；图片 OkHttp 须独立 A/B | 6、7b |
| `app/src/main/java/com/juying/medianest/ui/ImageLoader.java` | 保留 `HttpURLConnection` 基线、缓存、复用标签与占位图 | 6、7b、11 |
| `app/src/main/java/com/juying/medianest/ui/DetailActivity.java` | 保留 Jellyfin 基线图片加载 | 6、7b |
| `app/src/main/java/com/juying/medianest/ui/MainActivity.java` | 保留 Jellyfin 基线图片加载 | 6、7b |
| `app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java` | 保留 Jellyfin 基线图片加载 | 6、7b |
| `app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java` | 保留 Jellyfin 基线图片加载 | 6、7b |
| `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java` | 保留 Jellyfin 基线图片加载与直连路由 | 5、6、7b |
| `app/src/androidTest/java/com/juying/medianest/data/ProviderHttpAbInstrumentationTest.java` | 真机控制面 A/B，仅输出脱敏指标 | 7 |
| `app/src/main/java/com/juying/medianest/data/provider/fnos/CseSigner.java` | 固定 nonce/timestamp 的确定性签名入口 | 8 |
| `app/src/main/java/com/juying/medianest/data/provider/fnos/FnHttpTransport.java` | fnOS 传输端口与字节接口 | 9 |
| `app/src/main/java/com/juying/medianest/data/provider/fnos/HttpStackTransport.java` | 保留的 fnOS 基线适配器 | 9 |
| `app/src/main/java/com/juying/medianest/data/provider/fnos/FnOkHttpStack.java` | 严格 fnOS OkHttp HTTP/1.1 实现 | 9 |
| `app/src/main/java/com/juying/medianest/data/provider/fnos/FnNasApi.java` | 分阶段迁移签名控制面、图片与小型探测 | 10、11、12 |
| `app/src/main/java/com/juying/medianest/data/provider/fnos/WebAuthConfigFetcher.java` | 登录前网页签名参数获取迁移 | 10 |
| `app/src/main/java/com/juying/medianest/data/MediaApiFactory.java` | A/B 通过后选择 fnOS OkHttp 控制面 | 10 |
| `app/src/main/java/com/juying/medianest/data/api/FnImageHttp.java` | 严格 fnOS 图片字节读取 | 11 |
| `docs/ARCHITECTURE.md`、`docs/API.md`、`docs/COMPATIBILITY.md` | 记录最终网络边界与回退条件 | 13 |
| `app/src/test/java/com/juying/medianest/` | 全部纯 JVM 单元测试 | 1–6、8–12 |

---

### Task 1: 锁定依赖并建立全局脱敏边界

**Files:**
- Create: `app/src/main/java/com/juying/medianest/core/util/Sensitive.java`
- Create: `app/src/test/java/com/juying/medianest/core/util/SensitiveTest.java`
- Modify: `app/src/main/java/com/juying/medianest/core/util/L.java`
- Modify: `app/src/main/java/com/juying/medianest/data/api/HttpStack.java`
- Modify: `app/build.gradle`
- Test: `app/src/test/java/com/juying/medianest/core/util/SensitiveTest.java`

**Interfaces:**
- Consumes: 现有 `L.d/i/w/e` 调用签名。
- Produces: `Sensitive.safeUrl(String): String`、`Sensitive.sanitize(String): String`；所有 `L` 日志在输出前调用这两个方法。

- [ ] **Step 1: 在 app/build.gradle 中加入测试配置与锁定依赖**

在 `android` 闭包的 `lint` 闭包结束后加入：

```groovy
    testOptions {
        unitTests.returnDefaultValues = true
    }
```

把 `dependencies` 闭包改为包含以下现有依赖和新依赖：

```groovy
dependencies {
    implementation 'com.eclipsesource.minimal-json:minimal-json:0.9.5'
    implementation 'org.conscrypt:conscrypt-android:2.5.3'
    implementation 'com.google.android.exoplayer:exoplayer-core:2.19.1'
    implementation 'com.google.android.exoplayer:exoplayer-hls:2.19.1'
    implementation 'com.squareup.okhttp3:okhttp:3.12.13'
    implementation 'com.squareup.okio:okio:1.15.0'

    testImplementation 'junit:junit:4.13.2'
    testImplementation 'com.squareup.okhttp3:mockwebserver:3.12.13'
}
```

- [ ] **Step 2: 写脱敏失败测试**

创建 `SensitiveTest.java`：

```java
package com.juying.medianest.core.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SensitiveTest {
    @Test
    public void safeUrlRemovesCredentialsQueryAndFragment() {
        String safe = Sensitive.safeUrl(
                "https://user:pass@example.test:8920/video.ts?token=secret&x=1#part");
        assertEquals("https://example.test:8920/video.ts", safe);
    }

    @Test
    public void sanitizeRedactsSensitiveHeadersAndQueryValues() {
        String text = Sensitive.sanitize(
                "Authorization: MediaBrowser Token=\"abc\"\n"
                        + "authx=nonce=1&sign=xyz\n"
                        + "Cookie: sid=abc\n"
                        + "?api_key=key&X-Emby-Token=tok");
        assertFalse(text.contains("abc"));
        assertFalse(text.contains("xyz"));
        assertFalse(text.contains("api_key=key"));
        assertFalse(text.contains("X-Emby-Token=tok"));
        assertEquals(5, count(text, "[REDACTED]"));
    }

    @Test
    public void sanitizeKeepsOrdinaryDiagnostics() {
        assertEquals("HTTP 503 @ /Items", Sensitive.sanitize("HTTP 503 @ /Items"));
    }

    private static int count(String text, String needle) {
        int n = 0;
        int at = 0;
        while ((at = text.indexOf(needle, at)) >= 0) {
            n++;
            at += needle.length();
        }
        return n;
    }
}
```

- [ ] **Step 3: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.core.util.SensitiveTest
```

Expected: 编译失败，缺少 `Sensitive`。

- [ ] **Step 4: 实现 Sensitive.java**

```java
package com.juying.medianest.core.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Sensitive {
    private static final Pattern USER_INFO = Pattern.compile("^(https?://)[^/@]+@", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUERY_OR_FRAGMENT = Pattern.compile("[?#].*$");
    private static final Pattern SENSITIVE_ASSIGNMENT = Pattern.compile(
            "(?i)(authorization|authx|api[_-]?key|x-emby-token|access[_-]?token|token|password|cookie|set-cookie)"
                    + "([\\s\"'=:\\[]+)([^\\s,;&\"'\\]]+)");
    private static final Pattern SENSITIVE_QUERY = Pattern.compile(
            "(?i)([?&](?:authorization|authx|api[_-]?key|x-emby-token|access[_-]?token|token|password|cookie)=)"
                    + "[^&#\\s]+");
    private static final Pattern AUTHX_HEADER = Pattern.compile(
            "(?i)(authx\\s*[\"']?\\s*[:=]\\s*)([^\\r\\n,;]+)");
    private static final Pattern AUTHORIZATION_HEADER = Pattern.compile(
            "(?i)(authorization\\s*:\\s*)([^\\r\\n,;]+)");
    private static final Pattern COOKIE_HEADER = Pattern.compile(
            "(?i)((?:set-)?cookie\\s*:\\s*)([^\\r\\n,;]+)");

    private Sensitive() {
    }

    public static String safeUrl(String url) {
        if (url == null || url.length() == 0) {
            return "";
        }
        String value = QUERY_OR_FRAGMENT.matcher(url).replaceFirst("");
        Matcher userInfo = USER_INFO.matcher(value);
        if (userInfo.find()) {
            value = userInfo.replaceFirst("$1");
        }
        return value;
    }

    public static String sanitize(String text) {
        if (text == null || text.length() == 0) {
            return "";
        }
        String value = SENSITIVE_QUERY.matcher(text).replaceAll("$1[REDACTED]");
        value = AUTHX_HEADER.matcher(value).replaceAll("$1[REDACTED]");
        value = AUTHORIZATION_HEADER.matcher(value).replaceAll("$1[REDACTED]");
        value = COOKIE_HEADER.matcher(value).replaceAll("$1[REDACTED]");
        Matcher m = SENSITIVE_ASSIGNMENT.matcher(value);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(1) + m.group(2) + "[REDACTED]"));
        }
        m.appendTail(out);
        return out.toString();
    }
}
```

- [ ] **Step 5: 让 L.java 统一脱敏**

将 `L.java` 完整替换为：

```java
package com.juying.medianest.core.util;

import android.util.Log;

public final class L {
    private static final String TAG = "FnTV";

    public static void d(String where, String msg) {
        Log.d(TAG, line(where, msg));
    }

    public static void i(String where, String msg) {
        Log.i(TAG, line(where, msg));
    }

    public static void w(String where, String msg) {
        Log.w(TAG, line(where, msg));
    }

    public static void e(String where, String msg, Throwable t) {
        String error = t == null ? "" : " " + t.getClass().getName() + ": " + Sensitive.sanitize(t.getMessage());
        Log.e(TAG, line(where, msg) + error);
    }

    public static void e(String where, String msg) {
        Log.e(TAG, line(where, msg));
    }

    private static String line(String where, String msg) {
        return "[" + Sensitive.sanitize(where) + "] " + Sensitive.sanitize(msg);
    }

    private L() {
    }
}
```

- [ ] **Step 6: 让基线 HttpStack 也去除 URL 中的凭据和查询参数**

在 `HttpStack.java` 加入：

```java
import com.juying.medianest.core.util.Sensitive;
```

把 `shortUrl` 完整替换为：

```java
    private static String shortUrl(String url) {
        return Sensitive.safeUrl(url);
    }
```

- [ ] **Step 7: 验证测试、依赖版本与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.core.util.SensitiveTest
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency okhttp
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency okio
./gradlew :app:assembleDebug
```

Expected: 测试通过；OkHttp 解析为 3.12.13，Okio 解析为 1.15.0；APK 构建成功。

- [ ] **Step 8: 提交基础能力**

```bash
git add app/build.gradle app/src/main/java/com/juying/medianest/core/util/Sensitive.java app/src/main/java/com/juying/medianest/core/util/L.java app/src/main/java/com/juying/medianest/data/api/HttpStack.java app/src/test/java/com/juying/medianest/core/util/SensitiveTest.java docs/superpowers/plans/2026-11-29-provider-http-optimization.md
git commit -m "test: pin legacy-compatible OkHttp and add log redaction"
```

---

### Task 2: 实现 Jellyfin 专用 OkHttp 传输层

**Files:**
- Create: `app/src/main/java/com/juying/medianest/data/api/OkHttpClients.java`
- Create: `app/src/main/java/com/juying/medianest/data/api/JellyfinHttpStack.java`
- Create: `app/src/test/java/com/juying/medianest/data/api/JellyfinHttpStackTest.java`
- Modify: `app/src/main/java/com/juying/medianest/app/App.java`
- Test: `app/src/test/java/com/juying/medianest/data/api/JellyfinHttpStackTest.java`

**Interfaces:**
- Consumes: `HttpStack.Response`、`FnException`、`FailureReason`、`NetUtil.decodeText`。
- Produces: `OkHttpClients.installConscrypt(): void`、`OkHttpClients.withTimeouts(int,int): OkHttpClient`；`JellyfinHttpStack.request(String,String,Map,String,int,int): HttpStack.Response`、`requestBytes(String,Map,int,int,int): byte[]`、`newCall(String,String,Map,byte[]): Call`、`execute(Call): HttpStack.Response`、`probe(String,int): HttpStack.Response`。

- [ ] **Step 1: 写传输层失败测试**

创建 `JellyfinHttpStackTest.java`：

```java
package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.squareup.okhttp3.Call;
import com.squareup.okhttp3.OkHttpClient;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JellyfinHttpStackTest {
    private MockWebServer server;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void sendsAuthorizationAndUtf8FixedBody() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"ok\":true}"));
        Map<String, String> headers = new HashMap<String, String>();
        headers.put("Authorization", "MediaBrowser Token=\"runtime-token\"");
        HttpStack.Response r = JellyfinHttpStack.request("POST", server.url("/Items").toString(),
                headers, "{\"name\":\"中文\"}", 3000, 3000);
        assertTrue(r.ok());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("POST", request.getMethod());
        assertEquals("MediaBrowser Token=\"runtime-token\"", request.getHeader("Authorization"));
        assertEquals("{\"name\":\"中文\"}", request.getBody().readUtf8());
        assertEquals(17, request.getBodySize());
    }

    @Test
    public void transparentlyDecodesGzipAndLowercasesHeaders() throws Exception {
        okio.Buffer compressed = new okio.Buffer();
        okio.Okio.buffer(okio.Okio.gzipSink(compressed)).writeUtf8("{\"ok\":true}").close();
        server.enqueue(new MockResponse().addHeader("Content-Encoding", "gzip")
                .addHeader("Content-Type", "application/json").setBody(compressed));
        HttpStack.Response r = JellyfinHttpStack.request("GET", server.url("/Items").toString(),
                null, null, 3000, 3000);
        assertEquals("{\"ok\":true}", r.body);
        assertTrue(r.headers.containsKey("content-type"));
        assertFalse(r.headers.containsKey("Content-Type"));
    }

    @Test
    public void rejectsBodyLargerThanLimit() throws Exception {
        server.enqueue(new MockResponse().setBody(repeat('x', 1024)));
        try {
            JellyfinHttpStack.requestBytes(server.url("/large").toString(), null, 512, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertEquals(FailureReason.SERVER_ERROR, ex.reason);
            assertFalse(ex.detail.contains(server.url("/").toString()));
        }
    }

    @Test
    public void callCanBeCancelledBeforeExecute() throws Exception {
        server.enqueue(new MockResponse().setBodyDelay(2, TimeUnit.SECONDS));
        Call call = JellyfinHttpStack.newCall("GET", server.url("/slow").toString(), null, null);
        call.cancel();
        assertTrue(call.isCanceled());
        try {
            JellyfinHttpStack.execute(call);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(FailureReason.NETWORK_INTERRUPTED, expected.reason);
            assertEquals("请求已取消", expected.detail);
        }
    }

    @Test
    public void probeNeverThrows() {
        HttpStack.Response r = JellyfinHttpStack.probe("http://127.0.0.1:1/unreachable", 100);
        assertEquals(-1, r.status);
        assertFalse(r.body.contains("127.0.0.1:1"));
    }

    private static String repeat(char c, int n) {
        StringBuilder b = new StringBuilder(n);
        for (int i = 0; i < n; i++) b.append(c);
        return b.toString();
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.api.JellyfinHttpStackTest
```

Expected: 编译失败，缺少 `JellyfinHttpStack` 与 `OkHttpClients`。

- [ ] **Step 3: 实现共享客户端**

创建 `OkHttpClients.java`：

```java
package com.juying.medianest.data.api;

import com.juying.medianest.core.util.L;

import java.security.Security;
import java.util.Collections;

import okhttp3.ConnectionSpec;
import okhttp3.OkHttpClient;
import okhttp3.TlsVersion;

public final class OkHttpClients {
    private static final OkHttpClient BASE = new OkHttpClient.Builder()
            .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionSpecs(Collections.singletonList(new ConnectionSpec.Builder(
                    ConnectionSpec.MODERN_TLS).tlsVersions(TlsVersion.TLS_1_2).build()))
            .build();

    private OkHttpClients() {
    }

    public static void installConscrypt() {
        try {
            java.security.Provider provider = org.conscrypt.Conscrypt.newProvider();
            if (Security.getProvider(provider.getName()) == null) {
                Security.insertProviderAt(provider, 1);
            }
        } catch (Throwable t) {
            L.w("OkHttp", "Conscrypt 初始化失败，使用平台 TLS：" + t.getClass().getSimpleName());
        }
    }

    public static OkHttpClient withTimeouts(int connectMs, int readMs) {
        return BASE.newBuilder()
                .connectTimeout(connectMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .writeTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build();
    }
}
```

- [ ] **Step 4: 实现 JellyfinHttpStack.java**

```java
package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.NetUtil;
import com.juying.medianest.core.util.Sensitive;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

public final class JellyfinHttpStack {
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int MAX_CONTROL_BODY = 512 * 1024;

    private JellyfinHttpStack() {
    }

    public static HttpStack.Response request(String method, String url, Map<String, String> headers,
                                             String body, int connectMs, int readMs) throws FnException {
        byte[] bytes = body == null ? null : body.getBytes(UTF_8);
        return execute(newCall(method, url, headers, bytes, connectMs, readMs));
    }

    public static byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                                      int connectMs, int readMs) throws FnException {
        return executeBytes(newCall("GET", url, headers, null, connectMs, readMs), maxBytes);
    }

    public static Call newCall(String method, String url, Map<String, String> headers, byte[] body)
            throws FnException {
        return newCall(method, url, headers, body, 5000, 10000);
    }

    private static Call newCall(String method, String url, Map<String, String> headers, byte[] body,
                                int connectMs, int readMs) throws FnException {
        if (url == null || url.length() == 0) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "请求地址为空");
        }
        Request.Builder builder = new Request.Builder().url(url);
        builder.header("User-Agent", "FnTV/1.0 (Android TV Client)");
        builder.header("Accept", "application/json, */*");
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    builder.header(entry.getKey(), entry.getValue());
                }
            }
        }
        RequestBody requestBody = null;
        boolean hasBody = body != null || "POST".equalsIgnoreCase(method)
                || "PUT".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method);
        if (hasBody && !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
            requestBody = RequestBody.create(JSON, body == null ? new byte[0] : body);
        }
        builder.method(method.toUpperCase(java.util.Locale.US), requestBody);
        return OkHttpClients.withTimeouts(connectMs, readMs).newCall(builder.build());
    }

    public static HttpStack.Response execute(Call call) throws FnException {
        try {
            Response response = call.execute();
            try {
                HttpStack.Response out = new HttpStack.Response();
                out.status = response.code();
                for (Map.Entry<String, java.util.List<String>> entry : response.headers().toMultimap().entrySet()) {
                    if (!entry.getValue().isEmpty()) {
                        out.headers.put(entry.getKey().toLowerCase(java.util.Locale.US), entry.getValue().get(0));
                    }
                }
                ResponseBody body = response.body();
                out.body = body == null ? "" : NetUtil.decodeText(readBytes(body, MAX_CONTROL_BODY));
                return out;
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (SocketTimeoutException ex) {
            throw new FnException(FailureReason.TIMEOUT, "请求超时");
        } catch (UnknownHostException ex) {
            throw new FnException(FailureReason.DNS_FAILED, "无法解析服务器地址");
        } catch (ConnectException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "端口未开放或主机不可达");
        } catch (IOException ex) {
            String message = ex.getMessage() == null ? "" : ex.getMessage().toLowerCase(java.util.Locale.US);
            FailureReason reason = message.contains("canceled") ? FailureReason.NETWORK_INTERRUPTED
                    : FailureReason.CONNECTION_FAILED;
            throw new FnException(reason, reason == FailureReason.NETWORK_INTERRUPTED
                    ? "请求已取消" : "网络连接失败：" + ex.getClass().getSimpleName(), 0, 0, ex);
        }
    }

    private static byte[] executeBytes(Call call, int maxBytes) throws FnException {
        try {
            Response response = call.execute();
            try {
                if (response.code() < 200 || response.code() >= 300) {
                    throw new FnException(FailureReason.SERVER_ERROR, "读取媒体数据失败 HTTP " + response.code());
                }
                ResponseBody body = response.body();
                return body == null ? new byte[0] : readBytes(body, maxBytes);
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "读取媒体数据失败：" + ex.getClass().getSimpleName());
        }
    }

    private static byte[] readBytes(ResponseBody body, int limit) throws IOException, FnException {
        Buffer buffer = new Buffer();
        long total = 0;
        okio.Source source = body.source();
        while (total <= limit) {
            long read = source.read(buffer, Math.min(8192, limit + 1 - total));
            if (read <= 0) break;
            total += read;
        }
        if (total > limit) {
            throw new FnException(FailureReason.SERVER_ERROR, "响应超过 " + limit + " 字节上限");
        }
        return buffer.readByteArray();
    }

    public static HttpStack.Response probe(String url, int timeoutMs) {
        try {
            return request("GET", url, Collections.<String, String>emptyMap(), null, timeoutMs, timeoutMs);
        } catch (FnException ex) {
            HttpStack.Response out = new HttpStack.Response();
            out.status = -1;
            out.body = Sensitive.sanitize(ex.detail);
            return out;
        }
    }
}
```

- [ ] **Step 5: 在 App 启动时安装 Conscrypt**

在 `App.onCreate()` 的 `super.onCreate();` 后加入：

```java
        com.juying.medianest.data.api.OkHttpClients.installConscrypt();
```

- [ ] **Step 6: 运行传输测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.api.JellyfinHttpStackTest
./gradlew :app:assembleDebug
```

Expected: Authorization、UTF-8 固定 body、gzip、小写头、512KB 上限、取消与 probe 测试全部通过。

- [ ] **Step 7: 提交传输层**

```bash
git add app/src/main/java/com/juying/medianest/data/api/OkHttpClients.java app/src/main/java/com/juying/medianest/data/api/JellyfinHttpStack.java app/src/main/java/com/juying/medianest/app/App.java app/src/test/java/com/juying/medianest/data/api/JellyfinHttpStackTest.java
git commit -m "feat(network): add Jellyfin OkHttp control transport"
```

---

### Task 3: 将 Jellyfin 控制面迁移到 OkHttp

**Files:**
- Create: `app/src/test/java/com/juying/medianest/data/provider/jellyfin/JellyfinApiTest.java`
- Modify: `app/src/main/java/com/juying/medianest/data/provider/jellyfin/JellyfinApi.java`
- Test: `app/src/test/java/com/juying/medianest/data/provider/jellyfin/JellyfinApiTest.java`

**Interfaces:**
- Consumes: Task 2 的 `JellyfinHttpStack.request/probe`。
- Produces: `JellyfinApi.login(ServerConfig)`、`requestAuthenticated(String,String,String,Map,Map)` 的现有签名不变；401 最多触发一次 `login` 和一次原请求重放。

- [ ] **Step 1: 在切换前保留 Jellyfin 基线标签**

```bash
git tag ab/jellyfin-httpstack-baseline-20261129
```

- [ ] **Step 2: 写 401 与 Authorization 失败测试**

创建 `JellyfinApiTest.java`：

```java
package com.juying.medianest.data.provider.jellyfin;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.ServerConfig;
import com.squareup.okhttp3.mockwebserver.Dispatcher;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JellyfinApiTest {
    private MockWebServer server;
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<RecordedRequest>();

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                String path = request.getPath();
                if (path.startsWith("/Users/AuthenticateByName")) {
                    return new MockResponse().setBody("{\"AccessToken\":\"new-token\",\"User\":{\"Id\":\"user-1\"}}");
                }
                if (path.startsWith("/UserViews")) {
                    String auth = request.getHeader("Authorization");
                    if ("MediaBrowser Token=\"old-token\"".equals(auth)) {
                        return new MockResponse().setResponseCode(401).setBody("unauthorized");
                    }
                    return new MockResponse().setBody("{\"Items\":[]}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void unauthorizedRequestReloginsAndReplaysOnce() throws Exception {
        ServerConfig cfg = config();
        cfg.token = "old-token";
        cfg.userId = "user-1";
        new JellyfinApi().listLibraries(cfg);
        assertEquals("new-token", cfg.token);
        assertEquals(2, countPath("/UserViews"));
        assertEquals(1, countPath("/Users/AuthenticateByName"));
        RecordedRequest replay = requests.get(2);
        assertEquals("MediaBrowser Token=\"new-token\"", replay.getHeader("Authorization"));
        RecordedRequest login = requests.get(1);
        assertTrue(login.getHeader("Authorization").contains("DeviceId="));
        assertFalse(login.getHeader("Authorization").contains("new-token"));
    }

    @Test
    public void secondUnauthorizedResponseIsNotRetriedAgain() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                requests.add(request);
                if (request.getPath().startsWith("/Users/AuthenticateByName")) {
                    return new MockResponse().setBody("{\"AccessToken\":\"new-token\",\"User\":{\"Id\":\"user-1\"}}");
                }
                return new MockResponse().setResponseCode(401);
            }
        });
        ServerConfig cfg = config();
        cfg.token = "old-token";
        cfg.userId = "user-1";
        try {
            new JellyfinApi().listLibraries(cfg);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(401, expected.httpCode);
        }
        assertEquals(1, countPath("/Users/AuthenticateByName"));
        assertEquals(2, countPath("/UserViews"));
    }

    private ServerConfig config() {
        ServerConfig cfg = new ServerConfig();
        cfg.apiMode = "JELLYFIN";
        cfg.baseUrl = server.url("/").toString();
        cfg.username = "test-user";
        cfg.password = "test-password";
        cfg.deviceId = "test-device";
        cfg.connectTimeoutMs = 3000;
        cfg.readTimeoutMs = 3000;
        return cfg;
    }

    private int countPath(String prefix) {
        int n = 0;
        for (RecordedRequest request : requests) {
            if (request.getPath().startsWith(prefix)) n++;
        }
        return n;
    }
}
```

- [ ] **Step 3: 运行测试确认当前 HttpStack 仍可通过对旧协议测试，但切换点尚未完成**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.jellyfin.JellyfinApiTest
```

Expected: 旧实现可能通过协议断言；随后修改必须保持这些断言通过，并用 Task 13 的源码检查确认不存在 Jellyfin `HttpStack` 调用。

- [ ] **Step 4: 替换 JellyfinApi 的直接网络调用**

删除：

```java
import com.juying.medianest.data.api.HttpStack;
```

加入：

```java
import com.juying.medianest.data.api.JellyfinHttpStack;
```

把 `subtitleContent` 的调用替换为：

```java
        Response response = JellyfinHttpStack.request("GET", guid,
                Collections.singletonMap("Authorization", authorizationHeader(cfg)), null,
                cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

把 `probe` 的调用替换为：

```java
        Response response = JellyfinHttpStack.probe(NetUtil.join(baseUrl, "/System/Info/Public"), 2500);
```

把 `rawCall` 完整替换为：

```java
    private Response rawCall(ServerConfig cfg, String method, String path,
                             Map<String, String> params, Map<String, Object> body,
                             String authorization, boolean authenticated) throws FnException {
        Map<String, String> headers = new LinkedHashMap<String, String>();
        if (authorization != null && authorization.length() > 0) {
            headers.put("Authorization", authorization);
        }
        String json = body == null ? null : Json.stringify(body);
        Response response = JellyfinHttpStack.request(method, buildUrl(cfg.baseUrl, path, params),
                headers, json, cfg.connectTimeoutMs, cfg.readTimeoutMs);
        if (!response.ok()) {
            if (authenticated && response.status == 401) {
                return response;
            }
            throw FnException.fromHttp(response.status, path);
        }
        return response;
    }
```

- [ ] **Step 5: 消除静态辅助方法创建新 API 实例的行为**

把 `playbackInfo`、`postedPlaybackInfo`、`resolveLibraries`、`resolveLibrary` 中所有 `new JellyfinApi().requestAuthenticated` 调用改为当前实例的 `requestAuthenticated` 调用，并把 `resolveLibraries` 中的 `new JellyfinApi().listLibraries` 改为当前实例的 `listLibraries` 调用。四个辅助方法从 `static` 改为实例方法；`firstSource`、`fillStreamInfo` 等无状态辅助方法保持 `static`。`playbackInfo` 改为：

```java
    private Map<String, Object> playbackInfo(ServerConfig cfg, MediaItem item)
            throws FnException {
        Object data = requestAuthenticated(cfg, "GET", playbackInfoPath(item), baseParams(cfg), null);
        return Json.map(data);
    }
```

`playbackInfoPath` 在 Task 4 实现；本 Task 先加入不改变点播行为的完整方法：

```java
    private static String playbackInfoPath(MediaItem item) {
        return "/Items/" + enc(item.guid) + "/PlaybackInfo";
    }
```

- [ ] **Step 6: 运行控制面测试并确认没有遗漏**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.jellyfin.JellyfinApiTest
./gradlew :app:assembleDebug
```

Expected: 旧 token 请求 401 后恰好登录一次、使用新 token 重放一次；第二次 401 直接抛出。

- [ ] **Step 7: 提交 Jellyfin 控制面迁移**

```bash
git add app/src/main/java/com/juying/medianest/data/provider/jellyfin/JellyfinApi.java app/src/test/java/com/juying/medianest/data/provider/jellyfin/JellyfinApiTest.java
git commit -m "feat(jellyfin): move control API calls to OkHttp"
```

---

### Task 4: 保留官方转码地址、请求头与直播打开语义

**Files:**
- Create: `app/src/test/java/com/juying/medianest/data/provider/jellyfin/JellyfinPlaybackTest.java`
- Modify: `app/src/main/java/com/juying/medianest/core/model/StreamCandidate.java`
- Modify: `app/src/main/java/com/juying/medianest/data/provider/jellyfin/JellyfinApi.java`
- Test: `app/src/test/java/com/juying/medianest/data/provider/jellyfin/JellyfinPlaybackTest.java`
- Test: `app/src/test/java/com/juying/medianest/core/model/StreamCandidateTest.java`

**Interfaces:**
- Consumes: Task 3 的实例 `requestAuthenticated`。
- Produces: `StreamCandidate.requestHeaders: Map<String,String>`、`directPlayback: boolean`、`officialPlaybackUrl: boolean`；`JellyfinApi.getStreams(ServerConfig,MediaItem,PlaybackRequest)` 保持签名；`resolveTranscodeUrl` 对官方 URL 原样返回。

- [ ] **Step 1: 扩展 StreamCandidate 的运行时字段**

在 `StreamCandidate` 的 `public int score = 0;` 后加入：

```java
    /** 官方 RequiredHttpHeaders，只存在于运行时，不写入 JSON 或日志。 */
    public Map<String, String> requestHeaders = new LinkedHashMap<String, String>();
    /** Jellyfin 官方候选是否允许内部播放器直连。 */
    public boolean directPlayback;
    /** URL 已由 PlaybackInfo 生成，不得再次拼 master.m3u8。 */
    public boolean officialPlaybackUrl;
```

在 `copy()` 的 `s.score = score;` 后加入：

```java
        s.requestHeaders.putAll(requestHeaders);
        s.directPlayback = directPlayback;
        s.officialPlaybackUrl = officialPlaybackUrl;
```

不要把这些字段加入 `toJson()` 或 `fromJson()`。

- [ ] **Step 2: 写候选复制与敏感头不序列化测试**

创建 `StreamCandidateTest.java`：

```java
package com.juying.medianest.core.model;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StreamCandidateTest {
    @Test
    public void copyKeepsRuntimeHeadersWithoutSharingMap() {
        StreamCandidate source = new StreamCandidate();
        source.id = "jellyfin:source:original";
        source.directPlayback = true;
        source.requestHeaders.put("X-Playback-Token", "runtime-secret");
        StreamCandidate copy = source.copy();
        copy.requestHeaders.put("X-Other", "value");
        assertEquals(1, source.requestHeaders.size());
        assertTrue(copy.directPlayback);
    }

    @Test
    public void jsonNeverPersistsRuntimeHeadersOrDirectFlags() {
        StreamCandidate candidate = new StreamCandidate();
        candidate.requestHeaders.put("Authorization", "runtime-secret");
        candidate.directPlayback = true;
        candidate.officialPlaybackUrl = true;
        String json = com.juying.medianest.core.util.Json.stringify(candidate.toJson());
        assertFalse(json.contains("runtime-secret"));
        assertFalse(json.contains("requestHeaders"));
        assertFalse(json.contains("directPlayback"));
        assertFalse(json.contains("officialPlaybackUrl"));
    }
}
```

- [ ] **Step 3: 写官方 URL、RequiredHttpHeaders 与直播测试**

创建 `JellyfinPlaybackTest.java`：

```java
package com.juying.medianest.data.provider.jellyfin;

import com.juying.medianest.core.model.MediaItem;
import com.juying.medianest.core.model.ServerConfig;
import com.juying.medianest.core.model.StreamCandidate;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JellyfinPlaybackTest {
    private MockWebServer server;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void keepsOfficialTranscodingUrlAndRequiredHeaders() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"MediaSources\":[{"
                + "\"Id\":\"source-1\",\"Container\":\"mkv\",\"Protocol\":\"Http\","
                + "\"SupportsDirectStream\":true,"
                + "\"TranscodingUrl\":\"/Videos/item-1/master.m3u8?PlaySessionId=session-1\","
                + "\"RequiredHttpHeaders\":{\"X-Playback-Token\":\"header-secret\"}}]}"));
        MediaItem item = item("Movie");
        List<StreamCandidate> candidates = new JellyfinApi().getStreams(config(), item, null);
        StreamCandidate tx = find(candidates, ":transcode");
        assertTrue(tx.officialPlaybackUrl);
        assertEquals("/Videos/item-1/master.m3u8?PlaySessionId=session-1",
                tx.url.substring(server.url("/").toString().length() - 1));
        assertEquals("header-secret", tx.requestHeaders.get("X-Playback-Token"));
        assertEquals(tx.url, new JellyfinApi().resolveTranscodeUrl(config(), item, tx));
        assertFalse(tx.toJson().toString().contains("header-secret"));
    }

    @Test
    public void liveUsesLiveStreamIdAndSendsAutoOpen() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"MediaSources\":[{"
                + "\"Id\":\"channel-source\",\"Container\":\"ts\",\"Protocol\":\"Live\","
                + "\"LiveStreamId\":\"live-42\",\"RequiresOpening\":true,"
                + "\"AutoOpenLiveStream\":true}]}"));
        MediaItem item = item("LiveChannel");
        List<StreamCandidate> candidates = new JellyfinApi().getStreams(config(), item, null);
        StreamCandidate original = find(candidates, ":original");
        assertTrue(original.id.startsWith("live:"));
        assertTrue(original.url.contains("/Videos/live-42/stream.ts"));
        assertTrue(original.directPlayback);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/Items/item-1/PlaybackInfo", request.getPath().split("\\?")[0]);
        assertTrue(request.getBody().readUtf8().contains("\"AutoOpenLiveStream\":true"));
    }

    private MediaItem item(String type) {
        MediaItem item = new MediaItem();
        item.guid = "item-1";
        item.mediaGuid = "item-1";
        item.mediaType = type;
        item.type = type;
        item.title = "Test item";
        item.container = "mkv";
        return item;
    }

    private ServerConfig config() {
        ServerConfig cfg = new ServerConfig();
        cfg.apiMode = "JELLYFIN";
        cfg.baseUrl = server.url("/").toString();
        cfg.userId = "user-1";
        cfg.token = "runtime-token";
        cfg.deviceId = "test-device";
        cfg.connectTimeoutMs = 3000;
        cfg.readTimeoutMs = 3000;
        return cfg;
    }

    private StreamCandidate find(List<StreamCandidate> candidates, String suffix) {
        for (StreamCandidate candidate : candidates) {
            if (candidate.id.endsWith(suffix)) return candidate;
        }
        throw new AssertionError("missing candidate " + suffix);
    }
}
```

- [ ] **Step 4: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.jellyfin.JellyfinPlaybackTest --tests com.juying.medianest.core.model.StreamCandidateTest
```

Expected: 缺少运行时字段，直播请求未发送 `AutoOpenLiveStream=true`，`LiveStreamId` 未被使用，官方转码 URL 被重写。

- [ ] **Step 5: 替换 getStreams**

把 `getStreams(ServerConfig, MediaItem, PlaybackRequest)` 完整替换为：

```java
    public List<StreamCandidate> getStreams(ServerConfig cfg, MediaItem item,
                                            PlaybackRequest request) throws FnException {
        if (request != null) cfg = request.applyTo(cfg);
        List<StreamCandidate> out = new ArrayList<StreamCandidate>();
        List<Object> sources = Json.list(postedPlaybackInfo(cfg, item, request).get("MediaSources"));
        for (int i = 0; i < sources.size(); i++) {
            Map<String, Object> source = Json.map(sources.get(i));
            String sourceId = Json.str(source, "Id", item.guid);
            String container = Json.str(source, "Container", "mp4");
            boolean live = "Live".equalsIgnoreCase(Json.str(source, "Protocol", ""))
                    || "LiveChannel".equalsIgnoreCase(item.mediaType);
            String liveStreamId = Json.str(source, "LiveStreamId", "");
            if (live && Json.bool(source, "RequiresOpening", false) && liveStreamId.length() == 0) {
                throw new FnException(FailureReason.SERVER_ERROR,
                        "Jellyfin 直播源需要打开但未返回 LiveStreamId");
            }
            MediaItem sourceItem = MediaItem.fromJson(item.toJson());
            sourceItem.mediaGuid = sourceId;
            fillStreamInfo(sourceItem, source);
            if (i == 0) item.mediaGuid = sourceId;

            StreamCandidate original = StreamCandidate.original(
                    sourceStreamUrl(cfg, item, source, container, liveStreamId), sourceItem);
            original.id = (live ? "live:" : "") + "jellyfin:" + sourceId + ":original";
            original.label = "Jellyfin 原始流 · " + item.title;
            original.protocol = "http";
            original.requestHeaders.putAll(requiredHeaders(source));
            original.directPlayback = true;
            out.add(original);

            if (Json.bool(source, "SupportsDirectStream", false)
                    && !"mp4".equalsIgnoreCase(container)) {
                StreamCandidate remux = original.copy();
                remux.id = "jellyfin:" + sourceId + ":remux";
                String videoId = liveStreamId.length() > 0 ? liveStreamId : item.guid;
                remux.url = NetUtil.join(cfg.baseUrl, "/Videos/" + enc(videoId)
                        + "/stream.mp4?static=true&mediaSourceId=" + enc(sourceId));
                remux.container = "mp4";
                remux.label = "Jellyfin 重封装 · MP4";
                out.add(remux);
            }

            String transcodeUrl = Json.str(source, "TranscodingUrl", "");
            if (transcodeUrl.length() > 0) {
                StreamCandidate transcode = new StreamCandidate();
                transcode.id = "jellyfin:" + sourceId + ":transcode";
                transcode.url = absoluteUrl(cfg.baseUrl, transcodeUrl);
                transcode.session = playbackSession(transcode.url);
                transcode.source = com.juying.medianest.core.model.StreamSource.NAS_TRANSCODE;
                transcode.label = "Jellyfin 官方转码流";
                transcode.container = "ts";
                transcode.videoCodec = request != null ? request.videoCodec
                        : (cfg.transcodeVideoEncoder.length() > 0 ? cfg.transcodeVideoEncoder : "h264");
                transcode.audioCodec = request != null ? request.audioCodec
                        : (cfg.transcodeAudioEncoder.length() > 0 ? cfg.transcodeAudioEncoder : "ac3");
                transcode.audioChannels = request != null ? request.audioChannels
                        : (cfg.transcodeAudioChannels > 0 ? cfg.transcodeAudioChannels : 2);
                transcode.mediaSourceId = sourceId;
                transcode.protocol = "hls";
                transcode.width = request != null ? request.width
                        : targetWidth(cfg.transcodeResolution, sourceItem.width);
                transcode.height = request != null ? request.height
                        : targetHeight(cfg.transcodeResolution, sourceItem.height);
                transcode.bitrateKbps = (request != null ? request.bitrateBps
                        : (cfg.transcodeBitrateBps > 0 ? cfg.transcodeBitrateBps : 12000000)) / 1000;
                transcode.bitDepth = 8;
                transcode.hdr = false;
                transcode.requestHeaders.putAll(requiredHeaders(source));
                transcode.directPlayback = true;
                transcode.officialPlaybackUrl = true;
                out.add(transcode);
            }
        }
        return out;
    }
```

加入完整辅助方法：

```java
    private static String sourceStreamUrl(ServerConfig cfg, MediaItem item,
                                          Map<String, Object> source, String container,
                                          String liveStreamId) {
        String videoId = liveStreamId.length() > 0 ? liveStreamId : item.guid;
        return NetUtil.join(cfg.baseUrl, "/Videos/" + enc(videoId) + "/stream."
                + enc(container) + "?static=true&mediaSourceId=" + enc(Json.str(source, "Id", item.guid)));
    }

    static Map<String, String> requiredHeaders(Map<String, Object> source) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        Map<String, Object> values = Json.map(source.get("RequiredHttpHeaders"));
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey();
            String lower = key.toLowerCase(java.util.Locale.US);
            if (key.length() == 0 || entry.getValue() == null || "authorization".equals(lower) || "host".equals(lower)
                    || "content-length".equals(lower) || "transfer-encoding".equals(lower)
                    || "connection".equals(lower) || "cookie".equals(lower)) {
                continue;
            }
            out.put(key, String.valueOf(entry.getValue()));
        }
        return out;
    }

    private static String playbackInfoPath(MediaItem item) {
        return "/Items/" + enc(item.guid) + "/PlaybackInfo";
    }
```

把 `postedPlaybackInfo` 改为实例方法，并在构造 `body` 后、请求前加入：

```java
        if ("LiveChannel".equalsIgnoreCase(item.mediaType)) {
            body.put("AutoOpenLiveStream", Boolean.TRUE);
        }
```

把该方法的请求地址改为：

```java
        Object data = requestAuthenticated(cfg, "POST", playbackInfoPath(item), baseParams(cfg), body);
```

- [ ] **Step 6: 官方 TranscodingUrl 不再被 resolveTranscodeUrl 重写**

在 `resolveTranscodeUrl(ServerConfig, MediaItem, StreamCandidate, PlaybackRequest)` 的 `if (request != null) cfg = request.applyTo(cfg);` 后加入：

```java
        if (tx.officialPlaybackUrl && tx.url.length() > 0) {
            return tx.url;
        }
```

- [ ] **Step 7: 运行播放契约测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.jellyfin.JellyfinPlaybackTest --tests com.juying.medianest.core.model.StreamCandidateTest
./gradlew :app:assembleDebug
```

Expected: 官方 URL 原样保留；请求头只存在运行时；直播使用 `LiveStreamId` 与 `AutoOpenLiveStream=true`。

- [ ] **Step 8: 提交播放元数据契约**

```bash
git add app/src/main/java/com/juying/medianest/core/model/StreamCandidate.java app/src/main/java/com/juying/medianest/data/provider/jellyfin/JellyfinApi.java app/src/test/java/com/juying/medianest/core/model/StreamCandidateTest.java app/src/test/java/com/juying/medianest/data/provider/jellyfin/JellyfinPlaybackTest.java
git commit -m "feat(jellyfin): preserve official playback URLs and live metadata"
```

---

### Task 5: 实现 Jellyfin 直连优先与一次性 AuthProxy 回退

**Files:**
- Create: `app/src/main/java/com/juying/medianest/player/JellyfinDirectRoute.java`
- Create: `app/src/main/java/com/juying/medianest/player/PlaybackHeaders.java`
- Create: `app/src/test/java/com/juying/medianest/player/JellyfinDirectRouteTest.java`
- Create: `app/src/test/java/com/juying/medianest/player/AuthProxyHeaderTest.java`
- Modify: `app/src/main/java/com/juying/medianest/player/AuthProxy.java`
- Modify: `app/src/main/java/com/juying/medianest/app/App.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/player/Exo2Engine.java`
- Modify: `app/src/main/java/com/juying/medianest/player/MediaPlayerEngine.java`
- Test: `app/src/test/java/com/juying/medianest/player/JellyfinDirectRouteTest.java`
- Test: `app/src/test/java/com/juying/medianest/player/AuthProxyHeaderTest.java`

**Interfaces:**
- Consumes: Task 4 的 `StreamCandidate.requestHeaders/directPlayback`。
- Produces: `PlaybackHeaders.merge(String,Map): Map<String,String>`；`JellyfinDirectRoute.requiresProxy(StreamCandidate,String,boolean,boolean): boolean`、`fallbackOnce(StreamCandidate,String,int): boolean`、`proxyFallbackCount(): int`、`reset(): void`；`AuthProxy.setRequestHeaders(Map): void`；`App.proxy(String,String,Map): AuthProxy`。

- [ ] **Step 1: 写路由状态机失败测试**

创建 `JellyfinDirectRouteTest.java`：

```java
package com.juying.medianest.player;

import com.juying.medianest.core.model.StreamCandidate;

import org.junit.Test;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class JellyfinDirectRouteTest {
    @Test
    public void internalExoHlsStaysDirect() {
        StreamCandidate c = candidate("hls");
        assertFalse(new JellyfinDirectRoute().requiresProxy(c, "http://server.test", false, true));
    }

    @Test
    public void externalPlayerAndLegacyHlsRequireProxy() {
        JellyfinDirectRoute route = new JellyfinDirectRoute();
        assertTrue(route.requiresProxy(candidate("hls"), "http://server.test", true, true));
        assertTrue(route.requiresProxy(candidate("hls"), "http://server.test", false, false));
        assertFalse(route.requiresProxy(candidate("http"), "http://server.test", false, false));
    }

    @Test
    public void proxyFallbackHappensOnceAfterSecondDirectFailure() {
        JellyfinDirectRoute route = new JellyfinDirectRoute();
        StreamCandidate c = candidate("http");
        assertFalse(route.fallbackOnce(c, "http://server.test", 1));
        assertTrue(route.fallbackOnce(c, "http://server.test", 2));
        assertFalse(route.fallbackOnce(c, "http://server.test", 3));
        assertEquals(1, route.proxyFallbackCount());
        route.reset();
        assertTrue(route.fallbackOnce(c, "http://server.test", 2));
    }

    @Test
    public void authorizationCannotBeOverriddenByRequiredHeaders() {
        StreamCandidate c = candidate("http");
        c.requestHeaders.put("Authorization", "wrong-token");
        java.util.Map<String, String> merged = PlaybackHeaders.merge("MediaBrowser Token=\"right-token\"",
                c.requestHeaders);
        assertEquals("MediaBrowser Token=\"right-token\"", merged.get("Authorization"));
        assertTrue(PlaybackHeaders.forLocalProxy("http://127.0.0.1:1234/video").isEmpty());
    }

    @Test
    public void crossOriginUrlIsNeverProxied() {
        StreamCandidate candidate = candidate("http");
        candidate.url = "http://other.test/Videos/item/stream.ts";
        assertFalse(new JellyfinDirectRoute().fallbackOnce(candidate,
                "http://server.test", 2));
    }

    private StreamCandidate candidate(String protocol) {
        StreamCandidate c = new StreamCandidate();
        c.id = "jellyfin:source:original";
        c.url = "http://server.test/Videos/item/stream.ts";
        c.protocol = protocol;
        c.directPlayback = true;
        c.requestHeaders.put("X-Playback-Token", "secret");
        return c;
    }
}
```

- [ ] **Step 2: 实现纯 JVM 路由与请求头合并**

创建 `JellyfinDirectRoute.java`：

```java
package com.juying.medianest.player;

import com.juying.medianest.core.model.StreamCandidate;

import java.net.URI;
import java.util.HashSet;
import java.util.Set;

public final class JellyfinDirectRoute {
    private final Set<String> proxyAttempted = new HashSet<String>();

    public boolean requiresProxy(StreamCandidate candidate, String serverBaseUrl,
                                 boolean externalPlayer, boolean sendsHeadersOnSegments) {
        if (candidate == null || !candidate.directPlayback || candidate.requestHeaders.isEmpty()
                || !sameOrigin(candidate.url, serverBaseUrl)) {
            return false;
        }
        return externalPlayer || ("hls".equalsIgnoreCase(candidate.protocol) && !sendsHeadersOnSegments);
    }

    public boolean fallbackOnce(StreamCandidate candidate, String serverBaseUrl, int directFailures) {
        if (candidate == null || !candidate.directPlayback || directFailures < 2
                || !sameOrigin(candidate.url, serverBaseUrl)
                || !proxyAttempted.add(candidate.id)) {
            return false;
        }
        return true;
    }

    public void reset() {
        proxyAttempted.clear();
    }

    public int proxyFallbackCount() {
        return proxyAttempted.size();
    }

    private static boolean sameOrigin(String first, String second) {
        try {
            URI a = new URI(first);
            URI b = new URI(second);
            return a.getScheme().equalsIgnoreCase(b.getScheme())
                    && host(a).equalsIgnoreCase(host(b)) && port(a) == port(b);
        } catch (Exception e) {
            return false;
        }
    }

    private static String host(URI uri) {
        return uri.getHost() == null ? "" : uri.getHost();
    }

    private static int port(URI uri) {
        return uri.getPort() >= 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
    }
}
```

创建 `PlaybackHeaders.java`：

```java
package com.juying.medianest.player;

import java.util.LinkedHashMap;
import java.util.Map;

public final class PlaybackHeaders {
    private PlaybackHeaders() {
    }

    public static Map<String, String> merge(String authorization, Map<String, String> required) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (required != null) {
            for (Map.Entry<String, String> entry : required.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null
                        && !"authorization".equalsIgnoreCase(entry.getKey())) {
                    out.put(entry.getKey(), entry.getValue());
                }
            }
        }
        if (authorization != null && authorization.length() > 0) {
            out.put("Authorization", authorization);
        }
        return out;
    }

    public static Map<String, String> forLocalProxy(String url) {
        return url != null && url.startsWith("http://127.0.0.1:")
                ? new LinkedHashMap<String, String>() : null;
    }
}
```

- [ ] **Step 3: 运行路由测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.player.JellyfinDirectRouteTest
```

Expected: 缺少两个类。

- [ ] **Step 4: 让 AuthProxy 保存并发送额外请求头**

在 `AuthProxy` 的 `private volatile String token;` 后加入：

```java
    private volatile Map<String, String> requestHeaders = new java.util.HashMap<String, String>();
```

在 `setToken` 后加入：

```java
    public void setRequestHeaders(Map<String, String> headers) {
        Map<String, String> copy = new java.util.HashMap<String, String>();
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                String key = entry.getKey() == null ? "" : entry.getKey();
                String lower = key.toLowerCase(java.util.Locale.US);
                if (entry.getValue() != null && !"authorization".equals(lower) && !"host".equals(lower)
                        && !"content-length".equals(lower) && !"connection".equals(lower)) {
                    copy.put(key, entry.getValue());
                }
            }
        }
        requestHeaders = copy;
    }
```

在 `open(String path, String range, String tokenValue)` 的 `conn.setRequestProperty("Connection", "close");` 后加入：

```java
        Map<String, String> extras = requestHeaders;
        for (Map.Entry<String, String> entry : extras.entrySet()) {
            conn.setRequestProperty(entry.getKey(), entry.getValue());
        }
```

把 `rewrite` 的前缀判断：

```java
        if (upstreamBase != null && !url.startsWith(upstreamBase)) {
            return url;
        }
```

替换为严格 origin 判断：

```java
        if (!sameOrigin(url, upstreamBase)) {
            return url;
        }
```

加入：

```java
    private static boolean sameOrigin(String first, String second) {
        try {
            java.net.URI a = new java.net.URI(first);
            java.net.URI b = new java.net.URI(second);
            String ah = a.getHost() == null ? "" : a.getHost();
            String bh = b.getHost() == null ? "" : b.getHost();
            int ap = a.getPort() >= 0 ? a.getPort() : ("https".equalsIgnoreCase(a.getScheme()) ? 443 : 80);
            int bp = b.getPort() >= 0 ? b.getPort() : ("https".equalsIgnoreCase(b.getScheme()) ? 443 : 80);
            return a.getScheme().equalsIgnoreCase(b.getScheme()) && ah.equalsIgnoreCase(bh) && ap == bp;
        } catch (Exception e) {
            return false;
        }
    }
```

- [ ] **Step 5: 写 AuthProxy 请求头透传测试**

创建 `AuthProxyHeaderTest.java`：

```java
package com.juying.medianest.player;

import com.juying.medianest.core.util.Sensitive;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class AuthProxyHeaderTest {
    @Test
    public void forwardsRequiredHeadersAndKeepsThemAcrossTokenRefresh() throws Exception {
        MockWebServer upstream = new MockWebServer();
        upstream.start();
        upstream.enqueue(new MockResponse().setBody("payload"));
        try {
            Map<String, String> headers = new LinkedHashMap<String, String>();
            headers.put("X-Playback-Token", "runtime-secret");
            AuthProxy proxy = new AuthProxy(upstream.url("/").toString(), "MediaBrowser Token=\"one\"");
            proxy.setRequestHeaders(headers);
            proxy.start();
            try {
                String local = proxy.rewrite(upstream.url("/Videos/item/stream.ts").toString());
                assertTrue(local.startsWith("http://127.0.0.1:"));
                assertEquals(upstream.url("/Videos/item/stream.ts").toString(),
                        proxy.rewrite("http://127.0.0.1.evil.test/Videos/item/stream.ts"));
                proxy.setToken("MediaBrowser Token=\"two\"");
                assertEquals("payload", read(local));
                RecordedRequest request = upstream.takeRequest(5, TimeUnit.SECONDS);
                assertEquals("runtime-secret", request.getHeader("X-Playback-Token"));
                assertEquals("MediaBrowser Token=\"two\"", request.getHeader("Authorization"));
            } finally {
                proxy.stop();
            }
        } finally {
            upstream.shutdown();
        }
    }

    private static String read(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(3000);
        connection.setReadTimeout(3000);
        InputStream in = connection.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        in.close();
        connection.disconnect();
        return new String(out.toByteArray(), "UTF-8");
    }
}
```

- [ ] **Step 6: 扩展 App.proxy 并保留旧入口**

在现有 `proxy(String,String)` 前加入：

```java
    public synchronized AuthProxy proxy(String baseUrl, String authorization,
                                        Map<String, String> requestHeaders) {
        if (authProxy == null || !authProxy.matches(baseUrl)) {
            if (authProxy != null) authProxy.stop();
            AuthProxy p = new AuthProxy(baseUrl, authorization);
            p.setRequestHeaders(requestHeaders);
            p.setCacheRoot(new java.io.File(getCacheDir(), "segments"));
            try {
                p.start();
                authProxy = p;
            } catch (IOException ex) {
                L.e("App", "本地鉴权代理启动失败，退回原始地址", ex);
                authProxy = null;
            }
        } else {
            authProxy.setToken(authorization);
            authProxy.setRequestHeaders(requestHeaders);
        }
        return authProxy;
    }
```

旧两参数方法改为委托：

```java
    public AuthProxy proxy(String baseUrl, String authorization) {
        return proxy(baseUrl, authorization, java.util.Collections.<String, String>emptyMap());
    }
```

- [ ] **Step 7: 修改 PlayerActivity 的候选路由**

在 `buildPlan()` 的 `runOnUiThread` 内，用以下逻辑替换当前无条件创建 `App.proxy` 并遍历候选执行 `AuthProxy.rewrite` 的代码块：

```java
                            boolean jellyfin = "JELLYFIN".equalsIgnoreCase(cfg.apiMode);
                            for (int i = 0; i < p.candidates.size(); i++) {
                                StreamCandidate c = p.candidates.get(i);
                                if (jellyfin) {
                                    String authorization = api.authorizationHeader(cfg);
                                    if (authorization.length() > 0) {
                                        c.requestHeaders.put("Authorization", authorization);
                                    }
                                    c.directPlayback = true;
                                } else {
                                    AuthProxy fnProxy = App.from(PlayerActivity.this).proxy(
                                            cfg.baseUrl, api.authorizationHeader(cfg),
                                            java.util.Collections.<String, String>emptyMap());
                                    if (fnProxy != null) {
                                        authProxy = fnProxy;
                                        fnProxy.setCacheNamespace(item.guid);
                                        fnProxy.setStartPositionMs(toPlayerPositionMs(playbackRequest.startPositionMs));
                                        fnProxy.setSessionKeeper(sessionKeeper);
                                        fnProxy.setTokenSource(sessionKeeper);
                                        c.url = fnProxy.rewrite(c.url);
                                    }
                                }
                            }
```

fnOS 原有 `setCacheNamespace`、`setStartPositionMs`、`setSessionKeeper`、`setTokenSource` 行为必须保留在上面的 fnOS 分支。Jellyfin 正常路径不得调用 `proxy()`。

把 LiveProxy 条件改为：

```java
                                    if (liveMode && "FNOS".equalsIgnoreCase(cfg.apiMode)
                                            && android.os.Build.VERSION.SDK_INT < 21) {
                                        c.url = LiveProxy.get().localize(c.url);
                                    }
```

把 `startFallback()` 与 `host.play()` 中的 `liveMode && SDK_INT < 21` 条件同样增加 `"FNOS".equalsIgnoreCase(cfg.apiMode)`。

- [ ] **Step 8: 引擎选定后执行主动代理判断并合并头**

在字段区加入：

```java
    private final JellyfinDirectRoute jellyfinRoute = new JellyfinDirectRoute();
    private final Map<String, Integer> directFailures = new HashMap<String, Integer>();
```

在 `buildPlan()` 递增 `planGeneration` 后加入：

```java
        jellyfinRoute.reset();
        directFailures.clear();
```

在 `startPlayback` 的 `player = engine;` 后加入以下完整块；此时 `player.supportsHeadersOnSegments()` 才反映实际选中的 ExoPlayer 或 MediaPlayer。内部播放统一传 `false`，外部播放仍由 `launchExternalWithFreshSession()` 的现有代理路径处理：

```java
            boolean segmentHeaders = player.supportsHeadersOnSegments();
            if (jellyfinRoute.requiresProxy(c, cfg.baseUrl, false, segmentHeaders)) {
                AuthProxy px = App.from(PlayerActivity.this).proxy(cfg.baseUrl,
                        api.authorizationHeader(cfg), c.requestHeaders);
                if (px != null) {
                    authProxy = px;
                    px.setTokenSource(sessionKeeper);
                    String rewritten = px.rewrite(c.url);
                    if (!rewritten.equals(c.url)) {
                        c.url = rewritten;
                        currentPlaylistUrl = c.url;
                        clockPlaylistUrl = withoutLocalPlaylistQueries(c.url);
                        notice("播放器无法为子分片携带鉴权头，已使用本地鉴权代理");
                        L.i("Player", "Jellyfin HLS 主动使用 AuthProxy");
                    }
                }
            }
```

如果 `c.url` 被改写，`currentPlaylistUrl` 与 `clockPlaylistUrl` 必须同步更新，不能保留改写前的直连地址。

在 PlayerEngine 接口加入：

```java
    boolean supportsHeadersOnSegments();
```

`Exo2Engine` 返回 `true`；`MediaPlayerEngine` 返回 `false`。两处实现均加 `@Override`。

把 `startPlayback` 的鉴权头构造替换为：

```java
            Map<String, String> localHeaders = PlaybackHeaders.forLocalProxy(c.url);
            final Map<String, String> headers = localHeaders != null
                    ? localHeaders : PlaybackHeaders.merge(api.authorizationHeader(cfg), c.requestHeaders);
```

- [ ] **Step 9: 在第二次直连失败后仅回退一次**

在 `onEngineError` 的 `failedGeneration = prepareGeneration;` 后、原有 `fallback.onFailure` 调用前加入：

```java
                    int failures = directFailureCount(lastCandidate);
                    if (jellyfinRoute.fallbackOnce(lastCandidate, cfg.baseUrl, failures)) {
                        AuthProxy px = App.from(PlayerActivity.this).proxy(cfg.baseUrl,
                                api.authorizationHeader(cfg), lastCandidate.requestHeaders);
                        if (px != null) {
                            authProxy = px;
                            px.setTokenSource(sessionKeeper);
                            String rewritten = px.rewrite(lastCandidate.url);
                            if (!rewritten.equals(lastCandidate.url)) {
                                lastCandidate.url = rewritten;
                                currentPlaylistUrl = rewritten;
                                clockPlaylistUrl = withoutLocalPlaylistQueries(rewritten);
                                notice("直连播放失败，已回退本地鉴权代理");
                                L.i("Player", "Jellyfin 直连失败，AuthProxy 回退次数="
                                        + jellyfinRoute.proxyFallbackCount());
                                startPlayback(lastCandidate);
                                return;
                            }
                        }
                    }
                    if (fallback != null) {
                        fallback.onFailure(reason, "what=" + what + " extra=" + extra);
                    }
```

删除原有的 `if (fallback != null)` 失败转发块，加入完整计数方法：

```java
    private int directFailureCount(StreamCandidate candidate) {
        if (candidate == null || candidate.url.startsWith("http://127.0.0.1:")) return 0;
        String key = candidate.id;
        int count = directFailures.containsKey(key) ? directFailures.get(key) : 0;
        count++;
        directFailures.put(key, Integer.valueOf(count));
        return count;
    }
```

退出或重建计划时调用 `jellyfinRoute.reset()` 与 `directFailures.clear()`；现有 `detachPlaybackSession()` 已负责 `authProxy.detachSession()` 和缓存清理，不得删除。

- [ ] **Step 10: 删除播放器完整 URL 日志**

在 `Exo2Engine.java` 与 `MediaPlayerEngine.java` 中均加入：

```java
import com.juying.medianest.core.util.Sensitive;
```

把 `Exo2Engine` 的：

```java
L.i("Player", "exoplayer2 prepare url=" + url + " start=" + startPositionMs + "ms");
```

替换为：

```java
L.i("Player", "exoplayer2 prepare path=" + Sensitive.safeUrl(url) + " start=" + startPositionMs + "ms");
```

把 `MediaPlayerEngine` 的：

```java
L.i("Player", "mediaplayer 打开 url=" + playUrl + " start=" + startPositionMs + "ms");
```

替换为：

```java
L.i("Player", "mediaplayer 打开 path=" + Sensitive.safeUrl(playUrl) + " start=" + startPositionMs + "ms");
```

- [ ] **Step 11: 运行路由、代理与构建测试**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.player.JellyfinDirectRouteTest --tests com.juying.medianest.player.AuthProxyHeaderTest
./gradlew :app:assembleDebug
```

Expected: 内部 Exo HLS 直连；外部播放器与 MediaPlayer HLS 主动代理；第二次失败最多代理一次；跨源 URL 不改写；RequiredHttpHeaders 在 token 更新后仍保留。

- [ ] **Step 12: 提交直连与受控回退**

```bash
git add app/src/main/java/com/juying/medianest/player/JellyfinDirectRoute.java app/src/main/java/com/juying/medianest/player/PlaybackHeaders.java app/src/main/java/com/juying/medianest/player/PlayerEngine.java app/src/main/java/com/juying/medianest/player/AuthProxy.java app/src/main/java/com/juying/medianest/player/Exo2Engine.java app/src/main/java/com/juying/medianest/player/MediaPlayerEngine.java app/src/main/java/com/juying/medianest/app/App.java app/src/main/java/com/juying/medianest/ui/PlayerActivity.java app/src/test/java/com/juying/medianest/player/JellyfinDirectRouteTest.java app/src/test/java/com/juying/medianest/player/AuthProxyHeaderTest.java
git commit -m "feat(player): prefer Jellyfin direct playback with bounded proxy fallback"
```

---

### Task 6: 将 Jellyfin 图片迁移到 OkHttp

**Files:**
- Create: `app/src/main/java/com/juying/medianest/data/api/ProviderImageHttp.java`
- Create: `app/src/test/java/com/juying/medianest/data/api/ProviderImageHttpTest.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/ImageLoader.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/DetailActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/MainActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java`
- Test: `app/src/test/java/com/juying/medianest/data/api/ProviderImageHttpTest.java`

**Interfaces:**
- Consumes: `OkHttpClients.withTimeouts`、`NetUtil.decodeText` 不参与图片解码。
- Produces: `ProviderImageHttp.fetch(String,String,int,int,int): byte[]`；`ImageLoader.ImageFetch`、`ImageLoader.forProvider(String): ImageFetch`、`ImageLoader(Activity,ImageFetch)`。

- [ ] **Step 1: 写图片字节失败测试**

创建 `ProviderImageHttpTest.java`：

```java
package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FnException;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class ProviderImageHttpTest {
    private MockWebServer server;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void sendsTokenAndReturnsExactBytes() throws Exception {
        byte[] image = new byte[]{1, 2, 3, 4};
        server.enqueue(new MockResponse().setBody(new okio.Buffer().write(image)));
        assertArrayEquals(image, ProviderImageHttp.fetch(server.url("/Items/id/Primary").toString(),
                "MediaBrowser Token=\"runtime-token\"", 2 * 1024 * 1024, 3000, 3000));
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("MediaBrowser Token=\"runtime-token\"", request.getHeader("Authorization"));
    }

    @Test
    public void rejectsOversizeImageWithoutReturningTruncatedBitmap() throws Exception {
        server.enqueue(new MockResponse().setBody(new byte[1025]));
        try {
            ProviderImageHttp.fetch(server.url("/image").toString(), null, 1024, 3000, 3000);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(true, expected.detail.contains("1024"));
        }
    }

    @Test
    public void emptyTokenDoesNotSendAuthorization() throws Exception {
        server.enqueue(new MockResponse().setBody(new byte[]{1}));
        ProviderImageHttp.fetch(server.url("/image").toString(), "", 1024, 3000, 3000);
        assertEquals(null, server.takeRequest(5, TimeUnit.SECONDS).getHeader("Authorization"));
    }
}
```

- [ ] **Step 2: 实现 ProviderImageHttp**

```java
package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.Sensitive;

import java.io.IOException;
import java.util.Collections;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

public final class ProviderImageHttp {
    private ProviderImageHttp() {
    }

    public static byte[] fetch(String url, String token, int maxBytes,
                               int connectMs, int readMs) throws FnException {
        if (url == null || url.length() == 0) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "图片地址为空");
        }
        Request.Builder builder = new Request.Builder().url(url)
                .header("User-Agent", "FnTV/1.0 (Android TV Client)")
                .header("Accept-Encoding", "identity");
        if (token != null && token.length() > 0) builder.header("Authorization", token);
        try {
            Response response = OkHttpClients.withTimeouts(connectMs, readMs).newCall(builder.build()).execute();
            try {
                if (response.code() < 200 || response.code() >= 300) {
                    throw new FnException(FailureReason.SERVER_ERROR,
                            "读取图片失败 HTTP " + response.code() + " @ " + Sensitive.safeUrl(url));
                }
                ResponseBody body = response.body();
                if (body == null) return new byte[0];
                Buffer buffer = new Buffer();
                long total = 0;
                while (total <= maxBytes) {
                    long n = body.source().read(buffer, Math.min(8192, maxBytes + 1 - total));
                    if (n <= 0) break;
                    total += n;
                }
                if (total > maxBytes) {
                    throw new FnException(FailureReason.SERVER_ERROR, "图片超过 " + maxBytes + " 字节上限");
                }
                return buffer.readByteArray();
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED,
                    "读取图片失败：" + ex.getClass().getSimpleName());
        }
    }
}
```

- [ ] **Step 3: 为 ImageLoader 增加可替换后端**

在 `ImageLoader` 类内、字段前加入：

```java
    public interface ImageFetch {
        byte[] fetch(String url, String token) throws Exception;
    }

    public static final ImageFetch HTTP_URL_CONNECTION = new ImageFetch() {
        @Override
        public byte[] fetch(String url, String token) throws Exception {
            return fetchLegacy(url, token);
        }
    };

    public static final ImageFetch JELLYFIN_OKHTTP = new ImageFetch() {
        @Override
        public byte[] fetch(String url, String token) throws Exception {
            return ProviderImageHttp.fetch(url, token, 2 * 1024 * 1024, 6000, 10000);
        }
    };

    public static ImageFetch forProvider(String apiMode) {
        return "JELLYFIN".equalsIgnoreCase(apiMode) ? JELLYFIN_OKHTTP : HTTP_URL_CONNECTION;
    }

    private final ImageFetch imageFetch;
```

保留原构造函数并加入新构造函数：

```java
    public ImageLoader(Activity activity) {
        this(activity, HTTP_URL_CONNECTION);
    }

    public ImageLoader(Activity activity, ImageFetch imageFetch) {
        this.activity = activity;
        this.main = new Handler(activity.getMainLooper());
        this.imageFetch = imageFetch;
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
```

把线程中的 `final Bitmap bm = fetch(url, token);` 改为以下完整块，确保每个 URL 只请求一次：

```java
                final Bitmap bm;
                try {
                    byte[] bytes = imageFetch.fetch(url, token);
                    bm = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                } catch (Throwable t) {
                    L.w("ImageLoader", "加载图片失败：" + t.getClass().getSimpleName());
                    return;
                }
                if (bm == null) return;
```

把原 `private static Bitmap fetch(String url, String token)` 重命名为 `private static byte[] fetchLegacy(String url, String token) throws Exception`，保留其现有 HttpURLConnection 请求与读取逻辑。

把其中 `Bitmap bm = BitmapFactory.decodeByteArray(out.toByteArray(), 0, total); return bm;` 改为：

```java
        byte[] bytes = out.toByteArray();
        return java.util.Arrays.copyOf(bytes, total);
```

- [ ] **Step 4: 更新 Activity 与播放页构造调用**

把：

```java
new ImageLoader(this)
```

分别改为：

```java
new ImageLoader(this, ImageLoader.forProvider(cfg.apiMode))
```

涉及 `DetailActivity.java:160`、`MainActivity.java:129`、`OfficialSearchActivity.java:113`、`PersonDetailActivity.java:74`。把 `PlayerActivity.java` 两处内联 `new ImageLoader` 构造调用同样改为传入 `ImageLoader.forProvider(cfg.apiMode)`。

- [ ] **Step 5: 运行图片测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.api.ProviderImageHttpTest
./gradlew :app:assembleDebug
```

Expected: 图片请求携带运行时 Authorization；2MB 上限；无 token 时不发送认证头；fnOS 此时仍走原图片实现。

- [ ] **Step 6: 提交 Jellyfin 图片迁移**

```bash
git add app/src/main/java/com/juying/medianest/data/api/ProviderImageHttp.java app/src/main/java/com/juying/medianest/ui/ImageLoader.java app/src/main/java/com/juying/medianest/ui/DetailActivity.java app/src/main/java/com/juying/medianest/ui/MainActivity.java app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java app/src/main/java/com/juying/medianest/ui/PlayerActivity.java app/src/test/java/com/juying/medianest/data/api/ProviderImageHttpTest.java
git commit -m "feat(images): load Jellyfin images through OkHttp"
```

---

### Task 7: 建立真机 Provider A/B 测量并验证 Jellyfin

**Files:**
- Create: `app/src/androidTest/java/com/juying/medianest/data/ProviderHttpAbInstrumentationTest.java`
- Modify: `app/build.gradle`
- Test: `app/src/androidTest/java/com/juying/medianest/data/ProviderHttpAbInstrumentationTest.java`

**Interfaces:**
- Consumes: `MediaApiFactory.create(ServerConfig)`、`MediaApi.verify/listMedia/loadDetail`、设备私有账号仓库中已登录的 Jellyfin/fnOS 配置。
- Produces: 脱敏 CSV 行 `ab,<provider>,<operation>,<status>,<elapsedMs>`；不输出 URL、请求头、响应体、账号或异常详情。

> **Task 7b 控制器裁决（Fix Round 1）：** Jellyfin 控制面 OkHttp 采纳被拒绝：`verify` p50 回退 27.2%，`list`/`detail` p50 仅改善 5.4%/7.5%，均未达到 15% 门槛。当前实现恢复 `HttpStack` 控制面/字幕/探测与 `ImageLoader` 图片路径，删除未使用的 Jellyfin OkHttp 适配器；保留实例方法重构、Task 4/5 官方 URL/请求头/直播元数据、直连优先与一次性 AuthProxy 回退。Jellyfin 图片 OkHttp 推迟到独立图片 A/B；`OkHttpClients`/Conscrypt 保留给 fnOS A/B。

- [ ] **Step 1: 配置自定义 Instrumentation Runner**

`ProviderHttpAbInstrumentationTest` 直接继承 `android.app.Instrumentation`，不依赖 legacy `android.test` 框架。`defaultConfig` 使用：

```groovy
        testInstrumentationRunner 'com.juying.medianest.data.ProviderHttpAbInstrumentationTest'
```

不要添加 legacy 测试库，也不要把 runner 指向 legacy system runner。

- [ ] **Step 2: 创建真机 A/B 测试**

实现文件为 `app/src/androidTest/java/com/juying/medianest/data/ProviderHttpAbInstrumentationTest`。它通过 `-e class <全限定类名>#<方法名>` 选择 `testJellyfinControlPlane`、`testFnosControlPlane` 或 `testStreamFraming`；账号只从目标应用私有 `PrefsAccountRepository` 读取。

每个测量行同时写入标准输出和 `sendStatus(1, ...)` 的 `stream` Bundle。`stream` 载荷必须以 `\n` 结尾，中间状态码使用非失败值 `1`；最终 `finish(Activity.RESULT_OK, ...)` 与失败 `finish(Activity.RESULT_CANCELED, ...)` 保持不变。`testStreamFraming` 捕获真实 `report(...)` 的 Bundle，回归检查换行与非失败状态码，不需要账号或网络。

```java
private void report(String provider, String operation, String status, long start) {
    long elapsed = (System.nanoTime() - start) / 1000000L;
    String row = "ab," + provider + "," + operation + "," + status + "," + elapsed;
    System.out.println(row);
    Bundle result = new Bundle();
    result.putString("stream", row + "\n");
    sendStatus(1, result);
}
```

- [ ] **Step 3: 构建当前 APK 与测试 APK**

```bash
./gradlew :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
mkdir -p "$HOME/medianest-ab"
cp app/build/outputs/apk/debug/app-debug.apk "$HOME/medianest-ab/jellyfin-new.apk"
cp app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk "$HOME/medianest-ab/provider-ab-test.apk"
```

- [ ] **Step 4: 从基线标签构建旧 APK**

```bash
: "${ANDROID_HOME:?set ANDROID_HOME to the local Android SDK}"
git worktree add "$HOME/medianest-ab/jellyfin-baseline" ab/jellyfin-httpstack-baseline-20261129
(cd "$HOME/medianest-ab/jellyfin-baseline" && ./gradlew :app:assembleDebug)
cp "$HOME/medianest-ab/jellyfin-baseline/app/build/outputs/apk/debug/app-debug.apk" "$HOME/medianest-ab/jellyfin-old.apk"
```

- [ ] **Step 5: 在同一真机依次安装并运行**

先在设备 UI 中分别登录 Jellyfin 与 fnOS，确认账号已写入应用私有仓库；`adb install -r` 保留该数据。测试不再通过命令行或 instrumentation 参数传递账号、密码、地址或 token。

```bash
: "${TV_SERIAL:?set TV_SERIAL}"
adb -s "$TV_SERIAL" install -r "$HOME/medianest-ab/jellyfin-old.apk"
adb -s "$TV_SERIAL" install -r "$HOME/medianest-ab/provider-ab-test.apk"
adb -s "$TV_SERIAL" shell am instrument -w \
  -e class com.juying.medianest.data.ProviderHttpAbInstrumentationTest#testJellyfinControlPlane \
  com.juying.medianest.app.test/com.juying.medianest.data.ProviderHttpAbInstrumentationTest \
  > "$HOME/medianest-ab/jellyfin-old.txt"
adb -s "$TV_SERIAL" install -r "$HOME/medianest-ab/jellyfin-new.apk"
adb -s "$TV_SERIAL" shell am instrument -w \
  -e class com.juying.medianest.data.ProviderHttpAbInstrumentationTest#testJellyfinControlPlane \
  com.juying.medianest.app.test/com.juying.medianest.data.ProviderHttpAbInstrumentationTest \
  > "$HOME/medianest-ab/jellyfin-new.txt"
```

API 17 smoke 与 selector/framing 回归（不重复 20 样本 A/B）：

```bash
adb -s "$TV_SERIAL" shell getprop ro.build.version.sdk
adb -s "$TV_SERIAL" shell am instrument -w \
  -e class com.juying.medianest.data.ProviderHttpAbInstrumentationTest#testStreamFraming \
  com.juying.medianest.app.test/com.juying.medianest.data.ProviderHttpAbInstrumentationTest
adb -s "$TV_SERIAL" shell am instrument -w \
  -e class com.juying.medianest.data.ProviderHttpAbInstrumentationTest#testJellyfinControlPlane \
  com.juying.medianest.app.test/com.juying.medianest.data.ProviderHttpAbInstrumentationTest
```

Expected：设备 API 为 17；framing selector 成功；控制面 selector 最终 `INSTRUMENTATION_CODE: -1` 并输出 `verify/list/detail` 三行。若 framing 失败或控制面 selector 未输出完整三行，先修复 runner，不把输出交给 A/B 解析器。

- [ ] **Step 6: 计算 p50/p95 并检查失败**

```bash
python - "$HOME/medianest-ab/jellyfin-old.txt" "$HOME/medianest-ab/jellyfin-new.txt" <<'PY'
import sys, statistics

def load(path):
    rows = {}
    for line in open(path, encoding='utf-8', errors='replace'):
        if line.startswith('ab,'):
            p = line.strip().split(',')
            if len(p) == 5:
                rows.setdefault(p[2], []).append((p[3], int(p[4])))
    return rows

def pct(values, q):
    values = sorted(values)
    return values[min(len(values)-1, int((len(values)-1)*q))]

old, new = load(sys.argv[1]), load(sys.argv[2])
if not old or set(old) != set(new):
    raise SystemExit('A/B operation sets differ or are empty')
for op in sorted(old):
    if any(s != 'ok' for s, _ in old[op] + new[op]):
        raise SystemExit('A/B failure: ' + op)
    a, b = [v for _, v in old[op]], [v for _, v in new[op]]
    print(op, 'old_p50', pct(a,.5), 'new_p50', pct(b,.5),
          'old_p95', pct(a,.95), 'new_p95', pct(b,.95))
    if pct(b,.5) > pct(a,.5)*.85 or pct(b,.95) > pct(a,.95)*1.10:
        raise SystemExit('A/B gate failed: ' + op)
PY
```

每个操作至少运行 20 次；重复 Step 5 的 instrument 命令并把输出追加到对应文件（首次用 `>`，后续用 `>>`）。记录命令只含 operation 与耗时，不含响应正文。解析器按行读取，`stream` CSV 载荷自身必须包含终止换行，不能依赖 `println` 或 ADB 输出补换行。

- [ ] **Step 7: 完成 Jellyfin 真机功能矩阵**

至少验证：发现/添加/登录、首页、详情、季集分页、人物、搜索、收藏/已看、进度、图片、点播原流、官方转码、直播打开/换线、seek、字幕、音轨、倍速、退出会话清理。分别记录直连与 AuthProxy 回退；回退必须能观察到触发原因且退出后无心跳、无预取、无活动会话。

```bash
adb -s "$TV_SERIAL" logcat -c
adb -s "$TV_SERIAL" shell uiautomator dump /sdcard/medianest-ui.xml
adb -s "$TV_SERIAL" pull /sdcard/medianest-ui.xml "$HOME/medianest-ab/ui.xml"
adb -s "$TV_SERIAL" shell rm /sdcard/medianest-ui.xml
```

Expected: 功能无回归；A/B 门槛通过；日志没有 token、authx、Cookie 或完整敏感 URL。Task 7b 的 Jellyfin 控制面 A/B 已失败，因此保留基线且不进入 Jellyfin OkHttp 采纳；fnOS 仍按 Task 8–12 独立推进。未完成的功能矩阵项必须记录为 pending/blocker，不得标记通过。

- [ ] **Step 8: 提交 A/B 测试能力**

```bash
git add app/build.gradle app/src/androidTest/java/com/juying/medianest/data/ProviderHttpAbInstrumentationTest.java
git commit -m "test(device): add redacted provider HTTP A/B harness"
```

---

### Task 8: 锁定 fnOS authx 确定性测试向量

**Files:**
- Create: `app/src/test/java/com/juying/medianest/data/provider/fnos/CseSignerTest.java`
- Modify: `app/src/main/java/com/juying/medianest/data/provider/fnos/CseSigner.java`
- Test: `app/src/test/java/com/juying/medianest/data/provider/fnos/CseSignerTest.java`

**Interfaces:**
- Consumes: 现有 `CseSigner.sign/buildQuery/bodyHashForGet/bodyHashForBody`。
- Produces: `CseSigner.signDeterministic(String,String,String,Map,String,String,String): String`；参数顺序为 nonce、timestamp、method、pathname、params、jsonBody、secret、apiKey。

- [ ] **Step 1: 写固定向量失败测试**

```java
package com.juying.medianest.data.provider.fnos;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;

public class CseSignerTest {
    private static final String SECRET = "test_secret_1234567890";
    private static final String API_KEY = "test_api_key_1234567890";

    @Test
    public void getQueryParityUsesSortedDecodedUtf8AndPercent20() {
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("page", "1");
        params.put("keyword", "中文 空格+plus");
        assertEquals("keyword=%E4%B8%AD%E6%96%87%20%E7%A9%BA%E6%A0%BC%2Bplus&page=1",
                CseSigner.buildQuery(params));
        assertEquals("8ff39896184e76cca428578cbe454592", CseSigner.bodyHashForGet(CseSigner.buildQuery(params)));
        assertEquals("nonce=123456&timestamp=1700000000123&sign=3c7956dc087d379d6c9831031baabdb8",
                CseSigner.signDeterministic("123456", "1700000000123", "GET",
                        "/v/api/v1/item/list", params, "", SECRET, API_KEY));
    }

    @Test
    public void bodyParityUsesExactCompactUtf8Bytes() {
        String body = "{\"username\":\"测试\",\"password\":\"fake+值\",\"n\":1}";
        assertEquals(49, body.getBytes(java.nio.charset.Charset.forName("UTF-8")).length);
        assertEquals("19bba23b1d7405942086caeafc274371", CseSigner.bodyHashForBody(body));
        assertEquals("nonce=123456&timestamp=1700000000123&sign=f56bf017638b6c84b9c2871b0d7724d3",
                CseSigner.signDeterministic("123456", "1700000000123", "POST",
                        "/v/api/v1/item/list", null, body, SECRET, API_KEY));
    }

    @Test
    public void unsignedMediaPathStillNeedsNoSignature() {
        assertEquals(true, CseSigner.isUnsignedPath("/v/api/v1/media/range/guid"));
        assertEquals(false, CseSigner.isUnsignedPath("/v/api/v1/item/list"));
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.fnos.CseSignerTest
```

Expected: 缺少 `signDeterministic`。

- [ ] **Step 3: 暴露确定性签名入口且不改变运行时行为**

把 `sign` 方法改为：

```java
    public static String sign(String method, String pathname, Map<String, String> params,
                              String jsonBody, String secret, String apiKey) {
        long nonce = 100000L + (long) (Math.random() * 900000L);
        return signDeterministic(String.valueOf(nonce), String.valueOf(System.currentTimeMillis()),
                method, pathname, params, jsonBody, secret, apiKey);
    }

    public static String signDeterministic(String nonce, String timestamp, String method,
                                           String pathname, Map<String, String> params,
                                           String jsonBody, String secret, String apiKey) {
        return signInternal(nonce, timestamp, method, pathname, params, jsonBody, secret, apiKey);
    }
```

- [ ] **Step 4: 运行签名测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.fnos.CseSignerTest
./gradlew :app:assembleDebug
```

Expected: 三个固定向量全部通过；普通 `sign` 仍生成随机 nonce 与当前时间戳。

- [ ] **Step 5: 提交签名测试边界**

```bash
git add app/src/main/java/com/juying/medianest/data/provider/fnos/CseSigner.java app/src/test/java/com/juying/medianest/data/provider/fnos/CseSignerTest.java
git commit -m "test(fnos): lock deterministic authx signing vectors"
```

---

### Task 9: 实现严格 fnOS OkHttp 传输适配器

**Files:**
- Create: `app/src/main/java/com/juying/medianest/data/provider/fnos/FnHttpTransport.java`
- Create: `app/src/main/java/com/juying/medianest/data/provider/fnos/HttpStackTransport.java`
- Create: `app/src/main/java/com/juying/medianest/data/provider/fnos/FnOkHttpStack.java`
- Create: `app/src/test/java/com/juying/medianest/data/provider/fnos/FnOkHttpStackTest.java`
- Test: `app/src/test/java/com/juying/medianest/data/provider/fnos/FnOkHttpStackTest.java`

**Interfaces:**
- Consumes: `HttpStack.Response/request/requestBytes`、`NetUtil.decodeText`、`FnException`。
- Produces: `FnHttpTransport.request(String,String,Map,byte[],int,int): HttpStack.Response`、`requestBytes(String,Map,int,int,int): byte[]`；`HttpStackTransport.INSTANCE`；`FnOkHttpStack.get(): FnHttpTransport`。

- [ ] **Step 1: 写严格线路行为失败测试**

```java
package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.api.HttpStack;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class FnOkHttpStackTest {
    private MockWebServer server;
    private FnHttpTransport transport;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
        transport = FnOkHttpStack.get();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void postUsesFixedUtf8LengthIdentityAndNoAutomaticHeaders() throws Exception {
        server.enqueue(new MockResponse().addHeader("Content-Type", "application/json")
                .setBody("{\"code\":0,\"data\":null}"));
        byte[] body = "{\"name\":\"中文\",\"n\":1}".getBytes(Charset.forName("UTF-8"));
        HttpStack.Response r = transport.request("POST", server.url("/v/api/v1/test").toString(),
                Collections.<String, String>emptyMap(), body, 3000, 3000);
        assertTrue(r.ok());
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertArrayEquals(body, request.getBody().readByteArray());
        assertEquals(String.valueOf(body.length), request.getHeader("Content-Length"));
        assertEquals("identity", request.getHeader("Accept-Encoding"));
        assertEquals("close", request.getHeader("Connection"));
        assertEquals(null, request.getHeader("Transfer-Encoding"));
        assertFalse(r.headers.containsKey("Content-Type"));
        assertTrue(r.headers.containsKey("content-type"));
    }

    @Test
    public void redirectIsReturnedAndNeverFollowed() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(302).addHeader("Location", "/target"));
        HttpStack.Response r = transport.request("GET", server.url("/start").toString(),
                null, null, 3000, 3000);
        assertEquals(302, r.status);
        assertEquals(1, server.getRequestCount());
    }

    @Test
    public void retryableStatusIsNeverReplayed() throws Exception {
        for (int status : new int[]{408, 503}) {
            server.enqueue(new MockResponse().setResponseCode(status));
            assertEquals(status, transport.request("GET", server.url("/status").toString(),
                    null, null, 3000, 3000).status);
        }
        assertEquals(2, server.getRequestCount());
    }

    @Test
    public void deleteBodyAndLowercaseHeadersMatchBaseline() throws Exception {
        server.enqueue(new MockResponse().addHeader("X-Test", "Value")
                .setBody("{\"code\":0,\"data\":{}}"));
        Map<String, String> headers = new LinkedHashMap<String, String>();
        headers.put("authx", "nonce=1&timestamp=2&sign=fake");
        headers.put("Authorization", "runtime-token");
        headers.put("Cookie", "sid=test-cookie");
        HttpStack.Response r = transport.request("DELETE", server.url("/favorite").toString(), headers,
                "{\"item_guid\":\"g\"}".getBytes(Charset.forName("UTF-8")), 3000, 3000);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("Value", r.headers.get("x-test"));
        assertFalse(r.headers.containsKey("X-Test"));
        assertEquals("DELETE", request.getMethod());
        assertEquals("{\"item_guid\":\"g\"}", request.getBody().readUtf8());
        assertEquals("runtime-token", request.getHeader("Authorization"));
        assertEquals("test-cookie", request.getHeader("Cookie"));
        server.enqueue(new MockResponse().setBody("{}"));
        transport.request("GET", server.url("/next").toString(), null, null, 3000, 3000);
        assertEquals(null, server.takeRequest(5, TimeUnit.SECONDS).getHeader("Cookie"));
    }

    @Test
    public void rangeProbeReadsAtMostRequestedBytes() throws Exception {
        server.enqueue(new MockResponse().setBody(new byte[4096]));
        byte[] bytes = transport.requestBytes(server.url("/first.ts").toString(), null,
                65536, 3000, 3000);
        assertEquals(4096, bytes.length);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("bytes=0-65535", request.getHeader("Range"));
        assertEquals("identity", request.getHeader("Accept-Encoding"));
    }

    @Test
    public void authxAndWireBodyUseSameFixedBytes() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"code\":0,\"data\":null}"));
        Map<String, String> params = new LinkedHashMap<String, String>();
        params.put("page", "1");
        params.put("keyword", "中文 空格+plus");
        String query = "keyword=%E4%B8%AD%E6%96%87%20%E7%A9%BA%E6%A0%BC%2Bplus&page=1";
        String body = "{\"username\":\"测试\",\"password\":\"fake+值\",\"n\":1}";
        String authx = CseSigner.signDeterministic("123456", "1700000000123", "POST",
                "/v/api/v1/item/list", params, body,
                "test_secret_1234567890", "test_api_key_1234567890");
        transport.request("POST", server.url("/v/api/v1/item/list?" + query).toString(),
                Collections.singletonMap("authx", authx), body.getBytes(Charset.forName("UTF-8")),
                3000, 3000);
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("/v/api/v1/item/list?" + query, request.getPath());
        assertEquals("nonce=123456&timestamp=1700000000123&sign=f56bf017638b6c84b9c2871b0d7724d3",
                request.getHeader("authx"));
        assertEquals(body, request.getBody().readUtf8());
        assertEquals(49, request.getBodySize());
    }

    @Test
    public void oversizedJsonFailsInsteadOfBecomingTruncatedJson() throws Exception {
        server.enqueue(new MockResponse().setBody(new byte[512 * 1024 + 1]));
        try {
            transport.request("GET", server.url("/large").toString(), null, null, 3000, 3000);
            fail("expected FnException");
        } catch (FnException ex) {
            assertEquals(FailureReason.SERVER_ERROR, ex.reason);
        }
    }

    @Test
    public void bomAndUtf8TextUseNetUtilDecoder() throws Exception {
        server.enqueue(new MockResponse().setBody(new okio.Buffer()
                .write(new byte[]{(byte)0xef, (byte)0xbb, (byte)0xbf})
                .writeUtf8("中文")));
        assertEquals("中文", transport.request("GET", server.url("/text").toString(),
                null, null, 3000, 3000).body);
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.fnos.FnOkHttpStackTest
```

Expected: 缺少传输接口与实现。

- [ ] **Step 3: 定义传输端口与基线适配器**

创建 `FnHttpTransport.java`：

```java
package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.api.HttpStack;

import java.util.Map;

public interface FnHttpTransport {
    HttpStack.Response request(String method, String url, Map<String, String> headers,
                               byte[] body, int connectMs, int readMs) throws FnException;
    byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                        int connectMs, int readMs) throws FnException;
}
```

创建 `HttpStackTransport.java`：

```java
package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.api.HttpStack;

import java.nio.charset.Charset;
import java.util.Map;

public final class HttpStackTransport implements FnHttpTransport {
    public static final HttpStackTransport INSTANCE = new HttpStackTransport();
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private HttpStackTransport() {
    }

    @Override
    public HttpStack.Response request(String method, String url, Map<String, String> headers,
                                      byte[] body, int connectMs, int readMs) throws FnException {
        return HttpStack.request(method, url, headers, body == null ? null : new String(body, UTF_8),
                connectMs, readMs);
    }

    @Override
    public byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                               int connectMs, int readMs) throws FnException {
        return HttpStack.requestBytes(url, headers, maxBytes, connectMs, readMs);
    }
}
```

- [ ] **Step 4: 实现 FnOkHttpStack**

```java
package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FailureReason;
import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.util.NetUtil;
import com.juying.medianest.data.api.HttpStack;
import com.juying.medianest.data.api.OkHttpClients;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.Charset;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;

import okhttp3.CookieJar;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

public final class FnOkHttpStack implements FnHttpTransport {
    public static final FnHttpTransport INSTANCE = new FnOkHttpStack();
    private static final Charset UTF_8 = Charset.forName("UTF-8");
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final int LIMIT = 512 * 1024;
    private static final OkHttpClient CLIENT = OkHttpClients.withTimeouts(5000, 10000).newBuilder()
            .protocols(Collections.singletonList(Protocol.HTTP_1_1))
            .cookieJar(CookieJar.NO_COOKIES)
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    private FnOkHttpStack() {
    }

    public static FnHttpTransport get() {
        return INSTANCE;
    }

    @Override
    public HttpStack.Response request(String method, String url, Map<String, String> headers,
                                      byte[] body, int connectMs, int readMs) throws FnException {
        OkHttpClient client = CLIENT.newBuilder()
                .connectTimeout(connectMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .writeTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build();
        Request.Builder builder = new Request.Builder().url(url)
                .header("User-Agent", "FnTV/1.0 (Android TV Client)");
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                builder.header(entry.getKey(), entry.getValue());
            }
        }
        builder.header("Accept", "application/json, */*")
                .header("Content-Type", "application/json")
                .header("Accept-Encoding", "identity")
                .header("Connection", "close");
        RequestBody requestBody = body == null ? null : RequestBody.create(JSON, body);
        builder.method(method.toUpperCase(Locale.US), requestBody);
        try {
            Response response = client.newCall(builder.build()).execute();
            try {
                HttpStack.Response out = new HttpStack.Response();
                out.status = response.code();
                for (Map.Entry<String, java.util.List<String>> entry : response.headers().toMultimap().entrySet()) {
                    if (!entry.getValue().isEmpty()) {
                        out.headers.put(entry.getKey().toLowerCase(Locale.US), entry.getValue().get(0));
                    }
                }
                ResponseBody responseBody = response.body();
                out.body = responseBody == null ? "" : NetUtil.decodeText(read(responseBody, LIMIT));
                return out;
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (SocketTimeoutException ex) {
            throw new FnException(FailureReason.TIMEOUT, "请求超时");
        } catch (UnknownHostException ex) {
            throw new FnException(FailureReason.DNS_FAILED, "无法解析服务器地址");
        } catch (ConnectException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "端口未开放或主机不可达");
        } catch (IOException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED,
                    "网络连接失败：" + ex.getClass().getSimpleName());
        }
    }

    @Override
    public byte[] requestBytes(String url, Map<String, String> headers, int maxBytes,
                               int connectMs, int readMs) throws FnException {
        Request.Builder builder = new Request.Builder().url(url)
                .header("User-Agent", "FnTV/1.0 (Android TV Client)");
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                builder.header(entry.getKey(), entry.getValue());
            }
        }
        builder.header("Accept-Encoding", "identity")
                .header("Connection", "close")
                .header("Range", "bytes=0-" + (maxBytes - 1));
        OkHttpClient client = CLIENT.newBuilder()
                .connectTimeout(connectMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .readTimeout(readMs, java.util.concurrent.TimeUnit.MILLISECONDS)
                .build();
        try {
            Response response = client.newCall(builder.build()).execute();
            try {
                if (response.code() < 200 || response.code() >= 300) {
                    throw new FnException(FailureReason.SERVER_ERROR,
                            "读取媒体分片失败 HTTP " + response.code());
                }
                ResponseBody body = response.body();
                return body == null ? new byte[0] : read(body, maxBytes);
            } finally {
                response.close();
            }
        } catch (FnException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new FnException(FailureReason.CONNECTION_FAILED,
                    "读取媒体分片失败：" + ex.getClass().getSimpleName());
        }
    }

    private static byte[] read(ResponseBody body, int limit) throws IOException, FnException {
        Buffer buffer = new Buffer();
        long total = 0;
        while (total <= limit) {
            long n = body.source().read(buffer, Math.min(8192, limit + 1 - total));
            if (n <= 0) break;
            total += n;
        }
        if (total > limit) {
            throw new FnException(FailureReason.SERVER_ERROR, "响应超过 " + limit + " 字节上限");
        }
        return buffer.readByteArray();
    }
}
```

- [ ] **Step 5: 运行严格传输测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.fnos.FnOkHttpStackTest
./gradlew :app:assembleDebug
```

Expected: 固定长度、HTTP/1.1、identity、Connection close、DELETE body、小写头、BOM 解码、512KB 上限通过；302/408/503 各仅一次请求。

- [ ] **Step 6: 提交尚未接入生产Provider的传输层**

```bash
git add app/src/main/java/com/juying/medianest/data/provider/fnos/FnHttpTransport.java app/src/main/java/com/juying/medianest/data/provider/fnos/HttpStackTransport.java app/src/main/java/com/juying/medianest/data/provider/fnos/FnOkHttpStack.java app/src/test/java/com/juying/medianest/data/provider/fnos/FnOkHttpStackTest.java
git commit -m "feat(fnos): add strict fixed-length OkHttp transport"
```

---

### Task 10: fnOS 签名控制面 OkHttp A/B 与采纳

**Files:**
- Create: `app/src/test/java/com/juying/medianest/data/provider/fnos/FnNasApiTransportTest.java`
- Modify: `app/src/main/java/com/juying/medianest/data/provider/fnos/FnNasApi.java`
- Modify: `app/src/main/java/com/juying/medianest/data/provider/fnos/WebAuthConfigFetcher.java`
- Modify: `app/src/main/java/com/juying/medianest/data/MediaApiFactory.java`
- Test: `app/src/test/java/com/juying/medianest/data/provider/fnos/FnNasApiTransportTest.java`

**Interfaces:**
- Consumes: Task 8 的固定签名向量、Task 9 的 `FnHttpTransport`。
- Produces: `FnNasApi()` 使用基线；`FnNasApi(FnHttpTransport)` 可注入；`rawCall` 保持现有私有签名，但发送 `bodyJson.getBytes(UTF_8)`；`WebAuthConfigFetcher.fetch(String,FnHttpTransport)`。

- [ ] **Step 1: 打 fnOS 控制面基线标签**

```bash
git tag ab/fnos-control-baseline-20261129
```

- [ ] **Step 2: 写 -2 单次重登失败测试**

```java
package com.juying.medianest.data.provider.fnos;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.core.model.ServerConfig;
import com.squareup.okhttp3.mockwebserver.Dispatcher;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class FnNasApiTransportTest {
    private MockWebServer server;
    private final AtomicInteger logins = new AtomicInteger();
    private final AtomicInteger business = new AtomicInteger();

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/v/api/v1/login")) {
                    int n = logins.incrementAndGet();
                    return new MockResponse().setBody("{\"code\":0,\"data\":{\"token\":\"token-" + n + "\"}}");
                }
                if (request.getPath().startsWith("/v/api/v1/server/info")) {
                    int n = business.incrementAndGet();
                    return new MockResponse().setBody(n == 1
                            ? "{\"code\":-2,\"msg\":\"Auth Failed\",\"data\":null}"
                            : "{\"code\":0,\"data\":{\"name\":\"Test\"}}");
                }
                return new MockResponse().setResponseCode(404);
            }
        });
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void apiCodeMinus2ReloginsAndReplaysOnce() throws Exception {
        FnNasApi api = new FnNasApi(FnOkHttpStack.get());
        ServerConfig cfg = config();
        cfg.token = "expired-token";
        api.verify(cfg);
        assertEquals(1, logins.get());
        assertEquals(2, business.get());
        assertEquals("token-1", cfg.token);
    }

    @Test
    public void repeatedMinus2DoesNotLoop() throws Exception {
        server.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                if (request.getPath().startsWith("/v/api/v1/login")) {
                    logins.incrementAndGet();
                    return new MockResponse().setBody("{\"code\":0,\"data\":{\"token\":\"new-token\"}}");
                }
                business.incrementAndGet();
                return new MockResponse().setBody("{\"code\":-2,\"msg\":\"Auth Failed\",\"data\":null}");
            }
        });
        try {
            new FnNasApi(FnOkHttpStack.get()).verify(config());
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(-2, expected.apiCode);
        }
        assertEquals(1, logins.get());
        assertEquals(2, business.get());
    }

    private ServerConfig config() {
        ServerConfig cfg = new ServerConfig();
        cfg.baseUrl = server.url("/").toString();
        cfg.username = "test-user";
        cfg.password = "test-password";
        cfg.signSecret = "test_secret_1234567890";
        cfg.signApiKey = "test_api_key_1234567890";
        cfg.token = "expired-token";
        cfg.connectTimeoutMs = 3000;
        cfg.readTimeoutMs = 3000;
        return cfg;
    }
}
```

- [ ] **Step 3: 注入 FnNasApi 传输**

在 `FnNasApi` 字段区加入：

```java
    private final FnHttpTransport transport;
```

加入构造器：

```java
    public FnNasApi() {
        this(HttpStackTransport.INSTANCE);
    }

    public FnNasApi(FnHttpTransport transport) {
        this.transport = transport == null ? HttpStackTransport.INSTANCE : transport;
    }
```

把 `rawCall` 中：

```java
        Response r = HttpStack.request(method, url, headers,
                "GET".equals(method) ? null : bodyJson,
                cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

替换为：

```java
        Response r = transport.request(method, url, headers,
                "GET".equals(method) ? null : bodyJson.getBytes(java.nio.charset.Charset.forName("UTF-8")),
                cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

签名仍使用同一个 `bodyJson` 字符串；不得重新解析或序列化。同时删除响应正文进入异常详情的路径，把两处错误改为：

```java
            throw new FnException(FailureReason.SERVER_ERROR, "响应不是 JSON", r.status, 0);
```

```java
            throw new FnException(FailureReason.SERVER_ERROR,
                    Json.str(root, "message", "未知服务端错误"), r.status, 0);
```

- [ ] **Step 4: 让网页签名参数获取使用同一传输**

把 `WebAuthConfigFetcher.fetch(String)` 改为以下两个完整方法：

```java
    public static AuthConfig fetch(String baseUrl) throws FnException {
        return fetch(baseUrl, FnOkHttpStack.get());
    }

    public static AuthConfig fetch(String baseUrl, FnHttpTransport transport) throws FnException {
        if (baseUrl == null || baseUrl.length() == 0) {
            throw new FnException(FailureReason.CONNECTION_FAILED, "服务器地址为空");
        }
        HttpStack.Response index = transport.request("GET", NetUtil.join(baseUrl, "/v/"),
                null, null, 5000, 8000);
        if (!index.ok()) {
            throw new FnException(FailureReason.SERVER_ERROR,
                    "读取影视网页失败 HTTP " + index.status);
        }
        Matcher assets = JS_ASSET.matcher(index.body);
        while (assets.find()) {
            String path = assets.group(1);
            HttpStack.Response script;
            try {
                script = transport.request("GET", new URL(new URL(baseUrl + "/v/"), path).toString(),
                        null, null, 5000, 8000);
            } catch (Exception e) {
                continue;
            }
            if (!script.ok()) continue;
            AuthConfig config = parse(script.body);
            if (config != null) return config;
        }
        throw new FnException(FailureReason.SERVER_ERROR, "网页端未找到 authx 签名参数");
    }
```

`parse` 保持原实现不变。

把 `downloadSubtitle` 中的文本请求也改为同一控制面传输：

```java
            r = transport.request("GET", url, headers, null,
                    cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

字幕 ASS/VTT 回退顺序、JSON envelope 解析与 `NetUtil.decodeText` 保持不变。

- [ ] **Step 5: 运行传输注入测试**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.fnos.FnNasApiTransportTest
./gradlew :app:assembleDebug
```

Expected: 第一次 `-2` 后登录一次并重放；持续 `-2` 不循环。

- [ ] **Step 6: 构建 fnOS 控制面基线 APK**

```bash
git worktree add "$HOME/medianest-ab/fnos-baseline" ab/fnos-control-baseline-20261129
(cd "$HOME/medianest-ab/fnos-baseline" && ./gradlew :app:assembleDebug)
cp "$HOME/medianest-ab/fnos-baseline/app/build/outputs/apk/debug/app-debug.apk" "$HOME/medianest-ab/fnos-old.apk"
```

- [ ] **Step 7: 构建候选 APK、执行真机 A/B 并作出采纳决定**

先在当前工作树把 `MediaApiFactory.create` 的 fnOS 分支改为：

```java
        return new FnNasApi(FnOkHttpStack.get());
```

然后构建候选：

```bash
./gradlew :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
cp app/build/outputs/apk/debug/app-debug.apk "$HOME/medianest-ab/fnos-new.apk"
```

使用 Task 7 Step 5 的相同设备、账号和 `testFnosControlPlane` 命令分别生成 `fnos-old.txt`、`fnos-new.txt`，每个操作至少 20 次。使用 Task 7 Step 6 的 Python 门槛脚本检查两个文件。

额外对照登录、列表/详情、收藏/已看 DELETE、进度/心跳/quit、字幕、中文/空格/plus 参数；注入 gzip/chunked、3xx、408/503、EOF/reset/timeout，确认无静默重放和签名失败。记录客户端 `dumpsys cpuinfo`、`dumpsys meminfo com.juying.medianest.app` 与服务器负载。

如果门槛或兼容性失败，把 `MediaApiFactory.create` 恢复为 `new FnNasApi()`，并把 `WebAuthConfigFetcher.fetch(String)` 的首行恢复为：

```java
        return fetch(baseUrl, HttpStackTransport.INSTANCE);
```

然后停止 Task 11、12 的采纳部分。不得增加设置项或运行时开关。

- [ ] **Step 8: 单独评估连接复用，不改变最终 close 语义**

在一次性 worktree 中仅把 `FnOkHttpStack.java` 的两处 `Connection: close` 换成 `Connection: keep-alive`，其他严格配置保持不变：

```bash
git worktree add "$HOME/medianest-ab/fnos-pool" ab/fnos-control-baseline-20261129
python - "$HOME/medianest-ab/fnos-pool/app/src/main/java/com/juying/medianest/data/provider/fnos/FnOkHttpStack.java" <<'PY'
import sys
path = sys.argv[1]
text = open(path, encoding='utf-8').read()
text = text.replace('.header("Connection", "close")', '.header("Connection", "keep-alive")')
open(path, 'w', encoding='utf-8').write(text)
PY
(cd "$HOME/medianest-ab/fnos-pool" && ./gradlew :app:assembleDebug)
cp "$HOME/medianest-ab/fnos-pool/app/build/outputs/apk/debug/app-debug.apk" "$HOME/medianest-ab/fnos-pool.apk"
```

用同一 `testFnosControlPlane` 流程比较 `fnos-new.apk` 与 `fnos-pool.apk` 的 p50/p95、TCP 建连数、CPU、内存和 NAS 负载。无论结果如何，都不合并这次临时修改；生产实现继续使用 `Connection: close`。测试结束后删除临时 worktree：

```bash
git worktree remove "$HOME/medianest-ab/fnos-pool"
```

- [ ] **Step 9: 全量 JVM 测试与构建**

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

- [ ] **Step 10: 提交 fnOS 控制面采纳**

```bash
git add app/src/main/java/com/juying/medianest/data/provider/fnos/FnNasApi.java app/src/main/java/com/juying/medianest/data/provider/fnos/WebAuthConfigFetcher.java app/src/main/java/com/juying/medianest/data/MediaApiFactory.java app/src/test/java/com/juying/medianest/data/provider/fnos/FnNasApiTransportTest.java
git commit -m "feat(fnos): adopt OkHttp for signed control APIs"
```

---

### Task 11: fnOS 图片 OkHttp A/B 与采纳

**Files:**
- Create: `app/src/main/java/com/juying/medianest/data/api/FnImageHttp.java`
- Create: `app/src/test/java/com/juying/medianest/data/api/FnImageHttpTest.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/ImageLoader.java`
- Test: `app/src/test/java/com/juying/medianest/data/api/FnImageHttpTest.java`

**Interfaces:**
- Consumes: Task 9 的 `FnOkHttpStack.requestBytes`、Task 6 的 `ImageLoader.ImageFetch`。
- Produces: `FnImageHttp.fetch(String,String,int): byte[]`；`ImageLoader.forProvider("FNOS")` 在采纳后返回 `FNOS_OKHTTP`。

- [ ] **Step 1: 保留 fnOS 图片基线标签**

```bash
git tag ab/fnos-image-baseline-20261129
```

- [ ] **Step 2: 写严格图片失败测试**

```java
package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.provider.fnos.FnOkHttpStack;
import com.squareup.okhttp3.mockwebserver.MockResponse;
import com.squareup.okhttp3.mockwebserver.MockWebServer;
import com.squareup.okhttp3.mockwebserver.RecordedRequest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class FnImageHttpTest {
    private MockWebServer server;

    @Before
    public void start() throws IOException {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void stop() throws IOException {
        server.shutdown();
    }

    @Test
    public void imageKeepsAuthorizationAndStrictTransportHeaders() throws Exception {
        byte[] bytes = new byte[]{9, 8, 7};
        server.enqueue(new MockResponse().setBody(new okio.Buffer().write(bytes)));
        assertArrayEquals(bytes, FnImageHttp.fetch(server.url("/v/api/v1/sys/img/a.webp").toString(),
                "runtime-token", 2 * 1024 * 1024));
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertEquals("runtime-token", request.getHeader("Authorization"));
        assertEquals("identity", request.getHeader("Accept-Encoding"));
        assertEquals("close", request.getHeader("Connection"));
        assertEquals("bytes=0-2097151", request.getHeader("Range"));
        assertEquals(null, request.getHeader("authx"));
    }

    @Test
    public void imageRedirectIsNotFollowed() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(302).addHeader("Location", "/next"));
        try {
            FnImageHttp.fetch(server.url("/image").toString(), null, 1024);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(1, server.getRequestCount());
        }
    }

    @Test
    public void imageLimitIsEnforced() throws Exception {
        server.enqueue(new MockResponse().setBody(new byte[1025]));
        try {
            FnImageHttp.fetch(server.url("/image").toString(), null, 1024);
            fail("expected FnException");
        } catch (FnException expected) {
            assertEquals(true, expected.detail.contains("1024"));
        }
    }
}
```

- [ ] **Step 3: 实现 FnImageHttp**

```java
package com.juying.medianest.data.api;

import com.juying.medianest.core.model.FnException;
import com.juying.medianest.data.provider.fnos.FnOkHttpStack;

import java.util.Collections;

public final class FnImageHttp {
    private FnImageHttp() {
    }

    public static byte[] fetch(String url, String token, int maxBytes) throws FnException {
        return FnOkHttpStack.get().requestBytes(url,
                token == null || token.length() == 0
                        ? Collections.<String, String>emptyMap()
                        : Collections.singletonMap("Authorization", token),
                maxBytes, 6000, 10000);
    }
}
```

- [ ] **Step 4: 把 fnOS 图片后端接入 ImageLoader**

在 `ImageLoader` 的 `JELLYFIN_OKHTTP` 后加入：

```java
    public static final ImageFetch FNOS_OKHTTP = new ImageFetch() {
        @Override
        public byte[] fetch(String url, String token) throws Exception {
            return FnImageHttp.fetch(url, token, 2 * 1024 * 1024);
        }
    };
```

把 `forProvider` 改为：

```java
    public static ImageFetch forProvider(String apiMode) {
        if ("JELLYFIN".equalsIgnoreCase(apiMode)) return JELLYFIN_OKHTTP;
        if ("FNOS".equalsIgnoreCase(apiMode)) return FNOS_OKHTTP;
        return HTTP_URL_CONNECTION;
    }
```

- [ ] **Step 5: 运行图片测试并构建候选 APK**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.api.FnImageHttpTest
./gradlew :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk "$HOME/medianest-ab/fnos-image-new.apk"
```

- [ ] **Step 6: 执行 fnOS 图片真机 A/B**

从 `ab/fnos-image-baseline-20261129` 构建旧 APK：

```bash
git worktree add "$HOME/medianest-ab/fnos-image-baseline" ab/fnos-image-baseline-20261129
(cd "$HOME/medianest-ab/fnos-image-baseline" && ./gradlew :app:assembleDebug)
cp "$HOME/medianest-ab/fnos-image-baseline/app/build/outputs/apk/debug/app-debug.apk" "$HOME/medianest-ab/fnos-image-old.apk"
```

分别在旧、新 APK 中滚动首页、详情、季集、人物、搜索与播放页封面，每轮固定相同片目和顺序；每页至少采样 20 张不同图片，记录解码成功数、p50/p95、峰值内存和 NAS 负载。验证 WebP、中文路径、空 tag、列表复用、返回缓存与 2MB 上限。

A/B 采纳门槛使用 Global Constraints；任何花图、错图、花屏、401/403、签名失败或 p95 回归超过 10% 均不采纳。失败时把 `forProvider` 的 FNOS 分支改回 `HTTP_URL_CONNECTION`，保留 Jellyfin OkHttp。

- [ ] **Step 7: 提交 fnOS 图片采纳**

```bash
git add app/src/main/java/com/juying/medianest/data/api/FnImageHttp.java app/src/main/java/com/juying/medianest/ui/ImageLoader.java app/src/test/java/com/juying/medianest/data/api/FnImageHttpTest.java
git commit -m "feat(images): adopt OkHttp for fnOS images after A/B"
```

---

### Task 12: fnOS 小型播放元数据探测 A/B，保持媒体面代理

**Files:**
- Create: `app/src/test/java/com/juying/medianest/data/provider/fnos/TsProbeTest.java`
- Modify: `app/src/main/java/com/juying/medianest/data/provider/fnos/FnNasApi.java`
- Test: `app/src/test/java/com/juying/medianest/data/provider/fnos/TsProbeTest.java`

**Interfaces:**
- Consumes: Task 9 的 `FnHttpTransport.request/requestBytes`。
- Produces: `verifyAudioStream` 与 `readPlayLinkInfo` 使用注入传输；AuthProxy、LiveProxy、fnOS 原片/HLS URL 生成与 `/v/media/` 会话绑定不变。

- [ ] **Step 1: 保留探测基线并写 PAT/PMT 与 Range 回归测试**

```bash
git tag ab/fnos-probe-baseline-20261129
```

创建 `TsProbeTest.java`：

```java
package com.juying.medianest.data.provider.fnos;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class TsProbeTest {
    @Test
    public void readsAc3FromPmtWithoutPlaylistCodecs() {
        byte[] ts = new byte[188 * 2];
        java.util.Arrays.fill(ts, (byte)0xff);

        ts[0] = 0x47;
        ts[1] = 0x40;
        ts[2] = 0x00;
        ts[3] = 0x10;
        int pat = 5;
        ts[pat] = 0x00;
        ts[pat + 1] = 0x00;
        ts[pat + 2] = 0x0d;
        ts[pat + 3] = 0x00;
        ts[pat + 4] = 0x01;
        ts[pat + 5] = (byte)0xc1;
        ts[pat + 6] = 0x00;
        ts[pat + 7] = 0x00;
        ts[pat + 8] = 0x00;
        ts[pat + 9] = 0x01;
        ts[pat + 10] = (byte)0xe1;
        ts[pat + 11] = 0x00;

        int off = 188;
        ts[off] = 0x47;
        ts[off + 1] = 0x41;
        ts[off + 2] = 0x00;
        ts[off + 3] = 0x10;
        int pmt = off + 5;
        ts[pmt] = 0x02;
        ts[pmt + 1] = 0x00;
        ts[pmt + 2] = 0x12;
        ts[pmt + 3] = 0x00;
        ts[pmt + 4] = 0x01;
        ts[pmt + 5] = (byte)0xc1;
        ts[pmt + 6] = 0x00;
        ts[pmt + 7] = 0x00;
        ts[pmt + 8] = (byte)0xe1;
        ts[pmt + 9] = 0x01;
        ts[pmt + 10] = (byte)0xf0;
        ts[pmt + 11] = 0x00;
        ts[pmt + 12] = (byte)0x81;
        ts[pmt + 13] = (byte)0xe1;
        ts[pmt + 14] = 0x01;
        ts[pmt + 15] = (byte)0xf0;
        ts[pmt + 16] = 0x00;

        assertEquals(0x81, TsProbe.audioStreamType(ts));
        assertEquals(-1, TsProbe.audioStreamType(new byte[0]));
    }
}
```

同时确认 Task 9 的 `rangeProbeReadsAtMostRequestedBytes` 已覆盖 `bytes=0-(maxBytes-1)`。

- [ ] **Step 2: 运行 PMT 测试**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.fnos.TsProbeTest
```

- [ ] **Step 3: 只替换三个小型探测调用**

把 `verifyAudioStream` 中两处 playlist 请求替换为：

```java
            Response master = transport.request("GET", tx.url, headers, null,
                    cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

```java
            Response media = transport.request("GET", mediaUrl, headers, null,
                    cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

把 TS 头部读取替换为：

```java
            byte[] head = transport.requestBytes(segUrl, headers, 64 * 1024,
                    cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

把 `readPlayLinkInfo` 的请求替换为：

```java
            Response r = transport.request("GET", tx.url, headers, null,
                    cfg.connectTimeoutMs, cfg.readTimeoutMs);
```

把该方法的失败日志改为不包含响应正文：

```java
                L.w("FnNasApi", "播放列表读取失败 HTTP " + r.status);
```

不得替换 `AuthProxy.open/openMedia/fetch`、`LiveProxy`、`HlsVtt` 或 `PlaySessionKeeper` 的媒体链路。

- [ ] **Step 4: 验证媒体面不变量**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.data.provider.fnos.FnOkHttpStackTest --tests com.juying.medianest.data.provider.fnos.TsProbeTest
./gradlew :app:assembleDebug
```

- [ ] **Step 5: 执行 fnOS 探测真机 A/B**

```bash
git worktree add "$HOME/medianest-ab/fnos-probe-baseline" ab/fnos-probe-baseline-20261129
(cd "$HOME/medianest-ab/fnos-probe-baseline" && ./gradlew :app:assembleDebug)
cp "$HOME/medianest-ab/fnos-probe-baseline/app/build/outputs/apk/debug/app-debug.apk" "$HOME/medianest-ab/fnos-probe-old.apk"
./gradlew :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk "$HOME/medianest-ab/fnos-probe-new.apk"
```

对每个捕获请求使用其 authx 中的 nonce/timestamp、排序 query 与原始 body 重算签名，验证签名输入与线上字节 parity；对比同一操作的响应状态与归一化 JSON 的 SHA-256，不记录响应正文。再对照播放信息、master/media playlist、64KB PMT 探测的 p50/p95、失败数和 NAS 负载。

真机回归必须覆盖：>2GB Range/seek、HLS 首帧、410、token、VTT、long/window、外部播放器、退出无残留会话，以及 API<21 直播 302/cookie/429/换线。确认原片/HLS 仍由 AuthProxy 补 Authorization，API<21 直播仍由 LiveProxy 处理。

- [ ] **Step 6: 采纳或保留基线**

门槛通过则保留本 Task 修改；失败则只回退本 Task 对 `FnNasApi` 的三类探测调用，Task 10、11 已通过的控制面/图片采纳不变。不得删除 AuthProxy 或 LiveProxy。

- [ ] **Step 7: 提交小型探测迁移**

```bash
git add app/src/main/java/com/juying/medianest/data/provider/fnos/FnNasApi.java app/src/test/java/com/juying/medianest/data/provider/fnos/TsProbeTest.java
git commit -m "feat(fnos): move playlist and PMT probes to OkHttp after A/B"
```

---

### Task 13: 全量回归、敏感信息检查与文档收尾

**Files:**
- Modify: `docs/ARCHITECTURE.md`
- Modify: `docs/API.md`
- Modify: `docs/COMPATIBILITY.md`
- Test: `app/src/test/java/com/juying/medianest/` 全部现有测试
- Test: `app/src/androidTest/java/com/juying/medianest/data/ProviderHttpAbInstrumentationTest.java`

**Interfaces:**
- Consumes: Task 1–12 的最终稳定实现与 A/B 结果。
- Produces: 可构建、可测试、无敏感信息的最终分支；文档明确 Jellyfin 直连/代理边界与 fnOS 分阶段采纳结果。

- [ ] **Step 1: 运行完整静态、JVM 与构建验证**

```bash
./gradlew clean
./gradlew lintDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug :app:assembleRelease :app:assembleDebugAndroidTest
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency okhttp
./gradlew :app:dependencyInsight --configuration debugRuntimeClasspath --dependency okio
git diff --check
```

Expected: 无新增 lint error；全部 JVM 测试通过；OkHttp 3.12.13、Okio 1.15.0；Debug、Release 与测试 APK 构建成功。

- [ ] **Step 2: 检查源码边界**

```bash
! grep -R "HttpStack\.request\|HttpStack\.probe" app/src/main/java/com/juying/medianest/data/provider/jellyfin
! grep -R "new JellyfinApi()" app/src/main/java/com/juying/medianest/data/provider/jellyfin/JellyfinApi.java
! grep -R "addNetworkInterceptor\|HttpLoggingInterceptor\|CookieManager" app/src/main/java
grep -R "AuthProxy\|LiveProxy" app/src/main/java/com/juying/medianest/ui/PlayerActivity.java
grep -R "retryOnConnectionFailure(false)\|followRedirects(false)\|Protocol.HTTP_1_1" app/src/main/java/com/juying/medianest/data/provider/fnos/FnOkHttpStack.java
```

Expected: Jellyfin 无 HttpStack 调用、无静态辅助方法创建新 API 实例、无网络日志拦截器/CookieManager；fnOS 严格配置存在；PlayerActivity 仍有 AuthProxy 与 API<21 fnOS LiveProxy 分支。

- [ ] **Step 3: 检查运行时敏感值没有进入提交**

```bash
: "${TEST_PASSWORD:?set TEST_PASSWORD from the secure runtime environment}"
: "${JELLYFIN_BASE_URL:?set JELLYFIN_BASE_URL from the secure runtime environment}"
: "${FNOS_BASE_URL:?set FNOS_BASE_URL from the secure runtime environment}"
! git diff ab/jellyfin-httpstack-baseline-20261129..HEAD | grep -F "$TEST_PASSWORD"
! git diff ab/jellyfin-httpstack-baseline-20261129..HEAD | grep -F "$JELLYFIN_BASE_URL"
! git diff ab/jellyfin-httpstack-baseline-20261129..HEAD | grep -F "$FNOS_BASE_URL"
unset TEST_PASSWORD JELLYFIN_BASE_URL FNOS_BASE_URL
```

再检查 APK 与测试输出不包含真实账号、token、authx、apiKey、Cookie 或内部服务器地址。测试固定值只能使用 `test-user`、`test-password`、`test_secret_1234567890`、`test_api_key_1234567890` 一类假值。

- [ ] **Step 4: 更新三份现有文档**

在 `docs/ARCHITECTURE.md` 增加“Provider HTTP 边界”小节，记录：控制面 Provider 专用传输、共享 OkHttp 连接池、Jellyfin 直连优先与一次性代理回退、fnOS 严格传输及媒体面代理不变。

在 `docs/API.md` 增加：Jellyfin `Authorization`、401 单次重登、`TranscodingUrl`、`RequiredHttpHeaders`、`LiveStreamId`、`AutoOpenLiveStream`、`RequiresOpening`；fnOS 固定 UTF-8 body、authx parity、`-2` 单次重登、512KB 上限与 A/B 采纳结果。

在 `docs/COMPATIBILITY.md` 增加：OkHttp 3.12.13/Okio 1.15.0 的 API 16 边界、Conscrypt TLS、ExoPlayer HLS 头透传、MediaPlayer 初始头限制、API<21 fnOS 直播 LiveProxy 与真机验证结果。不得写入真实地址或凭据。

- [ ] **Step 5: 完成最终真机矩阵**

| 范围 | Jellyfin | fnOS |
|---|---:|---:|
| 发现/添加/登录 | 必测 | 必测 |
| 首页/详情/季集/人物/搜索 | 必测 | 必测 |
| 收藏/已看/进度/账号/设置 | 必测 | 必测 |
| 起播/seek/暂停/恢复/选集 | 必测 | 必测 |
| 音轨/字幕/倍速 | 必测 | 必测 |
| 直播打开/换线/退出 | 必测 | 必测 |
| 直连与 AuthProxy 回退 | 必测 | 原片/HLS 代理必测 |
| API<21 LiveProxy | 不适用 | 必测 |
| 退出会话/续期/预取清理 | 必测 | 必测 |
| 控制面与图片 A/B | 必测 | 必测 |

每轮测试结束先核对 NAS 无活动播放会话、无迟到续期、无后台预取，再通过真实遥控器长按电源键进入关机菜单的“单独听”模式。下一轮开始前唤醒设备并确认 ADB 恢复。

- [ ] **Step 6: 清理 A/B worktree 并检查最终状态**

```bash
for wt in \
  "$HOME/medianest-ab/jellyfin-baseline" \
  "$HOME/medianest-ab/fnos-baseline" \
  "$HOME/medianest-ab/fnos-image-baseline" \
  "$HOME/medianest-ab/fnos-probe-baseline"
do
  if [ -d "$wt" ]; then
    test -z "$(git -C "$wt" status --porcelain)" || {
      echo "worktree is not clean: $wt" >&2
      exit 1
    }
    git worktree remove "$wt"
  fi
done
git status --short
git diff --check
git add docs/ARCHITECTURE.md docs/API.md docs/COMPATIBILITY.md
git commit -m "docs: record verified provider HTTP boundaries"
git status --short
```

Expected: 工作树只包含本计划明确允许的文件；没有推送远端。

- [ ] **Step 7: AOCI 收尾只在最终稳定状态执行一次**

若后续还要执行 Holo UI 计划，则本步骤记录为 `deferred_until_final_stable_state`，不调用 `aoci_maintain`；由最后一份计划的收尾任务在全部受管理对象稳定后统一执行一次。若本计划就是最终实施计划，则调用一次 `aoci_maintain`，基于最终源码与文档证据创作完整语义条目，并通过 `aoci_update_entry` 提交当前机器签发的完整批次；不得把 A/B 指标、凭据或运行时 URL 写入认知资产。
