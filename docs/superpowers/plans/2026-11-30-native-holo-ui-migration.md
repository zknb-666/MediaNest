# MediaNest Native Holo UI Migration Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将 MediaNest 全部电视页面与播放器控制层迁移为纯 Android 平台 Holo 主题和标准控件，同时保持现有 Provider、播放状态机、字幕、Surface、会话、网络路由和非视觉行为不变。

**Architecture:** 内容页统一继承不覆盖 `setContentView` 的 `PlatformActivity`，直接使用平台 `ActionBar`、`ScrollView`、`ListView`、`GridView`、`PreferenceActivity` 与 `dp/sp/weights/values-sw***dp`；首页保留现有数据加载、筛选和分类状态，只替换视图构建与焦点实现。播放器保留 `PlayerActivity` 的选流、双内核、回退、seek、字幕和会话清理逻辑，仅将控制层替换为平台 `MediaController` 与系统 `AlertDialog`，Surface 和字幕层始终位于未缩放根布局。

**Tech Stack:** Java 8、Android SDK 36、minSdk 16、targetSdk 27、原生 `android.app.Activity`/`ActionBar`/`PreferenceActivity`/`MediaController`/`AlertDialog`、XML 平台控件、现有 `ImageLoader`、ExoPlayer 2.19.1、MediaPlayer、Conscrypt 2.5.3、OkHttp 3.12.13、libass/JNI、JUnit 4.13.2；不新增 AndroidX UI、Material、AppCompat、CardView、Leanback 或 RecyclerView，ExoPlayer 既有 AndroidX 传递依赖保持现状。

**Spec:** `docs/superpowers/specs/2026-11-30-native-holo-ui-migration-design.md`

## Global Constraints

- 兼容基线必须逐字保持：`minSdk 16`、`targetSdk 27`、`compileSdk 36`；不降低到 API 14。
- 不得新增 AndroidX UI、Material Design、AppCompat、CardView、Leanback、RecyclerView 或新版播放器依赖；ExoPlayer 2.19.1 已有 AndroidX 传递依赖保持现状。
- `gradle.properties` 保持 `android.useAndroidX=true`、`android.enableJetifier=false`；Guava 强制版本 `31.1-android`、NDK `16.1.4479499`、`armeabi-v7a` 和 libass 构建参数不得改变。
- 最终内容主题只允许 `@android:style/Theme.Holo` 与 `@android:style/Theme.Holo.Light.DarkActionBar`；播放器只允许平台 `Theme.Holo.NoActionBar`，启动页只允许平台全屏无 ActionBar Holo 主题。
- 默认主题为 Holo Dark；第二套主题为浅色内容 + 深色 ActionBar；主题保存后通过清空任务栈的受控重启生效。
- 内容页使用原生 `dp/sp`、`layout_weight`、`minWidth/minHeight` 和 `values-sw***dp`；不得在 Java 中按屏宽二次缩放字体或控件。
- 内容页不得引用 `ScaledActivity`、`HoloActivity`、`DesignCanvasLayout`、`UiScale`、`HoloWidgets`、`HoloFocus`、`GridNavigation`、`GridMetrics`、`RoundedClipLayout` 或 `CircleClipImageView`。
- 首页使用 `ActionBar.NAVIGATION_MODE_TABS` 与平台 `ScrollView/GridView`；详情/人物使用平台 `ScrollView/Button/GridView`；搜索使用 `EditText` + 系统 IME + `ListView/GridView`；服务器/账号使用 `ListView`；设置使用 `PreferenceActivity`。
- 播放器使用平台 `MediaController` 和系统 `AlertDialog`；选集、音轨、字幕、倍速、设置、错误、播放信息和字幕调整不得使用自绘 OSD 面板。
- `PlayerActivity` 保留选流、会话、Surface、字幕、seek 防抖、双内核和回退状态机；`AuthProxy`、`LiveProxy`、`PlaySessionKeeper`、`HlsVtt`、`HlsClock`、libass 与 JNI 不变。
- Surface 与字幕层必须直接位于未缩放根布局，并保持 Surface 在前、字幕在后的 z 序；`replaceSurfaceView()` 必须插回原索引位置。
- 不修改 `MediaApi`、Provider 协议、选流策略、账号语义、收藏/已看/进度接口、HTTP 栈、Jellyfin/fnOS 网络实现或 JNI。
- Jellyfin 直连播放保留；Jellyfin/fnOS 控制面 OkHttp 因 A/B 未达标已回退；fnOS 图片/探测迁移跳过。
- 每个 Task 结束必须运行该任务的验证命令并创建独立 Git 提交；设备验收 Task 没有代码变更时不创建空提交。
- 所有提交保留在 `feature/holo-ui-redesign`，不推送远端。
- 真机地址只由运行时参数 `TV_SERIAL` 提供，不写入源码、计划、提交信息或日志。
- 测试账号、令牌、内部地址、会话快照和原始日志不得进入仓库；未执行的真机项不得标记通过。
- 每轮主动真机测试结束后进入关机菜单“单独听”，下一轮用遥控器唤醒。
- 最终受管理对象稳定后只调用一次 `aoci_maintain`；维护后若再修改受管理对象，必须重新维护。

## 实施前检查与文件职责

### 当前实现认知

- 当前未提交修复包含 `OfficialScanDeviceActivity.java`、`ServerRemovalPolicy.java`、`RemovedServerStore.java` 及三个回归测试；它增加服务器级 tombstone、按规范化 URL 删除全部账号、过滤发现种子/结果和旧回调代际保护。Task 1 只提交这六个业务/测试文件，不提交规格或计划。
- `MainActivity.java` 已使用 ActionBar Tabs，但内容仍在 `DesignCanvasLayout` 中，网格由手工焦点链和 `HoloFocus` 管理；保留 `HomeLoadState`、加载代际、筛选、排序、布局偏好和继续观看业务，只替换呈现层。
- `DetailActivity.java`、`PersonDetailActivity.java` 和辅助页大量使用设计像素与自绘控件；保留数据加载、收藏/已看、播放跳转和字幕/音轨选择业务，删除自绘几何和焦点 ID 链。
- `OfficialSearchActivity.java` 同时保留自绘键盘和系统 IME；最终只保留 `EditText`、系统 IME、历史 `ListView`、结果 `GridView` 和现有 260ms 防抖/代际取消。
- `OfficialSettingsActivity.java` 的本地/服务端同步逻辑必须保留；仅将 `RadioGroup/Switch` 面板替换为平台 `ListPreference/CheckBoxPreference`，并新增主题 `ListPreference`。
- `PlayerActivity.java` 的 UI 与播放状态机高度交织；只允许修改本计划列出的 UI 字段、`onCreate()` 的布局绑定、`bindPlayerChrome()`、加载/提示/错误/菜单/对话框构建、`dispatchKeyEvent()` 和生命周期中的 UI 清理调用。
- 现有 `activity_player_holo.xml` 区分 Surface、字幕和缩放控制画布；最终布局保留前两层，删除控制画布。
- 当前资源目录仍有 `holo_*` selector/panel/progress、自绘卡片/行/键盘/对话框布局和 `holo_*` 自定义属性；Task 14 统一删除。
- `DesignCanvasLayout.java` 按规格保留，供未来明确需要时使用；其依赖 `UiScale.java` 也仅作为该保留类的内部依赖保留，任何 Activity、布局和对话框不得再引用它们。

### 最终文件职责

- `PlatformActivity.java`：默认应用双主题、请求原生 ActionBar、提供向上导航；不覆盖 `setContentView`，不缩放内容。主题应用通过可覆盖的 `applyContentTheme()` 完成，默认实现不得覆盖启动页由 Manifest 指定的 `Native.Bootstrap`。
- `HoloTheme.java`/`ThemeChoice.java`/`ThemePrefs.java`：稳定主题键、平台样式映射、受控重启。
- `Ui.java`：只保留 Toast 和系统 `AlertDialog` 封装；`qualityBadge()` 只返回无背景 `TextView`。
- `Adapters.java`：平台 `ListView/GridView` 的简单图文行绑定；不包含 selector、卡片背景或焦点绘制。
- `activity_main_native.xml`：首页 ScrollView 内容容器；ActionBar Tabs 由 `MainActivity` 安装。
- `activity_detail_native.xml`/`activity_person_native.xml`：详情/人物 ScrollView 与 GridView。
- `activity_search_native.xml`：EditText、历史 ListView、结果 GridView。
- `activity_server_native.xml`/`activity_account_native.xml`/`activity_add_server_native.xml`/`activity_login_native.xml`：服务器、账号和表单页。
- `res/xml/preferences.xml`：平台 Preference 屏幕。
- `activity_about_native.xml`/`activity_more_native.xml`/`activity_bootstrap_native.xml`：关于、更多和启动页。
- `activity_player_native.xml`：Surface、字幕、加载、提示和 MediaController 宿主；无自绘背景和控制画布。
- `NativeUiContractTest.java`：最终资源、依赖、内容页缩放和自绘残留守卫。

---

### Task 1: 完成并提交服务器级移除/tombstone 修复

**Files:**
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/ServerRemovalPolicy.java`
- Create: `app/src/main/java/com/juying/medianest/ui/RemovedServerStore.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/OfficialScanDeviceRegressionTest.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/ServerRemovalPolicyTest.java`
- Create: `app/src/test/java/com/juying/medianest/ui/RemovedServerStoreTest.java`

**Interfaces:**
- Consumes: 当前工作树中已经存在的六个未提交文件。
- Produces: `RemovedServerStore.load() -> Set<String>`、`RemovedServerStore.save(Set<String>) -> void`、`ServerRemovalPolicy.removeAccountsForUrl(List<ServerConfig>, String) -> int`、`ServerRemovalPolicy.normalizeUrls(Set<String>) -> Set<String>`；后续服务器页迁移必须保留这些契约。

- [ ] **Step 1: 核对未提交差异只包含服务器移除修复**

```bash
git status --short
git diff --check
git diff -- app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java app/src/main/java/com/juying/medianest/ui/ServerRemovalPolicy.java app/src/test/java/com/juying/medianest/ui/OfficialScanDeviceRegressionTest.java app/src/test/java/com/juying/medianest/ui/ServerRemovalPolicyTest.java
```

Expected: 六个文件与 Task 1 列表一致；规格和计划仍是未跟踪文件，不进入本提交。

- [ ] **Step 2: 运行 tombstone 聚焦测试**

```bash
./gradlew :app:testDebugUnitTest \
  --tests com.juying.medianest.ui.ServerRemovalPolicyTest \
  --tests com.juying.medianest.ui.RemovedServerStoreTest \
  --tests com.juying.medianest.ui.OfficialScanDeviceRegressionTest
```

Expected: 全部 PASS。

- [ ] **Step 3: 运行全量 JVM 测试和 Debug 构建**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS，生成 `app/build/outputs/apk/debug/app-debug.apk`。

- [ ] **Step 4: 提交当前修复，不包含文档**

```bash
git add \
  app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java \
  app/src/main/java/com/juying/medianest/ui/ServerRemovalPolicy.java \
  app/src/main/java/com/juying/medianest/ui/RemovedServerStore.java \
  app/src/test/java/com/juying/medianest/ui/OfficialScanDeviceRegressionTest.java \
  app/src/test/java/com/juying/medianest/ui/ServerRemovalPolicyTest.java \
  app/src/test/java/com/juying/medianest/ui/RemovedServerStoreTest.java
git commit -m "fix(ui): persist server-wide removal tombstones"
```

- [ ] **Step 5: 记录非视觉比较基线**

```bash
git rev-parse HEAD
```

Expected: 输出 Task 1 提交 SHA；Task 15 使用它作为非视觉层比较基线。

---

### Task 2: 提交原生 Holo 迁移规格与计划基线

**Files:**
- Create: `docs/superpowers/specs/2026-11-30-native-holo-ui-migration-design.md`
- Create: `docs/superpowers/plans/2026-11-30-native-holo-ui-migration.md`

**Interfaces:**
- Consumes: Task 1 的干净业务基线。
- Produces: 后续 Task 可引用的规格和计划提交；不改变运行时行为。

- [ ] **Step 1: 校验文档格式和空白**

```bash
git diff --check
git status --short
```

Expected: 两个文档存在，业务文件无未提交修改。

- [ ] **Step 2: 提交规格和计划**

```bash
git add \
  docs/superpowers/specs/2026-11-30-native-holo-ui-migration-design.md \
  docs/superpowers/plans/2026-11-30-native-holo-ui-migration.md
git commit -m "docs: add native Holo UI migration spec and plan"
```

Expected: 提交只包含两个 Markdown 文件。

---

### Task 3: 建立纯平台主题基座与系统对话框边界

**Files:**
- Create: `app/src/main/java/com/juying/medianest/ui/PlatformActivity.java`
- Create: `app/src/test/java/com/juying/medianest/ui/NativeThemeResourceTest.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/HoloTheme.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/Ui.java`
- Modify: `app/src/main/res/values/styles.xml`

**Interfaces:**
- Consumes: `ThemeChoice`、`ThemePrefs`、`HoloTheme.restart(Context)`。
- Produces:
  - `PlatformActivity extends Activity`
  - `PlatformActivity.contentStyle() -> int`
  - `PlatformActivity.usesActionBar() -> boolean`
  - `PlatformActivity.enableActionBar(boolean) -> void`
  - `PlatformActivity.applyContentTheme() -> void`
  - `HoloTheme.platformStyle(ThemeChoice) -> int`
  - `HoloTheme.PLAYER_STYLE -> int`（Task 12 起启用）
  - `R.style.AppTheme_NativeDark`、`R.style.AppTheme_NativeLight`、`R.style.Native_PlayerTheme`、`R.style.Native_Bootstrap`

- [ ] **Step 1: 写失败的纯平台主题测试**

创建 `app/src/test/java/com/juying/medianest/ui/NativeThemeResourceTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class NativeThemeResourceTest {
    @Test
    public void nativeThemesInheritOnlyPlatformHoloAndExplicitlyDisableActionBarOverlay() throws Exception {
        String styles = read("app/src/main/res/values/styles.xml");
        assertTrue(styles.contains("<style name=\"AppTheme.NativeDark\" parent=\"@android:style/Theme.Holo\">"));
        assertTrue(styles.contains("<style name=\"AppTheme.NativeLight\" parent=\"@android:style/Theme.Holo.Light.DarkActionBar\">"));
        assertTrue(styles.contains("<style name=\"Native.PlayerTheme\" parent=\"@android:style/Theme.Holo.NoActionBar\">"));
        assertTrue(styles.contains("<style name=\"Native.Bootstrap\" parent=\"@android:style/Theme.Holo.NoActionBar\">"));
        int darkStart = styles.indexOf("<style name=\"AppTheme.NativeDark\"");
        int lightStart = styles.indexOf("<style name=\"AppTheme.NativeLight\"");
        int playerStart = styles.indexOf("<style name=\"Native.PlayerTheme\"");
        assertTrue(darkStart >= 0 && lightStart > darkStart && playerStart > lightStart);
        String overlayFalse = "<item name=\"android:windowActionBarOverlay\">false</item>";
        assertTrue(styles.substring(darkStart, lightStart).contains(overlayFalse));
        assertTrue(styles.substring(lightStart, playerStart).contains(overlayFalse));
        assertFalse(styles.substring(darkStart, lightStart).contains("android:windowActionBarOverlay\">true"));
        assertFalse(styles.substring(lightStart, playerStart).contains("android:windowActionBarOverlay\">true"));
    }

    @Test
    public void platformActivityNeverWrapsContentView() throws Exception {
        String source = read("app/src/main/java/com/juying/medianest/ui/PlatformActivity.java");
        assertTrue(source.contains("extends Activity"));
        assertFalse(source.contains("setContentView"));
        assertFalse(source.contains("DesignCanvasLayout"));
        assertFalse(source.contains("UiScale"));
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(root().resolve(path)), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null && !Files.exists(path.resolve("settings.gradle"))) path = path.getParent();
        if (path == null) throw new AssertionError("settings.gradle not found");
        return path;
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.NativeThemeResourceTest
```

Expected: FAIL，缺少 `PlatformActivity.java` 或新主题样式。

- [ ] **Step 3: 创建不缩放的内容 Activity 基类**

创建 `app/src/main/java/com/juying/medianest/ui/PlatformActivity.java`：

```java
package com.juying.medianest.ui;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.view.Window;

public class PlatformActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        applyContentTheme();
        if (!usesActionBar()) requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
    }

    protected void applyContentTheme() {
        setTheme(contentStyle());
    }

    protected int contentStyle() {
        return HoloTheme.platformStyle(ThemePrefs.get(this));
    }

    protected boolean usesActionBar() {
        return true;
    }

    protected void enableActionBar(boolean up) {
        ActionBar bar = getActionBar();
        if (bar == null) return;
        bar.setDisplayHomeAsUpEnabled(up);
        bar.setHomeButtonEnabled(up);
    }
}
```

- [ ] **Step 4: 添加平台样式映射**

在 `HoloTheme.java` 中加入：

```java
public static int platformStyle(ThemeChoice choice) {
    return choice == ThemeChoice.LIGHT
            ? R.style.AppTheme_NativeLight : R.style.AppTheme_NativeDark;
}

public static final int PLAYER_STYLE = R.style.Native_PlayerTheme;
```

- [ ] **Step 5: 在 styles.xml 末尾追加纯平台样式**

```xml
    <style name="AppTheme.NativeDark" parent="@android:style/Theme.Holo">
        <item name="android:windowActionBar">true</item>
        <item name="android:windowActionBarOverlay">false</item>
        <item name="android:windowNoTitle">false</item>
    </style>

    <style name="AppTheme.NativeLight" parent="@android:style/Theme.Holo.Light.DarkActionBar">
        <item name="android:windowActionBar">true</item>
        <item name="android:windowActionBarOverlay">false</item>
        <item name="android:windowNoTitle">false</item>
    </style>

    <style name="Native.PlayerTheme" parent="@android:style/Theme.Holo.NoActionBar">
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowActionBar">false</item>
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowBackground">@android:color/black</item>
    </style>

    <style name="Native.Bootstrap" parent="@android:style/Theme.Holo.NoActionBar">
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowActionBar">false</item>
        <item name="android:windowFullscreen">true</item>
        <item name="android:windowBackground">@android:color/black</item>
    </style>
```

旧 `AppTheme.HoloDark`、`AppTheme.HoloLight`、`Holo.*` 样式暂时保留给尚未迁移页面；Task 14 删除。

- [ ] **Step 6: 将 Ui.java 改为系统 AlertDialog**

`Ui.qualityBadge()` 改为：

```java
public static TextView qualityBadge(Context ctx, String label) {
    TextView view = new TextView(ctx);
    view.setText(label);
    view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
    view.setPadding(0, 0, 0, 0);
    view.setFocusable(false);
    return view;
}
```

`Ui.confirm()` 改为：

```java
public static void confirm(Context ctx, final String title, String message, final Action yes) {
    new AlertDialog.Builder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(R.string.dialog_confirm, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    if (yes != null) yes.run();
                }
            })
            .setNegativeButton(R.string.dialog_cancel, null)
            .show();
}
```

`Ui.info()`、`Ui.error()`、`Ui.fatal()` 使用同一平台 Builder 模式：分别设置标题、`reason.friendly(detail)` 或 `ex.userMessage()`，正按钮执行原回调，负按钮保留“去设置/返回”，直接 `show()` 并返回 `AlertDialog`；不得调用 `HoloWidgets` 或 `UiScale`。

- [ ] **Step 7: 运行主题测试和资源处理**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.NativeThemeResourceTest :app:processDebugResources
```

Expected: PASS。

- [ ] **Step 8: 提交主题基座**

```bash
git add \
  app/src/main/java/com/juying/medianest/ui/PlatformActivity.java \
  app/src/main/java/com/juying/medianest/ui/HoloTheme.java \
  app/src/main/java/com/juying/medianest/ui/Ui.java \
  app/src/main/res/values/styles.xml \
  app/src/test/java/com/juying/medianest/ui/NativeThemeResourceTest.java
git commit -m "refactor(ui): add platform Holo activity and dialog base"
```

---

### Task 4: 将设置页迁移为 PreferenceActivity 并接入双主题

