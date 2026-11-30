# MediaNest 严格原生 Android Holo UI 迁移

- 日期：2026-11-30
- 状态：已批准
- 分支：`feature/holo-ui-redesign`
- 适用范围：全部电视页面、播放器、共享 UI 资源与遥控器交互
- 本规格补充并取代 2026-11-29 Holo 设计中的自绘控件、卡片、键盘、对话框操作行与底部 OSD 方案

## 1. 目标

1. 全部界面使用 Android 4.0/4.1 平台原生 Holo 主题与标准控件，不使用自研视觉控件。
2. 保留双主题：`Theme.Holo` 与 `Theme.Holo.Light.DarkActionBar`，设置页保存后重启生效。
3. 内容页使用原生 `dp/sp`、权重和资源限定符适配 720p/1080p/4K，不再把内容 UI 放入 `DesignCanvasLayout` 缩放。
4. 播放器使用平台 `MediaController` 与系统 `AlertDialog`，选集、音轨、字幕、倍速和设置不再使用自绘 OSD 面板。
5. 保留现有 Provider、播放内核、字幕、会话、网络优化和账号行为。
6. 在实体电视上完成双主题、遥控器、双 Provider、播放和清理回归。

## 2. 非目标

- 不降低 `minSdk 16`、`targetSdk 27`、`compileSdk 36`。
- 不新增 AndroidX UI、Material Design、AppCompat、CardView、Leanback 或 RecyclerView；ExoPlayer 既有 AndroidX 传递依赖保持现状。
- 不重写 `MediaApi`、Provider 协议、选流、播放内核、AuthProxy/LiveProxy、字幕渲染、Surface 生命周期或 JNI。
- 不保留旧自绘 Holo 控件作为回退外观。
- 不改变已确定的网络决策：Jellyfin 直连播放保留；Jellyfin/fnOS 控制面 OkHttp 因 A/B 未达标已回退；fnOS 图片/探测迁移跳过。

## 3. 已确认边界

| 项目 | 决策 |
|---|---|
| 原生程度 | 严格平台控件 |
| 主题 | `Theme.Holo`、`Theme.Holo.Light.DarkActionBar` |
| 首页 | 原生 ActionBar Tabs + 平台 ScrollView/GridView |
| 详情/人物 | 平台 ScrollView/Button/GridView + 简单图文行 |
| 搜索 | EditText + 系统输入法 + 原生 ListView/GridView |
| 服务器/账号 | 原生 ListView 与平台按钮 |
| 设置 | PreferenceActivity 与平台 Preference 控件 |
| 播放器 | 平台 MediaController + 系统 AlertDialog |
| UI 缩放 | 原生 dp/sp、weights、资源限定符；内容页退出 DesignCanvasLayout |
| 视频层 | Surface 与字幕保持未缩放 |
| 旧自绘 UI | 全部删除，不保留回退 |
| 测试电视 | 地址由运行时参数 `TV_SERIAL` 提供，不写入源码或文档 |

## 4. 平台控件映射

### 4.1 导航与页面

- 内容页：`Activity` + 原生 `ActionBar`；首页使用 `NAVIGATION_MODE_TABS`。
- 首页分区：`ScrollView` 内多个 `GridView`，每个 GridView 使用平台选择器。
- 详情/人物：`ScrollView`、`ImageView`、`TextView`、平台 `Button`、`GridView`。
- 搜索：`EditText` 唤起系统 IME；历史/结果使用 `ListView` 或 `GridView`。
- 服务器/账号：`ListView` + 原生行布局；添加/登录使用 `LinearLayout`、`EditText`、`RadioButton`、`CheckBox`、`Button`。
- 设置：`PreferenceActivity`，使用 `ListPreference`、`CheckBoxPreference`、`SwitchPreference` 或双主题 `ListPreference`。
- 关于/启动：`ScrollView`、`ImageView`、`TextView`、平台全屏主题。

### 4.2 播放器

- 传输控制：平台 `MediaController`，使用系统播放/暂停、进度、快进/快退按钮。
- 选集/音轨/字幕/倍速/设置：系统 `AlertDialog` 单选/多选列表。
- 加载：平台 `ProgressBar` 与 `TextView`。
- 错误：系统 `AlertDialog` 按钮。
- 播放信息：原生 `TextView`/`ImageView` 简单布局，不自绘面板背景。
- 菜单键打开播放器功能菜单；返回键遵循 MediaController/AlertDialog/退出播放的层级。

### 4.3 删除清单

迁移完成后删除：

- `HoloWidgets.java` 及自绘按钮/输入/卡片/行/状态/对话框工厂。
- `holo_*` selector、panel、input、card、row、progress、OSD 背景等自绘 drawable。
- 自定义搜索键盘布局与 KeyAdapter。
- 自定义卡片布局 `card_*`、`item_*_card`、`player_menu_row`、`holo_dialog_actions` 等视觉模板；仅保留平台控件组成的最小图文行。
- 自绘焦点框、按压态、选中卡片背景和图标字体。
- 内容页的 `DesignCanvasLayout` 包装；保留类本身供播放器视频层或未来明确需要时使用。

