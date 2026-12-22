"""Bakes central New Delhi into one small binary for the 3D scene. See site/ATTRIBUTION.md for sources."""
import osmium,json,math,re,struct,sys,random
import shapely, shapely.wkt, shapely.wkb, numpy
from shapely.geometry import LineString,Polygon,Point,box,MultiPolygon
from shapely.strtree import STRtree
from shapely.ops import unary_union
LAT0,LON0=28.6200,77.2235
KX=111320*math.cos(math.radians(LAT0)); KY=110850
xy=lambda lon,lat:((lon-LON0)*KX,-(lat-LAT0)*KY)
net=json.load(open('city/net.json'));R=json.load(open('city/route.json'))
_k=[i for i,l in enumerate(R['L']) if l<R['L'][-1]-24]
route=LineString(R['pts'][:_k[-1]+1]).simplify(.4)
G0=Point(xy(77.22950,28.61291))
B=box(-2250,-2750,2350,2750)
# ---- areas
areas=[]
class A(osmium.SimpleHandler):
    def __init__(s): super().__init__(); s.f=osmium.geom.WKBFactory()
    def area(s,a):
        t=a.tags; k=None
        if t.get('natural')=='water' or t.get('leisure')=='swimming_pool': k=1
        elif t.get('leisure') in('park','garden','pitch','common','golf_course') or t.get('landuse') in('grass','recreation_ground','forest','cemetery','allotments') or t.get('natural') in('wood','grassland'): k=0
        if k is None: return
        try: g=shapely.wkb.loads(s.f.create_multipolygon(a),hex=True)
        except Exception: return
        g=shapely.transform(g,lambda c: numpy.array([xy(x,y) for x,y in c]))
        g=g.intersection(B)
        if g.area>120: areas.append((k,g))
A().apply_file('newdelhi.osm.pbf',locations=True)
def polys(g): return [p for p in (g.geoms if hasattr(g,'geoms') else [g]) if p.geom_type=='Polygon' and p.area>60]
green=unary_union([g.buffer(0) for k,g in areas if k==0]); water=unary_union([g.buffer(0) for k,g in areas if k==1])
A_=[(0,p.simplify(1.0)) for p in polys(green)]+[(1,p.simplify(.6)) for p in polys(water)]
# ---- buildings
random.seed(4); BL=[];roads=[w for w in net['ways'] if w['c']>=2]
rt=STRtree([LineString(w['p']) for w in roads])
cp=Point(xy(77.2197,28.6329))
rows=[json.loads(l) for l in open('city/bld.json',encoding='utf-8')]
gate=None
for j in rows:
    g=shapely.wkt.loads(j['g'])
    for p in (g.geoms if g.geom_type=='MultiPolygon' else [g]):
        p=Polygon([xy(*c[:2]) for c in p.exterior.coords]).buffer(0)
        if p.geom_type!='Polygon' or p.area<25: continue
        d=route.distance(p); 
        if (j.get('nm') or '')=='India Gate': gate=p.centroid; continue
        if not B.contains(p.centroid): continue
        if d>300 and p.area<140: continue
        if d>800 and p.area<330: continue
        if d>1400 and p.area<700: continue
        if d<7 or G0.distance(p)<45: continue
        p=p.simplify(.9 if d<250 else 2.2)
        if p.is_empty or p.geom_type!='Polygon': continue
        h=j['height'] or (j['f'] and j['f']*3.4)
        real=h is not None
        if not real:
            c=cp.distance(p.centroid); a=p.area; u=random.random()
            h=4+u*4+min(6,a**.5*.12)
            if 250<c<1300 and a>350: h=10+u**2*52+min(14,a**.5*.2)
            elif a>900: h=8+u*14
            if c<260: h=9+u*2
        BL.append((list(p.exterior.coords)[:-1],min(120,h),d,real))
print("areas",len(A_));print('buildings',len(BL),'real h',sum(b[3] for b in BL),'verts',sum(len(b[0]) for b in BL),'gate',gate)
# ---- roads
RD=[]
for w in net['ways']:
    if w['c']==0: continue
    l=LineString(w['p']); d=route.distance(l)
    if d>(900 if w['c']==1 else 1e9): continue
    l=l.intersection(B)
    for g in (l.geoms if hasattr(l,'geoms') else [l]):
        if g.geom_type!='LineString' or g.length<6: continue
        RD.append((w['c'],list(g.simplify(.35).coords)))
print('roads',len(RD),sum(len(r[1]) for r in RD))
# ---- trees: along avenues and inside parks
T=[];rb=[]
solid=STRtree([Polygon(b[0]) for b in BL]); allroads=STRtree([LineString(r[1]).buffer([0,4,5.5,7,8.5,9.5,10][r[0]]) for r in RD]); 
gr=[p for k,p in A_ if k==0]; grt=STRtree(gr)
def ok(p): 
    return not len(solid.query(p,predicate='intersects')) and not len(allroads.query(p,predicate='intersects')) and (water.is_empty or not water.contains(p))
