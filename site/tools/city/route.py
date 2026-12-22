import osmium,sys,math,heapq,json
W,S_,E,N=77.200,28.594,77.250,28.646
LAT0,LON0=28.6200,77.2235
KX=111320*math.cos(math.radians(LAT0)); KY=110850
xy=lambda lon,lat:((lon-LON0)*KX,-(lat-LAT0)*KY)
CL={'motorway':6,'trunk':6,'primary':5,'secondary':4,'tertiary':3,'secondary_link':3,'primary_link':3,'tertiary_link':3,'residential':2,'unclassified':2,'living_street':2,'service':1,'pedestrian':1,'footway':0,'path':0,'cycleway':0,'steps':0}
ways=[];pois=[]
class H(osmium.SimpleHandler):
    def way(s,w):
        t=w.tags
        if 'highway' not in t or t['highway'] not in CL or t.get('area')=='yes' or 'tunnel' in t: return
        try: p=[(n.ref,n.lon,n.lat) for n in w.nodes]
        except Exception: return
        if not any(W<a[1]<E and S_<a[2]<N for a in p): return
        ways.append(dict(c=CL[t['highway']],k=t['highway'],name=t.get('name:en') or t.get('name',''),one=t.get('oneway') in('yes','1') or t.get('junction')=='roundabout',lanes=t.get('lanes'),ref=[a[0] for a in p],p=[xy(a[1],a[2]) for a in p]))
    def node(s,n):
        t=n.tags; lon,lat=n.location.lon,n.location.lat
        if W<lon<E and S_<lat<N and 'name' in t:
            k=t.get('amenity') or t.get('tourism') or t.get('shop') or t.get('railway') or t.get('historic')
            if k: pois.append(dict(k=k,shop='shop' in t,name=t.get('name:en') or t['name'],p=xy(lon,lat)))
H().apply_file('newdelhi.osm.pbf',locations=True)
json.dump(dict(ways=ways,pois=pois),open('city/net.json','w'))
from collections import Counter
print(len(ways),len(pois),Counter(p['k'] for p in pois).most_common(25))
g={};pos={}
for w in ways:
    if w['c']<2: continue
    sp={2:.7,3:1,4:1.15,5:1.3,6:1.3}[w['c']]
    for i in range(len(w['ref'])-1):
        a,b=w['ref'][i],w['ref'][i+1];pa,pb=w['p'][i],w['p'][i+1];pos[a]=pa;pos[b]=pb
        d=math.dist(pa,pb)
        g.setdefault(a,[]).append((b,d/sp,w['name']))
        if not w['one']: g.setdefault(b,[]).append((a,d/sp,w['name']))
def near(p): return min((n for n in g),key=lambda n:math.dist(pos[n],p))
def path(a,b):
    D={a:0};P={};q=[(0,a)]
    while q:
        d,u=heapq.heappop(q)
        if u==b: break
        if d>D[u]: continue
        for v,c,nm in g.get(u,[]):
            if d+c<D.get(v,1e18): D[v]=d+c;P[v]=(u,nm);heapq.heappush(q,(d+c,v))
    r=[b];n=[]
    while r[-1]!=a: u,nm=P[r[-1]];r.append(u);n.append(nm)
    return r[::-1],n[::-1]
vias=[tuple(map(float,a.split(','))) for a in sys.argv[1:]]
ids=[near(xy(b,a)) for a,b in vias]
R=[];NM=[]
for a,b in zip(ids,ids[1:]):
    r,n=path(a,b); R+=r if not R else r[1:]; NM+=n
pts=[pos[i] for i in R]
L=[0]
for a,b in zip(pts,pts[1:]): L.append(L[-1]+math.dist(a,b))
last=None
for i,n in enumerate(NM):
    if n!=last: print(round(L[i]),n or '(unnamed)'); last=n
print('total',round(L[-1]))
json.dump(dict(pts=pts,names=NM,L=L),open('city/route.json','w'))
