# MediaNest Android 4.0.4 Holo UI 重设计

- 日期：2026-11-29
- 状态：待用户评审
- 范围：全部电视界面、原生 ActionBar、播放器 OSD、遥控器交互与真机回归
- 兼容基线：保持 `minSdk 16`、`targetSdk 27`、`compileSdk 36` 与现有播放内核

## 1. 目标

1. 将 MediaNest 的全部电视界面重绘为 Android 4.0.4 / Ice Cream Sandwich 的 Holo 视觉与交互体系。
2. 使用原生 Android ActionBar 与顶部 Tabs，不自绘仿 ActionBar 顶栏。
3. 提供两套可切换主题：Holo Dark、浅色内容 + 深色 Action Bar。
4. 彻底替换旧自绘 UI 控件，不保留新旧外观并存或兼容分支。
5. 保持现有媒体数据、Provider、播放、字幕、会话、回退与原生库兼容边界不变。
6. 在实体电视上完成遥控器、双 Provider、播放生命周期与 NAS 清理验证。
7. Jellyfin 控制面评估并采用兼容 API 16 的 OkHttp；媒体面优先直连官方流端点，仅在认证、HLS 分片或旧播放器兼容性需要时回退本地鉴权代理。
8. fnOS 先查官方/社区资料并做真机 A/B；控制面可证明兼容且更快时采用 OkHttp，否则保留原 HttpStack 与 AuthProxy 播放方案。
9. 按逻辑阶段分步提交 Git，每个提交保持可构建、可验证，不推送远端。

## 2. 非目标

- 不将最低系统版本降至 Android 4.0.4 / API 14。
- 不新增 Material Design、AndroidX UI、AppCompat、CardView 或新版播放器依赖；ExoPlayer 2.19.1 已有的 AndroidX 传递依赖保持现状。
- 不重写 `MediaApi`、Provider 协议、选流策略、双内核、鉴权代理、字幕渲染或 JNI。
- 不改变服务端账号、媒体库、收藏、已看、播放进度等业务语义。
- 不把 OkHttp 当作 HTTP 代理服务器，也不让媒体字节绕回应用层做无必要的转发。
- 不在未验证时全局替换 fnOS 私有协议网络栈；fnOS 控制面 OkHttp 与媒体面 AuthProxy 分别决策。
- 不推送 Git；用户已明确要求分步提交。

## 3. 已确认的设计决策

| 项目 | 决策 |
|---|---|
| Android 4.0.4 的含义 | 仅采用 Holo 视觉与交互，不降低 minSdk |
| 改版范围 | 全部界面与播放器 OSD |
| 首页导航 | 原生 Action Bar + 顶部 Tabs |
| 主题 | Holo Dark；浅色内容 + 深色 Action Bar |
| 默认主题 | Holo Dark |
| 主题切换 | 设置页保存后重启应用生效 |
| 播放器 OSD | Holo 底部控制条，播放器始终使用深色 OSD |
| 旧 UI 控件 | 新 UI 稳定后彻底删除，不保留兼容外观 |
| 实现分支 | `feature/holo-ui-redesign` |
| 备份方式 | 在当前提交打 Git 标签 |
| 测试 Provider | Jellyfin 与 fnOS 全量回归，使用同一测试账号 |
| Jellyfin 网络 | 控制面 OkHttp 3.12.13；媒体面直连优先、鉴权代理回退 |
| fnOS 网络 | 控制面/图片分阶段 OkHttp A/B；原片/HLS 保留 AuthProxy，API<21 直播保留 LiveProxy |
| Git 交付 | 按逻辑阶段分步提交，不推送 |
| 真机闲置省电 | 主动测试结束后进入关机菜单的“单独听”模式 |

## 4. 系统架构

### 4.1 保留的层边界

```text
UI / Holo Components
        ↓
MediaUseCases
        ↓
MediaApi
        ↓
FnNasApi / JellyfinApi
```

播放器继续通过 `PlaybackCoordinator`、`PlayerEngine`、`AuthProxy`、`PlaySessionKeeper`、`HlsVtt` 与 libass 工作。UI 重设计不得绕过领域用例直接构造 Provider，也不得修改播放候选、会话续期或 Surface 生命周期策略。

