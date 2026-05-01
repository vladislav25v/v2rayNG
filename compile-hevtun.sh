#!/bin/bash
set -o errexit
set -o pipefail
set -o nounset
# Set magic variables for current file & dir
__dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
__file="${__dir}/$(basename "${BASH_SOURCE[0]}")"
__base="$(basename ${__file} .sh)"
__output_dir="${__dir}/V2rayNG/app/libs"
__abi="arm64-v8a"
__source_dir="${__dir}/hev-socks5-tunnel"
if [[ -z "${NDK_HOME:-}" || ! -d "${NDK_HOME}" ]]; then
  echo "Android NDK: NDK_HOME not found. please set env \$NDK_HOME"
  exit 1
fi
if [[ -x "${NDK_HOME}/ndk-build" ]]; then
  __ndk_build="${NDK_HOME}/ndk-build"
elif [[ -f "${NDK_HOME}/ndk-build.cmd" ]]; then
  __ndk_build="$(cygpath -m "${NDK_HOME}/ndk-build.cmd")"
else
  echo "Android NDK: ndk-build not found in ${NDK_HOME}"
  exit 1
fi
TMPDIR=$(mktemp -d)
clear_tmp () {
  rm -rf $TMPDIR
}
trap 'echo -e "Aborted, error $? in command: $BASH_COMMAND"; trap ERR; clear_tmp; exit 1' ERR INT

prepare_hev_source () {
  local src_dir="$1"
  local dst_dir="$2"
  local rev_id=""

  cp -a "$src_dir" "$dst_dir"
  rm -rf "$dst_dir/.git"

  rev_id="$(git -C "$src_dir" rev-parse --short HEAD 2>/dev/null || echo unknown)"
  printf '%s\n' "$rev_id" > "$TMPDIR/.rev-id"
  printf '%s\n' "$rev_id" > "$dst_dir/.rev-id"

  while IFS= read -r -d '' file; do
    local content=""
    content="$(tr -d '\r' < "$file")"
    if [[ "$content" =~ ^\.\.?/ ]]; then
      printf '#include "%s"\n' "$content" > "$file"
    fi
  done < <(find "$dst_dir" -type f -size -260c -print0)
}

#build hev-socks5-tunnel
mkdir -p "$TMPDIR/jni"
pushd "$TMPDIR"

echo 'include $(call all-subdir-makefiles)' > jni/Android.mk

prepare_hev_source "$__source_dir" "$TMPDIR/jni/hev-socks5-tunnel"

if [[ "${__ndk_build}" == *.cmd ]]; then
  cmd.exe //c "set APP_CFLAGS=-O3 -DPKGNAME=com/v2ray/ang/service&& set APP_LDFLAGS=-Wl,--build-id=none -Wl,--hash-style=gnu&& ${__ndk_build} NDK_PROJECT_PATH=. APP_BUILD_SCRIPT=jni/Android.mk APP_ABI=${__abi} APP_PLATFORM=android-24 NDK_LIBS_OUT=$(cygpath -w "$TMPDIR/libs") NDK_OUT=$(cygpath -w "$TMPDIR/obj")"
else
  "${__ndk_build}" \
      NDK_PROJECT_PATH=. \
      APP_BUILD_SCRIPT=jni/Android.mk \
      "APP_ABI=${__abi}" \
      APP_PLATFORM=android-24 \
      NDK_LIBS_OUT="$TMPDIR/libs" \
      NDK_OUT="$TMPDIR/obj" \
      "APP_CFLAGS=-O3 -DPKGNAME=com/v2ray/ang/service" \
      "APP_LDFLAGS=-Wl,--build-id=none -Wl,--hash-style=gnu"
fi

mkdir -p "$__output_dir/${__abi}"
cp -f "$TMPDIR/libs/${__abi}/libhev-socks5-tunnel.so" "$__output_dir/${__abi}/"

popd
rm -rf $TMPDIR
