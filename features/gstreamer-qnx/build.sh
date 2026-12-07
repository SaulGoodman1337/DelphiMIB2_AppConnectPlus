#!/bin/bash
# Baut GLib + GStreamer 1.16 (letzte autotools-Linie) statisch fuer QNX 6.5 armv7 (Delphi MIB2) und die Probe gstprobe.
# Aufruf: build.sh <arbeitsverzeichnis> <ausgabeverzeichnis>
# Voraussetzung: QNX_HOST/QNX_TARGET gesetzt, ntoarmv7-* im PATH (siehe .github/workflows/gst-qnx.yml).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=$(mkdir -p "$1" && cd "$1" && pwd)
OUT=$(mkdir -p "$2" && cd "$2" && pwd)
PREFIX=$WORK/prefix
SRC=$WORK/src
mkdir -p "$PREFIX/include" "$PREFIX/lib" "$SRC"
JOBS=$(nproc)

HOST=arm-unknown-nto-qnx6.5.0eabi
export CC=ntoarmv7-gcc CXX=ntoarmv7-g++ AR=ntoarmv7-ar RANLIB=ntoarmv7-ranlib STRIP=ntoarmv7-strip NM=ntoarmv7-nm LD=ntoarmv7-ld
# Immer -marm: Thumb-Code fuehrt auf dem Radio zu SIGILL (Befund 30.11.2026).
export CFLAGS="-marm -O2 -fPIC -D_QNX_SOURCE -I$PREFIX/include"
export CXXFLAGS="$CFLAGS"
export CPPFLAGS="-D_QNX_SOURCE -I$PREFIX/include"
export LDFLAGS="-L$PREFIX/lib"
export PKG_CONFIG_LIBDIR=$PREFIX/lib/pkgconfig PKG_CONFIG_PATH= PKG_CONFIG="pkg-config --static"
export PATH=$PREFIX/bin:$PATH

# Quellen: Version, URL, SHA256 (leer = nur ausgeben, beim ersten Lauf ermittelt)
fetch() {
	local url=$1 want=$2 f
	f=$SRC/$(basename "$url")
	[ -f "$f" ] || curl -fsSL --retry 4 -o "$f" "$url"
	local got
	got=$(sha256sum "$f" | cut -c1-64)
	echo "quelle $(basename "$f") sha256=$got"
	if [ -n "$want" ] && [ "$got" != "$want" ]; then echo "SHA256 falsch fuer $f" >&2; exit 1; fi
	tar xf "$f" -C "$SRC"
}

step() { echo; echo "===== $* ====="; }
fail_log() { echo "----- config.log (Ende) -----"; tail -n 80 config.log 2>/dev/null || true; exit 1; }

V_ICONV=1.17; V_FFI=3.3; V_GLIB=2.56.4; V_GST=1.16.3
fetch https://ftp.gnu.org/pub/gnu/libiconv/libiconv-$V_ICONV.tar.gz "${SHA_ICONV:-}"
fetch https://github.com/libffi/libffi/releases/download/v$V_FFI/libffi-$V_FFI.tar.gz "${SHA_FFI:-}"
fetch https://download.gnome.org/sources/glib/2.56/glib-$V_GLIB.tar.xz "${SHA_GLIB:-}"
for m in gstreamer gst-plugins-base gst-plugins-bad; do
	fetch https://gstreamer.freedesktop.org/src/$m/$m-$V_GST.tar.xz ""
done

