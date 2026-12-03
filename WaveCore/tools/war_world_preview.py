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
    # 하수구 점선
    for (ax, c, a0, a1, _, _) in m.SEWER:
        pts = [(c, t) if ax == "z" else (t, c) for t in range(a0, a1 + 1)]
        for i in range(0, len(pts) - 3, 6):
            (x0, z0), (x1, z1) = pts[i], pts[i + 3]
            dr.line([(x0 * scale + 1, z0 * scale + 1), (x1 * scale + 1, z1 * scale + 1)], fill=(40, 230, 255, 255), width=4)
    font = ImageFont.truetype(FONT, 15)
    for (x, z, text) in m.labels + [(120, 380, "지하 하수구 (점선)")]:
        tw = dr.textlength(text, font=font)
        px, pz = x * scale, z * scale
        dr.rounded_rectangle([px - tw / 2 - 7, pz - 13, px + tw / 2 + 7, pz + 13], radius=6, fill=(18, 22, 32, 215), outline=(255, 214, 74, 255), width=2)
        dr.text((px - tw / 2, pz - 10), text, font=font, fill=(255, 236, 170))
    big = ImageFont.truetype(FONT, 22)
    canvas = Image.new("RGB", (img.width, img.height + 44), (18, 22, 32))
    canvas.paste(img, (0, 44))
    ImageDraw.Draw(canvas).text((14, 9), "집전 전용 월드 400 × 400 (위에서 본 모습 · 위쪽이 북쪽)", font=big, fill=(255, 236, 170))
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
    G = m.G
    outs = [topdown(m, os.path.join(outdir, "war_world_map.png"))]
    outs.append(iso(m, os.path.join(outdir, "war_center.png"), 136, 136, 263, 263,
                    labels=[(200, G + 12, 200, "깃대 · 금 고리"), (144, G + 18, 144, "망루"), (170, G + 1, 156, "물웅덩이")],
                    title="중앙 핫플레이스 (120×120)", s=9))
    outs.append(iso(m, os.path.join(outdir, "war_team_a.png"), 4, 59, 99, 150,
                    labels=[(51, G + 10, 104, "A팀 깃대")], title="A 집터 (집 4채)", s=11))
    hx, hz = 19, 76
    outs.append(iso(m, os.path.join(outdir, "war_house.png"), hx - 3, hz - 3, hx + 24, hz + 18,
                    labels=[(hx + 10, G + 3, hz + 15, "철문 (안쪽 버튼)"), (hx + 1, G + 24, hz + 7, "팀 깃발")],
                    title="중세 팀 집 (21×15, 2층)", s=22, scale=0.8))
    outs.append(iso(m, os.path.join(outdir, "war_house_1f.png"), hx - 1, hz - 1, hx + 21, hz + 15, y1=G + 4,
                    labels=[(hx + 4, G + 1, hz + 1, "보급 상자"), (hx + 1, G + 4, hz + 9, "1칸 계단"), (hx + 10, G + 2, hz + 14, "철문")],
                    title="팀 집 1층 (허리 위로 자름)", s=22, scale=0.8))
    outs.append(iso(m, os.path.join(outdir, "war_house_2f.png"), hx - 1, hz - 1, hx + 21, hz + 15, y1=G + 9,
                    labels=[(hx + 16, G + 7, hz + 4, "침대 4개"), (hx + 4, G + 7, hz + 1, "상자"), (hx + 2, G + 7, hz + 10, "계단 구멍")],
                    title="팀 집 2층 (지붕 뺌)", s=22, scale=0.8))
    outs.append(iso(m, os.path.join(outdir, "war_pit.png"), 2, 162, 98, 238, y0=0,
                    labels=[(60, G + 1, 166, "경사로"), (45, 6, 225, "하수구 출구"), (50, 6, 199, "바닥 (-12칸)")],
                    title="구덩이 전투장 (8~12칸 아래 · 계단식)", s=10))
    outs.append(iso(m, os.path.join(outdir, "war_farm.png"), 304, 164, 396, 240,
                    labels=[(350, G + 6, 199, "제단"), (345, G + 1, 226, "하수구 입구")], title="희귀 파밍 · 희귀 자원 생성소", s=11))
    outs.append(iso(m, os.path.join(outdir, "war_ruins.png"), 134, 300, 266, 362,
                    labels=[(203, G + 1, 318, "하수구 입구"), (238, G + 14, 342, "무너진 탑")], title="폐허 · 소규모 전투", s=9))
    outs.append(iso(m, os.path.join(outdir, "war_spawn.png"), 116, 0, 284, 62,
                    labels=[(147, G + 7, 25, "수리소"), (253, G + 7, 25, "상점"), (200, G + 11, 52, "입장"), (200, G + 5, 28, "분수")],
                    title="안전 스폰 (PVP 금지)", s=9))
    outs.append(iso(m, os.path.join(outdir, "war_sewer.png"), 150, 300, 250, 382, y0=1, y1=m.FL + 2,
                    labels=[(200, m.FL + 1, 376, "본선 (남쪽)"), (203, m.FL + 3, 324, "폐허 계단"), (200, m.FL + 1, 300, "중앙 지선")],
                    title="지하 하수구 (허리 높이로 자른 단면)", s=12))
    for o in outs:
        print("preview:", o)
    return outs
