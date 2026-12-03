"""
미지의 구역 (Unknown Zone) 스케매틱 생성기 - PVP 전용 '집전' (집에서 싸우는) 경기장
- 출력: Sponge Schematic v2 (.schem), WorldEdit / FAWE 의 //schem load 로 불러온다.
- 기준점(Offset): 마당 한가운데 땅 위. //paste 하면 서 있던 자리에 경기장 중앙이 온다.
- 구성: 돌벽으로 둘러싼 45x45 마당 + 가운데 2층집(1층 · 2층 · 발코니 · 지붕) + 마당 엄폐물 + 4모서리 스폰
- PVP 전용 · 블록 보호는 WorldGuard 구역으로 설정 (README 참고)

사용: python3 gen_unknown_zone.py <출력.schem> [미리보기.png]
"""
import random
import sys

import schem_util

random.seed(77)

W = L = 45
H = 26
GROUND = 1                 # 땅 윗면 높이 (이 위부터 건물)
CX = CZ = 22
blocks = {}
signs = []


def put(x, y, z, b):
    if 0 <= x < W and 0 <= y < H and 0 <= z < L:
        blocks[(x, y, z)] = "minecraft:" + b if ":" not in b else b


def box(x0, y0, z0, x1, y1, z1, b):
    for x in range(min(x0, x1), max(x0, x1) + 1):
        for y in range(min(y0, y1), max(y0, y1) + 1):
            for z in range(min(z0, z1), max(z0, z1) + 1):
                put(x, y, z, b)


def hollow(x0, y0, z0, x1, y1, z1, b):
    box(x0, y0, z0, x1, y1, z1, b)
    box(x0 + 1, y0, z0 + 1, x1 - 1, y1, z1 - 1, "air")


def clear(x0, y0, z0, x1, y1, z1):
    box(x0, y0, z0, x1, y1, z1, "air")


def sign(x, y, z, lines, rot=0):
    signs.append((x, y, z, lines, rot, "black"))
    put(x, y, z, f"spruce_sign[rotation={rot}]")


STONE = ["stone_bricks", "stone_bricks", "stone_bricks", "mossy_stone_bricks", "cracked_stone_bricks"]

# ---------------------------------------------------------------- 땅
box(0, 0, 0, W - 1, 0, L - 1, "stone")
for x in range(W):
    for z in range(L):
        put(x, GROUND, z, random.choice(["grass_block"] * 7 + ["coarse_dirt"]))

# 길: 사방 문에서 집으로
for i in range(0, 13):
    for w in (-1, 0, 1):
        put(CX + w, GROUND, i, "dirt_path")
        put(CX + w, GROUND, L - 1 - i, "dirt_path")
        put(i, GROUND, CZ + w, "dirt_path")
        put(W - 1 - i, GROUND, CZ + w, "dirt_path")

# ---------------------------------------------------------------- 바깥 돌담 (높이 8 + 총안)
for i in range(W):
    for y in range(GROUND + 1, GROUND + 9):
        for (x, z) in ((i, 0), (i, L - 1), (0, i), (W - 1, i)):
            put(x, y, z, random.choice(STONE))
    for (x, z) in ((i, 0), (i, L - 1), (0, i), (W - 1, i)):
        put(x, GROUND + 9, z, "stone_brick_slab" if i % 2 == 0 else "stone_bricks")
# 모서리 탑 (스폰 위를 내려다 봄)
for (tx, tz) in ((0, 0), (W - 5, 0), (0, L - 5), (W - 5, L - 5)):
    box(tx, GROUND + 1, tz, tx + 4, GROUND + 12, tz + 4, "stone_bricks")
    box(tx + 1, GROUND + 1, tz + 1, tx + 3, GROUND + 11, tz + 3, "air")
    box(tx, GROUND + 12, tz, tx + 4, GROUND + 12, tz + 4, "stone_brick_slab")
    put(tx + 2, GROUND + 13, tz + 2, "lantern")

# ---------------------------------------------------------------- 가운데 2층집
HX0, HX1, HZ0, HZ1 = 12, 32, 14, 30          # 집 바깥 크기 21 x 17
F1 = GROUND + 1                              # 1층 바닥
F2 = F1 + 5                                  # 2층 바닥
TOP = F2 + 5                                 # 2층 천장 (지붕 시작)

