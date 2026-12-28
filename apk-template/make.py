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
from PIL import ImageDraw
w0, h0 = icon.size; sq = min(w0, h0)
icon = icon.crop(((w0 - sq) // 2, (h0 - sq) // 2, (w0 - sq) // 2 + sq, (h0 - sq) // 2 + sq))
shape = (cfg.get('icon-shape') or 'rounded').lower()
def masked(img, size, kind):
    im = img.resize((size, size), Image.LANCZOS)
    if kind == 'square': return im
    mk = Image.new('L', (size * 4, size * 4), 0); dr = ImageDraw.Draw(mk)
    if kind == 'round': dr.ellipse((0, 0, size * 4 - 1, size * 4 - 1), fill=255)
    else: dr.rounded_rectangle((0, 0, size * 4 - 1, size * 4 - 1), radius=int(size * 4 * 0.22), fill=255)
    mk = mk.resize((size, size), Image.LANCZOS)
    out = Image.new('RGBA', (size, size), (0, 0, 0, 0)); out.paste(im, (0, 0), mk); return out
sizes = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
for dn, sz in sizes.items():
    d = os.path.join(res, 'mipmap-' + dn); os.makedirs(d, exist_ok=True)
    masked(icon, sz, shape if shape in ('square', 'round', 'rounded') else 'rounded').save(os.path.join(d, 'ic_launcher.png'))
    masked(icon, sz, 'round').save(os.path.join(d, 'ic_launcher_round.png'))
# adaptive icon (Android 8+): picture on a background colour so it never looks small or boxed
def avg_edge(img):
    t = img.convert('RGBA').resize((16, 16), Image.BILINEAR); px = []
    for i in range(16):
        for j in (0, 15): px.append(t.getpixel((i, j))); px.append(t.getpixel((j, i)))
    px = [p for p in px if p[3] > 40] or [(255, 255, 255, 255)]
    return '#%02x%02x%02x' % tuple(sum(p[k] for p in px) // len(px) for k in range(3))
icon_bg = color(cfg.get('icon-background'), avg_edge(icon))
fg = Image.new('RGBA', (432, 432), (0, 0, 0, 0)); inner = icon.resize((330, 330), Image.LANCZOS); fg.paste(inner, (51, 51), inner)
d = os.path.join(res, 'mipmap-xxxhdpi'); fg.save(os.path.join(d, 'ic_launcher_foreground.png'))
ad = os.path.join(res, 'mipmap-anydpi-v26'); os.makedirs(ad, exist_ok=True)
xml = '<?xml version="1.0" encoding="utf-8"?><adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android"><background android:drawable="@color/icon_bg"/><foreground android:drawable="@mipmap/ic_launcher_foreground"/></adaptive-icon>'
for nm in ('ic_launcher.xml', 'ic_launcher_round.xml'): open(os.path.join(ad, nm), 'w').write(xml)
spl = load_img('assets/splash.png') or load_img('splash.png')
has_splash = False
if spl is not None:
    spl.thumbnail((900, 900)); spl.save(os.path.join(assets, 'splash.png')); has_splash = True
else:
    # no splash picture uploaded: show the app icon in the middle, like other apps
    canvas = Image.new('RGBA', (900, 900), (0, 0, 0, 0)); ic = masked(icon, 360, shape if shape in ('square', 'round', 'rounded') else 'rounded')
    canvas.paste(ic, (270, 270), ic); canvas.save(os.path.join(assets, 'splash.png')); has_splash = True

os.makedirs(os.path.join(res, 'values'), exist_ok=True)
open(os.path.join(res, 'values/strings.xml'), 'w', encoding='utf-8').write('<resources><string name="app_name">%s</string></resources>' % name)
open(os.path.join(res, 'values/colors.xml'), 'w').write('<resources><color name="brand">%s</color><color name="bg">%s</color><color name="icon_bg">%s</color></resources>' % (brand, bg, icon_bg))

perms = []
def yes(k, dflt=False):
    v = cfg.get(k)
    return dflt if v is None else v.lower() in ('yes', 'true', '1')
if yes('permission-camera'): perms.append('CAMERA')
if yes('permission-microphone'): perms.append('RECORD_AUDIO'); perms.append('MODIFY_AUDIO_SETTINGS')
if yes('permission-location') or yes('require-location'): perms += ['ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION']
if yes('permission-notifications'): perms.append('POST_NOTIFICATIONS')
mp = os.path.join(main, 'AndroidManifest.xml')
m = open(mp, encoding='utf-8').read()
m = re.sub(r'<!--PERMS-->.*?(?=\n  <application)', '<!--PERMS-->' + ''.join('\n  <uses-permission android:name="android.permission.%s"/>' % p for p in perms), m, flags=re.S)
m = re.sub(r'android:screenOrientation="[a-zA-Z]*"', 'android:screenOrientation="%s"' % orient, m)
open(mp, 'w', encoding='utf-8').write(m)

def yn(k, d):
    v = cfg.get(k)
    return d if v is None else v.strip().lower() in ('yes', 'true', '1', 'on')
try: secs = max(0.5, min(8.0, float(cfg.get('splash-seconds') or 1.5)))
except Exception: secs = 1.5
sbc = color(cfg.get('statusbar-color'), brand)
def word(k, allowed, d):
    v = (cfg.get(k) or '').strip().lower()
    return v if v in allowed else d
def num(k, lo, hi, d):
    try: return max(lo, min(hi, float(cfg.get(k) or d)))
    except Exception: return d
def text(k, d):
    v = re.sub(r'[<>"\\]', '', (cfg.get(k) or '').strip())[:120]
    return v or d
conf = {'startUrl': start, 'background': bg, 'brand': brand, 'fullscreen': full, 'splash': 'splash.png' if has_splash else '',
        'splashColor': color(cfg.get('splash-color'), bg), 'splashMs': int(secs * 1000), 'splashLoader': yn('splash-loader', False),
        'loadingBar': yn('loading-bar', True), 'statusbarColor': sbc, 'statusbarDark': (cfg.get('statusbar-icons') or '').lower() == 'dark',
        'backButton': word('back-button', ('history', 'home', 'exit'), 'history'),
        'exitOnBack': word('exit-on-back', ('once', 'twice'), 'twice'),
        'exitMessage': text('exit-message', 'Press back again to exit'),
        'exitMs': int(num('exit-seconds', 1, 6, 2) * 1000),
        'requireInternet': yn('require-internet', bool(start)), 'requireWifi': yn('require-wifi', False), 'requireLocation': yn('require-location', False),
        'offlineTitle': text('offline-title', 'No internet'), 'offlineMessage': text('offline-message', 'Connect to the internet to continue. This app will open by itself when you are back online.'),
        'notifications': yn('permission-notifications', False), 'keepScreenOn': yn('keep-screen-on', False), 'zoom': yn('zoom', False),
        'textZoom': int(num('text-size', 50, 200, 100)), 'userAgent': text('user-agent', ''), 'openLinks': word('open-links', ('inside', 'browser'), 'inside')}
json.dump(conf, open(os.path.join(assets, 'config.json'), 'w'))
json.dump({'appId': pkg, 'versionName': vname, 'versionCode': vcode}, open(os.path.join(tpl, 'config.json'), 'w'))
print('made', pkg, vname, vcode)
