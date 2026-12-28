# Draws the Jio tv+ logo from one set of outlines: PNGs for the Android tile and icon, SVG for the sign-in screen.
# Use: python3 draw.py <app res folder> <logo.svg> [preview.png]
import re, sys
from PIL import Image, ImageDraw
RED, WHITE, DARK = '#e41e26', '#ffffff', '#1b1b1d'
CIRCLE = (316, 188, 332)
JIO = ['M173 82Q173 54 201 54H224Q252 54 252 82V200C252 270 215 311 150 311C105 311 69 292 69 258C69 240 80 228 96 221C108 236 122 244 142 244C163 244 173 232 173 212Z',
       'M276 140Q276 112 304 112H324Q352 112 352 140V279Q352 307 324 307H304Q276 307 276 279Z',
       'M274 59C274 36 291 22 315 22C339 22 356 36 356 59C356 81 339 95 315 95C291 95 274 81 274 59Z',
       'M369 211C369 149 412 109 474 109C537 109 580 149 580 211C580 272 537 312 474 312C412 312 369 272 369 211Z']
HOLE = 'M433 211C433 184 449 167 474 167C500 167 516 184 516 211C516 237 500 254 474 254C449 254 433 237 433 211Z'
TV = ['M723 21H773V88H816V123H773V235C773 260 782 271 803 271C809 271 814 270 818 269V307C808 311 798 312 786 312C745 312 723 288 723 245V123H687V88H723Z',
      'M832 88H886L934 252L986 88H1037L964 307H905Z',
      'M1079 141H1191V24H1243V141H1356V191H1243V307H1191V191H1079Z']

def outline(path):
    pts, x, y = [], 0, 0
    for c, args in re.findall(r'([MHVLQCZ])([^MHVLQCZ]*)', path):
        a = [float(n) for n in args.split()]
        if c in 'ML': x, y = a; pts.append((x, y))
        elif c == 'H': x = a[0]; pts.append((x, y))
        elif c == 'V': y = a[0]; pts.append((x, y))
        elif c in 'QC':
            p = [(x, y)] + list(zip(a[::2], a[1::2]))
            for i in range(1, 41):
                q, t = p, i / 40
                while len(q) > 1: q = [((1-t)*u[0]+t*v[0], (1-t)*u[1]+t*v[1]) for u, v in zip(q, q[1:])]
                pts.append(q[0])
            x, y = p[-1]
    return pts

def draw(w, h, left, top, width, bg, whole=True, ss=6):
    im = Image.new('RGBA', (w*ss, h*ss), bg); d = ImageDraw.Draw(im); k = w*ss/width
    fill = lambda path, f: d.polygon([((x-left)*k, (y-top)*k) for x, y in outline(path)], fill=f)
    cx, cy, r = CIRCLE
    d.ellipse([(cx-r-left)*k, (cy-r-top)*k, (cx+r-left)*k, (cy+r-top)*k], fill=RED)
    for p in JIO + (TV if whole else []): fill(p, WHITE)
    fill(HOLE, RED)
    return im.resize((w, h), Image.LANCZOS)

L, R = CIRCLE[0]-CIRCLE[2], 1356
def tile(w, h, f, part=.74):
    v = (R-L)/part; draw(w, h, (L+R)/2-v/2, CIRCLE[1]-v*h/w/2, v, DARK).convert('RGB').save(f, optimize=True)

if sys.argv[1] == '--lg':                                 # icons for the LG app: draw.py --lg <app folder>
    for n, size in (('icon', 80), ('largeIcon', 130)):
        draw(size, size, CIRCLE[0]-344, CIRCLE[1]-344, 688, (0, 0, 0, 0), False).save(f'{sys.argv[2]}/{n}.png', optimize=True)
    Image.new('RGB', (1920, 1080), '#07090f').save(sys.argv[2]+'/splash.png', optimize=True)
    sys.exit()

res, svg = sys.argv[1:3]
tile(640, 360, res+'/drawable-xhdpi/banner.png'); tile(320, 180, res+'/drawable/banner.png')
for n, s in (('hdpi', 72), ('xhdpi', 96), ('xxhdpi', 144), ('xxxhdpi', 192)):
    draw(s, s, CIRCLE[0]-344, CIRCLE[1]-344, 688, (0, 0, 0, 0), False).save(f'{res}/mipmap-{n}/ic_launcher.png', optimize=True)
open(svg, 'w').write(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{L} {CIRCLE[1]-CIRCLE[2]} {R-L} {CIRCLE[2]*2}"><circle cx="{CIRCLE[0]}" cy="{CIRCLE[1]}" r="{CIRCLE[2]}" fill="{RED}"/><path fill="#fff" d="{"".join(JIO+TV)}"/><path fill="{RED}" d="{HOLE}"/></svg>\n')
if len(sys.argv) > 3: tile(960, 540, sys.argv[3])