# 기초 + 1층 바닥
box(HX0, GROUND, HZ0, HX1, GROUND, HZ1, "stone_bricks")
box(HX0, F1, HZ0, HX1, F1, HZ1, "spruce_planks")
# 1 · 2층 벽
for (y0, y1) in ((F1 + 1, F2 - 1), (F2 + 1, TOP - 1)):
    hollow(HX0, y0, HZ0, HX1, y1, HZ1, "spruce_planks")
# 모서리 기둥 + 층 사이 보
for (x, z) in ((HX0, HZ0), (HX1, HZ0), (HX0, HZ1), (HX1, HZ1)):
    box(x, F1, z, x, TOP, z, "stripped_spruce_log")
for y in (F2, TOP):
    box(HX0, y, HZ0, HX1, y, HZ0, "stripped_spruce_log")
    box(HX0, y, HZ1, HX1, y, HZ1, "stripped_spruce_log")
    box(HX0, y, HZ0, HX0, y, HZ1, "stripped_spruce_log")
    box(HX1, y, HZ0, HX1, y, HZ1, "stripped_spruce_log")
# 2층 바닥
box(HX0 + 1, F2, HZ0 + 1, HX1 - 1, F2, HZ1 - 1, "spruce_planks")
# 창문 (유리판)
for y in (F1 + 2, F1 + 3, F2 + 2, F2 + 3):
    for x in (HX0 + 3, HX0 + 4, HX1 - 4, HX1 - 3, HX0 + 8, HX1 - 8):
        put(x, y, HZ0, "glass_pane")
        put(x, y, HZ1, "glass_pane")
    for z in (HZ0 + 3, HZ0 + 4, HZ1 - 4, HZ1 - 3):
        put(HX0, y, z, "glass_pane")
        put(HX1, y, z, "glass_pane")
# 출입구 (문 없이 열린 아치, 사방)
clear(CX - 1, F1 + 1, HZ0, CX + 1, F1 + 3, HZ0)
clear(CX - 1, F1 + 1, HZ1, CX + 1, F1 + 3, HZ1)
clear(HX0, F1 + 1, CZ - 1, HX0, F1 + 3, CZ + 1)
clear(HX1, F1 + 1, CZ - 1, HX1, F1 + 3, CZ + 1)
# 2층 발코니로 나가는 문
clear(CX - 1, F2 + 1, HZ0, CX + 1, F2 + 3, HZ0)
clear(CX - 1, F2 + 1, HZ1, CX + 1, F2 + 3, HZ1)

# 1층 기둥 (엄폐)
for (x, z) in ((CX - 4, CZ - 3), (CX + 4, CZ - 3), (CX - 4, CZ + 3), (CX + 4, CZ + 3)):
    box(x, F1 + 1, z, x, F2 - 1, z, "stripped_spruce_log")
# 1층 중앙 계단 (서쪽 벽을 따라 올라감)
for i in range(5):
    put(HX0 + 1 + i, F1 + 1 + i, HZ0 + 3, "spruce_stairs[facing=east]")
    box(HX0 + 1 + i, F1 + 1, HZ0 + 3, HX0 + 1 + i, F1 + i, HZ0 + 3, "spruce_planks")
clear(HX0 + 1, F2, HZ0 + 3, HX0 + 5, F2, HZ0 + 3)
clear(HX0 + 1, F2, HZ0 + 4, HX0 + 5, F2, HZ0 + 4)
# 1층 가구: 책장 벽, 탁자, 통
for x in range(HX0 + 8, HX1 - 7):
    box(x, F1 + 1, HZ1 - 1, x, F1 + 3, HZ1 - 1, "bookshelf")
for (x, z) in ((CX - 2, CZ), (CX + 2, CZ)):
    put(x, F1 + 1, z, "spruce_fence")
    put(x, F1 + 2, z, "spruce_pressure_plate")
for (x, z) in ((HX0 + 2, HZ1 - 2), (HX1 - 2, HZ0 + 2), (HX1 - 2, HZ1 - 2)):
    put(x, F1 + 1, z, "barrel[facing=up]")
