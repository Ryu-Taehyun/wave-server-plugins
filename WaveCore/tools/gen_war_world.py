"""
집전 전용 월드 (400 x 400) 스케매틱 생성기
  python3 gen_war_world.py out.schem [미리보기폴더]
구역: 안전 스폰(북) · 중앙 핫플레이스 · 팀 집터 A~D(네 모서리) · 구덩이 전투장(서) · 희귀 파밍(동) · 폐허(남) · 지하 하수구
x = 동쪽, z = 남쪽, y = 위. 땅 표면 블록 y = G, 서는 높이 y = G + 1
"""
import math
import os
import random
import sys
import gzip
import struct

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from schem_util import tag, s_str, varint, _sign_text  # noqa: E402

W = L = 400
G = 16            # 땅 표면 블록 높이
H = 44
FL = 4            # 하수구 · 구덩이 바닥 블록 높이 (서는 높이 5)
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


BRICK = [("stone_bricks", 80), ("cracked_stone_bricks", 8), ("mossy_stone_bricks", 8), ("andesite", 4)]
OLD = [("cobblestone", 40), ("mossy_cobblestone", 25), ("stone_bricks", 15), ("cracked_stone_bricks", 12), ("mossy_stone_bricks", 8)]
ROAD = [("dirt_path", 62), ("gravel", 14), ("coarse_dirt", 16), ("packed_mud", 8)]
OPP = {"north": "south", "south": "north", "east": "west", "west": "east"}

# ================================================================ 지형 · 외벽
A[:G - 3] = bid("stone")
A[G - 3:G] = bid("dirt")
A[G] = bid("grass_block")

for (x0, z0, x1, z1) in ((0, 0, W - 1, 2), (0, L - 3, W - 1, L - 1), (0, 0, 2, L - 1), (W - 3, 0, W - 1, L - 1)):
    boxm(x0, G - 3, z0, x1, G + 9, z1, [("polished_blackstone_bricks", 7), ("cracked_polished_blackstone_bricks", 2), ("blackstone", 1)])
for i in range(0, W, 2):                 # 바깥 줄 성가퀴
    for (x, z) in ((i, 0), (i, L - 1), (0, i), (W - 1, i)):
        put(x, G + 10, z, "polished_blackstone")
used(0, 0, W - 1, 3, 0)
used(0, L - 4, W - 1, L - 1, 0)
used(0, 0, 3, L - 1, 0)
used(W - 4, 0, W - 1, L - 1, 0)


# ================================================================ 길
def road(x0, z0, x1, z1, w):
    bx0, bx1 = max(int(min(x0, x1) - w), 0), min(int(max(x0, x1) + w), W - 1)
    bz0, bz1 = max(int(min(z0, z1) - w), 0), min(int(max(z0, z1) + w), L - 1)
    X, Z = np.meshgrid(np.arange(bx0, bx1 + 1), np.arange(bz0, bz1 + 1))
    dx, dz = x1 - x0, z1 - z0
    t = np.clip(((X - x0) * dx + (Z - z0) * dz) / max(dx * dx + dz * dz, 1e-9), 0, 1)
    d = np.hypot(X - (x0 + t * dx), Z - (z0 + t * dz))
    m = d <= w / 2
    ids = np.array([bid(b) for b, _ in ROAD], np.uint16)
    p = np.array([v for _, v in ROAD], float)
    sub = A[G, bz0:bz1 + 1, bx0:bx1 + 1]
    sub[m] = NR.choice(ids, size=int(m.sum()), p=p / p.sum())
    edge = m & (d > w / 2 - 1) & (NR.random(m.shape) < 0.5)
    sub[edge] = bid("coarse_dirt")
    USED[bz0:bz1 + 1, bx0:bx1 + 1] |= d <= w / 2 + 1


road(200, 56, 200, 142, 11)        # 스폰 → 중앙
road(94, 145, 141, 155, 9)         # A → 중앙 (북서 모서리 옆 틈)
road(305, 145, 258, 155, 9)        # B → 중앙
road(94, 306, 141, 244, 9)         # C → 중앙
road(305, 306, 258, 244, 9)        # D → 중앙
road(94, 199, 142, 199, 9)         # 구덩이 ↔ 중앙
road(305, 199, 257, 199, 9)        # 파밍 ↔ 중앙
road(200, 257, 200, 310, 11)       # 중앙 → 폐허


# ================================================================ 안전 스폰 (북쪽 가운데)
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


SX0, SZ0, SX1, SZ1 = 120, 5, 280, 55
boxm(SX0, G, SZ0, SX1, G, SZ1, [("smooth_stone", 6), ("polished_andesite", 4)])
for x in range(SX0, SX1 + 1):
    for z in range(SZ0, SZ1 + 1):
        if x in (SX0, SX1) or z in (SZ0, SZ1):
            put(x, G, z, "cyan_terracotta")
        elif x in (SX0 + 1, SX1 - 1) or z in (SZ0 + 1, SZ1 - 1):
            put(x, G, z, "light_blue_terracotta")
        elif (x - 200) % 10 == 0 or (z - 30) % 10 == 0:
            put(x, G, z, "stone_bricks")
used(SX0, SZ0, SX1, SZ1, 2)
# 노란 점선 경계
per = [(x, SZ0 - 2) for x in range(SX0 - 2, SX1 + 3)] + [(SX1 + 2, z) for z in range(SZ0 - 1, SZ1 + 3)] + \
      [(x, SZ1 + 2) for x in range(SX1 + 1, SX0 - 3, -1)] + [(SX0 - 2, z) for z in range(SZ1 + 1, SZ0 - 2, -1)]
