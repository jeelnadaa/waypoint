import duckdb,time,json
db=duckdb.connect(); db.execute("install httpfs; load httpfs; install spatial; load spatial; set s3_region='us-west-2'")
w,e,s,n=77.200,77.250,28.594,28.646
t=time.time()
db.execute(f"""copy (select sources[1].dataset d, height, num_floors f, names.primary nm, st_astext(geometry) g from read_parquet('s3://overturemaps-us-west-2/release/2026-12-16.0/theme=buildings/type=building/*',hive_partitioning=1)
 where bbox.xmin between {w} and {e} and bbox.ymin between {s} and {n}) to 'city/bld.json' (format json)""")
print(round(time.time()-t))
from collections import Counter
c=Counter();h=0
for l in open('city/bld.json',encoding='utf-8'):
    j=json.loads(l); c[j['d']]+=1; h+=j['height'] is not None or j['f'] is not None
print(c,h)
