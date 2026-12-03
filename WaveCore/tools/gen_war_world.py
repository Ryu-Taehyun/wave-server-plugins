"""
집전 전용 월드 (300 x 360) 스케매틱 생성기
  python3 gen_war_world.py out.schem [미리보기폴더]
구역: 안전 스폰(북) · 팀집 T1~T12(옥상 +9, 대형 +12) · 반지하 개인집 A~D(8채씩, 바닥 -6 · 지붕 -1)
      · 북부/남부 개방형 필드 · 메인 집전장 · 구덩이 필드(-12) · 지하 하수구(-12, A~D · 교차로 · 구덩이 연결)
x = 동쪽, z = 남쪽, y = 위. 땅 표면 블록 y = G, 서는 높이 y = G + 1
"""
import math
import re
import os
import random
import sys
import gzip
import struct

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from schem_util import tag, s_str, varint, _sign_text  # noqa: E402

W, L = 300, 360
G = 16            # 땅 표면 블록 높이
H = 44
R = random.Random(20261203)
NR = np.random.default_rng(20261203)

PAL = ["minecraft:air"]
PI = {"minecraft:air": 0}


def bid(s):
    if ":" not in s:
        s = "minecraft:" + s
    i = PI.get(s)
    if i is None:
        i = PI[s] = len(PAL)
        PAL.append(s)
    return i


A = np.zeros((H, L, W), np.uint16)      # A[y, z, x] = 팔레트 번호
USED = np.zeros((L, W), bool)           # 나무 · 풀 안 심을 곳
signs = []
labels = []                              # 지도 이름표 (x, z, 글자)
regions = []                             # WorldGuard 참고용 (이름, x0,y0,z0, x1,y1,z1) 스케매틱 좌표


def put(x, y, z, s):
    if 0 <= x < W and 0 <= y < H and 0 <= z < L:
        A[y, z, x] = bid(s)


def get(x, y, z):
    return PAL[A[y, z, x]].split(":")[1]


def _clip(x0, y0, z0, x1, y1, z1):
    x0, x1 = sorted((x0, x1))
    y0, y1 = sorted((y0, y1))
    z0, z1 = sorted((z0, z1))
    return max(x0, 0), max(y0, 0), max(z0, 0), min(x1, W - 1), min(y1, H - 1), min(z1, L - 1)


def box(x0, y0, z0, x1, y1, z1, s):
    x0, y0, z0, x1, y1, z1 = _clip(x0, y0, z0, x1, y1, z1)
    if x0 <= x1 and y0 <= y1 and z0 <= z1:
        A[y0:y1 + 1, z0:z1 + 1, x0:x1 + 1] = bid(s)


def boxm(x0, y0, z0, x1, y1, z1, mix):
    """mix: [(블록, 비율)] 섞어 채우기"""
    x0, y0, z0, x1, y1, z1 = _clip(x0, y0, z0, x1, y1, z1)
    if x0 > x1 or y0 > y1 or z0 > z1:
        return
    ids = np.array([bid(b) for b, _ in mix], np.uint16)
    p = np.array([w for _, w in mix], float)
    A[y0:y1 + 1, z0:z1 + 1, x0:x1 + 1] = NR.choice(ids, size=(y1 - y0 + 1, z1 - z0 + 1, x1 - x0 + 1), p=p / p.sum())


def clear(x0, y0, z0, x1, y1, z1):
    box(x0, y0, z0, x1, y1, z1, "air")


def pick(mix):
    return R.choices([b for b, _ in mix], [w for _, w in mix])[0]


def used(x0, z0, x1, z1, pad=1):
    USED[max(z0 - pad, 0):z1 + pad + 1, max(x0 - pad, 0):x1 + pad + 1] = True


def sign(x, y, z, lines, rot=0, color="black"):
    signs.append((x, y, z, lines, rot, color))
    put(x, y, z, f"spruce_sign[rotation={rot}]")


def door_sign(x, y, z, facing, lines):
    """집 문 위 벽 표지판. 첫 줄(집 이름)로 WaveCore 가 집을 알아봄 → 우클릭 구매 · 주인 표시"""
    signs.append((x, y, z, lines, 0, "black"))
    put(x, y, z, f"spruce_wall_sign[facing={facing}]")


PERSONAL_SIGN = ["", "구매 가능", "30,000 유료캐시", "또는 300,000 캐시"]
TEAM_SIGN = ["", "구매 가능 (5인+)", "40,000 유료캐시", "또는 400,000 캐시"]


BRICK = [("stone_bricks", 80), ("cracked_stone_bricks", 8), ("mossy_stone_bricks", 8), ("andesite", 4)]
OLD = [("cobblestone", 40), ("mossy_cobblestone", 25), ("stone_bricks", 15), ("cracked_stone_bricks", 12), ("mossy_stone_bricks", 8)]
ROAD = [("dirt_path", 62), ("gravel", 14), ("coarse_dirt", 16), ("packed_mud", 8)]

# ================================================================ 지형 · 외벽
A[:G - 3] = bid("stone")
A[G - 3:G] = bid("dirt")
A[G] = bid("grass_block")

for (x0, z0, x1, z1) in ((0, 0, W - 1, 2), (0, L - 3, W - 1, L - 1), (0, 0, 2, L - 1), (W - 3, 0, W - 1, L - 1)):
    boxm(x0, G - 3, z0, x1, G + 9, z1, [("polished_blackstone_bricks", 7), ("cracked_polished_blackstone_bricks", 2), ("blackstone", 1)])
for i in range(0, max(W, L), 2):         # 바깥 줄 성가퀴
    for (x, z) in ((i, 0), (i, L - 1), (0, i), (W - 1, i)):
        put(x, G + 10, z, "polished_blackstone")
used(0, 0, W - 1, 3, 0)
used(0, L - 4, W - 1, L - 1, 0)
used(0, 0, 3, L - 1, 0)
used(W - 4, 0, W - 1, L - 1, 0)


# ================================================================ 길
def road(x0, z0, x1, z1, w, mix=ROAD):
    bx0, bx1 = max(int(min(x0, x1) - w), 0), min(int(max(x0, x1) + w), W - 1)
    bz0, bz1 = max(int(min(z0, z1) - w), 0), min(int(max(z0, z1) + w), L - 1)
    X, Z = np.meshgrid(np.arange(bx0, bx1 + 1), np.arange(bz0, bz1 + 1))
    dx, dz = x1 - x0, z1 - z0
    t = np.clip(((X - x0) * dx + (Z - z0) * dz) / max(dx * dx + dz * dz, 1e-9), 0, 1)
    d = np.hypot(X - (x0 + t * dx), Z - (z0 + t * dz))
    m = d <= w / 2
    ids = np.array([bid(b) for b, _ in mix], np.uint16)
    p = np.array([v for _, v in mix], float)
    sub = A[G, bz0:bz1 + 1, bx0:bx1 + 1]
    sub[m] = NR.choice(ids, size=int(m.sum()), p=p / p.sum())
    edge = m & (d > w / 2 - 1) & (NR.random(m.shape) < 0.5)
    sub[edge] = bid("coarse_dirt")
    USED[bz0:bz1 + 1, bx0:bx1 + 1] |= d <= w / 2 + 1


