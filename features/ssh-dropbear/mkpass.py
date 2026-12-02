#!/usr/bin/env python3
"""Write the Dropbear MIB2 password file (-Y) for the SD card.

Format: mib2sha256$<iterations>$<salt hex>$<sha256 hex>
h1 = SHA256(salt || pw), hn = SHA256(h(n-1) || salt || pw)
The password itself is never stored. Usage: mkpass.py <outfile> [password]
(without a password argument it is asked for interactively).
"""
import getpass, hashlib, os, sys

ITER = 20000


def make(password, salt=None, iterations=ITER):
    salt = salt or os.urandom(16)
    pw = password.encode('utf-8')
    h = hashlib.sha256(salt + pw).digest()
    for _ in range(iterations - 1):
        h = hashlib.sha256(h + salt + pw).digest()
    return f'mib2sha256${iterations}${salt.hex()}${h.hex()}\n'


def main(argv):
    if not argv:
        print(__doc__)
        return 2
    pw = argv[1] if len(argv) > 1 else getpass.getpass('Passwort: ')
    if not pw:
        print('Leeres Passwort wird nicht akzeptiert.')
        return 1
    with open(argv[0], 'w', newline='\n') as f:
        f.write(make(pw))
    print(f'geschrieben: {argv[0]}')
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
