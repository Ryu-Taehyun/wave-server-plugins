"""
심연의 균열 (레이드 경기장) 스케매틱 생성기
- 출력: Sponge Schematic v2 (.schem), WorldEdit / FAWE 의 //schem load 로 불러온다.
- 기준점(Offset): 경기장 중앙 바닥 윗면. //paste 하면 서 있던 자리에 중앙이 온다.
- 닫힌 돔(벽 + 천장): 몹 · 플레이어가 못 빠져나가고, 바닥 · 벽 · 천장 조명으로 자연 스폰 없음
- 레이드 몹은 중앙에서 5~8칸 거리에 스폰 → 반경 10칸 안은 평평하게 비워 둠

사용: python3 gen_raid_rift.py <출력.schem> [미리보기.png]
"""
import math
import random
import sys

from schem_util import write

random.seed(2026)

R = 24                 # 안쪽 반지름
WALL = 2               # 벽 두께
W = L = (R + WALL) * 2 + 1   # 53
H = 20
C = R + WALL           # 중심 x, z
FLOOR = 3              # 바닥 블록 높이 (그 위 y=4 에 선다)
ROOF = 17              # 천장 시작 높이 (바닥 위 13칸, 파괴수 · 위더 스켈레톤도 충분)

blocks = {}


def put(x, y, z, b):
    if 0 <= x < W and 0 <= y < H and 0 <= z < L:
        blocks[(x, y, z)] = "minecraft:" + b


def dist(x, z):
    return math.hypot(x - C, z - C)


def ang(x, z):
    return math.atan2(z - C, x - C)


STONE = ["deepslate_tiles", "deepslate_tiles", "polished_deepslate", "cracked_deepslate_tiles"]
WALLB = ["deepslate_bricks", "deepslate_bricks", "cracked_deepslate_bricks", "polished_blackstone_bricks", "tuff_bricks"]

# ---------------------------------------------------------------- 기초 + 바닥
for x in range(W):
    for z in range(L):
        d = dist(x, z)
        if d > R + WALL + 0.5:
            continue
        for y in range(FLOOR):
            put(x, y, z, "deepslate" if y else "blackstone")
        if d <= 2.5:
            b = "crying_obsidian"                       # 균열 중심
        elif abs(d - 6.5) < 0.5 or abs(d - 15.5) < 0.5:
            b = "purpur_block"                          # 스폰 고리 · 바깥 고리
        elif abs(d - 11) < 0.5 and int((ang(x, z) + math.pi) / (math.pi / 12)) % 2 == 0:
            b = "amethyst_block"
        elif d < 4.5:
            b = "obsidian"
        else:
            b = random.choice(STONE)
        put(x, FLOOR, z, b)

# 바닥 조명 (7칸 간격 격자, 바닥과 같은 높이라 걸려 넘어지지 않음)
for x in range(W):
    for z in range(L):
        if (x - C) % 7 == 0 and (z - C) % 7 == 0 and 3.5 < dist(x, z) < R - 0.5:
            put(x, FLOOR, z, "pearlescent_froglight")

# 균열 중심에서 뻗는 금 (바닥과 같은 높이)
for k in range(5):
    a = k * math.tau / 5 + random.uniform(-0.2, 0.2)
    for i in range(3, 13):
        a += random.uniform(-0.15, 0.15)
        x, z = round(C + math.cos(a) * i), round(C + math.sin(a) * i)
        put(x, FLOOR, z, "crying_obsidian" if i < 9 else "obsidian")

# ---------------------------------------------------------------- 벽 + 천장 (돔)
for x in range(W):
    for z in range(L):
        d = dist(x, z)
        if R + 0.5 < d <= R + WALL + 0.5:
            for y in range(FLOOR + 1, ROOF):
                b = random.choice(WALLB)
                if y in (FLOOR + 1, ROOF - 1):
                    b = "polished_blackstone"
                put(x, y, z, b)
        if d <= R + WALL + 0.5:
            # 가장자리일수록 낮은 아치형 천장 (안쪽 13칸 → 벽 쪽 10칸)
            low = ROOF - (2 if d > R - 4 else 1 if d > R - 9 else 0)
            for y in range(low, H):
                put(x, y, z, "deepslate_tiles" if y == low else "deepslate")

# 벽 안쪽 조명 + 자수정 결정 (12방향)
for k in range(12):
    a = k * math.tau / 12
    x, z = round(C + math.cos(a) * (R + 1)), round(C + math.sin(a) * (R + 1))
    for y in (FLOOR + 3, FLOOR + 8):
        put(x, y, z, "pearlescent_froglight")
    put(x, FLOOR + 4, z, "crying_obsidian")