### 4.2 主题入口

新增统一主题控制逻辑，在 Activity 的 `super.onCreate()` 之前应用主题：

- `ScaledActivity` 及新的内容 Activity 基类读取本地主题偏好。
- `PlayerActivity` 始终应用深色 Holo 播放器主题，不显示 ActionBar。
- 主题偏好只保存枚举值，不保存颜色、尺寸或平台特定资源 ID。
- 设置页修改主题后保存偏好，显示“重启应用后生效”，通过受控重启清空旧 Activity 栈。

### 4.3 原生 ActionBar

内容页使用 API 11+ 原生 ActionBar：

- 首页使用 `NAVIGATION_MODE_TABS`，Tab 切换复用现有分类与数据加载入口。
- 搜索、账户、设置等操作使用 Action 图标；优先使用 Android 4.0 平台 Holo 图标，避免引入新版图标资源。
- 二级页面显示标题与向上导航；返回键仍遵循 Android 返回栈语义。
- ActionBar 使用 overlay 模式，避免内容画布被系统栏高度二次挤压。

### 4.4 设计画布与 ActionBar 高度

保留 1920×1080 设计坐标系和等比缩放基础设施，但扩展 `DesignCanvasLayout`：

- 内容页将 ActionBar 实际高度作为顶部 inset。
- 可用内容高度扣除 inset 后，再按宽度/高度比例最小值缩放。
- 缩放原点平移到 inset 下方，保证 720p、1080p、4K 下控件比例一致。
- 不读取设备 density 作为设计尺寸；动态字号继续使用设计像素。
- 播放器 Surface 与字幕层保持未缩放，视频画面比例独立计算。

### 4.5 Jellyfin 网络优化

官方 Jellyfin OpenAPI 使用 `Authorization` 头进行 API 认证，并提供 `/Users/AuthenticateByName`、`/Items/{itemId}/PlaybackInfo`、`/Videos/{itemId}/stream` 与图片端点。流端点本身不要求应用层本地代理。

OkHttp 主线要求 Android 5.0/API 21；官方 `3.12.x` 分支支持 Android 2.3/API 9 与 Java 7。为保持 minSdk 16，采用 `com.squareup.okhttp3:okhttp:3.12.13`，其传递依赖为 Okio `1.15.0`，并继续使用项目现有 Conscrypt 提供旧设备 TLS 能力。

改造边界：

- 新增 Jellyfin 专用 OkHttp 客户端与 `HttpStack` 适配器，只替换 Jellyfin 的登录、媒体 API、PlaybackInfo 与图片请求。
- 使用单例连接池、统一连接/读取/写入超时、请求取消和透明压缩；不得启用会记录请求头、查询参数或响应正文的日志拦截器。
- 由 JellyfinApi 继续负责 401 后重新登录，不引入会绕过领域层刷新 token 的 OkHttp Authenticator。
- 移除 Jellyfin 同源候选无条件经过 AuthProxy 的行为，优先消费官方 PlaybackInfo 返回的 `TranscodingUrl` 与 `RequiredHttpHeaders`。
- 直连播放优先使用官方 `/Videos/{itemId}/stream` 地址；ExoPlayer 可透传认证头，系统 MediaPlayer 仅在初始请求透传头。
- OkHttp 优先服务于 Jellyfin 控制面与可取消请求；ExoPlayer 的 OkHttp DataSource 仅在 API 17 真机 A/B 证明有收益时启用，MediaPlayer 不强行改造为 OkHttp。
- 当 HLS 子分片无法携带认证头、服务端要求查询令牌或旧播放器直连失败时，回退现有 AuthProxy；回退必须可观测、可清理，不能无限循环。
- 若使用官方允许的查询令牌兼容路径，令牌只存在于运行时 URL，日志与诊断输出必须脱敏。
- 补齐 Jellyfin 直播官方 `LiveStreamId`、`autoOpenLiveStream` 与 `RequiresOpening` 处理，避免直连改造后直播候选仍为空。
- OkHttp 不承载媒体面代理，不改变 ExoPlayer/MediaPlayer、字幕、会话与选流内核。

