"""gen_war_world 미리보기: 위에서 본 지도 + 구역별 아이소메트릭"""
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFont

import iso_render

FONT = "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc"
EXTRA = {
    "cyan_terracotta": (87, 91, 91), "light_blue_terracotta": (113, 108, 138), "yellow_terracotta": (186, 133, 35),
    "white_terracotta": (210, 178, 161), "yellow_concrete": (241, 175, 21), "red_concrete": (142, 33, 33),
    "blue_concrete": (45, 47, 143), "lime_concrete": (94, 169, 24), "light_gray_concrete": (125, 125, 115),
    "quartz_bricks": (234, 229, 221), "cyan_wool": (21, 137, 145), "red_wool": (161, 39, 34), "blue_wool": (53, 57, 157),
    "mud_bricks": (137, 104, 79), "packed_mud": (142, 106, 79), "dark_oak_fence": (66, 43, 20), "cobblestone": (127, 127, 127),
    "mossy_cobblestone": (110, 118, 94), "gravel": (131, 127, 126), "stripped_dark_oak_log": (96, 76, 49),
    "iron_door": (200, 200, 205), "iron_bars": (150, 155, 160), "stone_button": (130, 130, 130), "spruce_door": (110, 80, 45),
    "furnace": (110, 110, 110), "anvil": (60, 60, 65), "grindstone": (140, 140, 140), "smithing_table": (60, 40, 40),
    "crafting_table": (140, 100, 55), "campfire": (230, 140, 40), "polished_blackstone_bricks": (48, 42, 49),
    "cracked_polished_blackstone_bricks": (44, 37, 43), "blackstone": (42, 36, 41), "polished_blackstone": (53, 48, 56),
    "chiseled_polished_blackstone": (60, 54, 62), "purpur_block": (169, 125, 169), "purpur_pillar": (171, 129, 171),
    "cobweb": (235, 235, 235), "scaffolding": (170, 132, 73), "ladder": (150, 115, 60), "dirt": (134, 96, 67),
    "dark_oak_leaves": (58, 104, 30), "spruce_leaves": (52, 88, 56), "spruce_log": (58, 37, 16), "podzol": (91, 63, 24),
    "hay_block": (200, 170, 40), "green_wool": (84, 109, 27), "red_wool": (161, 39, 34), "light_blue_concrete": (36, 137, 199),
    "red_bed": (160, 40, 40), "blue_bed": (50, 60, 160), "lime_bed": (100, 170, 30), "yellow_bed": (230, 190, 40),
}
for k, v in EXTRA.items():
    iso_render.C.setdefault(k, v)
WOOL = {c: iso_render.C.get(f"{c}_wool") for c in ("red", "blue", "lime", "yellow", "white", "cyan", "orange", "purple")}
iso_render.SMALL.update({"stone_brick_wall": (0.25, 1.0, 0), "cobblestone_wall": (0.25, 1.0, 0), "mossy_cobblestone_wall": (0.25, 1.0, 0),
                         "dark_oak_fence": (0.12, 1.0, 0), "iron_bars": (0.08, 1.0, 0), "ladder": (0.45, 1.0, 0),
                         "campfire": (0.45, 0.4, 0), "stone_button": (0.12, 0.15, 0), "end_rod": (0.06, 1.0, 0)})
iso_render.HALF.update({"cobblestone_slab": 0.5, "deepslate_tile_slab": 0.5, "spruce_slab": 0.5, "red_carpet": 0.07,
                        "blue_carpet": 0.07, "lime_carpet": 0.07, "yellow_carpet": 0.07, "red_bed": 0.56, "blue_bed": 0.56,
                        "lime_bed": 0.56, "yellow_bed": 0.56, "dirt_path": 0.94})


def color(n):
    C = iso_render.C
    if n in C:
        return C[n]
    for suf in ("_concrete", "_bed", "_carpet", "_wall_banner"):     # 색 이름 + 블록 → 그 색 양털
        if n.endswith(suf) and n[: -len(suf)] + "_wool" in C:
            C[n] = C[n[: -len(suf)] + "_wool"]
            return C[n]
    for suf in ("_stairs", "_slab", "_wall_banner", "_banner", "_carpet", "_wall"):
        if n.endswith(suf):
            b = n[: -len(suf)]
            for cand in (b, b + "s", b + "_block", b + "_wool", b.replace("brick", "bricks")):
                if cand in C:
                    C[n] = C[cand]
                    return C[n]
    return (200, 0, 200)


def topdown(m, out, scale=2):
    A, PAL, H = m.A, m.PAL, m.H
    names = [p.split(":")[1].split("[")[0] for p in PAL]
    lut = np.array([color(n) if n != "air" else (0, 0, 0) for n in names], float)
    nz = A != 0
    for sm in ("short_grass", "poppy", "dandelion", "cornflower", "azure_bluet", "oxeye_daisy"):
        if "minecraft:" + sm in m.PI:
            nz &= A != m.PI["minecraft:" + sm]
    idx = nz[::-1].argmax(axis=0)
    top = H - 1 - idx
    zz, xx = np.indices(top.shape)
    rgb = lut[A[top, zz, xx]]
    hh = top.astype(float)
    sh = np.clip(1 + 0.07 * (hh - np.roll(hh, 1, axis=1)) + 0.05 * (hh - np.roll(hh, 1, axis=0)), 0.6, 1.35)
    sh *= 0.82 + 0.18 * np.clip((hh - 4) / (m.G - 4), 0, 1.4)
    rgb = np.clip(rgb * sh[..., None], 0, 255).astype(np.uint8)
    img = Image.fromarray(rgb).resize((m.W * scale, m.L * scale), Image.NEAREST)
    dr = ImageDraw.Draw(img, "RGBA")
    font = ImageFont.truetype(FONT, 15)
    for (x, z, text) in m.labels:
        tw = dr.textlength(text, font=font)
        px, pz = x * scale, z * scale
        dr.rounded_rectangle([px - tw / 2 - 7, pz - 13, px + tw / 2 + 7, pz + 13], radius=6, fill=(18, 22, 32, 215), outline=(255, 214, 74, 255), width=2)
        dr.text((px - tw / 2, pz - 10), text, font=font, fill=(255, 236, 170))
    big = ImageFont.truetype(FONT, 22)
    canvas = Image.new("RGB", (img.width, img.height + 44), (18, 22, 32))
    canvas.paste(img, (0, 44))
    ImageDraw.Draw(canvas).text((14, 9), f"집전 전용 월드 {m.W} × {m.L} (위에서 본 모습 · 위쪽이 북쪽)", font=big, fill=(255, 236, 170))
    canvas.save(out)
    return out


