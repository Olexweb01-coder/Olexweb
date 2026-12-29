#!/bin/bash
# The encryption hook (app/src/main/cpp/seal.cpp) driven the way the call library drives it, on each kind of phone
# processor: 64-bit ARM with the library's relative tables of functions (most phones, the Redmi included), 32-bit ARM
# and x86_64. lib.cpp stands in for the library, main.cpp for Java. ARM runs on qemu (qemu-user-static).
# nat.c does the same for recordings (MP3, LAME) and background blur (seg.c with the app's own model).
# Usage: meet-app/tools/abi/run.sh [path to seal.cpp]   Needs the Android NDK (ANDROID_NDK or the SDK's ndk/27.2.12479018).
set -e
D="$(cd "$(dirname "$0")" && pwd)"; SEAL="${1:-$D/../../app/src/main/cpp/seal.cpp}"
NDK="${ANDROID_NDK:-${ANDROID_HOME:-/opt/asdk}/ndk/27.2.12479018}"; B="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
T="$(mktemp -d)"; F="-static -O1 -fno-rtti -fno-exceptions"
"$B/aarch64-linux-android29-clang++" $F -fexperimental-relative-c++-abi-vtables -c "$D/lib.cpp" -o "$T/lib64.o"
"$B/aarch64-linux-android29-clang++" $F -c "$SEAL" -o "$T/seal64.o"
"$B/aarch64-linux-android29-clang++" $F "$D/main.cpp" "$T/lib64.o" "$T/seal64.o" -o "$T/arm64"
"$B/armv7a-linux-androideabi29-clang++" $F "$D/main.cpp" "$D/lib.cpp" "$SEAL" -o "$T/arm32"
"$B/x86_64-linux-android29-clang++" $F "$D/main.cpp" "$D/lib.cpp" "$SEAL" -o "$T/x64"
C="$D/../../app/src/main/cpp"; L="-w -I$C/lame -DSTDC_HEADERS -DHAVE_STDINT_H -DHAVE_LIMITS_H -DHAVE_STRING_H -DHAVE_STDLIB_H -DHAVE_ERRNO_H -Dieee754_float32_t=float"
for t in aarch64-linux-android29 armv7a-linux-androideabi29 x86_64-linux-android29; do
  "$B/$t-clang" -static -O2 $L "$D/nat.c" "$C/mp3.c" "$C/seg.c" "$C"/lame/*.c -lm -o "$T/nat-$t"; done
M="$D/../../app/src/main/assets/seg.bin"
fail=0
echo "64-bit ARM (relative tables, like the phones' call library):"; qemu-aarch64-static "$T/arm64" || fail=1
echo "32-bit ARM:"; qemu-arm-static "$T/arm32" || fail=1
echo "x86_64:"; "$T/x64" || fail=1
echo "Recording and blur, 64-bit ARM:"; qemu-aarch64-static "$T/nat-aarch64-linux-android29" "$M" "$T/a.mp3" "$T/a.k" || fail=1
echo "Recording and blur, 32-bit ARM:"; qemu-arm-static "$T/nat-armv7a-linux-androideabi29" "$M" "$T/b.mp3" "$T/b.k" || fail=1
echo "Recording and blur, x86_64:"; "$T/nat-x86_64-linux-android29" "$M" "$T/c.mp3" "$T/c.k" || fail=1
cmp -s "$T/a.k" "$T/c.k" || python3 -c "import struct,sys;r=lambda f:struct.unpack('65536f',open(f,'rb').read());d=max(abs(x-y) for x,y in zip(r(sys.argv[1]),r(sys.argv[2])));print('blur 64-bit ARM vs x86_64 largest difference %.5f'%d);sys.exit(d>0.01)" "$T/a.k" "$T/c.k" || fail=1
rm -rf "$T"; exit $fail
