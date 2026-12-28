#!/usr/bin/env python3
"""Stops private data before it reaches GitHub. Standard library only.

  privacidad.py preparado          what is staged for the next commit (pre-commit hook)
  privacidad.py push               what is about to be pushed (pre-push hook, reads its stdin)
  privacidad.py commits A..B       every commit in a range, and its net diff (CI)
  privacidad.py texto ETIQUETA     a text on stdin, such as a pull request body (CI)
  privacidad.py identidad          only the name and email git will sign with
  privacidad.py todo               every tracked file, as it is now
  privacidad.py instalar           turn the hooks on in this clone
  privacidad.py copiar CARPETA     copy the whole check to another repository

This file must be the same in every repository. What differs goes elsewhere:
  .privacidad-permitidos           exact strings this repository may publish, one per line
  ~/.config/privacidad/palabras.txt  private words (surname, personal email, street...), one
                                   per line. In CI, the PRIVACIDAD_PALABRAS secret. Never
                                   in a repository: the list itself is private.

It never prints what it found, only where, because CI logs are public too.
"""
import os
import re
import shutil
import subprocess
import sys
import unicodedata
from pathlib import Path

FILES = ['scripts/privacidad.py', '.githooks/pre-commit', '.githooks/pre-push', '.github/workflows/privacidad.yml']
WORDS_FILE = Path.home() / '.config/privacidad/palabras.txt'
ALLOWED_FILE = '.privacidad-permitidos'
NO_REPLY = re.compile(r'(^|[.+])no-?reply@|@users\.noreply\.github\.com$', re.I)
# Generated from public packages: their authors' addresses are not ours to hide.
LOCKFILE = re.compile(r'(^|/)(package-lock\.json|yarn\.lock|pnpm-lock\.yaml|Podfile\.lock|poetry\.lock|uv\.lock|Cargo\.lock)$')

# A quoted value needs a digit: without it, labels such as {password: 'Contraseña'} match.
SECRETS = [
    ('clave privada', r'-----BEGIN [A-Z ]*PRIVATE KEY'),
    ('token de GitHub', r'\b(gh[pousr]_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{40,})'),
    ('clave de Anthropic u OpenAI', r'\bsk-(ant-|proj-)?[A-Za-z0-9_-]{24,}'),
    ('clave de Google', r'\bAIza[0-9A-Za-z_-]{35}'),
    ('clave de AWS', r'\bA(KIA|SIA)[A-Z0-9]{16}\b'),
    ('token de Slack, GitLab o npm', r'\b(xox[abprs]-[A-Za-z0-9-]{10,}|glpat-[A-Za-z0-9_-]{20,}|npm_[A-Za-z0-9]{36})'),
    ('token JWT', r'\beyJ[A-Za-z0-9_-]{10,}\.eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}'),
    ('contraseña o token escrito', r'''(?i)(password|passwd|contrase[nñ]a|secret|token|api_?key)["']?\s*[:=]\s*(?=["'][^"']*\d)["'][^\s"'$<{]{8,}["']'''),
    ('contraseña o token escrito', r'^\s*(export\s+)?[A-Z0-9_]*(PASSWORD|SECRET|TOKEN|API_?KEY)=["\']?[^\s"\'$<{(]{8,}'),
    ('contraseña en una dirección', r'\b[a-z][a-z0-9+.-]*://[^\s/:@"\'$<{]+:[^\s/@"\'$<{]{3,}@'),
]
SECRETS = [(name, re.compile(rule)) for name, rule in SECRETS]
EMAIL = re.compile(r'(?<![\w.+-])[\w.+-]+@[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.[A-Za-z]{2,}(?![\w-])')
PUBLIC_EMAIL = re.compile(r'(?i)(^git@|@(.+\.)?example\.(com|org|net)$|\.(png|jpe?g|webp|svg)$)')
HOME = re.compile(r'(?:/home/|/Users/|[A-Za-z]:\\+Users\\+)([\w.-]+)')
PUBLIC_HOME = {'you', 'user', 'usuario', 'username', 'runner', 'tu-usuario', 'tu_usuario', 'shared', 'public'}
PHONE = re.compile(r'(?<![\w+])(?:\+|00)(?:34[ .-]?[6-9]\d{2}(?:[ .-]?\d){6}|44[ .-]?[1-9]\d{2,3}(?:[ .-]?\d){6,7})(?!\d)')
IBAN = re.compile(r'\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){3,7}(?: ?[A-Z0-9]{1,3})?\b')
SPANISH_ID = re.compile(r'\b([XYZ]\d{7}|\d{8})-?([A-HJ-NP-TV-Z])\b')