MX, MZ = W // 2, 180               # 가운데 세로 길 · 가로 길, 메인 집전장 중심 (150, 180)
CX0, CZ0, CX1, CZ1 = MX - 60, MZ - 60, MX + 59, MZ + 59     # 메인 집전장 (120 x 120)
PX0, PZ0, PX1, PZ1 = MX - 43, 286, MX + 43, 342            # 구덩이 필드
road(MX, 60, MX, CZ0 + 2, 13)      # 스폰 → 메인 집전장
road(MX, CZ1 - 2, MX, PZ0 + 1, 13) # 집전장 → 구덩이
road(3, MZ, CX0 + 2, MZ, 13)       # 서쪽 끝 ↔ 집전장
road(CX1 - 2, MZ, W - 4, MZ, 13)   # 집전장 ↔ 동쪽 끝
TRAIL = [("gravel", 3), ("dirt_path", 5), ("coarse_dirt", 2)]
for half in (((50, 82), (85, 92), (120, 84), (146, 100)), ((92, 262), (120, 252), (146, 266)), ((50, 305), (95, 300))):
    for pts in (half, [(W - x, z) for (x, z) in half]):   # 서쪽 + 동쪽 대칭
        for a, b in zip(pts, pts[1:]):   # 구불구불 오솔길
            road(a[0], a[1], b[0], b[1], 3, TRAIL)


# ================================================================ 공용: 정자 · 망루
def pavilion(x0, z0, x1, z1, roof, back_wall=True):
    box(x0, G, z0, x1, G, z1, "spruce_planks")
    clear(x0, G + 1, z0, x1, G + 6, z1)
    for x in range(x0, x1 + 1, 5):
        for z in (z0, z1):
            box(x, G + 1, z, x, G + 5, z, "stripped_spruce_log")
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            put(x, G + 6, z, roof if (x + z) % 2 else "spruce_planks")
    for x in range(x0 - 1, x1 + 2):
        put(x, G + 6, z0 - 1, "spruce_slab")
        put(x, G + 6, z1 + 1, "spruce_slab")
    if back_wall:
        boxm(x0 + 1, G + 1, z0, x1 - 1, G + 5, z0, BRICK)
        for x in range(x0 + 3, x1 - 1, 5):
            put(x, G + 4, z0 + 1, "lantern")
            put(x, G + 3, z0 + 1, "stone_bricks")


def tower(x0, z0, doors):
    """10x10 망루. doors: 문 낼 면 ('east','south',...)"""
    x1, z1 = x0 + 9, z0 + 9
    boxm(x0, G + 1, z0, x1, G + 16, z1, BRICK)
    clear(x0 + 1, G + 1, z0 + 1, x1 - 1, G + 15, z1 - 1)
    for (x, z) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
        box(x, G + 1, z, x, G + 17, z, "polished_andesite")
    box(x0 + 1, G + 8, z0 + 1, x1 - 1, G + 8, z1 - 1, "spruce_planks")
    for i in range(0, 10, 2):
        for (x, z) in ((x0 + i, z0), (x0 + i, z1), (x0, z0 + i), (x1, z0 + i)):
            put(x, G + 17, z, "stone_bricks")
    for y in (G + 5, G + 11):                    # 화살 구멍
        for i in (3, 6):
            for (x, z) in ((x0 + i, z0), (x0 + i, z1), (x0, z0 + i), (x1, z0 + i)):
                box(x, y, z, x, y + 1, z, "air")
    lx = x1 - 1 if "west" in doors else x0 + 1   # 사다리는 문 없는 벽 안쪽
    face = "east" if lx == x0 + 1 else "west"
    for y in range(G + 1, G + 17):
        put(lx, y, z0 + 5, f"ladder[facing={face}]")
    for d in doors:
        if d == "east":
            clear(x1, G + 1, z0 + 4, x1, G + 3, z0 + 5)
        if d == "west":
            clear(x0, G + 1, z0 + 4, x0, G + 3, z0 + 5)
        if d == "south":
            clear(x0 + 4, G + 1, z1, x0 + 5, G + 3, z1)
        if d == "north":
            clear(x0 + 4, G + 1, z0, x0 + 5, G + 3, z0)
    put(x0 + 5, G + 7, z0 + 5, "lantern[hanging=true]")


def place(B, ox, oy, oz, d, flip):
    """B: {(lx,ly,lz): 블록}. flip: 앞(lz=d-1)이 북쪽을 보게 z 뒤집기 (방향 · 큰 상자 좌우도 바꿈)"""
    for (x, y, z), s in B.items():
        if flip:
            z = d - 1 - z
            s = re.sub(r"facing=(north|south)|type=(left|right)|hinge=(left|right)", lambda mo: FLIP[mo.group(0)], s)
        put(ox + x, oy + y, oz + z, s)


FLIP = {"facing=north": "facing=south", "facing=south": "facing=north", "type=left": "type=right", "type=right": "type=left",
        "hinge=left": "hinge=right", "hinge=right": "hinge=left"}


class Stamp(dict):
    def p(self, x, y, z, s):
        self[(x, y, z)] = s

    def bx(self, x0, y0, z0, x1, y1, z1, s):
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    self[(x, y, z)] = pick(s) if isinstance(s, list) else s


