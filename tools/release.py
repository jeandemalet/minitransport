"""Publie une version de Mini Transport depuis l'ordinateur (pas de GitHub Actions).

    py tools/release.py --notes "Ce qui change"        version suivante (1.0.3 -> 1.0.4)
    py tools/release.py --version 1.2.0 --notes "..."  numero choisi

Chaque version a son entree dans app/src/main/assets/nouveautes.json : le jeu les resume apres une mise a jour.
Ecrite d'avance, ou ici : --nouveau "3|Texte" --ameliore "Texte" --corrige "Texte" (importance de 1 a 3, 1 par defaut).
Sans elle, rien n'est publie.

1. tests, puis APK release (R8, signe avec la cle hors depot ~/.signing/minitransport) ;
2. commit, etiquette vX.Y.Z, push ;
3. publication GitHub du depot public avec l'APK et latest.json, relus ensuite ;
4. site : l'APK puis minitransport/releases/latest.json, relus en ligne. Le jeu lit ce
   manifeste a son ouverture et propose l'installation.

Le jeton GitHub vient de Git (gestionnaire d'identifiants), il n'est jamais affiche.
Les acces FTPS viennent de l'outil du site (Desktop/New Website/tools/publier.py).
"""
import argparse, base64, datetime, ftplib, hashlib, importlib.util, io, json, os, re, subprocess, urllib.error, urllib.request, uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PROPS = ROOT / 'gradle.properties'
NEWS = ROOT / 'app/src/main/assets/nouveautes.json'
APK = ROOT / 'app/build/outputs/apk/release/app-release.apk'
REPO = 'jeandemalet/minitransport'
SITE_TOOL = Path.home() / 'Desktop/New Website/tools/publier.py'
REMOTE = 'minitransport/releases'
JAVA_HOME = Path.home() / '.jdks/jdk-17.0.21+9'
APKSIGNER = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/build-tools/34.0.0/apksigner.bat'
ENV = dict(os.environ, JAVA_HOME=str(JAVA_HOME))


def run(*cmd, **kw):
    print('>', ' '.join(str(c) for c in cmd), flush=True)
    return subprocess.run([str(c) for c in cmd], cwd=ROOT, check=True, **kw)


def read_version():
    t = PROPS.read_text(encoding='utf-8')
    return re.search(r'^mini\.versionName=(.+)$', t, re.M).group(1).strip(), int(re.search(r'^mini\.versionCode=(\d+)$', t, re.M).group(1))


def write_version(name, code):
    t = PROPS.read_text(encoding='utf-8')
    t = re.sub(r'^mini\.versionName=.*$', f'mini.versionName={name}', t, flags=re.M)
    t = re.sub(r'^mini\.versionCode=.*$', f'mini.versionCode={code}', t, flags=re.M)
    PROPS.write_text(t, encoding='utf-8', newline='\n')


def news(name, lines):
    """Nouveautes de cette version, en tete du fichier. Refuse de continuer sans elles."""
    t = NEWS.read_text(encoding='utf-8')
    if lines:
        rows = []
        for kind, text in lines:
            m = re.match(r'([123])\|(.+)$', text.strip())
            rows.append('    ' + json.dumps({'type': kind, 'force': int(m.group(1)) if m else 1, 'texte': (m.group(2) if m else text).strip()}, ensure_ascii=False))
        if any(v['version'] == name for v in json.loads(t)):
            raise SystemExit(f'ARRET : {name} a deja ses nouveautes')
        t = t.replace('[\n', '[\n  {"version": "%s", "date": "%s", "lignes": [\n%s\n  ]},\n' % (name, datetime.date.today().isoformat(), ',\n'.join(rows)), 1)
    if not any(v['version'] == name and v['lignes'] for v in json.loads(t)):
        raise SystemExit(f'ARRET : aucune nouveaute ecrite pour {name} dans {NEWS.name}')
    if lines:
        NEWS.write_text(t, encoding='utf-8', newline='\n')


def build():
    run(ROOT / 'gradlew.bat', '-Pparts', ':app:testDebugUnitTest', ':app:assembleRelease', '--console=plain', '-q', env=ENV)
    out = subprocess.run([str(APKSIGNER), 'verify', '--print-certs', str(APK)], capture_output=True, text=True, env=ENV)
    if out.returncode or 'CN=Mini Transport' not in out.stdout:
        raise SystemExit('ARRET : signature inattendue\n' + out.stdout + out.stderr)


def token():
    out = subprocess.run(['git', 'credential', 'fill'], input='protocol=https\nhost=github.com\n\n', capture_output=True, text=True, cwd=ROOT)
    m = re.search(r'^password=(.+)$', out.stdout, re.M)
    if not m:
        raise SystemExit('ARRET : aucun acces GitHub enregistre dans Git')
    return m.group(1).strip()


def api(method, url, body=None, data=None, kind='application/json', accept='application/vnd.github+json'):
    req = urllib.request.Request(url, method=method, data=data if data is not None else json.dumps(body).encode() if body else None)
    # Non redirige : le jeton ne suit pas vers le stockage des fichiers.
    req.add_unredirected_header('Authorization', 'Bearer ' + token())
    req.add_header('Accept', accept)
    req.add_header('Content-Type', kind)
    with urllib.request.urlopen(req, timeout=600) as r:
        raw = r.read()
    return raw if accept == 'application/octet-stream' else json.loads(raw) if raw else {}


