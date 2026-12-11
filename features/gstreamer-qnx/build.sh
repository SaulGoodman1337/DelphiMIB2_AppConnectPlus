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
export CFLAGS="-marm -O2 -fPIC -D_QNX_SOURCE -include $HERE/stub/qnx_null.h -I$PREFIX/include"
export CXXFLAGS="-marm -O2 -fPIC -D_QNX_SOURCE -I$PREFIX/include"
export CPPFLAGS="-D_QNX_SOURCE -I$PREFIX/include"
export LDFLAGS="-L$PREFIX/lib"
export PKG_CONFIG_LIBDIR=$PREFIX/lib/pkgconfig PKG_CONFIG_PATH= PKG_CONFIG="pkg-config --static"
export PATH=$PREFIX/bin:$PATH

# Quellen: URL + feste SHA256 (ermittelt im ersten Lauf 07.12.2026, GLib gegen Ubuntu-orig-Tarball gegengeprueft)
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
# make mit -k: sammelt ALLE Compilerfehler eines Laufs, damit pro CI-Lauf mehrere Portierungsprobleme sichtbar werden.
mk() {
	local err=$1; shift
	if ! make -k -j"$JOBS" "$@" >/dev/null 2>"$err"; then
		echo "----- make $* fehlgeschlagen, alle Fehler: -----"
		grep -E 'error:|Error [0-9]|undefined reference|No rule' "$err" | sort -u | head -n 150
		# Python-Fehler der Host-Skripte (z. B. gdbus-codegen) mit Kontext zeigen
		grep -B3 -A12 -E 'Traceback|ModuleNotFoundError|SyntaxError' "$err" | head -n 60 || true
		exit 1
	fi
}
fail_log() { echo "----- config.log (Ende) -----"; tail -n 80 config.log 2>/dev/null || true; exit 1; }

V_ICONV=1.17; V_FFI=3.3; V_GLIB=2.56.4; V_GST=1.16.3
fetch https://ftp.gnu.org/pub/gnu/libiconv/libiconv-$V_ICONV.tar.gz 8f74213b56238c85a50a5329f77e06198771e70dd9a739779f4c02f65d971313
fetch https://github.com/libffi/libffi/releases/download/v$V_FFI/libffi-$V_FFI.tar.gz 72fba7922703ddfa7a028d513ac15a85c8d54c8d67f55fa5a4802885dc652056
fetch https://download.gnome.org/sources/glib/2.56/glib-$V_GLIB.tar.xz 27f703d125efb07f8a743666b580df0b4095c59fc8750e8890132c91d437504c
declare -A SHA_GST=(
	[gstreamer]=692f037968e454e508b0f71d9674e2e26c78475021407fcf8193b1c7e59543c7
	[gst-plugins-base]=9f02678b0bbbcc9eff107d3bd89d83ce92fec2154cd607c7c8bd34dc7fee491c
	[gst-plugins-bad]=84efe57011658f0a53a5d5b20f64ef109f5105dccb0808c21e069e946673514d
)
for m in gstreamer gst-plugins-base gst-plugins-bad; do
	fetch https://gstreamer.freedesktop.org/src/$m/$m-$V_GST.tar.xz "${SHA_GST[$m]}"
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

step "__sync_*_4 fuer ARMv7 (ldrex/strex)"
# Ohne diese Funktionen findet GLib keine lock-freien Atomics und nimmt fuer jedes g_atomic_* eine globale Mutex.
$CC -marm -c "$HERE/stub/qnx_sync.S" -o "$WORK/qnx_sync.o"
$AR rcs "$PREFIX/lib/libqnxsync.a" "$WORK/qnx_sync.o"
ntoarmv7-nm "$PREFIX/lib/libqnxsync.a" | grep ' T ' | wc -l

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
LIBS="-lqnxsync -lintl -liconv -lsocket" ./configure --host=$HOST --prefix="$PREFIX" --cache-file=qnx.cache \
	--enable-static --disable-shared --with-pcre=internal --with-libiconv=gnu \
	--disable-libmount --disable-selinux --disable-fam --disable-xattr --disable-dtrace --disable-systemtap \
	--disable-gtk-doc --disable-man --disable-installed-tests --disable-always-build-tests \
	--disable-compile-warnings || fail_log
