# MediaNest Holo UI Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将 MediaNest 全部电视页面与播放器 OSD 替换为单一、可重启切换的 Android 4.0.4 Holo 视觉体系，同时保持 Provider、播放内核、字幕、会话、Surface 与原生库逻辑不变。

**Architecture:** UI 继续通过 `MediaUseCases -> MediaApi -> FnNasApi/JellyfinApi` 获取数据；页面 Activity 只负责编排、状态恢复与遥控器交互。新增纯 JVM 主题、画布、网格与 OSD 策略类，Android 层通过 `HoloActivity`、`HoloWidgets`、原生 ActionBar 与共享 Holo 资源呈现；`PlayerActivity` 仅重写输入映射和呈现层，播放状态机及 `player/`、`domain/`、`data/`、`core/`、`jni/` 保持字节级不变。

**Tech Stack:** Java 8、Android SDK 36、原生 `android.app.Activity`/`ActionBar`/`Tab`/`AlertDialog`、XML StateListDrawable、现有 ImageLoader、ExoPlayer 2.19.1、MediaPlayer、Conscrypt 2.5.3、libass、JUnit 4.13.2；不新增 AndroidX UI、Material、AppCompat 或 Leanback 依赖，保留 ExoPlayer 既有 AndroidX 传递依赖。

**Spec:** `docs/superpowers/specs/2026-11-29-holo-ui-redesign-design.md`

## Global Constraints

- 兼容基线必须逐字保持：`minSdk 16`、`targetSdk 27`、`compileSdk 36`；不得降到 API 14。
- 不得新增 AndroidX UI、Material Design、AppCompat、CardView、Leanback、RecyclerView 或任何新版播放器依赖；ExoPlayer 2.19.1 已有 AndroidX 传递依赖保持现状。
- `gradle.properties` 必须保持 `android.useAndroidX=true`、`android.enableJetifier=false`；现有 Guava 强制版本 `31.1-android` 与 NDK `16.1.4479499` 不得改变。
- 全部内容页使用原生 ActionBar；首页使用 `NAVIGATION_MODE_TABS`，二级页显示标题与向上导航；ActionBar 使用 overlay，不自绘仿 ActionBar。
- 设计坐标系固定为 `1920x1080`；内容画布必须先扣除 ActionBar 实际高度，再以可用宽高的最小比例等比缩放，缩放原点移到 inset 下方。
- 默认主题为 Holo Dark；第二套主题为浅色内容 + 深色 ActionBar；主题只保存稳定枚举键，设置保存后通过清空任务栈的受控重启生效。
- 播放器始终使用深色 Holo、全屏、无 ActionBar；Surface 与字幕层必须留在未缩放根层，控制层必须位于 `DesignCanvasLayout` 内。
- 所有交互控件必须区分 normal、focused、pressed、selected、disabled；焦点为 Holo Blue `#33B5E5` 描边，当前项选中不得与焦点共用同一视觉状态。
- 每个页面必须有可聚焦的加载、空、错误与重试状态；弹窗打开时背景不可聚焦，返回后恢复触发控件。
- DPAD 必须使用真实遥控器验证；隐藏、移除、禁用的控件不得参与焦点搜索；选集网格边界不得跳到视图切换或演职人员。
- 播放器隐藏 OSD 时左/右 seek、确认播放/暂停；显示 OSD 时方向键只移动可见焦点；5 秒无操作隐藏；返回逐层关闭面板、隐藏 OSD、退出播放。
- 保留 `PlaybackCoordinator`、`PlayerEngine`、`EngineFactory`、`AuthProxy`、`LiveProxy`、`PlaySessionKeeper`、`HlsVtt`、`HlsClock`、libass、字幕策略、seek 防抖、会话续期、Surface 重建与 MStar 顺序。
- `PlayerActivity` 可以保留播放状态机，但不得保留任何旧 UI 控件、旧配色、旧胶囊、旧图标字体或旧焦点框。
- 不修改 `MediaApi`、Provider 协议、选流策略、账号语义、收藏/已看/进度接口、HTTP 栈、Jellyfin/fnOS 网络实现或 JNI；本计划是 UI 计划，设计文档 4.5/4.6 的网络改造须另立计划。
- 所有页面必须用 Jellyfin 与 fnOS 同一测试账号回归；未执行项不得标记通过；测试账号、令牌、内部地址、会话快照与日志不得进入仓库。
- 每个 Task 结束必须运行该任务的验证命令并创建独立 Git 提交；不得 push，不得把多个逻辑阶段合并成一个提交。
- 当前工作树已有用户未提交的 `.gitignore` 与 `docs/superpowers/` 变更；实施前必须核对并只暂存本计划任务明确列出的文件。
- 最终交付前执行一次 AOCI 认知维护；维护后若再修改受管理对象，必须重新维护。

## 联合执行顺序

1. 先提交规格、两份计划与 `.gitignore`，不包含业务代码：

```bash
git add .gitignore \
  docs/superpowers/specs/2026-11-29-holo-ui-redesign-design.md \
  docs/superpowers/plans/2026-11-29-holo-ui-redesign.md \
  docs/superpowers/plans/2026-11-29-provider-http-optimization.md
git commit -m "docs: add Holo UI and provider HTTP implementation plans"
```

2. 先执行 `docs/superpowers/plans/2026-11-29-provider-http-optimization.md` 的 Task 1–13，因为它会修改 `data/`、`player/`、`ImageLoader` 与若干 UI 调用点。
3. 网络计划完成后记录 `UI_BASELINE=$(git rev-parse HEAD)`，再执行本 UI 计划；Task 17 的非视觉层比较以该提交为基线。
4. UI 计划 Task 19 是全部受管理对象的最终稳定点，只在该处执行一次 AOCI 维护；网络计划 Task 13 的 AOCI 步骤保持 deferred。
5. 所有提交保留在 `feature/holo-ui-redesign`，不推送远端。

## 实施前检查与文件职责

### 当前实现认知

- `MainActivity.java` 同时保留旧左侧导航字段与 `OfficialHomeRenderer` 的飞牛顶栏逻辑；新实现删除两者，首页数据渲染复用 `renderContent()` 的 home 分支。
- `DetailActivity.java`、`PersonDetailActivity.java` 与大多数辅助页是 Java 动态建视图；保留其数据加载、点击业务与线程取消语义，仅替换构建视图、配色、背景与焦点方法。
- `PlayerActivity.java` 为 8650 行，UI 与播放状态机高度交织；只允许修改本计划明确列出的 UI 字段、`onCreate()` 的主题与布局绑定、`bindPlayerChrome()`、OSD/面板构建、`dispatchKeyEvent()` 和生命周期中的 UI 清理调用。
- `activity_player.xml` 已区分未缩放 Surface/字幕层与缩放控制层；新布局保留该 z 序契约。
- 当前没有单元测试目录；先建立纯 JVM 测试，再引入主题、画布与按键策略。

### 最终文件职责

- `HoloActivity.java`：主题应用、ActionBar 开关、向上导航、实际 ActionBar inset 绑定、受控重启。
- `ThemeChoice.java`/`ThemePrefs.java`/`HoloTheme.java`：稳定主题键、非法值回退、SharedPreferences 与主题资源映射。
- `CanvasMetrics.java`：不依赖 Android 的缩放与偏移计算；`UiScale`/`DesignCanvasLayout` 只做 Android 呈现。
- `HoloWidgets.java`：统一按钮、图标按钮、徽标、状态页、对话框与焦点属性，不再允许页面散落硬编码颜色。
- `GridNavigation.java`/`HoloFocus.java`：纯网格边界策略与 Android 焦点 ID 绑定。
- `OsdKeys.java`：纯 JVM OSD/面板/返回键策略；`PlayerActivity` 只执行动作，不重复维护第二套规则。
- `activity_player_holo.xml`：唯一播放器 UI；Surface、字幕、控制画布、OSD、选集、轨道、倍速、设置、信息、错误与加载层。
- `activity_main_holo.xml`/`res/menu/main.xml`：唯一首页内容容器与原生 ActionBar 菜单。

---

### Task 1: 固定 SDK 基线并建立纯 JVM 测试入口

**Files:**
- Modify: `app/build.gradle:69-90`
- Modify: `gradle.properties:7`
- Create: `app/src/test/java/com/juying/medianest/ui/SdkBaselineTest.java`

**Interfaces:**
- Consumes: 仓库根目录、`settings.gradle`、`app/build.gradle`、`gradle.properties`。
- Produces: `./gradlew :app:testDebugUnitTest` 可运行；后续测试统一使用 JUnit 4。

- [ ] **Step 1: 添加 JUnit 4 测试依赖**

在 `app/build.gradle` 的 `dependencies` 末尾加入：

```groovy
    testImplementation 'junit:junit:4.13.2'
```

- [ ] **Step 2: 写失败的 SDK 守卫测试**

创建 `app/src/test/java/com/juying/medianest/ui/SdkBaselineTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class SdkBaselineTest {
    @Test
    public void sdkAndDependencyPolicyIsPinned() throws Exception {
        Path root = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("settings.gradle"))) {
            root = root.getParent();
        }
        assertTrue("settings.gradle not found", root != null);

        String appBuild = read(root.resolve("app/build.gradle"));
        String properties = read(root.resolve("gradle.properties"));

        assertTrue(appBuild.contains("compileSdk 36"));
        assertTrue(appBuild.contains("project.findProperty('fn.minSdk') ?: '16'"));
        assertTrue(appBuild.contains("project.findProperty('fn.targetSdk') ?: '27'"));
        assertTrue(properties.contains("fn.minSdk=16"));
        assertTrue(properties.contains("fn.targetSdk=27"));
        assertFalse(appBuild.contains("androidx."));
        assertFalse(appBuild.contains("com.google.android.material"));
        assertFalse(appBuild.contains("androidx.appcompat"));
        assertFalse(appBuild.contains("androidx.recyclerview"));
        assertTrue(properties.contains("android.enableJetifier=false"));
        assertTrue(properties.contains("android.useAndroidX=true"));
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
```

- [ ] **Step 3: 运行守卫并确认现有基线可构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.SdkBaselineTest
```

Expected: PASS；该测试是现有构建基线的特征守卫，不是新功能 RED/GREEN 测试。

- [ ] **Step 4: 保持 AndroidX 与 Jetifier 现状**

确认 `gradle.properties` 保持：

```properties
android.useAndroidX=true
android.enableJetifier=false
```

不得关闭 AndroidX：ExoPlayer 2.19.1 的既有传递依赖需要它。只禁止新增 AndroidX UI/Material 依赖。

- [ ] **Step 5: 重跑测试与资源处理**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.SdkBaselineTest :app:processDebugResources
```

Expected: PASS；现有无 AndroidX 依赖的应用仍可生成资源。

- [ ] **Step 6: 提交测试基线**

```bash
git add app/build.gradle gradle.properties app/src/test/java/com/juying/medianest/ui/SdkBaselineTest.java
git commit -m "test: pin SDK baseline and add JVM guards"
```

---

### Task 2: 实现双 Holo 主题偏好与受控重启

**Files:**
- Create: `app/src/main/java/com/juying/medianest/ui/ThemeChoice.java`
- Create: `app/src/main/java/com/juying/medianest/ui/ThemePrefs.java`
- Create: `app/src/main/java/com/juying/medianest/ui/HoloTheme.java`
- Create: `app/src/main/java/com/juying/medianest/ui/HoloActivity.java`
- Create: `app/src/main/res/values/attrs.xml`
- Modify: `app/src/main/res/values/styles.xml`
- Modify: `app/src/main/res/values/colors.xml`
- Modify: `app/src/main/AndroidManifest.xml:28-36`
- Create: `app/src/test/java/com/juying/medianest/ui/ThemeChoiceTest.java`

**Interfaces:**
- Consumes: `SharedPreferences`、`android.app.ActionBar`、`android.R.style.Theme_Holo`。
- Produces:
  - `ThemeChoice.decode(String) -> ThemeChoice`
  - `ThemeChoice.key() -> String`
  - `ThemePrefs.get(Context) -> ThemeChoice`
  - `ThemePrefs.set(Context, ThemeChoice) -> void`
  - `HoloTheme.contentStyle(ThemeChoice) -> int`
  - `HoloTheme.restart(Context) -> void`
  - `HoloActivity extends ScaledActivity`
  - `HoloActivity.enableActionBar(boolean) -> void`

- [ ] **Step 1: 写主题回退测试**

创建 `app/src/test/java/com/juying/medianest/ui/ThemeChoiceTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class ThemeChoiceTest {
    @Test
    public void missingOrCorruptValueFallsBackToDark() {
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode(null));
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode(""));
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode("material-light"));
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode("999"));
    }

    @Test
    public void onlyStableKeysAreAccepted() {
        assertEquals(ThemeChoice.DARK, ThemeChoice.decode("dark"));
        assertEquals(ThemeChoice.LIGHT, ThemeChoice.decode("light"));
        assertEquals("dark", ThemeChoice.DARK.key());
        assertEquals("light", ThemeChoice.LIGHT.key());
    }
}
```

- [ ] **Step 2: 运行测试确认类缺失**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.ThemeChoiceTest
```

Expected: FAIL with `cannot find symbol ThemeChoice`。

- [ ] **Step 3: 实现纯 Java 主题枚举**

创建 `app/src/main/java/com/juying/medianest/ui/ThemeChoice.java`：

```java
package com.juying.medianest.ui;

public enum ThemeChoice {
    DARK("dark"),
    LIGHT("light");

    private final String key;

    ThemeChoice(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public static ThemeChoice decode(String value) {
        if ("light".equals(value)) {
            return LIGHT;
        }
        return DARK;
    }
}
```

- [ ] **Step 4: 实现偏好、主题映射与内容基类**

创建 `ThemePrefs.java`：

```java
package com.juying.medianest.ui;

import android.content.Context;
import android.content.SharedPreferences;

public final class ThemePrefs {
    private static final String FILE = "medianest_holo_theme";
    private static final String KEY = "theme";

    private ThemePrefs() {
    }

    public static ThemeChoice get(Context context) {
        return ThemeChoice.decode(context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getString(KEY, ThemeChoice.DARK.key()));
    }

    public static void set(Context context, ThemeChoice choice) {
        ThemeChoice safe = choice == null ? ThemeChoice.DARK : choice;
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString(KEY, safe.key()).apply();
    }
}
```

创建 `HoloTheme.java`：

```java
package com.juying.medianest.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import com.juying.medianest.app.R;

public final class HoloTheme {
    public static final int PLAYER_STYLE = R.style.PlayerTheme;

    private HoloTheme() {
    }

    public static int contentStyle(ThemeChoice choice) {
        return choice == ThemeChoice.LIGHT
                ? R.style.AppTheme_HoloLight : R.style.AppTheme_HoloDark;
    }

    public static void restart(Context context) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (launch == null) {
            launch = new Intent(context, BootstrapActivity.class);
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        context.startActivity(launch);
        if (context instanceof Activity) {
            ((Activity) context).finish();
        }
    }
}
```

创建 `HoloActivity.java`：

```java
package com.juying.medianest.ui;

import android.app.ActionBar;
import android.os.Bundle;
import android.view.Window;

public class HoloActivity extends ScaledActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(HoloTheme.contentStyle(ThemePrefs.get(this)));
        if (!usesActionBar()) {
            requestWindowFeature(Window.FEATURE_NO_TITLE);
        }
        super.onCreate(savedInstanceState);
    }

    protected boolean usesActionBar() {
        return true;
    }

    protected void enableActionBar(boolean up) {
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setDisplayHomeAsUpEnabled(up);
            bar.setHomeButtonEnabled(up);
        }
    }
}
```

- [ ] **Step 5: 添加主题资源与主题属性**

创建 `values/attrs.xml`，声明 API 16 可用的原生主题属性：

```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <declare-styleable name="HoloTheme">
        <attr name="holoBackground" format="color" />
        <attr name="holoSurface" format="color" />
        <attr name="holoSurfaceRaised" format="color" />
        <attr name="holoDivider" format="color" />
        <attr name="holoText" format="color" />
        <attr name="holoTextSecondary" format="color" />
        <attr name="holoAccent" format="color" />
        <attr name="holoSelected" format="color" />
        <attr name="holoDisabled" format="color" />
    </declare-styleable>
</resources>
```

在 `values/colors.xml` 加入以下语义色，后续页面只引用这些名称：

```xml
    <color name="holo_background">#FF0B0E12</color>
    <color name="holo_surface">#FF171D24</color>
    <color name="holo_surface_raised">#FF20262D</color>
    <color name="holo_divider">#FF343B44</color>
    <color name="holo_text">#FFF2F4F7</color>
    <color name="holo_text_secondary">#FF9AA3AD</color>
    <color name="holo_accent">#FF33B5E5</color>
    <color name="holo_selected">#FF1E5D78</color>
    <color name="holo_disabled">#FF5F6B76</color>
    <color name="holo_light_background">#FFF2F2F2</color>
    <color name="holo_light_surface">#FFFFFFFF</color>
    <color name="holo_light_selected">#FFD6EEF8</color>
    <color name="holo_light_text">#FF20262D</color>
    <color name="holo_light_text_secondary">#FF5F6B76</color>
    <color name="holo_light_divider">#FFCFD5DB</color>
    <color name="holo_actionbar">#FF20262D</color>
    <color name="holo_player_background">#FF000000</color>
    <color name="holo_player_panel">#E60B0E12</color>
```

在 `values/styles.xml` 的 `<resources>` 内加入：

```xml
    <style name="AppTheme.HoloDark" parent="@android:style/Theme.Holo">
        <item name="android:windowActionBar">true</item>
        <item name="android:windowActionBarOverlay">true</item>
        <item name="android:windowNoTitle">false</item>
        <item name="android:windowBackground">@color/holo_background</item>
        <item name="android:colorBackground">@color/holo_background</item>
        <item name="android:textColorPrimary">@color/holo_text</item>
        <item name="android:textColorSecondary">@color/holo_text_secondary</item>
        <item name="holoBackground">@color/holo_background</item>
        <item name="holoSurface">@color/holo_surface</item>
        <item name="holoSurfaceRaised">@color/holo_surface_raised</item>
        <item name="holoDivider">@color/holo_divider</item>
        <item name="holoText">@color/holo_text</item>
        <item name="holoTextSecondary">@color/holo_text_secondary</item>
        <item name="holoAccent">@color/holo_accent</item>
        <item name="holoSelected">@color/holo_selected</item>
        <item name="holoDisabled">@color/holo_disabled</item>
        <item name="android:actionBarStyle">@style/Holo.ActionBar</item>
        <item name="android:actionBarTabStyle">@style/Holo.ActionBarTab</item>
        <item name="android:actionBarTabTextStyle">@style/Holo.ActionBarTabText</item>
    </style>

    <style name="AppTheme.HoloLight" parent="@android:style/Theme.Holo.Light.DarkActionBar">
        <item name="android:windowActionBar">true</item>
        <item name="android:windowActionBarOverlay">true</item>
        <item name="android:windowNoTitle">false</item>
        <item name="android:windowBackground">@color/holo_light_background</item>
        <item name="android:colorBackground">@color/holo_light_background</item>
        <item name="android:textColorPrimary">@color/holo_light_text</item>
        <item name="android:textColorSecondary">@color/holo_light_text_secondary</item>
        <item name="holoBackground">@color/holo_light_background</item>
        <item name="holoSurface">@color/holo_light_surface</item>
        <item name="holoSurfaceRaised">@color/holo_light_background</item>
        <item name="holoDivider">@color/holo_light_divider</item>
        <item name="holoText">@color/holo_light_text</item>
        <item name="holoTextSecondary">@color/holo_light_text_secondary</item>
        <item name="holoAccent">@color/holo_accent</item>
        <item name="holoSelected">@color/holo_light_selected</item>
        <item name="holoDisabled">@color/holo_light_text_secondary</item>
        <item name="android:actionBarStyle">@style/Holo.ActionBar</item>
        <item name="android:actionBarTabStyle">@style/Holo.ActionBarTab</item>
        <item name="android:actionBarTabTextStyle">@style/Holo.ActionBarTabText</item>
    </style>

    <style name="PlayerTheme" parent="@android:style/Theme.Holo.NoActionBar">
        <item name="android:windowNoTitle">true</item>
        <item name="android:windowActionBar">false</item>
        <item name="android:windowBackground">@color/holo_player_background</item>
        <item name="android:colorBackground">@color/holo_player_background</item>
        <item name="android:textColorPrimary">@color/holo_text</item>
        <item name="android:textColorSecondary">@color/holo_text_secondary</item>
        <item name="holoBackground">@color/holo_background</item>
        <item name="holoSurface">@color/holo_surface</item>
        <item name="holoSurfaceRaised">@color/holo_surface_raised</item>
        <item name="holoDivider">@color/holo_divider</item>
        <item name="holoText">@color/holo_text</item>
        <item name="holoTextSecondary">@color/holo_text_secondary</item>
        <item name="holoAccent">@color/holo_accent</item>
        <item name="holoSelected">@color/holo_selected</item>
        <item name="holoDisabled">@color/holo_disabled</item>
    </style>

    <style name="Holo.ActionBar" parent="@android:style/Widget.Holo.ActionBar">
        <item name="android:background">@color/holo_actionbar</item>
        <item name="android:titleTextColor">@color/holo_text</item>
        <item name="android:subtitleTextColor">@color/holo_text_secondary</item>
    </style>

    <style name="Holo.ActionBarTab" parent="@android:style/Widget.Holo.ActionBar.TabView">
        <item name="android:background">@drawable/holo_actionbar_tab_selector</item>
    </style>

    <style name="Holo.ActionBarTabText" parent="@android:style/Widget.Holo.ActionBar.TabText">
        <item name="android:textColor">@color/holo_text</item>
        <item name="android:textSize">36px</item>
    </style>
```

- [ ] **Step 6: 创建 ActionBar Tab 选择器**

创建 `app/src/main/res/drawable/holo_actionbar_tab_selector.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<selector xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:state_selected="true" android:drawable="@color/holo_accent" />
    <item android:state_focused="true" android:drawable="@color/holo_selected" />
    <item android:state_pressed="true" android:drawable="@color/holo_surface_raised" />
    <item android:drawable="@color/holo_actionbar" />
</selector>
```

- [ ] **Step 7: 设置清单默认主题**

将 `AndroidManifest.xml` 的 application 主题改为：

```xml
        android:theme="@style/AppTheme.HoloDark"
```

- [ ] **Step 8: 运行主题测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.ThemeChoiceTest :app:assembleDebug
```

