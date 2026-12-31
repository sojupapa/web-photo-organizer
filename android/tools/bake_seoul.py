#!/usr/bin/env python3
"""서울 상세 지도(동네 단위 확대용)를 굽는다. 사용: bake_seoul.py <terrarium z12 타일폴더> <Nominatim 결과폴더> <출력폴더>
타일: https://s3.amazonaws.com/elevation-tiles-prod/terrarium/12/{x}/{y}.png  (12_x_y.png, x 3490~3495, y 1584~1588)
벡터: Nominatim search(polygon_geojson=1) 결과. gu_*.json(구 경계), han.json(한강 중심선), st_*.json(하천). © OpenStreetMap contributors, ODbL"""
import sys, json, glob, os
import numpy as np
from PIL import Image
T, V, O = sys.argv[1:4]
rows = [np.hstack([np.asarray(Image.open(f"{T}/12_{x}_{y}.png").convert("RGB"), dtype=np.float64) for x in range(3490, 3496)]) for y in range(1584, 1589)]
a = np.vstack(rows); h = a[..., 0]*256+a[..., 1]+a[..., 2]/256-32768
gy, gx = np.gradient(h); gx /= 26; gy /= 26           # z8 한국 텍스처(1/260)보다 픽셀이 16배 촘촘하다
s = (gx*.55+gy*.55+.63)/np.sqrt(gx*gx+gy*gy+1)
shade = np.clip(128+(s-.63)*150, 0, 255)
land = np.clip(128+np.sqrt(np.clip(h, 0, 5000)/5000)*127, 131, 255)   # 도심 저지대가 바다로 보이지 않게
sea = np.clip(118-np.sqrt(np.clip(-h, 0, 8000)/8000)*118, 0, 118)
hh = np.where((h > .5) | (np.arange(h.shape[1])[None, :] > 200), land, sea)
W, H = 1152, 960
f = lambda m: Image.fromarray(m.astype(np.uint8)).resize((W, H), Image.LANCZOS)
im = Image.new("L", (W, H*2)); im.paste(f(shade), (0, 0)); im.paste(f(hh), (0, H))
os.makedirs(O, exist_ok=True); im.save(f"{O}/seoul.webp", "WEBP", quality=52, method=6)
BB = (126.7, 37.36, 127.24, 37.74)
WIDE = (126.35, 37.2, 127.75, 37.95)  # 한강은 화면 끝에서 끊기지 않게 길게 남긴다
def runs(line, BB=BB):
    out, run = [], []
    for p in list(line)+[None]:
        if p and BB[0] <= p[0] <= BB[2] and BB[1] <= p[1] <= BB[3]: run.append([round(p[0], 4), round(p[1], 4)])
        else:
            if len(run) > 1: out.append(run)
            run = []
    return out
def parts(g):
    t, c = g["type"], g["coordinates"]
    return {"LineString": lambda: [c], "MultiLineString": lambda: c, "Polygon": lambda: c[:1], "MultiPolygon": lambda: [p[0] for p in c]}.get(t, lambda: [])()
load = lambda p: json.load(open(p))
water = lambda p, bb=BB: [l for r in load(p) if r["category"] == "waterway" for g in parts(r["geojson"]) for l in runs(g, bb)]
d = {"gu": [l for p in sorted(glob.glob(f"{V}/gu_*.json")) for g in parts(load(p)[0]["geojson"]) for l in runs(g)],
     "han": water(f"{V}/han.json", WIDE), "stream": [l for p in sorted(glob.glob(f"{V}/st_*.json")) for l in water(p)]}
json.dump(d, open(f"{O}/seoul-lines.json", "w"), separators=(",", ":"))
print({k: (len(v), sum(map(len, v))) for k, v in d.items()}, os.path.getsize(f"{O}/seoul.webp"), os.path.getsize(f"{O}/seoul-lines.json"))