**Files:**
- Create: `app/src/main/res/xml/preferences.xml`
- Create: `app/src/main/res/values/arrays.xml`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/HoloTheme.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/Task12RegressionTest.java`

**Interfaces:**
- Consumes: `HoloTheme.platformStyle(ThemeChoice)`、`HoloTheme.restart(Context)`、`ThemePrefs`、现有 `PREFS`/`KEY_*`/`USER_DATA_LIST_CARD` 同步方法。
- Produces: `OfficialSettingsActivity extends PreferenceActivity`；`bindLanguagePreference(String,int) -> void`、`bindToggle(String,boolean) -> void`、`applyToggle(String,boolean) -> boolean`；主题键仍为 `dark`/`light`。

- [ ] **Step 1: 写失败的 PreferenceActivity 契约测试**

保留 `Task12RegressionTest.java` 中 `serverRefreshCannotOverwriteUserTouchedPreferences`，将设置页和主题选择相关测试替换为：

```java
@Test
public void settingsUsePlatformPreferencesAndRestartForTheme() throws Exception {
    String source = source(projectRoot().resolve(
            "app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java"));
    assertTrue(source.contains("extends PreferenceActivity"));
    assertTrue(source.contains("addPreferencesFromResource(R.xml.preferences);"));
    assertTrue(source.contains("ThemePrefs.set(OfficialSettingsActivity.this,"));
    assertTrue(source.contains("HoloTheme.restart(OfficialSettingsActivity.this);"));
    assertFalse(source.contains("DesignCanvasLayout"));
    assertFalse(source.contains("HoloWidgets"));

    Document xml = xml(projectRoot().resolve("app/src/main/res/xml/preferences.xml"));
    assertNotNull(xml.getElementsByTagName("PreferenceScreen").item(0));
    assertTrue(xml.getElementsByTagName("ListPreference").getLength() >= 3);
    assertTrue(xml.getElementsByTagName("CheckBoxPreference").getLength() >= 3);
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.Task12RegressionTest
```

Expected: FAIL，当前设置页仍使用自绘面板。

- [ ] **Step 3: 创建平台 Preference 资源**

创建 `app/src/main/res/values/arrays.xml`：

```xml
<resources>
    <string-array name="language_entries">
        <item>任意语言</item>
        <item>简体中文</item>
        <item>English</item>
    </string-array>
    <string-array name="language_values">
        <item>0</item>
        <item>1</item>
        <item>2</item>
    </string-array>
    <string-array name="theme_entries">
        <item>@string/theme_dark</item>
        <item>@string/theme_light</item>
    </string-array>
    <string-array name="theme_values">
        <item>dark</item>
        <item>light</item>
    </string-array>
</resources>
```

创建 `app/src/main/res/xml/preferences.xml`：

```xml
<PreferenceScreen xmlns:android="http://schemas.android.com/apk/res/android">
    <PreferenceCategory android:title="播放偏好">
        <ListPreference
            android:key="subtitle_lang"
            android:title="首选字幕语言"
            android:summary="优先下载及使用首选语言的字幕"
            android:entries="@array/language_entries"
            android:entryValues="@array/language_values"
            android:defaultValue="1" />
        <ListPreference
            android:key="audio_lang"
            android:title="首选音频语言"
            android:entries="@array/language_entries"
            android:entryValues="@array/language_values"
            android:defaultValue="1" />
    </PreferenceCategory>
    <PreferenceCategory android:title="外观">
        <CheckBoxPreference
            android:key="score"
            android:title="显示评分"
            android:defaultValue="true" />
        <CheckBoxPreference
            android:key="resolution"
            android:title="显示清晰度"
            android:defaultValue="true" />
        <CheckBoxPreference
            android:key="watched"
            android:title="显示已观看标记"
            android:defaultValue="false" />
        <ListPreference
            android:key="theme"
            android:title="@string/theme_title"
            android:entries="@array/theme_entries"
            android:entryValues="@array/theme_values"
            android:defaultValue="dark" />
    </PreferenceCategory>
</PreferenceScreen>
```

- [ ] **Step 4: 保留同步方法，替换 UI 构建**

将类声明改为 `public final class OfficialSettingsActivity extends PreferenceActivity`，`onCreate()` 改为：

```java
@Override
protected void onCreate(Bundle savedInstanceState) {
    setTheme(HoloTheme.platformStyle(ThemePrefs.get(this)));
    super.onCreate(savedInstanceState);
    prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
    store = App.from(this).config();
    getPreferenceManager().setSharedPreferencesName(PREFS);
    addPreferencesFromResource(R.xml.preferences);

    bindLanguagePreference(KEY_SUBTITLE_LANG, prefs.getInt(KEY_SUBTITLE_LANG, 1));
    bindLanguagePreference(KEY_AUDIO_LANG, prefs.getInt(KEY_AUDIO_LANG, 1));
    bindToggle(KEY_SCORE, true);
    bindToggle(KEY_RESOLUTION, true);
    bindToggle(KEY_WATCHED, false);

    ListPreference theme = (ListPreference) findPreference("theme");
    theme.setPersistent(false);
    theme.setValue(ThemePrefs.get(this).key());
    theme.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
        public boolean onPreferenceChange(Preference preference, Object newValue) {
            ThemePrefs.set(OfficialSettingsActivity.this, ThemeChoice.decode(String.valueOf(newValue)));
            HoloTheme.restart(OfficialSettingsActivity.this);
            return true;
        }
    });
    syncFromServer();
}
```

加入：

```java
private void bindLanguagePreference(final String key, int current) {
    ListPreference preference = (ListPreference) findPreference(key);
    preference.setPersistent(false);
    preference.setValue(String.valueOf(current));
    preference.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
        public boolean onPreferenceChange(Preference ignored, Object newValue) {
            int value = Integer.parseInt(String.valueOf(newValue));
            prefs.edit().putInt(key, value).commit();
            userTouched.add(key);
            syncLanguageToServer();
            return true;
        }
    });
}

private void bindToggle(final String key, boolean defaultValue) {
    CheckBoxPreference preference = (CheckBoxPreference) findPreference(key);
    preference.setPersistent(false);
    preference.setChecked(prefs.getBoolean(key, defaultValue));
    preference.setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
        public boolean onPreferenceChange(Preference ignored, Object newValue) {
            if (updatingFromServer) return true;
            boolean value = Boolean.TRUE.equals(newValue);
            prefs.edit().putBoolean(key, value).commit();
            userTouched.add(key);
            settingsChanged = true;
            syncListSettingToServer();
            return true;
        }
    });
}
```

`applyToggle()` 改为：

```java
private boolean applyToggle(String key, boolean value) {
    CheckBoxPreference toggle = (CheckBoxPreference) findPreference(key);
    if (toggle == null || userTouched.contains(key)) return false;
    if (prefs.getBoolean(key, !value) == value && toggle.isChecked() == value) return false;
    updatingFromServer = true;
    prefs.edit().putBoolean(key, value).commit();
    toggle.setChecked(value);
    updatingFromServer = false;
    return true;
}
```

删除 `build()`、`buildPlaybackPanel()`、`buildLanguageGroup()`、`refreshCheckRows()`、`buildAppearancePanel()`、`addSwitchRow()`、`switchRow()`、`roundRect()`、`text()`、`heading()`、`subheading()`、`description()` 和自绘预览方法。保留 `syncFromServer()`、`applyServerPrefs()`、`syncLanguageToServer()`、`syncListSettingToServer()`、`currentConfig()`、`langCode()`、`langIndex()`。

- [ ] **Step 5: 运行设置测试和全量 JVM 测试**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.Task12RegressionTest :app:testDebugUnitTest
```

Expected: 全部 PASS。

- [ ] **Step 6: 提交设置迁移**

```bash
git add \
  app/src/main/res/xml/preferences.xml \
  app/src/main/res/values/arrays.xml \
  app/src/main/res/values/strings.xml \
  app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java \
  app/src/main/java/com/juying/medianest/ui/HoloTheme.java \
  app/src/test/java/com/juying/medianest/ui/Task12RegressionTest.java
git commit -m "refactor(ui): migrate settings to platform preferences"
```

---

### Task 5: 首页迁移为 ActionBar Tabs + ScrollView/GridView

**Files:**
- Create: `app/src/main/res/layout/activity_main_native.xml`
- Create: `app/src/main/res/layout/item_section.xml`
- Create: `app/src/main/res/layout/item_media_grid.xml`
- Create: `app/src/main/res/layout/item_media_row.xml`
- Create: `app/src/main/res/layout/item_library.xml`
- Create: `app/src/main/res/layout/item_continue.xml`
- Create: `app/src/main/res/values-sw640dp/dimens.xml`
- Create: `app/src/main/res/values-sw960dp/dimens.xml`
- Create: `app/src/main/res/values-sw1280dp/dimens.xml`
- Modify: `app/src/main/res/values/dimens.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/MainActivity.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/MainActivityRegressionTest.java`

**Interfaces:**
- Consumes: `PlatformActivity`、`ViewRules`、`FilterEngine`、`HomeLoadState`、`ImageLoader`、`MediaUseCases`。
- Produces:
  - `MainActivity extends PlatformActivity`
  - `configureGrid(GridView,int,int) -> void`
  - `addPosterGrid(List<MediaItem>) -> void`
  - `addPosterRow(List<MediaItem>) -> void`
  - `addLibraryRow() -> void`
  - `addContinueRow(List<MediaItem>) -> void`
  - `MediaGridAdapter extends BaseAdapter`、`MediaRowAdapter extends MediaGridAdapter`
  - `LibraryAdapter extends BaseAdapter`、`ContinueAdapter extends BaseAdapter`

- [ ] **Step 1: 写失败的首页原生布局测试**

在 `MainActivityRegressionTest.java` 加入：

```java
@Test
public void homeUsesNativeScrollAndGridWithoutCanvasOrFocusChain() throws Exception {
    String source = source(projectRoot().resolve(
            "app/src/main/java/com/juying/medianest/ui/MainActivity.java"));
    assertTrue(source.contains("extends PlatformActivity"));
    assertTrue(source.contains("setContentView(R.layout.activity_main_native);"));
    assertTrue(source.contains("new GridView(this)"));
    assertFalse(source.contains("installActionBarInset"));
    assertFalse(source.contains("HoloFocus.linkGrid"));
    assertFalse(source.contains("UiScale.fromDp"));

    Document layout = xml(projectRoot().resolve("app/src/main/res/layout/activity_main_native.xml"));
    assertEquals("ScrollView", layout.getDocumentElement().getTagName());
    assertEquals("match_parent", layout.getDocumentElement().getAttribute("android:layout_width"));
    assertFalse(layout.getDocumentElement().getTagName().contains("DesignCanvasLayout"));
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.MainActivityRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建原生首页布局**

创建 `app/src/main/res/layout/activity_main_native.xml`：

```xml
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/content_scroll"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:fillViewport="false"
    android:scrollbars="vertical">
    <LinearLayout
        android:id="@+id/content_list"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:paddingLeft="@dimen/native_page_padding"
        android:paddingRight="@dimen/native_page_padding"
        android:paddingBottom="@dimen/native_page_padding" />
</ScrollView>
```

创建 `app/src/main/res/layout/item_section.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/section_root"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:paddingTop="16dp"
    android:paddingBottom="8dp">
    <TextView
        android:id="@+id/section_title"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_weight="1"
        android:textSize="20sp"
        android:textStyle="bold" />
    <Button
        android:id="@+id/section_more"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:minWidth="88dp"
        android:text="@string/view_details"
        android:visibility="gone" />
</LinearLayout>
```

创建 `app/src/main/res/layout/item_media_grid.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/card_root"
    android:layout_width="@dimen/native_card_w"
    android:layout_height="@dimen/native_card_h"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:clickable="true"
    android:orientation="vertical">
    <ImageView
        android:id="@+id/card_image"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:scaleType="fitCenter" />
    <TextView
        android:id="@+id/card_title"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:gravity="center"
        android:maxLines="1"
        android:textSize="14sp" />
    <TextView
        android:id="@+id/card_subtitle"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:gravity="center"
        android:maxLines="1"
        android:textSize="12sp" />
    <TextView
        android:id="@+id/card_rating"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="start"
        android:textSize="12sp"
        android:visibility="gone" />
    <ImageView
        android:id="@+id/card_watched"
        android:layout_width="24dp"
        android:layout_height="24dp"
        android:layout_gravity="start"
        android:src="@android:drawable/checkbox_on_background"
        android:visibility="gone" />
    <LinearLayout
        android:id="@+id/quality_badges"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="end"
        android:orientation="horizontal" />
</LinearLayout>
```

创建 `app/src/main/res/layout/item_media_row.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/card_root"
    android:layout_width="match_parent"
    android:layout_height="@dimen/native_row_h"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:clickable="true"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:padding="8dp">
    <ImageView
        android:id="@+id/card_image"
        android:layout_width="96dp"
        android:layout_height="54dp"
        android:scaleType="fitCenter" />
    <LinearLayout
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_weight="1"
        android:layout_marginLeft="16dp"
        android:orientation="vertical">
        <TextView
            android:id="@+id/card_title"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="1"
            android:textSize="16sp" />
        <TextView
            android:id="@+id/card_subtitle"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="1"
            android:textSize="13sp" />
    </LinearLayout>
    <LinearLayout
        android:id="@+id/quality_badges"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginLeft="8dp"
        android:orientation="horizontal" />
</LinearLayout>
```

创建 `app/src/main/res/layout/item_library.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/lib_root"
    android:layout_width="@dimen/native_library_w"
    android:layout_height="@dimen/native_library_h"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:clickable="true"
    android:orientation="vertical">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:orientation="horizontal">
        <ImageView android:id="@+id/lib_img1" android:layout_width="0dp" android:layout_height="match_parent" android:layout_weight="1" android:scaleType="centerCrop" />
        <ImageView android:id="@+id/lib_img2" android:layout_width="0dp" android:layout_height="match_parent" android:layout_weight="1" android:scaleType="centerCrop" />
        <ImageView android:id="@+id/lib_img3" android:layout_width="0dp" android:layout_height="match_parent" android:layout_weight="1" android:scaleType="centerCrop" />
        <ImageView android:id="@+id/lib_img4" android:layout_width="0dp" android:layout_height="match_parent" android:layout_weight="1" android:scaleType="centerCrop" />
    </LinearLayout>
    <TextView
        android:id="@+id/lib_name"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:maxLines="1"
        android:textSize="15sp" />
</LinearLayout>
```

创建 `app/src/main/res/layout/item_continue.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/continue_root"
    android:layout_width="@dimen/native_continue_w"
    android:layout_height="@dimen/native_continue_h"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:clickable="true"
    android:orientation="vertical">
    <FrameLayout
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1">
        <ImageView
            android:id="@+id/continue_image"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:scaleType="fitCenter" />
        <ProgressBar
            android:id="@+id/continue_progress"
            style="?android:attr/progressBarStyleHorizontal"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_gravity="bottom" />
    </FrameLayout>
    <TextView
        android:id="@+id/continue_title"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:maxLines="1"
        android:textSize="15sp" />
    <TextView
        android:id="@+id/continue_subtitle"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:maxLines="1"
        android:textSize="12sp" />
</LinearLayout>
```

- [ ] **Step 4: 添加原生 dp 尺寸与资源限定符**

在 `values/dimens.xml` 追加默认电视尺寸：

```xml
    <dimen name="native_page_padding">24dp</dimen>
    <dimen name="native_card_w">120dp</dimen>
    <dimen name="native_card_h">196dp</dimen>
    <dimen name="native_row_h">88dp</dimen>
    <dimen name="native_library_w">180dp</dimen>
    <dimen name="native_library_h">120dp</dimen>
    <dimen name="native_continue_w">180dp</dimen>
    <dimen name="native_continue_h">132dp</dimen>
```

创建 `values-sw640dp/dimens.xml`：

```xml
<resources>
    <dimen name="native_page_padding">24dp</dimen>
    <dimen name="native_card_w">120dp</dimen>
    <dimen name="native_card_h">196dp</dimen>
    <dimen name="native_row_h">88dp</dimen>
    <dimen name="native_library_w">180dp</dimen>
    <dimen name="native_library_h">120dp</dimen>
    <dimen name="native_continue_w">180dp</dimen>
    <dimen name="native_continue_h">132dp</dimen>
</resources>
```

创建 `values-sw960dp/dimens.xml`：

```xml
<resources>
    <dimen name="native_page_padding">32dp</dimen>
    <dimen name="native_card_w">160dp</dimen>
    <dimen name="native_card_h">256dp</dimen>
    <dimen name="native_row_h">104dp</dimen>
    <dimen name="native_library_w">240dp</dimen>
    <dimen name="native_library_h">160dp</dimen>
    <dimen name="native_continue_w">240dp</dimen>
    <dimen name="native_continue_h">176dp</dimen>
</resources>
```

创建 `values-sw1280dp/dimens.xml`：

```xml
<resources>
    <dimen name="native_page_padding">40dp</dimen>
    <dimen name="native_card_w">200dp</dimen>
    <dimen name="native_card_h">312dp</dimen>
    <dimen name="native_row_h">120dp</dimen>
    <dimen name="native_library_w">300dp</dimen>
    <dimen name="native_library_h">200dp</dimen>
    <dimen name="native_continue_w">300dp</dimen>
    <dimen name="native_continue_h">216dp</dimen>
</resources>
```

- [ ] **Step 5: 切换首页基类和布局，删除画布依赖**

将 `MainActivity` 改为 `extends PlatformActivity`，`onCreate()` 中保留现有初始化顺序，只把布局改为：

```java
setContentView(R.layout.activity_main_native);
store = App.from(this).config();
contentList = (LinearLayout) findViewById(R.id.content_list);
contentScroll = (ScrollView) findViewById(R.id.content_scroll);
imageLoader = new ImageLoader(this);
setupActionBar();
```

删除 `installActionBarInset()` 调用。`contentWidthDp()` 改为：

```java
private int contentWidthDp() {
    android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
    int width = contentList.getWidth();
    if (width <= 0) width = dm.widthPixels;
    int available = width - contentList.getPaddingLeft() - contentList.getPaddingRight();
    return Math.max(0, Math.round(available / dm.density));
}
```

- [ ] **Step 6: 用 GridView 替换手工网格和焦点链**

`addPosterGrid()` 改为：

```java
private void addPosterGrid(List<MediaItem> items) {
    int view = savedView();
    int columns = ViewRules.columnsFor(contentWidthDp(), view, savedColumns());
    GridView grid = new GridView(this);
    grid.setNumColumns(columns);
    grid.setHorizontalSpacing(dp(ViewRules.GRID_GAP_DP));
    grid.setVerticalSpacing(dp(ViewRules.GRID_GAP_DP));
    grid.setStretchMode(GridView.NO_STRETCH);
    grid.setColumnWidth(getResources().getDimensionPixelSize(R.dimen.native_card_w));
    grid.setAdapter(view == ViewRules.VIEW_LIST
            ? new MediaRowAdapter(items) : new MediaGridAdapter(items));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = dp(ViewRules.GRID_GAP_DP);
    contentList.addView(grid, lp);
    configureGrid(grid, columns, view == ViewRules.VIEW_LIST
            ? R.dimen.native_row_h : R.dimen.native_card_h);
    if (items.isEmpty()) contentList.addView(buildEmptyView());
}

private int dp(float value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
}

private void configureGrid(final GridView grid, final int columns, final int itemHeightRes) {
    grid.post(new Runnable() {
        public void run() {
            int rows = (grid.getCount() + columns - 1) / columns;
            int spacing = dp(ViewRules.GRID_GAP_DP);
            int height = rows * getResources().getDimensionPixelSize(itemHeightRes)
                    + Math.max(0, rows - 1) * spacing;
            ViewGroup.LayoutParams lp = grid.getLayoutParams();
            lp.height = height;
            grid.setLayoutParams(lp);
        }
    });
}
```

在 `MainActivity` 中加入四个完整 adapter：

```java
private final class MediaGridAdapter extends BaseAdapter {
    private final List<MediaItem> items;
    private final int layoutRes;

    MediaGridAdapter(List<MediaItem> items) { this(items, R.layout.item_media_grid); }
    MediaGridAdapter(List<MediaItem> items, int layoutRes) {
        this.items = items;
        this.layoutRes = layoutRes;
    }
    public int getCount() { return items.size(); }
    public Object getItem(int position) { return items.get(position); }
    public long getItemId(int position) { return position; }
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView == null
                ? LayoutInflater.from(MainActivity.this).inflate(layoutRes, parent, false)
                : convertView;
        final MediaItem media = items.get(position);
        ImageView image = (ImageView) row.findViewById(R.id.card_image);
        imageLoader.clear(image);
        if (media.posterPath != null && media.posterPath.length() > 0) {
            imageLoader.load(api.imageUrl(cfg, media.posterPath, 400), image,
                    api.authorizationHeader(cfg));
        }
        ((TextView) row.findViewById(R.id.card_title)).setText(media.title);
        ((TextView) row.findViewById(R.id.card_subtitle)).setText(posterSubtitle(media));
        TextView rating = (TextView) row.findViewById(R.id.card_rating);
        rating.setVisibility(media.voteAverage > 0 && displayPref("score", true) ? View.VISIBLE : View.GONE);
        rating.setText(media.voteAverage > 0
                ? String.format(java.util.Locale.US, "%.1f", media.voteAverage) : "");
        ImageView watched = (ImageView) row.findViewById(R.id.card_watched);
        watched.setVisibility(media.watched && displayPref("watched", false) ? View.VISIBLE : View.GONE);
        addQualityBadges((LinearLayout) row.findViewById(R.id.quality_badges), media);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openItem(media); }
        });
        return row;
    }
}

private final class MediaRowAdapter extends MediaGridAdapter {
    MediaRowAdapter(List<MediaItem> items) { super(items, R.layout.item_media_row); }
}

