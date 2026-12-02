#!/bin/sh
# Baut dav1d 0.9.2, FFmpeg 4.4.2 (H.264/HEVC/VP9 + libdav1d, Matroska) und
# vbench fuer QNX 6.5 ARMv7 mit ntoarmv7-gcc 4.4.2. Alles ARM (-marm).
# Erwartet QNX_HOST und QNX_TARGET, ntoarmv7-gcc im PATH, meson und ninja.
# Quellen: ffmpeg_4.4.2.orig.tar.xz und dav1d_0.9.2.orig.tar.xz (Ubuntu-Archiv).
# Aufruf: build-qnx.sh <ffmpeg-src> <dav1d-src> <out>
set -e
FF=${1:?ffmpeg source dir}; DAV=${2:?dav1d source dir}; OUT=${3:?output dir}
HERE=$(cd "$(dirname "$0")" && pwd)
ARCH="-marm -march=armv7-a -mfpu=neon -mfloat-abi=softfp"

# 1. Quellen an GCC 4.4.2 anpassen (einmalig)
if [ ! -f "$DAV/.gcc44" ]; then
    (cd "$DAV" && patch -p1 < "$HERE/dav1d-0.9.2-gcc44.patch" && touch .gcc44)
    python3 "$HERE/strip-neon-align.py" "$DAV"/src/arm/32/*.S \
        "$FF"/libavcodec/arm/*.S "$FF"/libavutil/arm/*.S
fi

# 2. dav1d
mkdir -p "$OUT"
cat > "$OUT/cross.txt" <<EOF
[binaries]
c = 'ntoarmv7-gcc'
ar = 'ntoarmv7-ar'
strip = 'ntoarmv7-strip'
[built-in options]
c_args = ['-marm','-march=armv7-a','-mfpu=neon','-mfloat-abi=softfp','-D_QNX_SOURCE','-D__ARM_NEON=1','-fno-tree-vectorize','-D__builtin_unreachable()=((void)0)','-I$HERE/compat']
c_link_args = ['-marm']
[host_machine]
system = 'qnx'
cpu_family = 'arm'
cpu = 'armv7'
endian = 'little'
EOF
meson setup "$OUT/dav1d" "$DAV" --cross-file "$OUT/cross.txt" --default-library=static \
    --buildtype=release -Dc_std=gnu99 -Denable_tools=false -Denable_tests=false \
    -Dbitdepths=8 -Denable_asm=true --prefix="$OUT/dav1d-inst"
ninja -C "$OUT/dav1d" install

# 3. FFmpeg
mkdir -p "$OUT/ffmpeg" && cd "$OUT/ffmpeg"
PKG_CONFIG_LIBDIR="$OUT/dav1d-inst/lib/pkgconfig" "$FF/configure" --prefix="$OUT/ffmpeg-inst" \
  --enable-cross-compile --target-os=qnx --arch=arm --cpu=armv7-a \
  --cross-prefix=ntoarmv7- --cc=ntoarmv7-gcc --pkg-config=pkg-config --pkg-config-flags=--static \
  --extra-cflags="$ARCH -mtune=cortex-a9 -O2" --extra-ldflags="-marm" --disable-thumb --enable-neon \
  --disable-everything --disable-programs --disable-doc --disable-avdevice \
  --disable-swscale --disable-swresample --disable-avfilter --disable-postproc \
  --disable-network --disable-autodetect --disable-shared --enable-static \
  --enable-libdav1d --enable-decoder=h264,hevc,vp9,libdav1d \
  --enable-parser=h264,hevc,vp9,av1 --enable-demuxer=matroska --enable-protocol=file
sed -i 's/ -pthread//g' ffbuild/config.mak   # ntoarmv7-gcc kennt -pthread nicht
make -j4 install

# 4. vbench (libm statisch, nur libc.so.3 zur Laufzeit)
ntoarmv7-gcc $ARCH -O2 -o "$OUT/vbench" "$HERE/vbench.c" -I"$OUT/ffmpeg-inst/include" \
  -L"$OUT/ffmpeg-inst/lib" -L"$OUT/dav1d-inst/lib" -lavformat -lavcodec -lavutil -ldav1d \
  -Wl,-Bstatic -lm -Wl,-Bdynamic
ntoarmv7-strip "$OUT/vbench"