### 4.6 fnOS OkHttp 评估与回退

fnOS 影视使用私有 authx 签名协议，未找到可依赖的官方稳定媒体 API 文档；社区资料只能作为线索，最终以真机同账号 A/B 为准。

评估原则：

- 先保持现有 fnOS 登录、媒体 API、图片、播放信息与 AuthProxy 全链路作为基线。
- 若采用 OkHttp，新增 fnOS 专用 `FnOkHttpStack`，分阶段替换签名控制 API、小型播放信息/PMT 探测与图片；每阶段独立 A/B。
- 显式关闭透明 gzip、自动 redirect 与自动 retry；使用 HTTP/1.1、固定 `byte[]` 请求体和 UTF-8 Content-Length；非 GET 空体按基线发送 `{}`，保留 DELETE body。
- authx 的 GET query 必须保持排序、`%20`、UTF-8 与转义；JSON 必须紧凑、保持插入顺序、中文不转义、数字格式不重算，签名与线上发送字节完全一致。
- `X-Trim-Client`、`X-Trim-Client-Version`、`authx`、`Authorization`、Cookie、Range 与 `Connection: close` 语义保持不变；不引入 CookieManager 或 OkHttp Authenticator。
- 保留 512KB 响应上限、`NetUtil.decodeText`、小写响应头、异常映射和 `-2` 单次重登；3xx/408/503 不静默重放。
- 原片/HLS 继续使用 AuthProxy；OkHttp 不取代代理本身。API<21 直播继续使用 LiveProxy 处理 TLS、302、master、Range 与 429。
- 连接池复用单独做 A/B；若 p50/p95、CPU、内存或 NAS 负载无显著收益，则保留原 HttpStack。
- 任一签名失败、401/403 异常、JSON 截断、重连失败、播放回归或性能无收益，立即保留原方案，不保留双运行时开关。
- 测试输出不记录 authx、apiKey、token、Cookie 或完整敏感 URL。

## 5. 主题与控件规范

### 5.1 Holo Dark

- 背景：近黑 `#0B0E12`
- 表面：深灰 `#171D24` / `#20262D`
- 分隔线：`#343B44`
- 主文字：`#F2F4F7`
- 次文字：`#9AA3AD`
- 强调与焦点：Holo Blue `#33B5E5`
- 控件圆角：小圆角或近直角，不使用大胶囊卡片

### 5.2 浅色内容 + 深色 Action Bar

- ActionBar：`#20262D`
- 内容背景：`#F2F2F2`
- 卡片/输入表面：`#FFFFFF`
- 主文字：`#20262D`
- 次文字：`#5F6B76`
- 分隔线：`#CFD5DB`
- 强调与焦点：Holo Blue `#33B5E5`

### 5.3 状态定义

每个交互控件分别定义：

- normal
- focused
- pressed
- selected
- disabled

焦点蓝色描边与当前导航/当前剧集的选中色必须可区分。选中态不得在焦点移动后残留到错误条目。

### 5.4 新控件清单

新实现至少覆盖：

- 原生 ActionBar、Tab、Action 图标、向上导航
- Holo 按钮、输入框、单选、开关、分隔线
- 海报卡片、继续观看卡片、媒体库卡片、剧集卡片、列表行、分区标题
- 空态、错误态、加载态
- 遥控键盘按键、搜索结果行、历史记录项
- 服务器项、账号卡片、设置项、关于项
- 对话框、确认框、错误框、上下文菜单
- 播放器底部控制条、进度条、快进提示、选集面板、轨道菜单、倍速菜单、加载卡片

### 5.5 旧控件清理

新页面迁移并验证后删除：

- 旧自绘按钮、卡片、焦点框、选择器、胶囊标签和弹窗背景
- 旧顶栏、旧导航项与旧播放器控制面板
- 仅服务旧外观的布局、drawable、color、style、dimen 与 Java 渲染代码

