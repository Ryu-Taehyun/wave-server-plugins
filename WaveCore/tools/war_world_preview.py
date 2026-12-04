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
    "azalea_leaves": (90, 120, 40), "birch_planks": (196, 179, 123), "brewing_stand": (170, 150, 120), "bricks": (150, 97, 83),
    "light_blue_stained_glass_pane": (120, 190, 235), "lily_pad": (32, 128, 48), "smooth_sandstone": (223, 214, 170),
    "red_bed": (160, 40, 40), "blue_bed": (50, 60, 160), "lime_bed": (100, 170, 30), "yellow_bed": (230, 190, 40),
}
for k, v in EXTRA.items():
    iso_render.C.setdefault(k, v)
WOOL = {c: iso_render.C.get(f"{c}_wool") for c in ("red", "blue", "lime", "yellow", "white", "cyan", "orange", "purple")}
iso_render.SMALL.update({"stone_brick_wall": (0.25, 1.0, 0), "cobblestone_wall": (0.25, 1.0, 0), "mossy_cobblestone_wall": (0.25, 1.0, 0),
                         "dark_oak_fence": (0.12, 1.0, 0), "iron_bars": (0.08, 1.0, 0), "ladder": (0.45, 1.0, 0),
                         "campfire": (0.45, 0.4, 0), "lily_pad": (0.45, 0.06, 0), "brewing_stand": (0.3, 0.8, 0), "stone_button": (0.12, 0.15, 0), "end_rod": (0.06, 1.0, 0)})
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
    for (x0, z0), (x1, z1) in m.TUNNELS:          # 지하 하수구 점선
        n = int(np.hypot(x1 - x0, z1 - z0) // 4)
        for i in range(0, n, 2):
            a, b = i / n, (i + 1) / n
            dr.line([((x0 + (x1 - x0) * a) * scale, (z0 + (z1 - z0) * a) * scale),
                     ((x0 + (x1 - x0) * b) * scale, (z0 + (z1 - z0) * b) * scale)], fill=(90, 220, 235, 255), width=4)
    font = ImageFont.truetype(FONT, 15)
    for (x, z, text) in m.labels + [(m.MX + 80, m.NODES["C"][1] + 10, "지하로 (점선)")]:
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
    G, MX, MZ, FY, SF = m.G, m.MX, m.MZ, m.FY, m.SF
    outs = [topdown(m, os.path.join(outdir, "war_world_map.png"), scale=2)]

    def shot(name, *a, **k):
        outs.append(iso(m, os.path.join(outdir, name), *a, **k))

    shot("war_center.png", m.CX0 - 4, m.CZ0 - 4, m.CX1 + 4, m.CZ1 + 4, title="메인 집전장 · 핫플레이스 (120×120)", s=7,
         labels=[(MX, G + 12, MZ, "깃대 · 금 고리"), (m.CX0 + 5, G + 18, m.CZ0 + 5, "망루")])
    shot("war_spawn.png", m.SX0 - 4, 4, m.SX1 + 4, 64, title="안전 스폰 (상점 · 수리 · 창고, PVP 금지)", s=9,
         labels=[(MX - 36, G + 7, 27, "수리"), (MX, G + 7, 17, "창고"), (MX + 36, G + 7, 27, "상점"), (MX, G + 11, 52, "입장")])
    x0, z0 = m.SLOT_X[0], 6                        # T1 마당
    hx, hz = x0 + 14 - m.TW // 2, z0 + 6
    shot("war_team.png", x0 - 2, z0 - 2, x0 + 31, z0 + 38, title="T1 대형 팀집 (옥상 +12)", s=13,
         labels=[(x0 + 14, G + 13, hz + 2, "옥상 (+12)"), (x0 + 14, G + 5, z0 + 35, "대문")])
    x1 = m.SLOT_X[1]
    shot("war_team_normal.png", x1 - 2, z0 - 2, x1 + 31, z0 + 38, title="T2 일반 팀집 (옥상 +9)", s=13,
         labels=[(x1 + 14, G + 10, hz + 2, "옥상 (+9)")])
    for (nm, y1, t) in (("1f", G + 3, "1층 (큰 상자 4개 · 통 · 모루)"), ("2f", G + 7, "2층 (카펫 · 빈 공간)"), ("3f", G + 11, "3층 (상자 · 양조 · 마법부여)")):
        shot(f"war_team_{nm}.png", hx - 1, hz - 1, hx + 25, hz + 19, y1=y1, title=f"대형 팀집 {t}", s=18, scale=0.8)
    _, ax0, az0, ax1, az1 = m.PZONES[0]
    nx, nz = m.NODES["A"]
    hx = nx - 26                                   # A-1 개인집
    shot("war_pzone.png", ax0 - 4, az0 - 4, ax1 + 4, az1 + 4, y0=SF - 1, title="반지하 개인집 A구역 (바닥 -6 · 지붕 -1)", s=8,
         labels=[(nx, SF + 1, nz, "구덩이 (-12, 하수구)"), (nx, G, az0 + 9, "북쪽 계단"), (ax0 + 1, G, nz, "서쪽 계단"), (hx + 4, FY + 3, az0 + 8, "옹벽 속 집")])
    shot("war_section.png", ax0 - 4, az0 - 4, ax1 + 4, nz, y0=0, title="반지하 단면 (개인집 → 구덩이 → 하수구)", s=9,
         labels=[(nx - 6, FY - 2, nz, "구덩이 계단"), (nx + 8, SF + 1, nz, "하수구 (-12)"), (hx + 21, G, az0 + 4, "집 (옹벽 속, 지붕 -1)")])
    shot("war_pzone_pit.png", nx - 12, nz - 10, nx + 12, nz + 10, y0=SF - 3, y1=FY + 1, title="개인집 구역 구덩이 (-12, 하수구 통로와 연결)", s=16,
         labels=[(nx - 5, FY - 2, nz, "내려가는 계단"), (nx + 8, SF + 2, nz, "하수구 통로"), (nx, SF + 1, nz + 3, "바닥 (-12)")])
    shot("war_phouse.png", hx - 1, az0 - 1, hx + 9, az0 + 11, y0=FY - 1, y1=FY + 3, title="개인집 내부 (큰 상자 3단 · 쪽방)", s=26, scale=0.8,
         labels=[(hx + 7, FY + 3, az0 + 6, "큰 상자 3단"), (hx + 1, FY + 1, az0 + 1, "쪽방"), (hx + 5, FY + 2, az0 + 3, "쪽방 철문"), (hx + 4, FY + 2, az0 + 8, "현관")])
    shot("war_sewer.png", MX - 50, MZ - 38, MX + 50, MZ + 40, y0=SF - 3, y1=SF + 1, title="지하 교차로 (소규모 집전) · 하수구 (-12)", s=10,
         labels=[(MX, SF + 1, MZ, "지하 교차로")])
    shot("war_field.png", m.CX0 - 10, 44, m.CX1 + 10, m.CZ0, title="북부 개방형 필드", s=6)
    shot("war_pit.png", m.PX0 - 4, m.PZ0 - 4, m.PX1 + 4, m.PZ1 + 4, y0=0, title="구덩이 필드 (-12 · 하수구 출구)", s=8,
         labels=[(MX - 12, G + 1, m.PZ0 + 1, "경사로"), (MX, SF + 1, m.PZ0 + 10, "하수구 출구"), (MX, SF + 1, m.PZM + 5, "바닥 (-12)")])
    for o in outs:
        print("preview:", o)
    return outs
