#!/usr/bin/env python3
"""Local QNX SDK build gate. Never contacts a radio or executes target binaries.

Modes:
  gcc (default)  project build path (owner decision 2026-11-30): ntoarmv7-gcc from
                 SDP 6.5.0 via tools/qnx_cc.py, flags taken from the qcc profiles
                 $QNX_HOST/etc/qcc/gcc/4.4.2/gcc_ntoarmv7le*.conf.
  qcc            optional cross-check; needs a licensed SDP installation.
"""
import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
import qnx_cc  # noqa: E402

C_FLAGS = ['-std=c99', '-D_POSIX_C_SOURCE=200112L', '-O2', '-Wall', '-Wextra']


def run(args):
    p = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                       text=True, errors='replace', env={**os.environ, 'LC_ALL': 'C'}, timeout=90)
    if p.returncode:
        raise ValueError(f'{args[0]} exited {p.returncode}:\n{p.stdout}')
    return p.stdout


def inspect_elf(path, readelf, expect_needed=('libc.so.3',)):
    report = run([readelf, '-h', '-lW', '-d', '-A', str(path)])
    checks = {
        'ELF32': r'Class:\s+ELF32',
        'little endian': r'Data:.*little endian',
        'ARM': r'Machine:\s+ARM\s*$',
        'EABI5': r'Flags:.*Version5 EABI',
        'QNX interpreter': r'\[Requesting program interpreter: /usr/lib/ldqnx\.so\.2\]',
    }
    for lib in expect_needed:
        checks[f'NEEDED {lib}'] = r'\(NEEDED\).*\[' + re.escape(lib) + r'\]'
    failed = [name for name, pattern in checks.items() if not re.search(pattern, report, re.M)]
    if re.search(r'Tag_ABI_VFP_args:\s+VFP registers', report):
        failed.append('VFP register argument ABI differs from OEM evidence')
    linux = re.findall(r'\(NEEDED\).*\[(ld-linux[^\]]*|libc\.so\.6|libstdc\+\+\.so\.\d+)\]', report)
    if linux:
        failed.append('unexpected NEEDED ' + ', '.join(linux))
    if failed:
        raise ValueError(f'{path.name}: failed checks: {", ".join(failed)}')
    print(f'{path.name}: basic ELF/loader/NEEDED checks PASS')
    print('\n'.join(line.strip() for line in report.splitlines()
                    if '(NEEDED)' in line or 'Tag_ABI_VFP_args' in line or 'FP_arch' in line))


def env_dirs():
    out = {}
    for key in ('QNX_HOST', 'QNX_TARGET'):
        value = os.environ.get(key)
        if not value or not Path(value).is_dir():
            raise ValueError(f'{key} is unset or not a directory')
        out[key] = Path(value)
        print(f'{key}={value}')
    return out


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('--inspect', type=Path, help='Inspect existing executable only; no SDK required')
    p.add_argument('--variant', default='gcc_ntoarmv7le')
    p.add_argument('--compiler', choices=('gcc', 'qcc'), default='gcc')
    p.add_argument('--readelf', help='readelf to use (default: readelf on PATH)')
    a = p.parse_args()
    try:
        readelf = a.readelf or shutil.which('readelf')
        if not readelf:
            raise ValueError('GNU readelf is required on the development host')
        if a.inspect:
            inspect_elf(a.inspect, readelf)
        else:
            if a.compiler == 'qcc':
                drv = shutil.which('qcc')
                if not drv:
                    raise ValueError('qcc not on PATH; initialize an authorized QNX 6.5 SDK environment')
            else:
                drv = shutil.which('ntoarmv7-gcc')
                if not drv:
                    raise ValueError('ntoarmv7-gcc not on PATH; add $QNX_HOST/usr/bin')
            dirs = env_dirs()
            print(run([drv, '-V' if a.compiler == 'qcc' else '--version']).splitlines()[0])
            root = Path(__file__).resolve().parents[1]
            with tempfile.TemporaryDirectory(prefix='qnx-preflight-') as tmp:
                for name in ('clock_probe', 'test_ap_trace'):
                    output = Path(tmp) / (name + '.qnx')
                    src = str(root/'profiler'/(name+'.c'))
                    if a.compiler == 'qcc':
                        cmd = [drv, '-V'+a.variant] + C_FLAGS + [src, '-o', str(output)]
                    else:
                        cmd = qnx_cc.command(C_FLAGS + [src, '-o', str(output)], 'c', dirs, drv)
                    print(run(cmd))
                    inspect_elf(output, readelf)
                output = Path(tmp) / 'qnx_cpp_probe.qnx'
                src = str(root/'profiler'/'qnx_cpp_probe.cpp')
                if a.compiler == 'qcc':
                    cmd = [drv, '-V'+a.variant+'_cpp-ne', '-lang-c++', '-O2', '-Wall', src, '-o', str(output)]
                    print(run(cmd))
                else:
                    obj = Path(tmp) / 'qnx_cpp_probe.o'
                    print(run(qnx_cc.command(['-O2', '-Wall', '-c', src, '-o', str(obj)], 'cpp-ne', dirs, drv)))
                    print(run(qnx_cc.command([str(obj), '-o', str(output)], 'cpp-ne', dirs, drv)))
                inspect_elf(output, readelf, ('libcpp-ne.so.4', 'libc.so.3'))
            print('Temporary build artifacts removed. No target execution.')
        print('Basic checks only; exact SDK version, dependency ABI and runtime compatibility still require verification.')
    except (OSError, ValueError, subprocess.SubprocessError) as e:
        p.exit(1, f'ERROR: {e}\n')


if __name__ == '__main__':
    main()