保留非视觉基础设施：`UiScale`、`DesignCanvasLayout`、`ImageLoader`、`TvKeys`、圆形裁剪与圆角裁剪工具。若某工具只被旧控件使用，则一并删除。

## 6. 页面设计

### 6.1 首页

- 原生 ActionBar 显示应用标识、当前媒体库上下文与搜索/账户/设置 Action。
- 顶部 Tabs：首页、电影、剧集、直播、收藏。
- 内容区保留继续观看、媒体库、海报分区和现有筛选/排序能力。
- 左右键切换 Tab，下键进入首个内容项，上键回到 ActionBar。
- 筛选弹窗打开时禁止后台内容重建或焦点逃逸。

### 6.2 详情与人物

- ActionBar 显示作品名和向上导航。
- 主操作顺序：播放、收藏、已看、视图切换。
- 剧集网格左右连续跨行；数字视图上下按固定列移动。
- 网格边界不得跳到视图切换或演职人员。
- 缩略图列表保持行内边界，下键按既有规则进入演职人员。
- 当前剧集使用独立选中色，焦点使用蓝色描边。
- 从播放返回后刷新收藏、已看与选集选中状态。

### 6.3 搜索、服务器、账号、设置、关于

- 搜索：重新绘制遥控键盘、输入框、结果与历史记录。
- 服务器：重新绘制发现/手动/已登录服务器项与状态徽标。
- 账号：重新绘制账号卡片、切换、添加、退出确认。
- 设置：新增“界面主题”单选组，保留播放语言、评分、分辨率、已看标记等现有设置。
- 关于：重新绘制 Logo、版本、介绍与第三方声明。
- 所有弹窗使用设计画布包装，焦点锁定在弹窗内，关闭后恢复触发控件。

## 7. 播放器 OSD

### 7.1 布局

- 播放器全屏，无 ActionBar。
- 底部深色 Holo 控制条包含：进度、播放/暂停、快退/快进、时间、选集、字幕、音轨、倍速、设置。
- 左上角可显示标题、剧集和媒体规格，但不增加额外大型信息面板。
- 加载、错误、快进提示使用独立轻量卡片。

### 7.2 按键语义

| 状态 | 按键 | 行为 |
|---|---|---|
| OSD 隐藏 | 左/右 | seek -10s / +10s |
| OSD 隐藏 | 确认 | 播放/暂停 |
| OSD 隐藏 | 上/下、菜单、信息 | 显示 OSD |
| OSD 显示 | 方向键 | 只在可见控件间移动焦点 |
| OSD 显示 | 确认 | 激活当前控件 |
| 面板打开 | 返回 | 关闭最上层面板 |
| 无面板、OSD 显示 | 返回 | 隐藏 OSD |
| 无面板、OSD 隐藏 | 返回 | 退出播放 |
| 任意状态 | 长按左/右 | 累计 seek，松开后防抖执行 |
| 继续观看项 | 菜单键 | 打开从头播放/移除等上下文操作 |

OSD 5 秒无操作自动隐藏；隐藏不得改变播放状态。`OsdKeys` 的纯策略与实际 `PlayerActivity` 行为必须一致，并补充测试防止再次分叉。

### 7.3 播放兼容边界

以下逻辑保持原实现不变：

- Surface 重建与 MStar 挂载顺序
- 双内核选择、坏引擎名单与回退预算
- 会话绑定、心跳、410 续期与退出回收
- HLS 分片窗口、PTS 校正与直播换线
- 字幕轨、libass、ASS/VTT/SRT 渲染
- seek 防抖、缓冲门控、播放进度上报

UI 改造只替换这些逻辑的呈现层和输入映射。

## 8. 备份与分支

1. 确认工作树状态，记录当前提交。
2. 在当前提交创建标签：`backup/pre-holo-ui-20261129`。
3. 从当前提交创建分支：`feature/holo-ui-redesign`。
4. 在新分支实施；按逻辑阶段分步提交，每个提交前运行对应构建与测试，不推送远端。

建议提交顺序：