# 천장 조명 + 균열(우는 흑요석) + 매달린 엔드 막대
for x in range(W):
    for z in range(L):
        d = dist(x, z)
        if d <= R and (x - C) % 6 == 3 and (z - C) % 6 == 3:
            low = ROOF - (2 if d > R - 4 else 1 if d > R - 9 else 0)
            put(x, low, z, "ochre_froglight" if d > 12 else "pearlescent_froglight")
for k in range(4):
    a = k * math.tau / 4 + 0.4
    for i in range(0, 12):
        a += random.uniform(-0.2, 0.2)
        x, z = round(C + math.cos(a) * i), round(C + math.sin(a) * i)
        put(x, ROOF, z, "crying_obsidian")
for k in range(8):
    a = k * math.tau / 8
    x, z = round(C + math.cos(a) * 4), round(C + math.sin(a) * 4)
    put(x, ROOF - 1, z, "end_rod[facing=down]")

# ---------------------------------------------------------------- 기둥 (엄폐물, 반경 17)
for k in range(6):
    a = k * math.tau / 6 + math.pi / 6
    px, pz = C + math.cos(a) * 17, C + math.sin(a) * 17
    for x in range(round(px) - 2, round(px) + 3):
        for z in range(round(pz) - 2, round(pz) + 3):
            dd = math.hypot(x - px, z - pz)
            if dd <= 1.6:
                for y in range(FLOOR + 1, ROOF):
                    put(x, y, z, "polished_blackstone_bricks" if (y - FLOOR) % 4 else "chiseled_polished_blackstone")
            elif dd <= 2.3:
                put(x, FLOOR + 1, z, "polished_blackstone_slab[type=bottom]")
    # 기둥 위 · 옆 자수정
    for (dx, dz) in ((2, 0), (-2, 0), (0, 2), (0, -2)):
        x, z = round(px) + dx, round(pz) + dz
        if math.hypot(x - px, z - pz) > 1.6 and (x, FLOOR + 6, z) not in blocks:
            f = {(2, 0): "east", (-2, 0): "west", (0, 2): "south", (0, -2): "north"}[(dx, dz)]
            put(x, FLOOR + 6, z, f"amethyst_cluster[facing={f}]")

# 중앙 둘레 자수정 싹 (스폰 고리 밖, 걸리지 않는 작은 장식)
for k in range(10):
    a = k * math.tau / 10 + 0.15
    x, z = round(C + math.cos(a) * 9.5), round(C + math.sin(a) * 9.5)
    put(x, FLOOR + 1, z, "small_amethyst_bud[facing=up]")

out = sys.argv[1] if len(sys.argv) > 1 else "raid_rift.schem"
rel = {(x, y, z): b for (x, y, z), b in blocks.items()}
write(out, rel, W, H, L, (C, FLOOR + 1, C), data_version=3955)

if len(sys.argv) > 2:
    import iso_render
    iso_render.C.update({
        "deepslate": (80, 80, 82), "blackstone": (42, 36, 41), "deepslate_tiles": (54, 54, 55), "polished_deepslate": (72, 72, 73),
        "cracked_deepslate_tiles": (52, 52, 53), "deepslate_bricks": (70, 70, 71), "cracked_deepslate_bricks": (64, 64, 65),
        "polished_blackstone_bricks": (48, 42, 49), "polished_blackstone": (53, 48, 56), "chiseled_polished_blackstone": (54, 49, 57),
        "polished_blackstone_slab": (53, 48, 56), "tuff_bricks": (98, 102, 95), "purpur_block": (169, 125, 169), "obsidian": (15, 10, 24),
        "pearlescent_froglight": (230, 200, 230), "ochre_froglight": (250, 235, 170), "small_amethyst_bud": (200, 150, 240),
    })
    iso_render.GLOW.update({"pearlescent_froglight", "ochre_froglight", "crying_obsidian", "end_rod"})
    iso_render.SMALL.setdefault("small_amethyst_bud", (0.2, 0.3, False))
    iso_render.HALF["polished_blackstone_slab"] = 0.5
    # 천장 · 앞쪽 벽을 걷어내고 안을 보이게
    cut = {p: b for p, b in rel.items() if p[1] < ROOF - 2 and not (p[1] > FLOOR and (p[0] > C + 8 or p[2] > C + 8) and dist(p[0], p[2]) > R + 0.5)}
    iso_render.render(cut, W, H, L, [(C, FLOOR + 2, C, "/wave setwarp raid")], sys.argv[2], title="심연의 균열 (레이드 경기장)")