# ================================================================ 지상 팀집 (옥상형: 일반 +9, 대형 +12)
def team_house(w, d, col, large):
    """앞(철문)은 lz=d-1. 1층 돌, 위층 흰 벽 + 짙은 참나무 틀, 평평한 옥상 + 성가퀴"""
    B = Stamp()
    lv = [0, 4, 8] if large else [0, 5]          # 층 바닥 높이
    roof = 12 if large else 9
    m = w // 2
    B.bx(0, 0, 0, w - 1, 0, d - 1, "cobblestone")
    B.bx(1, 0, 1, w - 2, 0, d - 2, "spruce_planks")
    B.bx(1, 1, 1, w - 2, roof - 1, d - 2, "air")
    for x in range(w):
        for z in range(d):
            if x in (0, w - 1) or z in (0, d - 1):
                for y in range(1, roof):
                    B.p(x, y, z, pick(BRICK) if y < lv[1] else "white_terracotta")
                for f in lv[1:]:
                    B.p(x, f, z, "stripped_dark_oak_log[axis=x]" if z in (0, d - 1) else "stripped_dark_oak_log[axis=z]")
                if (x in (0, w - 1) and z in (0, d - 1)) or (x % 5 == 0 and z in (0, d - 1)) or (z % 6 == 0 and x in (0, w - 1)):
                    for y in range(lv[1] + 1, roof):
                        B.p(x, y, z, "dark_oak_log")
    for (x, z) in ((0, 0), (w - 1, 0), (0, d - 1), (w - 1, d - 1)):
        for y in range(1, lv[1]):
            B.p(x, y, z, "polished_andesite")
    for f in lv[1:]:
        B.bx(1, f, 1, w - 2, f, d - 2, "dark_oak_planks")
        B.p(w // 4, f - 1, d // 2, "lantern[hanging=true]")
        B.p(3 * w // 4, f - 1, d // 2, "lantern[hanging=true]")
    B.p(w // 4, roof - 1, d // 2, "lantern[hanging=true]")
    B.p(3 * w // 4, roof - 1, d // 2, "lantern[hanging=true]")
    # 옥상 + 성가퀴
    B.bx(0, roof, 0, w - 1, roof, d - 1, "stone_bricks")
    for x in range(w):
        for z in range(d):
            if x in (0, w - 1) or z in (0, d - 1):
                B.p(x, roof + 1, z, "stone_bricks")
                if (x + z) % 2 == 0:
                    B.p(x, roof + 2, z, "stone_brick_slab[type=bottom]")
    # 문 · 창
    for x, hg in ((m, "left"), (m + 1, "right")):                  # 앞 · 뒤 모두 철문 2칸 (주인만 엶, 버튼 없음)
        B.p(x, 1, d - 1, f"iron_door[facing=north,half=lower,hinge={hg}]")
        B.p(x, 2, d - 1, f"iron_door[facing=north,half=upper,hinge={hg}]")
        B.p(x, 1, 0, f"iron_door[facing=south,half=lower,hinge={'right' if hg == 'left' else 'left'}]")
        B.p(x, 2, 0, f"iron_door[facing=south,half=upper,hinge={'right' if hg == 'left' else 'left'}]")
    for i, f in enumerate(lv):
        wy = f + 2
        for x in range(2, w - 2):
            if x % 5 in (2, 3) and abs(x - m) > 1:
                for z in (0, d - 1):
                    B.bx(x, wy, z, x, wy + 1, z, "iron_bars")
        for z in (3, d - 4):
            for x in (0, w - 1):
                B.bx(x, wy, z, x, wy + 1, z, "iron_bars")
    # 층 사이 1칸 계단 (층마다 서쪽 / 동쪽 벽 번갈아)
    for i in range(len(lv) - 1):
        cur, nxt = lv[i], lv[i + 1]
        xs, rail = (1, 2) if i % 2 == 0 else (w - 2, w - 3)
        n = nxt - cur - 1
        for k in range(n):
            z = d - 3 - k
            B.p(xs, cur + 1 + k, z, "stone_brick_stairs[facing=north,half=bottom]")
            for y in range(cur + 1, cur + 1 + k):
                B.p(xs, y, z, "stone_bricks")
            B.p(xs, nxt, z, "air")
            B.p(rail, nxt + 1, z, "spruce_fence")
    # 옥상 사다리 (맨 위층 북쪽 벽)
    for y in range(lv[-1] + 1, roof + 1):
        B.p(m, y, 1, "ladder[facing=south]")
    # 1층: 큰 상자 4개 (북쪽 벽, 남쪽을 볼 때 서쪽 = right) · 통 · 모루 / 3층(대형): 상자 · 양조
    for x in range(2, 10, 2):
        B.p(x, 1, 1, "chest[facing=south,type=right]")
        B.p(x + 1, 1, 1, "chest[facing=south,type=left]")
    for x in range(m + 2, m + 5):
        B.p(x, 1, 1, "barrel[facing=up]")
    B.p(w - 2, 1, d - 5, "anvil[facing=north]")
    f2 = lv[1]
    B.bx(4, f2 + 1, d // 2 - 2, w - 9, f2 + 1, d // 2 + 2, f"{col}_carpet")
    if large:
        f3 = lv[2]
        for x in range(4, 10):
            B.p(x, f3 + 1, 1, "chest[facing=south]")
        B.p(w - 4, f3 + 1, 2, "brewing_stand")
        B.p(w - 5, f3 + 1, 2, "enchanting_table")
    # 바깥: 화로 받침 · 현수막 · 옥상 깃발
    for x in (m - 3, m + 3):
        B.p(x, 1, d + 1, "polished_andesite")
        B.p(x, 2, d + 1, "campfire[lit=true]")
        B.p(x, 4, d, f"{col}_wall_banner[facing=south]")
    for y in range(roof + 1, roof + 6):
        B.p(2, y, 2, "dark_oak_fence")
    B.bx(3, roof + 4, 2, 5, roof + 5, 2, f"{col}_wool")
    return B, roof


# ================================================================ 반지하 개인집 (9x9, 내부 7x7, 평지붕)
def personal_house(col):
    """바닥 ly=0, 벽 1~4, 지붕 5 (= 필드 -1). 앞문 lz=8. 큰 상자 3개(3단) + 안쪽 쪽방(lz 1~2, 철문 2칸)"""
    B = Stamp()
    B.bx(0, 0, 0, 8, 0, 8, "stone_bricks")
    B.bx(1, 0, 1, 7, 0, 7, "birch_planks")
    B.bx(1, 1, 1, 7, 4, 7, "air")
    for x in range(9):
        for z in range(9):
            if x in (0, 8) or z in (0, 8):
                B.bx(x, 1, z, x, 4, z, BRICK)
    for (x, z) in ((0, 0), (8, 0), (0, 8), (8, 8)):
        B.bx(x, 1, z, x, 4, z, "stripped_spruce_log")
    B.bx(0, 5, 0, 8, 5, 8, "spruce_planks")          # 평지붕 (-1, 위는 지상 흙)
    for x in (2, 6):                                  # 앞면 창 (옆 · 뒤는 옹벽 속이라 앞으로)
        B.bx(x, 2, 8, x, 3, 8, "light_blue_stained_glass_pane")
    for x, hg in ((4, "left"), (5, "right")):                       # 철문 2칸: 주인만 엶
        B.p(x, 1, 8, f"iron_door[facing=north,half=lower,hinge={hg}]")
        B.p(x, 2, 8, f"iron_door[facing=north,half=upper,hinge={hg}]")
    for y in (1, 2, 3):                               # 큰 상자 3개를 3단으로: 동쪽 벽 · 앞벽 모서리 (서쪽을 볼 때 남쪽 = left)
        B.p(7, y, 6, "chest[facing=west,type=right]")
        B.p(7, y, 7, "chest[facing=west,type=left]")
    B.bx(1, 1, 3, 7, 4, 3, BRICK)                     # 쪽방 칸막이 (안쪽 lz 1~2), 철문 2칸 · 한 짝씩 열림
    for x, hg in ((4, "left"), (5, "right")):
        B.p(x, 1, 3, f"iron_door[facing=north,half=lower,hinge={hg}]")
        B.p(x, 2, 3, f"iron_door[facing=north,half=upper,hinge={hg}]")
    B.p(4, 4, 6, "lantern[hanging=true]")
    B.p(4, 4, 1, "lantern[hanging=true]")
    B.p(0, 1, 9, "stone_brick_wall")                  # 문 옆 등불 기둥
    B.p(0, 2, 9, "lantern")
    return B


# ================================================================ 안전 스폰 (북쪽 가운데) : 상점 · 수리 · 창고
SX0, SZ0, SX1, SZ1 = MX - 48, 8, MX + 48, 58
boxm(SX0, G, SZ0, SX1, G, SZ1, [("smooth_stone", 6), ("polished_andesite", 4)])
for x in range(SX0, SX1 + 1):
    for z in range(SZ0, SZ1 + 1):
        if x in (SX0, SX1) or z in (SZ0, SZ1):
            put(x, G, z, "cyan_terracotta")
        elif (x - MX) % 10 == 0 or (z - 33) % 10 == 0:
            put(x, G, z, "stone_bricks")
used(SX0, SZ0, SX1, SZ1, 3)
for x in range(SX0 - 2, SX1 + 3):             # 안전구역 경계 (하늘색 띠, 입구 자리 비움)
    for z in range(SZ0 - 2, SZ1 + 3):
        if (x in (SX0 - 2, SX1 + 2) or z in (SZ0 - 2, SZ1 + 2)) and not (MX - 6 <= x <= MX + 6 and z == SZ1 + 2):
            put(x, G, z, "light_blue_concrete")
for x in range(MX - 7, MX + 7):               # 분수
    for z in range(26, 41):
        r = math.hypot(x + 0.5 - MX, z + 0.5 - 33)
        if r <= 5:
            put(x, G - 1, z, "stone_bricks")
            put(x, G, z, "water")
        elif r <= 6.2:
            put(x, G, z, "quartz_bricks")
            put(x, G + 1, z, "quartz_slab")
box(MX - 1, G - 1, 32, MX, G + 3, 33, "quartz_pillar")
box(MX - 1, G + 4, 32, MX, G + 4, 33, "sea_lantern")
box(MX - 3, G, 43, MX + 3, G, 47, "chiseled_quartz_block")
box(MX - 1, G, 44, MX + 1, G, 46, "gold_block")
labels.append((MX, 36, "안전 스폰"))
pavilion(MX - 46, 16, MX - 26, 38, "cyan_wool")   # 수리소 (서)
for i, x in enumerate(range(MX - 43, MX - 28, 3)):
    put(x, G + 1, 26, "anvil[facing=north]" if i % 2 == 0 else "grindstone[face=floor,facing=north]")
    put(x, G + 1, 32, "smithing_table" if i % 2 == 0 else "crafting_table")
sign(MX - 36, G + 1, 40, ["수리소", "모루 · 숫돌", "장비 수리", ""], 0)
labels.append((MX - 36, 27, "수리"))
pavilion(MX - 20, 12, MX + 20, 22, "blue_wool")   # 창고 (가운데 뒤)
for x in range(MX - 18, MX + 19, 2):
    put(x, G + 1, 14, "ender_chest[facing=south]")
    put(x, G + 1, 19, "chest[facing=south]" if x % 4 else "barrel[facing=up]")
sign(MX, G + 1, 24, ["창고", "엔더 상자", "개인 보관함", ""], 0)
labels.append((MX, 17, "창고"))
pavilion(MX + 26, 16, MX + 46, 38, "yellow_wool", back_wall=False)   # 상점 (동)
for x, col in zip(range(MX + 28, MX + 41, 6), ("red", "blue", "lime")):
    for z0 in (19, 30):
        for xx in range(x, x + 5):
            for zz in range(z0, z0 + 5):
                put(xx, G + 4, zz, f"{col}_wool" if (xx - x) % 2 == 0 else "white_wool")
        for (xx, zz) in ((x, z0), (x + 4, z0), (x, z0 + 4), (x + 4, z0 + 4)):
            box(xx, G + 1, zz, xx, G + 3, zz, "spruce_fence")
        for xx in range(x + 1, x + 4):
            put(xx, G + 1, z0 + 4, "barrel[facing=up]")
        put(x + 2, G + 1, z0 + 1, "chest[facing=south]")
sign(MX + 36, G + 1, 40, ["상점", "구매 · 판매", "", ""], 0)
labels.append((MX + 36, 27, "상점"))
for x0 in (MX - 8, MX + 6):                   # 입장 문
    boxm(x0, G + 1, 51, x0 + 2, G + 9, 54, BRICK)
    box(x0, G + 10, 51, x0 + 2, G + 10, 54, "chiseled_stone_bricks")
    put(x0 + 1, G + 11, 52, "lantern")
boxm(MX - 5, G + 7, 51, MX + 5, G + 9, 54, BRICK)
box(MX - 5, G + 7, 51, MX + 5, G + 7, 51, "cyan_wool")
box(MX - 5, G + 7, 54, MX + 5, G + 7, 54, "cyan_wool")
sign(MX - 9, G + 1, 61, ["입장", "↓ 집전 구역", "PVP 시작", ""], 0, "dark_red")
sign(MX, G + 1, 49, ["안전 스폰", "PVP 금지", "상점 · 수리 · 창고", ""], 0, "dark_aqua")
# WaveCore protect-region (전투 중 진입 금지). 높이는 월드 전체: 발밑 Y65 에서 붙이면 Y -64 ~ 319
regions.append(("protect", SX0 - 2, G + 1 - (65 + 64), SZ0 - 2, SX1 + 2, G + 1 + (319 - 65), SZ1 + 2))


# ================================================================ 팀집 T1~T12 (위아래 6개씩)
TEAM_COLS = ["red", "orange", "yellow", "lime", "green", "cyan", "light_blue", "blue", "purple", "magenta", "pink", "brown"]
SLOT_X = [4, 36, 68, W - 98, W - 66, W - 34]       # 마당 30칸, 동쪽은 서쪽과 대칭
LARGE = {0, 5, 6, 11}                              # 대형 팀집: 네 모서리 T1 · T6 · T7 · T12
TW, TD = 25, 17
for n in range(12):
    top = n < 6
    x0 = SLOT_X[n % 6]
    x1, (z0, z1) = x0 + 29, ((6, 41) if top else (L - 42, L - 7))
    col = TEAM_COLS[n]
    used(x0, z0, x1, z1, 2)
    boxm(x0 + 1, G, z0 + 1, x1 - 1, G, z1 - 1, [("grass_block", 5), ("coarse_dirt", 3), ("gravel", 2)])
    gz = z1 if top else z0                         # 문 쪽 (가운데 방향)
    cx = (x0 + x1) // 2
    for x in range(x0, x1 + 1):                    # 마당 담 (3칸 + 성가퀴)
        for z in range(z0, z1 + 1):
            if x not in (x0, x1) and z not in (z0, z1):
                continue
            if z == gz and abs(x - cx) <= 2:
                continue
            boxm(x, G + 1, z, x, G + 3, z, BRICK)
            if (x + z) % 2 == 0:
                put(x, G + 4, z, "stone_bricks")
            put(x, G, z, f"{col}_concrete")
    for x in (cx - 3, cx + 3):                     # 대문 기둥
        box(x, G + 1, gz, x, G + 5, gz, f"{col}_concrete")
        put(x, G + 6, gz, "lantern")
    hx, hz = cx - TW // 2, (z0 + 6 if top else z1 - 6 - TD + 1)
    B, roof = team_house(TW, TD, col, n in LARGE)
    place(B, hx, G, hz, TD, flip=not top)
    for zz, fc in ((hz + TD, "south"), (hz - 1, "north")):      # 앞문 · 뒷문 위 표지판
        door_sign(hx + TW // 2, G + 3, zz, fc, [f"T{n + 1} 팀집"] + TEAM_SIGN[1:])
    for z in (range(hz + TD + 2, gz) if top else range(gz + 1, hz - 2)):   # 집 앞 → 대문 길
        for x in range(cx - 1, cx + 2):
            put(x, G, z, "cobblestone" if R.random() < 0.7 else "gravel")
    for (x, z) in ((x0 + 3, z0 + 4), (x1 - 3, z0 + 4), (x0 + 3, z1 - 4), (x1 - 3, z1 - 4)):
        put(x, G + 1, z, R.choice(["barrel[facing=up]", "hay_block"]))
    sign(cx + 4, G + 1, gz + (1 if top else -1), [f"T{n + 1} 팀집", "대형 (옥상 +12)" if n in LARGE else "옥상 +9", "", ""], 0 if top else 8)
    labels.append((cx, (z0 + z1) // 2, f"T{n + 1}" + (" 대형" if n in LARGE else "")))
    regions.append((f"team_{n + 1}_yard", x0, 0, z0, x1, H - 1, z1))
    regions.append((f"team_{n + 1}_house", hx + 1, G + 1, hz + 1, hx + TW - 2, G + roof - 1, hz + TD - 2))


# ================================================================ 개인집 A~D (반지하: 수직 옹벽 + 면마다 계단 1개, 집은 옹벽 속, 바닥 -6, 지붕 -1)
PD = 6
FY = G - PD                                        # 개인집 구역 바닥 블록 높이
PZONES = [("A", 14, 86, 78, 146), ("B", W - 79, 86, W - 15, 146), ("C", 14, 231, 78, 291), ("D", W - 79, 231, W - 15, 291)]
NODES = {}
for (name, x0, z0, x1, z1) in PZONES:
    used(x0, z0, x1, z1, 2)
    nx, nz = (x0 + x1) // 2, (z0 + z1) // 2
    NODES[name] = (nx, nz)
    ex0, ez0, ex1, ez1 = x0 + 1, z0 + 9, x1 - 1, z1 - 9   # 파낸 마당 (북 · 남 9칸 띠는 집이 들어갈 옹벽)
    clear(ex0, FY + 1, ez0, ex1, G + 4, ez1)
    boxm(ex0, FY, ez0, ex1, FY, ez1, [("grass_block", 6), ("coarse_dirt", 2), ("moss_block", 1), ("dirt_path", 1)])
    for x in range(ex0 - 1, ex1 + 2):              # 옹벽 면 + 윗 테두리 + 난간
        for z in range(ez0 - 1, ez1 + 2):
            if x in (ex0 - 1, ex1 + 1) or z in (ez0 - 1, ez1 + 1):
                boxm(x, FY, z, x, G - 1, z, [("stone_bricks", 6), ("mossy_stone_bricks", 3), ("cracked_stone_bricks", 1)])
                put(x, G, z, "chiseled_stone_bricks")
                put(x, G + 1, z, "stone_brick_wall")
    # 나가는 계단: 면마다 가운데 하나 (폭 5, 6단: 바닥 -6 → 지상)
    for (side, face) in (("n", "north"), ("s", "south"), ("w", "west"), ("e", "east")):
        for k in range(6):
            y = G - k
            for c in range(-3, 4):
                if side in "ns":
                    x, z = nx + c, (ez0 + k if side == "n" else ez1 - k)
                    rx, rz = nx + c, (ez0 - 1 if side == "n" else ez1 + 1)
                else:
                    x, z = (ex0 + k if side == "w" else ex1 - k), nz + c
                    rx, rz = (ex0 - 1 if side == "w" else ex1 + 1), nz + c
                if abs(c) == 3:                    # 옆벽 + 난간
                    box(x, FY, z, x, y, z, "stone_bricks")
                    put(x, y + 1, z, "stone_brick_wall")
                else:
                    box(x, FY, z, x, y - 1, z, "stone_bricks")
                    put(x, y, z, f"stone_brick_stairs[facing={face}]")
                    clear(x, y + 1, z, x, G + 4, z)
                    clear(rx, G + 1, rz, rx, G + 1, rz)          # 계단 위 난간 틈
    # 집 8채: 북쪽 옹벽 속 4채(남쪽을 봄) · 남쪽 옹벽 속 4채(북쪽을 봄), 앞면만 옹벽 면에 드러남
    k = 1
    for top in (True, False):
        for off in (-26, -13, 5, 18):              # 가운데 계단(nx±3) 양옆으로 2채씩
            hx = nx + off
            hz = z0 if top else z1 - 8
            place(personal_house("white"), hx, FY, hz, 9, flip=not top)
            regions.append((f"house_{name.lower()}{k}", hx + 1, FY + 1, hz + 1, hx + 7, FY + 4, hz + 7))
            door_sign(hx + 4, FY + 3, hz + 9 if top else hz - 1, "south" if top else "north", [f"개인집 {name}-{k}"] + PERSONAL_SIGN[1:])
            door_sign(hx + 4, FY + 3, hz + 4, "south" if top else "north", [f"개인집 {name}-{k}"] + PERSONAL_SIGN[1:])   # 쪽방 문 위 (주인만 엶)
            k += 1
    for _ in range(10):                            # 가운데 마당 엄폐물 · 등불
        x, z = R.randint(x0 + 16, x1 - 16), R.randint(nz - 16, nz + 16)
        if abs(x - nx) > 10 or abs(z - nz) > 8:    # 가운데 구덩이 피함
            boxm(x, FY + 1, z, x + R.randint(0, 3), FY + R.randint(1, 2), z, OLD)
    for x in range(x0 + 16, x1 - 12, 20):
        for z in (nz - 8, nz + 8):
            box(x, FY + 1, z, x, FY + 3, z, "spruce_fence")
            put(x, FY + 4, z, "lantern")
    labels.append((nx, nz - 10, f"개인집 {name} (-6)"))
    regions.append((f"pzone_{name.lower()}", x0, 0, z0, x1, H - 1, z1))


# ================================================================ 개방형 필드 장식: 바위 기둥 · 폐허 조각 · 나무
def spire(cx, cz, h):
    for x in range(cx - 2, cx + 3):
        for z in range(cz - 2, cz + 3):
            r = math.hypot(x - cx, z - cz)
            top = int(h * max(0.0, 1 - r / 2.6) + R.uniform(-1, 1)) if r > 0.5 else h
            for y in range(1, top + 1):
                put(x, G + y, z, pick([("stone", 4), ("andesite", 3), ("tuff", 2), ("mossy_cobblestone", 1)]))
            if r <= 3:
                put(x, G, z, "coarse_dirt")


def overlaps(a, b, gap):
    return not (a[2] + gap < b[0] or b[2] + gap < a[0] or a[3] + gap < b[1] or b[3] + gap < a[1])


def ruin_building(x0, z0, x1, z1):
    base = R.randint(4, 7)
    door_sides = R.sample(["n", "s", "w", "e"], 2)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x not in (x0, x1) and z not in (z0, z1):
                if R.random() < 0.45:
                    put(x, G, z, R.choice(["spruce_planks", "gravel", "cobblestone"]))
                if R.random() < 0.05:
                    put(x, G + 1, z, R.choice(["cobblestone", "gravel", "cobweb"]))
                continue
            side = "n" if z == z0 else "s" if z == z1 else "w" if x == x0 else "e"
            mid = (x0 + x1) // 2 if side in "ns" else (z0 + z1) // 2
            pos = x if side in "ns" else z
            if side in door_sides and abs(pos - mid) <= 1:
                continue
            h = 0 if R.random() < 0.1 else max(0, base - int(abs(math.sin(x * 0.7 + z * 1.3)) * 4) - R.randint(0, 3))
            for y in range(1, h + 1):
                if not (y in (3, 4) and (pos - mid) % 3 == 0 and abs(pos - mid) > 1):     # 창 구멍
                    put(x, G + y, z, pick(OLD))


def ruin_piece(x0, z0):
    """ㄱ자 무너진 담 (28칸) + 작은 폐가 (17x17)"""
    used(x0, z0, x0 + 65, z0 + 30, 1)
    for i in range(29):
        for (x, z) in ((x0 + i, z0), (x0 + i, z0 + 1), (x0, z0 + i), (x0 + 1, z0 + i)):
            h = max(0, int(5 + 2 * math.sin(i * 0.5 + x0)) - R.randint(0, 3))
            for y in range(1, h + 1):
                put(x, G + y, z, pick(OLD))
            put(x, G, z, "cobblestone")
    for _ in range(30):
        x, z = x0 + R.randint(2, 27), z0 + R.randint(2, 27)
        if get(x, G + 1, z) == "air":
            put(x, G + 1, z, R.choice(["cobblestone", "mossy_cobblestone", "gravel", "cobblestone_slab"]))
    ruin_building(x0 + 44, z0 + 9, x0 + 60, z0 + 25)


for (x, z) in ((14, 46), (14, 193), (W - 80, 46), (W - 80, 193)):
    ruin_piece(x, z)
for (x, z, h) in [(92, 66, 8), (122, 74, 6), (178, 70, 7), (207, 66, 9), (104, 104, 6), (136, 110, 8), (165, 107, 5), (196, 100, 7),
         (96, 250, 8), (126, 276, 6), (174, 274, 9), (203, 252, 6), (110, 118, 5), (189, 118, 6), (192, 280, 5), (106, 279, 7)]:
    if 0 <= x < W and 0 <= z < L and not USED[z, x]:
        spire(x, z, h)
labels.append((MX - 40, 92, "북부 개방형 필드"))
labels.append((MX - 40, 262, "남부 개방형 필드"))


def tree(x, z, big):
    log, leaf = ("dark_oak_log", "dark_oak_leaves") if R.random() < 0.3 else ("oak_log", "oak_leaves")
    th = R.randint(6, 9) if big else R.randint(4, 6)
    rr = 3 if big else 2
    for dy in range(-rr, rr + 1):
        for dx in range(-rr, rr + 1):
            for dz in range(-rr, rr + 1):
                if dx * dx + dy * dy + dz * dz <= rr * rr + 1 and R.random() < 0.92:
                    put(x + dx, G + 1 + th + dy, z + dz, f"{leaf}[persistent=true]")
    box(x, G + 1, z, x, G + th, z, log)


# ================================================================ 메인 집전장 · 핫플레이스 (120 x 120)
boxm(CX0, G, CZ0, CX1, G, CZ1, BRICK)
clear(CX0, G + 1, CZ0, CX1, G + 12, CZ1)
used(CX0, CZ0, CX1, CZ1, 2)
for x in range(CX0, CX1 + 1):
    for z in range(CZ0, CZ1 + 1):
        rx, rz = x + 0.5 - MX, z + 0.5 - MZ
        r = math.hypot(rx, rz)
        if min(x - CX0, CX1 - x, z - CZ0, CZ1 - z) <= 1:
            put(x, G, z, "polished_andesite")
        elif r > 25 and (abs(rx) < 1 or abs(rz) < 1 or abs(abs(rx) - abs(rz)) < 0.8):
            put(x, G, z, "yellow_terracotta")
        if r <= 24:
            if r > 22.8:
                put(x, G, z, "chiseled_stone_bricks")
            elif r > 21.6:
                put(x, G, z, "packed_mud")
            elif 7 <= r <= 8.4:
                put(x, G, z, "gold_block")
            elif r <= 5:
                put(x, G, z, "mud_bricks" if r < 4 else "packed_mud")
            elif x % 8 == 0 or z % 8 == 0:
                put(x, G, z, "light_gray_concrete")
            else:
                put(x, G, z, "smooth_sandstone" if r < 14 else "polished_andesite")
SIDE = CX1 - CX0 + 1
for j in range(SIDE):                  # 낮은 외곽 담 (가운데 · 모서리 옆 열림)
    if j < 15 or SIDE // 2 - 7 <= j <= SIDE // 2 + 6 or j >= SIDE - 15:
        continue
    for (x, z) in ((CX0 + j, CZ0), (CX0 + j, CZ1), (CX0, CZ0 + j), (CX1, CZ0 + j)):
        put(x, G + 1, z, "stone_brick_wall")
tower(CX0, CZ0, ("east", "south"))
tower(CX1 - 9, CZ0, ("west", "south"))
tower(CX0, CZ1 - 9, ("east", "north"))
tower(CX1 - 9, CZ1 - 9, ("west", "north"))
for (dx0, dz0, dx1, dz1) in ((-36, -49, -27, -44), (26, -49, 35, -44)):   # 물웅덩이 (북쪽 2개를 네 방향으로)
    for k in range(4):
        pts = [(dx0, dz0), (dx1, dz1)]
        for _ in range(k):
            pts = [(-dz - 1, dx) for (dx, dz) in pts]
        xs, zs = [MX + q[0] for q in pts], [MZ + q[1] for q in pts]
        x0, x1, z0, z1 = min(xs), max(xs), min(zs), max(zs)
        box(x0 - 1, G, z0 - 1, x1 + 1, G, z1 + 1, "smooth_stone")
        box(x0, G - 2, z0, x1, G - 2, z1, "stone_bricks")
        box(x0, G - 1, z0, x1, G, z1, "water")
for k in range(8):                     # 기둥 8개 (r=35)
    a = math.radians(22.5 + 45 * k)
    px, pz = int(round(MX + 35 * math.cos(a))), int(round(MZ + 35 * math.sin(a)))
    boxm(px - 1, G + 1, pz - 1, px + 1, G + 6, pz + 1, BRICK)
    box(px - 1, G + 7, pz - 1, px + 1, G + 7, pz + 1, "chiseled_stone_bricks")
    put(px, G + 8, pz, "lantern")
box(MX, G + 1, MZ, MX, G + 11, MZ, "dark_oak_fence")
box(MX + 1, G + 9, MZ, MX + 3, G + 11, MZ, "white_wool")
put(MX, G + 12, MZ, "lantern")
labels.append((MX, CZ0 + 18, "메인 집전장"))
labels.append((MX, MZ + 16, "핫플레이스"))
regions.append(("main_arena", CX0, 0, CZ0, CX1, H - 1, CZ1))


# ================================================================ 구덩이 필드 (남쪽, 바닥 -12)
PZM = (PZ0 + PZ1) // 2
used(PX0, PZ0, PX1, PZ1, 2)


def pit_depth(x, z):
    d = min(x - PX0, PX1 - x, z - PZ0, PZ1 - z)
    if MX - 14 <= x <= MX - 10 and z - PZ0 < 24:           # 북쪽 경사로 (가운데 하수구 출구 옆)
        dd = z - PZ0
        return min(12, (dd + 1) // 2), "north", dd
    if PZM - 2 <= z <= PZM + 2 and (x - PX0 < 24 or PX1 - x < 24):
        dd = x - PX0 if x - PX0 < 24 else PX1 - x
        return min(12, (dd + 1) // 2), "west" if x - PX0 < 24 else "east", dd
    return min(12, (d // 3 + 1) * 2), None, d          # 3칸마다 2칸씩 내려가는 계단식


for x in range(PX0 - 1, PX1 + 2):
    for z in range(PZ0 - 1, PZ1 + 2):
        if x in (PX0 - 1, PX1 + 1) or z in (PZ0 - 1, PZ1 + 1):
            put(x, G, z, "chiseled_stone_bricks")
            box(x, G - 3, z, x, G - 1, z, "stone_bricks")
            clear(x, G + 1, z, x, G + 3, z)
for x in range(PX0, PX1 + 1):
    for z in range(PZ0, PZ1 + 1):
        dep, ramp, dd = pit_depth(x, z)
        top = G - dep
        clear(x, top + 1, z, x, G + 6, z)
        for y in range(top - 2, top):
            put(x, y, z, pick(BRICK))
        if ramp and dd % 2 == 1 and dep < 12:
            put(x, top, z, f"stone_brick_stairs[facing={ramp}]")
        elif dep == 12:
            put(x, top, z, pick([("stone_bricks", 5), ("cobblestone", 2), ("gravel", 1), ("coarse_dirt", 2)]))
        else:
            put(x, top, z, pick([("mossy_stone_bricks", 3), ("stone_bricks", 4), ("mossy_cobblestone", 2), ("moss_block", 1)]))
FLOOR = G - 12
for _ in range(24):
    x, z = R.randint(PX0 + 20, PX1 - 20), R.randint(PZ0 + 18, PZ1 - 18)
    if pit_depth(x, z)[1] is None and abs(z - PZM) > 3 and abs(x - MX) > 6:
        boxm(x, FLOOR + 1, z, x + R.randint(0, 2), FLOOR + R.randint(1, 2), z + R.randint(0, 1), OLD)
for (x, z) in ((PX0 + 20, PZ0 + 18), (PX1 - 20, PZ0 + 18), (PX0 + 20, PZ1 - 18), (PX1 - 20, PZ1 - 18)):
    box(x, FLOOR + 1, z, x, FLOOR + 7, z, "scaffolding[distance=0,bottom=false]")
for x in range(PX0 + 2, PX1, 8):
    for z in range(PZ0 + 1, PZ1, 3):
        dep, ramp, d = pit_depth(x, z)
        if ramp is None and d % 3 == 2 and get(x, G - dep + 1, z) == "air":
            put(x, G - dep + 1, z, "lantern")
labels.append((MX, PZM + 8, "구덩이 필드 (-12)"))
regions.append(("pit_arena", PX0, 0, PZ0, PX1, H - 1, PZ1))


# ================================================================ 지하 하수구 (바닥 -12, 통로 폭 7 · 높이 4, 가운데 물길)
SF = G - 12                            # 걷는 바닥 블록 (= 구덩이 바닥)
J = (MX, MZ)                           # 지하 교차로 (메인 집전장 아래)
PIT_IN = (MX, PZ0 - 1)
CD_MID = (MX, NODES["C"][1])
TUNNELS = [(NODES["A"], NODES["B"]), (NODES["A"], NODES["C"]), (NODES["B"], NODES["D"]), (NODES["C"], NODES["D"]),
           (NODES["A"], J), (NODES["B"], J), (NODES["C"], J), (NODES["D"], J), (CD_MID, PIT_IN)]
JX0, JZ0, JX1, JZ1 = MX - 16, MZ - 12, MX + 15, MZ + 11       # 교차로 방 (32 x 24)
WALL_MIX = [("stone_bricks", 60), ("mossy_stone_bricks", 12), ("cracked_stone_bricks", 10), ("bricks", 18)]


def seg_dist(a, b, pad):
    (x0, z0), (x1, z1) = a, b
    bx0, bx1 = max(min(x0, x1) - pad, 0), min(max(x0, x1) + pad, W - 1)
    bz0, bz1 = max(min(z0, z1) - pad, 0), min(max(z0, z1) + pad, L - 1)
    X, Z = np.meshgrid(np.arange(bx0, bx1 + 1), np.arange(bz0, bz1 + 1))
    dx, dz = x1 - x0, z1 - z0
    ln = math.hypot(dx, dz)
    t = np.clip(((X - x0) * dx + (Z - z0) * dz) / (ln * ln), 0, 1)
    return (slice(bz0, bz1 + 1), slice(bx0, bx1 + 1)), np.hypot(X - (x0 + t * dx), Z - (z0 + t * dz)), t * ln, ln


def fill(ys, sl, m, mix):
    ids = np.array([bid(b) for b, _ in mix], np.uint16)
    p = np.array([v for _, v in mix], float)
    sub = A[ys, sl[0], sl[1]]
    sub[:, m] = NR.choice(ids, size=(sub.shape[0], int(m.sum())), p=p / p.sum())


segs = [seg_dist(a, b, 6) for a, b in TUNNELS]
for sl, d, _, _ in segs:                                       # 1) 껍데기
    fill(slice(SF - 3, SF + 6), sl, d <= 4.5, WALL_MIX)
boxm(JX0 - 1, SF - 3, JZ0 - 1, JX1 + 1, SF + 8, JZ1 + 1, WALL_MIX)
for sl, d, _, _ in segs:                                       # 2) 통로 비우기 + 바닥
    m = d <= 3.5
    fill(slice(SF, SF + 1), sl, m, BRICK)
    A[SF + 1:SF + 5, sl[0], sl[1]][:, m] = 0
boxm(JX0, SF, JZ0, JX1, SF, JZ1, [("polished_andesite", 5), ("stone_bricks", 4), ("mossy_stone_bricks", 1)])
clear(JX0, SF + 1, JZ0, JX1, SF + 7, JZ1)
NEAR = list(NODES.values()) + [CD_MID]   # 물길 · 기둥 비우는 자리 (개인집 구덩이 · 구덩이 갈림)
Xg, Zg = np.meshgrid(np.arange(W), np.arange(L))
for (sl, d, s, ln) in segs:                                    # 3) 물길 (교차점 · 교차로 방 · 구덩이 자리는 비움)
    xs, zs = Xg[sl], Zg[sl]
    m = (d <= 1.2) & ~((xs >= JX0 - 1) & (xs <= JX1 + 1) & (zs >= JZ0 - 1) & (zs <= JZ1 + 1))
    for (nx, nz) in NEAR:
        m &= np.hypot(xs - nx, zs - nz) > 6
    A[SF, sl[0], sl[1]][m] = 0
    A[SF - 2:SF, sl[0], sl[1]][:, m] = bid("water")
    lily = m & (NR.random(m.shape) < 0.05)
    A[SF, sl[0], sl[1]][lily] = bid("lily_pad")
    bridge = m & (np.abs((s % 24) - 12) < 0.8)
    A[SF, sl[0], sl[1]][bridge] = bid("spruce_slab[type=top]")
for (a, b) in TUNNELS:                                         # 4) 등불 · 기둥
    (x0, z0), (x1, z1) = a, b
    ln = math.hypot(x1 - x0, z1 - z0)
    ux, uz = (x1 - x0) / ln, (z1 - z0) / ln
    for s in range(6, int(ln) - 5, 10):
        for side in (-1, 1):
            x, z = int(round(x0 + ux * s - uz * 2.5 * side)), int(round(z0 + uz * s + ux * 2.5 * side))
            if get(x, SF + 4, z) == "air" and get(x, SF + 5, z) != "air":
                put(x, SF + 4, z, "lantern[hanging=true]")
    for s in range(12, int(ln) - 8, 16):
        cx, cz = x0 + ux * s, z0 + uz * s
        if any(math.hypot(cx - nx, cz - nz) < 10 for (nx, nz) in NEAR + [J]):
            continue
        for side in (-1, 1):
            x, z = int(round(cx - uz * 3 * side)), int(round(cz + ux * 3 * side))
            box(x, SF + 1, z, x, SF + 4, z, "stone_bricks")
# 교차로 방: 엄폐 기둥 · 낮은 벽 · 등불
for x in range(JX0 + 5, JX1 - 3, 7):
    for z in range(JZ0 + 5, JZ1 - 3, 7):
        if abs(x - MX) > 3 or abs(z - MZ) > 3:
            boxm(x, SF + 1, z, x + 1, SF + 6, z + 1, BRICK)
            put(x, SF + 7, z, "chiseled_stone_bricks")
for _ in range(8):
    x, z = R.randint(JX0 + 3, JX1 - 4), R.randint(JZ0 + 3, JZ1 - 3)
    if get(x, SF + 1, z) == "air":
        boxm(x, SF + 1, z, x + 2, SF + 1, z, OLD)
for x in range(JX0 + 2, JX1, 6):
    for z in (JZ0 + 2, JZ1 - 2):
        put(x, SF + 6, z, "lantern[hanging=true]")
# 개인집 마당 가운데 구덩이 (15 x 11, 바닥 -12 = 하수구 바닥). 하수구 통로가 구덩이 벽으로 바로 열림
for name, (nx, nz) in NODES.items():
    px0, pz0, px1, pz1 = nx - 7, nz - 5, nx + 7, nz + 5
    for x in range(px0 - 1, px1 + 2):            # 벽: 하수구 통로 입구(공기)는 그대로 둠
        for z in range(pz0 - 1, pz1 + 2):
            if x in (px0 - 1, px1 + 1) or z in (pz0 - 1, pz1 + 1):
                for y in range(SF + 1, FY):
                    if get(x, y, z) != "air":
                        put(x, y, z, pick(BRICK))
                put(x, FY, z, "chiseled_stone_bricks")
                put(x, FY + 1, z, "stone_brick_wall")
    clear(px0, SF + 1, pz0, px1, FY + 4, pz1)
    boxm(px0, SF, pz0, px1, SF, pz1, [("stone_bricks", 5), ("mossy_stone_bricks", 3), ("cobblestone", 1), ("gravel", 1)])
    box(px0, SF - 3, pz0, px1, SF - 1, pz1, "stone_bricks")       # 물길은 구덩이 밑에서 막음
    west = nx < MX                               # 내려가는 계단: 통로가 없는 바깥쪽 벽
    face = "west" if west else "east"
    for k in range(6):                           # 6단: 마당(-6) → 바닥(-12)
        x = px0 + k if west else px1 - k
        y = FY - k
        for z in range(nz - 2, nz + 3):
            box(x, SF + 1, z, x, y - 1, z, "stone_bricks")
            put(x, y, z, f"stone_brick_stairs[facing={face}]")
    clear(px0 - 1 if west else px1 + 1, FY + 1, nz - 2, px0 - 1 if west else px1 + 1, FY + 1, nz + 2)
    put(px0 - 1 if west else px1 + 1, FY, nz - 3, "stone_bricks")
    for z in (pz0 + 1, pz1 - 1):                  # 등불은 계단 쪽 모서리만 (반대쪽은 통로 입구)
        put(px0 + 1 if west else px1 - 1, SF + 1, z, "lantern")
    sign(nx, FY + 1, pz1 + 2, ["구덩이", "↓ 지하 하수구", f"{name} 연결", ""], 0, "dark_gray")
# 구덩이 출구: 계단식 벽을 파낸 길 (가운데 x MX±4)
for z in range(PZ0, PZ1 + 1):
    for x in range(MX - 4, MX + 5):
        dep = pit_depth(x, z)[0]
        if dep >= 12:
            continue
        if abs(x - MX) == 4:
            for y in range(SF, G - dep + 1):
                put(x, y, z, pick(BRICK))
        else:
            clear(x, SF + 1, z, x, G + 6, z)
            if abs(x - MX) <= 1:
                put(x, SF, z, "air")
                box(x, SF - 2, z, x, SF - 1, z, "water")
                put(x, SF - 3, z, "stone_bricks")
            else:
                put(x, SF, z, pick(BRICK))
regions.append(("sewer", 0, 0, 0, W - 1, SF + 5, L - 1))
regions.append(("sewer_junction", JX0, SF, JZ0, JX1, SF + 7, JZ1))


# ================================================================ 들판 나무 · 풀
free = ~USED & (A[G] == bid("grass_block")) & (A[G + 1] == 0)
cand = np.argwhere(free)
NR.shuffle(cand)
trees = []
for (z, x) in cand[:6000]:
    if len(trees) > 40:
        break
    if any(abs(x - tx) < 14 and abs(z - tz) < 14 for tx, tz in trees):
        continue
    if not free[max(z - 3, 0):z + 4, max(x - 3, 0):x + 4].all():
        continue
    trees.append((x, z))
    tree(int(x), int(z), R.random() < 0.35)
free = ~USED & (A[G] == bid("grass_block")) & (A[G + 1] == 0)
A[G + 1][free & (NR.random(free.shape) < 0.08)] = bid("short_grass")
for (z, x) in np.argwhere(free & (NR.random(free.shape) < 0.006)):
    put(x, G + 1, z, R.choice(["poppy", "dandelion", "cornflower", "azure_bluet", "oxeye_daisy"]))

ORIGIN = (MX, G + 1, MZ)     # //paste 기준: 메인 집전장 한가운데 땅 위 (발밑 Y=65 에서 붙이면 필드 표면 Y=64)


# ================================================================ 저장
def write(out):
    flat = A.reshape(-1)
    if len(PAL) <= 128:
        data = flat.astype(np.uint8).tobytes()
    else:
        lut = [varint(i) for i in range(len(PAL))]
        data = b"".join(lut[i] for i in flat.tolist())
    ents = b""
    for (x, y, z, lines, rot, color) in signs:
        lines = (list(lines) + ["", "", "", ""])[:4]
        ents += (tag(8, "Id", s_str("minecraft:sign"))
                 + tag(11, "Pos", struct.pack(">i", 3) + struct.pack(">iii", x, y, z))
                 + tag(10, "front_text", _sign_text(lines, color))
                 + tag(10, "back_text", _sign_text(["", "", "", ""], "black"))
                 + tag(1, "is_waxed", b"\x01") + b"\x00")
    pal = b"".join(tag(3, k, struct.pack(">i", v)) for k, v in PI.items()) + b"\x00"
    ox, oy, oz = ORIGIN
    body = b"".join([
        tag(3, "Version", struct.pack(">i", 2)),
        tag(3, "DataVersion", struct.pack(">i", 3955)),
        tag(2, "Width", struct.pack(">h", W)),
        tag(2, "Height", struct.pack(">h", H)),
        tag(2, "Length", struct.pack(">h", L)),
        tag(11, "Offset", struct.pack(">i", 3) + struct.pack(">iii", -ox, -oy, -oz)),
        tag(3, "PaletteMax", struct.pack(">i", len(PAL))),
        tag(10, "Palette", pal),
        tag(7, "BlockData", struct.pack(">i", len(data)) + data),
        tag(9, "BlockEntities", bytes([10]) + struct.pack(">i", len(signs)) + ents),
    ])
    with gzip.open(out, "wb") as f:
        f.write(tag(10, "Schematic", body + b"\x00"))
    print(f"{out}: {W}x{H}x{L}, 블록 {int((A != 0).sum())}개, 팔레트 {len(PAL)}종, 표지판 {len(signs)}개, 데이터 {len(data)}B")


def write_regions(out):
    ox, oy, oz = ORIGIN
    flags = {"protect": "pvp deny, build deny, use · interact · chest-access allow, 우선순위 10 (WaveCore: 전투 중 진입 금지 · 스킬 금지)"}
    with open(out, "w") as f:
        f.write("# 집전 월드 WorldGuard 구역 (기준점 = 붙여넣을 때 서 있던 자리 = 중앙 광장 한가운데 땅 위)\n")
        f.write("# 좌표는 기준점에서의 상대값. 실제 좌표 = 기준점 + 상대값 → //pos1, //pos2 로 잡고 /rg define\n")
        f.write("# 이름\tpos1(x,y,z)\tpos2(x,y,z)\t권장 플래그\n")
        for (nm, x0, y0, z0, x1, y1, z1) in regions:
            fl = flags.get(nm, "pvp allow, 우선순위 5 (집 안 판정용)" if "house" in nm else "pvp allow")
            f.write(f"{nm}\t{x0 - ox},{y0 - oy},{z0 - oz}\t{x1 - ox},{y1 - oy},{z1 - oz}\t{fl}\n")
    print("regions:", out)


if __name__ == "__main__":
    assert sum(1 for r in regions if r[0].startswith("house_")) == 32, "개인집 32채"
    assert sum(1 for r in regions if r[0].endswith("_house")) == 12, "팀집 12채"
    out = sys.argv[1] if len(sys.argv) > 1 else "war_world.schem"
    write(out)
    write_regions(os.path.splitext(out)[0] + "_regions.txt")
    if len(sys.argv) > 2:
        import war_world_preview
        war_world_preview.make(sys.modules[__name__], sys.argv[2])
