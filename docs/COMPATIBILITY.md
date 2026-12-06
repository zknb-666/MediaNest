# 设备兼容边界

## 当前基线

- `minSdk 16`（Android 4.1）
- `targetSdk 27`
- `compileSdk 36`
- 原生 ABI：`armeabi-v7a`、`arm64-v8a`、`x86`、`x86_64`
- 播放内核：ExoPlayer 2.19.1 与系统 MediaPlayer

`minSdk` 是可安装声明，不代表所有设备都能解码所有格式。实际播放能力由 `DeviceProbe` 与 `StreamSelector` 按设备报告动态判断。

## 低版本实现约束

- 避免使用高于 minSdk 的 Java API，必要时通过反射调用。
- 系统 MediaPlayer 的倍速能力仅从 API 23 起声明。
- MediaCodec 枚举只从 API 16 起读取。
- 基线 Provider HTTP 使用 `HttpURLConnection`；保留的 OkHttp 3.12.13/Okio 1.15.0 以 API 16 为兼容边界，不引入 AndroidX 或 Material，也不代表其候选生产路径已被采纳。
- Conscrypt 通过 `org.conscrypt:conscrypt-android:2.5.3` Maven AAR 引入，为旧系统提供现代 TLS 支持；2.5.3 是支持 API 16 的最新稳定版。
- 旧设备无法解码的片源优先请求服务器转码。

## 原生构建

原生构建固定使用 NDK `16.1.4479499` 与 CMake `3.22.1`。`armeabi-v7a` 与 `x86` 的 `libass.so` 与 JNI 桥接层以 API 16 编译；`arm64-v8a` 与 `x86_64` 受 NDK 限制以 API 21 编译（NDK 16 的 64 位平台文件仅从 android-21 起提供），不影响 32 位设备的 API 16 基线。x86 设备最低系统版本为 Android 4.1+（与 minSdk 16 一致），功能可用性由原生 x86 产物保证，不依赖 libhoudini 等 ARM 转译层。AGP 9 会统一拒绝 `minSdk < 21` 的原生配置，因此项目显式抑制该校验，但实际编译器仍为 NDK 16。

预编译 `libass.so` 保留传统 `DT_HASH`。更换该库时必须同时检查 GNU_HASH、API note 和动态依赖，不能只用同版本 Maven AAR 替换。

## 网络与安全

- 为兼容家庭 NAS，应用允许 HTTP 明文流量，建议只在可信局域网使用。
- 账号、密码与令牌保存在应用私有配置中。
- 正式分发前应重新评估 targetSdk、签名、备份策略和敏感配置存储。

## Provider 真机边界

- Jellyfin 与 fnOS 控制面候选传输均在 API 17 电视上完成同机、同账号、同局域网的 A/B；两者均未达到延迟采纳门槛，生产控制面保持基线。Jellyfin 图片继续 deferred，fnOS 图片与小型探测迁移按 ruling 跳过。
- OkHttp 基础设施在 Conscrypt 安装后懒初始化，锁定 TLS 1.2；其 JVM 测试不能替代旧设备原生 TLS 验证。当前生产控制面未依赖该候选栈。
- ExoPlayer 的 HLS `DefaultHttpDataSource` 接收候选的 `RequiredHttpHeaders` 初始头，确保分段请求继续携带鉴权头。
- MediaPlayer 仅在 `setDataSource` 时接收初始头，厂商实现对后续重定向/分段请求的头透传不一定完整；不能假定其与 ExoPlayer 行为一致，必要时走 `AuthProxy`。
- Jellyfin 保持直连优先与一次同源 `AuthProxy` 回退；fnOS 原片/HLS 保持 `AuthProxy`，API 21 以下直播保持 `LiveProxy`。
- 真机证据覆盖已有账号的浏览、详情、部分 Jellyfin 起播/seek/字幕/AuthProxy 与退出清理；完整双 Provider 功能矩阵及 Holo UI 依赖项由 UI-18 最终验证，本轮不重复宣称通过。AOCI 维护推迟到 UI-19 最终稳定状态。

## 播放兼容策略

- 视频或音频编码不匹配时请求服务器转码。
- 转码会话必须显式指定视频与音频编码器。
- 播放列表的 `CODECS` 仅作参考，真实音频编码从 TS PMT 校验。
- 内核初始化或播放失败时按错误类型回退，不在同一坏内核上无限重试。
