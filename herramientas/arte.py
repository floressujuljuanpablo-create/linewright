from PIL import Image, ImageDraw
import sys
# Uso: arte.py carpeta_de_texturas [muestra.png]
R=sys.argv[1].rstrip("/")+"/"
S=8; C=64*S   # cada icono en 64x64, dibujado 8 veces mas grande
def cell(fn):
    im=Image.new("L",(C,C),0); d=ImageDraw.Draw(im); fn(P(d)); return im.resize((64,64),Image.LANCZOS)
class P:
    def __init__(s,d): s.d=d
    def ln(s,pts,w=6,f=255):
        q=[(x*S,y*S) for x,y in pts]; s.d.line(q,fill=f,width=int(w*S),joint="curve")
        for x,y in (q[0],q[-1]): r=w*S/2; s.d.ellipse((x-r,y-r,x+r,y+r),fill=f)
    def ci(s,x,y,r,w=0,f=255):
        b=[(x-r)*S,(y-r)*S,(x+r)*S,(y+r)*S]
        s.d.ellipse(b,fill=f) if not w else s.d.ellipse(b,outline=f,width=int(w*S))
    def arc(s,x,y,r,a,b,w=6): s.d.arc([(x-r)*S,(y-r)*S,(x+r)*S,(y+r)*S],a,b,fill=255,width=int(w*S))
    def re(s,x0,y0,x1,y1,r=4,w=0,f=255):
        b=[x0*S,y0*S,x1*S,y1*S]
        s.d.rounded_rectangle(b,r*S,fill=f) if not w else s.d.rounded_rectangle(b,r*S,outline=f,width=int(w*S))
    def po(s,pts,f=255): s.d.polygon([(x*S,y*S) for x,y in pts],fill=f)
def search(p): p.ci(27,27,17,6); p.ln([(40,40),(54,54)],7)
def clock(p): p.ci(32,32,24,5); p.ln([(32,18),(32,33),(42,39)],5)
def gauge(p): p.arc(32,37,24,170,370,6); p.ln([(32,38),(44,24)],5); p.ci(32,38,5); p.ln([(10,50),(54,50)],5)
def save(p): p.po([(9,9),(45,9),(55,19),(55,55),(9,55)]); p.re(18,9,40,24,2,f=0); p.re(31,12,36,21,1); p.ci(32,40,8,f=0)
def share(p): p.ln([(48,14),(16,32),(48,50)],5); p.ci(48,14,8); p.ci(16,32,8); p.ci(48,50,8)
def trash(p): p.re(10,13,54,19,2); p.re(24,7,40,15,2); p.po([(14,23),(50,23),(46,57),(18,57)]); p.ln([(26,30),(27,49)],3,0); p.ln([(38,30),(37,49)],3,0)
def load(p): p.ln([(32,8),(32,38)],7); p.ln([(19,27),(32,40),(45,27)],7); p.ln([(12,54),(52,54)],7)
def plus(p): p.ln([(32,12),(32,52)],7); p.ln([(12,32),(52,32)],7)
def sheet(p): p.po([(12,6),(38,6),(52,20),(52,58),(12,58)]); p.po([(38,6),(38,20),(52,20)],110); p.ln([(32,29),(32,49)],5,0); p.ln([(22,39),(42,39)],5,0)
def bolt(p): p.po([(38,4),(13,36),(29,36),(24,60),(51,25),(34,25)])
def pencil(p): p.po([(10,54),(13,41),(41,13),(51,23),(23,51)]); p.po([(44,10),(48,6),(58,16),(54,20)])
def center(p):
    for x,y in((10,10),(54,10),(10,54),(54,54)):
        a=12 if x<32 else -12; b=12 if y<32 else -12; p.ln([(x+a,y),(x,y),(x,y+b)],5)
    p.ci(32,32,8)
def expand(p): p.ln([(18,24),(32,10),(46,24)],6); p.ln([(18,40),(32,54),(46,40)],6)
def compact(p): p.ln([(18,8),(32,22),(46,8)],6); p.ln([(18,56),(32,42),(46,56)],6)
def tools(p):
    p.ln([(20,20),(52,54)],8); p.po([(6,20),(20,6),(30,16),(16,30)])
    p.ln([(42,24),(12,54)],8); p.ci(46,18,13); p.po([(46,18),(47,1),(64,17)],0)