PRIVATE_FILE = re.compile(
    r'(?i)(^|/)(\.env(\.(?!example$|sample$|template$)[^/]+)?|google-services\.json|GoogleService-Info\.plist'
    r'|local\.properties|credentials\.json|id_(rsa|dsa|ecdsa|ed25519)|[^/]+\.(jks|keystore|p8|p12|pfx|pem|key'
    r'|mobileprovision|db|sqlite3?|kdbx|heic|heif))$')
IMAGE = re.compile(r'(?i)\.(jpe?g|png|webp|tiff?)$')


def git(*args, binary=False):
    out = subprocess.run(['git', '-c', 'core.quotepath=off', *args], check=True, stdout=subprocess.PIPE).stdout
    return out if binary else out.decode('utf-8', 'replace')


def plain(text):
    """Lower case and without accents, so «Muñoz» also finds «munoz»."""
    return ''.join(c for c in unicodedata.normalize('NFD', text.lower()) if not unicodedata.combining(c))


def lines_of(path):
    try:
        lines = Path(path).read_text(encoding='utf-8').splitlines()
    except FileNotFoundError:
        return []
    return [line.strip() for line in lines if line.strip() and not line.startswith('#')]


def valid_iban(text):
    code = text.replace(' ', '')
    return 15 <= len(code) <= 34 and int(''.join(str(int(c, 36)) for c in code[4:] + code[:4])) % 97 == 1


def valid_spanish_id(number, letter):
    digits = number.translate(str.maketrans('XYZ', '012'))
    return 'TRWAGMYFPDXBNJZSQVHLCKE'[int(digits) % 23] == letter