Expected: PASS；默认安装仍显示 Holo Dark。

- [ ] **Step 9: 提交主题基础设施**

```bash
git add app/src/main/java/com/juying/medianest/ui/ThemeChoice.java app/src/main/java/com/juying/medianest/ui/ThemePrefs.java app/src/main/java/com/juying/medianest/ui/HoloTheme.java app/src/main/java/com/juying/medianest/ui/HoloActivity.java app/src/main/res/values/attrs.xml app/src/main/res/values/styles.xml app/src/main/res/values/colors.xml app/src/main/res/drawable/holo_actionbar_tab_selector.xml app/src/main/AndroidManifest.xml app/src/test/java/com/juying/medianest/ui/ThemeChoiceTest.java
git commit -m "feat(ui): add dual Holo theme infrastructure"
```

---

### Task 3: 扣除 ActionBar inset 的设计画布

**Files:**
- Create: `app/src/main/java/com/juying/medianest/ui/CanvasMetrics.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/UiScale.java:19-129`
- Modify: `app/src/main/java/com/juying/medianest/ui/DesignCanvasLayout.java:23-127`
- Modify: `app/src/main/java/com/juying/medianest/ui/HoloActivity.java`
- Create: `app/src/test/java/com/juying/medianest/ui/CanvasMetricsTest.java`

**Interfaces:**
- Consumes: 物理屏宽、物理屏高、实际 ActionBar 高度。
- Produces:
  - `new CanvasMetrics(int screenWidth, int screenHeight, int topInset)`
  - `CanvasMetrics.scale() -> float`
  - `CanvasMetrics.offsetX() -> int`
  - `CanvasMetrics.offsetY() -> int`
  - `CanvasMetrics.toScreenX(float) -> int`
  - `CanvasMetrics.toScreenY(float) -> int`
  - `DesignCanvasLayout.setTopInset(int) -> void`
  - `HoloActivity.installActionBarInset() -> void`
  - `HoloActivity.installActionBarInset(View) -> void`

- [ ] **Step 1: 写 720p/1080p/4K 失败测试**

创建 `app/src/test/java/com/juying/medianest/ui/CanvasMetricsTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class CanvasMetricsTest {
    @Test
    public void fullHdWithoutInsetKeepsOneToOneScale() {
        CanvasMetrics m = new CanvasMetrics(1920, 1080, 0);
        assertEquals(1f, m.scale(), 0.0001f);
        assertEquals(0, m.offsetX());
        assertEquals(0, m.offsetY());
    }

    @Test
    public void sevenTwentyUsesOnlyHeightBelowActionBar() {
        CanvasMetrics m = new CanvasMetrics(1280, 720, 64);
        assertEquals(656f / 1080f, m.scale(), 0.0001f);
        assertEquals(113, m.offsetX());
        assertEquals(64, m.offsetY());
        assertEquals(1920, m.toScreenX(1920));
    }

    @Test
    public void fullHdSubtractsActualActionBarHeight() {
        CanvasMetrics m = new CanvasMetrics(1920, 1080, 144);
        assertEquals(936f / 1080f, m.scale(), 0.0001f);
        assertEquals(128, m.offsetX());
        assertEquals(144, m.offsetY());
        assertTrue(Math.abs(1080 - m.toScreenY(1080)) <= 1);
    }

    @Test
    public void fourKRemainsUniformlyScaledBelowActionBar() {
        CanvasMetrics m = new CanvasMetrics(3840, 2160, 288);
        assertEquals(1872f / 1080f, m.scale(), 0.0001f);
        assertEquals(256, m.offsetX());
        assertEquals(288, m.offsetY());
        assertTrue(Math.abs(2160 - m.toScreenY(1080)) <= 1);
    }

    @Test
    public void invalidInsetCannotProduceNegativeAvailableHeight() {
        CanvasMetrics m = new CanvasMetrics(1920, 1080, 2000);
        assertTrue(m.scale() > 0f);
        assertEquals(2000, m.offsetY());
    }
}
```

- [ ] **Step 2: 运行测试确认类缺失**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.CanvasMetricsTest
```

Expected: FAIL with `cannot find symbol CanvasMetrics`。

- [ ] **Step 3: 实现纯 JVM 画布计算**

创建 `CanvasMetrics.java`：

```java
package com.juying.medianest.ui;

public final class CanvasMetrics {
    public static final int DESIGN_WIDTH = 1920;
    public static final int DESIGN_HEIGHT = 1080;

    private final float scale;
    private final int offsetX;
    private final int offsetY;

    public CanvasMetrics(int screenWidth, int screenHeight, int topInset) {
        int safeWidth = Math.max(1, screenWidth);
        int safeHeight = Math.max(1, screenHeight);
        int safeInset = Math.max(0, topInset);
        int availableHeight = Math.max(1, safeHeight - safeInset);
        float widthScale = safeWidth / (float) DESIGN_WIDTH;
        float heightScale = availableHeight / (float) DESIGN_HEIGHT;
        scale = Math.max(0.0001f, Math.min(widthScale, heightScale));
        offsetX = Math.round((safeWidth - DESIGN_WIDTH * scale) / 2f);
        offsetY = safeInset + Math.round((availableHeight - DESIGN_HEIGHT * scale) / 2f);
    }

    public float scale() {
        return scale;
    }

    public int offsetX() {
        return offsetX;
    }

    public int offsetY() {
        return offsetY;
    }

    public int designWidth() {
        return DESIGN_WIDTH;
    }

    public int designHeight() {
        return DESIGN_HEIGHT;
    }

    public float toDesignX(float screenX) {
        return (screenX - offsetX) / scale;
    }

    public float toDesignY(float screenY) {
        return (screenY - offsetY) / scale;
    }

    public int toScreenX(float designX) {
        return Math.round(offsetX + designX * scale);
    }

    public int toScreenY(float designY) {
        return Math.round(offsetY + designY * scale);
    }
}
```

- [ ] **Step 4: 让 UiScale 委托纯计算并保留 dialog 包装**

将 `UiScale` 的缩放字段与构造器替换为：

```java
    private CanvasMetrics metrics;

    public UiScale(int screenWidth, int screenHeight) {
        this(screenWidth, screenHeight, 0);
    }

    public UiScale(int screenWidth, int screenHeight, int topInset) {
        metrics = new CanvasMetrics(screenWidth, screenHeight, topInset);
    }

    public float scale() {
        return metrics.scale();
    }

    public int offsetX() {
        return metrics.offsetX();
    }

    public int offsetY() {
        return metrics.offsetY();
    }

    public int designWidth() {
        return CanvasMetrics.DESIGN_WIDTH;
    }

    public int designHeight() {
        return CanvasMetrics.DESIGN_HEIGHT;
    }

    public float toDesignX(float screenX) {
        return metrics.toDesignX(screenX);
    }

    public float toDesignY(float screenY) {
        return metrics.toDesignY(screenY);
    }

    public int toScreenX(float designX) {
        return metrics.toScreenX(designX);
    }

    public int toScreenY(float designY) {
        return metrics.toScreenY(designY);
    }
```

删除 `UiScale` 中旧的 `scale`、`offsetX`、`offsetY` 字段及重复坐标方法；`wrap()`、`wrapDialog()`、`dialogContext()`、`fromDp()`、`fromSp()` 保留。

- [ ] **Step 5: 扩展 DesignCanvasLayout**

在 `DesignCanvasLayout` 中加入 `topInset` 字段和 setter：

```java
    private int topInset;

    public void setTopInset(int inset) {
        int safe = Math.max(0, inset);
        if (topInset != safe) {
            topInset = safe;
            requestLayout();
            invalidate();
        }
    }
```

将 `onSizeChanged()` 改为：

```java
    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        uiScale = new UiScale(width, height, topInset);
    }
```

`drawChild()` 与 `dispatchTouchEvent()` 继续使用 `uiScale.offsetY()`；由于偏移已包含 inset，不需要在子布局再减 ActionBar 高度。

- [ ] **Step 6: 在 HoloActivity 绑定实际 ActionBar 高度**

在 `HoloActivity` 加入：

```java
    protected void installActionBarInset() {
        android.view.View content = findViewById(android.R.id.content);
        if (content instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) content;
            if (group.getChildCount() > 0) {
                installActionBarInset(group.getChildAt(0));
            }
        }
    }

    protected void installActionBarInset(android.view.View root) {
        if (!(root instanceof DesignCanvasLayout)) {
            return;
        }
        final DesignCanvasLayout canvas = (DesignCanvasLayout) root;
        final ActionBar bar = getActionBar();
        final android.view.ViewTreeObserver.OnGlobalLayoutListener listener =
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        canvas.setTopInset(bar == null ? 0 : bar.getHeight());
                    }
                };
        root.getViewTreeObserver().addOnGlobalLayoutListener(listener);
    }
```

- [ ] **Step 7: 运行纯 JVM 测试与构建**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.CanvasMetricsTest :app:assembleDebug
```

Expected: PASS；720p/1080p/4K 比例和偏移符合断言。

- [ ] **Step 8: 提交画布 inset**

```bash
git add app/src/main/java/com/juying/medianest/ui/CanvasMetrics.java app/src/main/java/com/juying/medianest/ui/UiScale.java app/src/main/java/com/juying/medianest/ui/DesignCanvasLayout.java app/src/main/java/com/juying/medianest/ui/HoloActivity.java app/src/test/java/com/juying/medianest/ui/CanvasMetricsTest.java
git commit -m "feat(ui): account for ActionBar inset in design canvas"
```

---

### Task 4: 建立全新 Holo 控件、状态页与对话框

**Files:**
- Create: `app/src/main/res/drawable/holo_button_selector.xml`
- Create: `app/src/main/res/drawable/holo_button_selector_light.xml`
- Create: `app/src/main/res/drawable/holo_image_button_selector.xml`
- Create: `app/src/main/res/drawable/holo_image_button_selector_light.xml`
- Create: `app/src/main/res/drawable/holo_card_selector.xml`
- Create: `app/src/main/res/drawable/holo_card_selector_light.xml`
- Create: `app/src/main/res/drawable/holo_input_selector.xml`
- Create: `app/src/main/res/drawable/holo_input_selector_light.xml`
- Create: `app/src/main/res/drawable/holo_row_selector.xml`
- Create: `app/src/main/res/drawable/holo_row_selector_light.xml`
- Create: `app/src/main/res/drawable/holo_panel_background.xml`
- Create: `app/src/main/res/drawable/holo_panel_background_light.xml`
- Create: `app/src/main/res/layout/holo_button.xml`
- Create: `app/src/main/res/layout/holo_image_button.xml`
- Create: `app/src/main/res/layout/holo_state.xml`
- Modify: `app/src/main/res/values/attrs.xml`
- Create: `app/src/main/java/com/juying/medianest/ui/HoloWidgets.java`
- Modify: `app/src/main/res/values/styles.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/Ui.java:29-123`

**Interfaces:**
- Consumes: Task 2 的语义颜色与主题。
- Produces:
  - `HoloWidgets.text(Context, int) -> TextView`
  - `HoloWidgets.button(Context, int, View.OnClickListener) -> TextView`
  - `HoloWidgets.iconButton(Context, int, int, View.OnClickListener) -> ImageButton`
  - `HoloWidgets.badge(Context, CharSequence) -> TextView`
  - `HoloWidgets.state(Context, int, int) -> View`
  - `HoloWidgets.color(Context, int) -> int`
  - `HoloWidgets.setBackground(View, int) -> void`
  - `HoloWidgets.dialog(Context, int, CharSequence, int, Runnable, int, Runnable) -> AlertDialog`
  - `HoloWidgets.makeFocusable(View) -> void`

- [ ] **Step 1: 创建五态按钮选择器**

创建 `holo_button_selector.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<selector xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:state_enabled="false">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_disabled" />
            <stroke android:width="2px" android:color="@color/holo_divider" />
            <corners android:radius="6px" />
        </shape>
    </item>
    <item android:state_focused="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_surface_raised" />
            <stroke android:width="4px" android:color="@color/holo_accent" />
            <corners android:radius="6px" />
        </shape>
    </item>
    <item android:state_pressed="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_selected" />
            <stroke android:width="2px" android:color="@color/holo_accent" />
            <corners android:radius="6px" />
        </shape>
    </item>
    <item android:state_selected="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_selected" />
            <stroke android:width="2px" android:color="@color/holo_divider" />
            <corners android:radius="6px" />
        </shape>
    </item>
    <item>
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_surface" />
            <stroke android:width="2px" android:color="@color/holo_divider" />
            <corners android:radius="6px" />
        </shape>
    </item>
</selector>
```

- [ ] **Step 2: 创建图标按钮、卡片、输入框与行选择器**

`holo_image_button_selector.xml` 与按钮使用相同五个状态，normal/pressed/selected 填充分别为 `@color/holo_surface`、`@color/holo_selected`、`@color/holo_selected`，focused 描边 `4px @color/holo_accent`，disabled 使用 `@color/holo_disabled`，圆角统一 `6px`。

`holo_card_selector.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<selector xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:state_enabled="false" android:drawable="@color/holo_disabled" />
    <item android:state_focused="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_surface_raised" />
            <stroke android:width="4px" android:color="@color/holo_accent" />
            <corners android:radius="8px" />
        </shape>
    </item>
    <item android:state_pressed="true" android:drawable="@color/holo_selected" />
    <item android:state_selected="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_selected" />
            <stroke android:width="2px" android:color="@color/holo_accent" />
            <corners android:radius="8px" />
        </shape>
    </item>
    <item>
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_surface" />
            <stroke android:width="2px" android:color="@color/holo_divider" />
            <corners android:radius="8px" />
        </shape>
    </item>
</selector>
```

`holo_input_selector.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<selector xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:state_enabled="false" android:drawable="@color/holo_disabled" />
    <item android:state_focused="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_surface_raised" />
            <stroke android:width="4px" android:color="@color/holo_accent" />
            <corners android:radius="4px" />
        </shape>
    </item>
    <item android:state_pressed="true" android:drawable="@color/holo_selected" />
    <item>
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_surface" />
            <stroke android:width="2px" android:color="@color/holo_divider" />
            <corners android:radius="4px" />
        </shape>
    </item>
</selector>
```

`holo_row_selector.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<selector xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:state_enabled="false" android:drawable="@color/holo_disabled" />
    <item android:state_focused="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_surface_raised" />
            <stroke android:width="4px" android:color="@color/holo_accent" />
        </shape>
    </item>
    <item android:state_pressed="true" android:drawable="@color/holo_selected" />
    <item android:state_selected="true" android:drawable="@color/holo_selected" />
    <item android:drawable="@color/holo_surface" />
</selector>
```

`holo_panel_background.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/holo_surface" />
    <stroke android:width="2px" android:color="@color/holo_divider" />
    <corners android:radius="8px" />
</shape>
```

- [ ] **Step 2b: 添加浅色控件变体与主题背景属性**

在 `attrs.xml` 的 `HoloTheme` 中加入：

```xml
        <attr name="holoButtonBackground" format="reference" />
        <attr name="holoImageButtonBackground" format="reference" />
        <attr name="holoCardBackground" format="reference" />
        <attr name="holoInputBackground" format="reference" />
        <attr name="holoRowBackground" format="reference" />
        <attr name="holoPanelBackground" format="reference" />
```

深色主题加入：

```xml
        <item name="holoButtonBackground">@drawable/holo_button_selector</item>
        <item name="holoImageButtonBackground">@drawable/holo_image_button_selector</item>
        <item name="holoCardBackground">@drawable/holo_card_selector</item>
        <item name="holoInputBackground">@drawable/holo_input_selector</item>
        <item name="holoRowBackground">@drawable/holo_row_selector</item>
        <item name="holoPanelBackground">@drawable/holo_panel_background</item>
```

浅色主题加入：

```xml
        <item name="holoButtonBackground">@drawable/holo_button_selector_light</item>
        <item name="holoImageButtonBackground">@drawable/holo_image_button_selector_light</item>
        <item name="holoCardBackground">@drawable/holo_card_selector_light</item>
        <item name="holoInputBackground">@drawable/holo_input_selector_light</item>
        <item name="holoRowBackground">@drawable/holo_row_selector_light</item>
        <item name="holoPanelBackground">@drawable/holo_panel_background_light</item>
```

`PlayerTheme` 加入与深色主题相同的六个背景属性，但全部指向无 `_light` 后缀的深色资源，确保播放器不随内容主题变浅。

创建 `holo_card_selector_light.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<selector xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:state_enabled="false" android:drawable="@color/holo_light_text_secondary" />
    <item android:state_focused="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_light_background" />
            <stroke android:width="4px" android:color="@color/holo_accent" />
            <corners android:radius="8px" />
        </shape>
    </item>
    <item android:state_pressed="true" android:drawable="@color/holo_light_selected" />
    <item android:state_selected="true">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_light_selected" />
            <stroke android:width="2px" android:color="@color/holo_accent" />
            <corners android:radius="8px" />
        </shape>
    </item>
    <item>
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_light_surface" />
            <stroke android:width="2px" android:color="@color/holo_light_divider" />
            <corners android:radius="8px" />
        </shape>
    </item>
</selector>
```

其余浅色文件保持与深色文件相同的状态顺序和尺寸：normal 使用 `@color/holo_light_surface`，focused 使用 `@color/holo_light_background` 填充与 `4px @color/holo_accent` 描边，pressed/selected 使用 `@color/holo_light_selected`，disabled 使用 `@color/holo_light_text_secondary`，分隔线使用 `@color/holo_light_divider`，圆角分别保持按钮/输入 `6px/4px`、卡片 `8px`、行 `0dp`、面板 `8px`。

- [ ] **Step 3: 创建可复用控件布局**

`holo_button.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<TextView xmlns:android="http://schemas.android.com/apk/res/android"
    style="@style/Holo.Button"
    android:layout_width="wrap_content"
    android:layout_height="112px"
    android:minWidth="220px"
    android:paddingLeft="40px"
    android:paddingRight="40px" />
```

`holo_image_button.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<ImageButton xmlns:android="http://schemas.android.com/apk/res/android"
    style="@style/Holo.ImageButton"
    android:layout_width="112px"
    android:layout_height="112px"
    android:padding="24px"
    android:scaleType="centerInside" />
```

`holo_state.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center"
    android:orientation="vertical"
    android:padding="120px">
    <ImageView
        android:id="@+id/state_icon"
        android:layout_width="160px"
        android:layout_height="160px"
        android:scaleType="centerInside"
        android:contentDescription="@null" />
    <TextView
        android:id="@+id/state_text"
        style="@style/Holo.Body"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="32px"
        android:gravity="center" />
    <Button
        android:id="@+id/state_action"
        style="@style/Holo.Button"
        android:layout_width="wrap_content"
        android:layout_height="112px"
        android:layout_marginTop="32px"
        android:visibility="gone" />
</LinearLayout>
```

- [ ] **Step 4: 添加 Holo 样式并淘汰旧样式外观**

在 `styles.xml` 加入：

```xml
    <style name="Holo.Button" parent="@android:style/Widget.Holo.Button">
        <item name="android:background">?attr/holoButtonBackground</item>
        <item name="android:textColor">?attr/holoText</item>
        <item name="android:textSize">40px</item>
        <item name="android:focusable">true</item>
        <item name="android:focusableInTouchMode">true</item>
        <item name="android:clickable">true</item>
    </style>

    <style name="Holo.ImageButton" parent="@android:style/Widget.Holo.ImageButton">
        <item name="android:background">?attr/holoImageButtonBackground</item>
        <item name="android:focusable">true</item>
        <item name="android:focusableInTouchMode">true</item>
        <item name="android:clickable">true</item>
    </style>

    <style name="Holo.Input" parent="@android:style/Widget.Holo.EditText">
        <item name="android:background">?attr/holoInputBackground</item>
        <item name="android:textColor">?attr/holoText</item>
        <item name="android:textColorHint">?attr/holoTextSecondary</item>
        <item name="android:textSize">40px</item>
        <item name="android:paddingLeft">24px</item>
        <item name="android:paddingRight">24px</item>
    </style>

    <style name="Holo.Body">
        <item name="android:textColor">?attr/holoText</item>
        <item name="android:textSize">36px</item>
    </style>

    <style name="Holo.Secondary">
        <item name="android:textColor">?attr/holoTextSecondary</item>
        <item name="android:textSize">30px</item>
    </style>

    <style name="Holo.SectionTitle">
        <item name="android:textColor">?attr/holoText</item>
        <item name="android:textSize">48px</item>
        <item name="android:textStyle">bold</item>
    </style>
```

将旧 `PlayerControl`、`TvButton`、`TvBigText`、`TvSmallText` 的 `android:background` 全部改为 `?attr/holoButtonBackground`，文字改为 `?attr/holoText`/`?attr/holoTextSecondary`；迁移完成前这只是构建兼容，不代表允许旧外观残留。所有内容页 XML 中的 `@color/holo_text`、`@color/holo_text_secondary`、`@color/holo_surface`、`@color/holo_divider` 分别替换为 `?attr/holoText`、`?attr/holoTextSecondary`、`?attr/holoSurface`、`?attr/holoDivider`；播放器固定深色，可继续使用 `@color/holo_*`。

- [ ] **Step 5: 实现统一控件与模态对话框工厂**

创建 `HoloWidgets.java`：

