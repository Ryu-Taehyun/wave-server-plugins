"""
미지의 구역 (Unknown Zone) 스케매틱 생성기 - PVP 전용 '집전' (집 전투) 경기장
- 출력: Sponge Schematic v2 (.schem), WorldEdit / FAWE 의 //schem load 로 불러온다.
- 기준점(Offset): 마당 한가운데 땅 위. //paste 하면 서 있던 자리에 경기장 중앙이 온다.

집전 = 집(기지)의 좁은 입구/통로를 사이에 두고 벌이는 공성 · 수성 PVP.
- 공격 쪽: 남쪽 마당 (스폰 A · B)  /  수비 쪽: 집 안 2층 (스폰 D)
- 정문: 철문 하나 + 거미줄 낀 1칸 폭 통로 (대치 · 심리전) + 안쪽 2차 방어벽 (1칸 틈)
- 동쪽 쪽문: 용암 도랑 위 반블록 외다리   /  서쪽: 물 도랑 + 사다리로 2층 창문
- 북쪽: 1칸 틈 (다락문 창)   /  지붕: 사다리 + 철 다락문으로 올라가는 옥상 (궁수 자리)
- 집 안: 보급 상자 · 통 (포션 · 장비 보충), 화살 구멍(철창), 1칸 폭 계단

사용: python3 gen_unknown_zone.py <출력.schem> [미리보기.png]
"""
import random
import sys

import schem_util

random.seed(77)

W = L = 49
H = 28
GROUND = 1                 # 땅 윗면 높이 (이 위부터 건물)
CX = CZ = 24
blocks = {}
signs = []


def put(x, y, z, b):
    if 0 <= x < W and 0 <= y < H and 0 <= z < L:
        blocks[(x, y, z)] = b if ":" in b else "minecraft:" + b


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


STONE = ["stone_bricks"] * 4 + ["mossy_stone_bricks", "cracked_stone_bricks"]

# ---------------------------------------------------------------- 땅
box(0, 0, 0, W - 1, 0, L - 1, "stone")
for x in range(W):
    for z in range(L):
        put(x, GROUND, z, random.choice(["grass_block"] * 7 + ["coarse_dirt"]))

# ---------------------------------------------------------------- 바깥 돌담 (높이 8 + 총안) · 모서리 탑
for i in range(W):
    for (x, z) in ((i, 0), (i, L - 1), (0, i), (W - 1, i)):
        for y in range(GROUND + 1, GROUND + 9):
            put(x, y, z, random.choice(STONE))
        put(x, GROUND + 9, z, "stone_brick_slab" if i % 2 == 0 else "stone_bricks")
for (tx, tz) in ((0, 0), (W - 5, 0), (0, L - 5), (W - 5, L - 5)):
    box(tx, GROUND + 1, tz, tx + 4, GROUND + 12, tz + 4, "stone_bricks")
    box(tx + 1, GROUND + 1, tz + 1, tx + 3, GROUND + 11, tz + 3, "air")
    box(tx, GROUND + 12, tz, tx + 4, GROUND + 12, tz + 4, "stone_brick_slab")
    put(tx + 2, GROUND + 13, tz + 2, "lantern")

# ---------------------------------------------------------------- 기지(집)
HX0, HX1, HZ0, HZ1 = 14, 34, 12, 28          # 바깥 21 x 17
F1 = GROUND + 1                              # 1층 바닥
F2 = F1 + 5                                  # 2층 바닥
TOP = F2 + 5                                 # 옥상 바닥(지붕)
DOOR_X = CX                                  # 정문 (남쪽, 철문)

box(HX0, GROUND, HZ0, HX1, GROUND, HZ1, "stone_bricks")
box(HX0, F1, HZ0, HX1, F1, HZ1, "spruce_planks")
# 1층 = 돌벽 (공성 방어), 2층 = 나무벽
hollow(HX0, F1 + 1, HZ0, HX1, F2 - 1, HZ1, "stone_bricks")
hollow(HX0, F2 + 1, HZ0, HX1, TOP - 1, HZ1, "spruce_planks")
for (x, z) in ((HX0, HZ0), (HX1, HZ0), (HX0, HZ1), (HX1, HZ1)):
    box(x, F1, z, x, TOP, z, "stripped_spruce_log")
for y in (F2, TOP):
    box(HX0, y, HZ0, HX1, y, HZ0, "stripped_spruce_log")
    box(HX0, y, HZ1, HX1, y, HZ1, "stripped_spruce_log")
    box(HX0, y, HZ0, HX0, y, HZ1, "stripped_spruce_log")
    box(HX1, y, HZ0, HX1, y, HZ1, "stripped_spruce_log")