seen={}
def add(x,y,s):
    k=(round(x/7),round(y/7))
    if k in seen: return
    p=Point(x,y)
    if not ok(p) or not B.contains(p) or G0.distance(p)<60: return
    seen[k]=1;T.append((x,y,s))
for w in net['ways']:
    if w['c']<3: continue
    l=LineString(w['p'])
    if route.distance(l)>700: continue
    for side in(-1,1):
        try:o=l.offset_curve(side*12.5)
        except Exception: continue
        for g in (o.geoms if hasattr(o,'geoms') else [o]):
            n=int(g.length//13)
            for i in range(n):
                p=g.interpolate(i*13+random.random()*5); add(p.x+random.uniform(-1.5,1.5),p.y+random.uniform(-1.5,1.5),random.uniform(.75,1.3))
print('avenue trees',len(T))
for p in gr:
    d=route.distance(p)
    if d>700: continue
    x0,y0,x1,y1=p.bounds; n=int(min(260,p.area/420))
    for _ in range(n):
        q=Point(random.uniform(x0,x1),random.uniform(y0,y1))
        if p.contains(q) and p.exterior.distance(q)<38: add(q.x,q.y,random.uniform(.7,1.4))
T.sort(key=lambda t:route.distance(Point(t[0],t[1])))
T=T[:7000]; print('trees',len(T))
# ---- places near the road, street names
P=[]
want={'restaurant':'food','fast_food':'food','cafe':'cafe','bank':'bank','atm':'bank','hotel':'hotel','station':'metro','subway_entrance':'metro','place_of_worship':'temple','hospital':'hospital','cinema':'cinema','museum':'museum','fuel':'fuel','books':'shop','clothes':'shop','bar':'bar','monument':'monument','attraction':'monument','theatre':'cinema','pharmacy':'pharmacy','parking':'parking'}
used=[]
for q in net['pois']:
    k=want.get(q['k'])
    if not k: continue
    p=Point(q['p']); d=route.distance(p)
    if d<12 or d>150: continue
    if any(math.dist(u,q['p'])<42 for u in used): continue
    used.append(q['p']); P.append(dict(k=k,p=[round(c,1) for c in q['p']]))
print('places',len(P))
names={}
for w in net['ways']:
    if w['c']>=3 and w['name'] and route.distance(LineString(w['p']))<350:
        names.setdefault(w['name'],[]).append(LineString(w['p']))
S=[]
for n,ls in names.items():
    ls=sorted(ls,key=lambda l:-l.length)
    placed=[]
    for l in ls:
        if l.length<len(n)*7: continue
        m=l.interpolate(.5,normalized=True)
        if any(math.dist(m.coords[0],x)<260 for x in placed): continue
        a=l.interpolate(max(0,l.length/2-8));b=l.interpolate(l.length/2+8); placed.append(m.coords[0])
        S.append(dict(n=n,p=[round(m.x,1),round(m.y,1)],a=round(math.atan2(b.y-a.y,b.x-a.x),4)))
print('names',len(S),sorted(names)[:60])
# ---- pack: int16 decimetres*0.8 -> metres*10 fits +-3276 m
def I(v): return struct.pack('<h',max(-32767,min(32767,round(v*10))))
buf=bytearray()
def ring(c): 
    b=struct.pack('<H',len(c))
    for x,y in c: b+=I(x)+I(y)
    return b
sec={}
def sect(n,f):
    s=len(buf); c=f(); sec[n]=[s,c]
def fB():
    for c,h,d,r in sorted(BL,key=lambda b:b[2]):
        buf.extend(struct.pack('<H',round(h*10))+ring(c))
    return len(BL)
def fR():
    for c,p in sorted(RD,key=lambda r:r[0]): buf.extend(struct.pack('<H',c)+ring(p))
    return len(RD)
def fA():
    n=0
    for k,p in A_:
        hs=[h for h in p.interiors if Polygon(h).area>60]
        buf.extend(struct.pack('<HH',k,1+len(hs))+ring(list(p.exterior.coords)[:-1]))
        for h in hs: buf.extend(ring(list(h.coords)[:-1]))
        n+=1
    return n
def fT():
    for x,y,s in T: buf.extend(I(x)+I(y)+struct.pack('<H',round(s*1000)))
    return len(T)
sect('buildings',fB);sect('roads',fR);sect('areas',fA);sect('trees',fT)
g=gate or Point(xy(77.22950,28.61291))
meta=dict(sec=sec,route=[[round(x,2),round(y,2)] for x,y in route.coords],gate=[round(g.x,1),round(g.y,1)],places=P,streets=S)
out=sys.argv[1]
open(out+'.bin','wb').write(buf);json.dump(meta,open(out+'.json','w',encoding='utf-8'),separators=(',',':'),ensure_ascii=False)
print(len(buf),len(json.dumps(meta)),'route m',round(route.length))