```java
package com.juying.medianest.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

import com.juying.medianest.app.R;

import java.util.WeakHashMap;

public final class HoloWidgets {
    private static final WeakHashMap<AlertDialog, View> TRIGGERS = new WeakHashMap<AlertDialog, View>();

    private HoloWidgets() {
    }

    public static TextView text(Context context, int textRes) {
        TextView view = (TextView) LayoutInflater.from(context).inflate(R.layout.holo_button, null, false);
        view.setText(textRes);
        return view;
    }

    public static TextView button(Context context, int textRes, View.OnClickListener click) {
        TextView view = text(context, textRes);
        makeFocusable(view);
        view.setOnClickListener(click);
        return view;
    }

    public static ImageButton iconButton(Context context, int iconRes, int descriptionRes,
                                         View.OnClickListener click) {
        ImageButton view = (ImageButton) LayoutInflater.from(context)
                .inflate(R.layout.holo_image_button, null, false);
        view.setImageResource(iconRes);
        view.setContentDescription(context.getString(descriptionRes));
        makeFocusable(view);
        view.setOnClickListener(click);
        return view;
    }

    public static TextView badge(Context context, CharSequence value) {
        TextView badge = new TextView(context);
        badge.setText(value);
        badge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 26);
        badge.setTextColor(color(context, R.attr.holoText));
        badge.setPadding(20, 8, 20, 8);
        setBackground(badge, R.attr.holoButtonBackground);
        badge.setFocusable(false);
        return badge;
    }

    public static int color(Context context, int attribute) {
        android.util.TypedValue value = new android.util.TypedValue();
        if (context.getTheme().resolveAttribute(attribute, value, true)) {
            return value.data;
        }
        return context.getResources().getColor(R.color.holo_text);
    }

    public static void setBackground(View view, int attribute) {
        android.util.TypedValue value = new android.util.TypedValue();
        if (view.getContext().getTheme().resolveAttribute(attribute, value, true)
                && value.resourceId != 0) {
            view.setBackgroundResource(value.resourceId);
        }
    }

    public static View state(Context context, int iconRes, int textRes) {
        View view = LayoutInflater.from(context).inflate(R.layout.holo_state, null, false);
        ((android.widget.ImageView) view.findViewById(R.id.state_icon)).setImageResource(iconRes);
        ((TextView) view.findViewById(R.id.state_text)).setText(textRes);
        return view;
    }

    public static void makeFocusable(View view) {
        if (view == null) {
            return;
        }
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setClickable(true);
    }

    public static AlertDialog dialog(Context context, int titleRes, CharSequence message,
                                     int positiveRes, final Runnable positive,
                                     int negativeRes, final Runnable negative) {
        AlertDialog.Builder builder = new AlertDialog.Builder(UiScale.dialogContext(context))
                .setTitle(titleRes)
                .setMessage(message)
                .setPositiveButton(positiveRes, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (positive != null) {
                            positive.run();
                        }
                    }
                });
        if (negativeRes != 0) {
            builder.setNegativeButton(negativeRes, new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (negative != null) {
                        negative.run();
                    }
                }
            });
        }
        final AlertDialog dialog = builder.create();
        final View trigger = context instanceof Activity
                ? ((Activity) context).getCurrentFocus() : null;
        TRIGGERS.put(dialog, trigger);
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface shown) {
                UiScale.wrapDialog(dialog);
                if (dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null) {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus();
                }
            }
        });
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface shown) {
                final View restore = TRIGGERS.remove(dialog);
                if (restore != null) {
                    restore.post(new Runnable() {
                        @Override
                        public void run() {
                            if (restore.getWindowToken() != null && restore.isFocusable()) {
                                restore.requestFocus();
                            }
                        }
                    });
                }
            }
        });
        dialog.show();
        return dialog;
    }
}
```

- [ ] **Step 6: 将 Ui 的错误与确认框委托给 HoloWidgets**

把 `Ui.info()`、`Ui.error()`、`Ui.fatal()`、`Ui.confirm()` 中的 `AlertDialog.Builder` 创建逻辑替换为 `HoloWidgets.dialog()`，参数按原方法语义映射；保留原方法签名与 `Ui.Action`，保留调用方在 `onDestroy()` dismiss 的约定。`qualityBadge()` 改为返回 `HoloWidgets.badge(ctx, label)`。

- [ ] **Step 7: 验证资源与控件编译**

```bash
./gradlew :app:processDebugResources :app:compileDebugJavaWithJavac
```

Expected: PASS；所有新 selector 在 API 16 资源体系中可解析。

- [ ] **Step 8: 提交 Holo 基础控件**

```bash
git add app/src/main/res/drawable/holo_button_selector.xml app/src/main/res/drawable/holo_button_selector_light.xml app/src/main/res/drawable/holo_image_button_selector.xml app/src/main/res/drawable/holo_image_button_selector_light.xml app/src/main/res/drawable/holo_card_selector.xml app/src/main/res/drawable/holo_card_selector_light.xml app/src/main/res/drawable/holo_input_selector.xml app/src/main/res/drawable/holo_input_selector_light.xml app/src/main/res/drawable/holo_row_selector.xml app/src/main/res/drawable/holo_row_selector_light.xml app/src/main/res/drawable/holo_panel_background.xml app/src/main/res/drawable/holo_panel_background_light.xml app/src/main/res/layout/holo_button.xml app/src/main/res/layout/holo_image_button.xml app/src/main/res/layout/holo_state.xml app/src/main/res/values/attrs.xml app/src/main/java/com/juying/medianest/ui/HoloWidgets.java app/src/main/res/values/styles.xml app/src/main/java/com/juying/medianest/ui/Ui.java
git commit -m "feat(ui): add shared Holo widgets and dialogs"
```

---

### Task 5: 首页改用原生 ActionBar 与顶部 Tabs

**Files:**
- Create: `app/src/main/res/layout/activity_main_holo.xml`
- Create: `app/src/main/res/menu/main.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/MainActivity.java:59-356,613-760,779-841,1940-1965`
- Delete: `app/src/main/java/com/juying/medianest/ui/OfficialHomeRenderer.java`
- Delete: `app/src/main/res/layout/activity_main_official.xml`
- Modify: `app/src/main/AndroidManifest.xml:49`

**Interfaces:**
- Consumes: `HoloActivity`、`ActionBar.TabListener`、现有 `selectCategory(String)` 与 `loadData(String)`。
- Produces:
  - Tabs tag 固定为 `home`、`movie`、`tv`、`live`、`favorite`。
  - `MainActivity.setupActionBar() -> void`
  - `MainActivity.selectTab(String) -> void`
  - `R.id.main_design_canvas`、`R.id.content_scroll`、`R.id.content_list`。

- [ ] **Step 1: 创建无自绘顶栏的首页布局**

创建 `activity_main_holo.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<com.juying.medianest.ui.DesignCanvasLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/main_design_canvas"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="?android:attr/colorBackground">

    <ScrollView
        android:id="@+id/content_scroll"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:clipChildren="false"
        android:clipToPadding="false"
        android:fillViewport="false"
        android:scrollbars="none">

        <LinearLayout
            android:id="@+id/content_list"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:clipChildren="false"
            android:orientation="vertical"
            android:paddingLeft="80px"
            android:paddingRight="80px"
            android:paddingBottom="80px" />
    </ScrollView>
</com.juying.medianest.ui.DesignCanvasLayout>
```

- [ ] **Step 2: 创建原生 ActionBar 菜单**

创建 `res/menu/main.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<menu xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto">
    <item
        android:id="@+id/action_search"
        android:icon="@android:drawable/ic_menu_search"
        android:title="@string/search"
        app:showAsAction="ifRoom" />
    <item
        android:id="@+id/action_account"
        android:icon="@android:drawable/ic_menu_myplaces"
        android:title="@string/title_account"
        app:showAsAction="ifRoom" />
    <item
        android:id="@+id/action_more"
        android:icon="@android:drawable/ic_menu_more"
        android:title="@string/title_more"
        app:showAsAction="never" />
    <item
        android:id="@+id/action_settings"
        android:icon="@android:drawable/ic_menu_preferences"
        android:title="@string/title_settings"
        app:showAsAction="ifRoom" />
</menu>
```

在 `strings.xml` 加入：

```xml
    <string name="title_account">账号管理</string>
    <string name="title_more">更多</string>
    <string name="title_settings">设置</string>
    <string name="tab_home">首页</string>
    <string name="tab_movie">电影</string>
    <string name="tab_tv">剧集</string>
    <string name="tab_live">直播</string>
    <string name="tab_favorite">收藏</string>
```

- [ ] **Step 3: 切换 MainActivity 基类并建立 Tabs**

将 `MainActivity` 的类声明改为：

```java
public final class MainActivity extends HoloActivity {
```

在 `onCreate()` 中，将 `setContentView(R.layout.activity_main_official)` 到 `buildNavigation()` 的整段替换为：

```java
        setContentView(R.layout.activity_main_holo);
        installActionBarInset();
        store = App.from(this).config();
        contentList = (LinearLayout) findViewById(R.id.content_list);
        contentScroll = (ScrollView) findViewById(R.id.content_scroll);
        imageLoader = new ImageLoader(this);
        setupActionBar();
```

在 `MainActivity` 字段区加入 `private boolean selectingTabProgrammatically;`，并加入完整 Tab 构建方法：

```java
    private void setupActionBar() {
        ActionBar bar = getActionBar();
        if (bar == null) {
            return;
        }
        bar.setNavigationMode(ActionBar.NAVIGATION_MODE_TABS);
        bar.setDisplayShowTitleEnabled(true);
        bar.setDisplayHomeAsUpEnabled(false);
        String[] tags = {"home", "movie", "tv", "live", "favorite"};
        int[] labels = {R.string.tab_home, R.string.tab_movie, R.string.tab_tv,
                R.string.tab_live, R.string.tab_favorite};
        for (int i = 0; i < tags.length; i++) {
            final String tag = tags[i];
            ActionBar.Tab tab = bar.newTab().setText(labels[i]).setTag(tag);
            tab.setTabListener(new ActionBar.TabListener() {
                @Override
                public void onTabSelected(ActionBar.Tab tab, android.app.FragmentTransaction ft) {
                    if (!selectingTabProgrammatically) {
                        selectCategory(tag);
                    }
                }

                @Override
                public void onTabUnselected(ActionBar.Tab tab, android.app.FragmentTransaction ft) {
                }

                @Override
                public void onTabReselected(ActionBar.Tab tab, android.app.FragmentTransaction ft) {
                    if (!selectingTabProgrammatically) {
                        selectCategory(tag);
                    }
                }
            });
            bar.addTab(tab, i == 0);
        }
    }

    private void selectTab(String key) {
        ActionBar bar = getActionBar();
        if (bar == null || bar.getNavigationMode() != ActionBar.NAVIGATION_MODE_TABS) {
            return;
        }
        for (int i = 0; i < bar.getTabCount(); i++) {
            if (key.equals(bar.getTabAt(i).getTag())) {
                selectingTabProgrammatically = true;
                try {
                    bar.selectTab(bar.getTabAt(i));
                } finally {
                    selectingTabProgrammatically = false;
                }
                return;
            }
        }
    }
```

- [ ] **Step 4: 删除旧导航与飞牛顶栏字段/方法**

删除 `topTitle`、`topServer`、`navList`、`navItems`、`currentNavIndex`、`librarySignature`、`officialRenderer` 字段；删除 `buildNavigation()`、`indexOfNav()`、`signatureOf()`、`colorNavItem()`、`updateNavSelection()`、`setNavCount()`、`bindTopButtons()` 方法。

删除旧首页内嵌搜索的 `searchMode`、`searchQuery` 字段及 `showSearchDialog()`、`showSearchResults()`、`renderSearchResults()`；`refreshContent()` 删除 `searchMode` 分支，`showFilterDialog()` 的未过滤列表固定使用 `filterByCategory(currentCategory, allItems)`，`onKeyDown()` 的返回条件简化为 `!"home".equals(currentCategory)`。搜索只通过 ActionBar 进入 `OfficialSearchActivity`，不保留第二套旧搜索 UI。

将 `selectCategory(String)` 中旧导航调用与 `searchMode = false` 替换为：

```java
        currentCategory = key;
        contentList.removeAllViews();
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setTitle(titleOf(key));
        }
        selectTab(key);
```

将 `renderContent()` 开头的 `officialRenderer` 分支删除，直接执行已有 home/list 渲染逻辑；将 `contentWidthDp()` 的 fallback 改为：

```java
        if (w <= 0) {
            w = UiScale.DESIGN_WIDTH - 160;
        }
```

将 `loadData()` 回包中的 `buildNavigation()`、`currentNavIndex`、`updateNavSelection()`、全部 `setNavCount()` 调用删除，保留 `libraries = libs` 与渲染调用。

- [ ] **Step 5: ActionBar 菜单与返回键接入现有页面**

在 `MainActivity` 加入：

```java
    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_search) {
            startActivity(new Intent(this, OfficialSearchActivity.class));
            return true;
        }
        if (id == R.id.action_account) {
            startActivity(new Intent(this, OfficialAccountActivity.class));
            return true;
        }
        if (id == R.id.action_more) {
            startActivity(new Intent(this, OfficialMoreActivity.class));
            return true;
        }
        if (id == R.id.action_settings) {
            startActivity(new Intent(this, OfficialSettingsActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
```

将 `onKeyDown()` 的菜单键分支改为 `openOptionsMenu()`；保留弹窗关闭、分类回首页与退出确认语义。

- [ ] **Step 6: 保存与恢复当前 Tab**

在 `onSaveInstanceState()` 加入：

```java
        ActionBar bar = getActionBar();
        if (bar != null && bar.getSelectedTab() != null) {
            outState.putString(STATE_CATEGORY, String.valueOf(bar.getSelectedTab().getTag()));
        }
```

`onCreate()` 恢复 `restoredCategory` 后，若其匹配 Tab，在 `setupActionBar()` 后调用 `selectTab(restoredCategory)`；现有 `onResume()` 首次 `selectCategory(restoredCategory)` 保持不变。

- [ ] **Step 7: 在 onResume 显示服务器上下文**

将 `topServer` 的旧文本设置语句替换为：

```java
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setSubtitle(cfg.serverName.length() > 0 ? cfg.serverName : cfg.displayLabel());
        }
```

- [ ] **Step 8: 构建并检查旧顶栏引用归零**

```bash
./gradlew :app:assembleDebug
git grep -n -E 'official_topbar|official_top_actions|official_clock|OfficialHomeRenderer|nav_list' -- app/src/main || true
```

Expected: 构建 PASS，搜索无输出。

- [ ] **Step 9: 提交原生 ActionBar 首页**

```bash
git add app/src/main/res/layout/activity_main_holo.xml app/src/main/res/menu/main.xml app/src/main/res/values/strings.xml app/src/main/java/com/juying/medianest/ui/MainActivity.java app/src/main/AndroidManifest.xml
git rm app/src/main/java/com/juying/medianest/ui/OfficialHomeRenderer.java app/src/main/res/layout/activity_main_official.xml
git commit -m "feat(ui): replace home chrome with native ActionBar tabs"
```

---

### Task 6: 重绘首页卡片、状态、筛选与继续观看菜单

**Files:**
- Modify: `app/src/main/res/layout/card_poster.xml`
- Modify: `app/src/main/res/layout/card_continue.xml`
- Modify: `app/src/main/res/layout/card_library.xml`
- Modify: `app/src/main/res/layout/card_episode.xml`
- Modify: `app/src/main/res/layout/row_media.xml`
- Modify: `app/src/main/res/layout/row_section.xml`
- Modify: `app/src/main/res/layout/row_server.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/MainActivity.java:439-570,883-1216,1217-1815`
- Create: `app/src/main/res/layout/dialog_continue_actions.xml`
- Create: `app/src/main/res/drawable/holo_progress.xml`

**Interfaces:**
- Consumes: Task 4 的 Holo selector 与 `HoloWidgets`。
- Produces:
  - 所有首页卡片根节点使用 `?attr/holoCardBackground`。
  - `MainActivity.showContinueActions(MediaItem) -> void`
  - `R.id.continue_play`、`R.id.continue_remove`。

- [ ] **Step 1: 重写海报卡布局**

将 `card_poster.xml` 完整替换为：

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/card_root"
    android:layout_width="@dimen/poster_w"
    android:layout_height="wrap_content"
    android:background="?attr/holoCardBackground"
    android:clickable="true"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:orientation="vertical"
    android:padding="12px">

    <FrameLayout
        android:layout_width="match_parent"
        android:layout_height="@dimen/poster_h">
        <ImageView
            android:id="@+id/card_image"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:background="@color/holo_surface_raised"
            android:scaleType="centerCrop" />
        <TextView
            android:id="@+id/card_rating"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_gravity="top|left"
            android:layout_margin="12px"
            android:background="?attr/holoButtonBackground"
            android:textColor="?attr/holoText"
            android:textSize="28px"
            android:visibility="gone" />
        <LinearLayout
            android:id="@+id/quality_badges"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_gravity="bottom|right"
            android:layout_margin="12px"
            android:orientation="horizontal" />
    </FrameLayout>

    <TextView
        android:id="@+id/card_title"
        style="@style/Holo.Body"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="16px"
        android:ellipsize="end"
        android:gravity="center_horizontal"
        android:maxLines="1" />
    <TextView
        android:id="@+id/card_subtitle"
        style="@style/Holo.Secondary"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="6px"
        android:ellipsize="end"
        android:gravity="center_horizontal"
        android:maxLines="1" />
</LinearLayout>
```

- [ ] **Step 2: 重写继续观看、媒体库与剧集卡**

`card_continue.xml` 根节点改为 `?attr/holoCardBackground`、`padding=12px`，封面高度保持 `@dimen/continue_h`，进度轨道使用 `?attr/holoDivider`，填充使用新 `holo_progress.xml`，标题/副标题改用 `Holo.Body`/`Holo.Secondary`。

`card_library.xml` 根节点改为 `?attr/holoCardBackground`、`padding=12px`，四张封面间距为 `2px`，底部标题使用 `Holo.Body` 且左对齐；删除居中大圆角外观。

`card_episode.xml` 根节点改为 `?attr/holoCardBackground`、`padding=12px`，评分背景改为 `?attr/holoButtonBackground`，标题使用 `Holo.Body`，不保留金色胶囊。

创建 `holo_progress.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/holo_accent" />
    <corners android:radius="2px" />
</shape>
```

- [ ] **Step 3: 重写列表行与分区标题**

`row_media.xml` 与 `row_server.xml` 的根背景改为 `?attr/holoRowBackground`，根节点 `focusable=true`、`clickable=true`、`focusableInTouchMode=true`，移除 `blocksDescendants`；标题使用 `Holo.Body`，元信息使用 `Holo.Secondary`，右侧状态使用 `?attr/holoAccent`。

`row_section.xml` 标题使用 `Holo.SectionTitle`，更多按钮背景改为 `?attr/holoButtonBackground`，字号 `36px`，最小高度 `96px`。

- [ ] **Step 4: 替换筛选控件焦点与背景代码**

将 `attachRemoteFocus()` 中的背景与文字颜色改为：

```java
        HoloWidgets.setBackground(v, R.attr.holoButtonBackground);
        v.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View view, boolean hasFocus) {
                if (view instanceof TextView) {
                    ((TextView) view).setTextColor(hasFocus
                            ? HoloWidgets.color(view.getContext(), R.attr.holoText)
                            : HoloWidgets.color(view.getContext(), R.attr.holoTextSecondary));
                }
            }
        });
```

删除 `FocusEffects.focusScale()` 调用；`linkHorizontal()`、`linkDialogFocus()`、`activeForTag()`、`updateDialogSelections()` 保留，用 `setSelected()` 表达当前筛选值。

- [ ] **Step 5: 用统一状态页替换 loading/error/empty 动态视图**

将 `showLoading(String)` 替换为：

```java
    private void showLoading(String message) {
        contentList.removeAllViews();
        View state = HoloWidgets.state(this, android.R.drawable.ic_menu_rotate, R.string.loading);
        ((TextView) state.findViewById(R.id.state_text)).setText(message);
        int height = contentScroll.getHeight() > 0 ? contentScroll.getHeight() : UiScale.DESIGN_HEIGHT;
        contentList.addView(state, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height));
    }
```

将 `showError(String)` 替换为：

```java
    private void showError(String message) {
        contentList.removeAllViews();
        final View state = HoloWidgets.state(this, android.R.drawable.ic_dialog_alert, R.string.load_failed);
        ((TextView) state.findViewById(R.id.state_text)).setText(message);
        state.findViewById(R.id.state_action).setVisibility(View.VISIBLE);
        state.findViewById(R.id.state_action).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                renderHomeOrList(currentCategory);
            }
        });
        int height = contentScroll.getHeight() > 0 ? contentScroll.getHeight() : UiScale.DESIGN_HEIGHT;
        contentList.addView(state, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height));
    }
```

将 `buildEmptyView()` 替换为返回 `HoloWidgets.state(this, android.R.drawable.ic_menu_info_details, R.string.no_data)`。

在 `strings.xml` 加入 `loading`、`load_failed`、`view_details`、`mark_watched`、`favorite`、`unfavorite`、`cancel`。

- [ ] **Step 6: 为继续观看增加遥控器菜单键上下文操作**

创建 `dialog_continue_actions.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="620px"
    android:layout_height="wrap_content"
    android:background="?attr/holoPanelBackground"
    android:orientation="vertical"
    android:padding="24px">
    <TextView
        android:id="@+id/continue_title"
        style="@style/Holo.SectionTitle"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:padding="24px" />
    <Button
        android:id="@+id/continue_remove"
        style="@style/Holo.Button"
        android:layout_width="match_parent"
        android:layout_height="104px"
        android:text="@string/remove_from_continue" />
    <Button
        android:id="@+id/continue_details"
        style="@style/Holo.Button"
        android:layout_width="match_parent"
        android:layout_height="104px"
        android:layout_marginTop="12px"
        android:text="@string/view_details" />
    <Button
        android:id="@+id/continue_play"
        style="@style/Holo.Button"
        android:layout_width="match_parent"
        android:layout_height="104px"
        android:layout_marginTop="12px"
        android:text="@string/play_from_start" />
    <Button
        android:id="@+id/continue_watched"
        style="@style/Holo.Button"
        android:layout_width="match_parent"
        android:layout_height="104px"
        android:layout_marginTop="12px"
        android:text="@string/mark_watched" />
    <Button
        android:id="@+id/continue_favorite"
        style="@style/Holo.Button"
        android:layout_width="match_parent"
        android:layout_height="104px"
        android:layout_marginTop="12px"
        android:text="@string/favorite" />
    <Button
        android:id="@+id/continue_cancel"
        style="@style/Holo.Button"
        android:layout_width="match_parent"
        android:layout_height="104px"
        android:layout_marginTop="12px"
        android:text="@string/cancel" />
</LinearLayout>
```

在 `addContinueRow()` 的卡片上加入：

```java
            card.setOnKeyListener(new View.OnKeyListener() {
                @Override
                public boolean onKey(View v, int keyCode, KeyEvent event) {
                    if (keyCode == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_DOWN) {
                        showContinueActions(item);
                        return true;
                    }
                    return false;
                }
            });
            card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    showContinueActions(item);
                    return true;
                }
            });