box(HX0 + 1, F2, HZ0 + 1, HX1 - 1, F2, HZ1 - 1, "spruce_planks")     # 2층 바닥
box(HX0, TOP, HZ0, HX1, TOP, HZ1, "spruce_planks")                    # 옥상 바닥
# 옥상 난간 (돌 총안)
for i in range(HX0, HX1 + 1):
    for z in (HZ0, HZ1):
        put(i, TOP + 1, z, "stone_bricks" if i % 2 == 0 else "stone_brick_slab")
for j in range(HZ0, HZ1 + 1):
    for x in (HX0, HX1):
        put(x, TOP + 1, j, "stone_bricks" if j % 2 == 0 else "stone_brick_slab")
for (x, z) in ((HX0, HZ0), (HX1, HZ0), (HX0, HZ1), (HX1, HZ1)):
    put(x, TOP + 2, z, "lantern")

# ---- 정문: 철문 하나 + 1칸 폭 통로 (거미줄) -- 사이에 두고 대치
put(DOOR_X, F1 + 1, HZ1, "iron_door[facing=south,half=lower,hinge=left,open=false]")
put(DOOR_X, F1 + 2, HZ1, "iron_door[facing=south,half=upper,hinge=left,open=false]")
put(DOOR_X + 1, F1 + 2, HZ1 - 1, "stone_button[face=wall,facing=north]")     # 안쪽에서만 여는 버튼
put(DOOR_X - 1, F1 + 2, HZ1 - 1, "stone_button[face=wall,facing=north]")
for z in range(HZ1 + 1, HZ1 + 6):                                             # 통로 벽 (바깥 5칸)
    for x in (DOOR_X - 1, DOOR_X + 1):
        box(x, GROUND + 1, z, x, GROUND + 5, z, random.choice(STONE))
    put(DOOR_X, GROUND, z, "dirt_path")
for z in (HZ1 + 2, HZ1 + 4):                                                  # 거미줄: 지나가는 속도를 늦춤
    put(DOOR_X, GROUND + 1, z, "cobweb")
    put(DOOR_X, GROUND + 2, z, "cobweb")
for z in (HZ1 + 1, HZ1 + 5):
    put(DOOR_X, GROUND + 5, z, "stone_brick_slab[type=top]")                  # 통로 입구 · 출구 위 (낮은 천장)
put(DOOR_X - 1, GROUND + 6, HZ1 + 5, "lantern")
put(DOOR_X + 1, GROUND + 6, HZ1 + 5, "lantern")

# ---- 안쪽 2차 방어벽: 문을 부수면 또 1칸 틈
box(HX0 + 1, F1 + 1, HZ1 - 4, HX1 - 1, F2 - 1, HZ1 - 4, "stone_bricks")
clear(DOOR_X, F1 + 1, HZ1 - 4, DOOR_X, F1 + 3, HZ1 - 4)
put(DOOR_X, F1 + 4, HZ1 - 4, "iron_bars")                                     # 틈 위는 철창 (위에서 창으로 공격)
put(DOOR_X, F1 + 1, HZ1 - 4, "iron_trapdoor[facing=south,half=bottom,open=false]")   # 바닥 다락문: 반블록 높이 틈
# 화살 구멍 (철창) - 1층 남쪽 벽 + 2층 사방
for x in (HX0 + 3, HX0 + 6, HX1 - 6, HX1 - 3):
    put(x, F1 + 3, HZ1, "iron_bars")
for x in (HX0 + 3, HX0 + 5, HX0 + 7, HX1 - 7, HX1 - 5, HX1 - 3):
    put(x, F2 + 2, HZ1, "iron_bars")
    put(x, F2 + 2, HZ0, "iron_bars")
for z in (HZ0 + 3, HZ0 + 5, HZ1 - 6, HZ1 - 4):
    put(HX0, F2 + 2, z, "iron_bars")
    put(HX1, F2 + 2, z, "iron_bars")

# ---- 동쪽 쪽문 (나무문) + 용암 도랑 위 반블록 외다리
EZ = CZ - 3
put(HX1, F1 + 1, EZ, "spruce_door[facing=east,half=lower,hinge=left,open=false]")
put(HX1, F1 + 2, EZ, "spruce_door[facing=east,half=upper,hinge=left,open=false]")
for x in range(HX1 + 1, HX1 + 5):
    for z in range(EZ - 3, EZ + 4):
        put(x, GROUND, z, "lava")
    put(x, GROUND, EZ, "spruce_planks")
    put(x, GROUND + 1, EZ, "spruce_slab[type=bottom]")     # 한 칸 폭 외다리 (반블록)
for z in range(EZ - 4, EZ + 5):
    put(HX1 + 5, GROUND, z, "stone_bricks")
