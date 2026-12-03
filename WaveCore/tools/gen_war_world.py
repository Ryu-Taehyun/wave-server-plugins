"""
집전 전용 월드 (500 x 600) 스케매틱 생성기
  python3 gen_war_world.py out.schem [미리보기폴더]
구역: 안전 스폰(북) · 팀집 12개(위아래 6개씩) · 개인집 A~D(8채씩, Y -6) · 북부 평야 · 중앙 핫플레이스
      · 서부/동부 폐허 · 남부 숲 · 구덩이 집전장(Y -12)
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

W, L = 500, 600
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


BRICK = [("stone_bricks", 80), ("cracked_stone_bricks", 8), ("mossy_stone_bricks", 8), ("andesite", 4)]
OLD = [("cobblestone", 40), ("mossy_cobblestone", 25), ("stone_bricks", 15), ("cracked_stone_bricks", 12), ("mossy_stone_bricks", 8)]
ROAD = [("dirt_path", 62), ("gravel", 14), ("coarse_dirt", 16), ("packed_mud", 8)]
OPP = {"north": "south", "south": "north"}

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


MX = W // 2                        # 250: 가운데 세로 길
LX, RX = 145, 354                  # 양옆 세로 길
road(MX, 60, MX, 86, 11)           # 스폰 → 북부 평야
road(MX, 204, MX, 222, 11)         # 평야 → 중앙
road(MX, 367, MX, 392, 11)         # 중앙 → 남부 숲
road(MX, 496, MX, 522, 11)         # 숲 → 구덩이
road(LX, 74, LX, 520, 13)          # 서쪽 세로 길
road(RX, 74, RX, 520, 13)          # 동쪽 세로 길
road(124, 296, 177, 296, 11)       # 서부 폐허 ↔ 중앙
road(322, 296, 377, 296, 11)       # 중앙 ↔ 동부 폐허
for z in (181, 415):               # 개인집 구역 경사로 ↔ 세로 길
    road(126, z, LX, z, 5)
    road(RX, z, 375, z, 5)


# ================================================================ 공용: 정자 · 망루 · 중세 집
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


def house(w, d, col, beds, chests):
    """w x d (d 홀수) 2층 중세 집. 앞(철문)은 lz=d-1 (남쪽). 반환: {(lx,ly,lz): 블록}"""
    B = {}

    def p(x, y, z, s):
        B[(x, y, z)] = s

    def bx(x0, y0, z0, x1, y1, z1, s):
        for x in range(x0, x1 + 1):
            for y in range(y0, y1 + 1):
                for z in range(z0, z1 + 1):
                    p(x, y, z, s)

    K = (d - 1) // 2
    m = w // 2
    bx(0, 0, 0, w - 1, 0, d - 1, "cobblestone")
    bx(1, 0, 1, w - 2, 0, d - 2, "spruce_planks")
    bx(1, 1, 1, w - 2, 12 + K, d - 2, "air")
    for x in range(w):
        for z in range(d):
            if x in (0, w - 1) or z in (0, d - 1):
                for y in range(1, 6):
                    p(x, y, z, pick(BRICK))
                for y in range(7, 11):
                    p(x, y, z, "white_terracotta")
                p(x, 6, z, "stripped_dark_oak_log[axis=x]" if z in (0, d - 1) else "stripped_dark_oak_log[axis=z]")
                if z in (0, d - 1):
                    p(x, 11, z, "stripped_dark_oak_log[axis=x]")
    for x in sorted(set(range(0, w, 5)) | {w - 1}):
        for z in (0, d - 1):
            for y in range(1, 11):
                if x in (0, w - 1) or y >= 7:
                    p(x, y, z, "dark_oak_log")
    for x in (0, w - 1):
        for y in range(7, 11):
            p(x, y, K, "dark_oak_log")
    bx(1, 6, 1, w - 2, 6, d - 2, "dark_oak_planks")
    # 지붕 (용마루가 동서 방향) + 박공벽
    for k in range(K + 1):
        y = 11 + k
        for x in range(-1, w + 1):
            p(x, y, -1 + k, "deepslate_tile_stairs[facing=south,half=bottom]")
            p(x, y, d - k, "deepslate_tile_stairs[facing=north,half=bottom]")
        for z in range(max(k, 1), min(d - k, d - 1)):
            p(0, y, z, "white_terracotta")
            p(w - 1, y, z, "white_terracotta")
    for x in range(-1, w + 1):
        p(x, 11 + K, K, "deepslate_tiles")
        p(x, 12 + K, K, "deepslate_tile_slab[type=bottom]")
    p(0, 13, K, "iron_bars")
    p(w - 1, 13, K, "iron_bars")
    # 문: 앞 철문(안쪽 버튼만) · 뒤 가문비 문
    p(m, 1, d - 1, "iron_door[facing=north,half=lower,hinge=left]")
    p(m, 2, d - 1, "iron_door[facing=north,half=upper,hinge=left]")
    p(m + 1, 2, d - 2, "stone_button[face=wall,facing=north]")
    p(m, 3, d - 1, "chiseled_stone_bricks")
    p(m, 1, 0, "spruce_door[facing=south,half=lower,hinge=left]")
    p(m, 2, 0, "spruce_door[facing=south,half=upper,hinge=left]")
    # 창 (쇠창살 틈)
    for x in range(2, w - 2):
        for z in (0, d - 1):
            if x % 5 in (2, 3) and abs(x - m) > 1:
                bx(x, 2, z, x, 3, z, "iron_bars")
            if x % 5 == 2:
                bx(x, 8, z, x, 9, z, "iron_bars")
    for z in (3, d - 4):
        for x in (0, w - 1):
            bx(x, 2, z, x, 3, z, "iron_bars")
            p(x, 8, z, "iron_bars")
    # 1층: 보급 상자 · 통 · 작업대
    for x in range(3, 3 + chests):
        p(x, 1, 1, "chest[facing=south]")
    for x in range(m + 1, m + 4):
        p(x, 1, 1, "barrel[facing=up]")
    p(w - 2, 1, d - 3, "crafting_table")
    p(w - 2, 1, d - 4, "furnace[facing=west]")
    p(w - 2, 1, d - 5, "anvil[facing=north]")
    p(w // 4, 5, K, "lantern[hanging=true]")
    p(3 * w // 4, 5, K, "lantern[hanging=true]")
    # 1칸 계단 (서쪽 벽 따라 북쪽으로 오름)
    for k in range(5):
        p(1, 1 + k, d - 3 - k, "stone_brick_stairs[facing=north,half=bottom]")
        for kk in range(k):
            p(1, 1 + kk, d - 3 - k, "stone_bricks")
    for z in range(d - 7, d - 2):
        p(1, 6, z, "air")
        p(2, 7, z, "spruce_fence")
    # 2층: 침대 · 상자 · 카펫
    for z in list(range(3, d - 1, 2))[:beds]:
        p(w - 5, 7, z, f"{col}_bed[facing=east,part=foot]")
        p(w - 4, 7, z, f"{col}_bed[facing=east,part=head]")
    for x in (4, 5):
        p(x, 7, 1, "chest[facing=south]")
    p(6, 7, 1, "barrel[facing=up]")
    bx(4, 7, K - 2, w - 7, 7, K + 2, f"{col}_carpet")
    p(3, 7, d - 2, "lantern")
    p(w - 2, 7, K, "lantern")
    # 굴뚝
    bx(w - 3, 1, 1, w - 2, 13 + K, 2, "cobblestone")
    p(w - 3, 14 + K, 1, "campfire[lit=true]")
    # 깃발 (용마루 서쪽 끝) · 문 옆 현수막
    for y in range(12 + K, 16 + K):
        p(1, y, K, "dark_oak_fence")
    bx(2, 14 + K, K, 4, 15 + K, K, f"{col}_wool")
    p(m - 3, 4, d, f"{col}_wall_banner[facing=south]")
    p(m + 3, 4, d, f"{col}_wall_banner[facing=south]")
    return B


def place_house(B, ox, oy, oz, d, flip):
    """flip: 앞이 북쪽을 보게 (z 뒤집고 north/south 바꿈)"""
    for (x, y, z), s in B.items():
        if flip:
            z = d - 1 - z
            for k, v in OPP.items():
                if f"facing={k}" in s:
                    s = s.replace(f"facing={k}", f"facing={v}")
                    break
        put(ox + x, oy + y, oz + z, s)


# ================================================================ 안전 스폰 (북쪽 가운데) : 상점 · 수리 · 창고
SX0, SZ0, SX1, SZ1 = 174, 12, 327, 59
boxm(SX0, G, SZ0, SX1, G, SZ1, [("smooth_stone", 6), ("polished_andesite", 4)])
for x in range(SX0, SX1 + 1):
    for z in range(SZ0, SZ1 + 1):
        if x in (SX0, SX1) or z in (SZ0, SZ1):
            put(x, G, z, "cyan_terracotta")
        elif (x - MX) % 10 == 0 or (z - 36) % 10 == 0:
            put(x, G, z, "stone_bricks")
used(SX0, SZ0, SX1, SZ1, 3)
for x in range(SX0 - 2, SX1 + 3):             # 안전구역 경계 (하늘색 띠, 입구 자리 비움)
    for z in range(SZ0 - 2, SZ1 + 3):
        if (x in (SX0 - 2, SX1 + 2) or z in (SZ0 - 2, SZ1 + 2)) and not (MX - 5 <= x <= MX + 5 and z == SZ1 + 2):
            put(x, G, z, "light_blue_concrete")
# 분수
for x in range(MX - 7, MX + 7):
    for z in range(28, 43):
        r = math.hypot(x + 0.5 - MX, z + 0.5 - 35)
        if r <= 5:
            put(x, G - 1, z, "stone_bricks")
            put(x, G, z, "water")
        elif r <= 6.2:
            put(x, G, z, "quartz_bricks")
            put(x, G + 1, z, "quartz_slab")
box(MX - 1, G - 1, 34, MX, G + 3, 35, "quartz_pillar")
box(MX - 1, G + 4, 34, MX, G + 4, 35, "sea_lantern")
box(MX - 3, G, 45, MX + 3, G, 49, "chiseled_quartz_block")
box(MX - 1, G, 46, MX + 1, G, 48, "gold_block")
labels.append((MX, 38, "안전 스폰"))
# 수리소 (서)
pavilion(182, 18, 212, 40, "cyan_wool")
for i, x in enumerate(range(186, 210, 3)):
    put(x, G + 1, 28, "anvil[facing=north]" if i % 2 == 0 else "grindstone[face=floor,facing=north]")
    put(x, G + 1, 34, "smithing_table" if i % 2 == 0 else "crafting_table")
sign(197, G + 1, 42, ["수리소", "모루 · 숫돌", "장비 수리", ""], 0)
labels.append((197, 29, "수리"))
# 창고 (가운데 뒤): 엔더 상자 · 상자 줄
pavilion(230, 14, 270, 24, "blue_wool")
for x in range(232, 269, 2):
    put(x, G + 1, 16, "ender_chest[facing=south]")
    put(x, G + 1, 21, "chest[facing=south]" if x % 4 else "barrel[facing=up]")
sign(MX, G + 1, 26, ["창고", "엔더 상자", "개인 보관함", ""], 0)
labels.append((MX, 19, "창고"))
# 상점 (동)
pavilion(288, 18, 318, 40, "yellow_wool", back_wall=False)
for x, col in zip(range(291, 318, 7), ("red", "blue", "lime", "orange")):
    for z0 in (21, 32):
        for xx in range(x, x + 5):
            for zz in range(z0, z0 + 5):
                put(xx, G + 4, zz, f"{col}_wool" if (xx - x) % 2 == 0 else "white_wool")
        for (xx, zz) in ((x, z0), (x + 4, z0), (x, z0 + 4), (x + 4, z0 + 4)):
            box(xx, G + 1, zz, xx, G + 3, zz, "spruce_fence")
        for xx in range(x + 1, x + 4):
            put(xx, G + 1, z0 + 4, "barrel[facing=up]")
        put(x + 2, G + 1, z0 + 1, "chest[facing=south]")
sign(303, G + 1, 42, ["상점", "구매 · 판매", "", ""], 0)
labels.append((303, 29, "상점"))
# 입장 문
for x0 in (MX - 8, MX + 6):
    boxm(x0, G + 1, 53, x0 + 2, G + 9, 56, BRICK)
    box(x0, G + 10, 53, x0 + 2, G + 10, 56, "chiseled_stone_bricks")
    put(x0 + 1, G + 11, 54, "lantern")
boxm(MX - 5, G + 7, 53, MX + 5, G + 9, 56, BRICK)
box(MX - 5, G + 7, 53, MX + 5, G + 7, 53, "cyan_wool")
box(MX - 5, G + 7, 56, MX + 5, G + 7, 56, "cyan_wool")
sign(MX - 7, G + 1, 60, ["입장", "↓ 집전 구역", "PVP 시작", ""], 0, "dark_red")
sign(MX, G + 1, 51, ["안전 스폰", "PVP 금지", "상점 · 수리 · 창고", ""], 0, "dark_aqua")
regions.append(("safe_spawn", SX0 - 2, 0, SZ0 - 2, SX1 + 2, H - 1, SZ1 + 2))


# ================================================================ 팀집 12개 (위아래 6개씩)
TEAM_COLS = ["red", "orange", "yellow", "lime", "green", "cyan", "light_blue", "blue", "purple", "magenta", "pink", "brown"]
SLOT_X = [19, 66, 113, 341, 388, 435]
TW, TD = 25, 19                                   # 팀집 건물 크기
for n in range(12):
    top = n < 6
    x0 = SLOT_X[n % 6]
    x1, (z0, z1) = x0 + 41, ((20, 72) if top else (522, 574))
    col = TEAM_COLS[n]
    used(x0, z0, x1, z1, 2)
    boxm(x0 + 1, G, z0 + 1, x1 - 1, G, z1 - 1, [("grass_block", 5), ("coarse_dirt", 3), ("gravel", 2)])
    gz = z1 if top else z0                        # 문 쪽 (가운데 길 방향)
    cx = (x0 + x1) // 2
    for x in range(x0, x1 + 1):                   # 마당 담 (3칸 + 성가퀴)
        for z in range(z0, z1 + 1):
            if x not in (x0, x1) and z not in (z0, z1):
                continue
            if z == gz and abs(x - cx) <= 2:
                continue
            boxm(x, G + 1, z, x, G + 3, z, BRICK)
            if (x + z) % 2 == 0:
                put(x, G + 4, z, "stone_bricks")
            put(x, G, z, f"{col}_concrete")
    for x in (cx - 3, cx + 3):                    # 대문 기둥
        box(x, G + 1, gz, x, G + 5, gz, f"{col}_concrete")
        put(x, G + 6, gz, "lantern")
    hx, hz = cx - TW // 2, (z0 + 18 if top else z1 - 18 - TD + 1)
    place_house(house(TW, TD, col, beds=6, chests=6), hx, G, hz, TD, flip=not top)
    for z in (range(hz + TD, gz) if top else range(gz + 1, hz)):   # 집 앞 → 대문 길
        for x in range(cx - 1, cx + 2):
            put(x, G, z, "cobblestone" if R.random() < 0.7 else "gravel")
    for (x, z) in ((x0 + 3, z0 + 4), (x1 - 3, z0 + 4), (x0 + 3, z1 - 4), (x1 - 3, z1 - 4)):
        put(x, G + 1, z, R.choice(["barrel[facing=up]", "hay_block", "barrel[facing=up]"]))
    sign(cx + 3, G + 1, gz + (1 if top else -1), [f"팀집 {n + 1}", "", "", ""], 0 if top else 8)
    labels.append((cx, (z0 + z1) // 2, f"팀집 {n + 1}"))
    regions.append((f"team_{n + 1}_yard", x0, 0, z0, x1, H - 1, z1))
    regions.append((f"team_{n + 1}_house", hx + 1, G + 1, hz + 1, hx + TW - 2, G + 11 + TD // 2, hz + TD - 2))


# ================================================================ 개인집 A~D (8채씩, 바닥 Y -6)
PD = 6                                            # 함몰 깊이
PW, PDP = 13, 11                                  # 개인집 크기
PZONES = [("A", 14, 124, 126, 238), ("B", 375, 124, 487, 238), ("C", 14, 358, 126, 473), ("D", 375, 358, 487, 473)]
for (name, x0, z0, x1, z1) in PZONES:
    fy = G - PD                                   # 바닥 블록 높이
    zm = (z0 + z1) // 2
    used(x0, z0, x1, z1, 2)
    clear(x0, fy + 1, z0, x1, G + 4, z1)
    boxm(x0, fy, z0, x1, fy, z1, [("grass_block", 6), ("coarse_dirt", 2), ("gravel", 1)])
    boxm(x0, fy + 1, z0, x1, G, z0, BRICK)        # 옹벽
    boxm(x0, fy + 1, z1, x1, G, z1, BRICK)
    boxm(x0, fy + 1, z0, x0, G, z1, BRICK)
    boxm(x1, fy + 1, z0, x1, G, z1, BRICK)
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if x in (x0, x1) or z in (z0, z1):
                put(x, G, z, "chiseled_stone_bricks")
                put(x, G + 1, z, "stone_brick_wall")
    # 양옆 경사로 (폭 5, 2칸마다 1칸 내려감)
    for side in (-1, 1):
        ex = x0 if side < 0 else x1
        for i in range(2 * PD):
            x = ex - side * i
            dep = (i + 1) // 2
            for z in range(zm - 2, zm + 3):
                box(x, fy, z, x, G - dep - 1, z, "stone_bricks")
                clear(x, G - dep + 1, z, x, G + 4, z)
                face = "west" if side < 0 else "east"
                put(x, G - dep, z, f"stone_brick_stairs[facing={face}]" if i % 2 == 1 else "stone_bricks")
            for z in (zm - 3, zm + 3):          # 경사로 옆벽 + 난간
                box(x, fy, z, x, G - dep, z, "stone_bricks")
                put(x, G - dep + 1, z, "stone_brick_wall")
    # 집 8채: 위 줄은 남쪽, 아래 줄은 북쪽 (가운데 마당) 을 봄
    k = 1
    for top in (True, False):
        for i in range(4):
            cx = x0 + (x1 - x0) * (2 * i + 1) // 8
            hx = cx - PW // 2
            hz = z0 + 5 if top else z1 - 5 - PDP + 1
            place_house(house(PW, PDP, "white", beds=2, chests=2), hx, fy, hz, PDP, flip=not top)
            regions.append((f"house_{name.lower()}{k}", hx + 1, fy + 1, hz + 1, hx + PW - 2, fy + 11 + PDP // 2, hz + PDP - 2))
            sign(hx + PW // 2 + 2, fy + 1, hz + PDP if top else hz - 1, [f"개인집 {name}-{k}", "", "", ""], 0 if top else 8)
            k += 1
    # 가운데 마당 엄폐물 · 등불
    for _ in range(10):
        x, z = R.randint(x0 + 14, x1 - 14), R.randint(zm - 18, zm + 18)
        if abs(z - zm) > 3:
            boxm(x, fy + 1, z, x + R.randint(0, 3), fy + R.randint(1, 2), z, OLD)
    for x in range(x0 + 10, x1 - 5, 16):
        for z in (zm - 6, zm + 6):
            box(x, fy + 1, z, x, fy + 3, z, "spruce_fence")
            put(x, fy + 4, z, "lantern")
    labels.append(((x0 + x1) // 2, zm, f"개인집 {name}구역"))
    regions.append((f"pzone_{name.lower()}", x0, 0, z0, x1, H - 1, z1))


# ================================================================ 북부 평야 (대규모 개방형 교전)
FX0, FZ0, FX1, FZ1 = 163, 86, 338, 204
used(FX0, FZ0, FX1, FZ1, 0)


def boulder(cx, cz, rx, rz, ry):
    for x in range(cx - rx, cx + rx + 1):
        for z in range(cz - rz, cz + rz + 1):
            for dy in range(ry + 1):
                if ((x - cx) / rx) ** 2 + ((z - cz) / rz) ** 2 + (dy / ry) ** 2 <= 1 + R.uniform(-0.15, 0.1):
                    put(x, G + 1 + dy, z, pick([("stone", 4), ("andesite", 3), ("cobblestone", 2), ("mossy_cobblestone", 2)]))
            if ((x - cx) / (rx + 1.5)) ** 2 + ((z - cz) / (rz + 1.5)) ** 2 <= 1:
                put(x, G, z, "coarse_dirt")


for (cx, cz) in ((187, 117), (318, 124), (215, 184), (301, 175), (250, 140), (176, 160)):
    boulder(cx, cz, R.randint(5, 8), R.randint(3, 5), R.randint(2, 4))
for _ in range(14):                     # 건초 · 통나무 엄폐
    x, z = R.randint(FX0 + 6, FX1 - 6), R.randint(FZ0 + 6, FZ1 - 6)
    if get(x, G + 1, z) == "air" and abs(x - MX) > 7:
        if R.random() < 0.5:
            box(x, G + 1, z, x + 1, G + 1 + R.randint(0, 1), z + 1, "hay_block")
        else:
            box(x, G + 1, z, x + 4, G + 1, z, "oak_log[axis=x]")
labels.append((MX, 100, "북부 평야 필드"))
regions.append(("field_north", FX0, 0, FZ0, FX1, H - 1, FZ1))


# ================================================================ 중앙 핫플레이스 (150 x 150)
CX0, CZ0, CX1, CZ1 = 175, 220, 324, 369
MZ = 295                               # 가운데 = (250, 295) 블록 경계
boxm(CX0, G, CZ0, CX1, G, CZ1, BRICK)
clear(CX0, G + 1, CZ0, CX1, G + 12, CZ1)
used(CX0, CZ0, CX1, CZ1, 2)
for x in range(CX0, CX1 + 1):
    for z in range(CZ0, CZ1 + 1):
        rx, rz = x + 0.5 - MX, z + 0.5 - MZ
        r = math.hypot(rx, rz)
        if min(x - CX0, CX1 - x, z - CZ0, CZ1 - z) <= 1:
            put(x, G, z, "polished_andesite")
        elif r > 41 and (abs(rx) < 1 or abs(rz) < 1 or abs(abs(rx) - abs(rz)) < 0.8):
            put(x, G, z, "yellow_terracotta")
        if r <= 40:
            if r > 38.8:
                put(x, G, z, "chiseled_stone_bricks")
            elif 11 <= r <= 12.6:
                put(x, G, z, "gold_block")
            elif r <= 9:
                put(x, G, z, "mud_bricks" if r < 8 else "packed_mud")
            elif x % 8 == 0 or z % 8 == 0:
                put(x, G, z, "light_gray_concrete")
            else:
                put(x, G, z, "polished_andesite")
for j in range(150):                   # 낮은 외곽 담 (가운데 · 모서리 옆 열림)
    if 10 <= j <= 20 or 69 <= j <= 80 or 129 <= j <= 139 or j < 10 or j > 139:
        continue
    for (x, z) in ((CX0 + j, CZ0), (CX0 + j, CZ1), (CX0, CZ0 + j), (CX1, CZ0 + j)):
        put(x, G + 1, z, "stone_brick_wall")
tower(CX0, CZ0, ("east", "south"))
tower(CX1 - 9, CZ0, ("west", "south"))
tower(CX0, CZ1 - 9, ("east", "north"))
tower(CX1 - 9, CZ1 - 9, ("west", "north"))
for (dx0, dz0, dx1, dz1) in ((-44, -64, -31, -58), (30, -64, 43, -58)):   # 물웅덩이 (북쪽 2개를 네 방향으로)
    for k in range(4):
        pts = [(dx0, dz0), (dx1, dz1)]
        for _ in range(k):
            pts = [(-dz - 1, dx) for (dx, dz) in pts]
        xs, zs = [MX + p[0] for p in pts], [MZ + p[1] for p in pts]
        x0, x1, z0, z1 = min(xs), max(xs), min(zs), max(zs)
        box(x0 - 1, G, z0 - 1, x1 + 1, G, z1 + 1, "smooth_stone")
        box(x0, G - 2, z0, x1, G - 2, z1, "stone_bricks")
        box(x0, G - 1, z0, x1, G, z1, "water")
for k in range(8):                     # 기둥 8개 (r=54)
    a = math.radians(22.5 + 45 * k)
    px, pz = int(round(MX + 54 * math.cos(a))), int(round(MZ + 54 * math.sin(a)))
    boxm(px - 1, G + 1, pz - 1, px + 1, G + 6, pz + 1, BRICK)
    box(px - 1, G + 7, pz - 1, px + 1, G + 7, pz + 1, "chiseled_stone_bricks")
    put(px, G + 8, pz, "lantern")
box(MX, G + 1, MZ, MX, G + 11, MZ, "dark_oak_fence")
box(MX + 1, G + 9, MZ, MX + 3, G + 11, MZ, "white_wool")
put(MX, G + 12, MZ, "lantern")
labels.append((MX, 238, "중앙 핫플레이스"))
labels.append((MX, 312, "대규모 집전장"))
regions.append(("plaza", CX0, 0, CZ0, CX1, H - 1, CZ1))


# ================================================================ 서부 · 동부 폐허
def overlaps(a, b, gap):
    return not (a[2] + gap < b[0] or b[2] + gap < a[0] or a[3] + gap < b[1] or b[3] + gap < a[1])


def ruin_building(x0, z0, x1, z1):
    base = R.randint(4, 8)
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
            if h >= 2 and R.random() < 0.3:
                put(x, G + h + 1, z, "cobblestone_slab")
    if R.random() < 0.4:                    # 무너진 2층 바닥 조각
        fx = R.randint(x0 + 1, max(x0 + 1, x1 - 4))
        fz = R.randint(z0 + 1, max(z0 + 1, z1 - 4))
        box(fx, G + 4, fz, min(fx + 3, x1 - 1), G + 4, min(fz + 2, z1 - 1), "spruce_slab[type=top]")


def ruins(name, x0, z0, x1, z1, tower_at):
    used(x0, z0, x1, z1, 1)
    boxm(x0, G, z0, x1, G, z1, [("grass_block", 4), ("coarse_dirt", 3), ("gravel", 2), ("cobblestone", 1)])
    keep = (x0, 292, x1, 300)               # 가로지르는 골목 (가로 길 이어짐)
    tx, tz = tower_at
    taken = [keep, (tx - 6, tz - 6, tx + 6, tz + 6)]
    for _ in range(300):
        w, d = R.randint(7, 13), R.randint(7, 12)
        x, z = R.randint(x0 + 2, x1 - 2 - w), R.randint(z0 + 2, z1 - 2 - d)
        rect = (x, z, x + w, z + d)
        if not any(overlaps(rect, t, 3) for t in taken):
            taken.append(rect)
            ruin_building(*rect)
    for x in range(tx - 4, tx + 5):         # 무너진 탑
        for z in range(tz - 4, tz + 5):
            r = math.hypot(x - tx, z - tz)
            if 3 <= r <= 4.4:
                h = int(14 - 10 * (0.5 + 0.5 * math.sin(math.atan2(z - tz, x - tx) * 1.5)))
                for y in range(1, h + 1):
                    put(x, G + y, z, pick(OLD))
    clear(tx - 1, G + 1, tz + 3, tx + 1, G + 3, tz + 5)
    for _ in range(20):                     # 낮은 담
        x, z = R.randint(x0 + 2, x1 - 2), R.randint(z0 + 2, z1 - 2)
        dx, dz = R.choice(((1, 0), (0, 1)))
        for i in range(R.randint(4, 10)):
            xx, zz = x + dx * i, z + dz * i
            if not (x0 <= xx <= x1 and z0 <= zz <= z1) or overlaps((xx, zz, xx, zz), keep, 0):
                break
            if get(xx, G + 1, zz) == "air" and R.random() < 0.85:
                put(xx, G + 1, zz, R.choice(["cobblestone_wall", "mossy_cobblestone_wall", "cobblestone", "mossy_cobblestone"]))
    for _ in range(90):                     # 잔해
        x, z = R.randint(x0, x1), R.randint(z0, z1)
        if get(x, G + 1, z) == "air" and not overlaps((x, z, x, z), keep, 0):
            put(x, G + 1, z, R.choice(["cobblestone", "mossy_cobblestone", "gravel", "cobblestone_slab"]))
    labels.append(((x0 + x1) // 2, z0 + 12, name))
    regions.append((f"ruins_{'w' if x0 < MX else 'e'}", x0, 0, z0, x1, H - 1, z1))


ruins("서부 폐허", 15, 253, 125, 344, (40, 325))
ruins("동부 폐허", 376, 253, 485, 344, (460, 270))


# ================================================================ 남부 숲 (기습 · 추격전)
NX0, NZ0, NX1, NZ1 = 163, 392, 338, 496
boxm(NX0, G, NZ0, NX1, G, NZ1, [("grass_block", 5), ("podzol", 3), ("moss_block", 2), ("coarse_dirt", 1)])
for (a, b) in (((MX, 392), (236, 422)), ((236, 422), (266, 452)), ((266, 452), (MX, 496))):   # 구불구불 오솔길
    road(a[0], a[1], b[0], b[1], 4)
trail = USED.copy()                     # 길 · 오솔길 자리는 나무 안 심음
used(NX0, NZ0, NX1, NZ1, 1)


def tree(x, z, big):
    kind = R.random()
    if kind < 0.35:                     # 가문비 (원뿔)
        th = R.randint(8, 11)
        for dy in range(3, th + 1):
            rr = max(0, (th - dy) // 2 - (dy % 2))
            for dx in range(-rr, rr + 1):
                for dz in range(-rr, rr + 1):
                    if abs(dx) + abs(dz) <= rr + 1:
                        put(x + dx, G + 1 + dy, z + dz, "spruce_leaves[persistent=true]")
        box(x, G + 1, z, x, G + th, z, "spruce_log")
        put(x, G + th + 1, z, "spruce_leaves[persistent=true]")
        return
    log, leaf = ("dark_oak_log", "dark_oak_leaves") if kind < 0.7 else ("oak_log", "oak_leaves")
    th = R.randint(6, 9) if big else R.randint(4, 6)
    rr = 3 if big else 2
    for dy in range(-rr, rr + 1):
        for dx in range(-rr, rr + 1):
            for dz in range(-rr, rr + 1):
                if dx * dx + dy * dy + dz * dz <= rr * rr + 1 and R.random() < 0.92:
                    put(x + dx, G + 1 + th + dy, z + dz, f"{leaf}[persistent=true]")
    box(x, G + 1, z, x, G + th, z, log)


forest = []
for _ in range(4000):
    x, z = R.randint(NX0 + 3, NX1 - 3), R.randint(NZ0 + 3, NZ1 - 3)
    if trail[z - 3:z + 4, x - 3:x + 4].any() or any(abs(x - tx) < 5 and abs(z - tz) < 5 for tx, tz in forest):
        continue
    forest.append((x, z))
    tree(x, z, R.random() < 0.4)
for _ in range(220):                    # 덤불
    x, z = R.randint(NX0 + 1, NX1 - 1), R.randint(NZ0 + 1, NZ1 - 1)
    if get(x, G + 1, z) == "air" and not trail[z, x]:
        box(x, G + 1, z, x + R.randint(0, 1), G + R.randint(1, 2), z + R.randint(0, 1), "oak_leaves[persistent=true]")
labels.append((MX, 440, "남부 숲 필드"))
regions.append(("forest_south", NX0, 0, NZ0, NX1, H - 1, NZ1))


# ================================================================ 구덩이 집전장 (남쪽 끝, Y -12)
PX0, PZ0, PX1, PZ1 = 193, 520, 307, 578
PZM = (PZ0 + PZ1) // 2
used(PX0, PZ0, PX1, PZ1, 2)


def pit_depth(x, z):
    d = min(x - PX0, PX1 - x, z - PZ0, PZ1 - z)
    # 진입 경사로 (폭 5): 2칸마다 1칸씩 내려감
    if MX - 2 <= x <= MX + 2 and z - PZ0 < 24:
        dd = z - PZ0
        return min(12, (dd + 1) // 2), "north", dd
    if PZM - 2 <= z <= PZM + 2 and (x - PX0 < 24 or PX1 - x < 24):
        dd = x - PX0 if x - PX0 < 24 else PX1 - x
        return min(12, (dd + 1) // 2), "west" if x - PX0 < 24 else "east", dd
    return min(12, (d // 3 + 1) * 2), None, d          # 3칸마다 2칸씩 내려가는 계단식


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
            put(x, top, z, f"stone_brick_stairs[facing={ramp}]")
        elif dep == 12:
            put(x, top, z, pick([("stone_bricks", 5), ("cobblestone", 2), ("gravel", 1), ("coarse_dirt", 2)]))
        else:
            put(x, top, z, pick([("mossy_stone_bricks", 3), ("stone_bricks", 4), ("mossy_cobblestone", 2), ("moss_block", 1)]))
FLOOR = G - 12
for _ in range(24):                       # 바닥 엄폐물
    x, z = R.randint(PX0 + 20, PX1 - 20), R.randint(PZ0 + 18, PZ1 - 18)
    if pit_depth(x, z)[1] is None and abs(z - PZM) > 3:
        boxm(x, FLOOR + 1, z, x + R.randint(0, 2), FLOOR + R.randint(1, 2), z + R.randint(0, 1), OLD)
for (x, z) in ((PX0 + 20, PZ0 + 18), (PX1 - 20, PZ0 + 18), (PX0 + 20, PZ1 - 18), (PX1 - 20, PZ1 - 18)):
    box(x, FLOOR + 1, z, x, FLOOR + 7, z, "scaffolding[distance=0,bottom=false]")
for x in range(PX0 + 2, PX1, 8):
    for z in range(PZ0 + 1, PZ1, 3):
        dep, ramp, d = pit_depth(x, z)
        if ramp is None and d % 3 == 2 and get(x, G - dep + 1, z) == "air":
            put(x, G - dep + 1, z, "lantern")
labels.append((MX, PZM + 2, "구덩이 집전장"))
regions.append(("pit_arena", PX0, 0, PZ0, PX1, H - 1, PZ1))


# ================================================================ 들판 나무 · 풀
free = ~USED & (A[G] == bid("grass_block")) & (A[G + 1] == 0)
cand = np.argwhere(free)
NR.shuffle(cand)
trees = []
for (z, x) in cand[:6000]:
    if len(trees) > 160:
        break
    if any(abs(x - tx) < 9 and abs(z - tz) < 9 for tx, tz in trees):
        continue
    if not free[max(z - 3, 0):z + 4, max(x - 3, 0):x + 4].all():
        continue
    trees.append((x, z))
    tree(int(x), int(z), False)
free = ~USED & (A[G] == bid("grass_block")) & (A[G + 1] == 0)
A[G + 1][free & (NR.random(free.shape) < 0.08)] = bid("short_grass")
for (z, x) in np.argwhere(free & (NR.random(free.shape) < 0.006)):
    put(x, G + 1, z, R.choice(["poppy", "dandelion", "cornflower", "azure_bluet", "oxeye_daisy"]))

ORIGIN = (MX, G + 1, MZ)     # //paste 기준: 중앙 광장 한가운데 땅 위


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
    flags = {"safe_spawn": "pvp deny, build deny (우선순위 높게)"}
    with open(out, "w") as f:
        f.write("# 집전 월드 WorldGuard 구역 (기준점 = 붙여넣을 때 서 있던 자리 = 중앙 광장 한가운데 땅 위)\n")
        f.write("# 좌표는 기준점에서의 상대값. 실제 좌표 = 기준점 + 상대값 → //pos1, //pos2 로 잡고 /rg define\n")
        f.write("# 이름\tpos1(x,y,z)\tpos2(x,y,z)\t권장 플래그\n")
        for (nm, x0, y0, z0, x1, y1, z1) in regions:
            fl = flags.get(nm, "pvp allow (집 안 판정용: 우선순위 높게 따로)" if "house" in nm else "pvp allow")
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