put(HX1 - 2, F1 + 1, HZ0 + 3, "crafting_table")
put(HX1 - 3, F1 + 1, HZ0 + 2, "furnace[facing=south]")
# 2층: 침대 · 통 · 기둥
for x in (HX0 + 8, HX0 + 11, HX1 - 11, HX1 - 8):
    put(x, F2 + 1, HZ1 - 2, "red_bed[facing=north,part=head]")
    put(x, F2 + 1, HZ1 - 3, "red_bed[facing=north,part=foot]")
for (x, z) in ((CX - 4, CZ - 3), (CX + 4, CZ - 3), (CX - 4, CZ + 3), (CX + 4, CZ + 3)):
    box(x, F2 + 1, z, x, TOP - 1, z, "stripped_spruce_log")
for (x, z) in ((HX0 + 2, HZ0 + 2), (HX1 - 2, HZ0 + 2)):
    put(x, F2 + 1, z, "barrel[facing=up]")
# 조명
for (x, y, z) in ((CX, F2 - 1, CZ), (CX - 6, F2 - 1, CZ), (CX + 6, F2 - 1, CZ), (CX, TOP - 1, CZ), (CX - 6, TOP - 1, CZ), (CX + 6, TOP - 1, CZ)):
    put(x, y, z, "lantern[hanging=true]")

# 발코니 (남북, 2층 높이, 난간)
for (z0, z1, rz) in ((HZ0 - 3, HZ0 - 1, HZ0 - 3), (HZ1 + 1, HZ1 + 3, HZ1 + 3)):
    box(CX - 4, F2, z0, CX + 4, F2, z1, "spruce_planks")
    box(CX - 4, F2 + 1, rz, CX + 4, F2 + 1, rz, "spruce_fence")
    box(CX - 4, F2 + 1, z0, CX - 4, F2 + 1, z1, "spruce_fence")
    box(CX + 4, F2 + 1, z0, CX + 4, F2 + 1, z1, "spruce_fence")
    clear(CX - 1, F2 + 1, rz, CX + 1, F2 + 1, rz)     # 가운데는 뛰어내리는 자리
    for x in (CX - 4, CX + 4):
        put(x, F2 + 2, rz, "lantern")
    # 발코니 받침 기둥
    for x in (CX - 4, CX + 4):
        box(x, GROUND + 1, rz, x, F2 - 1, rz, "stripped_spruce_log")

# 박공 지붕 (동서로 길게, 가운데 능선)
for k in range(0, 10):
    y = TOP + 1 + k
    za, zb = HZ0 - 1 + k, HZ1 + 1 - k
    if za > zb:
        break
    for x in range(HX0 - 1, HX1 + 2):
        put(x, y, za, "spruce_stairs[facing=south]")
        put(x, y, zb, "spruce_stairs[facing=north]")
        if za == zb:
            put(x, y, za, "spruce_planks")
    # 박공 벽 (동 · 서 끝)
    for z in range(za + 1, zb):
        put(HX0, y, z, "spruce_planks")
        put(HX1, y, z, "spruce_planks")
    # 지붕 속 (바닥 쪽)
    for z in range(za + 1, zb):
        for x in range(HX0 + 1, HX1):
            put(x, y, z, "air")
box(HX0, TOP, HZ0, HX1, TOP, HZ1, "spruce_planks")
# 다락 창문 + 굴뚝
put(HX0, TOP + 2, CZ, "glass_pane")
put(HX1, TOP + 2, CZ, "glass_pane")
box(HX1 - 4, TOP, HZ0 + 3, HX1 - 3, TOP + 8, HZ0 + 4, "stone_bricks")

# ---------------------------------------------------------------- 마당 소품
def tree(x, z, h=5):
    box(x, GROUND + 1, z, x, GROUND + h, z, "oak_log")
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for dy in range(h - 1, h + 2):
                if abs(dx) + abs(dz) + (dy - h + 1) <= 3 and (dx or dz or dy > h):
                    put(x + dx, GROUND + dy, z + dz, "oak_leaves[persistent=true]")


for (x, z) in ((8, 9), (36, 9), (8, 35), (36, 35), (6, 22), (38, 22)):
    tree(x, z, random.choice((5, 6)))

# 엄폐물: 건초, 통, 울타리
for (x, z) in ((18, 9), (26, 9), (18, 35), (26, 35), (9, 17), (9, 27), (35, 17), (35, 27)):
    put(x, GROUND + 1, z, "hay_block")
    put(x + 1, GROUND + 1, z, "hay_block")