grep -q 'define G_ATOMIC_LOCK_FREE' glib/glibconfig.h && echo "GLib: lock-freie Atomics aktiv" || { echo "GLib: G_ATOMIC_LOCK_FREE fehlt"; exit 1; }
mk "$WORK/glib-make.err"
# automake-py-compile nutzt das in Python 3.12 entfernte Modul imp; Bytecode der Host-Skripte wird nicht gebraucht.
printf '#!/bin/sh\nexit 0\n' > py-compile
make install >/dev/null

GSTCOMMON="--host=$HOST --prefix=$PREFIX --enable-static --disable-shared --disable-nls --disable-gtk-doc
	--disable-introspection --disable-examples --disable-tests --disable-benchmarks --disable-valgrind
	--disable-debug --enable-static-plugins"

step "GStreamer $V_GST"
cd "$SRC/gstreamer-$V_GST"; apply_patches gstreamer
LIBS="-lqnxsync -lintl -liconv -lsocket" ./configure $GSTCOMMON --disable-check --disable-tools \
	--without-unwind --without-dw --with-ptp-helper-permissions=none || fail_log
for d in gst libs/gst/base plugins/elements pkgconfig; do
	mk "$WORK/gst-make.err" -C $d
	make -C $d install >/dev/null
done

step "gst-plugins-base $V_GST"
cd "$SRC/gst-plugins-base-$V_GST"; apply_patches gst-plugins-base
LIBS="-lqnxsync -lintl -liconv -lsocket" ./configure $GSTCOMMON --disable-external --disable-orc --disable-gl --disable-x --disable-xvideo \
	--disable-xshm --disable-alsa --disable-cdparanoia --disable-libvisual --disable-ogg --disable-opus --disable-pango \
	--disable-theora --disable-vorbis --disable-iso-codes \
	--with-plugins=app,typefind,videotestsrc,videoconvert,audioconvert,audiotestsrc || fail_log
mk "$WORK/base-make.err"
make install >/dev/null

step "gst-plugins-bad $V_GST (nur videoparsers)"
cd "$SRC/gst-plugins-bad-$V_GST"; apply_patches gst-plugins-bad
# Bug in 1.16 autotools: mit --disable-external werden die Conditionals USE_WPE/USE_CAIRO nie definiert -> vorbelegen (aus).
USE_WPE_TRUE='#' USE_WPE_FALSE='' USE_CAIRO_TRUE='#' USE_CAIRO_FALSE='' \
LIBS="-lqnxsync -lintl -liconv -lsocket" ./configure $GSTCOMMON --disable-external --disable-orc --disable-gl --disable-wayland \
	--disable-x11 --disable-vulkan --with-plugins=videoparsers || fail_log
for d in gst-libs/gst/codecparsers gst/videoparsers pkgconfig; do
	mk "$WORK/bad-make.err" -C $d
	make -C $d install >/dev/null
done

step "gstprobe"
PL=$PREFIX/lib/gstreamer-1.0
$CC $CFLAGS $(pkg-config --cflags gstreamer-app-1.0) -c "$HERE/probe/gstprobe.c" -o "$WORK/gstprobe.o"
$CC -marm -o "$OUT/gstprobe" "$WORK/gstprobe.o" \
	$PL/libgstcoreelements.a $PL/libgstapp.a $PL/libgsttypefindfunctions.a $PL/libgstvideotestsrc.a \
	$PL/libgstvideoconvert.a $PL/libgstaudioconvert.a $PL/libgstaudiotestsrc.a $PL/libgstvideoparsersbad.a \
	-L"$PREFIX/lib" -lgstcodecparsers-1.0 -lgstpbutils-1.0 -lgstvideo-1.0 -lgstaudio-1.0 -lgsttag-1.0 \
	$(pkg-config --libs gstreamer-app-1.0 gstreamer-base-1.0 gio-2.0 gmodule-2.0) -lz -lffi -liconv -lintl -lqnxsync -lsocket -lm
ntoarmv7-readelf -h "$OUT/gstprobe" | grep -E 'Machine|Flags'
ntoarmv7-readelf -d "$OUT/gstprobe" | grep NEEDED || true
cp "$OUT/gstprobe" "$OUT/gstprobe.debug"; $STRIP "$OUT/gstprobe"
ls -l "$OUT"
sha256sum "$OUT"/gstprobe*
