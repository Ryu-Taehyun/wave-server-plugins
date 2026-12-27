"""
러시안 룰렛 방 스케매틱 생성기 - 리볼버 탄창 모양의 둥근 지하 도박장
- 기준점(Offset): 탁자 남쪽 4칸의 금박 흑암 바닥 위. 거기 서서 //paste 한 뒤 그 자리에서 /wave setwarp roulette
- 자리는 RouletteModule.seat 와 같은 값: 기준점에서 북쪽 4칸, 서쪽 · 동쪽 2칸 (그래서 //rotate 하면 안 됨)
- 바닥의 원 6개 = 탄창 6칸, 하나만 빨강 (장전된 칸). 문 없이 막힌 방, 물 · 상자 · 틈 없음 (아이템을 잃지 않게)

사용: python3 gen_roulette.py <출력.schem> [미리보기.png]
"""
import math
import random
import sys

import schem_util

random.seed(6)
W = L = 27
H = 11
C = 13
R = 11
FLOOR = 1
ROOF = H - 1
blocks = {}


def put(x, y, z, b):
    blocks[(x, y, z)] = "minecraft:" + b


def dist(x, z):
    return math.hypot(x - C, z - C)


# 바닥 · 벽 · 천장 (벽 두께 1.5칸)
for x in range(W):
    for z in range(L):
        d = dist(x, z)
        if d > R + 1.5:
            continue
        put(x, 0, z, "deepslate")
        put(x, ROOF, z, "deepslate_tiles")
        if d > R:
            for y in range(FLOOR, ROOF):
                put(x, y, z, "polished_blackstone_bricks" if y in (FLOOR, ROOF - 1) else random.choice(["deepslate_bricks"] * 5 + ["cracked_deepslate_bricks"]))
        else:
            put(x, FLOOR, z, "polished_blackstone" if d < 9.5 else "dark_oak_planks")
            put(x, ROOF - 1, z, "dark_oak_planks" if d > 9.5 else "air")

# 탄창 6칸 (하나만 장전), 가운데 불빛
for k in range(6):
    a = math.radians(60 * k)
    cx, cz = C + 7 * math.cos(a), C + 7 * math.sin(a)
    loaded = k == 5
    for x in range(W):
        for z in range(L):
            d = math.hypot(x - cx, z - cz)
            if d <= 2.3:
                put(x, FLOOR, z, "red_nether_bricks" if loaded else "smooth_stone")
            if d <= 1.3:
                put(x, FLOOR, z, "red_concrete" if loaded else "gray_concrete")
    put(round(cx), FLOOR, round(cz), "shroomlight" if loaded else "ochre_froglight")

# 벽 기둥 + 등불
for k in range(12):
    a = math.radians(30 * k + 15)
    x, z = round(C + 10.4 * math.cos(a)), round(C + 10.4 * math.sin(a))
    for y in range(FLOOR + 1, ROOF):
        put(x, y, z, "stripped_dark_oak_log[axis=y]")
    x, z = round(C + 9.2 * math.cos(a)), round(C + 9.2 * math.sin(a))
    if (x, FLOOR + 1, z) not in blocks:
        put(x, ROOF - 1, z, "dark_oak_planks")
        put(x, ROOF - 2, z, "lantern[hanging=true]")

# 탁자 3x3 + 촛불, 위에 매단 등
for x in range(C - 1, C + 2):
    for z in range(C - 1, C + 2):
        put(x, FLOOR + 1, z, "red_wool" if (x, z) == (C, C) else "dark_oak_planks")
put(C, FLOOR + 2, C, "red_candle[candles=3,lit=true]")
for y in (ROOF - 1, ROOF - 2, ROOF - 3):
    put(C, y, C, "dark_oak_fence")
put(C, ROOF - 4, C, "lantern[hanging=true]")

# 자리 표시 (마주 봄) · 기준점
for x in (C - 2, C + 2):
    put(x, FLOOR, C, "crimson_planks")
put(C, FLOOR, C + 4, "gilded_blackstone")

# 북쪽 벽 규칙 표지판
signs = [(C, FLOOR + 3, C - R, ["러시안 룰렛", "확률은 1/6", "지면 아이템을", "잃습니다"], 0, "red")]
put(C, FLOOR + 3, C - R, "dark_oak_wall_sign[facing=south]")

# 자체 검사: 자리 · 기준점은 단단한 바닥 + 빈 두 칸, 방은 빈틈없이 막힘
AIR = (None, "minecraft:air")
for x, z in ((C - 2, C), (C + 2, C), (C, C + 4)):
    assert blocks[(x, FLOOR, z)] not in AIR and all(blocks.get((x, FLOOR + i, z)) in AIR for i in (1, 2)), (x, z)
seen, todo = set(), [(C, FLOOR + 1, C + 4)]
while todo:
    q = todo.pop()
    if q in seen or blocks.get(q) not in AIR:
        continue
    assert 0 < q[0] < W - 1 and 0 < q[1] < H - 1 and 0 < q[2] < L - 1, f"방이 뚫림 {q}"
    seen.add(q)
    todo += [(q[0] + dx, q[1] + dy, q[2] + dz) for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))]
assert (C, FLOOR + 3, C - R + 1) in seen and blocks[(C, FLOOR + 3, C - R - 1)] not in AIR, "표지판 뒤에 벽이 있어야 함"

schem_util.write(sys.argv[1], blocks, W, H, L, (C, FLOOR + 1, C + 4), signs)

if len(sys.argv) > 2:
    import iso_render
    iso_render.C.update({
        "deepslate": (80, 80, 82), "deepslate_bricks": (70, 70, 71), "cracked_deepslate_bricks": (64, 64, 65),
        "polished_blackstone_bricks": (48, 42, 49), "polished_blackstone": (53, 48, 56), "gilded_blackstone": (190, 140, 50),
        "red_concrete": (142, 33, 33), "gray_concrete": (55, 58, 62), "shroomlight": (240, 146, 70), "ochre_froglight": (250, 235, 170),
        "stripped_dark_oak_log": (96, 76, 50), "red_wool": (161, 39, 35), "red_candle": (255, 120, 60), "dark_oak_fence": (66, 43, 20),
        "crimson_planks": (101, 48, 70), "dark_oak_wall_sign": (66, 43, 20),
    })
    iso_render.GLOW.update({"shroomlight", "ochre_froglight", "red_candle"})
    iso_render.SMALL.update({"red_candle": (0.15, 0.4, 0), "dark_oak_fence": (0.12, 1.0, 0), "dark_oak_wall_sign": (0.45, 0.5, 0.25)})
    # 천장 · 앞쪽 벽을 걷어내고 안을 보이게
    cut = {p: b for p, b in blocks.items() if b != "minecraft:air" and p[1] < ROOF - 1
           and not (p[1] > FLOOR and dist(p[0], p[2]) > 9.7 and p[0] + p[2] > 2 * C - 2)}
    iso_render.render(cut, W, H, L, [(C - 2, FLOOR + 3, C, "신청한 사람"), (C + 2, FLOOR + 3, C, "수락한 사람"), (C, FLOOR + 1, C + 4, "/wave setwarp roulette")],
                      sys.argv[2], title="러시안 룰렛 방", scale=1)