class Check:
    def __init__(self):
        self.found = {}
        self.allowed = lines_of(Path(git('rev-parse', '--show-toplevel').strip()) / ALLOWED_FILE)
        words = lines_of(WORDS_FILE) + os.environ.get('PRIVACIDAD_PALABRAS', '').splitlines()
        self.words = [re.compile(r'(?<!\w)' + re.escape(plain(w.strip())) + r'(?!\w)') for w in words if w.strip()]

    def report(self, where, what):
        self.found.setdefault((where, what))

    def text(self, where, text, path=''):
        for value in self.allowed:
            text = text.replace(value, '')
        for name, rule in SECRETS:
            if rule.search(text):
                self.report(where, name)
        folded = plain(text)
        for number, word in enumerate(self.words, 1):
            if word.search(folded):
                self.report(where, f'palabra privada (la nº {number} de tu lista)')
        if LOCKFILE.search(path):
            return
        if any(not PUBLIC_EMAIL.search(m) and not NO_REPLY.search(m) for m in EMAIL.findall(text)):
            self.report(where, 'correo electrónico')
        if any(m.lower() not in PUBLIC_HOME for m in HOME.findall(text)):
            self.report(where, 'ruta con el nombre de usuario de un ordenador')
        if PHONE.search(text):
            self.report(where, 'teléfono')
        if any(valid_iban(m) for m in IBAN.findall(text)):
            self.report(where, 'cuenta bancaria')
        if any(valid_spanish_id(*m) for m in SPANISH_ID.findall(text)):
            self.report(where, 'DNI o NIE')

    def name(self, where, path):
        if path in self.allowed:
            return
        if PRIVATE_FILE.search(path):
            self.report(where, 'tipo de archivo que no se publica (clave, .env, base de datos o foto HEIC)')
        self.text(where + ' (nombre del archivo)', path)

    def image(self, where, path, data):
        """Photos carry where and when they were taken, and with which phone."""
        if IMAGE.search(path) and path not in self.allowed and has_metadata(data):
            self.report(where, 'imagen con metadatos (lugar, fecha o móvil)')

    def identity(self, where, name, email):
        if not NO_REPLY.search(email) and email not in self.allowed:
            self.report(where, 'correo personal en la firma')
        for number, word in enumerate(self.words, 1):
            if word.search(plain(name)):
                self.report(where, f'palabra privada en la firma (la nº {number} de tu lista)')

    def patch(self, label, patch):
        """Added lines only, so what was already public does not block every commit."""
        path, line, left = '', 0, 0
        for row in patch.split('\n'):
            if left > 0:
                if row.startswith('+'):
                    self.text(f'{label}{path}:{line}', row[1:], path)
                    line, left = line + 1, left - 1
            elif row.startswith('+++ '):
                path = re.sub(r'^b/', '', row[4:].rstrip('\t').strip('"'))
            elif hunk := re.match(r'@@ -\S+ \+(\d+)(?:,(\d+))? @@', row):
                line, left = int(hunk[1]), int(hunk[2] or 1)

    def files(self, label, raw):
        """Reads `--raw -z` output: metadata, then one path (renames are turned off)."""
        parts = raw.split('\0')
        for meta, path in zip(parts[::2], parts[1::2]):
            blob = meta.split()[3]
            self.name(f'{label}{path}', path)
            if IMAGE.search(path):
                self.image(f'{label}{path}', path, git('cat-file', 'blob', blob, binary=True))

    def diff(self, label, *args):
        common = ['--no-renames', '--diff-filter=ACMT', '--abbrev=40']
        self.patch(label, git(*args, *common, '-p', '-U0', '--no-color', '--no-ext-diff', '--no-textconv',
                              '--src-prefix=a/', '--dst-prefix=b/'))
        self.files(label, git(*args, *common, '--raw', '-z'))

    def commit(self, sha):
        label = f'commit {sha[:8]}'
        name, email, by_name, by_email, message = git(
            'show', '-s', '--no-show-signature', '--format=%an%x00%ae%x00%cn%x00%ce%x00%B', sha).split('\0', 4)
        self.identity(f'{label}, autor', name, email)
        self.identity(f'{label}, quien confirma', by_name, by_email)
        self.text(f'{label}, mensaje', message)
        self.diff(f'{label}, ', 'diff-tree', '--root', '--no-commit-id', '-r', sha)

    def tag(self, ref, sha):
        if git('cat-file', '-t', sha).strip() != 'tag':
            return
        body = git('cat-file', 'tag', sha)
        if tagger := re.search(r'^tagger (.*) <(.*)> ', body, re.M):
            self.identity(f'etiqueta {ref}, autor', *tagger.groups())
        self.text(f'etiqueta {ref}, mensaje', body.partition('\n\n')[2])

    def finish(self):
        if not self.found:
            return 0
        print('\nPRIVACIDAD: esto no debe llegar a GitHub.\n', file=sys.stderr)
        for where, what in self.found:
            print(f'  - {where}: {what}', file=sys.stderr)
        print(ADVICE, file=sys.stderr)
        return 1


ADVICE = f'''
Qué hacer:
  - Quita el dato, o cámbialo por uno inventado. Si está en un commit ya hecho, hay que
    rehacer ese commit: borrarlo en otro posterior lo deja en el historial.
  - Si es una clave o un token que ya se subió, anúlalo primero.
  - Correo en la firma: usa el privado de GitHub (github.com/settings/emails):
      git config --global user.email ID+USUARIO@users.noreply.github.com
  - Metadatos de una imagen: exiftool -all= -overwrite_original IMAGEN
  - Si es público a propósito, añade el texto exacto (o la ruta del archivo) a
    {ALLOWED_FILE}. Ese archivo también es público.
'''