```

加入：

```java
    private void showContinueActions(final MediaItem item) {
        final AlertDialog dialog = new AlertDialog.Builder(UiScale.dialogContext(this))
                .setView(LayoutInflater.from(UiScale.dialogContext(this))
                        .inflate(R.layout.dialog_continue_actions, null, false))
                .create();
        dialog.show();
        UiScale.wrapDialog(dialog);
        ((TextView) dialog.findViewById(R.id.continue_title)).setText(item.displayTitle());
        ((TextView) dialog.findViewById(R.id.continue_favorite)).setText(
                item.favorite ? R.string.unfavorite : R.string.favorite);
        dialog.findViewById(R.id.continue_remove).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            api.reportProgress(cfg, item, 0, false);
                        } catch (Throwable t) {
                            L.w("Home", "移除继续观看失败：" + t.getMessage());
                        }
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                selectCategory("home");
                            }
                        });
                    }
                }, "fntv-remove-continue").start();
            }
        });
        dialog.findViewById(R.id.continue_details).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                openItem(item);
            }
        });
        dialog.findViewById(R.id.continue_play).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                MediaItem copy = MediaItem.fromJson(item.toJson());
                copy.resumeSeconds = 0;
                copy.playbackPositionSec = 0;
                openPlayer(copy);
            }
        });
        dialog.findViewById(R.id.continue_watched).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            api.setWatched(cfg, item.guid, true);
                        } catch (Throwable t) {
                            L.w("Home", "标记已看失败：" + t.getMessage());
                        }
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                DetailActivity.watchedChanged = true;
                                selectCategory("home");
                            }
                        });
                    }
                }, "fntv-mark-watched").start();
            }
        });
        dialog.findViewById(R.id.continue_favorite).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                final boolean target = !item.favorite;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            api.setFavorite(cfg, item.guid, target);
                        } catch (Throwable t) {
                            L.w("Home", "更新收藏失败：" + t.getMessage());
                        }
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                DetailActivity.favoriteChanged = true;
                                selectCategory("home");
                            }
                        });
                    }
                }, "fntv-favorite").start();
            }
        });
        dialog.findViewById(R.id.continue_cancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        dialog.findViewById(R.id.continue_remove).requestFocus();
    }
```

继续观看“移除”沿用现有 `MediaUseCases.reportProgress(cfg, item, 0, false)`，不得新增 Provider 方法或改变进度语义。

- [ ] **Step 7: 删除旧卡片缩放与硬编码颜色**

将 `buildHorizontalCard()`、`buildListRow()`、`buildPosterCard()`、`addQualityBadges()`、`addWatchedMark()` 中所有 `FocusEffects`、`poster_card_selector`、`rating_badge`、`progress_fill` 以及以 `0xFF` 开头的硬编码背景色替换为 Task 4 的 Holo 资源或主题属性；`Ui.qualityBadge()` 已统一。保留图片加载、点击、标签与观看进度数据。

- [ ] **Step 8: 验证资源、JVM 测试与首页构建**

```bash
./gradlew :app:testDebugUnitTest :app:processDebugResources :app:assembleDebug
```

Expected: PASS；首页无旧顶栏，卡片使用新 Holo 状态。

- [ ] **Step 9: 提交首页内容控件**

```bash
git add app/src/main/res/layout/card_poster.xml app/src/main/res/layout/card_continue.xml app/src/main/res/layout/card_library.xml app/src/main/res/layout/card_episode.xml app/src/main/res/layout/row_media.xml app/src/main/res/layout/row_section.xml app/src/main/res/layout/row_server.xml app/src/main/res/layout/dialog_continue_actions.xml app/src/main/res/drawable/holo_progress.xml app/src/main/java/com/juying/medianest/ui/MainActivity.java app/src/main/res/values/strings.xml
git commit -m "feat(ui): redraw home content with Holo cards and states"
```

---

### Task 7: 重绘详情、季集与人物页

**Files:**
- Modify: `app/src/main/java/com/juying/medianest/ui/DetailActivity.java:59-295,298-777,1008-1470,1527-1696,1853-2025`
- Modify: `app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java:45-323`
- Modify: `app/src/main/java/com/juying/medianest/ui/Ui.java:29-42`
- Delete: `app/src/main/res/layout/activity_detail.xml`
- Modify: `app/src/main/AndroidManifest.xml:66-67`

**Interfaces:**
- Consumes: `HoloActivity`、`HoloWidgets`、`ImageLoader`、现有 `MediaUseCases`。
- Produces:
  - 详情 ActionBar 标题与向上导航。
  - 操作顺序：播放、收藏、已看、视图切换。
  - 当前剧集 `setSelected(true)`，焦点仅由 selector 表达。

- [ ] **Step 1: 切换详情与人物基类并接入 ActionBar**

将两个 Activity 改为 `extends HoloActivity`；在 `setContentView()` 后调用：

```java
        enableActionBar(true);
        installActionBarInset();
```

在 `DetailActivity.applyHeader()` 中设置：

```java
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setTitle(item.displayTitle());
            bar.setSubtitle(subtitleText.getText());
        }
```

在 `PersonDetailActivity.applyPerson()` 中设置 `getActionBar().setTitle(person.name)`。`AndroidManifest.xml` 不需要新增主题，由基类在 `super.onCreate()` 前应用。

- [ ] **Step 2: 删除详情页硬编码飞牛配色与旧圆角工厂**

删除 `C_TEXT`、`C_SUB`、`C_MUTED`、`C_ACCENT`、`C_GOLD`、`C_HEART`、`C_DARK_TEXT`、`C_EP_BG`、`PILL_RADIUS` 等旧视觉常量；删除 `rounded()`、`stroked()`、`outlined()` 三个 `GradientDrawable` 工厂。

`text()` 改为按语义资源取色：

```java
    private TextView text(String value, int size, int primary, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        view.setTextColor(HoloWidgets.color(this,
                primary ? R.attr.holoText : R.attr.holoTextSecondary));
        view.setIncludeFontPadding(false);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }
```

将 `topInset()` 改为 `return 0;`；ActionBar 高度只由画布 inset 处理，禁止二次 `topMargin`。

- [ ] **Step 3: 重绘主操作按钮**

`buildButtonsRow()` 中 `playPill` 通过 `HoloWidgets.setBackground(playPill, R.attr.holoButtonBackground)` 应用主题按钮，高度 `112px`，最小宽度 `260px`，取消大胶囊圆角；`refreshPill()` 只设置 `setSelected()` 与文字颜色，不再创建渐变背景。

`circleButton()` 通过 `HoloWidgets.setBackground()` 使用 `R.attr.holoImageButtonBackground`，尺寸 `112px`，图标使用平台 Holo 资源或文字标签；收藏与已看选中分别使用 `setSelected()`，焦点由 selector 的 focused 状态显示。

- [ ] **Step 4: 重绘季卡、数字集与缩略图集**

`buildSeasonCard()` 根背景通过 `HoloWidgets.setBackground()` 使用 `R.attr.holoCardBackground`，不使用旧 `poster_card_selector`；海报保持 `CENTER_CROP`，标题/副标题使用语义色。

`renderEpisodeNumbers()` 中每个数字按钮：

```java
            HoloWidgets.setBackground(b, R.attr.holoCardBackground);
            b.setTextColor(HoloWidgets.color(this, R.attr.holoText));
            b.setSelected(number == currentEpNumber);
            b.setOnFocusChangeListener(new View.OnFocusChange() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    setGridFocused(hasFocus);
                    if (hasFocus) {
                        ensureVisible(v);
                    }
                }
            });
```

`refreshEpisodeSelection()` 只调用 `setSelected()`，不再手写焦点文字色。

`buildEpisodeCard()` 根背景通过 `HoloWidgets.setBackground()` 使用 `R.attr.holoCardBackground`，删除额外 `border` View 与 `RoundedClipLayout` 的大圆角，评分使用 `HoloWidgets.badge()`，进度填充使用 `@drawable/holo_progress.xml`。

- [ ] **Step 5: 重绘电影轨道选择与简介弹窗**

`buildDropdown()` 通过 `HoloWidgets.setBackground()` 使用 `R.attr.holoInputBackground`，右侧箭头使用 `TextView` 的 `▾`，删除 `ChevronView` 自定义绘制类。`showTrackDialog()` 使用 `HoloWidgets.dialog()` 或原生 Holo `AlertDialog`，选项行通过 `HoloWidgets.setBackground()` 使用 `R.attr.holoRowBackground`。

`buildOverview()` 的点击弹窗改为：

```java
                HoloWidgets.dialog(DetailActivity.this, R.string.detail_overview,
                        full, R.string.close, null, 0, null);
```

- [ ] **Step 6: 删除网格聚焦时旧背景变暗**

删除 `dim` 字段及 `buildUi()` 中创建/添加 `dim` 的代码；`setGridFocused()` 只保留 `gridFocused` 状态供焦点逻辑使用，不再改变背景 alpha。

- [ ] **Step 7: 重绘人物页**

`PersonDetailActivity` 删除旧颜色常量与 `stroked()`；头像保留 `RoundedClipLayout`，圆角改为 `8px`；作品卡根背景通过 `HoloWidgets.setBackground()` 使用 `R.attr.holoCardBackground`，删除 `border` View 与 `animate().scaleX()/scaleY()`；标题与元信息使用 `Holo.Body`/`Holo.Secondary`。

- [ ] **Step 8: 删除未使用的旧详情 XML**

```bash
git rm app/src/main/res/layout/activity_detail.xml
```

- [ ] **Step 9: 验证构建与详情/人物基础视觉**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.juying.medianest.app/com.juying.medianest.ui.MainActivity
```

Expected: 构建 PASS；从真实媒体项进入详情与人物页，ActionBar 不遮挡内容，播放/收藏/已看/视图切换顺序正确。

- [ ] **Step 10: 提交详情与人物 Holo 页面**

```bash
git add app/src/main/java/com/juying/medianest/ui/DetailActivity.java app/src/main/java/com/juying/medianest/ui/PersonDetailActivity.java app/src/main/java/com/juying/medianest/ui/Ui.java app/src/main/AndroidManifest.xml
git commit -m "feat(ui): redraw detail and person pages in Holo"
```

---

### Task 8: 固化选集、网格与选中态焦点规则

**Files:**
- Create: `app/src/main/java/com/juying/medianest/ui/GridNavigation.java`
- Create: `app/src/main/java/com/juying/medianest/ui/HoloFocus.java`
- Create: `app/src/test/java/com/juying/medianest/ui/GridNavigationTest.java`
- Modify: `app/src/main/java/com/juying/medianest/ui/DetailActivity.java:1247-1365,1384-1470,1908-1984`
- Modify: `app/src/main/java/com/juying/medianest/ui/MainActivity.java:1418-1486`

**Interfaces:**
- Consumes: 当前网格行、焦点 View、ActionBar inset。
- Produces:
  - `GridNavigation.LEFT/RIGHT/UP/DOWN`
  - `GridNavigation.move(int index, int count, int columns, int direction) -> int`
  - `HoloFocus.linkGrid(List<List<View>>, View above, View below, boolean wrapHorizontal) -> void`
  - 越界返回 `-1`，由页面决定回操作行或演职人员，禁止跨区跳转。

- [ ] **Step 1: 写网格边界测试**

创建 `GridNavigationTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class GridNavigationTest {
    @Test
    public void leftAndRightContinueAcrossRowsWithoutWrapping() {
        assertEquals(3, GridNavigation.move(4, 10, 5, GridNavigation.LEFT));
        assertEquals(5, GridNavigation.move(4, 10, 5, GridNavigation.RIGHT));
        assertEquals(-1, GridNavigation.move(0, 10, 5, GridNavigation.LEFT));
        assertEquals(-1, GridNavigation.move(9, 10, 5, GridNavigation.RIGHT));
    }

    @Test
    public void upAndDownUseFixedColumns() {
        assertEquals(0, GridNavigation.move(7, 10, 5, GridNavigation.UP));
        assertEquals(9, GridNavigation.move(4, 10, 5, GridNavigation.DOWN));
        assertEquals(-1, GridNavigation.move(2, 10, 5, GridNavigation.UP));
        assertEquals(-1, GridNavigation.move(8, 10, 5, GridNavigation.DOWN));
    }

    @Test
    public void emptyOrInvalidGridStaysSafe() {
        assertEquals(-1, GridNavigation.move(0, 0, 5, GridNavigation.RIGHT));
        assertEquals(-1, GridNavigation.move(-1, 10, 5, GridNavigation.DOWN));
        assertEquals(-1, GridNavigation.move(10, 10, 5, GridNavigation.LEFT));
        assertEquals(-1, GridNavigation.move(0, 10, 0, GridNavigation.RIGHT));
    }
}
```

- [ ] **Step 2: 运行测试确认类缺失**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.GridNavigationTest
```

Expected: FAIL with `cannot find symbol GridNavigation`。

- [ ] **Step 3: 实现纯网格策略**

创建 `GridNavigation.java`：

```java
package com.juying.medianest.ui;

public final class GridNavigation {
    public static final int LEFT = 0;
    public static final int RIGHT = 1;
    public static final int UP = 2;
    public static final int DOWN = 3;

    private GridNavigation() {
    }

    public static int move(int index, int count, int columns, int direction) {
        if (count <= 0 || columns <= 0 || index < 0 || index >= count) {
            return -1;
        }
        if (direction == LEFT) {
            return index > 0 ? index - 1 : -1;
        }
        if (direction == RIGHT) {
            return index + 1 < count ? index + 1 : -1;
        }
        if (direction == UP) {
            return index >= columns ? index - columns : -1;
        }
        if (direction == DOWN) {
            return index + columns < count ? index + columns : -1;
        }
        return -1;
    }
}
```

- [ ] **Step 4: 实现 Android 焦点绑定器**

创建 `HoloFocus.java`：

```java
package com.juying.medianest.ui;

import android.view.View;

import java.util.List;

public final class HoloFocus {
    private HoloFocus() {
    }

    public static void linkGrid(List<List<View>> rows, View above, View below,
                                boolean wrapHorizontal) {
        if (rows == null) {
            return;
        }
        int nextId = 0x70000000;
        for (List<View> row : rows) {
            if (row == null) {
                continue;
            }
            for (View view : row) {
                if (view != null) {
                    view.setId(nextId++);
                    view.setFocusable(true);
                    view.setFocusableInTouchMode(true);
                }
            }
        }
        for (int r = 0; r < rows.size(); r++) {
            List<View> row = rows.get(r);
            if (row == null) {
                continue;
            }
            for (int c = 0; c < row.size(); c++) {
                View view = row.get(c);
                if (view == null) {
                    continue;
                }
                View left = c > 0 ? row.get(c - 1) : null;
                View right = c + 1 < row.size() ? row.get(c + 1) : null;
                if (wrapHorizontal && left == null && r > 0) {
                    List<View> previous = rows.get(r - 1);
                    if (previous != null && !previous.isEmpty()) {
                        left = previous.get(previous.size() - 1);
                    }
                }
                if (wrapHorizontal && right == null && r + 1 < rows.size()) {
                    List<View> next = rows.get(r + 1);
                    if (next != null && !next.isEmpty()) {
                        right = next.get(0);
                    }
                }
                view.setNextFocusLeftId(left == null ? view.getId() : left.getId());
                view.setNextFocusRightId(right == null ? view.getId() : right.getId());
                View up = verticalTarget(rows, r - 1, c, above);
                View down = verticalTarget(rows, r + 1, c, below);
                view.setNextFocusUpId(up == null ? view.getId() : up.getId());
                view.setNextFocusDownId(down == null ? view.getId() : down.getId());
            }
        }
    }

    private static View verticalTarget(List<List<View>> rows, int row, int column, View fallback) {
        if (row >= 0 && row < rows.size()) {
            List<View> targetRow = rows.get(row);
            if (targetRow != null && !targetRow.isEmpty()) {
                return targetRow.get(Math.min(column, targetRow.size() - 1));
            }
        }
        return fallback;
    }
}
```

- [ ] **Step 5: 详情选集使用纯策略**

将 `configureEpisodeGrid()` 的方向键处理替换为：

```java
                    int target = GridNavigation.move(index, episodeViews.size(),
                            episodeViewMode == 0 ? EPISODE_COLUMNS : 1, direction);
                    if (target >= 0) {
                        episodeViews.get(target).requestFocus();
                    } else if (direction == GridNavigation.UP) {
                        playPill.requestFocus();
                    } else if (direction == GridNavigation.DOWN) {
                        if (firstCastView != null) {
                            firstCastView.requestFocus();
                        }
                    }
                    return true;
```

`direction` 由 `keyCode` 映射为四个常量；缩略图模式使用一列连续索引，数字模式使用 15 列。`configureEpisodeFocus()` 删除 `listView.setNextFocusRightId(R.id.detail_view_list)` 自环，边界键保持当前控件。

- [ ] **Step 6: 演职人员上行只回首集**

将 `configureCastFocus()` 中 `current.setNextFocusUpId()` 固定为 `firstEpisodeView.getId()`；首集向下只到 `firstCastView`，末集向下也到 `firstCastView`，不进入视图切换。

- [ ] **Step 7: 首页网格使用统一绑定器**

将 `bindGridFocus()` 中重复 ID 与四向绑定替换为：

```java
        HoloFocus.linkGrid(gridRows,
                filterBarViews.isEmpty() ? null : filterBarViews.get(0),
                gridRows.isEmpty() ? null : gridRows.get(gridRows.size() - 1).get(0),
                true);
```

保留 `centerGridFocus()` 的滚动定位；筛选栏向下仍指向第一行首项。

- [ ] **Step 8: 运行测试并真机走查边界**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.GridNavigationTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell uiautomator dump /sdcard/focus.xml
adb pull /sdcard/focus.xml focus.xml
```

Expected: 纯 JVM 测试 PASS；实体遥控器在数字集首行上、末行下、左右边界不跳到视图切换或演职人员；当前集蓝色选中与焦点描边同时可见且可区分。

- [ ] **Step 9: 提交焦点策略**

```bash
git add app/src/main/java/com/juying/medianest/ui/GridNavigation.java app/src/main/java/com/juying/medianest/ui/HoloFocus.java app/src/test/java/com/juying/medianest/ui/GridNavigationTest.java app/src/main/java/com/juying/medianest/ui/DetailActivity.java app/src/main/java/com/juying/medianest/ui/MainActivity.java
git commit -m "fix(ui): enforce deterministic Holo grid focus boundaries"
```

---

### Task 9: 重绘搜索键盘、历史与结果

**Files:**
- Create: `app/src/main/res/layout/item_search_key.xml`
- Create: `app/src/main/res/layout/item_search_history.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java:52-453,515-580,647-1060`
- Modify: `app/src/main/AndroidManifest.xml:50-51`

**Interfaces:**
- Consumes: `HoloActivity`、现有 `searchSeq`、`pendingSearch`、`history`、`requestSearch()`、`showSystemKeyboard()`。
- Produces:
  - `R.id.search_input`、`R.id.search_keyboard`、`R.id.search_results`、`R.id.search_history`。
  - 6 列遥控键盘；结果使用重绘后的 `card_poster.xml`。

- [ ] **Step 1: 创建键盘键与历史项布局**

`item_search_key.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<TextView xmlns:android="http://schemas.android.com/apk/res/android"
    style="@style/Holo.Button"
    android:layout_width="76px"
    android:layout_height="76px"
    android:gravity="center"
    android:padding="0px"
    android:textSize="36px" />
```

`item_search_history.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<TextView xmlns:android="http://schemas.android.com/apk/res/android"
    style="@style/Holo.Button"
    android:layout_width="wrap_content"
    android:layout_height="96px"
    android:gravity="center_vertical"
    android:maxLines="1"
    android:paddingLeft="32px"
    android:paddingRight="32px"
    android:textSize="34px" />
```

- [ ] **Step 2: 切换搜索页基类与 ActionBar**

将类声明改为 `extends HoloActivity`；`setContentView(buildRoot())` 后加入：

```java
        enableActionBar(true);
        installActionBarInset();
        getActionBar().setTitle(R.string.search);
```

根布局不再增加 `171px` 等旧顶栏偏移；搜索内容从 inset 下方开始。

- [ ] **Step 3: 替换所有旧颜色与胶囊背景**

删除 `COLOR_BG`、`COLOR_CARD`、`COLOR_TEXT`、`COLOR_TEXT_SECONDARY`、`COLOR_HINT`、`COLOR_MUTED`；文字统一通过 `HoloWidgets.color()` 使用 `R.attr.holoText`/`R.attr.holoTextSecondary`，XML 背景使用 `?android:attr/colorBackground` 或 `?attr/holoSurface`。

将 `buttonBg()`、`pillButtonBg()`、`historyClearBg()`、`keyBg()`、`chipBg()` 全部删除，调用点分别改为：

```java
        HoloWidgets.setBackground(view, R.attr.holoButtonBackground);
```

搜索结果边框删除 `updateSearchBorder()` 的自绘描边，卡片根使用 `holo_card_selector`。

- [ ] **Step 4: 重写 KeyAdapter.getView()**

将键位创建替换为：

```java
        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TextView key = convertView == null
                    ? (TextView) LayoutInflater.from(getContext())
                            .inflate(R.layout.item_search_key, parent, false)
                    : (TextView) convertView;
            key.setText(String.valueOf(KEYS.charAt(position)));
            key.setContentDescription(String.valueOf(KEYS.charAt(position)));
            key.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    appendKey(KEYS.charAt(position));
                }
            });
            return key;
        }
```

`position` 在匿名监听中必须声明为 `final int position`；删除 `scaleAnim()` 与焦点放大动画。

- [ ] **Step 5: 重绘历史项并保留请求取消**

`fillChips()` 使用 `item_search_history.xml`，点击后填入 `query`、`refreshInput()`、`requestSearch()`；`onPause()`/`onDestroy()` 继续移除 `pendingSearch` 并递增 `searchSeq`，防止旧回包覆盖新查询。

`showErrorDialog()`/`hideErrorDialog()` 使用 `HoloWidgets.dialog()`；背景内容不可聚焦，关闭后焦点回到清空键或最后一个键盘键。

- [ ] **Step 6: 固定键盘与结果焦点边界**

`focusDefaultKey()` 默认位置仍为 14；键盘右缘不跳历史，历史左缘只回键盘最后键位；结果左缘回键盘，结果网格上下按实际列数移动。所有隐藏面板中的 View 在切面前 `setVisibility(GONE)`。

- [ ] **Step 7: 构建并真机验证搜索**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.juying.medianest.app/com.juying.medianest.ui.OfficialSearchActivity
adb shell input keyevent 20
adb shell input keyevent 23
adb shell uiautomator dump /sdcard/search.xml
adb pull /sdcard/search.xml search.xml
```

Expected: 6 列键盘、历史、结果、错误/空态均为 Holo；连续输入不出现旧请求覆盖，返回键先关错误弹窗再退出搜索。

- [ ] **Step 8: 提交搜索页**

```bash
git add app/src/main/res/layout/item_search_key.xml app/src/main/res/layout/item_search_history.xml app/src/main/java/com/juying/medianest/ui/OfficialSearchActivity.java app/src/main/AndroidManifest.xml
git commit -m "feat(ui): redraw remote search in Holo"
```

---

### Task 10: 重绘服务器发现、手动添加与协议选择

**Files:**
- Create: `app/src/main/res/layout/activity_add_server_holo.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java:44-676`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialAddServerActivity.java:37-418`
- Modify: `app/src/main/AndroidManifest.xml:59-62`
- Create: `app/src/main/res/layout/item_server_card.xml`