def iso(m, out, x0, z0, x1, z1, y0=None, y1=None, labels=(), title="", s=10, scale=1.0):
    A = m.A
    y0 = m.G - 4 if y0 is None else y0
    y1 = m.H - 1 if y1 is None else y1
    sub = A[y0:y1 + 1, z0:z1 + 1, x0:x1 + 1]
    solid = sub != 0
    # 보이는 면(위 · 동 · 남) 쪽 바깥은 공기로, 나머지 바깥은 막힘으로
    pad = np.pad(solid, ((1, 1), (1, 1), (1, 1)), constant_values=True)
    pad[-1], pad[:, -1], pad[:, :, -1] = False, False, False
    exposed = solid & ~(pad[2:, 1:-1, 1:-1] & pad[:-2, 1:-1, 1:-1] & pad[1:-1, 2:, 1:-1] & pad[1:-1, :-2, 1:-1]
                        & pad[1:-1, 1:-1, 2:] & pad[1:-1, 1:-1, :-2])
    blocks = {}
    for (y, z, x) in np.argwhere(exposed):
        st = m.PAL[sub[y, z, x]]
        color(st.split(":")[1].split("[")[0])
        blocks[(int(x), int(y), int(z))] = st
    lab = [(x - x0, y - y0, z - z0, t) for (x, y, z, t) in labels]
    iso_render.render(blocks, x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1, lab, out, title=title, s=s, scale=scale)
    return out


def make(m, outdir):
    os.makedirs(outdir, exist_ok=True)
    G, MX, MZ = m.G, m.MX, m.MZ
    outs = [topdown(m, os.path.join(outdir, "war_world_map.png"), scale=2)]

    def shot(name, *a, **k):
        outs.append(iso(m, os.path.join(outdir, name), *a, **k))

    shot("war_center.png", 171, 216, 328, 373, title="중앙 핫플레이스 · 대규모 집전장 (150×150)", s=8,
         labels=[(MX, G + 12, MZ, "깃대 · 금 고리"), (180, G + 18, 225, "망루"), (212, G + 1, 233, "물웅덩이")])
    shot("war_spawn.png", 170, 6, 331, 64, title="안전 스폰 (상점 · 수리 · 창고, PVP 금지)", s=9,
         labels=[(197, G + 7, 29, "수리"), (MX, G + 7, 19, "창고"), (303, G + 7, 29, "상점"), (MX, G + 11, 54, "입장")])
    shot("war_team.png", 15, 16, 64, 76, title="팀집 1 (담장 마당 + 25×19 집)", s=14,
         labels=[(40, G + 6, 72, "대문"), (28, G + 25, 47, "팀 깃발")])
    hx, hz = 28, 38
    shot("war_team_1f.png", hx - 1, hz - 1, hx + 25, hz + 19, y1=G + 4, title="팀집 1층 (허리 위로 자름)", s=18, scale=0.8,
         labels=[(hx + 5, G + 1, hz + 1, "보급 상자 6개"), (hx + 1, G + 4, hz + 13, "1칸 계단"), (hx + 12, G + 2, hz + 18, "철문")])
    shot("war_team_2f.png", hx - 1, hz - 1, hx + 25, hz + 19, y1=G + 9, title="팀집 2층 (지붕 뺌)", s=18, scale=0.8,
         labels=[(hx + 20, G + 7, hz + 7, "침대 6개"), (hx + 2, G + 7, hz + 12, "계단 구멍")])
    shot("war_pzone.png", 10, 120, 130, 242, y0=m.G - m.PD - 3, title="개인집 A구역 (8채, 바닥 Y -6)", s=8,
         labels=[(18, G - 2, 181, "경사로"), (70, G - 5, 181, "가운데 마당")])
    shot("war_phouse.png", 48, 124, 64, 142, y0=m.G - m.PD - 2, title="개인집 (13×11, 2층)", s=22, scale=0.8,
         labels=[(56, G + 3, 139, "철문")])
    shot("war_field.png", 159, 82, 342, 208, title="북부 평야 필드 (대규모 개방형 교전)", s=7)
    shot("war_forest.png", 159, 388, 342, 500, title="남부 숲 필드 (기습 · 추격전)", s=7)
    shot("war_ruins.png", 11, 249, 129, 348, title="서부 폐허", s=9, labels=[(40, G + 14, 325, "무너진 탑")])
    shot("war_pit.png", 189, 516, 311, 582, y0=0, title="구덩이 집전장 (Y -12 · 계단식)", s=9,
         labels=[(MX, G + 1, 521, "경사로"), (MX, 5, 552, "바닥 (-12칸)")])
    for o in outs:
        print("preview:", o)
    return outs