## 5. 缩放与焦点

- 内容 UI 使用 `dp/sp`、`layout_weight`、`minWidth/minHeight` 和 `values-sw***dp` 等平台资源机制。
- 不在 Java 中按屏宽二次缩放字体或控件。
- 平台 `ListView/GridView` 负责 DPAD 焦点、滚动和默认选择器；不再绑定自绘焦点 ID 链，除非平台控件无法表达某个必要边界。
- ActionBar Tabs 左右切换，下键进入首个内容项；弹窗使用系统焦点锁定。
- MediaController 与 AlertDialog 的焦点在真机上逐项验证。

## 6. 数据与播放边界

- UI 只通过现有 `MediaUseCases/MediaApi` 获取数据。
- `PlayerActivity` 保留选流、会话、Surface、字幕、seek 防抖、双内核和回退状态机；仅替换 UI 构建与输入出口。
- `AuthProxy`、`LiveProxy`、`PlaySessionKeeper`、`HlsVtt`、`HlsClock`、libass 与 JNI 不变。
- 退出播放后仍需验证 NAS 无活动会话、无迟到续期、无代理/看门狗残留。

## 7. 迁移顺序

1. 完成并提交当前未提交的服务器级移除/tombstone 修复。
2. 建立纯平台主题与 PreferenceActivity，删除共享自绘控件。
3. 首页迁移到 ActionBar Tabs + GridView。
4. 详情/人物迁移到平台 ScrollView/Button/GridView。
5. 搜索迁移到 EditText + 系统 IME + 原生结果列表。
6. 服务器/账号/设置迁移到 ListView/PreferenceActivity。
7. 关于/启动页迁移到平台布局。
8. 播放器迁移到 MediaController + AlertDialog。
9. 删除全部剩余自绘 UI 资源与代码。
10. 全量构建、JVM、lint、真机双主题/双 Provider/播放清理回归。

## 8. 测试策略

### 8.1 静态与 JVM

- `clean`、`testDebugUnitTest`、`lintDebug`、`assembleDebug`。
- 资源引用扫描，确保无自绘 `holo_*`、`HoloWidgets`、自定义键盘或卡片选择器残留。
- APK badging 保持 minSdk 16/targetSdk 27。
- 依赖图不新增 AndroidX UI/Material。
- 非视觉层与网络基线保持一致。

### 8.2 真机

电视地址由运行时参数 `TV_SERIAL` 提供，开始前需开机、同网段、开启 ADB。

- 双主题逐页验证。
- 真实 DPAD/OK/Back/Menu 验证 ActionBar、ListView/GridView、Preference、MediaController 与 AlertDialog。
- Jellyfin/fnOS 完整页面与播放矩阵。
- 点播/直播、seek、音轨、字幕、倍速、选集、错误回退。
- 退出后 NAS 会话、续期、代理、预取和客户端负载清理。
- 720p/1080p/4K 通过资源/布局测试与真机实际分辨率分别记录，无法切换真机分辨率时明确标注。
- 每轮主动测试结束后进入关机菜单“单独听”，下一轮唤醒。

## 9. 成功标准

1. 界面只使用平台 Holo 主题与标准控件，无自绘视觉回退。
2. 首页、详情、搜索、服务器/账号、设置、关于、启动和播放器全部迁移。
3. 双主题在设置中切换并重启生效。
4. 内容页使用原生 dp/sp 缩放，不再经过 DesignCanvasLayout。
5. 播放器使用 MediaController 与系统 AlertDialog，Surface/字幕/播放状态机保持。
6. 遥控器、双 Provider、播放与会话清理回归通过。
7. 构建、lint、资源扫描和敏感信息检查通过。

## 10. 风险与缓解

| 风险 | 缓解 |
|---|---|
| 平台 MediaController 在旧电视 DPAD 焦点不稳定 | 真机先做播放器样板；必要时改用平台 Button/SeekBar 组合，仍不使用自绘 selector |
| ListView/GridView 嵌套分区高度计算复杂 | 每个分区使用独立 GridView，固定/测量高度并由 ScrollView 承载 |
| PreferenceActivity 与现有动态设置同步冲突 | 保留现有设置数据方法，仅替换呈现层 |
| 删除自绘 UI 影响既有焦点边界 | 分页迁移并逐页真机验证，不一次性删除未迁移资源 |
| 原生 dp/sp 在不同电视密度下比例不一致 | 使用权重与资源限定符，覆盖 720p/1080p/4K 测试 |
| 真机离线 | 开始阶段确认运行时参数 `TV_SERIAL` 对应的设备在线，阻塞时如实报告 |