def mountain(p): p.po([(3,54),(23,18),(35,40),(42,29),(61,54)]); p.po([(23,18),(16,31),(22,29),(26,34),(30,31)],60)
def spare(p): p.re(8,24,56,56,4); p.po([(8,20),(16,8),(48,8),(56,20)]); p.re(24,24,40,36,2,f=0)
def check(p): p.ln([(10,34),(26,50),(54,16)],9)
def close(p): p.ln([(14,14),(50,50)],7); p.ln([(50,14),(14,50)],7)
def book(p): p.po([(4,12),(24,12),(30,16),(30,54),(24,50),(4,50)]); p.po([(60,12),(40,12),(34,16),(34,54),(40,50),(60,50)])
def reset(p): p.arc(32,34,21,-50,230,6); p.po([(34,2),(34,26),(52,14)])
def minus(p): p.ln([(12,32),(52,32)],7)
def hand(p): p.ci(32,32,24,5); p.arc(32,25,9,180,400,5); p.ln([(37,32),(32,36),(32,40)],5); p.ci(32,48,3.4)
def lista(p):
    for y in (14,32,50): p.ci(11,y,5); p.ln([(24,y),(56,y)],6)
def copy(p): p.re(8,8,42,44,4,5); p.re(22,20,56,58,4,f=0); p.re(22,20,56,58,4,5); p.ln([(31,33),(47,33)],4); p.ln([(31,45),(47,45)],4)
def paste(p): p.re(10,10,54,59,5,5); p.re(20,4,44,17,3); p.ln([(32,26),(32,48)],5); p.ln([(23,40),(32,49),(41,40)],5)
def chest(p): p.re(6,12,58,54,4,5); p.ln([(8,30),(56,30)],5); p.re(26,24,38,40,2)
def plan(p): p.re(4,8,26,26,2); p.re(38,22,60,40,2); p.re(4,38,26,56,2); p.ln([(26,17),(33,17),(33,47),(26,47)],4); p.ln([(33,31),(38,31)],4)
def ghost(p):
    for a,b in [((32,6),(56,18)),((56,18),(56,46)),((56,46),(32,58)),((32,58),(8,46)),((8,46),(8,18)),((8,18),(32,6)),((8,18),(32,30)),((32,30),(56,18)),((32,30),(32,58))]:
        for k in (0,.4,.8):
            q=min(1,k+.24); p.ln([(a[0]+(b[0]-a[0])*k,a[1]+(b[1]-a[1])*k),(a[0]+(b[0]-a[0])*q,a[1]+(b[1]-a[1])*q)],5)
def space(p):
    p.re(18,8,56,46,2,5)
    p.ln([(6,8),(6,46)],4); p.ln([(2,8),(10,8)],4); p.ln([(2,46),(10,46)],4)
    p.ln([(18,58),(56,58)],4); p.ln([(18,54),(18,62)],4); p.ln([(56,54),(56,62)],4)
def team(p):
    p.ci(22,20,10); p.po([(4,54),(6,40),(14,33),(30,33),(38,40),(40,54)])
    p.ci(45,24,8); p.po([(45,54),(44,38),(40,35),(51,35),(58,41),(60,54)])