private final class LibraryAdapter extends BaseAdapter {
    private final List<Library> items;
    LibraryAdapter(List<Library> items) { this.items = items; }
    public int getCount() { return items.size(); }
    public Object getItem(int position) { return items.get(position); }
    public long getItemId(int position) { return position; }
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView == null
                ? LayoutInflater.from(MainActivity.this).inflate(R.layout.item_library, parent, false)
                : convertView;
        final Library library = items.get(position);
        ImageView[] images = {
                (ImageView) row.findViewById(R.id.lib_img1),
                (ImageView) row.findViewById(R.id.lib_img2),
                (ImageView) row.findViewById(R.id.lib_img3),
                (ImageView) row.findViewById(R.id.lib_img4)
        };
        List<String> paths = new ArrayList<String>(library.posters);
        List<MediaItem> inLibrary = filterByLibrary(allItems, library.guid);
        for (int i = 0; i < inLibrary.size() && paths.size() < images.length; i++) {
            String path = inLibrary.get(i).posterPath;
            if (path != null && path.length() > 0 && !paths.contains(path)) paths.add(path);
        }
        for (int i = 0; i < images.length; i++) {
            imageLoader.clear(images[i]);
            if (i < paths.size()) {
                imageLoader.load(api.imageUrl(cfg, paths.get(i), 300), images[i],
                        api.authorizationHeader(cfg));
            }
        }
        ((TextView) row.findViewById(R.id.lib_name)).setText(library.name);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { selectCategory("lib:" + library.guid); }
        });
        return row;
    }
}

private final class ContinueAdapter extends BaseAdapter {
    private final List<MediaItem> items;
    ContinueAdapter(List<MediaItem> items) { this.items = items; }
    public int getCount() { return items.size(); }
    public Object getItem(int position) { return items.get(position); }
    public long getItemId(int position) { return position; }
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView == null
                ? LayoutInflater.from(MainActivity.this).inflate(R.layout.item_continue, parent, false)
                : convertView;
        final MediaItem media = items.get(position);
        ImageView image = (ImageView) row.findViewById(R.id.continue_image);
        imageLoader.clear(image);
        imageLoader.load(api.imageUrl(cfg, media.posterPath, 640), image,
                api.authorizationHeader(cfg));
        String subtitle = "";
        if (media.seasonCount > 0 || media.episodeCount > 0) {
            subtitle = getString(R.string.season_label, media.seasonCount) + " · "
                    + getString(R.string.episode_label, media.episodeCount);
        }
        ((TextView) row.findViewById(R.id.continue_title)).setText(media.title);
        ((TextView) row.findViewById(R.id.continue_subtitle)).setText(subtitle);
        ProgressBar progress = (ProgressBar) row.findViewById(R.id.continue_progress);
        progress.setMax(100);
        progress.setProgress(media.progressPercent);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openPlayer(media); }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            public boolean onLongClick(View v) {
                showContinueActions(media);
                return true;
            }
        });
        row.setOnKeyListener(new View.OnKeyListener() {
            public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (TvKeys.isMenu(keyCode) && event.getAction() == KeyEvent.ACTION_DOWN) {
                    showContinueActions(media);
                    return true;
                }
                return false;
            }
        });
        return row;
    }
}
```

`addPosterRow()`、`addLibraryRow()`、`addContinueRow()` 保持原业务回调，将横向 `HorizontalScrollView` 替换为独立 `GridView`：分别 `setAdapter(new MediaGridAdapter(items))`、`setAdapter(new LibraryAdapter(libraries))`、`setAdapter(new ContinueAdapter(cont))`，列数使用 `ViewRules.columnsFor(contentWidthDp(), ViewRules.VIEW_VERTICAL, ViewRules.COLUMNS_AUTO)`，并调用 `configureGrid()` 计算高度。`addSection()` inflate `R.layout.item_section`；“更多”使用平台 `Button`。所有 adapter 都删除 `setNextFocus*Id` 和 `HoloFocus` 调用。

`buildEmptyView()` 和 `addWatchedMark()` 改为平台实现：

```java
private View buildEmptyView() {
    TextView empty = new TextView(this);
    empty.setText(R.string.no_data);
    empty.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16);
    empty.setPadding(dp(16), dp(24), dp(16), dp(24));
    empty.setFocusable(false);
    return empty;
}
```

删除 `addWatchedMark()`；已观看标记由 `item_media_grid.xml` 的 `card_watched` 和 adapter 控制，不再使用 `GradientDrawable`、`HoloWidgets` 或 `UiScale`。

- [ ] **Step 7: 将筛选、排序、布局和继续观看菜单改为系统列表**

继续观看长按或 Menu 键调用：

```java
private void showContinueActions(final MediaItem item) {
    String[] actions = {
            getString(R.string.continue_play),
            getString(R.string.play_from_start),
            getString(R.string.view_details),
            getString(R.string.remove_from_continue),
            getString(R.string.mark_watched),
            getString(item.favorite ? R.string.unfavorite : R.string.favorite)
    };
    new AlertDialog.Builder(this)
            .setTitle(item.displayTitle())
            .setItems(actions, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    if (which == 0) openPlayer(item);
                    else if (which == 1) {
                        MediaItem copy = MediaItem.fromJson(item.toJson());
                        copy.resumeSeconds = 0;
                        copy.playbackPositionSec = 0;
                        openPlayer(copy);
                    } else if (which == 2) openItem(item);
                    else if (which == 3) api.reportProgress(cfg, item, 0, false);
                    else if (which == 4) api.setWatched(cfg, item.guid, true);
                    else api.setFavorite(cfg, item.guid, !item.favorite);
                    reconcileContinueAction(currentCategory, which == 4,
                            which == 5 ? !item.favorite : item.favorite);
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
}
```

筛选/排序/布局对话框使用 `AlertDialog.Builder.setSingleChoiceItems()`，保留现有 `FilterEngine`、`sortField`、`sortAscending`、`saveView()`、`saveColumns()` 和 `refreshContent()` 调用；删除 `filterDialogRoot`、`filterBarViews`、`filterRowFirstViews`、`gridRows`、`attachRemoteFocus()`、`linkHorizontal()`、`linkDialogFocus()`、`bindGridFocus()`、`centerGridFocus()`。

- [ ] **Step 8: 运行首页测试、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.MainActivityRegressionTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 9: 提交首页迁移**

```bash
git add \
  app/src/main/res/layout/activity_main_native.xml \
  app/src/main/res/layout/item_section.xml \
  app/src/main/res/layout/item_media_grid.xml \
  app/src/main/res/layout/item_media_row.xml \
  app/src/main/res/layout/item_library.xml \
  app/src/main/res/layout/item_continue.xml \
  app/src/main/res/values/dimens.xml \
  app/src/main/res/values-sw640dp/dimens.xml \
  app/src/main/res/values-sw960dp/dimens.xml \
  app/src/main/res/values-sw1280dp/dimens.xml \
  app/src/main/java/com/juying/medianest/ui/MainActivity.java \
  app/src/test/java/com/juying/medianest/ui/MainActivityRegressionTest.java
git commit -m "refactor(ui): migrate home to native tabs and grids"
```

---

### Task 6: 详情页迁移为平台 ScrollView/Button/GridView

**Files:**
- Create: `app/src/main/res/layout/activity_detail_native.xml`
- Create: `app/src/main/res/layout/item_episode.xml`
- Create: `app/src/main/res/layout/item_person.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/DetailActivity.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/DetailHoloRegressionTest.java`

**Interfaces:**
- Consumes: `PlatformActivity`、`MediaUseCases`、`ImageLoader`、`DetailState`、`SubtitleAdjustPolicy` 不参与本页。
- Produces:
  - `DetailActivity extends PlatformActivity`
  - `buildUi() -> void`
  - `renderEpisodeCards(List<MediaItem>) -> void`
  - `appendCastSection(List<Person>) -> void`
  - `showTrackDialog(boolean) -> void`
  - `EpisodeAdapter extends BaseAdapter`、`PersonAdapter extends BaseAdapter`

- [ ] **Step 1: 写失败的详情原生契约测试**

将 `DetailHoloRegressionTest.java` 替换为以下守卫，同时保留 `seasonLoaderUsesFallbackEpisodeNumberForContinueSelection`：

```java
@Test
public void detailUsesNativeLayoutButtonsAndGrids() throws Exception {
    String source = source(projectRoot().resolve(
            "app/src/main/java/com/juying/medianest/ui/DetailActivity.java"));
    assertTrue(source.contains("extends PlatformActivity"));
    assertTrue(source.contains("setContentView(R.layout.activity_detail_native);"));
    assertTrue(source.contains("episodeGrid = (GridView) findViewById(R.id.detail_episodes);"));
    assertTrue(source.contains("castGrid = (GridView) findViewById(R.id.detail_cast);"));
    assertFalse(source.contains("new GridView(this)"));
    assertFalse(source.contains("HoloWidgets"));
    assertFalse(source.contains("UiScale"));
    assertFalse(source.contains("configureEpisodeFocus"));
    assertFalse(source.contains("configureCastFocus"));

    Document layout = xml(projectRoot().resolve("app/src/main/res/layout/activity_detail_native.xml"));
    assertEquals("ScrollView", layout.getDocumentElement().getTagName());
    assertNotNull(named(layout, "Button", "detail_play"));
    assertNotNull(named(layout, "Button", "detail_favorite"));
    assertNotNull(named(layout, "Button", "detail_watched"));
    assertNotNull(named(layout, "GridView", "detail_episodes"));
    assertNotNull(named(layout, "GridView", "detail_cast"));
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.DetailHoloRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建详情原生布局**

创建 `app/src/main/res/layout/activity_detail_native.xml`：

```xml
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/detail_scroll"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:fillViewport="true">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="@dimen/native_page_padding">
        <ImageView
            android:id="@+id/detail_logo"
            android:layout_width="match_parent"
            android:layout_height="120dp"
            android:scaleType="fitStart"
            android:visibility="gone" />
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="horizontal">
            <ImageView
                android:id="@+id/detail_poster"
                android:layout_width="160dp"
                android:layout_height="240dp"
                android:scaleType="fitCenter"
                android:visibility="gone" />
            <LinearLayout
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:layout_marginLeft="24dp"
                android:orientation="vertical">
                <TextView
                    android:id="@+id/detail_title"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:ellipsize="end"
                    android:maxLines="2"
                    android:textSize="24sp"
                    android:textStyle="bold" />
                <TextView
                    android:id="@+id/detail_subtitle"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:textSize="16sp" />
                <LinearLayout
                    android:id="@+id/detail_meta"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="8dp"
                    android:orientation="horizontal" />
                <LinearLayout
                    android:id="@+id/detail_badges"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="8dp"
                    android:orientation="horizontal" />
            </LinearLayout>
        </LinearLayout>
        <TextView
            android:id="@+id/detail_overview"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:ellipsize="end"
            android:maxLines="5"
            android:textSize="15sp" />
        <LinearLayout
            android:id="@+id/detail_progress_row"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="12dp"
            android:gravity="center_vertical"
            android:orientation="horizontal">
            <ProgressBar
                android:id="@+id/detail_progress"
                style="?android:attr/progressBarStyleHorizontal"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1" />
            <TextView
                android:id="@+id/detail_progress_label"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginLeft="12dp"
                android:textSize="13sp" />
        </LinearLayout>
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:orientation="horizontal">
            <Button
                android:id="@+id/detail_play"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:text="@string/play_episode" />
            <Button
                android:id="@+id/detail_favorite"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginLeft="8dp"
                android:text="@string/favorite" />
            <Button
                android:id="@+id/detail_watched"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginLeft="8dp"
                android:text="@string/detail_watched" />
        </LinearLayout>
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="8dp"
            android:orientation="horizontal">
            <Button
                android:id="@+id/detail_subtitle_dropdown"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:text="@string/subtitle" />
            <Button
                android:id="@+id/detail_audio_dropdown"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:layout_marginLeft="8dp"
                android:text="@string/audio" />
            <Button
                android:id="@+id/detail_view_cards"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginLeft="8dp"
                android:text="@string/episodes" />
            <Button
                android:id="@+id/detail_view_list"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginLeft="8dp"
                android:text="@string/view_details" />
        </LinearLayout>
        <TextView
            android:id="@+id/detail_episode_header"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:textSize="18sp"
            android:textStyle="bold" />
        <GridView
            android:id="@+id/detail_episodes"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:horizontalSpacing="12dp"
            android:verticalSpacing="12dp"
            android:numColumns="3"
            android:stretchMode="columnWidth" />
        <TextView
            android:id="@+id/detail_cast_header"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:textSize="18sp"
            android:textStyle="bold" />
        <GridView
            android:id="@+id/detail_cast"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:horizontalSpacing="12dp"
            android:verticalSpacing="12dp"
            android:numColumns="4"
            android:stretchMode="columnWidth" />
    </LinearLayout>
</ScrollView>
```

创建 `app/src/main/res/layout/item_episode.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:clickable="true"
    android:orientation="vertical"
    android:padding="4dp">
    <ImageView
        android:id="@+id/ep_image"
        android:layout_width="match_parent"
        android:layout_height="108dp"
        android:scaleType="fitCenter" />
    <TextView
        android:id="@+id/ep_title"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:maxLines="2"
        android:textSize="14sp" />
    <TextView
        android:id="@+id/ep_rating"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:textSize="12sp" />
</LinearLayout>
```

创建 `app/src/main/res/layout/item_person.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:clickable="true"
    android:gravity="center_horizontal"
    android:orientation="vertical"
    android:padding="4dp">
    <ImageView
        android:id="@+id/person_image"
        android:layout_width="96dp"
        android:layout_height="144dp"
        android:scaleType="fitCenter" />
    <TextView
        android:id="@+id/person_name"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:gravity="center"
        android:maxLines="1"
        android:textSize="14sp" />
    <TextView
        android:id="@+id/person_role"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:gravity="center"
        android:maxLines="1"
        android:textSize="12sp" />
</LinearLayout>
```

- [ ] **Step 4: 替换详情 UI 骨架，保留数据与播放方法**

将类声明改为 `extends PlatformActivity`。`buildUi()` 只 inflate `R.layout.activity_detail_native` 并绑定现有字段：

```java
private void buildUi() {
    setContentView(R.layout.activity_detail_native);
    scroll = (ScrollView) findViewById(R.id.detail_scroll);
    logo = (ImageView) findViewById(R.id.detail_logo);
    posterView = (ImageView) findViewById(R.id.detail_poster);
    titleText = (TextView) findViewById(R.id.detail_title);
    subtitleText = (TextView) findViewById(R.id.detail_subtitle);
    metaRow = (LinearLayout) findViewById(R.id.detail_meta);
    badgeRow = (LinearLayout) findViewById(R.id.detail_badges);
    overview = (TextView) findViewById(R.id.detail_overview);
    progressRow = (LinearLayout) findViewById(R.id.detail_progress_row);
    progressLabel = (TextView) findViewById(R.id.detail_progress_label);
    playButton = (Button) findViewById(R.id.detail_play);
    collectButton = (Button) findViewById(R.id.detail_favorite);
    watchButton = (Button) findViewById(R.id.detail_watched);
    subValue = (Button) findViewById(R.id.detail_subtitle_dropdown);
    audioValue = (Button) findViewById(R.id.detail_audio_dropdown);
    episodeGrid = (GridView) findViewById(R.id.detail_episodes);
    castGrid = (GridView) findViewById(R.id.detail_cast);
    enableActionBar(true);

    playButton.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { playMain(); }
    });
    collectButton.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { toggleFavorite(); }
    });
    watchButton.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { toggleWatched(); }
    });
    subValue.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { showTrackDialog(true); }
    });
    audioValue.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { showTrackDialog(false); }
    });
    findViewById(R.id.detail_view_cards).setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { episodeViewMode = 0; renderEpisodeCards(episodes); }
    });
    findViewById(R.id.detail_view_list).setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) { episodeViewMode = 1; renderEpisodeCards(episodes); }
    });
}
```

将字段 `playPill`、`collectIcon`、`watchIcon`、`playIcon` 删除，改用 `Button playButton`、`Button collectButton`、`Button watchButton`。`updatePlayLabel()` 调用 `playButton.setText(label)`；`refreshCollectIcon()` 调用 `collectButton.setText(item.favorite ? "已收藏" : "收藏")`；`refreshWatchIcon()` 调用 `watchButton.setText(item.watched ? "已看" : "标记已看")`。

保留的 `px()` 和 `text()` 改为原生 dp/sp：

```java
private int px(int designPx) {
    return Math.round((designPx / 2f) * getResources().getDisplayMetrics().density);
}

private TextView text(String value, int designSp, boolean primary, boolean bold) {
    TextView view = new TextView(this);
    view.setText(value);
    view.setTextAppearance(this, primary
            ? android.R.style.TextAppearance_Holo_Large
            : android.R.style.TextAppearance_Holo_Medium);
    view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, designSp / 2f);
    if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
    return view;
}
```

`renderMeta()` 中删除 `score.setTextColor(HoloWidgets.color(...))`，让平台主题决定文字颜色；`renderBadges()` 删除图标的 `setColorFilter(...)`；`addBadge()` 改为 `TextView b = Ui.qualityBadge(this, label);` 并使用 `px()` 计算内边距；`loadImages()` 删除 `applyGradientScrim()`/`applySolidScrim()` 调用，保留图片加载和 URL 逻辑。

`onCreate()` 中把 `playPill.requestFocus()` 改为 `playButton.post(new Runnable() { public void run() { playButton.requestFocus(); } });`。

- [ ] **Step 5: 用 GridView adapter 替换季集、选集和人物卡片**

`renderEpisodeCards()` 改为：

```java
private void renderEpisodeCards(List<MediaItem> values) {
    episodeGrid.setNumColumns(episodeViewMode == 0 ? 3 : 1);
    episodeGrid.setAdapter(new EpisodeAdapter(values));
    configureGridHeight(episodeGrid, episodeViewMode == 0 ? 3 : 1,
            episodeViewMode == 0 ? 176 : 96);
}

private void configureGridHeight(final GridView grid, final int columns, final int rowHeightDp) {
    grid.post(new Runnable() {
        public void run() {
            int rows = (grid.getCount() + columns - 1) / columns;
            int spacing = Math.round(12 * getResources().getDisplayMetrics().density);
            int height = rows * Math.round(rowHeightDp * getResources().getDisplayMetrics().density)
                    + Math.max(0, rows - 1) * spacing;
            ViewGroup.LayoutParams lp = grid.getLayoutParams();
            lp.height = height;
            grid.setLayoutParams(lp);
        }
    });
}
```

在 `DetailActivity` 中加入完整 adapter：

```java
private final class EpisodeAdapter extends BaseAdapter {
    private final List<MediaItem> items;
    EpisodeAdapter(List<MediaItem> items) { this.items = items; }
    public int getCount() { return items.size(); }
    public Object getItem(int position) { return items.get(position); }
    public long getItemId(int position) { return position; }
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView == null
                ? LayoutInflater.from(DetailActivity.this).inflate(R.layout.item_episode, parent, false)
                : convertView;
        final MediaItem episode = items.get(position);
        ImageView image = (ImageView) row.findViewById(R.id.ep_image);
        imageLoader.clear(image);
        imageLoader.load(api.imageUrl(cfg, episode.posterPath, 400), image,
                api.authorizationHeader(cfg));
        String title = episode.episodeCount > 0
                ? getString(R.string.episode_label, episode.episodeCount) + " · " + episode.title
                : episode.displayTitle();
        ((TextView) row.findViewById(R.id.ep_title)).setText(title);
        TextView rating = (TextView) row.findViewById(R.id.ep_rating);
        rating.setVisibility(episode.voteAverage > 0 ? View.VISIBLE : View.GONE);
        rating.setText(episode.voteAverage > 0
                ? String.format(java.util.Locale.US, "%.1f", episode.voteAverage) : "");
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openEpisode(episode); }
        });
        return row;
    }
}

private final class PersonAdapter extends BaseAdapter {
    private final List<Person> items;
    PersonAdapter(List<Person> items) { this.items = items; }
    public int getCount() { return items.size(); }
    public Object getItem(int position) { return items.get(position); }
    public long getItemId(int position) { return position; }
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView == null
                ? LayoutInflater.from(DetailActivity.this).inflate(R.layout.item_person, parent, false)
                : convertView;
        final Person person = items.get(position);
        ImageView image = (ImageView) row.findViewById(R.id.person_image);
        imageLoader.clear(image);
        image.setImageResource(R.drawable.default_img_person);
        if (person.profilePath != null && person.profilePath.length() > 0) {
            imageLoader.load(api.imageUrl(cfg, person.profilePath, 200), image,
                    api.authorizationHeader(cfg));
        }
        ((TextView) row.findViewById(R.id.person_name)).setText(person.name);
        ((TextView) row.findViewById(R.id.person_role)).setText(person.role);
        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { PersonDetailActivity.start(DetailActivity.this, person); }
        });
        return row;
    }
}
```

`appendCastSection()` 保留异步读取和迟到回调保护，改为：

```java
private void appendCastSection() {
    if (isLive() || item == null || item.guid == null || item.guid.length() == 0) return;
    castGrid.setVisibility(View.GONE);
    final String itemGuid = item.guid;
    new Thread(new Runnable() {
        public void run() {
            List<Person> people = new ArrayList<Person>();
            try {
                people = api.listPersons(cfg, itemGuid);
            } catch (Throwable t) {
                L.w("Detail", "演职人员读取失败：" + t.getMessage());
            }
            final List<Person> result = people;
            runOnUiThread(new Runnable() {
                public void run() {
                    if (isFinishing() || result.isEmpty()) return;
                    ((TextView) findViewById(R.id.detail_cast_header)).setText("演职人员");
                    castGrid.setAdapter(new PersonAdapter(result));
                    castGrid.setVisibility(View.VISIBLE);
                    configureGridHeight(castGrid, 4, 180);
                }
            });
        }
    }, "fntv-persons").start();
}
```

删除 `buildStandardLayout()`、`buildSeasonLayout()`、`buildButtonsRow()`、`circleButton()`、`refreshPill()`、`applyGradientScrim()`、`applySolidScrim()`、`buildSeasonCard()`、`buildViewSwitcher()`、`switcherIcon()`、`configureEpisodeGrid()`、`configureEpisodeFocus()`、`configureActionFocus()`、`renderEpisodeNumbers()`、`buildEpisodeCard()`、`buildDropdown()`、`fillCastSection()`、`configureCastFocus()`、`buildPersonCard()`、`setGridFocused()`、`ensureVisible()` 及所有焦点 ID 常量。

`renderProgress()` 改为设置 `ProgressBar`：

```java
progressRow.setVisibility(View.VISIBLE);
ProgressBar bar = (ProgressBar) findViewById(R.id.detail_progress);
bar.setMax(1000);
bar.setProgress((int) (item.resumeFraction * 1000));
progressLabel.setText(durationText(item.resumeSeconds) + " / " + durationText(item.durationSeconds));
```

如果 `MediaItem` 没有 `resumeFraction`，使用现有字段计算：

```java
int progress = item.durationSeconds > 0
        ? (int) Math.max(0, Math.min(1000, item.resumeSeconds * 1000L / item.durationSeconds))
        : 0;
bar.setProgress(progress);
```

- [ ] **Step 6: 将简介和轨道选择改为系统 AlertDialog**

简介点击：

```java
new AlertDialog.Builder(this)
        .setTitle(R.string.detail_overview)
        .setMessage(item.overview == null || item.overview.length() == 0 ? "暂无简介" : item.overview)
        .setPositiveButton(R.string.close, null)
        .show();
```

`showTrackDialog(final boolean subtitle)` 保留现有轨道列表和选中 guid，只把构建方式改为：

```java
private void showTrackDialog(final boolean subtitle) {
    final List<String> labels = new ArrayList<String>();
    final List<String> guids = new ArrayList<String>();
    if (subtitle) {
        labels.add("关闭");
        guids.add("");
        for (SubtitleTrack track : subTracks) {
            labels.add(track.displayName());
            guids.add(track.guid);
        }
    } else {
        for (AudioTrack track : audioTracks) {
            labels.add(trackName(track.title, track.language));
            guids.add(track.guid);
        }
    }
    if (labels.isEmpty()) return;
    int selected = subtitle
            ? DetailState.subtitleDialogIndex(subTracks, item.subtitleGuid)
            : DetailState.audioTrackIndex(audioTracks, item.audioGuid);
    final int checked = Math.max(0, selected);
    new AlertDialog.Builder(this)
            .setTitle(subtitle ? R.string.subtitle : R.string.audio)
            .setSingleChoiceItems(labels.toArray(new String[labels.size()]), checked,
                    new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int which) {
                            if (subtitle) {
                                item.subtitleGuid = guids.get(which);
                                refreshSubtitleValue();
                            } else {
                                item.audioGuid = guids.get(which);
                                refreshAudioValue();
                            }
                            dialog.dismiss();
                        }
                    })
            .setNegativeButton(R.string.cancel, null)
            .show();
}
```

- [ ] **Step 7: 运行详情测试、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.DetailHoloRegressionTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 8: 提交详情迁移**

```bash
git add \
  app/src/main/res/layout/activity_detail_native.xml \
  app/src/main/res/layout/item_episode.xml \
  app/src/main/res/layout/item_person.xml \
  app/src/main/java/com/juying/medianest/ui/DetailActivity.java \
  app/src/test/java/com/juying/medianest/ui/DetailHoloRegressionTest.java
git commit -m "refactor(ui): migrate detail and cast to native layouts"
```

---

### Task 7: 人物页迁移为平台 ScrollView/GridView

**Files:**
- Create: `app/src/main/res/layout/activity_person_native.xml`
- Create: `app/src/test/java/com/juying/medianest/ui/PersonDetailRegressionTest.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java`

**Interfaces:**
- Consumes: Task 6 的 `item_media_grid.xml`、`PlatformActivity`、`ImageLoader`、`MediaUseCases`。
- Produces: `PersonDetailActivity extends PlatformActivity`、`appendWorks(List<MediaItem>) -> void`、`configureGridHeight(GridView,int,int) -> void`。

- [ ] **Step 1: 写失败的人物页测试**

创建 `app/src/test/java/com/juying/medianest/ui/PersonDetailRegressionTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class PersonDetailRegressionTest {
    @Test
    public void personUsesNativeScrollAndGridView() throws Exception {
        String source = read("app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java");
        assertTrue(source.contains("extends PlatformActivity"));
        assertTrue(source.contains("setContentView(R.layout.activity_person_native);"));
        assertTrue(source.contains("worksGrid = (GridView) findViewById(R.id.person_works);"));
        assertFalse(source.contains("new GridView(this)"));
        assertFalse(source.contains("RoundedClipLayout"));
        assertFalse(source.contains("HoloWidgets"));
        assertFalse(source.contains("UiScale"));

        Document layout = javax.xml.parsers.DocumentBuilderFactory.newInstance()
                .newDocumentBuilder().parse(root().resolve(
                        "app/src/main/res/layout/activity_person_native.xml").toFile());
        assertEquals("ScrollView", layout.getDocumentElement().getTagName());
        NodeList grids = layout.getElementsByTagName("GridView");
        boolean hasWorksGrid = false;
        for (int i = 0; i < grids.getLength(); i++) {
            Element grid = (Element) grids.item(i);
            if ("@+id/person_works".equals(grid.getAttribute("android:id"))) hasWorksGrid = true;
        }
        assertTrue(hasWorksGrid);
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(root().resolve(path)), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null && !Files.exists(path.resolve("settings.gradle"))) path = path.getParent();
        if (path == null) throw new AssertionError("settings.gradle not found");
        return path;
    }
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.PersonDetailRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建人物原生布局**

创建 `app/src/main/res/layout/activity_person_native.xml`：

```xml
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/person_scroll"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:fillViewport="true">
    <LinearLayout
        android:id="@+id/person_root"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="@dimen/native_page_padding">
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="horizontal">
            <ImageView
                android:id="@+id/person_poster"
                android:layout_width="160dp"
                android:layout_height="240dp"
                android:scaleType="fitCenter" />
            <LinearLayout
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:layout_marginLeft="24dp"
                android:orientation="vertical">
                <TextView
                    android:id="@+id/person_name"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:textSize="24sp"
                    android:textStyle="bold" />
                <TextView
                    android:id="@+id/person_original"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:textSize="15sp" />
                <TextView
                    android:id="@+id/person_bio"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="12dp"
                    android:textSize="15sp" />
            </LinearLayout>
        </LinearLayout>
        <TextView
            android:id="@+id/person_works_header"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:textSize="18sp"
            android:textStyle="bold" />
        <GridView
            android:id="@+id/person_works"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:horizontalSpacing="12dp"
            android:verticalSpacing="12dp"
            android:numColumns="4"
            android:stretchMode="columnWidth" />
    </LinearLayout>
</ScrollView>
```

- [ ] **Step 4: 替换人物 UI 构建，保留加载和跳转**

将类声明改为 `extends PlatformActivity`，`buildUi()` 改为：

```java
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
```

`appendWorks()` 保留标题和作品数据，改为：

```java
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
```

`configureGridHeight()` 使用 `getResources().getDimensionPixelSize(itemHeightRes)` 和 `12dp` 间距，不读取屏宽。删除 `buildWorkCard()`、`px()`、`text()`、`lp()` 和所有 `RoundedClipLayout` 用法；保留 `applyPerson()`、`loadData()`、`workMeta()`。

- [ ] **Step 5: 运行人物测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.PersonDetailRegressionTest :app:assembleDebug
```

Expected: PASS。

- [ ] **Step 6: 提交人物页迁移**

```bash
git add \
  app/src/main/res/layout/activity_person_native.xml \
  app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java \
  app/src/test/java/com/juying/medianest/ui/PersonDetailRegressionTest.java
git commit -m "refactor(ui): migrate person details to native grid"
```

---

### Task 8: 搜索迁移为 EditText + 系统 IME + ListView/GridView

**Files:**
- Create: `app/src/main/res/layout/activity_search_native.xml`
- Modify: `app/src/main/res/layout/item_search_history.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/OfficialSearchRegressionTest.java`

**Interfaces:**
- Consumes: `PlatformActivity`、`SearchPolicy`、`ImageLoader`、现有 260ms 防抖和 `searchSeq`。
- Produces:
  - `OfficialSearchActivity extends PlatformActivity`
  - `bindInput() -> void`
  - `requestSearch() -> void`
  - `applyResults(List<MediaItem>) -> void`
  - `HistoryAdapter extends ArrayAdapter<String>`
  - `ResultAdapter extends BaseAdapter`

- [ ] **Step 1: 写失败的搜索原生契约测试**

保留 `OfficialSearchRegressionTest.java` 末尾现有 helper，将测试方法替换为：

```java
@Test
public void searchUsesEditTextSystemImeAndNativeLists() throws Exception {
    String source = activitySource();
    assertTrue(source.contains("extends PlatformActivity"));
    assertTrue(source.contains("setContentView(R.layout.activity_search_native);"));
    assertTrue(source.contains("EditText imeInput"));
    assertTrue(source.contains("InputMethodManager"));
    assertTrue(source.contains("new TextWatcher()"));
    assertTrue(source.contains("ListView"));
    assertTrue(source.contains("GridView"));
    assertFalse(source.contains("KeyAdapter"));
    assertFalse(source.contains("search_keyboard"));
    assertFalse(source.contains("HoloFocus"));
    assertFalse(source.contains("GridNavigation"));
    assertFalse(source.contains("HoloWidgets"));
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OfficialSearchRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建搜索原生布局**

创建 `app/src/main/res/layout/activity_search_native.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="@dimen/native_page_padding">
    <EditText
        android:id="@+id/search_input"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:hint="@string/search_hint"
        android:imeOptions="actionSearch"
        android:inputType="text"
        android:maxLength="40"
        android:singleLine="true"
        android:textSize="18sp" />
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="8dp"
        android:orientation="horizontal">
        <Button
            android:id="@+id/search_clear"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="清空" />
        <Button
            android:id="@+id/search_clear_history"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginLeft="8dp"
            android:text="清空历史" />
    </LinearLayout>
    <ListView
        android:id="@+id/search_history"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:layout_marginTop="12dp" />
    <TextView
        android:id="@+id/search_count"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:textSize="15sp"
        android:visibility="gone" />
    <GridView
        android:id="@+id/search_results"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:layout_marginTop="12dp"
        android:horizontalSpacing="12dp"
        android:numColumns="4"
        android:verticalSpacing="12dp"
        android:visibility="gone" />
    <TextView
        android:id="@+id/search_empty"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center"
        android:text="@string/no_data"
        android:visibility="gone" />
</LinearLayout>
```

将 `item_search_history.xml` 改为：

```xml
<TextView xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/search_history_text"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:minHeight="56dp"
    android:gravity="center_vertical"
    android:padding="12dp"
    android:textSize="16sp" />
```

- [ ] **Step 4: 切换搜索 Activity 并绑定 EditText**

将类声明改为 `extends PlatformActivity`，声明 `private EditText imeInput; private ListView historyList; private GridView resultsGrid; private HistoryAdapter historyAdapter; private ResultAdapter resultAdapter;`，`onCreate()` 中把 `setContentView(buildRoot())` 改为 `setContentView(R.layout.activity_search_native)`，删除 `installActionBarInset()`，调用 `bindInput()`。

```java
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
        public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        public void onTextChanged(CharSequence s, int start, int before, int count) { }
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
```

`showSystemKeyboard()` 只调用系统输入法：

```java
private void showSystemKeyboard() {
    imeInput.requestFocus();
    InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
    if (imm != null) imm.showSoftInput(imeInput, InputMethodManager.SHOW_IMPLICIT);
}
```

- [ ] **Step 5: 保留搜索代际，替换结果和历史的呈现**

`requestSearch()`、`cancelPendingSearch()`、`recordHistory()`、`saveHistory()` 保留现有实现和 260ms 延迟；`applyResults()` 改为：

```java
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
```

在 `OfficialSearchActivity` 中加入完整 adapter：

```java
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
    public int getCount() { return results.size(); }
    public Object getItem(int position) { return results.get(position); }
    public long getItemId(int position) { return position; }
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
            public void onClick(View v) { openResult(clickedPosition); }
        });
        return row;
    }
}
```

删除 `KEYS`、`KEYBOARD_COLUMNS`、`DEFAULT_KEY_POSITION`、`lastKeyPos`、`keyboard`、`input`、`clearButton`、`root`、`historyPanel`、`historyTitle`、`historyClear`、`chipRow`、`chipScroll`、`resultsPanel`、`buildRoot()`、`buildKeyboardPanel()`、`buildActionButton()`、`buildHistoryPanel()`、`buildResultsPanel()`、`glyph()`、`KeyAdapter`、`focusDefaultKey()`、`focusKey()`、`appendKey()`、`refreshInput()`、`fillChips()`、`focusResult()` 和自定义方向键处理。

- [ ] **Step 6: 运行搜索测试、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OfficialSearchRegressionTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 7: 提交搜索迁移**

```bash
git add \
  app/src/main/res/layout/activity_search_native.xml \
  app/src/main/res/layout/item_search_history.xml \
  app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java \
  app/src/test/java/com/juying/medianest/ui/OfficialSearchRegressionTest.java
