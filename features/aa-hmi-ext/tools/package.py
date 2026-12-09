#!/usr/bin/env python3
"""Creates TestInterface-H29.319.115.jar (OEM jar + aahmi/aamedia/aanav/aacar
classes appended, OEM entries byte-identical) and bundles.properties
(OEM file + bundle 77 and id 77 appended to Bundle.Startup.Lateload).
Both are checked against the known OEM sizes/SHA-256 first."""
import hashlib
import os
import shutil
import sys
import zipfile

OEM_JAR = (463727, None)
OEM_PROPS = (9569, None)
LATE_OLD = b'Bundle.Startup.Lateload = 61,62,75,70,71'
LATE_NEW = b'Bundle.Startup.Lateload = 61,62,75,70,71,77'
BUNDLE = (b'\n# AAHmiExt (SD overlay, issues #4/#5/#9): Android Auto title/cover and nav in the cluster.\n'
          b'# Restore: mods/hmi-ext/uninstall-hmi-ext.sh puts the OEM file back.\n'
          b'Bundle.Name.77 = AAHmiExt\n'
          b'Bundle.Activator.77 = aahmi.Activator\n')


def sha(b):
    return hashlib.sha256(b).hexdigest()


def main(oemjar, oemprops, cls, out):
    j, p = open(oemjar, 'rb').read(), open(oemprops, 'rb').read()
    if len(j) != OEM_JAR[0] or len(p) != OEM_PROPS[0]:
        raise SystemExit('not the H29.319.115 OEM files')
    if p.count(LATE_OLD) != 1 or b'Bundle.Name.77' in p or b'Bundle.Activator.77' in p:
        raise SystemExit('unexpected bundles.properties')
    i = p.index(LATE_OLD) + len(LATE_OLD)
    if p[i:i + 1] not in (b'\n', b'\r'):
        raise SystemExit('Lateload line not as expected')
    newp = p.replace(LATE_OLD, LATE_NEW) + BUNDLE
    jar = os.path.join(out, 'TestInterface-H29.319.115.jar')
    shutil.copy(oemjar, jar)
    names = set(zipfile.ZipFile(oemjar).namelist())
    with zipfile.ZipFile(jar, 'a', zipfile.ZIP_DEFLATED) as z:
        for root, _, files in os.walk(cls):
            for f in sorted(files):
                full = os.path.join(root, f)
                arc = os.path.relpath(full, cls).replace(os.sep, '/')
                if arc in names or not arc.split('/')[0] in ('aahmi', 'aamedia', 'aanav', 'aacar', 'aakeys', 'aareboot', 'aaapp', 'aaradio', 'aawlan', 'aatouch', 'aasound', 'aasetup', 'aanotif'):
                    raise SystemExit('refusing entry ' + arc)
                z.write(full, arc)
    with zipfile.ZipFile(jar) as z:
        if z.testzip() is not None:
            raise SystemExit('zip test failed')
        for n in names:
            if z.read(n) != zipfile.ZipFile(oemjar).read(n):
                raise SystemExit('OEM entry changed: ' + n)
    open(os.path.join(out, 'bundles.properties'), 'wb').write(newp)
    nj = open(jar, 'rb').read()
    with open(os.path.join(out, 'SHA256SUMS.txt'), 'w') as s:
        s.write('%s  %s (OEM, %d Bytes)\n' % (sha(j), 'oem/TestInterface-H29.319.115.jar', len(j)))
        s.write('%s  %s (OEM, %d Bytes)\n' % (sha(p), 'oem/bundles.properties', len(p)))
        s.write('%s  %s (%d Bytes)\n' % (sha(nj), 'TestInterface-H29.319.115.jar', len(nj)))
        s.write('%s  %s (%d Bytes)\n' % (sha(newp), 'bundles.properties', len(newp)))
    with open(os.path.join(out, 'sizes.txt'), 'w') as s:
        s.write('OEM_JAR=%d\nOEM_PROPS=%d\nNEW_JAR=%d\nNEW_PROPS=%d\n' % (len(j), len(p), len(nj), len(newp)))
    print(open(os.path.join(out, 'SHA256SUMS.txt')).read())


if __name__ == '__main__':
    main(*sys.argv[1:5])