**Interfaces:**
- Consumes: `DiscoveryService`、现有 `collect()`、`openEntry()`、`doConnect()`、`upsertServer()`。
- Produces:
  - `RadioGroup` 选择 `FNOS`/`JELLYFIN`。
  - 原生 `Switch` 选择 HTTPS。
  - `R.id.add_server_host`、`R.id.add_server_port`、`R.id.add_server_https` 保持原 ID。

- [ ] **Step 1: 创建手动添加页 XML**

创建 `activity_add_server_holo.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<com.juying.medianest.ui.DesignCanvasLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/add_server_canvas"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="?android:attr/colorBackground">

    <ScrollView
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:fillViewport="true"
        android:scrollbars="none">
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="vertical"
            android:padding="120px">
            <TextView
                style="@style/Holo.SectionTitle"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:text="@string/title_add_server" />
            <TextView
                style="@style/Holo.Secondary"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="48px"
                android:text="@string/server_type" />
            <RadioGroup
                android:id="@+id/add_server_type"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="16px"
                android:orientation="horizontal">
                <RadioButton
                    android:id="@+id/add_server_type_fnos"
                    style="@style/Holo.Body"
                    android:layout_width="wrap_content"
                    android:layout_height="112px"
                    android:text="@string/provider_fnos" />
                <RadioButton
                    android:id="@+id/add_server_type_jellyfin"
                    style="@style/Holo.Body"
                    android:layout_width="wrap_content"
                    android:layout_height="112px"
                    android:layout_marginLeft="48px"
                    android:text="@string/provider_jellyfin" />
            </RadioGroup>
            <TextView
                style="@style/Holo.Secondary"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="40px"
                android:text="@string/server_host" />
            <EditText
                android:id="@+id/add_server_host"
                style="@style/Holo.Input"
                android:layout_width="match_parent"
                android:layout_height="112px"
                android:inputType="textUri"
                android:singleLine="true" />
            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="32px"
                android:gravity="center_vertical"
                android:orientation="horizontal">
                <EditText
                    android:id="@+id/add_server_port"
                    style="@style/Holo.Input"
                    android:layout_width="320px"
                    android:layout_height="112px"
                    android:inputType="number"
                    android:singleLine="true" />
                <Switch
                    android:id="@+id/add_server_https"
                    style="@style/Holo.Body"
                    android:layout_width="wrap_content"
                    android:layout_height="112px"
                    android:layout_marginLeft="48px"
                    android:text="@string/server_https" />
            </LinearLayout>
            <Button
                android:id="@+id/add_server_connect"
                style="@style/Holo.Button"
                android:layout_width="360px"
                android:layout_height="112px"
                android:layout_marginTop="48px"
                android:text="@string/connect" />
        </LinearLayout>
    </ScrollView>
</com.juying.medianest.ui.DesignCanvasLayout>
```

- [ ] **Step 2: 重写 OfficialAddServerActivity 的 build()**

保留 `onCreate()` 的 repository 初始化；将 `build()` 替换为：

```java
    private View build() {
        View root = LayoutInflater.from(this).inflate(R.layout.activity_add_server_holo, null, false);
        etHost = (EditText) root.findViewById(R.id.add_server_host);
        etPort = (EditText) root.findViewById(R.id.add_server_port);
        swHttps = (Switch) root.findViewById(R.id.add_server_https);
        btnConnect = (TextView) root.findViewById(R.id.add_server_connect);
        RadioGroup types = (RadioGroup) root.findViewById(R.id.add_server_type);
        etHost.setText(defaultSubnet());
        etPort.setText("5667");
        swHttps.setChecked(true);
        types.check(R.id.add_server_type_fnos);
        types.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                selectMode(checkedId == R.id.add_server_type_jellyfin ? "JELLYFIN" : "FNOS");
            }
        });
        btnConnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doConnect();
            }
        });
        return root;
    }
```

将 `swHttps` 字段类型改为 `android.widget.Switch`；删除 `HttpsSwitch` 内部类、`fnOption`/`jellyfinOption`、`styleTypeOption()` 与旧 `put()` 坐标布局。`doConnect()`、`upsertServer()`、默认端口与登录跳转保持不变。

- [ ] **Step 3: 重绘发现页服务器卡**

创建 `item_server_card.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="320px"
    android:layout_height="440px"
    android:background="?attr/holoCardBackground"
    android:clickable="true"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:gravity="center"
    android:orientation="vertical"
    android:padding="24px">
    <TextView
        android:id="@+id/server_kind"
        style="@style/Holo.Secondary"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center" />
    <ImageView
        android:id="@+id/server_icon"
        android:layout_width="128px"
        android:layout_height="128px"
        android:layout_marginTop="32px"
        android:scaleType="centerInside"
        android:src="@android:drawable/ic_menu_myplaces" />
    <TextView
        android:id="@+id/server_name"
        style="@style/Holo.Body"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="32px"
        android:ellipsize="end"
        android:gravity="center"
        android:maxLines="2" />
    <TextView
        android:id="@+id/server_meta"
        style="@style/Holo.Secondary"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="16px"
        android:ellipsize="end"
        android:gravity="center"
        android:maxLines="2" />
</LinearLayout>
```

`OfficialScanDeviceActivity` 的每个服务器卡inflate该布局，绑定 `Entry` 到根 tag；删除 `cardBg()`、`parts/rects` 坐标重排、焦点放大和飞牛快照背景。扫描状态使用 `HoloWidgets.state()` 或 Holo `ProgressBar`；添加卡使用相同布局，文字“添加服务器”，图标用 `@android:drawable/ic_input_add`。

- [ ] **Step 4: 接入 ActionBar 与焦点**

两个 Activity 改为 `extends HoloActivity`；`setContentView()` 后调用 `enableActionBar(true)`、`installActionBarInset()`，标题分别为“选择影视服务器”“添加影视服务器”。

服务器网格显式绑定左右、上下同列与行边界；首行上回 ActionBar 原生焦点搜索，末行下自环；扫描刷新不重建当前焦点卡。

- [ ] **Step 5: 构建并验证两种 Provider 添加路径**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.juying.medianest.app/com.juying.medianest.ui.OfficialScanDeviceActivity
```

Expected: RadioGroup、Switch、输入框、连接按钮均为 Holo；切换 Jellyfin 时端口 8096、HTTPS 关闭；fnOS 时端口 5667、HTTPS 开启；连接失败不清空已输入地址。

- [ ] **Step 6: 提交服务器页**

```bash
git add app/src/main/res/layout/activity_add_server_holo.xml app/src/main/res/layout/item_server_card.xml app/src/main/java/com/juying/medianest/ui/OfficialScanDeviceActivity.java app/src/main/java/com/juying/medianest/ui/OfficialAddServerActivity.java app/src/main/AndroidManifest.xml
git commit -m "feat(ui): redraw server discovery and manual setup"
```

---

### Task 11: 重绘登录与账号管理

**Files:**
- Create: `app/src/main/res/layout/item_account_card.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialLoginActivity.java:43-483`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialAccountActivity.java:40-520`
- Modify: `app/src/main/AndroidManifest.xml:58,63-65`

**Interfaces:**
- Consumes: `MediaUseCases.verify()`、`AccountRepository`、`ConfigRepository`、`loadWebAuthConfig()`。
- Produces:
  - 登录表单焦点顺序：用户名 -> 密码 -> 显示密码 -> 登录 -> 高级参数。
  - 账号卡 5 列，当前账号使用 selected，焦点使用 focused。

- [ ] **Step 1: 创建账号卡布局**

创建 `item_account_card.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="320px"
    android:layout_height="440px"
    android:background="?attr/holoCardBackground"
    android:clickable="true"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:gravity="center"
    android:orientation="vertical"
    android:padding="24px">
    <ImageView
        android:layout_width="128px"
        android:layout_height="128px"
        android:src="@android:drawable/ic_menu_myplaces" />
    <TextView
        android:id="@+id/account_name"
        style="@style/Holo.Body"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="32px"
        android:ellipsize="end"
        android:gravity="center"
        android:maxLines="2" />
    <TextView
        android:id="@+id/account_state"
        style="@style/Holo.Secondary"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="16px"
        android:gravity="center" />
</LinearLayout>
```

- [ ] **Step 2: 重绘登录页构建方法**

将登录页颜色常量、图标字体、胶囊背景、焦点放大全部删除；输入框使用 `@style/Holo.Input`，登录/高级/切换服务器按钮使用 `HoloWidgets.button()`。

“显示密码”按钮改为文字按钮：

```java
        eye = HoloWidgets.button(this, passVisible ? R.string.hide_password : R.string.show_password,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        togglePassVisible();
                    }
                });
```

删除 `pill()`、`inputBg()`、`bindInputFocus()` 中的 `GradientDrawable` 与 scale 动画；密码可见性仍通过 `PasswordTransformationMethod` 切换。

- [ ] **Step 3: 保留认证逻辑与签名参数边界**

`doLogin()`、`loadWebAuthConfig()`、`App.fetchAuthConfig()`、pending server extras、401/失败提示、账号保存与跳转保持原实现；只替换 UI 构建和错误呈现。Jellyfin 隐藏高级签名面板，fnOS 显示签名状态与重试按钮；不得在日志或 UI 中输出 secret/apiKey。

- [ ] **Step 4: 重绘账号网格**

`OfficialAccountActivity.addAccountCard()` 改为inflate `item_account_card.xml`，绑定用户名与“当前账号/切换到该账号”；当前卡调用 `setSelected(isCurrent(account))`，不再创建圆形头像、白色胶囊和聚焦放大。

删除 `Card` 内部坐标类、`cardBgDrawable()`、`applyCardState()` 的坐标重排与 `dialogOverlay` 旧背景；退出确认使用 `HoloWidgets.dialog()`。

- [ ] **Step 5: 固定账号网格焦点**

保留 5 列几何，使用 `HoloFocus.linkGrid()`；“添加用户”固定为第 0 项；切换服务器按钮在网格上方，网格首行上回到该按钮，左右不跨行，末行下自环。切换/退出后返回首页并清空旧 Activity 栈。

- [ ] **Step 6: 接入 ActionBar**

两个 Activity 改为 `extends HoloActivity`；登录页标题为服务器名或“登录”，账号页标题为“账号管理”；`enableActionBar(true)` 与 `installActionBarInset()` 在 `setContentView()` 后调用。

- [ ] **Step 7: 构建并验证账号隔离**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.juying.medianest.app/com.juying.medianest.ui.OfficialLoginActivity
```

Expected: 登录页所有字段可聚焦；密码默认遮蔽；退出必须确认；切换账号后首页使用目标 Provider，令牌与播放会话不混用。

- [ ] **Step 8: 提交登录与账号页**

```bash
git add app/src/main/res/layout/item_account_card.xml app/src/main/java/com/juying/medianest/ui/OfficialLoginActivity.java app/src/main/java/com/juying/medianest/ui/OfficialAccountActivity.java app/src/main/AndroidManifest.xml
git commit -m "feat(ui): redraw login and account management"
```

---

### Task 12: 重绘设置、更多、关于与启动页并启用主题切换

**Files:**
- Create: `app/src/main/res/layout/activity_more_holo.xml`
- Create: `app/src/main/res/layout/activity_about_holo.xml`
- Modify: `app/src/main/res/layout/activity_bootstrap.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java:49-767`
- Modify: `app/src/main/java/com/juying/medianest/ui/OfficialMoreActivity.java:35-278`
- Modify: `app/src/main/java/com/juying/medianest/ui/AboutActivity.java:17-101`
- Modify: `app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java:26-129`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/AndroidManifest.xml:38-58`

**Interfaces:**
- Consumes: `ThemePrefs`、`HoloTheme.restart()`、现有设置同步方法。
- Produces:
  - `R.id.theme_dark`、`R.id.theme_light` 单选组。
  - 主题保存后提示“重启应用后生效”并执行受控重启。
  - Bootstrap 保留能力探测与 600ms 最短展示逻辑。

- [ ] **Step 1: 在设置外观页加入主题单选组**

在 `buildAppearancePanel()` 顶部加入：

```java
        final RadioGroup themes = new RadioGroup(this);
        themes.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton dark = new RadioButton(this);
        dark.setId(R.id.theme_dark);
        dark.setText(R.string.theme_dark);
        RadioButton light = new RadioButton(this);
        light.setId(R.id.theme_light);
        light.setText(R.string.theme_light);
        themes.addView(dark);
        themes.addView(light);
        themes.check(ThemePrefs.get(this) == ThemeChoice.DARK ? R.id.theme_dark : R.id.theme_light);
        themes.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                ThemeChoice choice = checkedId == R.id.theme_light ? ThemeChoice.LIGHT : ThemeChoice.DARK;
                ThemePrefs.set(OfficialSettingsActivity.this, choice);
                Toast.makeText(OfficialSettingsActivity.this,
                        R.string.theme_restart_required, Toast.LENGTH_LONG).show();
                HoloTheme.restart(OfficialSettingsActivity.this);
            }
        });
```

主题选择是本地设置，不进入 `syncFromServer()`、`syncLanguageToServer()` 或 `syncListSettingToServer()`。

- [ ] **Step 2: 重绘设置页视觉并保留服务端同步**

`OfficialSettingsActivity` 改为 `extends HoloActivity`；删除旧配色、图标字体、左侧胶囊与焦点放大。设置项通过 `HoloWidgets.setBackground()` 使用 `R.attr.holoRowBackground`，开关使用原生 `Switch`，单选使用 `RadioButton`，说明使用 `Holo.Secondary`。

保留 `syncFromServer()`、`applyServerPrefs()`、`applyToggle()`、`syncLanguageToServer()`、`syncListSettingToServer()`、`userTouched` 防回包覆盖逻辑；仅将 `ToggleView` 的自绘开关外观换成原生 `Switch` 的 checked 状态。

- [ ] **Step 3: 创建更多页 XML**

创建 `activity_more_holo.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<com.juying.medianest.ui.DesignCanvasLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="?android:attr/colorBackground">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:orientation="vertical"
        android:padding="100px">
        <Button
            android:id="@+id/more_settings"
            style="@style/Holo.Button"
            android:layout_width="match_parent"
            android:layout_height="128px"
            android:text="@string/title_settings" />
        <Button
            android:id="@+id/more_update"
            style="@style/Holo.Button"
            android:layout_width="match_parent"
            android:layout_height="128px"
            android:layout_marginTop="32px"
            android:text="@string/check_update" />
        <Button
            android:id="@+id/more_about"
            style="@style/Holo.Button"
            android:layout_width="match_parent"
            android:layout_height="128px"
            android:layout_marginTop="32px"
            android:text="@string/title_about" />
        <TextView
            android:id="@+id/more_version"
            style="@style/Holo.Secondary"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginTop="48px" />
    </LinearLayout>
</com.juying.medianest.ui.DesignCanvasLayout>
```

`OfficialMoreActivity` 只inflate该 XML、绑定三个现有跳转/提示和版本号；删除 `CardBorder`、字体图标与坐标布局。

- [ ] **Step 4: 创建关于页 XML**

创建 `activity_about_holo.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<com.juying.medianest.ui.DesignCanvasLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="?android:attr/colorBackground">
    <ScrollView
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:fillViewport="true"
        android:scrollbars="none">
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="vertical"
            android:padding="120px">
            <ImageView
                android:layout_width="420px"
                android:layout_height="140px"
                android:scaleType="fitCenter"
                android:src="@mipmap/ic_launcher" />
            <TextView
                style="@style/Holo.SectionTitle"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="48px"
                android:text="@string/title_about" />
            <TextView
                android:id="@+id/about_intro"
                style="@style/Holo.Body"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="32px" />
            <TextView
                android:id="@+id/about_version"
                style="@style/Holo.Secondary"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="48px" />
            <TextView
                style="@style/Holo.Secondary"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="32px"
                android:text="@string/third_party_notice" />
        </LinearLayout>
    </ScrollView>
</com.juying.medianest.ui.DesignCanvasLayout>
```

`AboutActivity` 只绑定 `INTRO`、`BuildConfig.VERSION_NAME` 与 ActionBar；删除 `noto_fz.ttf` 加载和所有旧坐标绘制。

- [ ] **Step 5: 重绘启动页**

`activity_bootstrap.xml` 保留 `boot_status`/`boot_copyright` ID；背景改为 `@color/holo_background`，Logo 使用 `@mipmap/ic_launcher`，状态文字使用 `Holo.Body`，版权使用 `Holo.Secondary`；删除官方 splash 背景/Logo 图片引用。

`BootstrapActivity` 改为 `extends HoloActivity`，覆盖：

```java
    @Override
    protected boolean usesActionBar() {
        return false;
    }
```

保留 `DeviceProbe`、超时、`AtomicBoolean`、能力保存与 `goNext()` 的 600ms 最短展示逻辑。

- [ ] **Step 6: 添加主题文案与设置页 ActionBar**

在 `strings.xml` 加入：

```xml
    <string name="theme_title">界面主题</string>
    <string name="theme_dark">Holo Dark</string>
    <string name="theme_light">浅色内容 + 深色 Action Bar</string>
    <string name="theme_restart_required">主题已保存，重启应用后生效</string>
    <string name="title_about">关于聚映</string>
    <string name="title_add_server">添加影视服务器</string>
    <string name="check_update">检查版本更新</string>
    <string name="server_type">服务器类型</string>
    <string name="server_host">IP / FN ID / 域名</string>
    <string name="server_https">HTTPS</string>
    <string name="provider_fnos">飞牛影视</string>
    <string name="provider_jellyfin">Jellyfin</string>
    <string name="connect">连接</string>
    <string name="close">关闭</string>
    <string name="show_password">显示密码</string>
    <string name="hide_password">隐藏密码</string>
    <string name="loading">正在加载</string>
    <string name="load_failed">加载失败</string>
    <string name="play_from_start">从头播放</string>
    <string name="remove_from_continue">从继续观看移除</string>
    <string name="detail_overview">作品简介</string>
    <string name="third_party_notice">第三方客户端，与飞牛官方无关；播放与字幕使用项目现有开源组件。</string>
```

设置、更多、关于页均在 `setContentView()` 后调用 `enableActionBar(true)` 与 `installActionBarInset()`。

- [ ] **Step 7: 验证双主题重启与全部辅助页**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.juying.medianest.app/com.juying.medianest.ui.OfficialSettingsActivity
```

Expected: 默认 Dark；选择 Light 后任务栈清空并回到启动页，所有内容页为浅色、ActionBar 深色；再次切回 Dark 一致。播放语言、评分、分辨率、已看标记与 fnOS 服务端同步不回退。

- [ ] **Step 8: 提交辅助页与主题切换**

```bash
git add app/src/main/res/layout/activity_more_holo.xml app/src/main/res/layout/activity_about_holo.xml app/src/main/res/layout/activity_bootstrap.xml app/src/main/java/com/juying/medianest/ui/OfficialSettingsActivity.java app/src/main/java/com/juying/medianest/ui/OfficialMoreActivity.java app/src/main/java/com/juying/medianest/ui/AboutActivity.java app/src/main/java/com/juying/medianest/ui/BootstrapActivity.java app/src/main/res/values/strings.xml app/src/main/AndroidManifest.xml
git commit -m "feat(ui): finish Holo settings and auxiliary pages"
```

---

### Task 13: 统一播放器 OSD 与返回键纯策略

**Files:**
- Modify: `app/src/main/java/com/juying/medianest/ui/OsdKeys.java`
- Create: `app/src/test/java/com/juying/medianest/ui/OsdKeysTest.java`

**Interfaces:**
- Consumes: Android `KeyEvent` 数值常量，但不 import Android SDK。
- Produces:
  - `OsdKeys.Panel { NONE, EPISODES, QUALITY, SUBTITLE, AUDIO, SPEED, SETTINGS, PLAY_INFO, SUBTITLE_ADJUST, ERROR }`
  - `OsdKeys.Action { NONE, SHOW_OSD, HIDE_OSD, TOGGLE_PLAY, SEEK_BACK, SEEK_FORWARD, FOCUS_UP, FOCUS_DOWN, FOCUS_LEFT, FOCUS_RIGHT, ACTIVATE, CLOSE_PANEL, EXIT, SHOW_INFO, SHOW_MENU, ADJUST_SUBTITLE }`
  - `OsdKeys.action(boolean osdVisible, Panel panel, int keyCode) -> Action`
  - `OsdKeys.back(boolean osdVisible, Panel panel) -> Action`
  - 保留 `nextVisible(boolean[], int, int) -> int` 与 `TIMEOUT_MS=5000L`。

- [ ] **Step 1: 写完整按键状态表测试**

创建 `OsdKeysTest.java`：

```java
package com.juying.medianest.ui;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class OsdKeysTest {
    @Test
    public void hiddenOsdSeeksAndTogglesWithoutWaking() {
        assertEquals(OsdKeys.Action.SEEK_BACK,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_LEFT));
        assertEquals(OsdKeys.Action.SEEK_FORWARD,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_RIGHT));
        assertEquals(OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_CENTER));
    }

    @Test
    public void hiddenOsdWakesOnVerticalMenuOrInfo() {
        assertEquals(OsdKeys.Action.SHOW_OSD,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_UP));
        assertEquals(OsdKeys.Action.SHOW_OSD,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.SHOW_MENU,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_MENU));
        assertEquals(OsdKeys.Action.SHOW_INFO,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_INFO));
    }

    @Test
    public void visibleOsdMovesFocusInsteadOfSeeking() {
        assertEquals(OsdKeys.Action.FOCUS_LEFT,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_LEFT));
        assertEquals(OsdKeys.Action.FOCUS_RIGHT,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_RIGHT));
        assertEquals(OsdKeys.Action.FOCUS_UP,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_UP));
        assertEquals(OsdKeys.Action.FOCUS_DOWN,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.ACTIVATE,
                OsdKeys.action(true, OsdKeys.Panel.NONE, OsdKeys.KEY_DPAD_CENTER));
    }

    @Test
    public void backClosesOnlyTopLayer() {
        assertEquals(OsdKeys.Action.CLOSE_PANEL,
                OsdKeys.back(true, OsdKeys.Panel.SETTINGS));
        assertEquals(OsdKeys.Action.HIDE_OSD,
                OsdKeys.back(true, OsdKeys.Panel.NONE));
        assertEquals(OsdKeys.Action.EXIT,
                OsdKeys.back(false, OsdKeys.Panel.NONE));
        assertEquals(OsdKeys.Action.EXIT,
                OsdKeys.back(true, OsdKeys.Panel.ERROR));
    }

    @Test
    public void panelsConsumeDirectionsAndOk() {
        assertEquals(OsdKeys.Action.FOCUS_DOWN,
                OsdKeys.action(true, OsdKeys.Panel.EPISODES, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.ACTIVATE,
                OsdKeys.action(true, OsdKeys.Panel.EPISODES, OsdKeys.KEY_DPAD_CENTER));
        assertEquals(OsdKeys.Action.NONE,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_DPAD_LEFT));
        assertEquals(OsdKeys.Action.CLOSE_PANEL,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_BACK));
        assertEquals(OsdKeys.Action.ADJUST_SUBTITLE,
                OsdKeys.action(true, OsdKeys.Panel.SUBTITLE_ADJUST, OsdKeys.KEY_DPAD_RIGHT));
    }

    @Test
    public void focusSkipsHiddenControls() {
        boolean[] visible = {true, false, true, false};
        assertEquals(2, OsdKeys.nextVisible(visible, 0, 1));
        assertEquals(0, OsdKeys.nextVisible(visible, 2, -1));
        assertEquals(0, OsdKeys.nextVisible(visible, -1, 1));
        assertEquals(-1, OsdKeys.nextVisible(new boolean[]{false, false}, 0, 1));
    }

    @Test
    public void timeoutRemainsFiveSeconds() {
        assertEquals(5000L, OsdKeys.TIMEOUT_MS);
    }
}
```

- [ ] **Step 2: 运行测试确认旧策略不满足规格**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OsdKeysTest
```