for i, (x, z) in enumerate(per):
    if (i // 3) % 2 == 0 and not (195 <= x <= 205 and z == SZ1 + 2):
        put(x, G, z, "yellow_concrete")
# 분수 (가운데)
for x in range(190, 211):
    for z in range(18, 39):
        r = math.hypot(x + 0.5 - 200, z + 0.5 - 28)
        if r <= 5:
            put(x, G - 1, z, "stone_bricks")
            put(x, G, z, "water")
        elif r <= 6.2:
            put(x, G, z, "quartz_bricks")
            put(x, G + 1, z, "quartz_slab")
box(199, G - 1, 27, 200, G + 3, 28, "quartz_pillar")
box(199, G + 4, 27, 200, G + 4, 28, "sea_lantern")
# 스폰 발판
box(197, G, 42, 203, G, 46, "chiseled_quartz_block")
box(199, G, 43, 201, G, 45, "gold_block")
labels.append((200, 30, "안전 스폰"))
# 수리소 (서)
pavilion(132, 14, 162, 36, "cyan_wool")
for i, x in enumerate(range(136, 160, 3)):
    put(x, G + 1, 24, "anvil[facing=north]" if i % 2 == 0 else "grindstone[face=floor,facing=north]")
    put(x, G + 1, 30, "smithing_table" if i % 2 == 0 else "crafting_table")
sign(147, G + 1, 38, ["수리소", "모루 · 숫돌", "장비 수리", ""], 0)
labels.append((147, 25, "수리소"))
# 상점 (동)
pavilion(238, 14, 268, 36, "yellow_wool", back_wall=False)
for i, (x, col) in enumerate(zip(range(241, 268, 7), ("red", "blue", "lime", "orange"))):
    for z0 in (17, 28):
        for xx in range(x, x + 5):
            for zz in range(z0, z0 + 5):
                put(xx, G + 4, zz, f"{col}_wool" if (xx - x) % 2 == 0 else "white_wool")
        for (xx, zz) in ((x, z0), (x + 4, z0), (x, z0 + 4), (x + 4, z0 + 4)):
            box(xx, G + 1, zz, xx, G + 3, zz, "spruce_fence")
        for xx in range(x + 1, x + 4):
            put(xx, G + 1, z0 + 4, "barrel[facing=up]")
        put(x + 2, G + 1, z0 + 1, "chest[facing=south]")
sign(253, G + 1, 38, ["상점", "구매 · 판매", "", ""], 0)
labels.append((253, 25, "상점"))
# 입장 문
for x0 in (192, 206):
    boxm(x0, G + 1, 51, x0 + 2, G + 9, 54, BRICK)
    box(x0, G + 10, 51, x0 + 2, G + 10, 54, "chiseled_stone_bricks")
    put(x0 + 1, G + 11, 52, "lantern")
boxm(195, G + 7, 51, 205, G + 9, 54, BRICK)
box(195, G + 7, 51, 205, G + 7, 51, "cyan_wool")
box(195, G + 7, 54, 205, G + 7, 54, "cyan_wool")
sign(193, G + 1, 58, ["입장", "↓ 집전 구역", "PVP 시작", ""], 0, "dark_red")
labels.append((200, 52, "입장"))
regions.append(("safe_spawn", SX0 - 2, 0, SZ0 - 2, SX1 + 2, H - 1, SZ1 + 2))
sign(200, G + 1, 40, ["안전 스폰", "PVP 금지", "수리 · 상점 · 입장", ""], 0, "dark_aqua")


# ================================================================ 중앙 핫플레이스 (120 x 120)
CX0, CZ0, CX1, CZ1 = 140, 140, 259, 259
MID = 199.5 + 0.5      # 가운데 = 200,200 블록 경계
boxm(CX0, G, CZ0, CX1, G, CZ1, BRICK)
clear(CX0, G + 1, CZ0, CX1, G + 12, CZ1)
used(CX0, CZ0, CX1, CZ1, 2)
for x in range(CX0, CX1 + 1):
    for z in range(CZ0, CZ1 + 1):
        rx, rz = x + 0.5 - MID, z + 0.5 - MID
        r = math.hypot(rx, rz)
        edge = min(x - CX0, CX1 - x, z - CZ0, CZ1 - z)
        if edge <= 1:
            put(x, G, z, "polished_andesite")
        if r > 33 and edge > 1 and (abs(rx) < 1 or abs(rz) < 1 or abs(abs(rx) - abs(rz)) < 0.8):
            put(x, G, z, "yellow_terracotta")
        if r <= 32:
            if r > 30.8:
                put(x, G, z, "chiseled_stone_bricks")
            elif 9 <= r <= 10.6:
                put(x, G, z, "gold_block")
            elif r <= 7:
                put(x, G, z, "mud_bricks" if r < 6 else "packed_mud")
            elif x % 8 == 0 or z % 8 == 0:
                put(x, G, z, "light_gray_concrete")
            else:
                put(x, G, z, "polished_andesite")
# 낮은 외곽 담 (가운데 · 모서리 옆 열림)
for i in range(CX0, CX1 + 1):
    j = i - CX0
    gap = 54 <= j <= 65 or 10 <= j <= 20 or 99 <= j <= 109 or j < 10 or j > 109
    if not gap:
        for (x, z) in ((i, CZ0), (i, CZ1), (CX0, i), (CX1, i)):
            put(x, G + 1, z, "stone_brick_wall")


def tower(x0, z0, doors):
    """10x10 망루. doors: 문 낼 면 ('east','south',...)"""
    x1, z1 = x0 + 9, z0 + 9
    boxm(x0, G + 1, z0, x1, G + 16, z1, BRICK)
    clear(x0 + 1, G + 1, z0 + 1, x1 - 1, G + 15, z1 - 1)
    for (x, z) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
        box(x, G + 1, z, x, G + 17, z, "polished_andesite")
    box(x0 + 1, G + 8, z0 + 1, x1 - 1, G + 8, z1 - 1, "spruce_planks")
    for i in range(0, 10):
        for (x, z) in ((x0 + i, z0), (x0 + i, z1), (x0, z0 + i), (x1, z0 + i)):
            if i % 2 == 0:
                put(x, G + 17, z, "stone_bricks")
    for y in (G + 5, G + 11):                    # 화살 구멍
        for i in (3, 6):
            for (x, z) in ((x0 + i, z0), (x0 + i, z1), (x0, z0 + i), (x1, z0 + i)):
                box(x, y, z, x, y + 1, z, "air")
    lx, lz = x0 + 1, z0 + 5                     # 사다리 (서쪽 벽 안쪽)
    if "west" in doors:
        lx = x1 - 1
    face = "east" if lx == x0 + 1 else "west"
    for y in range(G + 1, G + 17):
        put(lx, y, lz, f"ladder[facing={face}]")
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


tower(CX0, CZ0, ("east", "south"))
tower(CX1 - 9, CZ0, ("west", "south"))
tower(CX0, CZ1 - 9, ("east", "north"))
tower(CX1 - 9, CZ1 - 9, ("west", "north"))
# 물웅덩이 8개 (북쪽 2개를 네 방향으로 돌림)
for (px0, pz0, px1, pz1) in ((164, 153, 177, 159), (222, 153, 235, 159)):
    for k in range(4):
        pts = [(px0, pz0), (px1, pz1)]
        for _ in range(k):
            pts = [(399 - z, x) for (x, z) in pts]
        (ax, az), (bx, bz) = pts
        x0, x1, z0, z1 = min(ax, bx), max(ax, bx), min(az, bz), max(az, bz)
        box(x0 - 1, G, z0 - 1, x1 + 1, G, z1 + 1, "smooth_stone")
        box(x0, G - 2, z0, x1, G - 2, z1, "stone_bricks")
        box(x0, G - 1, z0, x1, G, z1, "water")
# 기둥 8개 (r=44)
for k in range(8):
    a = math.radians(22.5 + 45 * k)
    px, pz = int(round(MID + 44 * math.cos(a))), int(round(MID + 44 * math.sin(a)))
    boxm(px - 1, G + 1, pz - 1, px + 1, G + 6, pz + 1, BRICK)
    box(px - 1, G + 7, pz - 1, px + 1, G + 7, pz + 1, "chiseled_stone_bricks")
    put(px, G + 8, pz, "lantern")
# 깃대
box(200, G + 1, 200, 200, G + 11, 200, "dark_oak_fence")
box(201, G + 9, 200, 203, G + 11, 200, "white_wool")
put(200, G + 12, 200, "lantern")
labels.append((200, 214, "대규모 집전 광장"))
labels.append((200, 150, "중앙 핫플레이스"))


# ================================================================ 팀 집터 (중세 집 4채씩)
def house(wool, bed, carpet, banner):
    """가로 21 x 세로 15 집. 앞(문)은 lz=14 (남쪽). 반환: {(lx,ly,lz): 블록}"""
    B = {}

    def p(x, y, z, s):
        B[(x, y, z)] = s

    def bx(x0, y0, z0, x1, y1, z1, s):
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    p(x, y, z, s() if callable(s) else s)

    bx(0, 0, 0, 20, 0, 14, "cobblestone")
    bx(1, 0, 1, 19, 0, 13, "spruce_planks")
    bx(1, 1, 1, 19, 18, 13, "air")
    for x in range(21):
        for z in range(15):
            if x in (0, 20) or z in (0, 14):
                for y in range(1, 6):
                    p(x, y, z, pick(BRICK))
                for y in range(7, 11):
                    p(x, y, z, "white_terracotta")
                p(x, 6, z, "stripped_dark_oak_log[axis=x]" if z in (0, 14) else "stripped_dark_oak_log[axis=z]")
                if z in (0, 14):
                    p(x, 11, z, "stripped_dark_oak_log[axis=x]")
    for x in (0, 5, 10, 15, 20):
        for z in (0, 14):
            for y in range(1, 11):
                if x in (0, 20) or y >= 7:
                    p(x, y, z, "dark_oak_log")
    for z in (7,):
        for x in (0, 20):
            for y in range(7, 11):
                p(x, y, z, "dark_oak_log")
    bx(1, 6, 1, 19, 6, 13, "dark_oak_planks")
    # 지붕 (용마루가 동서 방향)
    for k in range(8):
        y = 11 + k
        for x in range(-1, 22):
            p(x, y, -1 + k, "deepslate_tile_stairs[facing=south,half=bottom]")
            p(x, y, 15 - k, "deepslate_tile_stairs[facing=north,half=bottom]")
        if True:
            for z in range(max(k, 1), min(15 - k, 14)):
                p(0, y, z, "white_terracotta")
                p(20, y, z, "white_terracotta")
    for x in range(-1, 22):
        p(x, 18, 7, "deepslate_tiles")
        p(x, 19, 7, "deepslate_tile_slab[type=bottom]")
    p(0, 13, 7, "iron_bars")
    p(20, 13, 7, "iron_bars")
    # 문: 앞 철문(안쪽 버튼만) · 뒤 가문비 문
    p(10, 1, 14, "iron_door[facing=north,half=lower,hinge=left]")
    p(10, 2, 14, "iron_door[facing=north,half=upper,hinge=left]")
    p(11, 2, 13, "stone_button[face=wall,facing=north]")
    p(10, 3, 14, "chiseled_stone_bricks")
    p(10, 1, 0, "spruce_door[facing=south,half=lower,hinge=left]")
    p(10, 2, 0, "spruce_door[facing=south,half=upper,hinge=left]")
    # 창 (쇠창살 틈)
    for x in (3, 4, 16, 17):
        for z in (0, 14):
            bx(x, 2, z, x, 3, z, "iron_bars")
    for x in (3, 7, 13, 17):
        for z in (0, 14):
            bx(x, 8, z, x, 9, z, "iron_bars")
    for z in (4, 10):
        for x in (0, 20):
            bx(x, 2, z, x, 3, z, "iron_bars")
            p(x, 8, z, "iron_bars")
    # 1층: 보급 상자 · 통 · 작업대
    for x in (3, 4, 5, 6):
        p(x, 1, 1, "chest[facing=south]")
    for x in (12, 13, 14):
        p(x, 1, 1, "barrel[facing=up]")
    p(19, 1, 12, "crafting_table")
    p(19, 1, 11, "furnace[facing=west]")
    p(19, 1, 10, "anvil[facing=north]")
    p(5, 5, 7, "lantern[hanging=true]")
    p(15, 5, 7, "lantern[hanging=true]")
    # 1칸 계단 (서쪽 벽 따라 북쪽으로 오름)
    for k in range(5):
        p(1, 1 + k, 12 - k, "stone_brick_stairs[facing=north,half=bottom]")
        for kk in range(k):
            p(1, 1 + kk, 12 - k, "stone_bricks")
    for z in range(8, 13):
        p(1, 6, z, "air")
        p(2, 7, z, "spruce_fence")
    # 2층: 침대 · 상자 · 카펫
    for z in (4, 6, 10, 12):
        p(16, 7, z, f"{bed}[facing=east,part=foot]")
        p(17, 7, z, f"{bed}[facing=east,part=head]")
    for x in (4, 5):
        p(x, 7, 1, "chest[facing=south]")
    p(6, 7, 1, "barrel[facing=up]")
    bx(6, 7, 5, 13, 7, 9, carpet)
    p(3, 7, 13, "lantern")
    p(18, 7, 7, "lantern")
    # 굴뚝
    bx(17, 1, 1, 18, 20, 2, "cobblestone")
    p(17, 21, 1, "campfire[lit=true]")
    # 팀 깃발 (용마루 서쪽 끝) · 문 옆 현수막
    for y in range(20, 24):
        p(1, y, 7, "dark_oak_fence")
    bx(2, 22, 7, 4, 23, 7, wool)
    p(7, 4, 15, f"{banner}[facing=south]")
    p(13, 4, 15, f"{banner}[facing=south]")
    return B


TEAMS = [
    ("A", 8, 63, 95, 146, "red"),
    ("B", 304, 63, 391, 146, "blue"),
    ("C", 8, 305, 95, 388, "lime"),
    ("D", 304, 305, 391, 388, "yellow"),
]


def place_house(B, ox, oz, flip):
    for (x, y, z), s in B.items():
        if flip:
            z = 14 - z
            for k, v in OPP.items():
                if f"facing={k}" in s and k in ("north", "south"):
                    s = s.replace(f"facing={k}", f"facing={v}")
                    break
        put(ox + x, G + y, oz + z, s)


for (name, x0, z0, x1, z1, col) in TEAMS:
    used(x0, z0, x1, z1, 2)
    mx, mz = (x0 + x1) // 2, (z0 + z1) // 2
    boxm(x0, G, mz - 2, x1, G, mz + 2, [("cobblestone", 6), ("mossy_cobblestone", 2), ("gravel", 2)])
    boxm(mx - 2, G, z0, mx + 2, G, z1, [("cobblestone", 6), ("mossy_cobblestone", 2), ("gravel", 2)])
    # 울타리 + 팀색 경계
    toward_x = x1 if x0 < 200 else x0          # 중앙 쪽 모서리
    toward_z = z1 if z0 < 200 else z0
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x not in (x0, x1) and z not in (z0, z1):
                continue
            if abs(x - mx) <= 3 or abs(z - mz) <= 3:
                continue
            if abs(x - toward_x) <= 7 and abs(z - toward_z) <= 7:
                continue
            put(x, G, z, f"{col}_concrete")
            put(x, G + 1, z, "spruce_fence[east=true,west=true]" if z in (z0, z1) else "spruce_fence[north=true,south=true]")
    for (x, z) in ((mx - 4, z0), (mx + 4, z0), (mx - 4, z1), (mx + 4, z1), (x0, mz - 4), (x0, mz + 4), (x1, mz - 4), (x1, mz + 4)):
        box(x, G + 1, z, x, G + 3, z, f"{col}_concrete")
        put(x, G + 4, z, "lantern")
    # 가운데 깃대 + 표지판
    box(mx, G + 1, mz, mx, G + 9, mz, "dark_oak_fence")
    box(mx + 1, G + 7, mz, mx + 3, G + 9, mz, f"{col}_wool")
    sign(mx - 3, G + 1, mz - 3, [f"{name}팀 집터", "집 안 / 밖", "PVP 따로 판정", ""], 8)
    labels.append((mx, mz - 8, f"{name} 집터"))
    # 집 4채
    w, h = x1 - x0, z1 - z0
    n = 1
    for top in (True, False):
        for cxq in (x0 + w // 4, x0 + 3 * w // 4):
            czq = z0 + h // 4 if top else z0 + 3 * h // 4
            hx, hz = cxq - 10, czq - 7
            B = house(f"{col}_wool", f"{col}_bed", f"{col}_carpet", f"{col}_wall_banner")
            box(hx - 1, G + 1, hz - 1, hx + 21, G + 24, hz + 15, "air")
            place_house(B, hx, hz, flip=not top)
            # 문 앞 길
            dz = range(hz + 15, mz - 2) if top else range(mz + 3, hz)
            for z in dz:
                for x in (hx + 9, hx + 10, hx + 11):
                    put(x, G, z, "cobblestone" if R.random() < 0.7 else "gravel")
            sign(hx + 12, G + 1, hz + 15 if top else hz - 1, [f"{name}-{n}", f"{name}팀 집", "", ""], 0 if top else 8)
            regions.append((f"house_{name.lower()}{n}", hx + 1, G + 1, hz + 1, hx + 19, G + 18, hz + 13))
            n += 1
    regions.append((f"team_{name.lower()}", x0, 0, z0, x1, H - 1, z1))


# ================================================================ 희귀 파밍 (동)
FX, FZ = 350, 199
used(306, 166, 394, 232, 1)
boxm(306, G, 166, 394, G, 232, [("grass_block", 6), ("moss_block", 2), ("coarse_dirt", 2)])
for x in range(FX - 27, FX + 28):
    for z in range(FZ - 27, FZ + 28):
        r = math.hypot(x + 0.5 - FX - 0.5, z + 0.5 - FZ - 0.5)
        if r <= 26:
            put(x, G + 1, z, "polished_blackstone_bricks" if r > 25 else "polished_blackstone")
        if r <= 22:
            put(x, G + 2, z, "purpur_block" if 17 <= r <= 19 else ("polished_blackstone_bricks" if (x + z) % 3 else "polished_blackstone"))
            if r <= 13 and (x - FX) % 4 == 0 and (z - FZ) % 4 == 0:
                put(x, G + 2, z, "amethyst_block")
for k in range(8):
    a = math.radians(45 * k)
    px, pz = int(round(FX + 18 * math.cos(a))), int(round(FZ + 18 * math.sin(a)))
    box(px - 1, G + 3, pz - 1, px + 1, G + 11, pz + 1, "purpur_pillar")
    box(px - 1, G + 12, pz - 1, px + 1, G + 12, pz + 1, "crying_obsidian")
    put(px, G + 13, pz, "end_rod")
# 제단
box(FX - 3, G + 3, FZ - 3, FX + 3, G + 3, FZ + 3, "polished_blackstone")
box(FX - 2, G + 4, FZ - 2, FX + 2, G + 4, FZ + 2, "chiseled_polished_blackstone")
put(FX, G + 5, FZ, "lodestone")
for (dx, dz) in ((-2, -2), (2, -2), (-2, 2), (2, 2)):
    put(FX + dx, G + 5, FZ + dz, "respawn_anchor")
for (dx, dz, f) in ((0, -2, "north"), (0, 2, "south"), (-2, 0, "west"), (2, 0, "east")):
    put(FX + dx, G + 5, FZ + dz, f"chest[facing={f}]")
# 피라미드 지붕 정자
for (dx, dz) in ((-6, -6), (6, -6), (-6, 6), (6, 6)):
    box(FX + dx, G + 3, FZ + dz, FX + dx, G + 10, FZ + dz, "purpur_pillar")
for k in range(8):
    hs = 7 - k
    for x in range(FX - hs, FX + hs + 1):
        for z in range(FZ - hs, FZ + hs + 1):
            if max(abs(x - FX), abs(z - FZ)) == hs:
                put(x, G + 11 + k, z, "purpur_block" if k % 2 == 0 else "purple_stained_glass")
put(FX, G + 19, FZ, "amethyst_cluster")
put(FX, G + 10, FZ, "end_rod")
for _ in range(60):                    # 주변 자수정 · 우는 흑요석
    x, z = R.randint(308, 392), R.randint(168, 230)
    if math.hypot(x - FX, z - FZ) > 28:
        put(x, G, z, R.choice(["crying_obsidian", "amethyst_block", "purpur_block"]))
        if R.random() < 0.4:
            put(x, G + 1, z, "amethyst_cluster")
sign(FX, G + 3, FZ - 8, ["희귀 자원 생성소", "일정 시간마다", "희귀 아이템 생성", ""], 8, "dark_purple")
labels.append((FX, FZ - 30, "희귀 파밍"))
regions.append(("rare_farm", 306, 0, 166, 394, H - 1, 232))


# ================================================================ 폐허 · 소규모 전투 (남쪽 가운데)
RX0, RZ0, RX1, RZ1 = 138, 308, 262, 358
used(RX0, RZ0, RX1, RZ1, 1)
boxm(RX0, G, RZ0, RX1, G, RZ1, [("grass_block", 4), ("coarse_dirt", 3), ("gravel", 2), ("cobblestone", 1)])
KEEP = (194, 308, 210, 336)            # 가운데 골목 · 하수구 계단 자리
taken = [KEEP]


def overlaps(a, b, gap):
    return not (a[2] + gap < b[0] or b[2] + gap < a[0] or a[3] + gap < b[1] or b[3] + gap < a[1])


def ruin_building(x0, z0, x1, z1):
    base = R.randint(4, 8)
    door_sides = R.sample(["n", "s", "w", "e"], 2)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            wall = x in (x0, x1) or z in (z0, z1)
            if not wall:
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
            h = max(0, base - int(abs(math.sin(x * 0.7 + z * 1.3)) * 4) - R.randint(0, 3))
            if R.random() < 0.1:
                h = 0
            for y in range(1, h + 1):
                window = y in (3, 4) and (pos - mid) % 3 == 0 and abs(pos - mid) > 1
                if not window:
                    put(x, G + y, z, pick(OLD))
            if h >= 2 and R.random() < 0.3:
                put(x, G + h + 1, z, "cobblestone_slab")
    if R.random() < 0.4:                    # 무너진 2층 바닥 조각
        fx = R.randint(x0 + 1, max(x0 + 1, x1 - 4))
        fz = R.randint(z0 + 1, max(z0 + 1, z1 - 4))
        box(fx, G + 4, fz, min(fx + 3, x1 - 1), G + 4, min(fz + 2, z1 - 1), "spruce_slab[type=top]")


tries = 0
while tries < 400:
    tries += 1
    w, d = R.randint(7, 13), R.randint(7, 12)
    x, z = R.randint(RX0 + 2, RX1 - 2 - w), R.randint(RZ0 + 2, RZ1 - 2 - d)
    rect = (x, z, x + w, z + d)
    if any(overlaps(rect, t, 3) for t in taken):
        continue
    taken.append(rect)
    ruin_building(*rect)
# 무너진 탑
TX, TZ = 238, 342
for x in range(TX - 4, TX + 5):
    for z in range(TZ - 4, TZ + 5):
        r = math.hypot(x - TX, z - TZ)
        if 3 <= r <= 4.4:
            h = int(14 - 10 * (0.5 + 0.5 * math.sin(math.atan2(z - TZ, x - TX) * 1.5)))
            for y in range(1, h + 1):
                put(x, G + y, z, pick(OLD))
        elif r < 3:
            clear(x, G + 1, z, x, G + 14, z)
clear(TX - 1, G + 1, TZ + 3, TX + 1, G + 3, TZ + 5)
# 낮은 담 · 잔해
for _ in range(26):
    x, z = R.randint(RX0 + 2, RX1 - 2), R.randint(RZ0 + 2, RZ1 - 2)
    dx, dz = R.choice(((1, 0), (0, 1)))
    for i in range(R.randint(4, 10)):
        xx, zz = x + dx * i, z + dz * i
        if not (RX0 <= xx <= RX1 and RZ0 <= zz <= RZ1) or overlaps((xx, zz, xx, zz), KEEP, 0):
            break
        if get(xx, G + 1, zz) == "air" and R.random() < 0.85:
            put(xx, G + 1, zz, R.choice(["cobblestone_wall", "mossy_cobblestone_wall", "cobblestone", "mossy_cobblestone"]))
            if R.random() < 0.3:
                put(xx, G + 2, zz, "mossy_cobblestone_wall")
for _ in range(120):
    x, z = R.randint(RX0, RX1), R.randint(RZ0, RZ1)
    if get(x, G + 1, z) == "air" and not overlaps((x, z, x, z), KEEP, 0):
        put(x, G + 1, z, R.choice(["cobblestone", "mossy_cobblestone", "gravel", "cobblestone_slab", "stone_button[face=floor,facing=north]"]))
labels.append((175, 333, "폐허 · 소규모 전투"))
regions.append(("ruins", RX0, 0, RZ0, RX1, H - 1, RZ1))


# ================================================================ 지하 하수구
# (축, 고정값, 시작, 끝, 시작 막음, 끝 막음)
SEWER = [
    ("z", 45, 233, 376, False, True),     # S1 구덩이 → C 아래
    ("x", 376, 45, 345, True, True),      # S2 남쪽 본선
    ("z", 345, 238, 376, False, True),    # S3 D 아래 → 파밍
    ("z", 200, 246, 376, False, True),    # S4 중앙 → 폐허 → 본선
]


def seg_cells(seg, ext0, ext1):
    ax, c, a0, a1, _, _ = seg
    for t in range(a0 - ext0, a1 + ext1 + 1):
        for o in range(-5, 6):
            yield ((c + o, t) if ax == "z" else (t, c + o)), o, t


def near_other(seg, x, z, dist=7):
    for s in SEWER:
        if s is seg:
            continue
        ax, c, a0, a1, _, _ = s
        along, cross = (z, x) if ax == "z" else (x, z)
        if a0 - dist <= along <= a1 + dist and abs(cross - c) <= dist:
            return True
    return False


for s in SEWER:                         # 1) 껍데기
    for (x, z), o, t in seg_cells(s, 5 if s[4] else 0, 5 if s[5] else 0):
        for y in range(FL - 1, FL + 7):
            put(x, y, z, pick(BRICK))
for s in SEWER:                         # 2) 안쪽 비우기 + 바닥
    for (x, z), o, t in seg_cells(s, 0, 0):
        if abs(o) <= 4:
            put(x, FL, z, pick(BRICK))
            clear(x, FL + 1, z, x, FL + 5, z)
for s in SEWER:                         # 3) 물길 · 기둥 · 등불
    ax, c, a0, a1, _, _ = s
    for (x, z), o, t in seg_cells(s, 0, 0):
        start_gap = 3 if a0 in (238, 246) else 0     # 계단 입구 앞은 물길 비움
        if o == 0 and t >= a0 + start_gap:
            put(x, FL, z, "water")
            put(x, FL - 1, z, "stone_bricks")
        if near_other(s, x, z) or t < a0 + 4 or t > a1 - 4:
            continue
        if abs(o) == 4:
            put(x, FL + 5, z, "stone_bricks")
            if (t - a0) % 12 == 0:
                box(x, FL + 1, z, x, FL + 4, z, "chiseled_stone_bricks")
            elif R.random() < 0.03:
                put(x, FL + 4, z, "cobweb")
        if o == 0 and (t - a0) % 8 == 4:
            put(x, FL + 5, z, "lantern[hanging=true]")
        if abs(o) == 5 and (t - a0) % 16 == 8 and R.random() < 0.6:
            box(x, FL + 2, z, x, FL + 3, z, "iron_bars")
regions.append(("sewer", 35, 0, 228, 355, FL + 6, 381))


def trench(cross, t0, d, axis):
    """지상 → 하수구 계단 (11칸). cross: 가로 칸들, t0: 첫 계단 위치, d: 내려가는 방향 (+1/-1), axis: 진행 축"""
    face = {("z", 1): "north", ("z", -1): "south", ("x", 1): "west", ("x", -1): "east"}[(axis, d)]

    def at(c, t):
        return (c, t) if axis == "z" else (t, c)

    n = 11
    for k in range(n):
        t = t0 + d * k
        yk = G - 1 - k
        for c in cross:
            x, z = at(c, t)
            for y in range(FL, yk):
                put(x, y, z, "stone_bricks")
            put(x, yk, z, f"stone_brick_stairs[facing={face}]")
            clear(x, yk + 1, z, x, G + 4, z)
        for c in (cross[0] - 1, cross[-1] + 1):
            x, z = at(c, t)
            for y in range(yk - 1, G + 1):
                if get(x, y, z) != "air":
                    put(x, y, z, "stone_bricks")
            put(x, G + 1, z, "stone_brick_wall")
    tend = t0 + d * n
    for c in range(cross[0] - 1, cross[-1] + 2):
        x, z = at(c, tend)
        for y in range(FL + 1, G + 1):
            if get(x, y, z) != "air":
                put(x, y, z, "stone_bricks")
        put(x, G + 1, z, "stone_brick_wall")
    lo, hi = sorted((t0, tend))
    if axis == "z":
        used(cross[0] - 1, lo, cross[-1] + 1, hi, 1)
    else:
        used(lo, cross[0] - 1, hi, cross[-1] + 1, 1)


ENTRANCES = [
    ("중앙", list(range(198, 203)), 235, 1, (196, 233)),
    ("파밍", list(range(343, 348)), 227, 1, (341, 225)),
    ("폐허", list(range(202, 205)), 318, 1, (206, 316)),
    ("C 집터", list(range(47, 50)), 290, 1, (51, 288)),
    ("D 집터", list(range(347, 350)), 290, 1, (351, 288)),
]
for (nm, cross, t0, d, (sx, sz)) in ENTRANCES:
    trench(cross, t0, d, "z")
    sign(sx, G + 1, sz, ["지하 하수구", f"{nm} 입구", "추격 · 도주로", ""], 0, "dark_gray")
# 중앙·파밍 입구는 계단 끝이 굴 입구 (계단 마지막 칸 다음 칸 막힘 풀기)
for (cross, tend) in ((range(198, 203), 246), (range(343, 348), 238)):
    for c in cross:
        clear(c, FL + 1, tend, c, FL + 5, tend)
        put(c, FL, tend, "stone_bricks")


# ================================================================ 구덩이 전투장 (서) 8~12칸 아래
PX0, PZ0, PX1, PZ1 = 6, 166, 94, 232
used(PX0, PZ0, PX1, PZ1, 2)


def pit_depth(x, z):
    d = min(x - PX0, PX1 - x, z - PZ0, PZ1 - z)
    dep = min(12, (d // 4 + 1) * 2)
    # 진입 경사로 (폭 3) : 2칸마다 1칸씩 내려감
    if 59 <= x <= 61 and (z - PZ0 < 24 or PZ1 - z < 24):
        dd = z - PZ0 if z - PZ0 < 24 else PZ1 - z
        return min(12, (dd + 1) // 2), "ns" if z - PZ0 < 24 else "sn", dd
    if 198 <= z <= 200 and (x - PX0 < 24 or PX1 - x < 24):
        dd = x - PX0 if x - PX0 < 24 else PX1 - x
        return min(12, (dd + 1) // 2), "we" if x - PX0 < 24 else "ew", dd
    return dep, None, d


STAIR_FACE = {"ns": "north", "sn": "south", "we": "west", "ew": "east"}
for x in range(PX0 - 1, PX1 + 2):         # 가장자리 테두리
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
            put(x, top, z, f"stone_brick_stairs[facing={STAIR_FACE[ramp]}]")
        elif dep == 12:
            put(x, top, z, pick([("stone_bricks", 5), ("cobblestone", 2), ("gravel", 1), ("coarse_dirt", 2)]))
        else:
            put(x, top, z, pick([("mossy_stone_bricks", 3), ("stone_bricks", 4), ("mossy_cobblestone", 2), ("moss_block", 1)]))
# 하수구 출구까지 파인 길 (S1, x 40~50)
for z in range(PZ0, PZ1 + 1):
    for x in range(40, 51):
        dep, _, _ = pit_depth(x, z)
        if dep < 12:
            if x in (40, 50):
                for y in range(FL, G - dep + 1):
                    put(x, y, z, pick(BRICK))
            else:
                put(x, FL, z, "water" if x == 45 else pick(BRICK))
                put(x, FL - 1, z, "stone_bricks")
                clear(x, FL + 1, z, x, G + 6, z)
# 바닥 엄폐물 · 비계 · 등불
for _ in range(36):
    x, z = R.randint(28, 72), R.randint(188, 210)
    if 40 <= x <= 50:
        continue
    h = R.randint(1, 2)
    boxm(x, FL + 1, z, x + R.randint(0, 2), FL + h, z + R.randint(0, 1), OLD)
for (x, z) in ((30, 190), (70, 190), (30, 208), (70, 208)):
    box(x, FL + 1, z, x, FL + 7, z, "scaffolding[distance=0,bottom=false]")
for x in range(PX0 + 2, PX1, 8):
    for z in range(PZ0 + 2, PZ1, 8):
        dep, ramp, d = pit_depth(x, z)
        if ramp is None and d % 4 == 3 and get(x, G - dep + 1, z) == "air":
            put(x, G - dep + 1, z, "lantern")
labels.append((50, 175, "구덩이 전투장"))
regions.append(("pit_arena", PX0, 0, PZ0, PX1, H - 1, PZ1))


# ================================================================ 나무 · 풀
free = ~USED & (A[G] == bid("grass_block")) & (A[G + 1] == 0)
cand = np.argwhere(free)
NR.shuffle(cand)
trees = []
for (z, x) in cand[:6000]:
    if len(trees) > 260:
        break
    if any(abs(x - tx) < 7 and abs(z - tz) < 7 for tx, tz in trees):
        continue
    if not free[max(z - 3, 0):z + 4, max(x - 3, 0):x + 4].all():
        continue
    trees.append((x, z))
    birch = R.random() < 0.3
    log, leaf = ("birch_log", "birch_leaves") if birch else ("oak_log", "oak_leaves")
    th = R.randint(4, 6)
    for dy in range(th - 2, th + 2):
        rr = 2 if dy < th + 1 else 1
        for dx in range(-rr, rr + 1):
            for dz in range(-rr, rr + 1):
                if abs(dx) == rr and abs(dz) == rr and R.random() < 0.6:
                    continue
                put(x + dx, G + 1 + dy, z + dz, f"{leaf}[persistent=true]")
    box(x, G + 1, z, x, G + th, z, log)
    put(x, G + th + 2, z, f"{leaf}[persistent=true]")
free = ~USED & (A[G] == bid("grass_block")) & (A[G + 1] == 0)
fl = free & (NR.random(free.shape) < 0.08)
A[G + 1][fl] = bid("short_grass")
fl2 = free & (NR.random(free.shape) < 0.006)
for (z, x) in np.argwhere(fl2):
    put(x, G + 1, z, R.choice(["poppy", "dandelion", "cornflower", "azure_bluet", "oxeye_daisy"]))

ORIGIN = (200, G + 1, 200)     # //paste 기준: 중앙 광장 한가운데 땅 위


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
    with open(out, "w") as f:
        f.write("# 집전 월드 WorldGuard 구역 (붙여넣은 기준점 = 중앙 광장 한가운데 땅 위, 상대 좌표)\n")
        f.write("# 기준점에 서서 //paste 후: //pos1 ~dx,~dy,~dz 대신 아래 값에 기준점 좌표를 더해 //pos1, //pos2 지정\n")
        f.write("# 이름\tpos1(x,y,z)\tpos2(x,y,z)\t권장 플래그\n")
        flags = {"safe_spawn": "pvp deny, build deny", "sewer": "pvp allow", "pit_arena": "pvp allow",
                 "rare_farm": "pvp allow", "ruins": "pvp allow"}
        for (nm, x0, y0, z0, x1, y1, z1) in regions:
            fl = flags.get(nm, "pvp allow (집 안: 우선순위 높게 따로 설정)" if nm.startswith("house") else "pvp allow")
            f.write(f"{nm}\t{x0 - ox},{y0 - oy},{z0 - oz}\t{x1 - ox},{y1 - oy},{z1 - oz}\t{fl}\n")
    print("regions:", out)


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "war_world.schem"
    write(out)
    write_regions(os.path.splitext(out)[0] + "_regions.txt")
    if len(sys.argv) > 2:
        import war_world_preview
        war_world_preview.make(sys.modules[__name__], sys.argv[2])