for x in range(HX1 + 1, HX1 + 5):
    put(x, GROUND, EZ - 4, "stone_bricks")
    put(x, GROUND, EZ + 4, "stone_bricks")

# ---- 서쪽: 물 도랑 + 사다리로 2층 창문
WZ = CZ
for x in range(HX0 - 4, HX0 - 1):
    for z in range(HZ0 + 2, HZ1 - 1):
        put(x, GROUND, z, "water")
for z in range(HZ0 + 1, HZ1):
    put(HX0 - 5, GROUND, z, "stone_bricks")
for x in range(HX0 - 4, HX0 - 1):
    put(x, GROUND, HZ0 + 1, "stone_bricks")
    put(x, GROUND, HZ1 - 1, "stone_bricks")
put(HX0 - 1, GROUND, WZ, "stone_bricks")
for y in range(GROUND + 1, F2 + 2):                      # 사다리 (돌벽에 붙음)
    put(HX0 - 1, y, WZ, "ladder[facing=west]")
clear(HX0, F2 + 1, WZ, HX0, F2 + 2, WZ)                  # 2층 창문 입구 (1x2)

# ---- 북쪽: 1칸 틈 (다락문 창)
put(CX, F1 + 3, HZ0, "iron_trapdoor[facing=south,half=bottom,open=true]")
put(CX, F1 + 2, HZ0, "iron_bars")

# ---- 안쪽: 수비 구역 보급 상자 · 통 · 가구
for x in range(HX0 + 2, HX0 + 9):
    put(x, F1 + 1, HZ0 + 1, "chest[facing=south,type=single]")
for x in range(HX1 - 8, HX1 - 1):
    put(x, F1 + 1, HZ0 + 1, "barrel[facing=up]")
put(CX - 2, F1 + 1, HZ0 + 5, "crafting_table")
put(CX + 2, F1 + 1, HZ0 + 5, "anvil[facing=east]")
put(CX, F1 + 1, HZ0 + 6, "brewing_stand")
for (x, z) in ((CX - 5, HZ0 + 4), (CX + 5, HZ0 + 4), (CX - 5, HZ1 - 6), (CX + 5, HZ1 - 6)):
    box(x, F1 + 1, z, x, F2 - 1, z, "stripped_spruce_log")
for (x, y, z) in ((CX, F2 - 1, CZ - 4), (CX - 6, F2 - 1, CZ - 4), (CX + 6, F2 - 1, CZ - 4), (CX, F2 - 1, HZ1 - 2),
                  (CX, TOP - 1, CZ), (CX - 6, TOP - 1, CZ), (CX + 6, TOP - 1, CZ)):
    put(x, y, z, "lantern[hanging=true]")

# 1칸 폭 계단 (동쪽 벽을 따라 2층으로)
SX = HX1 - 1
for i in range(5):
    z = HZ0 + 9 - i
    put(SX, F1 + 1 + i, z, "spruce_stairs[facing=north]")
    box(SX, F1 + 1, z, SX, F1 + i, z, "spruce_planks")
clear(SX, F2, HZ0 + 5, SX, F2, HZ0 + 9)

# ---- 2층: 수비 스폰 · 침대 · 옥상 사다리
box(CX - 1, F2, CZ - 3, CX + 1, F2, CZ - 1, "polished_andesite")     # 수비 스폰 패드
for x in (HX0 + 3, HX0 + 6, HX1 - 6, HX1 - 3):
    put(x, F2 + 1, HZ0 + 1, "red_bed[facing=south,part=head]")
    put(x, F2 + 1, HZ0 + 2, "red_bed[facing=south,part=foot]")
for y in range(F2 + 1, TOP):                                          # 옥상으로 (사다리 + 철 다락문)
    put(CX - 2, y, HZ0 + 1, "ladder[facing=south]")
put(CX - 2, TOP, HZ0 + 1, "iron_trapdoor[facing=north,half=bottom,open=false]")
for (x, z) in ((HX0 + 2, HZ1 - 2), (HX1 - 2, HZ1 - 2)):
    put(x, F2 + 1, z, "barrel[facing=up]")

# ---------------------------------------------------------------- 마당 (공격 쪽: 남쪽)
for z in range(HZ1 + 6, L - 1):
    for w in (-1, 0, 1):
        put(CX + w, GROUND, z, "dirt_path")


def tree(x, z, h=5):
    box(x, GROUND + 1, z, x, GROUND + h, z, "oak_log")
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            for dy in range(h - 1, h + 2):
                if abs(dx) + abs(dz) + (dy - h + 1) <= 3 and (dx or dz or dy > h):
                    put(x + dx, GROUND + dy, z + dz, "oak_leaves[persistent=true]")