for (x, z) in ((14, 8), (30, 8), (14, 36), (30, 36), (4, 14), (4, 30), (40, 14), (40, 30)):
    put(x, GROUND + 1, z, "barrel[facing=up]")
    if (x + z) % 2 == 0:
        put(x, GROUND + 2, z, "barrel[facing=up]")
for z in range(5, 40):
    if z % 7 in (0, 1):
        continue
    if abs(z - CZ) > 3:
        put(3, GROUND + 1, z, "spruce_fence")
        put(41, GROUND + 1, z, "spruce_fence")
for i in range(8, 37):
    if abs(i - CX) > 3 and i % 6 not in (0, 1):
        put(i, GROUND + 1, 3, "spruce_fence")
        put(i, GROUND + 1, 41, "spruce_fence")
# 우물 (마당 북서쪽)
box(15, GROUND + 1, 19, 17, GROUND + 1, 21, "stone_bricks")
put(16, GROUND + 1, 20, "water")
box(15, GROUND + 3, 19, 17, GROUND + 3, 21, "spruce_slab")
for (x, z) in ((15, 19), (17, 19), (15, 21), (17, 21)):
    box(x, GROUND + 2, z, x, GROUND + 2, z, "spruce_fence")
# 꽃밭
for (x, z) in ((20, 6), (24, 6), (20, 38), (24, 38), (6, 20), (6, 24), (38, 20), (38, 24)):
    put(x, GROUND + 1, z, random.choice(["poppy", "dandelion", "cornflower", "azure_bluet"]))
# 마당 조명 (울타리 기둥 위 랜턴)
for (x, z) in ((10, 10), (34, 10), (10, 34), (34, 34), (CX, 8), (CX, 36), (8, CZ), (36, CZ)):
    box(x, GROUND + 1, z, x, GROUND + 3, z, "spruce_fence")
    put(x, GROUND + 4, z, "lantern")

# ---------------------------------------------------------------- 스폰 (4모서리 안쪽) + 표지판
SPAWNS = {"A": (6, 6), "B": (38, 6), "C": (6, 38), "D": (38, 38)}
for k, (x, z) in SPAWNS.items():
    box(x - 1, GROUND, z - 1, x + 1, GROUND, z + 1, "polished_andesite")
    clear(x - 1, GROUND + 1, z - 1, x + 1, GROUND + 3, z + 1)
    sign(x, GROUND + 1, z + 2, ["스폰 " + k, "미지의 구역", "PVP 전용", ""], 0)
sign(CX, GROUND + 1, 8 + 7, ["미지의 구역", "PVP 전용", "Ace 랭크 이상", ""], 0)

SPAWN = (CX, GROUND + 1, CZ)         # //paste 기준: 마당 한가운데 땅 위
labels = [(6, GROUND + 1, 6, "스폰 A"), (38, GROUND + 1, 6, "스폰 B"), (6, GROUND + 1, 38, "스폰 C"), (38, GROUND + 1, 38, "스폰 D"),
          (CX, TOP + 8, CZ, "2층집 (집전)"), (CX, F2 + 2, HZ0 - 2, "발코니")]

if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "unknown_zone.schem"
    schem_util.write(out, blocks, W, H, L, SPAWN, signs)
    if len(sys.argv) > 2:
        import iso_render
        iso_render.C.update({
            "stone_brick_slab": (122, 121, 122), "polished_andesite": (132, 135, 134), "spruce_stairs": (115, 85, 49),
            "glass_pane": (190, 225, 235), "bookshelf": (117, 94, 60), "spruce_pressure_plate": (115, 85, 49),
            "barrel": (134, 100, 58), "crafting_table": (140, 100, 55), "furnace": (110, 110, 110), "red_bed": (170, 40, 40),
            "hay_block": (200, 170, 40), "oak_log": (109, 85, 50), "oak_leaves": (72, 140, 44), "stone": (125, 125, 125),
        })
        iso_render.render(blocks, W, H, L, labels, sys.argv[2], title="미지의 구역 (남동쪽에서)")
        out2 = sys.argv[2].replace(".png", "_back.png")
        iso_render.render(blocks, W, H, L, labels, out2, title="미지의 구역 (북서쪽에서)", rot180=True)
        print("preview:", sys.argv[2], out2)