def tree(p): p.po([(32,3),(52,28),(43,28),(56,46),(8,46),(21,28),(12,28)]); p.re(27,46,37,61,1)
L=[search,clock,gauge,save,share,trash,load,plus,sheet,bolt,pencil,center,expand,compact,tools,mountain,spare,check,close,book,reset,minus,hand,lista,copy,paste,chest,plan,ghost,space,team,tree]
out=Image.new("RGBA",(512,256),(255,255,255,0))
for i,f in enumerate(L):
    a=cell(f); c=Image.new("RGBA",(64,64),(255,255,255,255)); c.putalpha(a); out.paste(c,((i%8)*64,(i//8)*64))
out.save(R+"gui/iconos.png")
# compas de dibujo (el eje arriba, al centro)
N=128*8; u=N/128; im=Image.new("RGBA",(N,N),(0,0,0,0)); d=ImageDraw.Draw(im)
def poly(p,c): d.polygon([(x*u,y*u) for x,y in p],fill=c)
G=(51,57,59,255); CU=(185,89,47,255); CL=(226,150,104,255)
poly([(57,14),(64,14),(46,104),(38,122),(36,102)],G); poly([(64,14),(71,14),(92,102),(88,108),(82,104)],G)
poly([(59,20),(62,20),(46,96),(42,96)],(110,118,120,255))
poly([(80,96),(94,92),(100,120),(94,127),(88,122)],CU); poly([(83,97),(87,96),(93,121),(91,122)],CL)
d.rounded_rectangle((59*u,0,69*u,14*u),2*u,fill=G); d.ellipse((53*u,8*u,75*u,30*u),fill=CU); d.ellipse((58*u,13*u,70*u,25*u),fill=CL); d.ellipse((61*u,16*u,67*u,22*u),fill=G)
im.resize((128,128),Image.LANCZOS).save(R+"gui/compas.png")
# portaplanos: tubo de cobre en diagonal con una hoja asomada
i=Image.new("RGBA",(16,16),(0,0,0,0))
for y in range(16):
    for x in range(16):
        a,b=x+15-y,x+y-15     # a lo largo, a lo ancho
        if 25<=a<=28 and -2<=b<=2: i.putpixel((x,y),(247,241,224,255) if b<1 else (206,196,170,255))
        if 4<=a<=25 and -4<=b<=4:
            cap=a<=7 or a>=22; edge=abs(b)==4 or a in (4,25)
            c=(38,30,28,255) if edge else ((104,112,114) if b<0 else (72,79,82)) if cap else ((236,164,116) if b<=-2 else (201,108,64) if b<2 else (150,70,38))
            i.putpixel((x,y),tuple(c)[:3]+(255,))
i.save(R+"item/estuche.png")
# lamina: hoja crema con una linea de produccion dibujada
j=Image.new("RGBA",(16,16),(0,0,0,0)); q=ImageDraw.Draw(j)
q.rectangle((2,1,13,14),fill=(245,240,227,255),outline=(92,84,70,255)); q.point([(13,1)],(0,0,0,0)); q.point([(12,1),(12,2),(13,2)],(92,84,70,255))
C=(185,89,47,255); S=(51,57,59,255)
q.rectangle((4,3,6,5),fill=S); q.rectangle((4,8,6,10),fill=S); q.rectangle((9,5,11,8),fill=C); q.point([(7,4),(8,4),(8,5),(7,9),(8,9),(8,8)],C); q.line((4,12,11,12),fill=(150,140,120,255))
j.save(R+"item/lamina.png")
Image.new("RGBA",(16,16),(245,240,227,255)).save(R+"block/lamina_fondo.png")
# tablero de control: marco de cobre, pantalla oscura y un foco por renglon
q=Image.new("RGBA",(16,16),(0,0,0,0)); p=ImageDraw.Draw(q)
p.rectangle((1,2,14,13),fill=(51,57,59,255)); p.rectangle((2,3,13,12),fill=CU); p.rectangle((3,4,12,11),fill=(28,35,34,255))
p.line((2,3,13,3),fill=CL)
for y,c,w in((5,(111,203,134,255),11),(7,(111,203,134,255),9),(9,(240,100,79,255),10)):
    p.point((4,y),fill=c); p.line((6,y,w,y),fill=(241,235,220,255)); 
q.save(R+"item/tablero.png")
Image.new("RGBA",(16,16),(51,57,59,255)).save(R+"block/tablero.png")
if len(sys.argv)>2:      # hoja de muestra para revisar
    v=Image.new("RGBA",(1130,420),(224,217,201,255)); k=Image.new("RGBA",out.size,(51,57,59,255)); k.putalpha(out.getchannel("A")); v.alpha_composite(k.resize((768,384)),(10,10))
    v.alpha_composite(Image.open(R+"gui/compas.png"),(800,10)); v.alpha_composite(i.resize((160,160),0),(790,200)); v.alpha_composite(j.resize((160,160),0),(960,200)); v.save(sys.argv[2])