git commit -m "refactor(ui): migrate search to system IME and native lists"
```

---

### Task 9: 服务器页迁移为 ListView 并保留 tombstone 行为

**Files:**
- Create: `app/src/main/res/layout/activity_server_native.xml`
- Create: `app/src/main/res/layout/item_server.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/Adapters.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/OfficialScanDeviceRegressionTest.java`

**Interfaces:**
- Consumes: Task 1 的 `RemovedServerStore`、`ServerRemovalPolicy`、发现代际和账号仓库。
- Produces:
  - `Adapters.ServerRow`
  - `Adapters.ServerAdapter extends ArrayAdapter<Adapters.ServerRow>`
  - `OfficialScanDeviceActivity.refreshCards(String) -> void`
  - `OfficialScanDeviceActivity.removeEntry(Entry) -> void`

- [ ] **Step 1: 写失败的服务器 ListView 契约测试**

在 `OfficialScanDeviceRegressionTest.java` 加入以下测试，并把 `tombstonesLoadFromUiOwnedPreferencesBeforeCardsAreBuilt` 中的 `setContentView(build());` 改为 `setContentView(R.layout.activity_server_native);`：

```java
@Test
public void serverPickerUsesNativeListViewAndKeepsTombstoneFiltering() throws Exception {
    String source = activitySource();
    assertTrue(source.contains("extends PlatformActivity"));
    assertTrue(source.contains("setContentView(R.layout.activity_server_native);"));
    assertTrue(source.contains("ListView serverList"));
    assertTrue(source.contains("serverList.setOnItemClickListener"));
    assertTrue(source.contains("removedServers.save(removedDiscoveryUrls);"));
    assertTrue(source.contains("ServerRemovalPolicy.removeAccountsForUrl(accounts, entry.baseUrl);"));
    assertFalse(source.contains("DesignCanvasLayout"));
    assertFalse(source.contains("HoloFocus"));
    assertFalse(source.contains("GridMetrics"));
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OfficialScanDeviceRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建服务器原生布局和行**

创建 `app/src/main/res/layout/activity_server_native.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="@dimen/native_page_padding">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center_vertical"
        android:orientation="horizontal">
        <ProgressBar
            android:id="@+id/server_scan_spinner"
            android:layout_width="40dp"
            android:layout_height="40dp"
            android:indeterminate="true" />
        <TextView
            android:id="@+id/server_scan_status"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:layout_marginLeft="12dp"
            android:textSize="15sp" />
        <Button
            android:id="@+id/server_add"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/title_add_server" />
    </LinearLayout>
    <ListView
        android:id="@+id/server_list"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:layout_marginTop="12dp" />
</LinearLayout>
```

创建 `app/src/main/res/layout/item_server.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:minHeight="80dp"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:padding="12dp">
    <ImageView
        android:id="@+id/server_icon"
        android:layout_width="48dp"
        android:layout_height="48dp"
        android:scaleType="fitCenter"
        android:src="@android:drawable/ic_menu_myplaces" />
    <LinearLayout
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_weight="1"
        android:layout_marginLeft="16dp"
        android:orientation="vertical">
        <TextView
            android:id="@+id/server_name"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="1"
            android:textSize="17sp" />
        <TextView
            android:id="@+id/server_meta"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="2"
            android:textSize="13sp" />
    </LinearLayout>
    <TextView
        android:id="@+id/server_badge"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginLeft="12dp"
        android:textSize="13sp" />
</LinearLayout>
```

- [ ] **Step 4: 添加平台 ServerRow/ServerAdapter**

在 `Adapters.java` 加入：

```java
public static final class ServerRow {
    public final String title;
    public final String meta;
    public final String badge;
    public final String baseUrl;

    public ServerRow(String title, String meta, String badge, String baseUrl) {
        this.title = title;
        this.meta = meta;
        this.badge = badge;
        this.baseUrl = baseUrl;
    }
}

public static final class ServerAdapter extends ArrayAdapter<ServerRow> {
    private final LayoutInflater inflater;

    public ServerAdapter(Context context, List<ServerRow> rows) {
        super(context, R.layout.item_server, rows);
        inflater = LayoutInflater.from(context);
    }

    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView == null ? inflater.inflate(R.layout.item_server, parent, false) : convertView;
        ServerRow row = getItem(position);
        ((TextView) view.findViewById(R.id.server_name)).setText(row.title);
        ((TextView) view.findViewById(R.id.server_meta)).setText(row.meta);
        ((TextView) view.findViewById(R.id.server_badge)).setText(row.badge);
        view.setTag(row.baseUrl);
        return view;
    }
}
```

- [ ] **Step 5: 替换服务器 UI 构建，保留 collect/discovery/removal**

将类声明改为 `extends PlatformActivity`，字段改为 `ListView serverList`、`Button addServer`、`ProgressBar scanSpinner`、`TextView scanStatus`、`List<Entry> entries`。`onCreate()` 中把 `setContentView(build())` 改为：

```java
setContentView(R.layout.activity_server_native);
serverList = (ListView) findViewById(R.id.server_list);
addServer = (Button) findViewById(R.id.server_add);
scanSpinner = (ProgressBar) findViewById(R.id.server_scan_spinner);
scanStatus = (TextView) findViewById(R.id.server_scan_status);
enableActionBar(true);
refreshCards(null);
addServer.setOnClickListener(new View.OnClickListener() {
    public void onClick(View v) {
        startActivityForResult(new Intent(OfficialScanDeviceActivity.this,
                OfficialAddServerActivity.class), 1);
    }
});
serverList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
    public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        openEntry(entries.get(position));
    }
});
serverList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
    public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
        showRemoveDialog(entries.get(position));
        return true;
    }
});
startDiscovery();
```

`refreshCards(String focusBaseUrl)` 保留现有去重和 tombstone 规则，将 `Entry` 映射为 `ServerRow`：

```java
private void refreshCards(String focusBaseUrl) {
    entries = collect();
    List<Adapters.ServerRow> rows = new ArrayList<Adapters.ServerRow>();
    for (Entry entry : entries) {
        rows.add(new Adapters.ServerRow(entry.name, entry.sub, typeLabel(entry.mode), entry.baseUrl));
    }
    serverList.setAdapter(new Adapters.ServerAdapter(this, rows));
    if (focusBaseUrl != null) {
        for (int i = 0; i < entries.size(); i++) {
            if (norm(focusBaseUrl).equals(norm(entries.get(i).baseUrl))) {
                final int position = i;
                serverList.post(new Runnable() {
                    public void run() {
                        serverList.setSelection(position);
                        View row = serverList.getChildAt(position - serverList.getFirstVisiblePosition());
                        if (row != null) row.requestFocus();
                    }
                });
                break;
            }
        }
    }
}
```

`startDiscovery()` 的 `onProgress()`、`onFound()`、`onDone()` 保留 Task 1 的 generation、tombstone 种子过滤和结果过滤；`onFound()` 在 UI 线程只调用 `refreshCards(server.baseUrl)`，`onDone()` 只更新 `scanStatus`、隐藏 spinner、保存过滤后的 `bundle.discovered` 并调用 `refreshCards(null)`。

`showRemoveDialog()` 使用系统 `AlertDialog.Builder`；`removeEntry()` 原样保留以下顺序：写 tombstone、删除全部同 URL 账号、保存账号、删除发现记录、清当前连接、保存配置、刷新列表。`onActivityResult()` 只在 `RESULT_OK` 且手动地址非空时清除 tombstone 并持久化。

删除 `build()`、`updateGridHeight()`、`put()`、`addServerCard()`、`bindServerCard()`、`focusCard()`、`configureCardFocus()`、`focusId()`、`text()`、`serverCards`、`grid`、`addCard`、`pendingFocus`、`contentScroll` 和画布焦点恢复代码。

- [ ] **Step 6: 运行服务器回归、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OfficialScanDeviceRegressionTest --tests com.juying.medianest.ui.ServerRemovalPolicyTest --tests com.juying.medianest.ui.RemovedServerStoreTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 7: 提交服务器页迁移**

```bash
git add \
  app/src/main/res/layout/activity_server_native.xml \
  app/src/main/res/layout/item_server.xml \
  app/src/main/java/com/juying/medianest/ui/Adapters.java \
  app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java \
  app/src/test/java/com/juying/medianest/ui/OfficialScanDeviceRegressionTest.java
git commit -m "refactor(ui): migrate server picker to native list"
```

---

### Task 10: 账号、添加服务器和登录页迁移为平台列表与表单

**Files:**
- Create: `app/src/main/res/layout/activity_account_native.xml`
- Create: `app/src/main/res/layout/item_account.xml`
- Create: `app/src/main/res/layout/activity_add_server_native.xml`
- Create: `app/src/main/res/layout/activity_login_native.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialAccountActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialAddServerActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialLoginActivity.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/OfficialAccountLoginRegressionTest.java`

**Interfaces:**
- Consumes: `PlatformActivity`、`AccountRepository`、`ConfigRepository`、现有登录/切换/注销方法。
- Produces:
  - `OfficialAccountActivity extends PlatformActivity`
  - `OfficialAddServerActivity extends PlatformActivity`
  - `OfficialLoginActivity extends PlatformActivity`
  - `AccountAdapter extends ArrayAdapter<ServerConfig>`

- [ ] **Step 1: 写失败的账号/登录原生契约测试**

保留 `OfficialAccountLoginRegressionTest.java` 末尾现有 helper，将测试方法替换为：

```java
@Test
public void accountAndFormsUseNativeWidgetsWithoutCanvas() throws Exception {
    String account = source(projectRoot().resolve(
            "app/src/main/java/com/juying/medianest/ui/OfficialAccountActivity.java"));
    String login = source(projectRoot().resolve(
            "app/src/main/java/com/juying/medianest/ui/OfficialLoginActivity.java"));
    String add = source(projectRoot().resolve(
            "app/src/main/java/com/juying/medianest/ui/OfficialAddServerActivity.java"));
    assertTrue(account.contains("extends PlatformActivity"));
    assertTrue(login.contains("extends PlatformActivity"));
    assertTrue(add.contains("extends PlatformActivity"));
    assertTrue(account.contains("ListView"));
    assertTrue(login.contains("Button"));
    assertTrue(add.contains("RadioGroup"));
    assertFalse(account.contains("DesignCanvasLayout"));
    assertFalse(login.contains("HoloWidgets"));
    assertFalse(add.contains("UiScale"));
    assertTrue(login.contains("\"JELLYFIN\".equalsIgnoreCase(cfg.apiMode)"));
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OfficialAccountLoginRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建账号列表与表单布局**

创建 `app/src/main/res/layout/activity_account_native.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:padding="@dimen/native_page_padding">
    <TextView
        android:id="@+id/account_header"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:textSize="16sp" />
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="12dp"
        android:orientation="horizontal">
        <Button
            android:id="@+id/account_switch_server"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/switch_server" />
        <Button
            android:id="@+id/account_add"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginLeft="8dp"
            android:text="@string/add_user" />
    </LinearLayout>
    <ListView
        android:id="@+id/account_list"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:layout_marginTop="12dp" />
</LinearLayout>
```

创建 `app/src/main/res/layout/item_account.xml`：

```xml
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:minHeight="80dp"
    android:gravity="center_vertical"
    android:orientation="vertical"
    android:padding="12dp">
    <TextView
        android:id="@+id/account_name"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:textSize="17sp" />
    <TextView
        android:id="@+id/account_server"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:textSize="13sp" />
    <TextView
        android:id="@+id/account_state"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:textSize="13sp" />
</LinearLayout>
```

创建 `app/src/main/res/layout/activity_add_server_native.xml`：

```xml
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:fillViewport="true">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="@dimen/native_page_padding">
        <TextView
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="@string/server_type"
            android:textSize="16sp" />
        <RadioGroup
            android:id="@+id/add_server_type"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="horizontal">
            <RadioButton
                android:id="@+id/add_server_type_fnos"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:text="@string/provider_fnos" />
            <RadioButton
                android:id="@+id/add_server_type_jellyfin"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginLeft="24dp"
                android:text="@string/provider_jellyfin" />
        </RadioGroup>
        <EditText
            android:id="@+id/add_server_host"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:hint="@string/server_host"
            android:inputType="textUri"
            android:singleLine="true" />
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="12dp"
            android:gravity="center_vertical"
            android:orientation="horizontal">
            <EditText
                android:id="@+id/add_server_port"
                android:layout_width="160dp"
                android:layout_height="wrap_content"
                android:inputType="number"
                android:singleLine="true" />
            <CheckBox
                android:id="@+id/add_server_https"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginLeft="24dp"
                android:text="@string/server_https" />
        </LinearLayout>
        <Button
            android:id="@+id/add_server_connect"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginTop="20dp"
            android:text="@string/connect" />
    </LinearLayout>
</ScrollView>
```

创建 `app/src/main/res/layout/activity_login_native.xml`：

```xml
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:fillViewport="true">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="@dimen/native_page_padding">
        <TextView
            android:id="@+id/login_server"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:textSize="16sp" />
        <EditText
            android:id="@+id/login_user"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:hint="@string/enter_username"
            android:inputType="text"
            android:singleLine="true" />
        <EditText
            android:id="@+id/login_password"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:hint="@string/enter_password"
            android:inputType="textPassword"
            android:singleLine="true" />
        <Button
            android:id="@+id/login_show_password"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/show_password" />
        <Button
            android:id="@+id/login_submit"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/login" />
        <Button
            android:id="@+id/login_advanced"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:text="@string/signature_prepare" />
        <LinearLayout
            android:id="@+id/login_advanced_panel"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="vertical"
            android:visibility="gone">
            <TextView
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:text="@string/signature_privacy_notice"
                android:textSize="13sp" />
        </LinearLayout>
    </LinearLayout>
</ScrollView>
```

- [ ] **Step 4: 迁移账号页，保留切换/注销顺序**

将 `OfficialAccountActivity` 改为 `extends PlatformActivity`，`onCreate()` inflate `activity_account_native`，绑定 `account_header`、`accountList = (ListView) findViewById(R.id.account_list)`、`account_switch_server`、`account_add`，并调用 `accountList.setAdapter(new AccountAdapter(accounts))`。`AccountAdapter` inflate `item_account`，依次设置用户名、服务器地址和“当前账号/切换到该账号”。

`account_list` 点击逻辑保持：

```java
accountList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
    public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
        ServerConfig account = accounts.get(position);
        if (isCurrent(account)) showRemoveDialog();
        else switchTo(account);
    }
});
```

`AccountAdapter` 使用平台行布局：

```java
private final class AccountAdapter extends ArrayAdapter<ServerConfig> {
    private final LayoutInflater inflater;
    AccountAdapter(List<ServerConfig> values) {
        super(OfficialAccountActivity.this, R.layout.item_account, values);
        inflater = LayoutInflater.from(OfficialAccountActivity.this);
    }
    public View getView(int position, View convertView, ViewGroup parent) {
        View row = convertView == null ? inflater.inflate(R.layout.item_account, parent, false) : convertView;
        ServerConfig account = getItem(position);
        ((TextView) row.findViewById(R.id.account_name)).setText(account.username);
        ((TextView) row.findViewById(R.id.account_server)).setText(account.displayLabel());
        ((TextView) row.findViewById(R.id.account_state)).setText(
                isCurrent(account) ? R.string.current_account : R.string.switch_to_account);
        return row;
    }
}
```

`showRemoveDialog()` 使用系统 `AlertDialog.Builder`。`logout()` 原样保留“先按原用户名和地址删除账号，再清凭据，再保存配置和账号”的顺序。删除 `build()`、`addAddUserCard()`、`addAccountCard()`、`label()`、`put()` 和所有焦点链。

- [ ] **Step 5: 迁移添加服务器和登录表单**

`OfficialAddServerActivity` 改为 `extends PlatformActivity`，inflate `activity_add_server_native`；`swHttps` 改为 `CheckBox`，`btnConnect` 改为 `Button`。`selectMode()`、`defaultSubnet()`、`doConnect()`、`upsertServer()` 原样保留。

`OfficialLoginActivity` 改为 `extends PlatformActivity`，inflate `activity_login_native`；可见字段绑定到 `login_user`、`login_password`、`login_show_password`、`login_submit`、`login_advanced`、`login_advanced_panel`。`eye`、`btnLogin`、`btnAdvanced` 改为 `Button`。`etSecret`、`etApiKey` 仍由 `input()` 创建但不加入视图树，签名值不显示。

`input()` 保留为隐藏签名字段创建器，但删除自绘样式：

```java
private EditText input(int inputType, int hintRes) {
    EditText view = new EditText(this);
    view.setInputType(inputType);
    view.setHint(hintRes);
    view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
    view.setSingleLine(true);
    return view;
}
```

`togglePassVisible()`、`loadWebAuthConfig()`、`doLogin()`、`showLoginError()` 原样保留。Jellyfin 分支保持：

```java
if ("JELLYFIN".equalsIgnoreCase(cfg.apiMode)) {
    btnAdvanced.setVisibility(View.GONE);
    advancedPanel.setVisibility(View.GONE);
}
```

删除 `build()`、`addLabel()`、`addField()`、`put()`、`label()` 和手动 `setNextFocus*Id`/`dispatchKeyEvent()` 焦点链。

- [ ] **Step 6: 运行账号/登录测试、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OfficialAccountLoginRegressionTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 7: 提交账号与表单迁移**

```bash
git add \
  app/src/main/res/layout/activity_account_native.xml \
  app/src/main/res/layout/item_account.xml \
  app/src/main/res/layout/activity_add_server_native.xml \
  app/src/main/res/layout/activity_login_native.xml \
  app/src/main/java/com/juying/medianest/ui/OfficialAccountActivity.java \
  app/src/main/java/com/juying/medianest/ui/OfficialAddServerActivity.java \
  app/src/main/java/com/juying/medianest/ui/OfficialLoginActivity.java \
  app/src/test/java/com/juying/medianest/ui/OfficialAccountLoginRegressionTest.java