1. 设计规格、主题基础设施与缩放/按键测试。
2. Jellyfin OkHttp 控制面与直连优先/代理回退；fnOS OkHttp 真机验证，失败则保留基线。
3. 全新 Holo 基础控件与首页。
4. 详情、人物与选集焦点链。
5. 搜索、服务器、账号、设置、关于。
6. 播放器底部 OSD 与旧控件清理。
7. 真机回归修复、文档与 AOCI 认知收尾。

## 9. 测试策略

### 9.1 静态与构建

- `clean`
- `lintDebug`
- `assembleDebug`
- 新增纯 JVM 测试覆盖：
  - 主题偏好默认值与非法值回退
  - OSD 按键策略与面板返回顺序
  - ActionBar inset 扣除后的设计画布缩放
  - 720p、1080p、4K 缩放比例与偏移
  - Jellyfin Authorization 头构造、401 单次重登、请求取消与 URL 脱敏
  - 直连失败到 AuthProxy 回退的状态转换与清理
  - fnOS authx 在禁用 gzip、固定长度与原始 body 下与基线一致
- 检查 APK 中不存在账号、密码、令牌、签名密钥、内部服务器地址或测试日志。

### 9.2 真机矩阵

真机地址与服务器地址由运行时参数提供，不写入仓库文档或源码。

| 范围 | Jellyfin | fnOS |
|---|---:|---:|
| 服务器发现/添加/登录 | 必测 | 必测 |
| 首页分类与内容加载 | 必测 | 必测 |
| 详情、季集、人物 | 必测 | 必测 |
| 搜索、账号、设置、关于 | 必测 | 必测 |
| 播放起播、seek、暂停、恢复 | 必测 | 必测 |
| 选集、音轨、字幕、倍速 | 必测 | 必测 |
| 直播打开、换线与退出 | 必测 | 必测 |
| 退出后会话清理与续期停止 | 必测 | 必测 |
| 直连播放与代理回退 | 必测 | 不适用 |
| OkHttp 控制面延迟与连接复用 | 必测 | A/B 必测，失败保留基线 |

若 fnOS 不接受用户提供的测试账号，则记录阻塞项，不将未执行项目标记为通过。两套 Provider 使用同一账号，但认证令牌与播放会话必须按 Provider 和账号隔离。

### 9.3 遥控器与视觉验证

- 使用真实 DPAD、确认、返回、菜单和媒体键，不使用触屏替代。
- 每个页面拍摄截图并用 `uiautomator dump` 核对文字、焦点和边界。
- 首页、详情选集、OSD 三个重点区域完整走查方向键链。
- 检查焦点与选中态不混淆、隐藏控件不可聚焦、弹窗焦点不逃逸。
- 在实际分辨率之外，以测试验证 720p/1080p/4K 设计画布计算；无法在实体电视切换分辨率时明确报告该限制。

### 9.4 播放与负载

- 起播使用最高兼容源/设备规格，只有真实失败后才降级。
- 记录起播、seek、字幕、退出阶段日志，隐藏令牌与完整敏感 URL。
- 对比 Jellyfin 直连与 AuthProxy 回退的起播时间、首帧时间、seek 响应、CPU 与 NAS 负载；只有直连真实失败时才回退。
- fnOS 使用固定 nonce/timestamp 做 authx 与线上字节 parity，再对比登录、列表/详情、播放信息、收藏/已看 DELETE、进度/心跳/quit、字幕、图片与中文/空格/plus 场景。
- fnOS 注入 gzip/chunked、3xx、408/503、EOF/reset/timeout，比较 p50/p95、连接数、CPU/内存/NAS 负载；无显著收益则保留基线。
- fnOS 回归 >2GB Range/seek、HLS 首帧/410/token/VTT/long/window、外置播放器、退出无残留会话，以及直播 302/cookie/429/换线。
- 退出播放后确认 NAS 无活动播放会话、无迟到续期。
- 对比退出前后客户端与服务器 CPU/负载，确认没有后台看门狗持续工作。

### 9.5 真机闲置省电

- 每轮主动测试完成后，长按电源键打开关机菜单。
- 通过截图或无障碍树确认“单独听”条目后进入该模式。
- 下一轮测试前再唤醒设备并恢复 ADB 连接。
- 播放、会话核对、截图采集或日志跟踪期间不得进入省电模式。