def ensure_repo():
    try:
        repo = api('GET', f'https://api.github.com/repos/{REPO}')
    except urllib.error.HTTPError as e:
        if e.code != 404:
            raise
        repo = api('POST', 'https://api.github.com/user/repos', {'name': REPO.split('/')[1], 'private': False, 'description': 'Mini Transport : jeu de reseau de transport pour Android.'})
        print('Depot cree :', REPO)
    if repo['private']:
        raise SystemExit('ARRET : le depot devrait etre public, le jeu y prend ses mises a jour')


def profile():
    """Profil de compilation (.dm) pose a cote de l'APK a l'installation : Android compile le jeu tout de suite, sans attendre une nuit."""
    d = APK.parent / 'baselineProfiles/0/app-release.dm'
    return base64.b64encode(d.read_bytes()).decode()


def publish(name, code, notes):
    data = APK.read_bytes()
    # Meme nom que sur le site : le jeu lit le manifeste du site et prend ce fichier ici.
    apk = f'MiniTransport-{name}-{hashlib.sha256(data).hexdigest()[:12]}.apk'
    manifest = dict(version=name, versionCode=code, file=apk, sha256=hashlib.sha256(data).hexdigest(), size=len(data), notes=notes or None, profile=profile())
    # Brouillon tant que les deux fichiers ne sont pas en place : le jeu ne voit jamais une version incomplete.
    rel = api('POST', f'https://api.github.com/repos/{REPO}/releases', {'tag_name': 'v' + name, 'name': f'Mini Transport {name}', 'body': notes or name, 'draft': True})
    up = rel['upload_url'].split('{')[0] + '?name='
    api('POST', up + apk, data=data, kind='application/vnd.android.package-archive')
    api('POST', up + 'latest.json', data=json.dumps(manifest, ensure_ascii=False).encode(), kind='application/json')
    api('PATCH', rel['url'], {'draft': False, 'make_latest': 'true'})
    # Relecture par le meme chemin que le jeu.
    last = api('GET', f'https://api.github.com/repos/{REPO}/releases/latest')
    files = {a['name']: a['url'] for a in last['assets']}
    seen = json.loads(api('GET', files['latest.json'], accept='application/octet-stream'))
    if seen != manifest or hashlib.sha256(api('GET', files[seen['file']], accept='application/octet-stream')).hexdigest() != manifest['sha256']:
        raise SystemExit('ERREUR : la publication relue ne correspond pas')
    print('GitHub :', last['html_url'])


def publish_site(name, code, notes):
    data = APK.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    apk = f'MiniTransport-{name}-{digest[:12]}.apk'
    manifest = dict(version=name, versionCode=code, file=apk, sha256=digest, size=len(data), notes=notes or None, profile=profile())
    spec = importlib.util.spec_from_file_location('publier', SITE_TOOL)
    tool = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(tool)
    ftp = tool.connect()
    try:
        for part in REMOTE.split('/'):
            try:
                ftp.cwd(part)
            except ftplib.error_perm:
                ftp.mkd(part)
                ftp.cwd(part)
        # L'APK d'abord, le manifeste ensuite : le jeu ne voit jamais une version incomplete.
        for final, blob in ((apk, data), ('latest.json', json.dumps(manifest, ensure_ascii=False, indent=2).encode())):
            tmp = 'envoi-' + uuid.uuid4().hex[:8] + '.part'
            ftp.storbinary('STOR ' + tmp, io.BytesIO(blob), blocksize=262144)
            back = io.BytesIO()
            ftp.retrbinary('RETR ' + tmp, back.write, blocksize=262144)
            if back.getvalue() != blob:
                ftp.delete(tmp)
                raise SystemExit(f'ARRET : {final} abime pendant l\'envoi')
            ftp.rename(tmp, final)
    finally:
        try:
            ftp.quit()
        except Exception:
            pass
    # Relecture par le meme chemin que le jeu.
    base = f'https://jeandemalet.fr/{REMOTE}/'
    def get(n):
        with urllib.request.urlopen(urllib.request.Request(base + n, headers={'User-Agent': 'MiniTransport', 'Cache-Control': 'no-cache'}), timeout=300) as r:
            return r.read()
    if json.loads(get('latest.json?t=' + uuid.uuid4().hex)) != manifest or hashlib.sha256(get(apk)).hexdigest() != digest:
        raise SystemExit('ERREUR : la version en ligne ne correspond pas')
    print('Site :', base + apk)


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--notes', default='')
    p.add_argument('--version')
    for kind in ('nouveau', 'ameliore', 'corrige'):
        p.add_argument('--' + kind, action='append', default=[], metavar='TEXTE')
    a = p.parse_args()
    old, code = read_version()
    parts = old.split('.')
    name = a.version or '.'.join(parts[:-1] + [str(int(parts[-1]) + 1)])
    code += 1
    before = NEWS.read_bytes()
    news(name, [(k, x) for k in ('nouveau', 'ameliore', 'corrige') for x in getattr(a, k)])
    write_version(name, code)
    try:
        build()
    except BaseException:
        write_version(old, code - 1)
        NEWS.write_bytes(before)
        raise
    ensure_repo()
    run('git', 'add', '-A')
    run('git', 'commit', '-q', '-m', f'Mini Transport {name}' + (f'\n\n{a.notes}' if a.notes else '') + '\n\nCo-Authored-By: Claude Code <noreply@anthropic.com>')
    run('git', 'tag', 'v' + name)
    run('git', 'push', '-u', 'origin', 'main')
    run('git', 'push', 'origin', 'v' + name)
    publish(name, code, a.notes)
    publish_site(name, code, a.notes)
    print(f'Mini Transport {name} ({code}) publiee.')


if __name__ == '__main__':
    main()