git commit -m "refactor(ui): migrate accounts and server forms to native widgets"
```

---

### Task 11: 关于、更多、启动页与 Manifest 主题收尾

**Files:**
- Create: `app/src/main/res/layout/activity_about_native.xml`
- Create: `app/src/main/res/layout/activity_more_native.xml`
- Create: `app/src/main/res/layout/activity_bootstrap_native.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/AboutActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialMoreActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/HoloTheme.java`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/test/java/com/juying/medianest/ui/Task12RegressionTest.java`

**Interfaces:**
- Consumes: `PlatformActivity`、`HoloTheme.platformStyle()`、`HoloTheme.restart()`。
- Produces: `HoloTheme.BOOTSTRAP_STYLE -> int`；所有内容 Activity 不再由 Manifest 强制深色主题；启动页保持全屏深色。

- [ ] **Step 1: 写失败的辅助页原生测试**

保留 `Task12RegressionTest.java` 中 `serverRefreshCannotOverwriteUserTouchedPreferences`，将启动、主题和辅助页相关测试替换为：

```java
@Test
public void auxiliaryPagesUseNativeLayoutsAndManifestDoesNotForceDarkContent() throws Exception {
    for (String name : new String[] {"AboutActivity", "OfficialMoreActivity", "BootstrapActivity"}) {
        String source = source(projectRoot().resolve(
                "app/src/main/java/com/juying/medianest/ui/" + name + ".java"));
        assertTrue(name, source.contains("extends PlatformActivity"));
        assertFalse(name, source.contains("installActionBarInset"));
    }
    String bootstrap = source(projectRoot().resolve(
            "app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java"));
    assertTrue(bootstrap.contains("protected int contentStyle()"));
    assertTrue(bootstrap.contains("return HoloTheme.BOOTSTRAP_STYLE;"));
    assertTrue(bootstrap.contains("protected boolean usesActionBar()"));
    assertTrue(bootstrap.contains("return false;"));
    assertTrue(bootstrap.contains("protected void applyContentTheme()"));
    String styles = source(projectRoot().resolve("app/src/main/res/values/styles.xml"));
    int bootstrapStart = styles.indexOf("<style name=\"Native.Bootstrap\"");
    assertTrue(bootstrapStart >= 0);
    String bootstrapStyle = styles.substring(bootstrapStart);
    assertTrue(bootstrapStyle.contains("<item name=\"android:windowFullscreen\">true</item>"));
    assertTrue(bootstrapStyle.contains("<item name=\"android:windowActionBar\">false</item>"));
    assertTrue(bootstrapStyle.contains("<item name=\"android:windowBackground\">@android:color/black</item>"));
    String manifest = source(projectRoot().resolve("app/src/main/AndroidManifest.xml"));
    assertFalse(manifest.contains("android:theme=\"@style/AppTheme.HoloDark\""));
    assertTrue(manifest.contains("android:theme=\"@style/Native.Bootstrap\""));
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.Task12RegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建关于、更多和启动布局**

创建 `app/src/main/res/layout/activity_about_native.xml`：

```xml
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/about_scroll"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:fillViewport="true">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="@dimen/native_page_padding">
        <ImageView
            android:layout_width="240dp"
            android:layout_height="80dp"
            android:scaleType="fitCenter"
            android:src="@mipmap/ic_launcher" />
        <TextView
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:text="@string/title_about"
            android:textSize="24sp"
            android:textStyle="bold" />
        <TextView
            android:id="@+id/about_intro"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:textSize="16sp" />
        <TextView
            android:id="@+id/about_version"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="24dp"
            android:textSize="15sp" />
        <TextView
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="16dp"
            android:text="@string/third_party_notice"
            android:textSize="14sp" />
    </LinearLayout>
</ScrollView>
```

创建 `app/src/main/res/layout/activity_more_native.xml`：

```xml
<ScrollView xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:fillViewport="true">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:orientation="vertical"
        android:padding="@dimen/native_page_padding">
        <Button
            android:id="@+id/more_settings"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="@string/title_settings" />
        <Button
            android:id="@+id/more_update"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="12dp"
            android:text="@string/check_update" />
        <Button
            android:id="@+id/more_about"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="12dp"
            android:text="@string/title_about" />
        <TextView
            android:id="@+id/more_version"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="20dp"
            android:textSize="15sp" />
    </LinearLayout>
</ScrollView>
```

创建 `app/src/main/res/layout/activity_bootstrap_native.xml`：

```xml
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/boot_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@android:color/black">
    <ImageView
        android:id="@+id/boot_logo"
        android:layout_width="320dp"
        android:layout_height="96dp"
        android:layout_gravity="center"
        android:scaleType="fitCenter"
        android:src="@mipmap/ic_launcher" />
    <TextView
        android:id="@+id/boot_status"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_gravity="bottom"
        android:layout_marginBottom="48dp"
        android:gravity="center"
        android:textSize="16sp" />
    <TextView
        android:id="@+id/boot_copyright"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_gravity="bottom"
        android:layout_marginBottom="16dp"
        android:gravity="center"
        android:text="@string/app_copy_right_str"
        android:textSize="13sp" />
</FrameLayout>
```

- [ ] **Step 4: 切换辅助页基类和布局**

三个 Activity 改为 `extends PlatformActivity`，分别使用 `activity_about_native`、`activity_more_native`、`activity_bootstrap_native`。`AboutActivity` 和 `OfficialMoreActivity` 删除 `installActionBarInset()`、自定义 DPAD/Back 拦截，只保留 `onOptionsItemSelected(android.R.id.home)`。`BootstrapActivity` 必须保留深色、全屏、无 ActionBar 的固定覆盖，不得回退到默认内容主题：

```java
@Override
protected int contentStyle() {
    return HoloTheme.BOOTSTRAP_STYLE;
}

@Override
protected boolean usesActionBar() {
    return false;
}

@Override
protected void applyContentTheme() {
    // Manifest 已指定 Native.Bootstrap；禁止 PlatformActivity 默认主题覆盖它。
}
```

保留全部探测、超时、持久化和路由逻辑；`Native.Bootstrap` 在 Task 3 中必须固定深色背景、`windowFullscreen=true`、`windowActionBar=false` 和 `windowNoTitle=true`，不随 `ThemePrefs` 切换。

在 `HoloTheme.java` 加入：

```java
public static final int BOOTSTRAP_STYLE = R.style.Native_Bootstrap;
```

- [ ] **Step 5: 清理 Manifest 的强制主题**

`application` 和普通内容 Activity 使用 `@style/AppTheme.NativeDark` 或不指定主题；删除 `OfficialSearchActivity` 上强制 `@style/AppTheme.HoloDark`。`BootstrapActivity` 使用 `@style/Native.Bootstrap`。`PlayerActivity` 在本 Task 暂保留现有主题，Task 12 必须切换为 `Native.PlayerTheme`，不得推迟到 Task 13 或 Task 14。权限、TV launcher、`usesCleartextTraffic`、`configChanges` 和全限定 Activity 名不得改变。

- [ ] **Step 6: 运行辅助页测试、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.Task12RegressionTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 7: 提交辅助页迁移**

```bash
git add \
  app/src/main/res/layout/activity_about_native.xml \
  app/src/main/res/layout/activity_more_native.xml \
  app/src/main/res/layout/activity_bootstrap_native.xml \
  app/src/main/java/com/juying/medianest/ui/AboutActivity.java \
  app/src/main/java/com/juying/medianest/ui/OfficialMoreActivity.java \
  app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java \
  app/src/main/java/com/juying/medianest/ui/HoloTheme.java \
  app/src/main/AndroidManifest.xml \
  app/src/test/java/com/juying/medianest/ui/Task12RegressionTest.java
git commit -m "refactor(ui): migrate auxiliary pages and manifest themes"
```

---

### Task 12: 播放器接入平台 MediaController 并保持播放核心不变

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/res/layout/activity_player_holo.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/PlayerHoloRegressionTest.java`

**Interfaces:**
- Consumes: 现有 `PlayerEngine`、`resolveDurationMs()`、`toAbsolutePositionMs()`、`toPlayerPositionMs()`、`togglePlay()`、`seekBy()`、`switchEpisode()`、`showOptions()`。
- Produces:
  - `PlayerActivity.bindPlayerChrome() -> void`
  - `PlayerActivity.showOsd() -> void`
  - `PlayerActivity.collapseOsd() -> void`
  - `MediaController.MediaPlayerControl` 实现
  - `R.id.player_controller_host`
  - `PlayerActivity extends PlatformActivity`，并显式覆盖 `applyContentTheme()`
  - `PlayerActivity` 在本 Task 起固定使用 `HoloTheme.PLAYER_STYLE` / `@style/Native.PlayerTheme`，不随内容页 `ThemePrefs` 切换

- [ ] **Step 1: 写失败的 MediaController 契约测试**

在 `PlayerHoloRegressionTest.java` 加入：

```java
@Test
public void playerBindsPlatformMediaControllerOutsideScaledContent() throws Exception {
    String source = player();
    assertTrue(source.contains("extends PlatformActivity"));
    int playerTheme = source.indexOf("setTheme(HoloTheme.PLAYER_STYLE);");
    int superCreate = source.indexOf("super.onCreate(savedInstanceState);");
    assertTrue("Player theme must be set before PlatformActivity.onCreate", playerTheme >= 0
            && superCreate > playerTheme);
    String themeHook = method(source, "protected void applyContentTheme(");
    assertFalse("Player must opt out of the default content theme",
            themeHook.contains("super.applyContentTheme()") || themeHook.contains("contentStyle()"));
    String manifest = source("app/src/main/AndroidManifest.xml");
    assertTrue(manifest.contains("android:theme=\"@style/Native.PlayerTheme\""));
    assertTrue(source.contains("private MediaController mediaController;"));
    assertTrue(source.contains("mediaController.setMediaPlayer(mediaControl);"));
    assertTrue(source.contains("mediaController.setAnchorView(controllerHost);"));
    assertTrue(source.contains("controllerHost.addView(mediaController"));
    assertTrue(source.contains("public long getDuration()"));
    assertTrue(source.contains("public void seekTo(long pos)"));
    assertFalse(source.contains("mediaController.setBackgroundColor"));

    Document layout = xml("app/src/main/res/layout/activity_player_holo.xml");
    Element host = byId(layout, "@+id/player_controller_host");
    assertNotNull(host);
    assertEquals(layout.getDocumentElement(), host.getParentNode());
    assertEquals("@+id/player_surface", rootChildId(layout, 0));
    assertEquals("@+id/player_subtitle", rootChildId(layout, 1));
}

private static String rootChildId(Document layout, int index) {
    NodeList children = layout.getDocumentElement().getChildNodes();
    int elementIndex = 0;
    for (int i = 0; i < children.getLength(); i++) {
        if (children.item(i) instanceof Element) {
            if (elementIndex == index) return ((Element) children.item(i)).getAttribute("android:id");
            elementIndex++;
        }
    }
    return null;
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.PlayerHoloRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 在播放器根布局添加 MediaController 宿主**

在 `activity_player_holo.xml` 的 `player_subtitle` 之后、`player_design_canvas` 之前加入：

```xml
    <FrameLayout
        android:id="@+id/player_controller_host"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:clickable="false"
        android:focusable="false" />
