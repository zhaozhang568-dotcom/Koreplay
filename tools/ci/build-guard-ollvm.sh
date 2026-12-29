#!/bin/bash
# 用混淆工具链编译 native 校验库（arm64 + armv7a）
#
# 混淆 pass 自带随机性，同一份源码两次编译结果不同；而 guard 哈希参与插件 AAD，
# 一变就要重封全部插件。所以按「源码 + 白盒头文件 + 工具链版本」的哈希缓存产物：
# 源码没变就复用同一份 .so，插件与版本号才能保持稳定。
#
# 用法：
#   bash tools/ci/build-guard-ollvm.sh                # 两个 ABI 都编
#   bash tools/ci/build-guard-ollvm.sh arm64-v8a      # 只编 64 位
#   bash tools/ci/build-guard-ollvm.sh armeabi-v7a    # 只编 32 位
#   bash tools/ci/build-guard-ollvm.sh arm64-v8a,armeabi-v7a
#
# 路径可用环境变量覆盖，默认值对应 Docker 里的挂载布局：
#   KOREPLAY_REPO_ROOT    仓库根目录（默认 /w）
#   KOREPLAY_OLLVM_DIR    工具链目录（默认 $KOREPLAY_REPO_ROOT/build/ollvm）
#   KOREPLAY_NDK_TOOLCHAINS  NDK 的 toolchains 目录（默认 /ndk）
#   KOREPLAY_GUARD_ABIS   未在命令行指定 ABI 时使用（默认两个都编）
set -euo pipefail

ROOT=${KOREPLAY_REPO_ROOT:-/w}
OLLVM=${KOREPLAY_OLLVM_DIR:-$ROOT/build/ollvm}

# NDK 的 toolchains 目录：显式指定优先，否则从常见位置探测
TOOLCHAINS=${KOREPLAY_NDK_TOOLCHAINS:-}
if [ -z "$TOOLCHAINS" ]; then
  for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
    if [ -n "$candidate" ] && [ -d "$candidate/ndk" ]; then
      # 优先用 28.2（本地与 CI 对齐），没有再取最新的
      pick=""
      if [ -d "$candidate/ndk/28.2.13676358/toolchains" ]; then
        pick="$candidate/ndk/28.2.13676358"
      else
        pick=$(ls -d "$candidate"/ndk/* 2>/dev/null | sort -rV | head -n 1 || true)
      fi
      if [ -n "$pick" ] && [ -d "$pick/toolchains" ]; then
        TOOLCHAINS="$pick/toolchains"
        break
      fi
    fi
  done
fi
if [ -z "$TOOLCHAINS" ]; then
  for candidate in "${ANDROID_NDK_LATEST_HOME:-}" "${ANDROID_NDK_HOME:-}" /ndk; do
    if [ -n "$candidate" ] && [ -d "$candidate/toolchains" ]; then
      TOOLCHAINS="$candidate/toolchains"
      break
    fi
    if [ -n "$candidate" ] && [ -d "$candidate/llvm/prebuilt" ]; then
      TOOLCHAINS="$candidate"
      break
    fi
  done
fi
if [ -z "$TOOLCHAINS" ] || [ ! -d "$TOOLCHAINS/llvm/prebuilt" ]; then
  echo "找不到 NDK toolchains 目录（ANDROID_HOME=${ANDROID_HOME:-未设置}）" >&2
  ls -d "${ANDROID_HOME:-}"/ndk/* 2>/dev/null >&2 || true
  exit 1
fi
echo "  ndk=$TOOLCHAINS"
HOST_TAG=${KOREPLAY_NDK_HOST_TAG:-}
if [ -z "$HOST_TAG" ]; then
  HOST_TAG=$(ls "$TOOLCHAINS/llvm/prebuilt" | head -n 1)
fi
NDK="$TOOLCHAINS/llvm/prebuilt/$HOST_TAG"
MATERIAL=$ROOT/app-mobile/build/generated/mobileguard
CPP=$ROOT/app-mobile/src/main/cpp
CLANG=$OLLVM/bin/clang-14
chmod +x "$CLANG"

# 工具链自带的运行时（builtins / unwind）来自 NDK，拷进工具链的 resource dir
# NDK 版本不同，clang 的 resource 目录名也不同（17 / 20 …），按实际存在的取
RUNTIME=$(ls -d "$NDK"/lib/clang/*/lib/linux 2>/dev/null | sort -V | tail -n 1 || true)
if [ -z "$RUNTIME" ] || [ ! -d "$RUNTIME" ]; then
  echo "NDK 里找不到 clang 运行时目录：$NDK/lib/clang/*/lib/linux" >&2
  exit 1
