import json, sys, os, re, base64, shutil, io
payload_path, tpl = sys.argv[1], sys.argv[2]
P = json.load(open(payload_path, encoding='utf-8'))
F = P['files']

def data(name):
    v = F.get(name)
    if v is None: return None
    if isinstance(v, str) and v.startswith('data:'):
        return base64.b64decode(v.split(',', 1)[1])
    return v.encode('utf-8') if isinstance(v, str) else None

cfg = {}
txt = F.get('app.txt', '')
for line in txt.splitlines():
    m = re.match(r'^\s*([A-Za-z-]+)\s*:\s*(.*?)\s*$', line)
    if m and not line.strip().startswith('#'): cfg[m.group(1).lower()] = m.group(2)
if not cfg and F.get('app.config.json'):
    try:
        j = json.loads(F['app.config.json'])
        cfg = {k.lower(): str(v) for k, v in j.items()}
    except Exception: pass

def clean_name(s):
    s = re.sub(r'[<>&"\'\\]', '', s or 'My App').strip()
    return s[:40] or 'My App'
def color(s, d):
    return s if re.match(r'^#[0-9a-fA-F]{6}$', s or '') else d
pkg = (cfg.get('package') or '').lower()
if not re.match(r'^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$', pkg):
    slug = re.sub(r'[^a-z0-9]', '', clean_name(cfg.get('name')).lower()) or 'app'
    if slug[0].isdigit(): slug = 'a' + slug
    pkg = 'ng.dds.' + slug
vname = cfg.get('version') or '1.0.0'
if not re.match(r'^[0-9][0-9A-Za-z.\-]{0,15}$', vname): vname = '1.0.0'
parts = re.findall(r'\d+', vname)[:3] + ['0', '0']
vcode = int(parts[0]) * 10000 + int(parts[1]) * 100 + int(parts[2])
vcode = max(1, min(vcode, 2000000000))
name = clean_name(cfg.get('name'))
brand = color(cfg.get('color'), '#2f8fff')
bg = color(cfg.get('background'), '#ffffff')
orient = {'portrait': 'portrait', 'landscape': 'landscape'}.get((cfg.get('orientation') or '').lower(), 'unspecified')
full = (cfg.get('fullscreen') or '').lower() in ('yes', 'true', '1')
site = (cfg.get('website') or '').strip()
start = site if re.match(r'^https?://', site) else ''

main = os.path.join(tpl, 'app/src/main')
assets = os.path.join(main, 'assets'); res = os.path.join(main, 'res')
www = os.path.join(assets, 'www')
shutil.rmtree(www, ignore_errors=True); os.makedirs(www, exist_ok=True)
if not start:
    n = 0
    for k in F:
        if k.startswith('website/') and not k.endswith('EMPTY.txt') and not k.endswith('.gitkeep'):
            rel = k[len('website/'):]
            if '..' in rel or rel.startswith('/'): continue
            b = data(k)
            if b is None: continue
            dst = os.path.join(www, rel); os.makedirs(os.path.dirname(dst), exist_ok=True)
            open(dst, 'wb').write(b); n += 1
    if not os.path.exists(os.path.join(www, 'index.html')):
        open(os.path.join(www, 'index.html'), 'w').write('<!doctype html><meta name=viewport content="width=device-width,initial-scale=1"><body style="font-family:sans-serif;padding:24px"><h2>%s</h2><p>Add website/index.html to your project.</p>' % name)
# extra/ files go into www/extra
for k in F:
    if k.startswith('extra/') and not k.endswith('EMPTY.txt'):
        rel = k[len('extra/'):]
        if '..' in rel: continue
        b = data(k)
        if b is None: continue
        dst = os.path.join(www, 'extra', rel); os.makedirs(os.path.dirname(dst), exist_ok=True)
        open(dst, 'wb').write(b)

from PIL import Image
def load_img(path):
    b = data(path)
    if not b: return None
    try: return Image.open(io.BytesIO(b)).convert('RGBA')
    except Exception: return None
icon = load_img('assets/icon.png') or load_img('icon.png')
if icon is None:
    icon = Image.new('RGBA', (512, 512), brand)
    from PIL import ImageDraw
    d = ImageDraw.Draw(icon); d.ellipse((136, 136, 376, 376), fill=(255, 255, 255, 255))
sizes = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
for dn, sz in sizes.items():
    d = os.path.join(res, 'mipmap-' + dn); os.makedirs(d, exist_ok=True)
    icon.resize((sz, sz), Image.LANCZOS).save(os.path.join(d, 'ic_launcher.png'))
spl = load_img('assets/splash.png') or load_img('splash.png')
has_splash = False
if spl is not None:
    spl.thumbnail((900, 900)); spl.save(os.path.join(assets, 'splash.png')); has_splash = True
else:
    try: os.remove(os.path.join(assets, 'splash.png'))
    except OSError: pass

os.makedirs(os.path.join(res, 'values'), exist_ok=True)
open(os.path.join(res, 'values/strings.xml'), 'w', encoding='utf-8').write('<resources><string name="app_name">%s</string></resources>' % name)
open(os.path.join(res, 'values/colors.xml'), 'w').write('<resources><color name="brand">%s</color><color name="bg">%s</color></resources>' % (brand, bg))

perms = []
def yes(k, dflt=False):
    v = cfg.get(k)
    return dflt if v is None else v.lower() in ('yes', 'true', '1')
if yes('permission-camera'): perms.append('CAMERA')
if yes('permission-microphone'): perms.append('RECORD_AUDIO'); perms.append('MODIFY_AUDIO_SETTINGS')
if yes('permission-location'): perms += ['ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION']
if yes('permission-notifications'): perms.append('POST_NOTIFICATIONS')
mp = os.path.join(main, 'AndroidManifest.xml')
m = open(mp, encoding='utf-8').read()
m = re.sub(r'<!--PERMS-->.*?(?=\n  <application)', '<!--PERMS-->' + ''.join('\n  <uses-permission android:name="android.permission.%s"/>' % p for p in perms), m, flags=re.S)
m = re.sub(r'android:screenOrientation="[a-zA-Z]*"', 'android:screenOrientation="%s"' % orient, m)
open(mp, 'w', encoding='utf-8').write(m)

json.dump({'startUrl': start, 'background': bg, 'fullscreen': full, 'splash': 'splash.png' if has_splash else ''}, open(os.path.join(assets, 'config.json'), 'w'))
json.dump({'appId': pkg, 'versionName': vname, 'versionCode': vcode}, open(os.path.join(tpl, 'config.json'), 'w'))
print('made', pkg, vname, vcode)