Expected: FAIL；旧 `action()` 在隐藏 OSD 时把确认键映射为 WAKE，且没有 Panel/Back 策略。

- [ ] **Step 3: 重写 OsdKeys 为单一纯策略**

保留现有键码常量，新增：

```java
    public static final int KEY_BACK = 4;
    public static final int KEY_MENU = 82;
    public static final int KEY_INFO = 165;

    public enum Panel {
        NONE, EPISODES, QUALITY, SUBTITLE, AUDIO, SPEED, SETTINGS,
        PLAY_INFO, SUBTITLE_ADJUST, ERROR
    }

    public enum Action {
        NONE, SHOW_OSD, HIDE_OSD, TOGGLE_PLAY, SEEK_BACK, SEEK_FORWARD,
        FOCUS_UP, FOCUS_DOWN, FOCUS_LEFT, FOCUS_RIGHT, ACTIVATE,
        CLOSE_PANEL, EXIT, SHOW_INFO, SHOW_MENU, ADJUST_SUBTITLE
    }
```

用以下方法替换旧 `action()`，并保留旧 `isOk()`、`isDirection()`、`isSeekLeft()`、`isSeekRight()`、`isPlayPause()` 作为兼容 helper：

```java
    public static Action action(boolean osdVisible, Panel panel, int keyCode) {
        Panel safePanel = panel == null ? Panel.NONE : panel;
        if (safePanel == Panel.ERROR) {
            if (keyCode == KEY_BACK) return Action.EXIT;
            if (isOk(keyCode)) return Action.ACTIVATE;
            if (keyCode == KEY_DPAD_LEFT || keyCode == KEY_DPAD_RIGHT
                    || keyCode == KEY_DPAD_UP || keyCode == KEY_DPAD_DOWN) {
                return keyCode == KEY_DPAD_LEFT || keyCode == KEY_DPAD_UP
                        ? Action.FOCUS_LEFT : Action.FOCUS_RIGHT;
            }
            return Action.NONE;
        }
        if (safePanel == Panel.PLAY_INFO) {
            if (keyCode == KEY_BACK || isOk(keyCode)) return Action.CLOSE_PANEL;
            if (keyCode == KEY_INFO) return Action.CLOSE_PANEL;
            if (isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
            return Action.NONE;
        }
        if (safePanel == Panel.SUBTITLE_ADJUST) {
            if (keyCode == KEY_BACK || isOk(keyCode)) return Action.CLOSE_PANEL;
            if (isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
            if (keyCode == KEY_DPAD_LEFT || keyCode == KEY_DPAD_UP) return Action.ADJUST_SUBTITLE;
            if (keyCode == KEY_DPAD_RIGHT || keyCode == KEY_DPAD_DOWN) return Action.ADJUST_SUBTITLE;
            return Action.NONE;
        }
        if (safePanel != Panel.NONE) {
            if (keyCode == KEY_BACK) return Action.CLOSE_PANEL;
            if (isOk(keyCode)) return Action.ACTIVATE;
            if (isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
            if (keyCode == KEY_DPAD_UP) return Action.FOCUS_UP;
            if (keyCode == KEY_DPAD_DOWN) return Action.FOCUS_DOWN;
            if (keyCode == KEY_DPAD_LEFT) return Action.FOCUS_LEFT;
            if (keyCode == KEY_DPAD_RIGHT) return Action.FOCUS_RIGHT;
            return Action.NONE;
        }
        if (!osdVisible) {
            if (isSeekLeft(keyCode)) return Action.SEEK_BACK;
            if (isSeekRight(keyCode)) return Action.SEEK_FORWARD;
            if (isOk(keyCode) || isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
            if (keyCode == KEY_DPAD_UP || keyCode == KEY_DPAD_DOWN) return Action.SHOW_OSD;
            if (keyCode == KEY_MENU) return Action.SHOW_MENU;
            if (keyCode == KEY_INFO) return Action.SHOW_INFO;
            if (keyCode == KEY_BACK) return Action.EXIT;
            return Action.NONE;
        }
        if (isOk(keyCode)) return Action.ACTIVATE;
        if (isPlayPause(keyCode)) return Action.TOGGLE_PLAY;
        if (keyCode == KEY_DPAD_UP) return Action.FOCUS_UP;
        if (keyCode == KEY_DPAD_DOWN) return Action.FOCUS_DOWN;
        if (keyCode == KEY_DPAD_LEFT) return Action.FOCUS_LEFT;
        if (keyCode == KEY_DPAD_RIGHT) return Action.FOCUS_RIGHT;
        if (keyCode == KEY_BACK) return Action.HIDE_OSD;
        if (keyCode == KEY_MENU) return Action.SHOW_MENU;
        if (keyCode == KEY_INFO) return Action.SHOW_INFO;
        return Action.NONE;
    }

    public static Action back(boolean osdVisible, Panel panel) {
        Panel safePanel = panel == null ? Panel.NONE : panel;
        if (safePanel == Panel.ERROR) return Action.EXIT;
        if (safePanel != Panel.NONE) return Action.CLOSE_PANEL;
        return osdVisible ? Action.HIDE_OSD : Action.EXIT;
    }
```

- [ ] **Step 4: 运行策略测试**

```bash
./gradlew :app:testDebugUnitTest --tests com.juying.medianest.ui.OsdKeysTest
```

Expected: PASS；策略与设计文档 7.2 一致。

- [ ] **Step 5: 提交 OSD 纯策略**

```bash
git add app/src/main/java/com/juying/medianest/ui/OsdKeys.java app/src/test/java/com/juying/medianest/ui/OsdKeysTest.java
git commit -m "test(ui): unify player OSD key policy"
```

---

### Task 14: 替换播放器为 Holo 底部 OSD 布局

**Files:**
- Create: `app/src/main/res/layout/activity_player_holo.xml`
- Create: `app/src/main/res/drawable/holo_osd_background.xml`
- Create: `app/src/main/res/drawable/holo_player_progress.xml`
- Create: `app/src/main/res/drawable/holo_player_thumb.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java:89-229,429-516,1768-1802,1882-2165,2387-2481,5694-5800`
- Modify: `app/src/main/AndroidManifest.xml:68-72`

**Interfaces:**
- Consumes: Task 13 的 `OsdKeys`；现有 Surface/字幕字段与播放器状态机。
- Produces:
  - `R.id.player_surface` 与 `R.id.player_subtitle` 直接位于未缩放根层。
  - `R.id.player_design_canvas` 内所有 OSD/面板/错误/加载层。
  - `R.id.player_play_pause`、`R.id.player_rewind`、`R.id.player_forward`。
  - `PlayerActivity.applyOsdMode()` 与 `relinkFocus()` 使用可见控件集合。

- [ ] **Step 1: 创建 OSD 背景与进度资源**

`holo_osd_background.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/holo_player_panel" />
    <stroke android:width="2px" android:color="@color/holo_divider" />
</shape>
```

`holo_player_progress.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:id="@android:id/background">
        <shape android:shape="rectangle">
            <solid android:color="@color/holo_divider" />
        </shape>
    </item>
    <item android:id="@android:id/progress">
        <clip>
            <shape android:shape="rectangle">
                <solid android:color="@color/holo_accent" />
            </shape>
        </clip>
    </item>
</layer-list>
```

`holo_player_thumb.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="@color/holo_text" />
    <stroke android:width="3px" android:color="@color/holo_accent" />
    <size android:width="24px" android:height="24px" />
</shape>
```

- [ ] **Step 2: 创建完整播放器布局**

创建 `activity_player_holo.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@color/holo_player_background">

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

    <com.juying.medianest.ui.DesignCanvasLayout
        android:id="@+id/player_design_canvas"
        android:layout_width="match_parent"
        android:layout_height="match_parent">

        <LinearLayout
            android:id="@+id/osd_header"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:layout_marginLeft="80px"
            android:layout_marginTop="64px"
            android:layout_marginRight="80px"
            android:background="?attr/holoPanelBackground"
            android:orientation="vertical"
            android:padding="24px"
            android:visibility="gone">
            <TextView
                android:id="@+id/osd_title"
                style="@style/Holo.SectionTitle"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:ellipsize="end"
                android:maxLines="1" />
            <TextView
                android:id="@+id/osd_meta"
                style="@style/Holo.Secondary"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="8px"
                android:ellipsize="end"
                android:maxLines="1" />
        </LinearLayout>

        <ImageView
            android:id="@+id/player_center_play"
            android:layout_width="96px"
            android:layout_height="96px"
            android:layout_gravity="center"
            android:src="@android:drawable/ic_media_play"
            android:visibility="gone" />

        <LinearLayout
            android:id="@+id/player_loading_indicator"
            android:layout_width="480px"
            android:layout_height="240px"
            android:layout_gravity="center"
            android:background="?attr/holoPanelBackground"
            android:gravity="center"
            android:orientation="vertical"
            android:padding="32px"
            android:visibility="gone">
            <ProgressBar
                android:layout_width="80px"
                android:layout_height="80px"
                android:indeterminate="true" />
            <TextView
                android:id="@+id/player_loading"
                style="@style/Holo.Body"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="24px"
                android:gravity="center" />
        </LinearLayout>

        <FrameLayout
            android:id="@+id/player_seek_indicator"
            android:layout_width="440px"
            android:layout_height="200px"
            android:layout_gravity="center"
            android:background="?attr/holoPanelBackground"
            android:focusable="false"
            android:visibility="gone">
            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:gravity="center"
                android:orientation="horizontal">
                <ImageView
                    android:id="@+id/player_seek_icon"
                    android:layout_width="72px"
                    android:layout_height="72px"
                    android:scaleType="centerInside" />
                <TextView
                    android:id="@+id/player_seek_text"
                    style="@style/Holo.Body"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:layout_marginLeft="24px" />
            </LinearLayout>
        </FrameLayout>

        <LinearLayout
            android:id="@+id/osd_panel"
            android:layout_width="match_parent"
            android:layout_height="280px"
            android:layout_gravity="bottom"
            android:background="@drawable/holo_osd_background"
            android:orientation="vertical"
            android:paddingLeft="80px"
            android:paddingRight="80px"
            android:paddingTop="24px"
            android:paddingBottom="24px"
            android:visibility="gone">

            <FrameLayout
                android:id="@+id/player_progress_box"
                android:layout_width="match_parent"
                android:layout_height="48px"
                android:clickable="true"
                android:focusable="true"
                android:focusableInTouchMode="true">
                <ProgressBar
                    android:id="@+id/player_progress"
                    style="?android:attr/progressBarStyleHorizontal"
                    android:layout_width="match_parent"
                    android:layout_height="24px"
                    android:layout_gravity="center_vertical"
                    android:max="1000"
                    android:progress="0"
                    android:progressDrawable="@drawable/holo_player_progress"
                    android:thumb="@drawable/holo_player_thumb" />
            </FrameLayout>

            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="56px"
                android:layout_marginTop="8px"
                android:gravity="center_vertical"
                android:orientation="horizontal">
                <TextView
                    android:id="@+id/player_time"
                    style="@style/Holo.Secondary"
                    android:layout_width="300px"
                    android:layout_height="wrap_content" />
                <TextView
                    android:id="@+id/osd_notice"
                    style="@style/Holo.Secondary"
                    android:layout_width="0px"
                    android:layout_height="wrap_content"
                    android:layout_weight="1"
                    android:ellipsize="end"
                    android:maxLines="1" />
            </LinearLayout>

            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="104px"
                android:layout_marginTop="8px"
                android:gravity="center_vertical"
                android:orientation="horizontal">
                <ImageButton
                    android:id="@+id/player_play_pause"
                    style="@style/Holo.ImageButton"
                    android:layout_width="104px"
                    android:layout_height="104px"
                    android:contentDescription="@string/play_pause"
                    android:src="@android:drawable/ic_media_play" />
                <ImageButton
                    android:id="@+id/player_rewind"
                    style="@style/Holo.ImageButton"
                    android:layout_width="104px"
                    android:layout_height="104px"
                    android:layout_marginLeft="16px"
                    android:contentDescription="@string/rewind"
                    android:src="@android:drawable/ic_media_rew" />
                <ImageButton
                    android:id="@+id/player_forward"
                    style="@style/Holo.ImageButton"
                    android:layout_width="104px"
                    android:layout_height="104px"
                    android:layout_marginLeft="16px"
                    android:contentDescription="@string/forward"
                    android:src="@android:drawable/ic_media_ff" />
                <Button
                    android:id="@+id/btn_episodes"
                    style="@style/Holo.Button"
                    android:layout_width="0px"
                    android:layout_height="104px"
                    android:layout_marginLeft="24px"
                    android:layout_weight="1"
                    android:text="@string/episodes" />
                <Button
                    android:id="@+id/btn_quality"
                    style="@style/Holo.Button"
                    android:layout_width="0px"
                    android:layout_height="104px"
                    android:layout_marginLeft="12px"
                    android:layout_weight="1"
                    android:text="@string/quality" />
                <Button
                    android:id="@+id/btn_subtitle"
                    style="@style/Holo.Button"
                    android:layout_width="0px"
                    android:layout_height="104px"
                    android:layout_marginLeft="12px"
                    android:layout_weight="1"
                    android:text="@string/subtitle" />
                <Button
                    android:id="@+id/tab_audio"
                    style="@style/Holo.Button"
                    android:layout_width="0px"
                    android:layout_height="104px"
                    android:layout_marginLeft="12px"
                    android:layout_weight="1"
                    android:text="@string/audio" />
                <Button
                    android:id="@+id/tab_speed"
                    style="@style/Holo.Button"
                    android:layout_width="0px"
                    android:layout_height="104px"
                    android:layout_marginLeft="12px"
                    android:layout_weight="1"
                    android:text="@string/speed" />
                <Button
                    android:id="@+id/btn_settings"
                    style="@style/Holo.Button"
                    android:layout_width="0px"
                    android:layout_height="104px"
                    android:layout_marginLeft="12px"
                    android:layout_weight="1"
                    android:text="@string/title_settings" />
            </LinearLayout>
        </LinearLayout>

        <LinearLayout
            android:id="@+id/osd_tab_content"
            android:layout_width="match_parent"
            android:layout_height="520px"
            android:layout_marginLeft="80px"
            android:layout_marginRight="80px"
            android:layout_marginTop="280px"
            android:background="?attr/holoPanelBackground"
            android:orientation="vertical"
            android:padding="24px"
            android:visibility="gone">
            <LinearLayout
                android:id="@+id/osd_tab_list"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:orientation="vertical" />
            <LinearLayout
                android:id="@+id/osd_sub_left"
                android:layout_width="360px"
                android:layout_height="wrap_content"
                android:orientation="vertical"
                android:visibility="gone">
                <Button
                    android:id="@+id/osd_sub_tab_select"
                    style="@style/Holo.Button"
                    android:layout_width="match_parent"
                    android:layout_height="104px"
                    android:text="@string/select_subtitle" />
                <Button
                    android:id="@+id/osd_sub_tab_adjust"
                    style="@style/Holo.Button"
                    android:layout_width="match_parent"
                    android:layout_height="104px"
                    android:layout_marginTop="12px"
                    android:text="@string/adjust_subtitle" />
            </LinearLayout>
            <TextView
                android:id="@+id/osd_ep_header"
                style="@style/Holo.Secondary"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:visibility="gone" />
            <LinearLayout
                android:id="@+id/osd_ep_grid"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:orientation="vertical"
                android:visibility="gone" />
            <LinearLayout
                android:id="@+id/osd_set_left_clip"
                android:layout_width="360px"
                android:layout_height="match_parent"
                android:orientation="vertical"
                android:visibility="gone">
                <LinearLayout
                    android:id="@+id/osd_set_left"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:orientation="vertical" />
            </LinearLayout>
            <LinearLayout
                android:id="@+id/osd_set_right_clip"
                android:layout_width="0px"
                android:layout_height="match_parent"
                android:layout_weight="1"
                android:orientation="vertical"
                android:visibility="gone">
                <LinearLayout
                    android:id="@+id/osd_set_right"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:orientation="vertical" />
            </LinearLayout>
            <Button
                android:id="@+id/osd_ep_prev"
                style="@style/Holo.Button"
                android:layout_width="120px"
                android:layout_height="96px"
                android:text="@string/previous_page"
                android:visibility="gone" />
            <Button
                android:id="@+id/osd_ep_next"
                style="@style/Holo.Button"
                android:layout_width="120px"
                android:layout_height="96px"
                android:text="@string/next_page"
                android:visibility="gone" />
        </LinearLayout>

        <LinearLayout
            android:id="@+id/play_error_view"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:background="@color/holo_player_background"
            android:gravity="center"
            android:orientation="vertical"
            android:padding="120px"
            android:visibility="gone">
            <ImageView
                android:layout_width="200px"
                android:layout_height="200px"
                android:src="@android:drawable/ic_dialog_alert" />
            <TextView
                android:id="@+id/tv_error_msg"
                style="@style/Holo.SectionTitle"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="40px"
                android:gravity="center" />
            <LinearLayout
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginTop="48px"
                android:orientation="horizontal">
                <Button
                    android:id="@+id/tv_retry"
                    style="@style/Holo.Button"
                    android:layout_width="240px"
                    android:layout_height="112px"
                    android:text="@string/retry" />
                <Button
                    android:id="@+id/tv_exit"
                    style="@style/Holo.Button"
                    android:layout_width="240px"
                    android:layout_height="112px"
                    android:layout_marginLeft="32px"
                    android:text="@string/exit" />
            </LinearLayout>
        </LinearLayout>

        <LinearLayout
            android:id="@+id/play_info_overlay"
            android:layout_width="1400px"
            android:layout_height="800px"
            android:layout_gravity="center"
            android:background="?attr/holoPanelBackground"
            android:orientation="vertical"
            android:padding="40px"
            android:visibility="gone">
            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:gravity="center_vertical"
                android:orientation="horizontal">
                <TextView
                    android:id="@+id/play_info_title"
                    style="@style/Holo.SectionTitle"
                    android:layout_width="0px"
                    android:layout_height="wrap_content"
                    android:layout_weight="1"
                    android:text="@string/play_info" />
                <Button
                    android:id="@+id/play_info_close"
                    style="@style/Holo.Button"
                    android:layout_width="200px"
                    android:layout_height="104px"
                    android:text="@string/close" />
            </LinearLayout>
            <LinearLayout
                android:id="@+id/play_info_columns"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="32px"
                android:orientation="horizontal" />
        </LinearLayout>

        <LinearLayout
            android:id="@+id/sub_adjust_overlay"
            android:layout_width="640px"
            android:layout_height="480px"
            android:layout_gravity="bottom|right"
            android:layout_marginRight="80px"
            android:layout_marginBottom="320px"
            android:background="?attr/holoPanelBackground"
            android:orientation="vertical"
            android:padding="32px"
            android:visibility="gone">
            <LinearLayout
                android:id="@+id/sub_adjust_panel"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:orientation="vertical" />
        </LinearLayout>
    </com.juying.medianest.ui.DesignCanvasLayout>
</FrameLayout>
```

- [ ] **Step 3: 在 PlayerActivity.onCreate() 最前面应用固定深色主题**

将 `onCreate()` 开头改为：

```java
    public void onCreate(Bundle savedInstanceState) {
        setTheme(HoloTheme.PLAYER_STYLE);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.activity_player_holo);
```

`setTheme()` 与 `requestWindowFeature()` 必须在 `super.onCreate()` 前；其余 intent、config、sessionKeeper、buildPlan、字幕恢复代码保持原顺序。

- [ ] **Step 4: 更新 UI 字段与控件绑定**

将 `centerPlay` 改为 `ImageView`，`loadingSpinner` 字段删除，`progressKnob`、`tabPill`、`TAB_BASE_LEFT`、`TAB_ROW_TOP_COLLAPSED`、`TAB_ROW_TOP_EXPANDED` 删除。`showLoading()`/`hideLoading()` 删除 `loadingSpinner` 的可见性与 `RotateAnimation` 分支，新 XML 中的平台 `ProgressBar` 自行执行 indeterminate 动画。

`bindPlayerChrome()` 中：

```java
        centerPlay = (ImageView) findViewById(R.id.player_center_play);
        playerProgress = (ProgressBar) findViewById(R.id.player_progress);
        progressBox = findViewById(R.id.player_progress_box);
        loadingIndicator = findViewById(R.id.player_loading_indicator);
        seekIndicator = findViewById(R.id.player_seek_indicator);
        seekIcon = (ImageView) findViewById(R.id.player_seek_icon);
        seekText = (TextView) findViewById(R.id.player_seek_text);
```