apply_patches() { # $1 = Paketname, Patches unter patches/<name>/*.patch
	local d=$HERE/patches/$1 p
	[ -d "$d" ] || return 0
	for p in "$d"/*.patch; do [ -f "$p" ] && { echo "patch $p"; patch -p1 < "$p"; }; done
}

step "libintl-Stub"
cp "$HERE/stub/libintl.h" "$PREFIX/include/"
$CC $CFLAGS -c "$HERE/stub/libintl.c" -o "$WORK/libintl.o"
$AR rcs "$PREFIX/lib/libintl.a" "$WORK/libintl.o"

step "libiconv $V_ICONV"
cd "$SRC/libiconv-$V_ICONV"; apply_patches libiconv
./configure --host=$HOST --prefix="$PREFIX" --enable-static --disable-shared --disable-nls || fail_log
make -j"$JOBS" >/dev/null && make install >/dev/null

step "libffi $V_FFI"
cd "$SRC/libffi-$V_FFI"; apply_patches libffi
./configure --host=$HOST --prefix="$PREFIX" --enable-static --disable-shared --disable-docs || fail_log
make -j"$JOBS" >/dev/null && make install >/dev/null
# libffi 3.3 legt Header unter lib/libffi-*/include ab
cp -f "$PREFIX"/lib/libffi-*/include/*.h "$PREFIX/include/" 2>/dev/null || true

step "GLib $V_GLIB"
cd "$SRC/glib-$V_GLIB"; apply_patches glib
cat > qnx.cache <<C
glib_cv_stack_grows=no
glib_cv_uscore=no
ac_cv_func_posix_getpwuid_r=yes
ac_cv_func_posix_getgrgid_r=yes
glib_cv_have_qsort_r=no
ac_cv_func_qsort_r=no
C
LIBS="-lintl -liconv -lsocket" ./configure --host=$HOST --prefix="$PREFIX" --cache-file=qnx.cache \
	--enable-static --disable-shared --with-pcre=internal --with-libiconv=gnu \
	--disable-libmount --disable-selinux --disable-fam --disable-xattr --disable-dtrace --disable-systemtap \
	--disable-gtk-doc --disable-man --disable-installed-tests --disable-always-build-tests \
	--disable-compile-warnings || fail_log
make -j"$JOBS" >/dev/null 2>"$WORK/glib-make.err" || { tail -n 60 "$WORK/glib-make.err"; exit 1; }
make install >/dev/null

GSTCOMMON="--host=$HOST --prefix=$PREFIX --enable-static --disable-shared --disable-nls --disable-gtk-doc
	--disable-introspection --disable-examples --disable-tests --disable-benchmarks --disable-valgrind
	--disable-debug --enable-static-plugins"

step "GStreamer $V_GST"
cd "$SRC/gstreamer-$V_GST"; apply_patches gstreamer
LIBS="-lintl -liconv -lsocket" ./configure $GSTCOMMON --disable-check --disable-tools \
	--without-unwind --without-dw --with-ptp-helper-permissions=none || fail_log
for d in gst libs/gst/base plugins/elements pkgconfig; do
	make -C $d -j"$JOBS" >/dev/null 2>"$WORK/gst-make.err" || { echo "make $d"; tail -n 60 "$WORK/gst-make.err"; exit 1; }
	make -C $d install >/dev/null
done

step "gst-plugins-base $V_GST"
cd "$SRC/gst-plugins-base-$V_GST"; apply_patches gst-plugins-base
LIBS="-lintl -liconv -lsocket" ./configure $GSTCOMMON --disable-external --disable-orc --disable-gl --disable-x --disable-xvideo \
	--disable-xshm --disable-alsa --disable-cdparanoia --disable-libvisual --disable-ogg --disable-opus --disable-pango \
	--disable-theora --disable-vorbis --disable-iso-codes \
	--with-plugins=app,typefind,videotestsrc,videoconvert,audioconvert,audiotestsrc || fail_log
make -j"$JOBS" >/dev/null 2>"$WORK/base-make.err" || { tail -n 60 "$WORK/base-make.err"; exit 1; }
make install >/dev/null

step "gst-plugins-bad $V_GST (nur videoparsers)"
cd "$SRC/gst-plugins-bad-$V_GST"; apply_patches gst-plugins-bad
LIBS="-lintl -liconv -lsocket" ./configure $GSTCOMMON --disable-external --disable-orc --disable-gl --disable-wayland \
	--disable-x11 --disable-vulkan --with-plugins=videoparsers || fail_log
for d in gst-libs/gst/codecparsers gst/videoparsers pkgconfig; do
	make -C $d -j"$JOBS" >/dev/null 2>"$WORK/bad-make.err" || { echo "make $d"; tail -n 60 "$WORK/bad-make.err"; exit 1; }
	make -C $d install >/dev/null
done

step "gstprobe"
PL=$PREFIX/lib/gstreamer-1.0
$CC $CFLAGS $(pkg-config --cflags gstreamer-app-1.0) -c "$HERE/probe/gstprobe.c" -o "$WORK/gstprobe.o"
$CC -marm -o "$OUT/gstprobe" "$WORK/gstprobe.o" \
	$PL/libgstcoreelements.a $PL/libgstapp.a $PL/libgsttypefindfunctions.a $PL/libgstvideotestsrc.a \
	$PL/libgstvideoconvert.a $PL/libgstaudioconvert.a $PL/libgstaudiotestsrc.a $PL/libgstvideoparsersbad.a \
	-L"$PREFIX/lib" -lgstcodecparsers-1.0 -lgstpbutils-1.0 -lgstvideo-1.0 -lgstaudio-1.0 -lgsttag-1.0 \
	$(pkg-config --libs gstreamer-app-1.0 gstreamer-base-1.0 gio-2.0 gmodule-2.0) -lz -lffi -liconv -lintl -lsocket -lm
ntoarmv7-readelf -h "$OUT/gstprobe" | grep -E 'Machine|Flags'
ntoarmv7-readelf -d "$OUT/gstprobe" | grep NEEDED || true
cp "$OUT/gstprobe" "$OUT/gstprobe.debug"; $STRIP "$OUT/gstprobe"
ls -l "$OUT"
sha256sum "$OUT"/gstprobe*
