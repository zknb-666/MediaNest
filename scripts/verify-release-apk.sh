#!/usr/bin/env bash
# 发布 APK 原生产物校验（发布防线）：
#   L1：lib/ 下 ABI 目录集合封闭性（恰好四 ABI）+ 每 ABI 四件 so 清单；
#   L2：四 ABI 的 libass.so ELF 基线（API note / r16b / 双 hash / NEEDED 封闭）。
# AGP 对依赖 AAR 缺失 ABI 不报错、构建静默成功，唯有此校验可拦截。
# 用法：verify-release-apk.sh <apk-path> [ndk-root]
#   ndk-root 缺省读取 ANDROID_NDK_HOME 环境变量。
set -euo pipefail

APK=${1:-}
NDK_ROOT=${2:-${ANDROID_NDK_HOME:-}}

if [ -z "$APK" ] || [ ! -f "$APK" ]; then
    echo "错误：无法读取 APK：${APK:-<未提供>}" >&2
    exit 1
fi
if ! unzip -Z1 "$APK" > /dev/null 2>&1; then
    echo "错误：无法读取 APK（不是有效的 ZIP/APK）：$APK" >&2
    exit 1
fi
if [ -z "$NDK_ROOT" ] || [ ! -d "$NDK_ROOT" ]; then
    echo "错误：未提供 NDK 根目录（第二参数或 ANDROID_NDK_HOME）" >&2
    exit 1
fi

READELF=$(ls "$NDK_ROOT"/toolchains/*/prebuilt/*/bin/*readelf* 2>/dev/null | head -1 || true)
if [ -z "$READELF" ]; then
    echo "错误：在 NDK 中找不到 readelf：$NDK_ROOT" >&2
    exit 1
fi

EXPECTED_ABIS="armeabi-v7a arm64-v8a x86 x86_64"
EXPECTED_SOS="libass.so libassjni.so libconscrypt_jni.so libffmpegJNI.so"

fail=0
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# ---------- L1：清单封闭性 ----------
entries=$(unzip -Z1 "$APK" | grep "^lib/" || true)
actual_abis=$(printf '%s\n' "$entries" | cut -d/ -f2 | sort -u)

for abi in $EXPECTED_ABIS; do
    if ! printf '%s\n' "$actual_abis" | grep -qx "$abi"; then
        echo "L1 失败：缺少 ABI 目录 lib/$abi" >&2
        fail=1
    fi
done
for abi in $actual_abis; do
    case " $EXPECTED_ABIS " in
        *" $abi "*) ;;
        *) echo "L1 失败：出现非预期 ABI 目录 lib/$abi（禁止废弃 ABI 误入）" >&2
            fail=1 ;;
    esac
done

for abi in $EXPECTED_ABIS; do
    for so in $EXPECTED_SOS; do
        if ! printf '%s\n' "$entries" | grep -qx "lib/$abi/$so"; then
            echo "L1 失败：缺少 $abi/$so" >&2
            fail=1
        fi
    done
    for entry in $(printf '%s\n' "$entries" | grep "^lib/$abi/" || true); do
        so=${entry#lib/$abi/}
        case " $EXPECTED_SOS " in
            *" $so "*) ;;
            *) echo "L1 失败：$abi 下出现非预期文件 $so" >&2
                fail=1 ;;
        esac
    done
done

if [ "$fail" -eq 0 ]; then
    echo "L1 通过：lib/ 下恰好包含 4 个 ABI，每个 ABI 均含 4 件 so"
fi

# ---------- L2：libass.so ELF 基线 ----------
# 仅核对 libass.so：libffmpegJNI.so / libconscrypt_jni.so 的基线由依赖方决定，强行核对会随依赖升级误报。
case_api() {
    case "$1" in
        armeabi-v7a|x86) echo 16 ;;
        arm64-v8a|x86_64) echo 21 ;;
    esac
}

for abi in $EXPECTED_ABIS; do
    abi_fail=0
    unzip -q -o "$APK" "lib/$abi/libass.so" -d "$tmp" 2>/dev/null || true
    so="$tmp/lib/$abi/libass.so"
    if [ ! -f "$so" ]; then
        echo "L2 跳过：$abi/libass.so 不存在于 APK（L1 已报告缺失）" >&2
        continue
    fi

    # API note：r16b 的老 readelf 不解析 Android note 描述，按偏移读原始字节核对。
    off_hex=$("$READELF" -n "$so" 2>/dev/null | grep -B2 "^  Android" | grep "Displaying notes" | grep -o "0x[0-9a-fA-F]*" | head -1 || true)
    if [ -z "$off_hex" ]; then
        echo "L2 失败：$abi/libass.so 未找到 Android note" >&2
        abi_fail=1
    else
        hex=$(dd if="$so" bs=1 skip=$((off_hex)) count=28 2>/dev/null | od -A n -t x1 | tr -d ' \n')
        api_hex=${hex:40:8}
        ndk_hex=${hex:48:8}
        want_api=$(case_api "$abi")
        got_api=$((16#${api_hex:0:2}))
        if [ "$got_api" != "$want_api" ]; then
            echo "L2 失败：$abi/libass.so API note 为 $got_api，期望 $want_api" >&2
            abi_fail=1
        fi
        if [ "$ndk_hex" != "72313662" ]; then
            echo "L2 失败：$abi/libass.so NDK 版本串非 r16b（hex=$ndk_hex）" >&2
            abi_fail=1
        fi
    fi

    # 双 hash（旧 Android linker 只认 DT_HASH，缺失即无法加载）
    dyn=$("$READELF" -d "$so" 2>/dev/null)
    for tag in HASH GNU_HASH; do
        if ! printf '%s\n' "$dyn" | grep -q "($tag)"; then
            echo "L2 失败：$abi/libass.so dynamic 段缺少 $tag" >&2
            abi_fail=1
        fi
    done

    # NEEDED 封闭性
    for needed in $(printf '%s\n' "$dyn" | grep "NEEDED" | grep -o "\[.*\]" | tr -d '[]'); do
        case "$needed" in
            libz.so|libm.so|libdl.so|libc.so) ;;
            *) echo "L2 失败：$abi/libass.so 出现非预期 NEEDED 依赖 $needed" >&2
               abi_fail=1 ;;
        esac
    done

    if [ "$abi_fail" -eq 0 ]; then
        echo "L2 通过：$abi/libass.so（API $(case_api "$abi") / r16b / 双 hash / NEEDED 封闭）"
    else
        fail=1
    fi
done

if [ "$fail" -ne 0 ]; then
    echo "校验失败：APK 原生产物与基线不符，阻断发布：$APK" >&2
    exit 1
fi
echo "校验通过：$APK 原生产物符合四 ABI 基线"