删除 `official_icons.ttf` 加载与 `centerPlay.setText()`；播放/暂停图标在 `togglePlay()` 中切换 `android.R.drawable.ic_media_play`/`ic_media_pause`。

- [ ] **Step 5: 绑定新播放控制并调整可见性**

在 `bindPlayerChrome()` 加入：

```java
        bindControl(R.id.player_play_pause, new View.OnClickListener() {
            @Override
            public void onClick(View v) { togglePlay(); }
        });
        bindControl(R.id.player_rewind, new View.OnClickListener() {
            @Override
            public void onClick(View v) { seekBy(-10, true, -10); }
        });
        bindControl(R.id.player_forward, new View.OnClickListener() {
            @Override
            public void onClick(View v) { seekBy(10, true, 10); }
        });
```

`osdFocusOrder` 顺序改为：`player_play_pause`、`player_rewind`、`player_forward`、`progressBox`、`btn_episodes`、`btn_quality`、`btn_subtitle`、`tab_audio`、`tab_speed`、`btn_settings`。`relinkFocus()` 只收集 `isShown() && isFocusable() && isEnabled()` 的控件。

`applyOsdMode()` 中直播隐藏进度、时间、选集、字幕、音频、倍速、设置与快退/快进，保留播放/暂停与画质/线路；点播显示全部可用控件。

- [ ] **Step 6: 删除旧标签胶囊与 Tab 行上移动画**

删除 `refreshTabPill()`、`positionTabPill()`、`setTabRowTop()`、`tabPill` 字段及所有调用；`expandTab()`/`collapseTabs()` 只切换 `osd_tab_content` 可见性与内容，不再移动控制条。

- [ ] **Step 7: OSD 显示包含紧凑标题栏**

`showOsd()` 在 `osdPanel.setVisibility(VISIBLE)` 后设置 `osd_header` 可见；`collapseOsd()` 同时隐藏 `osd_header`。标题与规格只占左上角小面板，不恢复旧大型信息区。

- [ ] **Step 8: 补充播放器文案**

在 `strings.xml` 加入：

```xml
    <string name="play_pause">播放或暂停</string>
    <string name="rewind">快退</string>
    <string name="forward">快进</string>
    <string name="episodes">选集</string>
    <string name="quality">画质</string>
    <string name="subtitle">字幕</string>
    <string name="audio">音轨</string>
    <string name="speed">倍速</string>
    <string name="select_subtitle">选择字幕</string>
    <string name="adjust_subtitle">调整字幕</string>
    <string name="previous_page">上一页</string>
    <string name="next_page">下一页</string>
    <string name="retry">重试</string>
    <string name="exit">退出</string>
    <string name="play_info">播放信息</string>
```

- [ ] **Step 9: 验证 Surface 顺序与播放器构建**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Expected: 构建 PASS；起播后 Surface 正常，OSD 为底部 280px Holo 控制条，字幕不被缩放。

- [ ] **Step 10: 提交播放器底部 OSD 布局**

```bash
git add app/src/main/res/layout/activity_player_holo.xml app/src/main/res/drawable/holo_osd_background.xml app/src/main/res/drawable/holo_player_progress.xml app/src/main/res/drawable/holo_player_thumb.xml app/src/main/java/com/juying/medianest/ui/PlayerActivity.java app/src/main/res/values/strings.xml app/src/main/AndroidManifest.xml
git commit -m "feat(player): replace OSD with Holo bottom control bar"
```

---

### Task 15: 迁移播放器按键、面板与错误呈现到新 OSD

**Files:**
- Create: `app/src/main/res/layout/player_menu_row.xml`
- Modify: `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java:1051-1228,2140-3250,2837-3019,3066-3290,3948-4300,4305-5290,5439-5553,5595-6311,6540-7931`
- Modify: `app/src/main/java/com/juying/medianest/ui/OsdKeys.java`
- Modify: `app/src/test/java/com/juying/medianest/ui/OsdKeysTest.java`

**Interfaces:**
- Consumes: `OsdKeys.action()`、`OsdKeys.back()`、现有播放控制方法。
- Produces:
  - `PlayerActivity.currentPanel() -> OsdKeys.Panel`
  - `PlayerActivity.executeOsdAction(OsdKeys.Action, int) -> boolean`
  - `PlayerActivity.closeTopPanel() -> void`
  - `player_menu_row.xml` 统一菜单行。

- [ ] **Step 1: 创建 Holo 播放器菜单行**

创建 `player_menu_row.xml`：

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="96px"
    android:background="?attr/holoRowBackground"
    android:clickable="true"
    android:focusable="true"
    android:focusableInTouchMode="true"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:paddingLeft="24px"
    android:paddingRight="24px">
    <CheckedTextView
        android:id="@+id/player_row_check"
        android:layout_width="48px"
        android:layout_height="48px"
        android:checkMark="?android:attr/listChoiceIndicatorMultiple"
        android:focusable="false" />
    <TextView
        android:id="@+id/player_row_label"
        style="@style/Holo.Body"
        android:layout_width="0px"
        android:layout_height="wrap_content"
        android:layout_marginLeft="20px"
        android:layout_weight="1"
        android:ellipsize="end"
        android:maxLines="1" />
    <TextView
        android:id="@+id/player_row_detail"
        style="@style/Holo.Secondary"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:layout_marginLeft="24px" />
</LinearLayout>
```

- [ ] **Step 2: 用 CheckedTextView 替换旧 CheckView**

将 `createTabRow()` 改为inflate `player_menu_row.xml`，设置 label/detail/checked/enabled；删除内部 `CheckView` 类。焦点只改变 selector，不再改变 padding、字号、行高或勾选大小；选中勾选与焦点描边独立。

- [ ] **Step 3: 替换所有旧 roundRect/pill/胶囊构建**

删除 `roundRect()`、`pill()`、`officialIconTypeface()`、`iconfont.ttf` 加载及旧白色胶囊逻辑。

- `showTrailerDialog()`、片头片尾时长弹窗：按钮使用 `@style/Holo.Button`，面板使用 `@drawable/holo_panel_background`。
- `showPlayInfo()`/`buildPlayInfoRows()`：信息行使用 `@drawable/holo_row_selector`，关闭按钮使用 Holo Button。
- 字幕选择、字幕偏移/大小/位置、音轨、画质、倍速、线路：使用 `player_menu_row.xml` 或 Holo Button。
- 播放结束弹窗：重播/下一集/退出按钮使用 Holo Button，背景使用 `holo_panel_background`。
- 错误页：使用新 XML 中 `play_error_view`，不再创建 `official_net_error` 大图。

删除进度 ticker 中 `progressKnob == null` 的整段守卫与 `progressKnob.setLayoutParams()` 更新；新布局由 `ProgressBar` 的 platform thumb 显示进度。

- [ ] **Step 4: 集中面板状态**

加入：

```java
    private OsdKeys.Panel currentPanel() {
        if (isErrorPanelShowing()) return OsdKeys.Panel.ERROR;
        if (playInfoShown) return OsdKeys.Panel.PLAY_INFO;
        if (subAdjustShown) return OsdKeys.Panel.SUBTITLE_ADJUST;
        if (expandedTabId == R.id.btn_episodes) return OsdKeys.Panel.EPISODES;
        if (expandedTabId == R.id.btn_quality) return OsdKeys.Panel.QUALITY;
        if (expandedTabId == R.id.btn_subtitle) return OsdKeys.Panel.SUBTITLE;
        if (expandedTabId == R.id.tab_audio) return OsdKeys.Panel.AUDIO;
        if (expandedTabId == R.id.tab_speed) return OsdKeys.Panel.SPEED;
        if (expandedTabId == R.id.btn_settings) return OsdKeys.Panel.SETTINGS;
        return OsdKeys.Panel.NONE;
    }

    private void closeTopPanel() {
        if (isErrorPanelShowing()) {
            exitPlayer();
        } else if (playInfoShown) {
            playerPrefs.edit().putBoolean("info_overlay", false).commit();
            hidePlayInfo();
        } else if (subAdjustShown) {
            closeSubAdjust();
        } else if (expandedTabId != 0) {
            collapseTabs();
        }
    }
```

- [ ] **Step 5: 重写 dispatchKeyEvent 为策略执行器**

保留 `KeyEvent` down/repeat 判断、错误面板焦点与长按 seek 字段；将分散的 OSD 判断替换为：

```java
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        boolean repeat = event.getRepeatCount() > 0;
        OsdKeys.Panel panel = currentPanel();

        if (code == KeyEvent.KEYCODE_BACK) {
            if (down && !repeat) {
                executeOsdAction(OsdKeys.back(osdVisible, panel), code);
            }
            return true;
        }
        if (!down) {
            if ((code == OsdKeys.KEY_DPAD_LEFT || code == OsdKeys.KEY_DPAD_RIGHT)
                    && seekHeld) {
                ui.removeCallbacks(seekHoldStop);
                ui.postDelayed(seekHoldStop, 200L);
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        OsdKeys.Action action = OsdKeys.action(osdVisible, panel, code);
        if (action == OsdKeys.Action.SEEK_BACK || action == OsdKeys.Action.SEEK_FORWARD) {
            int direction = action == OsdKeys.Action.SEEK_FORWARD ? 1 : -1;
            long now = SystemClock.elapsedRealtime();
            if (!seekHeld || seekDirection != direction || now - lastSeekDownAt > 800L) {
                seekHoldSeconds = 10;
            } else {
                seekHoldSeconds += 10;
            }
            seekHeld = true;
            seekDirection = direction;
            lastSeekDownAt = now;
            ui.removeCallbacks(seekHoldStop);
            seekBy(direction * 10, false, direction * seekHoldSeconds);
            resetOsdAutoHide();
            return true;
        }
        if (repeat && action != OsdKeys.Action.ADJUST_SUBTITLE) {
            return true;
        }
        return executeOsdAction(action, code) || super.dispatchKeyEvent(event);
    }
```

- [ ] **Step 6: 实现动作执行**

加入：

```java
    private boolean executeOsdAction(OsdKeys.Action action, int keyCode) {
        if (action == OsdKeys.Action.NONE) {
            return currentPanel() != OsdKeys.Panel.NONE;
        }
        if (action == OsdKeys.Action.EXIT) {
            exitPlayer();
        } else if (action == OsdKeys.Action.SHOW_OSD) {
            showOsd();
        } else if (action == OsdKeys.Action.HIDE_OSD) {
            collapseOsd();
        } else if (action == OsdKeys.Action.TOGGLE_PLAY) {
            togglePlay();
            resetOsdAutoHide();
        } else if (action == OsdKeys.Action.ACTIVATE) {
            View focused = getCurrentFocus();
            if (!osdVisible || focused == null || focused == progressBox || focused == surface) {
                togglePlay();
            } else if (focused.isShown() && focused.isEnabled()) {
                focused.performClick();
            }
            resetOsdAutoHide();
        } else if (action == OsdKeys.Action.CLOSE_PANEL) {
            closeTopPanel();
            resetOsdAutoHide();
        } else if (action == OsdKeys.Action.SHOW_INFO) {
            if (playInfoShown) {
                closeTopPanel();
            } else {
                showPlayInfo();
            }
        } else if (action == OsdKeys.Action.SHOW_MENU) {
            showOsd();
            showOptions();
        } else if (action == OsdKeys.Action.FOCUS_UP) {
            if (currentPanel() == OsdKeys.Panel.ERROR) {
                moveErrorFocus(-1);
            } else {
                focusUpInOsd();
            }
            resetOsdAutoHide();
        } else if (action == OsdKeys.Action.FOCUS_DOWN) {
            if (currentPanel() == OsdKeys.Panel.ERROR) {
                moveErrorFocus(1);
            } else {
                focusDownInOsd();
            }
            resetOsdAutoHide();
        } else if (action == OsdKeys.Action.FOCUS_LEFT) {
            moveHorizontalFocus(-1);
            resetOsdAutoHide();
        } else if (action == OsdKeys.Action.FOCUS_RIGHT) {
            moveHorizontalFocus(1);
            resetOsdAutoHide();
        } else if (action == OsdKeys.Action.ADJUST_SUBTITLE) {
            int direction = keyCode == OsdKeys.KEY_DPAD_LEFT || keyCode == OsdKeys.KEY_DPAD_UP ? -1 : 1;
            stepSubAdjust(direction);
        }
        return true;
    }

    private void moveErrorFocus(int direction) {
        View target = getCurrentFocus() == btnErrorRetry ? btnErrorExit : btnErrorRetry;
        if (target != null && target.isShown() && target.isEnabled()) {
            target.requestFocus();
        }
    }

    private void moveHorizontalFocus(int direction) {
        OsdKeys.Panel panel = currentPanel();
        if (panel == OsdKeys.Panel.ERROR) {
            moveErrorFocus(direction);
            return;
        }
        if (panel == OsdKeys.Panel.PLAY_INFO || panel == OsdKeys.Panel.SUBTITLE_ADJUST) {
            return;
        }
        View focused = getCurrentFocus();
        if (isTabView(focused)) {
            moveTabFocus(direction);
            return;
        }
        if (isEpisodeArrow(focused)) {
            if (direction > 0 && focused == osdEpPrev && !tabListItems.isEmpty()) {
                tabListItems.get(0).requestFocus();
            } else if (direction < 0 && focused == osdEpNext && !tabListItems.isEmpty()) {
                tabListItems.get(tabListItems.size() - 1).requestFocus();
            }
            return;
        }
        if (tabListItems.contains(focused)) {
            if (expandedTabId == R.id.btn_episodes) {
                moveGridFocus(direction);
            } else if (!setLeftItems.isEmpty()) {
                moveSettingsPaneFocus(direction > 0);
            } else if (expandedTabId == R.id.btn_subtitle && direction < 0) {
                TextView tile = subMenu == 1 ? osdSubAdjustTab : osdSubSelectTab;
                if (tile != null) {
                    tile.requestFocus();
                }
            }
            return;
        }
        if (focused == osdSubSelectTab || focused == osdSubAdjustTab) {
            if (direction > 0 && !tabListItems.isEmpty()) {
                focusRow(0);
            } else if (direction < 0) {
                findViewById(R.id.btn_subtitle).requestFocus();
            }
            return;
        }
        moveVisibleOsdFocus(direction);
    }

    private void moveVisibleOsdFocus(int direction) {
        List<View> visible = new ArrayList<View>();
        for (View view : osdFocusOrder) {
            if (view != null && view.isShown() && view.isFocusable() && view.isEnabled()) {
                visible.add(view);
            }
        }
        if (visible.isEmpty()) {
            return;
        }
        View current = getCurrentFocus();
        int at = visible.indexOf(current);
        if (at < 0) {
            visible.get(direction > 0 ? 0 : visible.size() - 1).requestFocus();
            return;
        }
        int next = Math.max(0, Math.min(visible.size() - 1, at + direction));
        visible.get(next).requestFocus();
    }
```

面板内的左右焦点仍由现有 `moveTabFocus()`、`moveGridFocus()`、`moveSettingsPaneFocus()` 处理；`executeOsdAction()` 在 `currentPanel()!=NONE` 时先调用这些方法，再返回，避免左右 seek。

- [ ] **Step 7: 保持长按 seek 与防抖内核逻辑不变**

保留 `seekBy()`、`pendingSeekPositionMs`、`applyPendingSeek`、`SEEK_APPLY_DEBOUNCE_MS`、`AuthProxy.warmSeek()`、字幕 grace 与 playlist window 逻辑；只改变调用入口为隐藏 OSD 的 `SEEK_BACK/SEEK_FORWARD`。长按累计显示，松开 200ms 后执行现有防抖，不在 UI 层直接操作内核。

- [ ] **Step 8: 确保自动隐藏不改变播放状态**

`resetOsdAutoHide()` 只在 `osdVisible && currentPanel()==NONE` 时 post 5 秒任务；`collapseOsd()` 不调用 `player.pause()`、不改变 `userPaused`、不释放 Surface。菜单/字幕调整/播放信息打开期间暂停自动隐藏计时。

- [ ] **Step 9: 补充 OSD 策略集成测试**

在 `OsdKeysTest` 加入：

```java
    @Test
    public void mediaKeysAlwaysToggleWithoutSeeking() {
        assertEquals(OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.action(false, OsdKeys.Panel.NONE, OsdKeys.KEY_MEDIA_PLAY_PAUSE));
        assertEquals(OsdKeys.Action.TOGGLE_PLAY,
                OsdKeys.action(true, OsdKeys.Panel.SETTINGS, OsdKeys.KEY_MEDIA_PLAY_PAUSE));
    }

    @Test
    public void infoPanelCannotLeakDirectionToOsd() {
        assertEquals(OsdKeys.Action.NONE,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_DPAD_DOWN));
        assertEquals(OsdKeys.Action.CLOSE_PANEL,
                OsdKeys.action(true, OsdKeys.Panel.PLAY_INFO, OsdKeys.KEY_INFO));
    }
