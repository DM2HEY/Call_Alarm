from PIL import Image, ImageDraw, ImageFont, ImageFilter
import math
import os
OUT=os.path.join(os.path.dirname(os.path.abspath(__file__)),'..')+'/'
FB='/usr/share/fonts/truetype/dejavu/DejaVuSans-BoldOblique.ttf'
FS='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
def lerp(a,b,t): return tuple(int(a[i]+(b[i]-a[i])*t) for i in range(3))
def vgrad(w,h,stops):
    im=Image.new('RGB',(w,h));d=ImageDraw.Draw(im)
    for y in range(h):
        t=y/(h-1)
        for i in range(len(stops)-1):
            if stops[i][0]<=t<=stops[i+1][0]:
                u=(t-stops[i][0])/(stops[i+1][0]-stops[i][0]);c=lerp(stops[i][1],stops[i+1][1],u);break
        d.line([(0,y),(w,y)],fill=c)
    return im
def bell(S,cx,cy,sz,col=(255,255,255,255)):
    """Glocke mit Klöppel und Schallwellen, auf RGBA-Ebene der Größe S"""
    k=4;L=Image.new('RGBA',(S*k,S*k),(0,0,0,0));d=ImageDraw.Draw(L)
    cx*=k;cy*=k;u=sz*k/100
    d.ellipse([cx-9*u,cy-46*u,cx+9*u,cy-30*u],fill=col)
    d.pieslice([cx-34*u,cy-42*u,cx+34*u,cy+26*u],180,360,fill=col)
    d.polygon([(cx-34*u,cy-8*u),(cx+34*u,cy-8*u),(cx+46*u,cy+30*u),(cx-46*u,cy+30*u)],fill=col)
    d.rounded_rectangle([cx-50*u,cy+26*u,cx+50*u,cy+38*u],radius=6*u,fill=col)
    d.pieslice([cx-12*u,cy+30*u,cx+12*u,cy+56*u],0,180,fill=col)
    for r,a in ((62,.9),(80,.6)):
        w=int(7*u)
        for s in (-1,1):
            bb=[cx-r*u,cy-r*u*1.0-4*u,cx+r*u,cy+r*u-4*u]
            d.arc(bb,(-38 if s<0 else 142)+(180 if False else 0)-0,(38 if s<0 else 218),fill=(0,229,255,int(255*a)),width=w)
    return L.resize((S,S),Image.LANCZOS)
# --- Symbol 1024 (Hintergrund + Glocke)
S=1024
bg=vgrad(S,S,[(0,(42,10,70)),(.6,(122,27,107)),(1,(255,106,61))]).convert('RGBA')
m=Image.new('L',(S,S),0);ImageDraw.Draw(m).rounded_rectangle([0,0,S,S],radius=220,fill=255)
ic=Image.new('RGBA',(S,S),(0,0,0,0));ic.paste(bg,(0,0),m)
ic.alpha_composite(bell(S,512,520,500,(255,255,255,255)))
ic.save(OUT+'logo/callalarm-1024.png')
# --- adaptives Vordergrundsymbol 432 px (Hintergrund: Farbe #2A0A46, Glocke in Sicherheitszone)
F=432
fg=bell(F,216,222,205,(255,138,31,255))
fg.save(OUT+'app/src/main/res/mipmap-xxxhdpi/ic_foreground.png')
# --- Banner 1280x640
W,H=1280,640
b=vgrad(W,H,[(0,(21,10,38)),(.55,(42,15,69)),(.85,(106,27,107)),(1,(255,106,61))]).convert('RGBA')
d=ImageDraw.Draw(b)
# Sonne mit Streifen
sun=Image.new('RGBA',(W,H),(0,0,0,0));sd=ImageDraw.Draw(sun)
cx,cy,r=1090,500,150
for y in range(cy-r,cy+r):
    t=(y-(cy-r))/(2*r);c=lerp((255,210,61),(255,61,154),t)
    half=math.sqrt(max(r*r-(y-cy)**2,0));sd.line([(cx-half,y),(cx+half,y)],fill=c+(255,))
for i in range(8):
    y=cy+20+i*28;sd.rectangle([0,y,W,y+3+i*2],fill=(0,0,0,0))
sm=Image.new('L',(W,H),255);smd=ImageDraw.Draw(sm)
for i in range(8):
    y=cy+10+i*28;smd.rectangle([0,y,W,y+3+i*2],fill=0)
sun.putalpha(Image.composite(sun.split()[3],Image.new('L',(W,H),0),sm))
b.alpha_composite(sun)
# Horizont-Gitter
d=ImageDraw.Draw(b);hy=520
d.rectangle([0,hy,W,H],fill=(21,10,38,255))
for i in range(-14,15):
    d.line([(W/2+i*40,hy),(W/2+i*190,H)],fill=(0,229,255,110),width=2)
for j in range(7):
    y=hy+(j**1.7)*9+4;d.line([(0,y),(W,y)],fill=(255,61,154,130),width=2)
d.line([(0,hy),(W,hy)],fill=(0,229,255,255),width=3)
# Glocke groß mit Glühen
g=Image.new('RGBA',(W,H),(0,0,0,0))
bl=bell(W,215,320,330,(255,255,255,255))
glow=bl.filter(ImageFilter.GaussianBlur(22));b.alpha_composite(glow);b.alpha_composite(bl)
# Texte
def text(xy,s,font,fill,glow=None,anchor='la'):
    if glow:
        gl=Image.new('RGBA',(W,H),(0,0,0,0));ImageDraw.Draw(gl).text(xy,s,font=font,fill=glow,anchor=anchor)
        b.alpha_composite(gl.filter(ImageFilter.GaussianBlur(10)))
    ImageDraw.Draw(b).text(xy,s,font=font,fill=fill,anchor=anchor)
ft=ImageFont.truetype(FB,112)
# Verlaufstitel
tl=Image.new('L',(W,H),0);ImageDraw.Draw(tl).text((430,70),'CALL ALARM',font=ft,fill=255)
tg=vgrad(W,H,[(0,(255,210,61)),(.35,(255,61,154)),(.5,(180,92,255)),(1,(180,92,255))]).convert('RGBA')
sh=Image.new('RGBA',(W,H),(0,0,0,0));ImageDraw.Draw(sh).text((430,70),'CALL ALARM',font=ft,fill=(255,61,154,255))
b.alpha_composite(sh.filter(ImageFilter.GaussianBlur(14)))
tg.putalpha(tl);b.alpha_composite(tg)
text((434,215),'Prüfung bestanden –',ImageFont.truetype(FS,46),(251,234,255,255))
text((434,272),'warten auf das Rufzeichen.',ImageFont.truetype(FS,46),(251,234,255,255))
text((434,345),'Call Alarm hilft.',ImageFont.truetype(FB,50),(0,229,255,255),glow=(0,229,255,200))
# Rufzeichen-Schild
sx,sy=434,430
d=ImageDraw.Draw(b)
d.rounded_rectangle([sx,sy,sx+300,sy+78],radius=14,fill=(255,255,255,255),outline=(255,61,154,255),width=5)
d.text((sx+150,sy+40),'DL*ABC',font=ImageFont.truetype(FS,48),fill=(42,10,70,255),anchor='mm')
text((sx+322,sy+40),'→ freigegeben! 🔔'.replace(' 🔔',''),ImageFont.truetype(FS,34),(255,210,61,255),glow=(255,138,31,200),anchor='lm')
text((W-24,H-20),'Android-App · DM2HEY',ImageFont.truetype(FS,24),(199,166,230,255),anchor='rd')
b.convert('RGB').save(OUT+'banner/call-alarm-banner.png')