```

Surface 和字幕仍是根布局前两层；控制器宿主不进入 `DesignCanvasLayout`。

- [ ] **Step 4: 绑定 MediaController 和 MediaPlayerControl**

将类声明改为 `public final class PlayerActivity extends PlatformActivity`。在 `onCreate()` 中、`super.onCreate()` 之前固定播放器主题，并将 Manifest 的 `PlayerActivity` 主题改为 `@style/Native.PlayerTheme`。因为 `PlatformActivity.onCreate()` 会调用可覆盖的 `applyContentTheme()`，必须显式覆盖它为空操作；不得调用 `super.applyContentTheme()` 或按 `ThemePrefs` 应用内容页双主题，否则会覆盖前面设置的播放器主题：

```java
@Override
protected void applyContentTheme() {
    // onCreate() 和 Manifest 已固定 Native.PlayerTheme；禁止 PlatformActivity 默认内容主题覆盖它。
}

@Override
public void onCreate(Bundle savedInstanceState) {
    setTheme(HoloTheme.PLAYER_STYLE);
    requestWindowFeature(Window.FEATURE_NO_TITLE);
    super.onCreate(savedInstanceState);
    // 保留现有初始化顺序，仅替换本 Task 指定的 UI 绑定。
}
```

在 `PlayerActivity` 增加字段：

```java
private MediaController mediaController;
private FrameLayout controllerHost;
private final MediaController.MediaPlayerControl mediaControl =
        new MediaController.MediaPlayerControl() {
            public boolean canPause() { return prepared; }
            public boolean canSeekBackward() { return prepared && !liveMode; }
            public boolean canSeekForward() { return prepared && !liveMode; }
            public int getBufferPercentage() { return 0; }
            public long getCurrentPosition() {
                return player == null ? 0L : toAbsolutePositionMs(player.getPositionMs());
            }
            public long getDuration() { return resolveDurationMs(); }
            public boolean isPlaying() {
                return player != null && prepared && player.isPlaying();
            }
            public void pause() { if (isPlaying()) togglePlay(); }
            public void seekTo(long pos) {
                long absolute = clampPosition(pos);
                pendingSeekPositionMs = absolute;
                seekPending = true;
                if (!seekApplyScheduled) {
                    seekApplyScheduled = true;
                    ui.postDelayed(applyPendingSeek, SEEK_APPLY_DEBOUNCE_MS);
                }
            }
            public void start() { if (!isPlaying()) togglePlay(); }
        };
```

`bindPlayerChrome()` 开头加入：

```java
controllerHost = (FrameLayout) findViewById(R.id.player_controller_host);
mediaController = new MediaController(this);
mediaController.setMediaPlayer(mediaControl);
mediaController.setAnchorView(controllerHost);
controllerHost.addView(mediaController, new FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.WRAP_CONTENT,
        android.view.Gravity.BOTTOM));
mediaController.setPrevNextListeners(new View.OnClickListener() {
    public void onClick(View v) { switchEpisode(-1); }
}, new View.OnClickListener() {
    public void onClick(View v) { switchEpisode(1); }
});
```

- [ ] **Step 5: 将 OSD 显示/隐藏入口委托给平台控制器**

`showOsd()` 改为：

```java
private void showOsd() {
    if (Looper.myLooper() != Looper.getMainLooper()) {
        ui.post(new Runnable() { public void run() { showOsd(); } });
        return;
    }
    if (mediaController != null) mediaController.show();
}
```

`collapseOsd()` 改为：

```java
private void collapseOsd() {
    if (mediaController != null && mediaController.isShowing()) mediaController.hide();
    if (surface != null) surface.requestFocus();
}
```

`dispatchKeyEvent()` 改为最小平台层级：

```java
@Override
public boolean dispatchKeyEvent(KeyEvent event) {
    int code = event.getKeyCode();
    boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
    if (code == KeyEvent.KEYCODE_BACK && down && event.getRepeatCount() == 0) {
        if (mediaController != null && mediaController.isShowing()) {
            mediaController.hide();
            return true;
        }
        exitPlayer();
        return true;
    }
    if (down && event.getRepeatCount() == 0 && TvKeys.isMenu(code)) {
        showOptions();
        return true;
    }
    if (down && (mediaController == null || !mediaController.isShowing())) {
        int delta = TvKeys.seekDelta(code);
        if (delta != 0 && prepared && !liveMode) {
            seekBy(delta, true, delta);
            showOsd();
            return true;
        }
        if (TvKeys.isPlayPause(code)) {
            togglePlay();
            return true;
        }
    }
    return super.dispatchKeyEvent(event);
}
```

旧 OSD 面板在本 Task 暂时保留但不再由 `showOsd()` 显示；Task 13 删除。播放状态机、seek 防抖、会话、Surface、字幕和双内核方法不得改动。

- [ ] **Step 6: 运行播放器测试、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.PlayerHoloRegressionTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 7: 在真机上做 MediaController 样板验收**

```bash
: "${TV_SERIAL:?TV_SERIAL must be set}"
adb -s "$TV_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$TV_SERIAL" shell am start -n com.juying.medianest.app/com.juying.medianest.ui.BootstrapActivity
```

从首页进入一部媒体播放后使用真实遥控器验证：DPAD 上下唤出控制器、左右移动平台按钮、OK 播放/暂停、平台快进/快退、Menu 打开功能菜单、Back 先隐藏控制器再退出。Surface 出画且字幕不被缩放。测试结束进入“单独听”。

- [ ] **Step 8: 提交 MediaController 接入**

```bash
git add \
  app/src/main/AndroidManifest.xml \
  app/src/main/res/layout/activity_player_holo.xml \
  app/src/main/java/com/juying/medianest/ui/PlayerActivity.java \
  app/src/test/java/com/juying/medianest/ui/PlayerHoloRegressionTest.java
git commit -m "refactor(player-ui): bind platform media controller"
```

---

### Task 13: 播放器功能菜单、对话框和最终原生布局

**Files:**
- Create: `app/src/main/res/layout/activity_player_native.xml`
- Modify: `app/src/main/res/values/dimens.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/PlayerHoloRegressionTest.java`

**Interfaces:**
- Consumes: Task 12 的 `MediaController`、`mediaControl`、现有播放/字幕/会话方法。
- Produces:
  - `showAudioMenu() -> void`
  - `showSpeedMenu() -> void`
  - `showSettingsMenu() -> void`
  - `showAutoplayDialog() -> void`
  - `showTrailerDialog(boolean) -> void`
  - `showAspectDialog() -> void`
  - `showDecodeDialog() -> void`
  - `showAdvancedDialog() -> void`
  - `showAdvancedValueDialog(String,String[]) -> void`
  - `showPlayInfo() -> void`
  - `buildPlayInfoView() -> View`
  - `addInfoLine(LinearLayout,String,String) -> void`
  - `showSubtitleAdjustDialog(int) -> void`
  - `showPlaybackEndedDialog() -> void`
  - `dismissPlayerDialog() -> void`
  - `activeDialog -> AlertDialog`

- [ ] **Step 1: 写失败的播放器最终原生测试**

保留 `PlayerHoloRegressionTest.java` 末尾现有 helper，将测试方法替换为：

```java
@Test
public void playerUsesOnlyNativeChromeAndSystemDialogs() throws Exception {
    String source = player();
    assertTrue(source.contains("extends PlatformActivity"));
    assertTrue(source.contains("setContentView(R.layout.activity_player_native);"));
    int playerTheme = source.indexOf("setTheme(HoloTheme.PLAYER_STYLE);");
    int superCreate = source.indexOf("super.onCreate(savedInstanceState);");
    assertTrue("Player theme must remain set before PlatformActivity.onCreate",
            playerTheme >= 0 && superCreate > playerTheme);
    String themeHook = method(source, "protected void applyContentTheme(");
    assertFalse("Player must not fall back to the content-page theme",
            themeHook.contains("super.applyContentTheme()") || themeHook.contains("contentStyle()"));
    String manifest = source("app/src/main/AndroidManifest.xml");
    assertTrue(manifest.contains("android:theme=\"@style/Native.PlayerTheme\""));
    assertTrue(source.contains("new AlertDialog.Builder(this)"));
    assertTrue(source.contains("R.dimen.native_dialog_padding"));
    assertTrue(source.contains("R.dimen.native_dialog_padding_top"));
    assertTrue(source.contains("R.dimen.native_dialog_padding_vertical"));
    assertTrue(source.contains("R.dimen.native_dialog_padding_none"));
    assertFalse(source.matches("(?s).*setPadding\\(\\s*[0-9-].*"));
    assertTrue(source.contains("mediaController.setMediaPlayer(mediaControl);"));
    assertFalse(source.contains("HoloWidgets"));
    assertFalse(source.contains("UiScale"));
    assertFalse(source.contains("OsdKeys"));
    assertFalse(source.contains("osdPanel"));
    assertFalse(source.contains("newOsdDialog"));
    assertFalse(source.contains("R.layout.player_menu_row"));
    assertTrue(source.contains("else if (which == 7) {"));
    assertTrue(source.contains("if (fallback == null) return;"));
    assertTrue(source.contains("else if (which == 10) {"));

    Document layout = xml("app/src/main/res/layout/activity_player_native.xml");
    assertEquals("FrameLayout", layout.getDocumentElement().getTagName());
    assertEquals("@+id/player_surface", rootChildId(layout, 0));
    assertEquals("@+id/player_subtitle", rootChildId(layout, 1));
    assertEquals("@+id/player_controller_host", rootChildId(layout, 2));
    assertFalse(source.contains("player_design_canvas"));
}

private static String rootChildId(Document layout, int index) {
    NodeList children = layout.getDocumentElement().getChildNodes();
    int elementIndex = 0;
    for (int i = 0; i < children.getLength(); i++) {
        if (children.item(i) instanceof Element) {
            if (elementIndex == index) return ((Element) children.item(i)).getAttribute("android:id");
            elementIndex++;
        }
    }
    return null;
}
```

- [ ] **Step 2: 运行测试确认失败**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.PlayerHoloRegressionTest
```

Expected: FAIL。

- [ ] **Step 3: 创建最终播放器原生布局和对话框尺寸资源**

在 `values/dimens.xml` 追加平台对话框内边距，所有动态 `setPadding()` 必须读取这些资源，禁止传入裸像素值：

```xml
    <dimen name="native_dialog_padding">24dp</dimen>
    <dimen name="native_dialog_padding_top">16dp</dimen>
    <dimen name="native_dialog_padding_vertical">8dp</dimen>
    <dimen name="native_dialog_padding_none">0dp</dimen>
```

创建 `app/src/main/res/layout/activity_player_native.xml`：

```xml
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/player_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@android:color/black">
    <SurfaceView
        android:id="@+id/player_surface"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:focusable="true"
        android:focusableInTouchMode="true" />
    <FrameLayout
        android:id="@+id/player_subtitle"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:clickable="false"
        android:focusable="false"
        android:visibility="gone" />
    <FrameLayout
        android:id="@+id/player_controller_host"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:clickable="false"
        android:focusable="false" />
    <LinearLayout
        android:id="@+id/player_loading_indicator"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="center"
        android:gravity="center"
        android:orientation="vertical"
        android:visibility="gone">
        <ProgressBar
            android:layout_width="48dp"
            android:layout_height="48dp"
            android:indeterminate="true" />
        <TextView
            android:id="@+id/player_loading"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginTop="12dp"
            android:gravity="center"
            android:textSize="16sp" />
    </LinearLayout>
    <TextView
        android:id="@+id/player_seek_indicator"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="center"
        android:padding="12dp"
        android:textSize="20sp"
        android:visibility="gone" />
    <TextView
        android:id="@+id/osd_notice"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_gravity="top|center_horizontal"
        android:layout_marginTop="24dp"
        android:padding="8dp"
        android:textSize="15sp"
        android:visibility="gone" />
</FrameLayout>
```

`onCreate()` 改用 `R.layout.activity_player_native`，继续保留 Task 12 已启用的 `setTheme(HoloTheme.PLAYER_STYLE);`、`extends PlatformActivity` 和空操作 `applyContentTheme()` 覆盖。Manifest 已使用 `@style/Native.PlayerTheme`，本 Task 只验证而不延迟或回退该主题；不得让 `PlatformActivity` 的默认 `contentStyle()` 重新接管播放器主题。

- [ ] **Step 4: 精简 bindPlayerChrome，保留字幕层和播放偏好**

`bindPlayerChrome()` 只保留：

```java
private void bindPlayerChrome() {
    loadingIndicator = findViewById(R.id.player_loading_indicator);
    loading = (TextView) findViewById(R.id.player_loading);
    seekIndicator = findViewById(R.id.player_seek_indicator);
    seekText = (TextView) findViewById(R.id.player_seek_indicator);
    osdNotice = (TextView) findViewById(R.id.osd_notice);
    playerSubtitle = (FrameLayout) findViewById(R.id.player_subtitle);
    subtitleImage = new ImageView(this);
    playerSubtitle.addView(subtitleImage, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));
    subtitleImage.setScaleType(ImageView.ScaleType.FIT_XY);
    subtitleImage.setFocusable(false);
    subtitleImage.setClickable(false);

    controllerHost = (FrameLayout) findViewById(R.id.player_controller_host);
    mediaController = new MediaController(this);
    mediaController.setMediaPlayer(mediaControl);
    mediaController.setAnchorView(controllerHost);
    controllerHost.addView(mediaController, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM));
    mediaController.setPrevNextListeners(new View.OnClickListener() {
        public void onClick(View v) { switchEpisode(-1); }
    }, new View.OnClickListener() {
        public void onClick(View v) { switchEpisode(1); }
    });

    playerPrefs = getSharedPreferences("player_settings", MODE_PRIVATE);
    subOffsetMs = Math.max(-30000L, Math.min(30000L,
            playerPrefs.getLong("subtitle_offset_ms", 0L)));
    subScale = Math.max(0.5f, Math.min(2f,
            playerPrefs.getFloat("subtitle_scale", 1f)));
    subYOffset = Math.max(-400, Math.min(400,
            playerPrefs.getInt("subtitle_y_offset", 0)));
    applySurfaceAspect(playerPrefs.getString("aspect", "默认"));
    surface.setFocusable(true);
    surface.setFocusableInTouchMode(true);
    surface.requestFocus();
}
```

`onCreate()` 中删除 `osdTitle`、`osdMeta`、`playerTime`、`playerProgress`、`progressBox`、`centerPlay`、`playPauseButton` 等旧控件绑定；标题通过 ActionBar 不可用时放入 `showNotice(item.displayTitle())` 或播放信息对话框，不再有自绘顶栏。

- [ ] **Step 5: 用系统对话框实现音频、倍速、设置和播放信息**

`showAudioMenu()`：

```java
private void showAudioMenu() {
    final List<String> labels = player == null
            ? new ArrayList<String>() : player.audioTrackLabels();
    if (labels.isEmpty()) labels.add("默认音轨");
    final int current = player == null ? 0 : player.currentAudioTrack();
    new AlertDialog.Builder(this)
            .setTitle(R.string.audio)
            .setSingleChoiceItems(labels.toArray(new String[labels.size()]), current,
                    new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int which) {
                            if (player != null) player.selectAudioTrack(which);
                            showNotice("音轨：" + labels.get(which));
                            dialog.dismiss();
                        }
                    })
            .setNegativeButton(R.string.cancel, null)
            .show();
}
```

`showSpeedMenu()`：

```java
private void showSpeedMenu() {
    final float[] speeds = {0.5f, 0.75f, 1f, 1.25f, 1.5f};
    String[] labels = new String[speeds.length];
    int selected = 2;
    float current = player == null ? 1f : player.getSpeed();
    for (int i = 0; i < speeds.length; i++) {
        labels[i] = formatSpeed(speeds[i]);
        if (Math.abs(current - speeds[i]) < 0.01f) selected = i;
    }
    new AlertDialog.Builder(this)
            .setTitle(R.string.speed)
            .setSingleChoiceItems(labels, selected, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    if (player != null && player.supportsSpeed()) {
                        player.setSpeed(speeds[which]);
                        showNotice("倍速：" + formatSpeed(speeds[which]));
                    } else {
                        Ui.toast(PlayerActivity.this, "当前内核不支持倍速");
                    }
                    dialog.dismiss();
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
}
```

`showSettingsMenu()` 使用一级系统列表，并完整保留现有设置项：

```java
private void showSettingsMenu() {
    String[] items = {"自动连播", "片头时长", "片尾时长", "画面比例", "播放信息", "解码方式", "高级"};
    new AlertDialog.Builder(this)
            .setTitle(R.string.title_settings)
            .setItems(items, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    if (which == 0) showAutoplayDialog();
                    else if (which == 1) showTrailerDialog(false);
                    else if (which == 2) showTrailerDialog(true);
                    else if (which == 3) showAspectDialog();
                    else if (which == 4) showPlayInfo();
                    else if (which == 5) showDecodeDialog();
                    else showAdvancedDialog();
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
}

private void showAutoplayDialog() {
    final boolean current = playerPrefs.getBoolean("autoplay", true);
    new AlertDialog.Builder(this)
            .setTitle("自动连播")
            .setSingleChoiceItems(new String[] {"开启", "关闭"}, current ? 0 : 1,
                    new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int which) {
                            playerPrefs.edit().putBoolean("autoplay", which == 0).commit();
                            dialog.dismiss();
                        }
                    })
            .setNegativeButton(R.string.cancel, null)
            .show();
}

private void showAspectDialog() {
    final String[] values = {"默认", "4:3", "16:9", "21:9"};
    String current = playerPrefs.getString("aspect", "默认");
    int selected = 0;
    for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
    new AlertDialog.Builder(this)
            .setTitle("画面比例")
            .setSingleChoiceItems(values, selected, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    playerPrefs.edit().putString("aspect", values[which]).commit();
                    applySurfaceAspect(values[which]);
                    dialog.dismiss();
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
}

private void showDecodeDialog() {
    final boolean softOk = player != null && player.supportsSoftwareDecode();
    final String[] values = softOk ? new String[] {"硬解", "软解"} : new String[] {"硬解"};
    String current = softOk ? playerPrefs.getString("decode", "硬解") : "硬解";
    int selected = 0;
    for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
    new AlertDialog.Builder(this)
            .setTitle("解码方式")
            .setSingleChoiceItems(values, selected, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    playerPrefs.edit().putString("decode", values[which]).commit();
                    dialog.dismiss();
                    rebuildPlayback("解码方式：" + values[which]);
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
}

private void showAdvancedDialog() {
    new AlertDialog.Builder(this)
            .setTitle("高级")
            .setItems(new String[] {"图像显示", "声道", "音频直通"},
                    new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int which) {
                            if (which == 0) showAdvancedValueDialog("image_mode",
                                    new String[] {"自动", "SDR", "HDR"});
                            else if (which == 1) showAdvancedValueDialog("audio_channel",
                                    new String[] {"立体声", "环绕声"});
                            else showAdvancedValueDialog("audio_passthrough",
                                    new String[] {"自动", "强制开启", "关闭"});
                        }
                    })
            .setNegativeButton(R.string.cancel, null)
            .show();
}

private void showAdvancedValueDialog(final String key, final String[] values) {
    String current = playerPrefs.getString(key, values[0]);
    int selected = 0;
    for (int i = 0; i < values.length; i++) if (values[i].equals(current)) selected = i;
    new AlertDialog.Builder(this)
            .setTitle(key)
            .setSingleChoiceItems(values, selected, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    playerPrefs.edit().putString(key, values[which]).commit();
                    dialog.dismiss();
                    rebuildPlayback("高级设置已更新");
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
}
```

`showTrailerDialog(final boolean outro)` 保留 `trailerKey()`、`trailerSeconds()`、`setTrailerSeconds()`、`playedSeconds()`、`remainingSeconds()`，改为平台 `SeekBar` 对话框：

```java
private void showTrailerDialog(final boolean outro) {
    final SeekBar seek = new SeekBar(this);
    seek.setMax(720);
    seek.setProgress(trailerSeconds(outro) / 5);
    final TextView value = new TextView(this);
    value.setText(durationText(seek.getProgress() * 5));
    LinearLayout content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_top),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_none));
    content.addView(value);
    content.addView(seek, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
        public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
            value.setText(durationText(progress * 5));
        }
        public void onStartTrackingTouch(SeekBar bar) { }
        public void onStopTrackingTouch(SeekBar bar) { }
    });
    new AlertDialog.Builder(this)
            .setTitle(outro ? "片尾时长" : "片头时长")
            .setView(content)
            .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    setTrailerSeconds(outro, seek.getProgress() * 5);
                }
            })
            .setNeutralButton("设为当前" + (outro ? "剩余" : "播放") + "时间",
                    new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int which) {
                            setTrailerSeconds(outro, outro ? remainingSeconds() : playedSeconds());
                        }
                    })
            .setNegativeButton("取消", null)
            .show();
}
```