```

- [ ] **Step 10: 运行 JVM 测试并真机走查 OSD**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Expected: 隐藏 OSD 左右 seek、确认播放/暂停；显示 OSD 左右只移动焦点；选集/字幕/音轨/倍速/设置逐层返回；5 秒自动隐藏不暂停；直播不显示无效 seek。

- [ ] **Step 11: 提交播放器交互与面板迁移**

```bash
git add app/src/main/res/layout/player_menu_row.xml app/src/main/java/com/juying/medianest/ui/PlayerActivity.java app/src/main/java/com/juying/medianest/ui/OsdKeys.java app/src/test/java/com/juying/medianest/ui/OsdKeysTest.java
git commit -m "feat(player): migrate OSD panels and key handling to Holo"
```

---

### Task 16: 彻底删除旧控件、旧资源与旧渲染代码

**Files:**
- Delete: `app/src/main/java/com/juying/medianest/ui/FocusEffects.java`
- Delete: `app/src/main/res/drawable/circle_btn.xml`
- Delete: `app/src/main/res/drawable/circle_btn_focused.xml`
- Delete: `app/src/main/res/drawable/circle_btn_selector.xml`
- Delete: `app/src/main/res/drawable/filter_btn_selector.xml`
- Delete: `app/src/main/res/drawable/focus_frame.xml`
- Delete: `app/src/main/res/drawable/focused_bg.xml`
- Delete: `app/src/main/res/drawable/nav_item_selector.xml`
- Delete: `app/src/main/res/drawable/normal_bg.xml`
- Delete: `app/src/main/res/drawable/osd_tab_pill_bg.xml`
- Delete: `app/src/main/res/drawable/play_info_bg.xml`
- Delete: `app/src/main/res/drawable/play_info_close_bg.xml`
- Delete: `app/src/main/res/drawable/player_control_focus.xml`
- Delete: `app/src/main/res/drawable/player_controls_bg.xml`
- Delete: `app/src/main/res/drawable/player_progress.xml`
- Delete: `app/src/main/res/drawable/player_progress_knob.xml`
- Delete: `app/src/main/res/drawable/player_seek_indicator_bg.xml`
- Delete: `app/src/main/res/drawable/poster_card_selector.xml`
- Delete: `app/src/main/res/drawable/poster_focused.xml`
- Delete: `app/src/main/res/drawable/poster_normal.xml`
- Delete: `app/src/main/res/drawable/primary_btn.xml`
- Delete: `app/src/main/res/drawable/primary_btn_focused.xml`
- Delete: `app/src/main/res/drawable/primary_btn_selector.xml`
- Delete: `app/src/main/res/drawable/progress_fill.xml`
- Delete: `app/src/main/res/drawable/rating_badge.xml`
- Delete: `app/src/main/res/color/play_info_close_text.xml`
- Delete: `app/src/main/res/layout/nav_item.xml`
- Delete: `app/src/main/assets/official_icons.ttf`
- Delete: `app/src/main/assets/iconfont.ttf`
- Delete: `app/src/main/assets/noto_fz.ttf`
- Delete: `app/src/main/res/drawable-nodpi/official_account_bg.png`
- Delete: `app/src/main/res/drawable-nodpi/official_live_placeholder.png`
- Delete: `app/src/main/res/drawable-nodpi/official_net_error.png`
- Delete: `app/src/main/res/drawable-nodpi/official_search_empty.png`
- Delete: `app/src/main/res/drawable-nodpi/official_splash_bg.jpg`
- Delete: `app/src/main/res/drawable-nodpi/official_splash_logo.png`
- Delete: `app/src/main/res/drawable-nodpi/official_type_all.png`
- Delete: `app/src/main/res/drawable-nodpi/official_type_favorite.png`
- Delete: `app/src/main/res/drawable-nodpi/official_type_live.png`
- Delete: `app/src/main/res/drawable-nodpi/official_type_movie.png`
- Delete: `app/src/main/res/drawable-nodpi/official_type_other.png`
- Delete: `app/src/main/res/drawable-nodpi/official_type_tv.png`
- Delete: `app/src/main/res/drawable-nodpi/official_video_placeholder.png`
- Delete: `app/src/main/res/drawable-nodpi/empty_sub.png`
- Delete: `app/src/main/res/drawable-nodpi/player_loading_spinner.png`
- Delete: `app/src/main/res/drawable/ic_back.png`
- Delete: `app/src/main/res/drawable/ic_favorite.png`
- Delete: `app/src/main/res/drawable/ic_favorite_filled.png`
- Delete: `app/src/main/res/drawable/ic_folder.png`
- Delete: `app/src/main/res/drawable/ic_grid.png`
- Delete: `app/src/main/res/drawable/ic_home.png`
- Delete: `app/src/main/res/drawable/ic_library.png`
- Delete: `app/src/main/res/drawable/ic_live.png`
- Delete: `app/src/main/res/drawable/ic_more.png`
- Delete: `app/src/main/res/drawable/ic_movie.png`
- Delete: `app/src/main/res/drawable/ic_play.png`
- Delete: `app/src/main/res/drawable/ic_search.png`
- Delete: `app/src/main/res/drawable/ic_settings.png`
- Delete: `app/src/main/res/drawable/ic_tv.png`
- Delete: `app/src/main/res/drawable/ic_user.png`
- Delete: `app/src/main/res/drawable/ic_view_grid.png`
- Delete: `app/src/main/res/drawable/ic_view_monitor.png`
- Delete: `app/src/main/res/drawable/ic_watched.png`
- Delete: `app/src/main/res/drawable/ic_watched_filled.png`
- Delete: `app/src/main/res/drawable/ic_seek_forward.png`
- Delete: `app/src/main/res/drawable/ic_seek_rewind.png`
- Delete: `app/src/main/res/drawable/ic_subtitle.png`
- Modify: `app/src/main/res/values/colors.xml`
- Modify: `app/src/main/res/values/dimens.xml`
- Modify: `app/src/main/res/values/styles.xml`

**Interfaces:**
- Consumes: 前 15 个 Task 完成后不再引用旧名称的代码与资源。
- Produces: 单一 Holo 资源命名空间；保留 `UiScale`、`DesignCanvasLayout`、`ImageLoader`、`TvKeys`、`CircleClipImageView`、`RoundedClipLayout`。

- [ ] **Step 1: 搜索旧资源引用并修复剩余调用**

```bash
git grep -n -E 'circle_btn|filter_btn_selector|focus_frame|focused_bg|nav_item_selector|normal_bg|osd_tab_pill|play_info_bg|play_info_close_bg|player_control_focus|player_controls_bg|player_progress_knob|player_seek_indicator_bg|poster_card_selector|poster_focused|poster_normal|primary_btn|progress_fill|rating_badge|FocusEffects|official_icons|iconfont|noto_fz' -- app/src/main || true
```

Expected: 修复所有 Java/XML 引用后再删除；不得用“保留旧资源但不引用”绕过清理。

- [ ] **Step 2: 删除旧控件 drawable 与 color**

```bash
git rm app/src/main/res/drawable/circle_btn.xml app/src/main/res/drawable/circle_btn_focused.xml app/src/main/res/drawable/circle_btn_selector.xml app/src/main/res/drawable/filter_btn_selector.xml app/src/main/res/drawable/focus_frame.xml app/src/main/res/drawable/focused_bg.xml app/src/main/res/drawable/nav_item_selector.xml app/src/main/res/drawable/normal_bg.xml app/src/main/res/drawable/osd_tab_pill_bg.xml app/src/main/res/drawable/play_info_bg.xml app/src/main/res/drawable/play_info_close_bg.xml app/src/main/res/drawable/player_control_focus.xml app/src/main/res/drawable/player_controls_bg.xml app/src/main/res/drawable/player_progress.xml app/src/main/res/drawable/player_progress_knob.xml app/src/main/res/drawable/player_seek_indicator_bg.xml app/src/main/res/drawable/poster_card_selector.xml app/src/main/res/drawable/poster_focused.xml app/src/main/res/drawable/poster_normal.xml app/src/main/res/drawable/primary_btn.xml app/src/main/res/drawable/primary_btn_focused.xml app/src/main/res/drawable/primary_btn_selector.xml app/src/main/res/drawable/progress_fill.xml app/src/main/res/drawable/rating_badge.xml app/src/main/res/color/play_info_close_text.xml
```

- [ ] **Step 3: 删除旧导航、字体与焦点动画代码**

```bash
git rm app/src/main/res/layout/nav_item.xml app/src/main/java/com/juying/medianest/ui/FocusEffects.java app/src/main/assets/official_icons.ttf app/src/main/assets/iconfont.ttf app/src/main/assets/noto_fz.ttf
```

- [ ] **Step 4: 清理旧语义颜色与尺寸**

`colors.xml` 删除 `web_*`、`player_brand`、`player_focus_ring`、`player_overlay`、`player_text_2`、`player_divider`、`osd_*` 与 `bg/surface/surface_focus/text/text_muted/accent/focus/divider` 旧别名；只保留 `holo_*`、`danger` 和仍在使用的启动器颜色。

`dimens.xml` 删除 `nav_width`、`nav_item_height`、`topbar_h`、`circle_btn`；将卡片与播放器尺寸统一为 1920 设计像素，播放器控制高度使用 `104px`、底部 OSD 使用 `280px`、内容间距使用 `24px/32px/80px`。

`styles.xml` 删除 `PlayerControl`、`TvButton`、`TvBigText`、`TvSmallText` 旧别名；只保留 `AppTheme.HoloDark`、`AppTheme.HoloLight`、`PlayerTheme`、`Holo.*`。

- [ ] **Step 5: 删除已无引用的旧官方装饰图与自定义图标**

先执行引用搜索：

```bash
git grep -n -E 'official_(account_bg|splash_bg|splash_logo|type_|live_placeholder|net_error|search_empty|video_placeholder)|ic_(back|favorite|favorite_filled|folder|grid|home|library|live|more|movie|play|search|settings|tv|user|view_grid|view_monitor|watched|watched_filled|seek_forward|seek_rewind|subtitle)|empty_sub|player_loading_spinner' -- app/src/main || true
```

确认无引用后删除以下精确路径；`ic_launcher*`、`ic_logo.xml`、`ic_small_logo.xml`、`ic_about_medianest.png`、`ic_qr_logo.png`、`default_img_person.png`、`people_placeholder.png`、`big_video_placeholder.png` 保留。

```bash
git rm app/src/main/res/drawable-nodpi/official_account_bg.png app/src/main/res/drawable-nodpi/official_live_placeholder.png app/src/main/res/drawable-nodpi/official_net_error.png app/src/main/res/drawable-nodpi/official_search_empty.png app/src/main/res/drawable-nodpi/official_splash_bg.jpg app/src/main/res/drawable-nodpi/official_splash_logo.png app/src/main/res/drawable-nodpi/official_type_all.png app/src/main/res/drawable-nodpi/official_type_favorite.png app/src/main/res/drawable-nodpi/official_type_live.png app/src/main/res/drawable-nodpi/official_type_movie.png app/src/main/res/drawable-nodpi/official_type_other.png app/src/main/res/drawable-nodpi/official_type_tv.png app/src/main/res/drawable-nodpi/official_video_placeholder.png app/src/main/res/drawable-nodpi/empty_sub.png app/src/main/res/drawable-nodpi/player_loading_spinner.png app/src/main/res/drawable/ic_back.png app/src/main/res/drawable/ic_favorite.png app/src/main/res/drawable/ic_favorite_filled.png app/src/main/res/drawable/ic_folder.png app/src/main/res/drawable/ic_grid.png app/src/main/res/drawable/ic_home.png app/src/main/res/drawable/ic_library.png app/src/main/res/drawable/ic_live.png app/src/main/res/drawable/ic_more.png app/src/main/res/drawable/ic_movie.png app/src/main/res/drawable/ic_play.png app/src/main/res/drawable/ic_search.png app/src/main/res/drawable/ic_settings.png app/src/main/res/drawable/ic_tv.png app/src/main/res/drawable/ic_user.png app/src/main/res/drawable/ic_view_grid.png app/src/main/res/drawable/ic_view_monitor.png app/src/main/res/drawable/ic_watched.png app/src/main/res/drawable/ic_watched_filled.png app/src/main/res/drawable/ic_seek_forward.png app/src/main/res/drawable/ic_seek_rewind.png app/src/main/res/drawable/ic_subtitle.png
```

- [ ] **Step 6: 验证旧控件引用归零且资源可编译**

```bash
./gradlew clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
git grep -n -E 'circle_btn|filter_btn_selector|focus_frame|focused_bg|nav_item_selector|normal_bg|osd_tab_pill|play_info_bg|play_info_close_bg|player_control_focus|player_controls_bg|player_progress_knob|player_seek_indicator_bg|poster_card_selector|poster_focused|poster_normal|primary_btn|progress_fill|rating_badge|FocusEffects|official_icons|iconfont|noto_fz' -- app/src/main || true
```

Expected: clean/test/lint/assemble PASS；旧名称搜索无输出。

- [ ] **Step 7: 提交旧控件清理**

```bash
git add app/src/main/res/values/colors.xml app/src/main/res/values/dimens.xml app/src/main/res/values/styles.xml
git commit -m "refactor(ui): remove legacy controls and rendering assets"
```

---

### Task 17: 全量静态、JVM、依赖与敏感信息验证

**Files:**
- Modify: `app/src/test/java/com/juying/medianest/ui/SdkBaselineTest.java`
- Test: `app/src/test/java/com/juying/medianest/ui/ThemeChoiceTest.java`
- Test: `app/src/test/java/com/juying/medianest/ui/CanvasMetricsTest.java`
- Test: `app/src/test/java/com/juying/medianest/ui/GridNavigationTest.java`
- Test: `app/src/test/java/com/juying/medianest/ui/OsdKeysTest.java`
- Test: `app/build.gradle`
- Test: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: 全部已完成 UI 任务。
- Produces: 可复现的 clean/test/lint/assemble 证据；非视觉目录零 diff；无 AndroidX/Material 与旧 UI 引用。

- [ ] **Step 1: 扩展 SDK 守卫到 SDK 版本与依赖图**

在 `SdkBaselineTest` 中加入：

```java
    @Test
    public void playerAndNativeCompatibilityDependenciesStayPinned() throws Exception {
        String build = read(root.resolve("app/build.gradle"));
        assertTrue(build.contains("ndkVersion '16.1.4479499'"));
        assertTrue(build.contains("com.google.android.exoplayer:exoplayer-core:2.19.1"));
        assertTrue(build.contains("com.google.android.exoplayer:exoplayer-hls:2.19.1"));
        assertTrue(build.contains("org.conscrypt:conscrypt-android:2.5.3"));
        assertTrue(build.contains("force 'com.google.guava:guava:31.1-android'"));
    }
```

`root` 提取为测试类字段，两个测试共用；网络栈不在本 UI 计划内。

- [ ] **Step 2: 运行 clean、全部 JVM 测试、lint 与 assemble**

```bash
./gradlew clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Expected: 全部 PASS；lint 即使报告历史警告也不得新增 Holo 资源错误、API 16 兼容错误或 Manifest 错误。

- [ ] **Step 3: 核对 APK SDK 信息**

```bash
AAPT2="$(ls "$ANDROID_HOME"/build-tools/*/aapt2 | sort -V | tail -1)"
"$AAPT2" dump badging app/build/outputs/apk/debug/app-debug.apk
```

Expected: `sdkVersion:'16'`、`targetSdkVersion:'27'`；`compileSdk` 由 `app/build.gradle` 的 `compileSdk 36` 证明。

- [ ] **Step 4: 检查依赖图没有新增 AndroidX UI/Material**

```bash
./gradlew :app:dependencies --configuration debugRuntimeClasspath
```

Expected: 允许 ExoPlayer 2.19.1 已有的 `androidx.core`、`androidx.annotation` 等传递依赖；不得出现 `androidx.appcompat`、`androidx.recyclerview`、`androidx.leanback` 或 `com.google.android.material:*`。

- [ ] **Step 5: 检查非视觉层零修改**

若 Provider HTTP 计划已先执行，先把该计划最终提交记录为 UI 基线；否则使用当前 HEAD：

```bash
UI_BASELINE="${UI_BASELINE:-$(git rev-parse HEAD)}"
git diff --exit-code "$UI_BASELINE" -- app/src/main/java/com/juying/medianest/player app/src/main/java/com/juying/medianest/domain app/src/main/java/com/juying/medianest/core app/src/main/jni app/src/main/jniLibs
```

Expected: 退出码 0；`data/` 与 `app/build.gradle` 允许存在 Provider HTTP 计划的已基线化改动，不得借 UI 任务新增网络、Provider、字幕、会话或原生逻辑。

- [ ] **Step 6: 检查旧 UI 与新依赖禁用项**

```bash
git grep -n -E 'androidx\.|com\.google\.android\.material|AppCompat|Theme\.Material|OfficialHomeRenderer|FocusEffects|circle_btn|poster_card_selector|osd_tab_pill' -- app/src app/build.gradle || true
```

Expected: 无输出。

- [ ] **Step 7: 检查 diff 格式与敏感信息**

```bash
git diff f0e53ee --check
git diff f0e53ee -- app/src/main | grep -E '([0-9]{1,3}\.){3}[0-9]{1,3}|BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY|api[_-]?key[" ]*[:=][" ]*[^" ]+|token[" ]*[:=][" ]*[^" ]+' || true
```

Expected: 第一条无输出；第二条无内部 IP、私钥、真实 token/apiKey。人工检查全部 diff、截图、日志与构建参数，确认没有账号密码、完整媒体 URL 或服务器会话快照。

- [ ] **Step 8: 提交验证守卫**

```bash
git add app/src/test/java/com/juying/medianest/ui/SdkBaselineTest.java
git commit -m "test(ui): add full Holo migration guards"
```

---

### Task 18: Jellyfin/fnOS 真机、遥控器与播放会话回归

**Files:**
- Test: `app/src/main/AndroidManifest.xml`
- Test: `app/src/main/res/layout/activity_main_holo.xml`
- Test: `app/src/main/res/layout/activity_player_holo.xml`
- Test: `app/src/main/java/com/juying/medianest/ui/MainActivity.java`
- Test: `app/src/main/java/com/juying/medianest/ui/DetailActivity.java`
- Test: `app/src/main/java/com/juying/medianest/ui/PlayerActivity.java`

**Interfaces:**
- Consumes: 已安装 APK、真实 DPAD 遥控器、同一 Jellyfin/fnOS 测试账号、运行时服务器配置。
- Produces: 双 Provider 页面/播放矩阵、焦点截图、会话清理与负载记录；不在仓库写入凭据。

- [ ] **Step 1: 确认设备与测试参数就绪**

```bash
adb devices -l
adb shell getprop ro.build.version.sdk
adb shell getprop ro.sf.lcd_density
adb shell dumpsys display
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Expected: 设备在线；记录实际 SDK、分辨率、密度。服务器地址与账号只通过设备 UI 或本地私有脚本输入，不写入命令历史文件或仓库。

- [ ] **Step 2: 验证双主题与原生 ActionBar**

分别进入设置切换 Dark/Light，每次等待受控重启；检查首页、详情、搜索、服务器、账号、设置、关于：

```bash
adb shell am start -n com.juying.medianest.app/com.juying.medianest.ui.MainActivity
adb shell uiautomator dump /sdcard/holo-main.xml
adb pull /sdcard/holo-main.xml holo-main.xml
adb shell screencap -p /sdcard/holo-main.png
adb pull /sdcard/holo-main.png holo-main.png
```

Expected: ActionBar 原生 Tabs 为首页/电影/剧集/直播/收藏；内容不被遮挡；所有页面字体、卡片、分隔线、选中态符合当前主题。

- [ ] **Step 3: 用实体遥控器走查首页与详情焦点**

只使用遥控器方向键、确认、返回、菜单键，不以触屏代替：

- 首页左右切 Tab，下键进入首个内容项，上键回 ActionBar。
- 筛选弹窗打开时方向键不逃逸，返回关闭后恢复触发项。
- 详情操作顺序为播放、收藏、已看、视图切换。
- 数字集上下按 15 列，缩略图左右连续；边界不跳视图切换或演职人员。
- 当前剧集选中色与焦点蓝描边可区分；播放返回后收藏、已看、选集状态刷新。

每个重点页面执行：

```bash
adb shell uiautomator dump /sdcard/holo-focus.xml
adb pull /sdcard/holo-focus.xml holo-focus.xml
```

Expected: 焦点节点位于可见控件，隐藏控件无 `focusable=true` 的有效焦点链。

- [ ] **Step 4: 双 Provider 页面矩阵**

对 Jellyfin 与 fnOS 分别完成：发现/手动添加/登录、首页五 Tab、媒体库、继续观看、详情/季集/人物、搜索历史与结果、账号切换、设置、关于。记录每项 PASS/FAIL/BLOCKED；同一账号但认证令牌与播放会话按 Provider 隔离。

- [ ] **Step 5: 播放器 OSD 与内核矩阵**

点播与直播均验证：

- OSD 隐藏：左/右 ±10 秒，确认播放/暂停，上/下/菜单/信息显示 OSD。
- OSD 显示：方向键只移动可见控件，确认激活当前控件。
- 选集、字幕、音轨、倍速、设置、播放信息、字幕调整逐层返回。
- 5 秒自动隐藏不改变播放状态；长按左右累计 seek，松开防抖执行。
- 最高兼容源起播，只有真实失败才降级；记录起播、首帧、seek、字幕、退出耗时与 CPU/NAS 负载。
- API 17 实体电视验证 Surface 重建、MStar 挂载顺序、直播换线、外置播放器返回。

- [ ] **Step 6: 字幕与会话清理**

验证 ASS/VTT/SRT、内嵌/外挂字幕、双语、偏移/大小/位置、seek 后字幕恢复；退出后确认 NAS 无活动播放会话、无迟到续期、AuthProxy/LiveProxy 无残留，客户端无后台看门狗持续工作。日志不得包含 token、authx、Cookie、完整敏感 URL。

- [ ] **Step 7: 720p/1080p/4K 比例验证**

纯 JVM 已覆盖三种分辨率；实体电视只报告其实际分辨率。无法切换实体分辨率时明确写“未在实体 720p/4K 验证”，不得标记通过。检查实际页面无拉伸、越界、双重 ActionBar 间距。

- [ ] **Step 8: 测试结束进入关机菜单的“单独听”**

每轮主动测试完成后，用实体遥控器长按电源键，在关机菜单选择“单独听”；下一轮开始前唤醒并确认：

```bash
adb devices -l
```

播放、会话核对、截图或日志跟踪期间不得进入该模式。

- [ ] **Step 9: 汇总真机结果并提交仅含修复的代码**

若发现 UI 问题，按对应 Task 修复并重跑 Task 17；不得把测试日志、截图、内部地址或账号写入提交。

```bash
git add app/src/main/java/com/juying/medianest/ui app/src/main/res
git commit -m "fix(ui): address Holo device regression findings"
```

仅在有实际修复时创建该提交；无修复时跳过，不制造空提交。

---

### Task 19: 更新现有项目文档并执行 AOCI 收尾

**Files:**
- Modify: `README.md`
- Modify: `docs/ARCHITECTURE.md`
- Modify: `docs/COMPATIBILITY.md`
- Modify: `docs/superpowers/specs/2026-11-29-holo-ui-redesign-design.md` 的状态与实施结果
- Maintain: `aoci.txt`、`aoci.code.txt`、`aoci.meta.txt`（仅通过 AOCI 工具）

**Interfaces:**
- Consumes: Task 17/18 的最终证据。
- Produces: 文档准确描述双主题、原生 ActionBar、inset、底部 OSD、旧控件删除与兼容边界；AOCI 与最终稳定源码对齐。

- [ ] **Step 1: 更新 README 的功能与主题说明**

在 README 的功能列表加入：原生 ActionBar 顶部 Tabs、Holo Dark/浅色内容双主题、设置后重启生效、Holo 底部播放器 OSD、严格 DPAD 焦点；明确 `minSdk 16/targetSdk 27/compileSdk 36` 与无 AndroidX/Material。

- [ ] **Step 2: 更新架构文档**

在 `docs/ARCHITECTURE.md` 的 UI 层加入：

```text
HoloActivity / Native ActionBar / HoloWidgets
              |
      DesignCanvasLayout(1920x1080, ActionBar inset)
              |
        Activity / PlayerActivity
              |
           MediaUseCases
```

说明 `PlayerActivity` 的 UI/输入映射与播放状态机边界；Surface/字幕不缩放，OSD 在控制画布；网络层不在本次改造范围。

- [ ] **Step 3: 更新兼容性文档**

在 `docs/COMPATIBILITY.md` 记录：API 16 原生 Holo/ActionBar 可用、无 AndroidX、OkHttp 网络改造未包含、ExoPlayer 2.19.1/MediaPlayer/Conscrypt/Guava/NDK 版本不变、720p/1080p/4K 纯 JVM 结果与真机实际分辨率限制。

- [ ] **Step 4: 更新设计规格状态**

将设计文档顶部状态改为“已实施，待真机矩阵最终确认”或“已实施并通过”；仅在 Task 18 有真实证据时写通过。网络优化章节标注“独立后续计划，本 UI 计划未实施”，不得声称已完成。

- [ ] **Step 5: 运行最终验证**

```bash
./gradlew clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
git diff --check
git status --short
git log --oneline f0e53ee..HEAD
```

Expected: 构建测试通过；提交按主题/画布/控件/页面/播放器/清理/验证/文档分阶段；工作树没有测试凭据或临时产物。

- [ ] **Step 6: 执行一次 AOCI 维护**

在最终稳定状态调用 MCP 工具 `aoci_maintain`。若返回真实 candidates，基于当前 Header、源码、测试与配置证据创作完整 F/R/A/S，通过 `aoci_update_entry` 一次提交完整批次；若 `remaining` 非零，按新 preimage 重新 Maintain；若证据不足且工具支持，调用 `aoci_report`，不得猜写。维护后不得再修改受管理对象。

- [ ] **Step 7: 提交文档收尾**

```bash
git add README.md docs/ARCHITECTURE.md docs/COMPATIBILITY.md docs/superpowers/specs/2026-11-29-holo-ui-redesign-design.md
git commit -m "docs: describe Holo UI architecture and verification"
```

- [ ] **Step 8: 确认未推送并保留备份标签**

```bash
git tag -l backup/pre-holo-ui-20261129
git status --short
git branch --show-current
```

Expected: 标签存在于实施前提交；分支为 `feature/holo-ui-redesign`；不执行 `git push`。

---

## Self-Review Coverage Map

- 双 Holo 主题、默认 Dark、非法值回退、重启清栈：Task 2、Task 12。
- 原生 ActionBar、顶部 Tabs、Action 图标、向上导航：Task 5、Task 7、Task 9-12。
- 1920x1080 扣除实际 ActionBar inset、720p/1080p/4K：Task 3、Task 18。
- 全新 Holo 按钮、输入、单选、开关、卡片、行、状态、对话框：Task 4、Task 6-12。
- 全部页面重绘：Task 5-12、Task 14-15。
- 旧控件、旧 drawable、旧字体、旧布局、旧渲染代码彻底删除：Task 5、Task 7、Task 14-16。
- 播放器底部 OSD、5 秒隐藏、DPAD/长按/返回语义：Task 13-15。
- 保留播放内核、字幕、会话、Surface、Provider、JNI：Global Constraints、Task 14-18。
- 纯 JVM 缩放/按键/主题/网格测试：Task 1-3、Task 8、Task 13、Task 17。
- 分阶段提交、不推送、真机双 Provider 回归：每个 Task 的提交步骤、Task 18-19。

## 已知范围边界

- 设计文档中的 Jellyfin OkHttp 控制面、直连播放/RequiredHttpHeaders、直播打开语义，以及 fnOS authx/OkHttp A/B 不属于本 UI 计划；实施前保持现有网络实现，不把 UI 回归误判为网络改造结果。
- 真机账号、服务器地址、NAS 会话与性能数据属于运行时验证材料，不进入 Git。
- 若实体电视无法切换分辨率，纯 JVM 计算通过不能替代真机 720p/4K 结论。