fi
echo "  runtime=$RUNTIME"
DEST=$OLLVM/lib/clang/14.0.6/lib/linux
mkdir -p "$DEST/aarch64" "$DEST/arm"
for file in libclang_rt.builtins-aarch64-android.a libclang_rt.builtins-arm-android.a libunwind.a; do
  if [ -f "$RUNTIME/$file" ]; then cp -f "$RUNTIME/$file" "$DEST/"; fi
done
for arch in aarch64 arm; do
  if [ -f "$RUNTIME/$arch/libunwind.a" ]; then cp -f "$RUNTIME/$arch/libunwind.a" "$DEST/$arch/"; fi
done

COMMON="-fPIC -O2 -fvisibility=hidden -fvisibility-inlines-hidden -std=c++17 -fno-exceptions -fno-rtti -nostdinc++"
# TV 单独包：KOREPLAY_TV_PACKAGE=1 时 guard 校验认 .tv 包名；缓存键含 COMMON，不会串包
if [ "${KOREPLAY_TV_PACKAGE:-0}" = "1" ]; then COMMON="$COMMON -DKOREPLAY_TV_PACKAGE=1"; fi
FLAGS="-mllvm -passes=sub,mba"

# 缓存键：参与编译与材料生成的输入 + 工具链版本
for header in guard_wb.h guard_material.h; do
  if [ ! -f "$MATERIAL/$header" ]; then
    echo "缺少 $MATERIAL/$header：需要先跑一次 Gradle 配置（./gradlew :app-mobile:tasks）" >&2
    exit 1
  fi
done
TOOLCHAIN_ID=$("$CLANG" --version | head -n 1)
KEY=$({
  printf '%s\n' "$TOOLCHAIN_ID" "$COMMON" "$FLAGS"
  cat "$0" "$CPP"/*.cpp "$CPP"/*.h "$CPP/guard.map" "$MATERIAL/guard_wb.h" "$MATERIAL/guard_material.h"
} | sha256sum | cut -c1-32)
CACHE=$ROOT/build/ollvm-cache/$KEY
printf 'toolchain=%s\nkey=%s\n' "$TOOLCHAIN_ID" "$KEY" | sed 's/^/  /'

build() {
  local abi="$1" triple="$2" libdir="$3"
  local out=$ROOT/app-mobile/src/main/jniLibs/$abi/libmobile_guard.so
  mkdir -p "$(dirname "$out")"
  if [ -f "$CACHE/$abi/libmobile_guard.so" ]; then
    cp -f "$CACHE/$abi/libmobile_guard.so" "$out"
    echo "cached  $abi: $(stat -c %s "$out") bytes"
    return
  fi
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -I "$MATERIAL" $COMMON $FLAGS \
    -ffile-prefix-map="$ROOT"=. -c "$CPP/mobile_guard.cpp" -o "/tmp/guard_$abi.o"
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -I "$MATERIAL" $COMMON \
    -ffile-prefix-map="$ROOT"=. -c "$CPP/guard_cipher.cpp" -o "/tmp/cipher_$abi.o"
  "$CLANG" --target="$triple" --sysroot="$NDK/sysroot" -shared -fuse-ld=lld \
    -Wl,-soname,libmobile_guard.so -Wl,--build-id=none -Wl,--exclude-libs,ALL \
    -Wl,--version-script="$CPP/guard.map" \
    -L "$NDK/sysroot/usr/lib/$libdir/26" -L "$NDK/sysroot/usr/lib/$libdir" \
    "$NDK/sysroot/usr/lib/$libdir/libc++_static.a" \
    -Wl,--start-group "$NDK/sysroot/usr/lib/$libdir/libc++abi.a" -Wl,--end-group \
    "/tmp/guard_$abi.o" "/tmp/cipher_$abi.o" -o "$out"
  mkdir -p "$CACHE/$abi"
  cp -f "$out" "$CACHE/$abi/libmobile_guard.so"
  echo "built   $abi: $(stat -c %s "$out") bytes"
}

TARGETS=${1:-${KOREPLAY_GUARD_ABIS:-arm64-v8a,armeabi-v7a}}
case "$TARGETS" in
  all|both) TARGETS=arm64-v8a,armeabi-v7a ;;
esac
IFS=',' read -r -a WANTED <<< "$TARGETS"
for abi in "${WANTED[@]}"; do
  abi=$(echo "$abi" | tr -d ' ')
  case "$abi" in
    arm64-v8a) build arm64-v8a aarch64-linux-android26 aarch64-linux-android ;;
    armeabi-v7a) build armeabi-v7a armv7a-linux-androideabi26 arm-linux-androideabi ;;
    '') ;;
    *) echo "未知 ABI: $abi（可选 arm64-v8a / armeabi-v7a）" >&2; exit 2 ;;
  esac
done
