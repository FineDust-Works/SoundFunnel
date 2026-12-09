"""Rebuild the C / Wave Funnel identity. Requires Pillow; no generated-image dependency."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont
import json

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'assets/brand'
OUT.mkdir(parents=True, exist_ok=True)
ORANGE = '#FF7900'
# One geometry shared by SVG, Android vectors and raster exports.
SHAPES = [
 [('M',18,47),('C',18,11,72,11,72,47),('L',72,209),('C',72,245,18,245,18,209),('Z',)],
 [('M',86,79),('C',86,43,140,43,140,79),('L',140,177),('C',140,213,86,213,86,177),('Z',)],
 [('M',154,96),('C',154,83,165,81,176,91),('C',195,108,209,112,230,112),('C',244,112,244,144,230,144),('C',209,144,195,148,176,165),('C',165,175,154,173,154,160),('Z',)]
]
PATHS = [' '.join(str(c[0])+','.join(map(str,c[1:])) for c in shape) for shape in SHAPES]
def svg(content, w, h):
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">{content}</svg>\n'
mark = ''.join(f'<path fill="{ORANGE}" d="{p}"/>' for p in PATHS)
(OUT/'symbol.svg').write_text(svg(mark,256,256))
(OUT/'logo.svg').write_text(svg(f'<g transform="translate(0 8) scale(.45)">{mark}</g><text x="130" y="85" font-family="Segoe UI,Arial,sans-serif" font-size="62" font-weight="700" fill="#151E29">SoundFunnel</text>',550,132))
def render_symbol(size):
    scale=size/256
    im=Image.new('RGBA',(size,size))
    draw=ImageDraw.Draw(im)
    for shape in SHAPES:
        points=[]
        for cmd in shape:
            if cmd[0] in ('M','L'):
                current=(cmd[1],cmd[2]); points.append(current)
            elif cmd[0]=='C':
                a=current; b=cmd[1:3]; c=cmd[3:5]; d=cmd[5:7]
                for n in range(1,41):
                    t=n/40; u=1-t
                    points.append(tuple(u**3*a[k]+3*u*u*t*b[k]+3*u*t*t*c[k]+t**3*d[k] for k in (0,1)))
                current=d
        draw.polygon([(x*scale,y*scale) for x,y in points],fill=ORANGE)
    return im
def symbol(size):
    return render_symbol(size*4).resize((size,size),Image.Resampling.LANCZOS)
symbol(2048).resize((512,512),Image.Resampling.LANCZOS).save(OUT/'symbol.png')
icon=Image.new('RGBA',(1024,1024),'#FFF9F2')
icon.alpha_composite(symbol(720),(152,152))
icon.save(OUT/'app-icon.png')
icon.save(ROOT/'windows/SoundFunnel/SoundFunnel.ico',sizes=[(16,16),(20,20),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
font=ImageFont.truetype('C:/Windows/Fonts/segoeuib.ttf',104)
logo=Image.new('RGBA',(1100,264))
logo.alpha_composite(symbol(224),(0,20))
ImageDraw.Draw(logo).text((250,58),'SoundFunnel',font=font,fill='#151E29')
logo.save(OUT/'logo.png')
cover=Image.new('RGB',(1600,900),'#FFF9F2')
cover.paste(symbol(330),(635,125),symbol(330))
draw=ImageDraw.Draw(cover)
draw.text((800,520),'SoundFunnel',font=font,fill='#151E29',anchor='mm')
draw.text((800,630),'ALL YOUR SOUND. ONE PLACE.',font=ImageFont.truetype('C:/Windows/Fonts/segoeui.ttf',32),fill='#6B625B',anchor='mm')
cover.save(OUT/'cover.png')
res=ROOT/'android/app/src/main/res'
def vector(name,color,background=False,adaptive=False):
    body=('<path android:fillColor="#FFF9F2" android:pathData="M0,0h108v108h-108z"/>' if background else '')
    body+='<group android:scaleX="0.23" android:scaleY="0.23" android:translateX="24.56" android:translateY="24.56">' if adaptive else '<group>'
    body+=''.join(f'<path android:fillColor="{color}" android:pathData="{p}"/>' for p in PATHS)+'</group>'
    v=108 if adaptive else 256
    (res/f'drawable/{name}.xml').write_text(f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{v}dp" android:height="{v}dp" android:viewportWidth="{v}" android:viewportHeight="{v}">{body}</vector>\n')
vector('ic_soundfunnel',ORANGE,True,True)
vector('ic_soundfunnel_foreground',ORANGE,False,True)
vector('ic_soundfunnel_mark',ORANGE)
vector('ic_soundfunnel_notification','#FFFFFF')
(res/'mipmap-anydpi-v26').mkdir(exist_ok=True)
(res/'mipmap-anydpi-v26/ic_launcher.xml').write_text('<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android"><background android:drawable="@color/icon_background"/><foreground android:drawable="@drawable/ic_soundfunnel_foreground"/><monochrome android:drawable="@drawable/ic_soundfunnel_foreground"/></adaptive-icon>\n')
(res/'values/icon_colors.xml').write_text('<resources><color name="icon_background">#FFF9F2</color></resources>\n')
print('Generated brand assets, Android vectors and Windows multi-size ICO')
