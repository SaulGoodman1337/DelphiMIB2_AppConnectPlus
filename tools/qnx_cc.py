#!/usr/bin/env python3
"""Standard compiler driver for QNX 6.5.0 armle-v7 builds in this project.

Calls ntoarmv7-gcc from the owner's SDP 6.5.0 (GCC 4.4.2, Binutils 2.19.1) with
the flags of $QNX_HOST/etc/qcc/gcc/4.4.2/gcc_ntoarmv7le*.conf, i.e. what
`qcc -Vgcc_ntoarmv7le[_cpp-ne|_cpp]` would pass. Owner decision 2026-11-30:
this is the project's build path; qcc itself is not required.

Usage (QNX_HOST/QNX_TARGET set, $QNX_HOST/usr/bin on PATH):
  qnx_cc.py [--lang c|cpp-ne|cpp] [--print-flags] <gcc arguments>
  --lang c       C (default), links libc.so.3
  --lang cpp-ne  C++ against Dinkum libcpp-ne.so.4 without exceptions (AndroidAuto, CarPlay)
  --lang cpp     C++ against Dinkum libcpp.so.4 with exceptions (libautoreceiver)
C++ sources need a .cpp/.cc/.cxx suffix. Compile-only (-c/-S/-E) invocations get no
link libraries. Never runs target code.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys

TRIPLE = 'arm-unknown-nto-qnx6.5.0eabi'
# cc_opt / as_opt of gcc_ntoarmv7le.conf
ARM_FLAGS = ['-march=armv7-a', '-mfpu=vfpv3-d16', '-mfloat-abi=softfp', '-mlittle-endian',
             '-Wa,-mfpu=vfpv3-d16']
# gcc_ntoarmv7le_cpp-ne++.conf / gcc_ntoarmv7le_cpp++.conf
CPP_FLAGS = {
    'cpp-ne': ['-fno-exceptions', '-fno-builtin', '-D_NO_EX', '-D__NO_INLINE__'],
    'cpp': ['-fno-builtin', '-D__NO_INLINE__'],
}
CPP_LIBS = {'cpp-ne': ['-lcpp-ne', '-lcxa', '-lm'], 'cpp': ['-lcpp', '-lcxa', '-lm']}


def env_dirs():
    out = {}
    for key in ('QNX_HOST', 'QNX_TARGET'):
        value = os.environ.get(key)
        if not value or not Path(value).is_dir():
            raise ValueError(f'{key} is unset or not a directory')
        out[key] = Path(value)
    return out


def cpp_includes(dirs):
    # The QNX GCC 4.4.2 driver ignores -nostdinc++ and would otherwise use the
    # GNU libstdc++ headers; reproduce qcc's cpp_stdinc/cpp_stdinc++ order.
    t, h = dirs['QNX_TARGET'], dirs['QNX_HOST']
    out = ['-nostdinc', '-nostdinc++']
    for d in (t/'usr'/'include'/'cpp'/'c', t/'usr'/'include'/'cpp', t/'usr'/'include',
              h/'usr'/'lib'/'gcc'/TRIPLE/'4.4.2'/'include'):
        out += ['-isystem', str(d)]
    return out


def command(args, lang='c', dirs=None, driver=None):
    """Return the full ntoarmv7-gcc command line for gcc-style args."""
    if lang not in ('c', 'cpp-ne', 'cpp'):
        raise ValueError(f'unknown --lang {lang}')
    driver = driver or shutil.which('ntoarmv7-gcc')
    if not driver:
        raise ValueError('ntoarmv7-gcc not on PATH; add $QNX_HOST/usr/bin')
    dirs = dirs or env_dirs()
    compile_only = any(a in ('-c', '-S', '-E') for a in args)
    cmd = [driver] + ARM_FLAGS
    if lang != 'c':
        cmd += CPP_FLAGS[lang] + cpp_includes(dirs)
    cmd += list(args)
    if lang != 'c' and not compile_only:
        cmd += CPP_LIBS[lang]  # after the objects; never the GNU libstdc++
    return cmd


def main(argv):
    lang, show, rest = 'c', False, []
    it = iter(argv)
    for a in it:
        if a == '--lang':
            lang = next(it, '')
        elif a.startswith('--lang='):
            lang = a.split('=', 1)[1]
        elif a == '--print-flags':
            show = True
        else:
            rest.append(a)
    try:
        cmd = command(rest, lang)
    except ValueError as e:
        print(f'ERROR: {e}', file=sys.stderr)
        return 1
    if show:
        print(subprocess.list2cmdline(cmd))
        return 0
    return subprocess.call(cmd)


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