`showPlayInfo()` 和 `buildPlayInfoView()` 使用平台视图：

```java
private void showPlayInfo() {
    new AlertDialog.Builder(this)
            .setTitle(R.string.play_info)
            .setView(buildPlayInfoView())
            .setPositiveButton(R.string.close, null)
            .show();
}

private View buildPlayInfoView() {
    ScrollView scroll = new ScrollView(this);
    LinearLayout column = new LinearLayout(this);
    column.setOrientation(LinearLayout.VERTICAL);
    column.setPadding(
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical));
    scroll.addView(column, new ScrollView.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    String decode = "软解".equals(playerPrefs.getString("decode", "硬解")) ? "软解" : "硬解";
    addInfoLine(column, "播放类型", currentTechnicalLine());
    addInfoLine(column, "解码方式", decode);
    addInfoLine(column, "转码原因", transcodeReason());
    addInfoLine(column, "码率", lastCandidate == null ? "" : fmtBitrate(lastCandidate.bitrateKbps));
    addInfoLine(column, "视频编码", lastCandidate == null ? "" : prettyCodec(lastCandidate.videoCodec));
    addInfoLine(column, "音频编码", lastCandidate == null ? "" : prettyCodec(lastCandidate.audioCodec));
    addInfoLine(column, "分辨率", lastCandidate == null ? ""
            : lastCandidate.width + "×" + lastCandidate.height);
    return scroll;
}

private void addInfoLine(LinearLayout parent, String key, String value) {
    TextView line = new TextView(this);
    line.setText(key + "：" + (value == null ? "" : value));
    line.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
    line.setPadding(
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_none),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_none),
            getResources().getDimensionPixelSize(R.dimen.native_dialog_padding_vertical));
    parent.addView(line, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
}
```

- [ ] **Step 6: 用系统对话框实现选集、画质、字幕和播放结束**

`showEpisodesMenu()` 保留现有 `siblingEpisodes`、`episodeAt`、`openEpisode()`，改为 `AlertDialog.Builder.setSingleChoiceItems(labels, episodeAt, ...)`。

`showQualityMenu()`、`showRouteMenu()`、`showSubtitleMenu()` 保留现有异步读取和业务回调，只把 `UiScale.dialogContext(this)` 改为 `this`，删除 `UiScale.wrapDialog()`。

`showSubtitleAdjustDialog(final int kind)` 使用三个系统单选列表：

```java
private void showSubtitleAdjustDialog(final int kind) {
    final String[] labels;
    if (kind == ADJ_SIZE) labels = new String[] {"0.6x", "0.8x", "1.0x", "1.2x", "1.5x", "2.0x"};
    else if (kind == ADJ_POSITION) labels = new String[] {"-400", "-300", "-200", "-100", "0", "100", "200", "300", "400"};
    else labels = new String[] {"-30s", "-20s", "-10s", "-5s", "0", "+5s", "+10s", "+20s", "+30s"};
    new AlertDialog.Builder(this)
            .setTitle(kind == ADJ_SIZE ? "字幕大小" : kind == ADJ_POSITION ? "字幕位置" : "时间偏移")
            .setItems(labels, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    if (kind == ADJ_SIZE) {
                        float[] values = {0.6f, 0.8f, 1f, 1.2f, 1.5f, 2f};
                        subScale = values[which];
                    } else if (kind == ADJ_POSITION) {
                        int[] values = {-400, -300, -200, -100, 0, 100, 200, 300, 400};
                        subYOffset = values[which];
                    } else {
                        long[] values = {-30000L, -20000L, -10000L, -5000L, 0L, 5000L, 10000L, 20000L, 30000L};
                        subOffsetMs = values[which];
                    }
                    saveSubtitleAdjust();
                    refreshSubtitleGeometry();
                    requestSubtitleFrame();
                    dialog.dismiss();
                }
            })
            .setNegativeButton(R.string.cancel, null)
            .show();
}
```

`showAddSubtitleActions()` 使用 `setItems()` 列出“在线搜索/NAS 文件/关闭字幕”；`showSearchSubtitleDialog()` 的语言选择和搜索结果使用 `AlertDialog.setSingleChoiceItems()`/`setItems()`；`showNasSubtitleBrowser()` 的目录列表使用 `AlertDialog.setItems()`，保留 `loadNasDirectory()`、`addBrowserRoots()`、`addBrowserEntries()`、`nasRow()` 的数据操作但改为返回标签/点击回调；`showDeleteSubtitleDialog()` 使用系统确认框。

`showPlaybackEndedDialog()` 使用系统 AlertDialog：

```java
private void showPlaybackEndedDialog() {
    boolean hasNext = !liveMode && episodesLoaded && episodeAt >= 0
            && episodeAt + 1 < siblingEpisodes.size();
    AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle("播放结束")
            .setMessage(hasNext ? "即将播放：" + siblingEpisodes.get(episodeAt + 1).displayTitle() : item.displayTitle())
            .setPositiveButton("重新播放", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    if (player != null) { player.seekTo(0L); player.play(); }
                }
            })
            .setNegativeButton("退出播放", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) { exitPlayer(); }
            });
    if (hasNext) builder.setNeutralButton("下个视频", new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface dialog, int which) {
            openEpisode(siblingEpisodes.get(episodeAt + 1));
        }
    });
    activeDialog = builder.show();
}
```

- [ ] **Step 7: 统一功能菜单和对话框生命周期**

`showOptions()` 的系统列表改为：

```java
String[] options = {"选集", "画质", "字幕", "音轨", "倍速", "设置", "播放信息",
        "切换为 NAS 解码流", "重新加载播放方案", "重新检测设备能力", "返回片库"};
new AlertDialog.Builder(this)
        .setTitle("播放器功能")
        .setItems(options, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                if (which == 0) showEpisodesMenu();
                else if (which == 1) showQualityMenu();
                else if (which == 2) showSubtitleMenu();
                else if (which == 3) showAudioMenu();
                else if (which == 4) showSpeedMenu();
                else if (which == 5) showSettingsMenu();
                else if (which == 6) showPlayInfo();
                else if (which == 7) {
                    if (fallback == null) return;
                    fallback.onFailure(FailureReason.DECODER_ERROR, "用户在菜单里手动切换");
                } else if (which == 8) {
                    releasePlayer();
                    stallRecoveries = 0;
                    degradeLevel = 0;
                    resumeAtMs = 0L;
                    playlistWindow = 0;
                    playlistOffsetMs = 0L;
                    userPaused = false;
                    startRequested = false;
                    buildPlan();
                } else if (which == 9) {
                    App.from(PlayerActivity.this).config().invalidateCapability();
                    Intent intent = new Intent(PlayerActivity.this, BootstrapActivity.class);
                    intent.putExtra("redetect", true);
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    startActivity(intent);
                    finish();
                } else if (which == 10) {
                    finish();
                }
            }
        })
        .show();
```

加入：

```java
private void dismissPlayerDialog() {
    if (activeDialog != null && activeDialog.isShowing()) activeDialog.dismiss();
    activeDialog = null;
}
```

在 `PlayerActivity` 声明 `private AlertDialog activeDialog;`。所有播放器对话框赋值给 `activeDialog`：本 Task 每个直接使用 `new AlertDialog.Builder(this)` 的代码块，把链首改为 `activeDialog = new AlertDialog.Builder(this)`，链尾保留 `.show()`；使用 `showMenu(builder)` 的方法由 helper 赋值。`onDestroy()` 调用 `dismissPlayerDialog()` 和 `mediaController.hide()`。`dispatchKeyEvent()` 的 Back 层级保持 Task 12：系统 Dialog 先由 Dialog 自己处理，其次隐藏 MediaController，最后 `exitPlayer()`。

错误、网络提示和统一菜单入口改为：

```java
private void showErrorPanel(FailureReason reason, String detail, final Runnable retry) {
    retryOnError = retry;
    hideLoading();
    activeDialog = new AlertDialog.Builder(this)
            .setTitle(reason.title())
            .setMessage(reason.friendly(detail))
            .setPositiveButton(R.string.retry, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    if (retryOnError != null) retryOnError.run();
                }
            })
            .setNegativeButton(R.string.exit, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) { exitPlayer(); }
            })
            .show();
}

private void showNetworkUnavailable(final Runnable retry) {
    showErrorPanel(FailureReason.NETWORK_INTERRUPTED, "", retry);
}

private void showDirectLinkTip() {
    activeDialog = new AlertDialog.Builder(this)
            .setTitle(R.string.play_info)
            .setMessage("当前直连流不包含客户端可读取的字幕轨，可尝试 NAS 解码流。")
            .setPositiveButton(R.string.dialog_known, null)
            .show();
}

private void showMenu(AlertDialog.Builder builder) {
    activeDialog = builder.create();
    activeDialog.show();
}
```

`showErrorPanel()` 不再引用 `playErrorView`、`playErrorMsg`、`btnErrorRetry`、`btnErrorExit`、`errorFocusPending`；`hideErrorPanel()` 只调用 `dismissPlayerDialog()` 并把焦点交给 Surface。`retryError()` 继续调用 `retryOnError`。`showSeekIndicator()` 删除 `seekIcon.setImageResource(...)`，只设置 `seekText` 文案和可见性。

- [ ] **Step 8: 删除旧 OSD 字段和方法，保留播放状态机**

先按以下调用点表删除旧 UI 副作用，再删除字段和方法：

| 旧调用或代码 | 必须替换为 |
|---|---|
| `osdNotice.setText("…");` | `showNotice("…");` |
| `syncPlayPauseButton();` | 删除；`MediaController` 通过 `MediaPlayerControl.isPlaying()` 自动刷新 |
| `playerProgress.setProgress(permille);` | 删除；平台控制器自行读取位置 |
| `playerTime.setText(currentPositionText);` | 删除；保留 `currentPositionText` 的计算供日志/信息使用 |
| `if (expandedTabId == …) { rebuildTabList(); }` | 删除整个条件块 |
| `updateQualityButton();` | 删除；画质当前值由下次打开对话框读取 |
| `if (osdVisible && validFocusedControl() == null) …` | 删除整个条件块 |
| `menuOpen = true/false;` | 删除；对话框生命周期由系统管理 |
| `resetOsdAutoHide();` | 删除；平台控制器管理自己的显示超时 |
| `ui.removeCallbacks(osdAutoHide);` | 删除；`onDestroy()` 不再注册该回调 |
| `dismissOsdDialog();` | 改为 `dismissPlayerDialog();` |
| `showOsd();` | 保留；它只调用 `mediaController.show()` |
| `collapseOsd();` | 保留；它只调用 `mediaController.hide()` 并把焦点交给 Surface |
| `onResume()` 中的 `syncPlayPauseButton();` | 删除 |
| `onCreate()` 中的 `osdTitle.setText(...)`、`updateOsdMeta();` | 改为 `showNotice(item.displayTitle());` |

`showNotice()` 和 `noticeClear` 改为：

```java
private void showNotice(String text) {
    if (osdNotice == null) return;
    osdNotice.setText(text);
    osdNotice.setVisibility(View.VISIBLE);
    ui.removeCallbacks(noticeClear);
    ui.postDelayed(noticeClear, 2500L);
}

private final Runnable noticeClear = new Runnable() {
    public void run() {
        if (osdNotice != null) osdNotice.setVisibility(View.GONE);
    }
};
```

删除字段：`osdTitle`、`osdMeta`、`osdPanel`、`osdHeader`、`osdAutoHide`、`osdDialog`、`centerPlay`、`playPauseButton`、`playerTime`、`playerProgress`、`progressBox`、`seekIcon`、`osdFocusOrder`、`controlButtons`、`osdTabContent`、`osdTabList`、`osdEpHeader`、`osdEpGrid`、`osdEpPrev`、`osdEpNext`、`epPage`、`EPISODE_COLUMNS`、`EPISODE_PAGE_SIZE`、`episodeGridColumns`、`osdSetLeft`、`osdSetRight`、`osdSetLeftClip`、`osdSetRightClip`、`setLeftItems`、`setMidItems`、`advancedRight`、`setGroup`、`advancedItem`、`SET_GROUPS`、`pendingSettingFocus`、`lastSettingFocus`、`lastSettingCol`、`lastSettingIndex`、`tabListItems`、`expandedTabId`、`pendingRowFocus`、`tabsRebuilding`、`TAB_ITEM_ID_BASE`、`TAB_IDS`、`lastTabId`、`osdVisible`、`lastOsdFocus`、`menuOpen`、`playInfoOverlay`、`playInfoColumns`、`playInfoClose`、`playInfoShown`、`osdSubLeft`、`osdSubSelectTab`、`osdSubAdjustTab`、`subMenu`、`subAdjustOverlay`、`subAdjustPanel`、`subAdjustShown`、`subAdjustKind`、`subAdjustValue`、`subSizeTarget`、`playErrorView`、`playErrorMsg`、`btnErrorRetry`、`btnErrorExit`、`errorFocusPending`。

删除方法：`isErrorPanelShowing()`、`focusErrorPanel()`、`bindErrorButtonFocus()`、`resetOsdAutoHide()`、`dismissOsdDialog()`、`hidePlayInfo()`、`buildPlayInfoRows()`、`infoColumn()`、`infoHeader()`、`infoRow()`、`currentPanel()`、`closeTopPanel()`、`controlText()`、`visibleControlNames()`、`isFocusableControl()`、`validFocusedControl()`、`focusDefaultControl()`、`applyOsdMode()`、`relinkFocus()`、`expandTab()`、`collapseTabsIfFocusLeft()`、`isTabView()`、`collapseTabs()`、`updateOsdMeta()`、`buildEpisodeGrid()`、`isEpisodeArrow()`、`linkEpisodeFocus()`、`buildSettingsPanel()`、`buildSettingOptions()`、`applyLeftRowStyles()`、`addSettingTitle()`、`addSettingSpacer()`、`buildAutoPlaySettings()`、`addTrailerRow()`、`buildAspectSettings()`、`buildInfoSettings()`、`buildDecodeSettings()`、`buildAdvancedSettings()`、`rebuildAdvancedOptions()`、`addAdvancedOption()`、`scrollSettingRowIntoView()`、`scrollRowIntoView()`、`addSettingOption()`、`moveGridFocus()`、`moveGridFocusVertical()`、`isLeftRow()`、`settingsColumn()`、`moveSettingsPaneFocus()`、`focusFirstInColumn()`、`settingsColumnItems()`、`rememberedSettingView()`、`buildQualityRows()`、`buildSubtitleRows()`、`applySubtitlePanelInsets()`、`updateSubTileState()`、`buildSubtitleAdjustRows()`、`openSubAdjust()`、`buildSubArrowPanel()`、`buildSubSizePanel()`、`updateSubAdjustValue()`、`stepSubAdjust()`、`focusSubSizeScale()`、`closeSubAdjust()`、`newOsdDialog()`、`dialogRoot()`、`pxText()`、`textGlyph()`、`holoButton()`、`dialogButton()`、`addDialogChild()`、`addActionButton()`、`showLanguagePopup()`、`setSearchState()`、`resultRowLp()`、`searchResultRow()`、`showBrowserStatus()`、`nasRow()`、`createTabRow()`、`restoreTabFocusAfterRebuild()`、`prepareControl()`、`bindControl()`、`syncPlayPauseButton()`、`updateSpeedTabLabel()`、`rebuildTabList()`、`moveErrorFocus()`、`moveSubAdjustFocus()`、`moveHorizontalFocus()`、`moveVisibleOsdFocus()`、`focusRow()`、`focusDownInOsd()`、`focusUpInOsd()`、`moveTabFocus()`、`executeOsdAction()`、`loadEndedBackdrop()`、`marginLp()`、`playEndButton()`、`playEndButtonLp()`。

保留：`buildPlan()`、`startPlayback()`、`releasePlayer()`、Surface 回调、`replaceSurfaceView()`、`showLoading()`、`hideLoading()`、`showSeekIndicator()`、`stopSeekHold()`、`applyPendingSeek()`、`togglePlay()`、`seekBy()`、`exitPlayer()`、`loadNasLevels()`、`supportedQualities()`、`applyNasLevels()`、`syncRoutesFromNas()`、`selectQuality()`、`switchLiveRoute()`、`trailerScope()`、`trailerKey()`、`trailerSeconds()`、`setTrailerSeconds()`、`playedSeconds()`、`remainingSeconds()`、`applySurfaceAspect()`、`transcodeReason()`、`fmtBitrate()`、`trimFloat()`、`prettyCodec()`、全部字幕加载/渲染/保存方法、`loadEpisodeContext()`、`updateEpisodeControls()`、`switchEpisode()`、`autoplayNextEpisode()`、`openEpisode()`、`rebuildPlayback()`、看门狗、`progressTicker`、`subtitleTicker`、`onPause()`、`onResume()`、`onStop()`、`onDestroy()` 中的会话和播放清理逻辑。

- [ ] **Step 9: 运行播放器测试、全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.PlayerHoloRegressionTest :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 10: 提交播放器最终 UI 迁移**

```bash
git add \
  app/src/main/res/layout/activity_player_native.xml \
  app/src/main/res/values/dimens.xml \
  app/src/main/java/com/juying/medianest/ui/PlayerActivity.java \
  app/src/test/java/com/juying/medianest/ui/PlayerHoloRegressionTest.java
git commit -m "refactor(player-ui): replace OSD with native controller and dialogs"
```

---

### Task 14: 删除全部剩余自绘 UI 资源、代码和旧测试

**Files:**
- Delete: `app/src/main/java/com/juying/medianest/ui/HoloWidgets.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/HoloActivity.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/ScaledActivity.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/CanvasMetrics.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/GridMetrics.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/GridNavigation.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/HoloFocus.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/FocusEffects.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/RoundedClipLayout.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/CircleClipImageView.java`
- Delete: `app/src/main/java/com/juying/medianest/ui/OsdKeys.java`
- Delete: `app/src/main/res/drawable/holo_actionbar_tab_selector.xml`
- Delete: `app/src/main/res/drawable/holo_button_selector.xml`
- Delete: `app/src/main/res/drawable/holo_button_selector_light.xml`
- Delete: `app/src/main/res/drawable/holo_image_button_selector.xml`
- Delete: `app/src/main/res/drawable/holo_image_button_selector_light.xml`
- Delete: `app/src/main/res/drawable/holo_row_selector.xml`
- Delete: `app/src/main/res/drawable/holo_row_selector_light.xml`
- Delete: `app/src/main/res/drawable/holo_panel_background.xml`
- Delete: `app/src/main/res/drawable/holo_panel_background_light.xml`
- Delete: `app/src/main/res/drawable/holo_input_selector.xml`
- Delete: `app/src/main/res/drawable/holo_input_selector_light.xml`
- Delete: `app/src/main/res/drawable/holo_card_selector.xml`
- Delete: `app/src/main/res/drawable/holo_card_selector_light.xml`
- Delete: `app/src/main/res/drawable/holo_progress.xml`
- Delete: `app/src/main/res/drawable/holo_osd_background.xml`
- Delete: `app/src/main/res/drawable/holo_player_progress.xml`
- Delete: `app/src/main/res/drawable/holo_player_thumb.xml`
- Delete: `app/src/main/res/color/holo_text_selector.xml`
- Delete: `app/src/main/res/values/attrs.xml`
- Delete: `app/src/main/res/values/colors.xml`
- Delete: `app/src/main/res/layout/activity_main_holo.xml`
- Delete: `app/src/main/res/layout/activity_player_holo.xml`
- Delete: `app/src/main/res/layout/activity_add_server_holo.xml`
- Delete: `app/src/main/res/layout/activity_more_holo.xml`
- Delete: `app/src/main/res/layout/activity_about_holo.xml`
- Delete: `app/src/main/res/layout/activity_bootstrap.xml`
- Delete: `app/src/main/res/layout/card_poster.xml`
- Delete: `app/src/main/res/layout/card_continue.xml`
- Delete: `app/src/main/res/layout/card_episode.xml`
- Delete: `app/src/main/res/layout/card_library.xml`
- Delete: `app/src/main/res/layout/dialog_continue_actions.xml`
- Delete: `app/src/main/res/layout/holo_button.xml`
- Delete: `app/src/main/res/layout/holo_image_button.xml`
- Delete: `app/src/main/res/layout/holo_state.xml`
- Delete: `app/src/main/res/layout/holo_dialog_actions.xml`
- Delete: `app/src/main/res/layout/item_search_key.xml`
- Delete: `app/src/main/res/layout/item_server_card.xml`
- Delete: `app/src/main/res/layout/item_account_card.xml`
- Delete: `app/src/main/res/layout/player_menu_row.xml`
- Delete: `app/src/main/res/layout/row_media.xml`
- Delete: `app/src/main/res/layout/row_server.xml`
- Delete: `app/src/main/res/layout/row_section.xml`
- Delete: `app/src/test/java/com/juying/medianest/ui/CanvasMetricsTest.java`
- Delete: `app/src/test/java/com/juying/medianest/ui/GridMetricsTest.java`
- Delete: `app/src/test/java/com/juying/medianest/ui/GridNavigationTest.java`
- Delete: `app/src/test/java/com/juying/medianest/ui/HoloFocusTest.java`
- Delete: `app/src/test/java/com/juying/medianest/ui/OsdKeysTest.java`
- Delete: `app/src/test/java/com/juying/medianest/ui/HoloWidgetsResourceTest.java`
- Create: `app/src/test/java/com/juying/medianest/ui/NativeUiContractTest.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/HoloTheme.java`
- Modify: `app/src/main/res/values/styles.xml`
- Modify: `app/src/main/res/values/dimens.xml`
- Modify: `app/src/main/res/values/ids.xml`
- Modify: `app/src/test/java/com/juying/medianest/ui/HoloThemeResourceTest.java`