## 10. 成功标准

1. 全部页面使用新 Holo UI，不存在旧控件外观回退。
2. 两套主题可在设置中切换，重启后所有内容页与 ActionBar 一致。
3. 首页使用原生 ActionBar Tabs，所有页面可通过遥控器完成操作。
4. 播放器 OSD 使用底部控制条，按键语义与面板返回顺序符合规格。
5. 720p/1080p/4K 缩放计算通过，真机实际分辨率视觉无拉伸或越界。
6. Jellyfin 与 fnOS 均完成约定回归，或明确记录唯一外部阻塞项。
7. 退出播放后 NAS 会话与续期清理通过。
8. Jellyfin 控制面使用兼容 API 16 的 OkHttp，媒体面直连优先；代理回退有明确触发条件且不拖慢正常路径。
9. fnOS 完成控制面/图片 OkHttp 分阶段真机 A/B；有收益且全兼容则采用，否则保留原 HttpStack；原片/HLS 的 AuthProxy 与 API<21 直播的 LiveProxy 不被移除。
10. Jellyfin 点播与直播均能通过官方端点起播，RequiredHttpHeaders 与直播打开语义被正确处理。
11. 构建、测试与敏感信息检查通过，Git 按阶段提交且未推送。

## 11. 风险与缓解

| 风险 | 缓解 |
|---|---|
| 原生 ActionBar 与旧设计画布叠加导致缩放或遮挡 | 增加 inset 计算与多分辨率测试，先做首页/详情/播放器三个样板 |
| API 17 默认焦点搜索越过边界 | 新焦点链显式绑定方向键，真机逐边验证 |
| 彻底删除旧控件影响隐含功能 | 先建立页面/功能清单，逐页迁移后删除，保持数据层不变 |
| 双主题重启后 Activity 栈主题不一致 | 通过受控应用重启清空栈，不尝试局部热切换 |
| fnOS 与 Jellyfin 字段差异导致 UI 回归 | 两套 Provider 全量真机矩阵 |
| 真机暂时离线或 ADB 不稳 | 开始测试前确认开机、同网段、ADB；阻塞时如实报告 |
| OkHttp 3.12.x 为旧兼容分支 | 固定在 3.12.13，结合现有 Conscrypt，逐 Provider 验证后再扩大范围 |
| fnOS authx 对 HTTP 编码敏感 | 禁用 gzip、固定长度、保持原始 body/query，先做签名与 API A/B，失败即回退 |
| 直连 HLS 子分片鉴权失败 | 保留 AuthProxy 作为单一受控回退，记录触发原因并验证清理 |
| 查询令牌进入日志或服务器历史 | 仅在必要时使用，统一脱敏，不启用网络日志拦截器 |
| 敏感测试信息进入仓库 | 凭据仅运行时使用，检查 diff、日志、截图与构建参数 |

## 12. 交付边界

- 新分支包含全新 Holo UI、双主题设置、遥控器行为修正、必要测试与更新后的项目文档。
- 旧 UI 控件与资源在新 UI 稳定后删除。
- AOCI 受管理对象达到最终稳定状态后执行一次认知维护。
- 不包含账号密码、令牌、签名密钥、内部地址常量、测试日志或服务器会话快照。

## 13. 官方参考

- Jellyfin stable OpenAPI：<https://api.jellyfin.org/openapi/jellyfin-openapi-stable.json>
- Jellyfin Transcoding：<https://jellyfin.org/docs/general/post-install/transcoding/>
- OkHttp 官方仓库与兼容分支：<https://github.com/square/okhttp>、<https://github.com/square/okhttp/tree/okhttp_3.12.x>
- OkHttp 3.x 变更记录：<https://square.github.io/okhttp/changelogs/changelog_3x/>
- fnOS 应用开放平台调用方式：<https://developer.fnnas.com/api/calling/>
- fnOS 社区协议资料：<https://github.com/rectcircle/fn-connect-private-network/blob/main/docs/fnos-protocols.md>
