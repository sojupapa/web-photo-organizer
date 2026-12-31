#!/usr/bin/env python3
"""지도 쇼용 지형/벡터 자산을 굽는다. 사용: bake_map.py <terrarium타일폴더> <natural-earth폴더> <출력폴더>
타일: https://s3.amazonaws.com/elevation-tiles-prod/terrarium/{z}/{x}/{y}.png  (파일명 z_x_y.png)
벡터: Natural Earth 10m (public domain). 필요 패키지: numpy, Pillow, contourpy"""
import sys, json, math, os
sys.setrecursionlimit(20000)
import numpy as np
from PIL import Image
T, N, O = sys.argv[1:4]
def mosaic(z, xs, ys):
    rows = []
    for y in ys:
        row = [np.asarray(Image.open(f"{T}/{z}_{x}_{y}.png").convert("RGB"), dtype=np.float64) for x in xs]
        rows.append(np.hstack(row))
    a = np.vstack(rows)
    return a[..., 0]*256 + a[..., 1] + a[..., 2]/256 - 32768
def bake(h, gain, out, size, q):
    gy, gx = np.gradient(h)
    gx, gy = gx*gain, gy*gain
    # 북서쪽 빛
    n = np.sqrt(gx*gx+gy*gy+1)
    s = (gx*0.55+gy*0.55+0.63)/n
    shade = np.clip(128+(s-0.63)*190, 0, 255)
    land = np.clip(128+np.sqrt(np.clip(h, 0, 5000)/5000)*127, 128, 255)
    sea = np.clip(118-np.sqrt(np.clip(-h, 0, 8000)/8000)*118, 0, 118)
    hh = np.where(h > 0.5, land, sea)
    f = lambda a: Image.fromarray(a.astype(np.uint8)).resize(size, Image.LANCZOS)
    im = Image.new("L", (size[0], size[1]*2)); im.paste(f(shade), (0, 0)); im.paste(f(hh), (0, size[1]))
    im.save(f"{O}/{out}", "WEBP", quality=q, method=6)
    print(out, im.size, os.path.getsize(f"{O}/{out}"))
os.makedirs(O, exist_ok=True)
bake(mosaic(3, range(8), range(8)), 1/1500, "world.webp", (2048, 2048), 58)
bake(mosaic(8, range(216, 222), range(97, 104)), 1/260, "korea.webp", (1152, 1344), 66)
BB = (124.4, 33.0, 131.1, 38.75)
inside = lambda p: BB[0] <= p[0] <= BB[2] and BB[1] <= p[1] <= BB[3]
def simp(pts, eps):
    if len(pts) < 3: return pts
    a, b = pts[0], pts[-1]; dx, dy = b[0]-a[0], b[1]-a[1]; L = math.hypot(dx, dy) or 1e-9
    d = [abs((p[0]-a[0])*dy-(p[1]-a[1])*dx)/L if L > 1e-8 else math.hypot(p[0]-a[0], p[1]-a[1]) for p in pts]
    i = max(range(len(d)), key=d.__getitem__)
    return simp(pts[:i+1], eps)[:-1]+simp(pts[i:], eps) if d[i] > eps else [a, b]
def simp_iter(pts, eps):  # 닫힌 곡선·긴 선용: 가장 먼 점에서 나눠 단순화
    k = max(range(len(pts)), key=lambda i: math.hypot(pts[i][0]-pts[0][0], pts[i][1]-pts[0][1]))
    return simp(pts[:k+1], eps)[:-1]+simp(pts[k:], eps) if 0 < k < len(pts)-1 else simp(pts, eps)
def lines(name, keep, eps):
    out = []
    for f in json.load(open(f"{N}/{name}.json"))["features"]:
        g = f["geometry"]
        if not g or not keep(f["properties"]): continue
        for l in ([g["coordinates"]] if g["type"] == "LineString" else g["coordinates"]):
            run = []
            for p in l+[None]:
                if p and inside(p): run.append(p[:2])
                else:
                    if len(run) > 1: out.append([[round(c, 3) for c in p] for p in simp(run, eps)])
                    run = []
    print(name, len(out), sum(map(len, out))); return out
P = lambda p, k: p.get(k) or p.get(k.upper()) or ""
data = {
  "admin": lines("ne_10m_admin_1_states_provinces_lines", lambda p: P(p, "adm0_a3") == "KOR", .004),
  "river": lines("ne_10m_rivers_lake_centerlines", lambda p: True, .004),
  "road": lines("ne_10m_roads", lambda p: True, .006)}
# 남한 해안선: 지형 텍스처와 같은 고도 자료의 해발 0.5m 등고선
from contourpy import contour_generator
XT, YT = range(216, 222), range(97, 104)
def lnglat(p):
    x, y = (216+p[0]/256)/256, (97+p[1]/256)/256
    return [x*360-180, math.degrees(math.atan(math.sinh(math.pi*(1-2*y))))]
# 휴전선 근사(한강 하구 → 동해안). 이 선 북쪽은 뺀다
DMZ = [(126.67, 37.83), (126.69, 37.95), (127.0, 38.23), (127.3, 38.31), (128.04, 38.31), (128.31, 38.6), (128.6, 38.62)]
def south(lo, la):
    if lo > 129.0 and la < 34.95 or lo > 129.8 and la < 36.9: return False   # 쓰시마·일본
    if la < 33.0: return False
    if lo < 124.95: return True                                             # 백령·대청
    if lo < 126.1: return la < 37.69
    if lo < 126.67: return la < 37.83
    return la < np.interp(lo, [a for a, _ in DMZ], [b for _, b in DMZ])
coast = []
H = mosaic(8, XT, YT)
for l in contour_generator(z=H).lines(0.5):
    pts = [lnglat(p) for p in l]
    w, h = np.ptp([p[0] for p in pts]), np.ptp([p[1] for p in pts])
    if w+h < .035: continue
    run = []
    for p in pts+[None]:
        if p and south(*p): run.append(p)
        else:
            if len(run) > 3:
                q = simp_iter(run, .0022)
                coast.append([[round(c, 3) for c in p] for p in q])
            run = []
data["coast"] = coast
print("coast", len(coast), sum(map(len, coast)))
json.dump(data, open(f"{O}/korea-lines.json", "w"), separators=(",", ":"))
print("lines", os.path.getsize(f"{O}/korea-lines.json"))