**Interfaces:**
- Consumes: Task 3–13 迁移后的页面与资源。
- Produces: `NativeUiContractTest`；`DesignCanvasLayout.java` 和 `UiScale.java` 作为规格明确保留的兼容类，二者只允许互相引用。

- [ ] **Step 1: 写失败的全仓自绘残留守卫**

创建 `app/src/test/java/com/juying/medianest/ui/NativeUiContractTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertTrue;

public final class NativeUiContractTest {
    @Test
    public void noLegacyUiSymbolsRemainOutsideRetainedCanvasClasses() throws Exception {
        List<String> forbidden = new ArrayList<String>();
        forbidden.add("HoloWidgets");
        forbidden.add("ScaledActivity");
        forbidden.add("HoloActivity");
        forbidden.add("HoloFocus");
        forbidden.add("GridNavigation");
        forbidden.add("GridMetrics");
        forbidden.add("CanvasMetrics");
        forbidden.add("RoundedClipLayout");
        forbidden.add("CircleClipImageView");
        forbidden.add("FocusEffects");
        forbidden.add("OsdKeys");
        for (Path file : Files.newDirectoryStream(root().resolve("app/src/main/java/com/juying/medianest/ui"))) {
            String name = file.getFileName().toString();
            if (name.equals("DesignCanvasLayout.java") || name.equals("UiScale.java")) continue;
            String source = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            for (String symbol : forbidden) {
                assertTrue(name + " still references " + symbol, !source.contains(symbol));
            }
        }
    }

    @Test
    public void contentLayoutsUseOnlyPlatformViewsAndDpSp() throws Exception {
        Path layouts = root().resolve("app/src/main/res/layout");
        for (Path file : Files.newDirectoryStream(layouts)) {
            String xml = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            assertTrue(file + " uses a custom view", !xml.contains("com.juying.medianest.ui."));
            assertTrue(file + " uses design pixels", !xml.matches("(?s).*\\d+px.*"));
            assertTrue(file + " uses a custom drawable", !xml.contains("@drawable/holo_"));
            assertTrue(file + " uses custom theme attributes", !xml.contains("?attr/holo"));
        }
    }

    @Test
    public void noCustomDrawableSelectorsOrPanelsRemain() throws Exception {
        Path drawable = root().resolve("app/src/main/res/drawable");
        for (Path file : Files.newDirectoryStream(drawable)) {
            String name = file.getFileName().toString();
            assertTrue("legacy drawable remains: " + name, !name.startsWith("holo_"));
            if (name.equals("ic_launcher_background.xml") || name.equals("ic_launcher_foreground.xml")) {
                continue;
            }
            if (name.endsWith(".xml")) {
                String xml = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                assertTrue("selector remains: " + name, !xml.contains("<selector"));
                assertTrue("shape remains: " + name, !xml.contains("<shape"));
            }
        }
    }

    @Test
    public void dependencyPolicyStillHasNoUiFrameworks() throws Exception {
        String build = read("app/build.gradle");
        assertTrue(!build.contains("androidx.appcompat"));
        assertTrue(!build.contains("androidx.recyclerview"));
        assertTrue(!build.contains("androidx.cardview"));
        assertTrue(!build.contains("com.google.android.material"));
        assertTrue(!build.contains("leanback"));
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(root().resolve(path)), StandardCharsets.UTF_8);
    }

    private static Path root() {
        Path path = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (path != null && !Files.exists(path.resolve("settings.gradle"))) path = path.getParent();
        if (path == null) throw new AssertionError("settings.gradle not found");
        return path;
    }
}
```

- [ ] **Step 2: 运行守卫确认当前残留**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.NativeUiContractTest
```

Expected: FAIL，并列出仍存在的旧符号或资源。

- [ ] **Step 3: 删除旧 UI 类和资源**

按 Files 列表删除旧类、旧布局、`holo_*` drawable、`holo_text_selector.xml`、`attrs.xml` 和 `colors.xml`。删除前用以下命令确认没有运行时引用：

```bash
git grep -n -E 'HoloWidgets|ScaledActivity|HoloActivity|HoloFocus|GridNavigation|GridMetrics|CanvasMetrics|RoundedClipLayout|CircleClipImageView|FocusEffects|OsdKeys|@drawable/holo_|R\.drawable\.holo_|\?attr/holo' -- app/src/main || true
```

Expected: 输出为空；若有命中，修复对应迁移页后再删除。保留的 `DesignCanvasLayout.java` 与 `UiScale.java` 只允许互相引用，任何其他运行时文件引用都按残留处理。

- [ ] **Step 4: 精简主题、尺寸和 ID 资源**

`styles.xml` 只保留 `AppTheme.NativeDark`、`AppTheme.NativeLight`、`Native.PlayerTheme`、`Native.Bootstrap`；不得保留 `Holo.*` 自绘样式或 `android:windowActionBarOverlay=true`。

`dimens.xml` 只保留 `native_*` dp 尺寸；删除所有设计像素和播放器 OSD 尺寸。`ids.xml` 只保留仍在 XML 或 Java 中使用的 ID；删除 `search_keyboard`、`theme_dark`、`theme_light` 和已删除布局专用 ID。

`HoloTheme.java` 删除旧 `contentStyle()`，保留 `platformStyle()`、`PLAYER_STYLE`、`BOOTSTRAP_STYLE`、`restart()`。本 Task 不得修改 `PlayerActivity` 的主题生命周期：保留 `extends PlatformActivity`、`super.onCreate()` 前的 `setTheme(HoloTheme.PLAYER_STYLE);` 和空操作 `applyContentTheme()` 覆盖，也不得把 `Native.PlayerTheme` 改为内容页双主题之一：

```java
public static final int PLAYER_STYLE = R.style.Native_PlayerTheme;
public static final int BOOTSTRAP_STYLE = R.style.Native_Bootstrap;
```

- [ ] **Step 5: 删除旧测试并重写主题测试**

删除 Files 列表中的六个旧测试。保留 `HoloThemeResourceTest.java` 末尾现有 helper，将测试方法重写为：

```java
@Test
public void finalThemesArePlatformOnlyAndPlayerKeepsVideoLayersUnscaled() throws Exception {
    String styles = source("app/src/main/res/values/styles.xml");
    assertFalse(styles.contains("@style/AppTheme.HoloDark"));
    assertFalse(styles.contains("Holo.Button"));
    assertFalse(styles.contains("?attr/holo"));
    assertTrue(styles.contains("parent=\"@android:style/Theme.Holo\""));
    assertTrue(styles.contains("parent=\"@android:style/Theme.Holo.Light.DarkActionBar\""));
    assertTrue(styles.contains("<style name=\"Native.PlayerTheme\" parent=\"@android:style/Theme.Holo.NoActionBar\">"));

    String player = source("app/src/main/java/com/juying/medianest/ui/PlayerActivity.java");
    assertTrue(player.contains("extends PlatformActivity"));
    int playerTheme = player.indexOf("setTheme(HoloTheme.PLAYER_STYLE);");
    int superCreate = player.indexOf("super.onCreate(savedInstanceState);");
    assertTrue("Player theme must remain set before PlatformActivity.onCreate",
            playerTheme >= 0 && superCreate > playerTheme);
    String themeHook = method(player, "protected void applyContentTheme(");
    assertFalse("Player must keep opting out of the content-page theme",
            themeHook.contains("super.applyContentTheme()") || themeHook.contains("contentStyle()"));

    Document layout = xml("app/src/main/res/layout/activity_player_native.xml");
    assertEquals("FrameLayout", layout.getDocumentElement().getTagName());
    assertEquals("@+id/player_surface", rootChildId(layout, 0));
    assertEquals("@+id/player_subtitle", rootChildId(layout, 1));
    assertEquals("@+id/player_controller_host", rootChildId(layout, 2));
}

private static String method(String source, String signature) {
    int start = source.indexOf(signature);
    assertTrue(signature, start >= 0);
    int body = source.indexOf('{', start);
    int depth = 0;
    for (int i = body; i < source.length(); i++) {
        char c = source.charAt(i);
        if (c == '{') depth++;
        if (c == '}' && --depth == 0) return source.substring(start, i + 1);
    }
    throw new AssertionError("Unterminated method: " + signature);
}

private static String rootChildId(Document layout, int index) {
    NodeList children = layout.getDocumentElement().getChildNodes();
    int elementIndex = 0;
    for (int i = 0; i < children.getLength(); i++) {
        if (children.item(i) instanceof Element) {
            if (elementIndex == index) return ((Element) children.item(i)).getAttribute("android:id");
            elementIndex++;
        }
    }
    return null;
}
```

- [ ] **Step 6: 运行全量 JVM 测试和构建**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Expected: 全部 PASS。

- [ ] **Step 7: 提交自绘清理**

```bash
git add -A -- \
  app/src/main/java/com/juying/medianest/ui \
  app/src/main/res \
  app/src/test/java/com/juying/medianest/ui
git commit -m "refactor(ui): remove legacy custom Holo widgets and resources"
```

Expected: 提交只包含 UI 源码、资源和 UI 测试。

---

### Task 15: 全量静态、JVM、lint、资源和非视觉层验证

**Files:**
- Test: `app/src/test/java/com/juying/medianest/ui/NativeUiContractTest.java`
- Test: `app/src/test/java/com/juying/medianest/ui/SdkBaselineTest.java`
- Test: `app/src/test/java/com/juying/medianest/core/util/LTest.java`
- Test: `app/src/test/java/com/juying/medianest/core/util/SensitiveTest.java`
- Test: `app/src/test/java/com/juying/medianest/data/api/HttpStackTest.java`
- Test: `app/src/test/java/com/juying/medianest/data/api/JellyfinHttpStackTest.java`

**Interfaces:**
- Consumes: Task 1 提交 SHA、Task 14 后的稳定代码。
- Produces: 可复现的全量验证结果；不改变业务行为。

- [ ] **Step 1: 清理并执行完整构建、JVM 测试和 lint**

```bash
./gradlew clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Expected: 三项任务成功；生成 `app/build/outputs/apk/debug/app-debug.apk` 和 lint 报告。

- [ ] **Step 2: 强制 lint Error 为零**

```bash
python - <<'PY'
import xml.etree.ElementTree as ET
path = 'app/build/reports/lint-results-debug.xml'
root = ET.parse(path).getroot()
errors = [issue for issue in root.findall('issue') if issue.get('severity') == 'Error']
for issue in errors:
    print(issue.get('id'), issue.get('message'))
if errors:
    raise SystemExit('lint errors: %d' % len(errors))
print('lint errors: 0')
PY
```

Expected: `lint errors: 0`。`abortOnError=false` 不能作为跳过 lint 的理由。

- [ ] **Step 3: 校验 APK badging**

```bash
AAPT2=$(find "$ANDROID_HOME/build-tools" -maxdepth 2 -name aapt2 -type f | sort -V | tail -n 1)
"$AAPT2" dump badging app/build/outputs/apk/debug/app-debug.apk
```

Expected: `sdkVersion:'16'`、`targetSdkVersion:'27'`，launcherable activity 为 `com.juying.medianest.ui.BootstrapActivity`。

- [ ] **Step 4: 校验依赖图没有新增 UI 框架**

```bash
./gradlew :app:dependencies --configuration debugRuntimeClasspath
```

Expected: 不出现 `androidx.appcompat`、`androidx.recyclerview`、`androidx.cardview`、`com.google.android.material`、`leanback`；ExoPlayer 既有 AndroidX 传递依赖保持原样。

- [ ] **Step 5: 执行最终资源扫描**

```bash
git grep -n -E 'HoloWidgets|ScaledActivity|HoloActivity|HoloFocus|GridNavigation|GridMetrics|CanvasMetrics|RoundedClipLayout|CircleClipImageView|FocusEffects|OsdKeys|@drawable/holo_|R\.drawable\.holo_|\?attr/holo|DesignCanvasLayout|UiScale' -- app/src/main ':(exclude)app/src/main/java/com/juying/medianest/ui/DesignCanvasLayout.java' ':(exclude)app/src/main/java/com/juying/medianest/ui/UiScale.java' || true
```

Expected: 输出为空。路径排除只忽略 `DesignCanvasLayout.java` 和 `UiScale.java` 文件自身；二者可以互相引用，但其他 Activity、Java 文件或布局中的任何引用仍必须命中并修复。

- [ ] **Step 6: 比较非视觉层与 Task 1 基线**

```bash
BASELINE=$(git log --format=%H --grep='^fix(ui): persist server-wide removal tombstones$' -1)
test -n "$BASELINE"
git diff --exit-code "$BASELINE" HEAD -- \
  app/src/main/java/com/juying/medianest/player \
  app/src/main/java/com/juying/medianest/domain \
  app/src/main/java/com/juying/medianest/data \
  app/src/main/java/com/juying/medianest/core \
  app/src/main/java/com/juying/medianest/app/App.java \
  app/src/main/jni \
  app/build.gradle \
  gradle.properties \
  settings.gradle \
  app/proguard-rules.pro
```

Expected: 无差异；`BASELINE` 必须通过 Task 1 的提交信息精确定位，不能跳过比较。

- [ ] **Step 7: 检查敏感信息和意外文件**

```bash
git diff --check
git status --short
git diff --name-only "$BASELINE" HEAD
```

Expected: 无密钥、令牌、真实账号、`TV_SERIAL` 值、原始 logcat、APK 或构建产物进入提交。

- [ ] **Step 8: 如有修复，重新跑全量验证并提交**

若本 Task 发现测试或 lint 问题，只修改 UI/测试/资源文件，修复后重跑 Step 1–7，并创建新提交：

```bash
git add -A -- \
  app/src/main/java/com/juying/medianest/ui \
  app/src/main/res \
  app/src/test/java/com/juying/medianest/ui
git commit -m "test(ui): fix native Holo verification findings"
```

若无需修复，不创建空提交。

---

### Task 16: 真机双主题、DPAD 与页面矩阵验收

**Files:**
- Test: 运行时真机，不创建仓库文件。

**Interfaces:**
- Consumes: Task 15 的 APK、运行时 `TV_SERIAL`、已配置的 Jellyfin/fnOS 测试账号。
- Produces: 双主题和遥控器交互的真机通过记录；不提交敏感信息。

- [ ] **Step 1: 检查设备、分辨率、密度和 APK**

```bash
: "${TV_SERIAL:?TV_SERIAL must be set}"
adb -s "$TV_SERIAL" get-state
adb -s "$TV_SERIAL" shell wm size
adb -s "$TV_SERIAL" shell wm density
adb -s "$TV_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "$TV_SERIAL" shell am start -n com.juying.medianest.app/com.juying.medianest.ui.BootstrapActivity
```

Expected: 设备 online，APK 安装成功，启动页进入服务器页或首页。

- [ ] **Step 2: 在 Holo Dark 下逐页验证 DPAD**

使用真实遥控器依次进入：首页五个 Tab、媒体库、继续观看、分类网格、详情、季/选集、人物、搜索、服务器、添加服务器、登录、账号、设置、更多、关于。每页验证：

- 左/右切换 ActionBar Tab 或平台列表项，下键进入首个内容项。
- 上/下/左/右不跳到隐藏、禁用或已移除控件。
- OK 触发当前平台控件，Back 返回上一页，Menu 打开可用菜单。
- GridView/ListView 自动滚动并保持焦点可见。
- 720p/1080p/4K 实际分辨率分别记录；无法切换时明确标注“未执行”，不得标通过。

- [ ] **Step 3: 切换浅色主题并验证受控重启**

设置 → 界面主题 → 浅色内容 + 深色 Action Bar。Expected: 应用清空任务栈并重启，首页及全部页面使用浅色 Holo 内容和深色 ActionBar；无残留深色自绘面板。重复 Step 2。

- [ ] **Step 4: 验证平台 Preference 和系统 IME**

设置页验证语言、评分、清晰度、已观看标记和主题均为平台 Preference 控件；修改后立即保存并同步服务端。搜索页点击 EditText 弹出系统 IME，输入中文/英文，清空和历史点击可用，结果 GridView 可滚动。

- [ ] **Step 5: 记录结果并结束本轮**

只记录通过/失败/未执行和脱敏原因，不记录账号、地址或令牌。本轮结束进入关机菜单“单独听”；下一轮用遥控器唤醒。

---

### Task 17: 真机 Jellyfin/fnOS、播放、字幕和会话清理矩阵

**Files:**
- Test: 运行时真机和服务器管理界面，不创建仓库文件。

**Interfaces:**
- Consumes: Task 16 通过的双主题设备、Jellyfin/fnOS 测试账号、媒体库、点播/直播样本。
- Produces: 双 Provider 播放与清理验收记录；不提交敏感信息。

- [ ] **Step 1: 分别登录 Jellyfin 和 fnOS，巡检页面**

对每个 Provider 验证：服务器发现/手动添加、登录、账号切换、首页媒体库/继续观看、电影/剧集/直播、详情、季集、人物、搜索、收藏/已看、设置同步。Expected: 页面数据与现有 Provider 行为一致。

- [ ] **Step 2: 验证点播和直播播放**

每个 Provider 至少播放一部电影、一集剧集和一条直播：

- MediaController 播放/暂停、快进/快退、进度 seek。
- 选集切换、音轨切换、倍速、画质/线路切换。
- 错误时系统 AlertDialog 可重试/退出，回退状态机仍能切换候选或内核。
- 先验证 MediaPlayer，再制造一次解码失败或使用设备既有路径验证 ExoPlayer；不得修改 `EngineFactory` 或 `PlayerEngine`。

- [ ] **Step 3: 验证字幕和 Surface**

- 关闭字幕、选择 NAS 外挂字幕、内嵌字幕转码、在线字幕、NAS 文件字幕、本地 SRT/VTT/ASS。
- 调整时间偏移、大小和位置后立即渲染并保存。
- seek 后字幕恢复，切集/切后台/回前台后无旧字幕残留。
- Surface 出画无缩放黑边异常；`replaceSurfaceView()` 后仍正常出画。

- [ ] **Step 4: 验证退出和清理**

播放结束后退出，检查：

- NAS 管理界面无活动播放会话或转码任务。
- 无迟到续期、`AuthProxy`/`LiveProxy` 看门狗和预取残留。
- 客户端无重复心跳、无旧 `play_link` 被重新绑定。
- 再进入同一媒体可正常起播，说明旧会话已释放。

可用以下命令检查客户端进程和崩溃日志，但不得把原始日志写入仓库：

```bash
adb -s "$TV_SERIAL" logcat -c
adb -s "$TV_SERIAL" shell am force-stop com.juying.medianest.app
adb -s "$TV_SERIAL" shell ps | grep medianest || true
adb -s "$TV_SERIAL" logcat -d -v brief -s AndroidRuntime:F FnTV:V
```

Expected: 无 Activity 泄漏、WindowLeaked、播放器释放异常或会话重复回收错误。

- [ ] **Step 5: 恢复电视状态**

所有主动测试结束后进入关机菜单“单独听”。下一轮使用遥控器唤醒。

---

### Task 18: AOCI 最终维护、提交和分支收尾

**Files:**
- Modify: AOCI 维护工具实际报告的被管理路径；不得预先猜测或批量写入未报告路径。

**Interfaces:**
- Consumes: Task 15–17 的最终稳定状态和真机结果。
- Produces: 与当前源码一致的 AOCI 认知；最终提交保留在本地分支。

- [ ] **Step 1: 确认最终稳定状态**

```bash
git status --short
git diff --check
```

Expected: 业务代码、资源、测试和文档已提交；若仍有未提交修改，先完成对应 Task 的提交。

- [ ] **Step 2: 只调用一次 AOCI 维护**

调用当前会话可用的 `aoci_maintain`，提交当前最终稳定状态。Expected: 返回 `aligned=true`、`status=applied`，或返回需要 Host 模型按证据更新的真实 candidates。

- [ ] **Step 3: 按维护结果处理候选**

若返回真实 candidates，先读取当前 Header 和每个受影响对象，按工具签发的批次原样保留路径与 domain 身份，通过 `aoci_update_entry` 一次提交完整候选集合；`remaining` 非零时在当前批次成功 Apply 后重新调用 Maintain。不得猜测语义、截断批次或绕过 repair/stopped 状态。

- [ ] **Step 4: 提交 AOCI 托管资产**

仅暂存维护工具实际修改的文件：

```bash
git status --short
git add aoci.txt aoci.meta.txt aoci.code.txt
git commit -m "docs: align AOCI with native Holo migration"
```

若维护没有产生文件变更，不创建空提交。

- [ ] **Step 5: 最终核对，不推送**

```bash
git status --short
git log --oneline --decorate -20
git branch --show-current
```

Expected: 工作树干净，当前分支为 `feature/holo-ui-redesign`，Task 1–15 的代码/测试/文档提交和必要的 AOCI 提交均在本地；不得执行 `git push`。
