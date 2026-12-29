import json,math,os,struct,sys
from PIL import Image,ImageDraw
W,H,S=264,150,4
BG=(0,0,0);EYE=(110,240,205);PINK=(255,110,150);BLUE=(90,170,255);RED=(255,120,90)
out=sys.argv[2];os.makedirs(out,exist_ok=True)
raw=open(sys.argv[1],'rb').read()[0x800000:]
nf,ck0,ln0=struct.unpack('<III',raw[:12]);raw=raw[12:12+ln0]
assert ck0==sum(raw)&0xffff
stock={}
for i in range(nf):
    e=raw[i*44:i*44+44];sz,of=struct.unpack('<II',e[32:40]);p=nf*44+of
    stock[e[:32].split(b'\0')[0].decode()]=raw[p+2:p+2+sz]
def pal():
    p=[]
    for c in(EYE,PINK,BLUE,RED):
        for i in range(16):p+=[c[k]*i//15 for k in range(3)]
    return p+[0]*(768-len(p))
PAL=Image.new('P',(1,1));PAL.putpalette(pal())
class F:
    def __init__(s):s.i=Image.new('RGB',(W*S,H*S),BG);s.d=ImageDraw.Draw(s.i)
    def box(s,cx,cy,w,h,r=None,c=EYE):
        h=max(h,8);r=min(w,h)/2 if r is None else min(r,w/2,h/2)
        s.d.rounded_rectangle([(cx-w/2)*S,(cy-h/2)*S,(cx+w/2)*S,(cy+h/2)*S],r*S,fill=c)
    def dot(s,cx,cy,r,c):s.d.ellipse([(cx-r)*S,(cy-r)*S,(cx+r)*S,(cy+r)*S],fill=c)
    def poly(s,p,c):s.d.polygon([(x*S,y*S) for x,y in p],fill=c)
    def arc(s,cx,cy,rx,ry,a,b,w=12,c=EYE):
        n=60
        for k in range(n+1):
            t=math.radians(a+(b-a)*k/n);s.dot(cx+rx*math.cos(t),cy+ry*math.sin(t),w/2,c)
    def heart(s,cx,cy,r,c=PINK):
        s.poly([(cx+r*16*math.sin(t)**3/16,cy-r*(13*math.cos(t)-5*math.cos(2*t)-2*math.cos(3*t)-math.cos(4*t))/16) for t in[2*math.pi*k/90 for k in range(90)]],c)
    def z(s,x,y,q,c=BLUE):
        for a,b in(((x,y),(x+q,y)),((x+q,y),(x,y+q)),((x,y+q),(x+q,y+q))):
            for k in range(21):s.dot(a[0]+(b[0]-a[0])*k/20,a[1]+(b[1]-a[1])*k/20,max(1.8,q/9),c)
    def done(s):return s.i.resize((W,H),Image.LANCZOS).quantize(palette=PAL,dither=Image.Dither.NONE)
L,R,CY=82,182,76
def eyes(dx=0,dy=0,h=88,w=56,hr=None,c=EYE):
    f=F();f.box(L+dx,CY+dy,w,h,24,c);f.box(R+dx,CY+dy,w,h if hr is None else hr,24,c);return f
def neutral():
    b=[(eyes(h=x),60) for x in(50,8,50)]
    return [(eyes(),2200)]+b+[(eyes(),1400),(eyes(dx=-9),90),(eyes(dx=-18),900),(eyes(dx=-9),90),(eyes(),700),(eyes(dx=9),90),(eyes(dx=18),900),(eyes(dx=9),90)]+[(eyes(),900)]+b
def happy():
    r=[]
    for dy in(0,-5,-9,-5):
        f=F()
        for x in(L,R):f.arc(x,CY+22+dy,30,38,200,340,15)
        r.append((f,130))
    return r
def sleepy():
    r=[]
    for k in range(6):
        f=F();dy=2*math.sin(2*math.pi*k/6)
        for x in(L,R):f.arc(x,CY+10+dy,28,16,15,165,11)
        for j in range(k//2+1):f.z(198+j*17,46-j*17,10+j*4)
        r.append((f,450))
    return r
def loving():
    r=[]
    for q in(34,38,42,38):
        f=F();f.heart(L,CY,q);f.heart(R,CY,q);r.append((f,160))
    return r
def sad():
    r=[]
    for k in range(6):
        f=eyes(dy=6,h=70)
        f.poly([(L-34,0),(L+34,0),(L+34,42),(L-34,72)],BG);f.poly([(R-34,0),(R+34,0),(R+34,72),(R-34,42)],BG)
        if k: f.dot(L-6,100+k*7,6,BLUE);f.poly([(L-11.5,98+k*7),(L-.5,98+k*7),(L-6,86+k*7)],BLUE)
        r.append((f,220))
    return r
def angry():
    r=[]
    for dx in(-2,2):
        f=eyes(dx=dx,dy=6,h=74,c=RED)
        f.poly([(L-36,0),(L+36,0),(L+36,76),(L-36,40)],BG);f.poly([(R-36,0),(R+36,0),(R+36,40),(R-36,76)],BG)
        r.append((f,150))
    return r
def surprised():
    return [(eyes(h=88),120),(eyes(h=108,w=66),160),(eyes(h=118,w=72),1100),(eyes(h=108,w=66),160)]
def thinking():
    r=[]
    for k in range(6):
        f=eyes(dx=12,dy=-10,h=66,hr=48)
        for j in range(k%3+1):f.dot(112+j*20,134,5,BLUE)
        r.append((f,380))
    return r
def winking():
    def w():
        f=F();f.box(L,CY,56,88,24);f.arc(R,CY+22,30,34,200,340,15);return f
    return [(eyes(),700),(eyes(hr=40),70),(w(),800),(eyes(hr=40),70)]
A={f.__name__:f for f in(neutral,happy,sleepy,loving,sad,angry,surprised,thinking,winking)}
M={'neutral':'neutral','relaxed':'happy','happy':'happy','laughing':'happy','funny':'happy','delicious':'happy','confident':'happy','cool':'winking','winking':'winking','silly':'winking','loving':'loving','kissy':'loving','sleepy':'sleepy','sad':'sad','crying':'sad','angry':'angry','surprised':'surprised','shocked':'surprised','thinking':'thinking','confused':'thinking','embarrassed':'thinking'}
for n,fn in A.items():
    fr=fn();im=[f.done() for f,_ in fr]
    im[0].save(f'{out}/{n}.gif',save_all=True,append_images=im[1:],duration=[d for _,d in fr],loop=0,disposal=1,optimize=False)
idx=json.loads(stock['index.json'])
assert set(e['name'] for e in idx['emoji_collection'])==set(M)
idx['emoji_collection']=[{'name':k,'file':v+'.gif'} for k,v in M.items()]
sk={'text_color':'#FFFFFF','background_color':'#000000'};idx['skin']={'light':sk,'dark':sk}
files=[(idx['text_font'],stock[idx['text_font']]),('srmodels.bin',stock['srmodels.bin']),('index.json',json.dumps(idx,indent=1).encode())]
files+=[(n+'.gif',open(f'{out}/{n}.gif','rb').read()) for n in A]
t=b'';d=b''
for n,b in files:
    t+=struct.pack('<32sIIHH',n.encode(),len(b),len(d),0,0);d+=b'ZZ'+b
body=t+d
open(out+'/assets.bin','wb').write(struct.pack('<III',len(files),sum(body)&0xffff,len(body))+body)
print({n:os.path.getsize(f'{out}/{n}.gif') for n in A},12+len(body))
