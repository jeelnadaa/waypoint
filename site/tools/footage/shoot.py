"""shoot.py <out> <frames> <0, or metres where the turn is missed> [ids...]: films the app's own map styles along the route.

Expects ../city/latlon.json (tools/city/route.py) and `npm install maplibre-gl` next to map.html; adjust S and R below.
"""
import sys,threading,http.server,functools,time,os
from playwright.sync_api import sync_playwright
S=os.path.dirname(os.path.dirname(os.path.abspath(__file__))); R=os.path.abspath(__file__).split("site")[0].rstrip("/\\")
out,n=sys.argv[1],int(sys.argv[2]); ids=sys.argv[4:]; MISS=float(sys.argv[3])
class Q(http.server.SimpleHTTPRequestHandler):
    def log_message(s,*a): pass
    def translate_path(s,p):
        p=p.split("?")[0]
        if p.startswith("/city"): return S+p
        if p.startswith("/packs") or p.startswith("/app"): return R+p.replace("%40","@")
        return S+"/ml2"+p
srv=http.server.ThreadingHTTPServer(("127.0.0.1",0),Q); threading.Thread(target=srv.serve_forever,daemon=True).start()
with sync_playwright() as p:
    b=p.chromium.launch(channel="chromium",args=["--use-angle=vulkan","--enable-gpu","--ignore-gpu-blocklist"])
    pg=b.new_page(viewport={"width":412,"height":915},device_scale_factor=2); pg.on("pageerror",lambda e:print("ERR",e)); pg.on("console",lambda m:print(m.text[:200]) if m.type=="error" else None)
    pg.goto(f"http://127.0.0.1:{srv.server_address[1]}/map.html"); pg.wait_for_function("window.READY===true")
    for w in ids:
        d="/app/src/main/assets/themes/"+w if w in("tactical","street","frontier") else "/packs/themes/"+w
        pg.evaluate("d=>load(d)",d); t=time.time(); os.makedirs(f"{out}/{w}",exist_ok=True)
        for i in range(n):
            J=("([m,d])=>miss(m,d)",[MISS,i*.75]) if MISS else ("m=>go(m)",3935+i*.4)
            pg.evaluate(*J)
            if i==0: pg.wait_for_timeout(2500); pg.evaluate(J[0],[MISS,.01] if MISS else 3935.01)
            pg.screenshot(path=f"{out}/{w}/{i:03d}.jpg",type="jpeg",quality=93)
        print(w,round(time.time()-t,1),flush=True)
    b.close()