def has_metadata(data):
    if data.startswith(b'\x89PNG'):
        at = 8
        while at + 8 <= len(data):
            size, kind = int.from_bytes(data[at:at + 4], 'big'), data[at + 4:at + 8]
            body = data[at + 8:at + 8 + size]
            if kind == b'eXIf' or (kind in (b'iTXt', b'tEXt', b'zTXt') and re.match(rb'XML:com\.adobe\.xmp|Raw profile|Author|Location', body)):
                return True
            at += size + 12
        return False
    if data.startswith(b'\xff\xd8'):
        at = 2
        while at + 4 <= len(data) and data[at] == 0xFF and data[at + 1] != 0xDA:
            if data[at + 1] in (0xE1, 0xED):  # Exif or XMP, and Photoshop's IPTC
                return True
            at += 2 + int.from_bytes(data[at + 2:at + 4], 'big')
        return False
    if data[8:12] == b'WEBP':
        at = 12
        while at + 8 <= len(data):
            if data[at:at + 4] in (b'EXIF', b'XMP '):
                return True
            size = int.from_bytes(data[at + 4:at + 8], 'little')
            at += 8 + size + size % 2
        return False
    return data[:4] in (b'II*\0', b'MM\0*')


def own_identity(check):
    for who, var in (('autor', 'GIT_AUTHOR_IDENT'), ('quien confirma', 'GIT_COMMITTER_IDENT')):
        name, email = re.match(r'(.*) <(.*)>', git('var', var)).groups()
        check.identity(f'tu configuración de git, {who}', name, email)


def install(folder='.'):
    current = subprocess.run(['git', '-C', folder, 'config', 'core.hooksPath'], capture_output=True, text=True).stdout.strip()
    if current not in ('', '.githooks'):
        print(f'privacidad: este clon ya usa otros hooks ({current}); no se cambian', file=sys.stderr)
        return 1
    subprocess.run(['git', '-C', folder, 'config', 'core.hooksPath', '.githooks'], check=True)
    return 0


def copy(folder):
    source, target = Path(__file__).resolve().parent.parent, Path(folder)
    if not (target / '.git').exists():
        sys.exit(f'privacidad: {folder} no es la carpeta principal de un repositorio')
    changed = [f for f in FILES if (target / f).exists() and (target / f).read_bytes() != (source / f).read_bytes()]
    if changed:
        print('privacidad: se sustituyen por la versión de aquí: ' + ', '.join(changed))
    for file in FILES:
        (target / file).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy(source / file, target / file)
    return install(folder)


def main(args):
    mode, rest = (args[0] if args else ''), args[1:]
    if mode == 'instalar':
        return install()
    if mode == 'copiar' and len(rest) == 1:
        return copy(rest[0])
    check = Check()
    if mode == 'preparado':
        own_identity(check)
        check.diff('', 'diff', '--cached')
    elif mode == 'identidad':
        own_identity(check)
    elif mode == 'push':
        remote = rest[0] if rest else 'origin'
        for row in sys.stdin:
            local_ref, sha, _, _ = row.split()
            if set(sha) == {'0'}:  # deleting a branch publishes nothing
                continue
            if local_ref.startswith('refs/tags/'):
                check.tag(local_ref[10:], sha)
            for commit in git('rev-list', f'{sha}^{{commit}}', '--not', f'--remotes={remote}').split():
                check.commit(commit)
    elif mode == 'commits' and len(rest) == 1:
        for commit in git('rev-list', rest[0]).split():
            check.commit(commit)
        if '..' in rest[0]:  # a merge commit's own changes only show here
            check.diff('', 'diff', re.sub(r'\.{2,3}', '...', rest[0]))
    elif mode == 'texto' and len(rest) == 1:
        for number, line in enumerate(sys.stdin, 1):
            check.text(f'{rest[0]}, línea {number}', line)
    elif mode == 'todo':
        empty = git('hash-object', '-t', 'tree', '/dev/null').strip()
        check.diff('', 'diff', empty, 'HEAD')
    else:
        sys.exit(__doc__)
    return check.finish()


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
