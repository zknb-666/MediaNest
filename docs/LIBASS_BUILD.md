# libass 与 JNI 构建说明

## 当前结构

```text
app/src/main/jni/
├── CMakeLists.txt
├── ass_jni.c
├── include/ass/ass.h
└── libass-build/
    ├── CMakeLists.txt
    ├── toolchain-android.cmake
    └── jni_stub.c

app/src/main/jniLibs/
├── armeabi-v7a/
│   └── libass.so
├── arm64-v8a/
│   └── libass.so
├── x86/
│   └── libass.so
└── x86_64/
    └── libass.so
```

`libassjni.so` 由 Android Studio 在构建 APK 时通过 CMake 编译；`libass.so` 使用 NDK 16 从源码交叉编译后提交到 `jniLibs`。

## 固定工具链

| 组件 | 版本 |
|---|---|
| Android NDK | 16.1.4479499（r16b） |
| CMake | 3.22.1 |
| libass | 0.17.4 |
| FreeType | 2.9.1 |
| FriBidi | 1.0.8 |
| HarfBuzz | 2.6.4 |
| 目标 ABI | `armeabi-v7a`（API 16）、`arm64-v8a`（API 21）、`x86`（API 16）、`x86_64`（API 21） |
| 目标 API | 16 / 21 |

NDK 16 是支持 API 16 的旧工具链。AGP 9 会拒绝 `minSdk < 21` 的原生配置，项目通过 `android.ndk.suppressMinSdkVersionError=21` 抑制该校验，但 `ndkVersion` 与 CMake 输出仍固定为 NDK 16/API 16。

## 准备源码

将以下源码解压到 `app/src/main/jni/libass-build/src/`：

```text
src/
├── libass-0.17.4/
├── freetype-2.9.1/
├── fribidi-1.0.8/
└── harfbuzz-2.6.4/
```

FriBidi 必须使用包含 `*.tab.i` 与 `fribidi-unicode-version.h` 生成表的官方发布包，不能使用缺少生成文件的 Git 标签快照。

`src/`、`build-*` 与 `install/` 已加入 `.gitignore`，不会提交到仓库。

## 编译 libass.so

设置 NDK 路径后按 ABI 分别执行（`ANDROID_ABI` 同时决定 API 级别与产物目录）：

```bash
export ANDROID_NDK_HOME=/path/to/android-sdk/ndk/16.1.4479499
CMAKE=/path/to/android-sdk/cmake/3.22.1/bin/cmake
NINJA=/path/to/android-sdk/cmake/3.22.1/bin/ninja
ROOT=app/src/main/jni/libass-build
ABI=arm64-v8a          # 或 armeabi-v7a / x86 / x86_64

"$CMAKE" -S "$ROOT/src/freetype-2.9.1" -B "$ROOT/build-ft-$ABI" -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA" \
  -DCMAKE_TOOLCHAIN_FILE="$ROOT/toolchain-android.cmake" \
  -DANDROID_ABI="$ABI" \
  -DBUILD_SHARED_LIBS=OFF \
  -DCMAKE_INSTALL_PREFIX="$ROOT/install-$ABI"
"$NINJA" -C "$ROOT/build-ft-$ABI"
"$CMAKE" --install "$ROOT/build-ft-$ABI"

"$CMAKE" -S "$ROOT" -B "$ROOT/build-ass-$ABI" -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA" \
  -DCMAKE_TOOLCHAIN_FILE="$ROOT/toolchain-android.cmake" \
  -DANDROID_ABI="$ABI" \
  -DCMAKE_BUILD_TYPE=Release
"$NINJA" -C "$ROOT/build-ass-$ABI"
```

生成 `libass.so` 后 strip 并替换（按 ABI 选择对应工具链的 strip）：

```bash
case "$ABI" in
  arm64-v8a)   STRIP_DIR=aarch64-linux-android; STRIP_TOOL=aarch64-linux-android-strip.exe ;;
  armeabi-v7a) STRIP_DIR=arm-linux-androideabi; STRIP_TOOL=arm-linux-androideabi-strip.exe ;;
  x86)         STRIP_DIR=x86; STRIP_TOOL=i686-linux-android-strip.exe ;;
  x86_64)      STRIP_DIR=x86_64; STRIP_TOOL=x86_64-linux-android-strip.exe ;;
esac
"$ANDROID_NDK_HOME/toolchains/${STRIP_DIR}-4.9/prebuilt/windows-x86_64/bin/$STRIP_TOOL" \
  --strip-unneeded "$ROOT/build-ass-$ABI/libass.so"
mkdir -p "app/src/main/jniLibs/$ABI"
cp "$ROOT/build-ass-$ABI/libass.so" "app/src/main/jniLibs/$ABI/libass.so"
```

## 构建 JNI 与 APK

```bash
./gradlew assembleDebug
```

JNI 导出符号与 `com.juying.medianest.player.Libass` 一致。CMake 同时生成 GNU_HASH 与 DT_HASH，以兼容旧 Android linker。

## 构建产物核对

```bash
llvm-readelf -d app/src/main/jniLibs/<ABI>/libass.so
llvm-readelf -n app/src/main/jniLibs/<ABI>/libass.so
llvm-readelf -Ws app/src/main/jniLibs/<ABI>/libass.so
```

需要对全部四个 ABI 逐一确认：

- `.note.android.ident` 为 API 16（armeabi-v7a / x86）或 API 21（arm64-v8a / x86_64），NDK 字符串包含 `r16b`。
- 同时存在 `GNU_HASH` 与 `HASH`。
- `NEEDED` 只包含 `libz.so`、`libm.so`、`libdl.so`、`libc.so`。
- 导出 `ass_library_init`、`ass_read_memory`、`ass_render_frame` 等 libass API。
- APK 内 `lib/` 下恰好四个 ABI 目录，每目录均同时包含 `libass.so` 与 `libassjni.so`。
- 在最低系统版本上完成一次 ASS 加载与非空帧渲染。

以上核对已由 `scripts/verify-release-apk.sh` 在 CI 发布流程中自动执行（L1 清单封闭性 + L2 ELF 基线），手工核对清单与 CI 校验同源。