for (x, z) in ((6, 9), (42, 9), (6, 24), (42, 24)):
    tree(x, z, random.choice((5, 6)))
# 엄폐물: 건초 · 통 (공격 쪽)
for (x, z) in ((16, 36), (30, 36), (20, 40), (28, 40), (12, 32), (36, 32), (24, 37)):
    put(x, GROUND + 1, z, "hay_block")
    put(x + 1, GROUND + 1, z, "hay_block")
for (x, z) in ((10, 38), (38, 38), (18, 33), (31, 33), (8, 28), (40, 28)):
    put(x, GROUND + 1, z, "barrel[facing=up]")
    put(x, GROUND + 2, z, "barrel[facing=up]")
for x in range(19, 30):                                               # 통로 앞 낮은 담
    if abs(x - CX) > 2:
        put(x, GROUND + 1, 34, "cobblestone_wall")
for x in range(10, 40, 4):                                            # 북쪽 꽃밭
    put(x, GROUND + 1, 5, random.choice(["poppy", "dandelion", "cornflower", "azure_bluet"]))
box(8, GROUND + 1, 16, 10, GROUND + 1, 18, "stone_bricks")            # 우물
put(9, GROUND + 1, 17, "water")
for (x, z) in ((10, 12), (38, 12), (10, 34), (38, 34), (CX, 38)):     # 마당 조명
    box(x, GROUND + 1, z, x, GROUND + 3, z, "spruce_fence")
    put(x, GROUND + 4, z, "lantern")

# ---------------------------------------------------------------- 스폰 + 표지판
for name, (x, z) in (("공격 A", (6, 40)), ("공격 B", (42, 40))):
    box(x - 1, GROUND, z - 1, x + 1, GROUND, z + 1, "polished_andesite")
    clear(x - 1, GROUND + 1, z - 1, x + 1, GROUND + 3, z + 1)
    sign(x, GROUND + 1, z - 2, ["스폰", name, "미지의 구역", "집전"], 8)
sign(CX + 3, F2 + 1, CZ - 2, ["스폰", "수비", "미지의 구역", "집전"], 8)
sign(CX + 2, GROUND + 1, HZ1 + 8, ["미지의 구역", "집전 (PVP 전용)", "Ace 랭크 이상", ""], 0)

SPAWN = (CX, GROUND + 1, CZ)         # //paste 기준: 마당 한가운데 땅 위
labels = [(6, GROUND + 1, 40, "공격 스폰 A"), (42, GROUND + 1, 40, "공격 스폰 B"), (CX, F2 + 1, CZ - 2, "수비 스폰"),
          (CX, GROUND + 1, HZ1 + 3, "정문 통로 (철문)"), (HX1 + 3, GROUND + 1, EZ, "용암 외다리"),
          (HX0 - 3, GROUND + 1, WZ, "물 도랑 + 사다리"), (CX - 2, TOP + 1, HZ0 + 1, "옥상 (궁수)"), (CX, F1 + 4, HZ0 + 1, "보급 상자")]

blocks = {k: v for k, v in blocks.items() if v != "minecraft:air"}   # 비운 칸은 공기 (저장 · 미리보기에서 제외)

if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "unknown_zone.schem"
    schem_util.write(out, blocks, W, H, L, SPAWN, signs)
    if len(sys.argv) > 2:
        import iso_render
        iso_render.C.update({
            "stone_brick_slab": (122, 121, 122), "polished_andesite": (132, 135, 134), "spruce_stairs": (115, 85, 49),
            "barrel": (134, 100, 58), "crafting_table": (140, 100, 55), "red_bed": (200, 60, 60),
            "hay_block": (200, 170, 40), "oak_log": (109, 85, 50), "oak_leaves": (72, 140, 44), "stone": (125, 125, 125),
            "iron_door": (200, 200, 205), "iron_bars": (150, 155, 160), "cobweb": (235, 235, 235), "lava": (255, 110, 20),
            "chest": (162, 120, 50), "ladder": (150, 115, 60), "iron_trapdoor": (190, 192, 196), "spruce_door": (110, 80, 45),
            "stone_button": (130, 130, 130), "anvil": (60, 60, 65), "brewing_stand": (170, 150, 120), "cobblestone_wall": (120, 120, 120),
        })
        iso_render.render(blocks, W, H, L, labels, sys.argv[2], title="미지의 구역 · 집전 (남동쪽에서)")
        out2 = sys.argv[2].replace(".png", "_back.png")
        iso_render.render(blocks, W, H, L, labels, out2, title="미지의 구역 · 집전 (북서쪽에서)", rot180=True)
        print("preview:", sys.argv[2], out2)
