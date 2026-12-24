#!/usr/bin/env bash
# Builds the pinned Mornye Rust backend (v5.5.5) and stages Android libraries
# plus UniFFI Kotlin bindings for the Meloa app.
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUST_BACKEND_DIR="$REPO_ROOT/rust_backend"
PLATFORM="${1:-android}"

case "$PLATFORM" in
  host|android) ;;
  *) echo "Usage: bash scripts/build_native.sh [host|android]" >&2; exit 1 ;;
esac

cd "$RUST_BACKEND_DIR"
export CARGO_TARGET_DIR="$RUST_BACKEND_DIR/target"

# Trim unused SQLite subsystems while keeping FTS5/trigram, JSON1 and WAL.
BUNDLED_SQLITE_FLAGS="-USQLITE_ENABLE_FTS3 -USQLITE_ENABLE_FTS3_PARENTHESIS -USQLITE_ENABLE_RTREE -USQLITE_ENABLE_MATH_FUNCTIONS -DSQLITE_OMIT_LOAD_EXTENSION -DSQLITE_OMIT_DEPRECATED -DSQLITE_OMIT_UTF16 -DSQLITE_OMIT_GET_TABLE -DSQLITE_OMIT_SHARED_CACHE -DSQLITE_OMIT_COMPLETE -DSQLITE_OMIT_TCL_VARIABLE"
export LIBSQLITE3_FLAGS="${LIBSQLITE3_FLAGS:-} $BUNDLED_SQLITE_FLAGS"

case "$(uname -s)" in
  Darwin) HOST_LIBRARY="$CARGO_TARGET_DIR/release/libmornye_mobile.dylib" ;;
  Linux) HOST_LIBRARY="$CARGO_TARGET_DIR/release/libmornye_mobile.so" ;;
  *) echo "Error: build this on macOS or Linux." >&2; exit 1 ;;
esac

# Build the mobile library separately from bindgen so CLI features never leak
# into the shipped library through workspace feature unification.
cargo build --locked --release -p mornye-mobile

cargo run --locked -p mornye-bindgen -- generate \
  --library "$HOST_LIBRARY" \
  --language kotlin \
  --out-dir "$CARGO_TARGET_DIR/bindings/kotlin" \
  --no-format

if [[ "$PLATFORM" == "android" ]]; then
  if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    echo "Error: set ANDROID_NDK_HOME to Android NDK 30.0.16248370." >&2
    exit 1
  fi
  case "$(uname -s)" in
    Darwin) NDK_HOST="darwin-x86_64" ;;
    Linux) NDK_HOST="linux-x86_64" ;;
  esac
  NDK_BIN="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$NDK_HOST/bin"
  NDK_SYSROOT="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$NDK_HOST/sysroot"

  export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK_BIN/aarch64-linux-android24-clang"
  export CC_aarch64_linux_android="$CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER"
  export AR_aarch64_linux_android="$NDK_BIN/llvm-ar"
  export BINDGEN_EXTRA_CLANG_ARGS_aarch64_linux_android="--sysroot=\"$NDK_SYSROOT\" --target=aarch64-linux-android24"

  export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER="$NDK_BIN/armv7a-linux-androideabi24-clang"
  export CC_armv7_linux_androideabi="$CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER"
  export AR_armv7_linux_androideabi="$NDK_BIN/llvm-ar"
  export BINDGEN_EXTRA_CLANG_ARGS_armv7_linux_androideabi="--sysroot=\"$NDK_SYSROOT\" --target=armv7a-linux-androideabi24"

  for linker in "$NDK_BIN/aarch64-linux-android24-clang" "$NDK_BIN/armv7a-linux-androideabi24-clang"; do
    if [[ ! -x "$linker" ]]; then
      echo "Error: Android API 24 linker was not found: $linker" >&2
      exit 1
    fi
  done

  rustup target add aarch64-linux-android armv7-linux-androideabi
  export CFLAGS_aarch64_linux_android="${CFLAGS_aarch64_linux_android:-} -fvisibility=hidden -ffunction-sections -fdata-sections"
  export CFLAGS_armv7_linux_androideabi="${CFLAGS_armv7_linux_androideabi:-} -fvisibility=hidden -ffunction-sections -fdata-sections"

  # 16 KB page alignment, APS2 dynamic relocations for API 24+, and safe ICF.
  cargo rustc --locked --release -p mornye-mobile --lib --target aarch64-linux-android -- \
    -C link-arg=-Wl,-z,max-page-size=16384 \
    -C link-arg=-Wl,--pack-dyn-relocs=android \
    -C link-arg=-Wl,--icf=safe
  cargo rustc --locked --release -p mornye-mobile --lib --target armv7-linux-androideabi -- \
    -C link-arg=-Wl,-z,max-page-size=16384 \
    -C link-arg=-Wl,--pack-dyn-relocs=android \
    -C link-arg=-Wl,--icf=safe

  mkdir -p "$CARGO_TARGET_DIR/android/jniLibs/arm64-v8a" \
    "$CARGO_TARGET_DIR/android/jniLibs/armeabi-v7a"
  cp "$CARGO_TARGET_DIR/aarch64-linux-android/release/libmornye_mobile.so" \
    "$CARGO_TARGET_DIR/android/jniLibs/arm64-v8a/"
  cp "$CARGO_TARGET_DIR/armv7-linux-androideabi/release/libmornye_mobile.so" \
    "$CARGO_TARGET_DIR/android/jniLibs/armeabi-v7a/"
fi

echo "Native backend staged in $CARGO_TARGET_DIR"
