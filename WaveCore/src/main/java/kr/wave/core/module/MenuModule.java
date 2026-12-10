package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.data.GlobalData;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import kr.wave.core.util.RankPerks;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** shop.sk : /메뉴, /워프, 프로필(킬 효과, 닉네임 색상, 랭크, 칭호), Shift+F, 30분 공지, /report */
public class MenuModule extends Module {

    private final Map<UUID, Long> reportCooldown = new HashMap<>();
    private int ticks;

    public MenuModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("메뉴", null, (s, l, a) -> {
            if (Cmd.isPlayer(s)) menu((Player) s);
        }, "menu");
        cmd("워프", null, (s, l, a) -> {
            if (Cmd.isPlayer(s)) warp((Player) s);
        }, "warp");
        cmd("report", null, this::reportCmd);
        cmd("공지테스트", ADMIN, (s, l, a) -> announceNext(), "announcetest");
    }

    /** 메뉴 버튼으로 명령어 실행 (performCommand 는 명령어 차단 이벤트를 거치지 않으므로 여기서 직접 확인) */
    private void run(Player p, String command) {
        if (blocked(p)) return;   // 전투 중 / 천공의 제단 (performCommand 는 명령어 차단 이벤트를 거치지 않음)
        later(1, () -> p.performCommand(command));
    }

    /** 천공의 제단 제한 중이면 메뉴 사용 불가 */
    private boolean blocked(Player p) {
        CombatTagModule ct = plugin.module(CombatTagModule.class);
        if (ct != null && ct.tagged(p)) {
            p.closeInventory();
            Msg.send(p, "&c&l[!] &c전투 중에는 메뉴를 사용할 수 없습니다.");
            Msg.sound(p, "entity.villager.no", 0.8f, 1f);
            return true;
        }
        BossModule b = plugin.module(BossModule.class);
        if (b == null || !b.restricted(p)) return false;
        p.closeInventory();
        Msg.send(p, "&c천공의 제단에서는 메뉴를 사용할 수 없습니다.");
        Msg.sound(p, "entity.villager.no", 0.8f, 1f);
        return true;
    }

    /* ======================= 메뉴 ======================= */

    private ItemStack infoHead(Player p) {
        PlayerData d = data(p);
        GlobalData.Team team = global().teamOf(p.getUniqueId());
        return It.of(Material.PLAYER_HEAD).skull(p).name("&e" + p.getName())
                .lore("&7랭크 : " + ProfileModule.rankLabel(d) + "%nl%&7소속된 팀 : " + (team == null ? "&c없음" : Msg.esc(team.display))
                        + "%nl%&7레벨 : &e" + d.level
                        + "%nl%&7보유 중인 캐시 : &e" + Msg.num(d.money) + "원%nl%&7보유 중인 유료 캐시 : &6" + Msg.num(d.exMoney) + "원").build();
    }

    /** 서버 메뉴: 내 머리 칸 · 오른쪽 버튼들이 차례로 놓이는 칸 (3줄 x 6칸) */
    static final int MENU_HEAD = 19;
    static final int[] MENU_RIGHT = {12, 13, 14, 15, 16, 17, 21, 22, 23, 24, 25, 26, 30, 31, 32, 33, 34, 35, 39, 40, 41, 42, 43, 44};

    public void menu(Player p) {
        if (blocked(p)) return;
        tutorial(p, "menu");
        PlayerData d = data(p);
        Gui g = new Gui(6, "&8&l서버 메뉴");
        // 왼쪽 한 칸에 내 머리, 오른쪽(3~8열)에 나머지 버튼을 차례로 모음
        g.set(MENU_HEAD, infoHead(p));
        java.util.function.IntSupplier next = new java.util.function.IntSupplier() {
            int i;
            @Override
            public int getAsInt() {
                return MENU_RIGHT[i++];
            }
        };
        // 1줄: 보관/이동/거래
        g.set(next.getAsInt(), It.of(Material.BELL).name("&e&l우편함").lore(d.mailbox.isEmpty()
                ? "&8아이템 저장%nl%&c&l발송된 우편이 없습니다." : "&8아이템 저장%nl%&a&l확인하지 않은 우편이 있습니다! &7(" + d.mailbox.size() + "개)").build(), e -> run(p, "우편함"));
        g.set(next.getAsInt(), It.of(Material.COMPASS).name("&a&l이동 메뉴 열기").lore("&8차원 이동%nl%&7클릭하면 워프 메뉴가 열립니다.").build(), e -> later(1, () -> warp(p)));
        g.set(next.getAsInt(), It.of(Material.IRON_INGOT).name("&a&l상점 메뉴 열기").lore("&8거래%nl%&7다양한 아이템을 구매할 수 있습니다.").build(), e -> run(p, "상점"));
        g.set(next.getAsInt(), It.of(Material.GOLD_INGOT).name("&d&l유료 캐시 상점").lore("&8거래%nl%&7유료 캐시로 아이템을 구매할 수 있습니다").build(), e -> run(p, "yurocash"));
        g.set(next.getAsInt(), It.of(Material.ENDER_EYE).name("<b><gradient:#99E982:#ACFDCD><b><italic:false>아이템 뽑기</b></gradient></b>").lore("&8상점%nl%&7아이템 뽑기를 할 수 있습니다.").build(), e -> {
            CrateModule cm = plugin.module(CrateModule.class);
            if (!blocked(p) && cm != null) later(1, () -> cm.openMenu(p));
        });
        g.set(next.getAsInt(), It.of(Material.EMERALD).name("&6&l유저 장터").lore("&8거래%nl%&7유저들끼리 아이템을 사고 팔 수 있습니다.").build(), e -> run(p, "장터"));
        g.set(next.getAsInt(), It.of(Material.CHEST).name("&a&l배낭 열기").lore("&8아이템 저장%nl%&7개인 배낭을 오픈합니다.").build(), e -> run(p, "backpack"));
        // 2줄: 나 / 콘텐츠
        g.set(next.getAsInt(), It.of(Material.NAME_TAG).name("&a&l프로필 설정").lore("&8개인 설정%nl%&7치장품, 레벨 등등을 확인할 수 있습니다.").build(), e -> later(1, () -> profile(p)));
        g.set(next.getAsInt(), It.of(Material.BOOK).name("&c&l플레이어 레벨").lore("&8도전 과제%nl%&7플레이어 레벨을 확인합니다.").build(), e -> run(p, "levelstats"));
        g.set(next.getAsInt(), It.of(Material.NETHER_STAR).name("&d&l컬렉션").lore("&8도전 과제%nl%&7수집 진행 상황을 확인할 수 있습니다.").build(), e -> run(p, "컬렉션"));
        g.set(next.getAsInt(), It.of(Material.EXPERIENCE_BOTTLE).name("<b><gradient:#FFD84D:#FF9F1C><italic:false>프리미엄 패스</gradient></b>").lore("&8시즌%nl%&7레벨 보상, 일일/시즌 퀘스트, 교환 상점을 확인합니다.").build(), e -> {
            tutorial(p, "pass");
            run(p, "pass");
        });
        boolean dailyShop = Bukkit.getPluginManager().isPluginEnabled("DailyShop");
        g.set(next.getAsInt(), It.of(Material.GOLD_NUGGET).name("&e&l일일 상점").lore("&8거래%nl%&7매일 바뀌는 특가 상품을 구매합니다." + (dailyShop ? "" : "%nl%&c현재 이용할 수 없습니다.")).build(), e -> {
            if (dailyShop) run(p, "dailyshop");
            else Msg.sound(p, "entity.villager.no", 0.8f, 1f);
        });
        BossModule boss = plugin.module(BossModule.class);
        It altar = It.of(Material.END_CRYSTAL).name("<b><gradient:#FFF200:#F6E47C:#FFFCD4><italic:false>천공의 제단</gradient></b>")
                .lore("&8보스%nl%&7천공의 심판자 정보와 입장 메뉴입니다.%nl%%nl%" + (boss == null ? "" : boss.statusLine()));
        if (boss != null && boss.descended()) altar.ench(org.bukkit.enchantments.Enchantment.INFINITY, 1);
        g.set(next.getAsInt(), altar.build(), e -> {
            if (boss != null) later(1, () -> boss.openAltar(p, () -> menu(p)));
        });
        g.set(next.getAsInt(), It.of(Material.IRON_HELMET).name("<b><gradient:#C0FEC4:#79AB96><italic:false>TEAM SYSTEM</gradient></b>").lore("&8전투%nl%&7팀을 만들고 가입할 수 있습니다.").build(), e -> run(p, "팀"));
        // 3줄: 업적 · 핫타임
        AchievementModule ach = plugin.module(AchievementModule.class);
        if (ach != null && plugin.getConfig().getBoolean("achievements.enabled", true)) {
            int ready = ach.claimable(d);
            It ai = It.of(Material.KNOWLEDGE_BOOK).name("<b><gradient:#FFE259:#FFA751><italic:false>업적</gradient></b>")
                    .lore("&8도전 과제%nl%&7기록을 쌓아 보상과 업적 칭호를 받습니다." + (ready > 0 ? "%nl%%nl%&e&l받을 보상 " + ready + "개!" : ""));
            if (ready > 0) ai.ench(org.bukkit.enchantments.Enchantment.UNBREAKING, 1).hide();
            g.set(next.getAsInt(), ai.build(), e -> later(1, () -> {
                ach.check(p, true);
                ach.open(p, () -> menu(p));
            }));
        }
        HotTimeModule hot = plugin.module(HotTimeModule.class);
        if (hot != null) {
            It hi = It.of(hot.active() ? Material.BLAZE_POWDER : Material.FIRE_CHARGE).name("<b><gradient:#FF9A3C:#FF3D3D><italic:false>핫타임</gradient></b>")
                    .lore("&8이벤트%nl%&7정해진 시간에 경험치 · 판매가 등 보상이 늘어납니다.%nl%%nl%" + hot.statusLine());
            if (hot.active()) hi.ench(org.bukkit.enchantments.Enchantment.UNBREAKING, 1).hide();
            g.set(next.getAsInt(), hi.build(), e -> run(p, "핫타임"));
        }
        if (plugin.getConfig().getBoolean("auction.enabled", true))
            g.set(next.getAsInt(), It.of(Material.GOLDEN_HELMET).name("<b><gradient:#FFB347:#FFCC33><italic:false>경매</gradient></b>")
                    .lore("&8거래%nl%&7기한 안에 가장 높게 부른 사람이 가져갑니다.").build(), e -> run(p, "경매"));
        g.set(next.getAsInt(), It.of(Material.BEACON).name("<b><gradient:#FFE259:#FFA751><italic:false>랭킹</gradient></b>")
                .lore("&8경쟁%nl%&7부의 제왕 · 킬의 제왕 · 결투의 제왕 순위와%nl%&7시즌 종료 보상을 확인합니다.").build(), e -> run(p, "순위"));
        // 4줄: 레이드 · 전문 직업
        RaidModule raid = plugin.module(RaidModule.class);
        if (raid != null && plugin.getConfig().getBoolean("raid.enabled", true)) {
            int left = Math.max(0, plugin.getConfig().getInt("raid.daily-limit", 2) - raid.used(d));
            It ri = It.of(Material.CRYING_OBSIDIAN).name(RaidModule.NAME)
                    .lore("&8레이드%nl%&7" + plugin.getConfig().getInt("raid.min-players", 2) + "~" + plugin.getConfig().getInt("raid.max-players", 4) + "인 파티로 웨이브와 보스를 처치합니다.%nl%%nl%&7오늘 남은 입장 : &f" + left + "회" + (raid.running() ? "%nl%&c지금 다른 파티가 도전 중" : ""));
            g.set(next.getAsInt(), ri.build(), e -> run(p, "레이드"));
        }
        if (plugin.module(JobModule.class) != null)
            g.set(next.getAsInt(), It.of(Material.IRON_PICKAXE).name("<b><gradient:#7CFF6B:#2ECC71><italic:false>전문 직업</gradient></b>")
                    .lore("&8성장%nl%&7낚시 · 채광 · 농사 레벨과 강화석 조각 교환").hide().build(), e -> run(p, "직업"));
        if (!d.tutorialFinished) {   // 오른쪽 18칸이 다 차서 내 머리 아래에 둠
            g.set(MENU_HEAD + 9, It.of(Material.WRITABLE_BOOK).name("<gradient:#A1FF52:#45FFF6><b>튜토리얼</b></gradient>").lore("&7서버 기능을 따라 해 보고", "&7보상을 받으세요.", "", "&e클릭하여 열기").build(),
                    e -> later(1, () -> plugin.module(TutorialModule.class).open(p)));
        }
        g.nav(p, null).fill().open(p);
    }

    public void warp(Player p) {
        if (blocked(p)) return;
        tutorial(p, "warp");
        PlayerData d = data(p);
        Gui g = new Gui(4, "&8&l워프 메뉴");
        Location l = p.getLocation();
        g.set(4, It.of(Material.FILLED_MAP).name("&e&l현재 위치")
                .lore("&7월드 : &f" + worldLabel(l.getWorld().getName()), "&7좌표 : &f" + l.getBlockX() + " " + l.getBlockY() + " " + l.getBlockZ(),
                        "", "&8모든 이동은 3초 대기 후 진행되며,", "&8전투 중에는 이동할 수 없습니다.").build());
        // 1줄: 기본 이동
        g.set(10, It.of(Material.COMPASS).name("&a&l스폰으로 이동").lore("&8기본", "&7서버 스폰으로 이동합니다.").build(), e -> run(p, "spawn"));
        g.set(12, It.of(Material.GRASS_BLOCK).name("&3&l야생으로 이동").lore("&8야생", "&7야생 월드의 랜덤 위치로 이동합니다.").build(), e -> run(p, "랜덤스폰"));
        g.set(14, It.of(Material.RED_WOOL).name("&c&l보호구역으로 이동").lore("&8안전", "&7보호구역으로 이동합니다.").build(), e -> run(p, "보호구역"));
        g.set(16, It.of(Material.RECOVERY_COMPASS).name("&6&l이전 위치로 이동").lore("&8복귀", "&7마지막으로 죽은 곳 또는", "&7이동하기 전 위치로 돌아갑니다.").build(), e -> run(p, "back"));
        // 2줄: 집 / 콘텐츠
        g.set(19, It.of(Material.RED_BED).name("&e&l집으로 이동").lore("&8집", "&7설정한 집으로 이동합니다.", "&7집이 여러 개면 목록이 표시됩니다.").build(), e -> run(p, "home"));
        g.set(21, It.of(Material.WHITE_BED).name("&f&l현재 위치를 집으로 설정").lore("&8집", "&7지금 서 있는 곳을 집으로 저장합니다.", "&8랭크가 오르면 집 개수가 늘어납니다.", "", "&c이미 설정한 집은 덮어씁니다.").build(), e -> run(p, "sethome"));
        g.set(23, It.of(Material.CRYING_OBSIDIAN).name("&5&l미지의 구역으로 이동")
                .lore("&8집전", "&7집을 사고 지키며 싸우는 PVP 구역입니다.", "", "&e클릭하여 이동").build(), e -> run(p, "미지의구역"));
        boolean newbie = d.newbiePassActive();
        g.set(25, It.of(newbie ? Material.LIME_WOOL : Material.GRAY_WOOL).name((newbie ? "&a&l" : "&7&l") + "뉴비 보호구역")
                .lore("&8뉴비", "&7뉴비 헬퍼 패스 사용자 전용 구역입니다.", "", newbie ? "&e클릭하여 이동" : "&c뉴비 헬퍼 패스가 필요합니다.").build(), e -> {
            if (newbie) run(p, "뉴비보호구역");
            else Msg.sound(p, "entity.villager.no", 0.8f, 1f);
        });
        g.nav(p, () -> menu(p)).fill().open(p);
    }

    private String worldLabel(String world) {
        if (world.equals(world("spawn"))) return "스폰";
        if (world.equals(world("wild"))) return "야생";
        if (world.equals(world("nether"))) return "네더";
        if (world.equals(world("end"))) return "엔드";
        if (world.equals(world("newbie"))) return "뉴비 보호구역";
        if (world.equalsIgnoreCase(plugin.getConfig().getString("boss.lock-world", "sky"))) return "천공의 제단";
        return world;
    }

    /* ======================= 프로필 ======================= */

    private void profile(Player p) {
        PlayerData d = data(p);
        String color = switch (d.nickColor) {
            case 1 -> "&cRed";
            case 2 -> "&6Gold";
            case 3 -> "&5Purple";
            case 4 -> "&dMagenta";
            case 5 -> GRADIENT_GOLD + "Gradient Gold</gradient>";
            case 6 -> GLACIER + "Glacier</gradient>";
            case 7 -> ROSE_SHADOW + "Rose Shadow</gradient>";
            case 8 -> SOLAR_FLARE + "Solar Flare</gradient>";
            case 9 -> ELECTRIC_VIOLET + "Electric Violet</gradient>";
            default -> "&c설정되지 않음";
        };
        String title = plugin.hooks().prefix(p);
        Gui g = new Gui(5, "&8&l프로필");
        g.set(4, It.of(Material.PLAYER_HEAD).skull(p).name(nickName(d.nickColor, p.getName(), "&e"))
                .lore("&7레벨 : &e" + d.level + " &8· &7랭크 : " + ProfileModule.rankLabel(d),
                        "&7칭호 : " + (title == null || title.isBlank() ? "&8없음" : title),
                        "&7닉네임 색상 : " + color, "", "&e클릭 &7: 다른 사람에게 보이는 내 정보 창").build(),
                e -> later(1, () -> plugin.module(ProfileModule.class).open(p, p)));
        // 치장
        g.set(10, It.of(Material.NAME_TAG).name("&e&l칭호").lore("&8치장", "&7모은 칭호 중 하나를 달 수 있습니다.", "&7모은 칭호 : &f" + d.titles.size() + "개", "", "&e클릭하여 설정").build(), e -> later(1, () -> titles(p)));
        g.set(12, It.of(Material.PAPER).name("&e&l닉네임 색상").lore("&8치장", "&7채팅 · 탭 목록 이름 색을 바꿉니다.", "&7현재 : " + color, "", "&e클릭하여 설정").build(), e -> later(1, () -> nickColors(p)));
        g.set(14, It.of(Material.IRON_SWORD).hide().name("&e&l킬 특수 효과").lore("&8치장", "&7처치 연출과 크라운 처치 알림 표식을 고릅니다.", "", "&e클릭하여 설정").build(), e -> later(1, () -> killEffects(p)));
        g.set(16, It.of(Material.EMERALD).name("&e&l랭크").lore("&8정보", "&7현재 랭크 : " + ProfileModule.rankLabel(d), "", "&e클릭하여 랭크 조건 보기").build(), e -> later(1, () -> ranks(p)));
        // 개인 설정 (아래 줄 가운데 29 · 31 · 33)
        g.set(29, It.of(d.collectionPublic ? Material.LIME_DYE : Material.GRAY_DYE).name("&a&l컬렉션 공개")
                .lore("&8개인 설정", "&7다른 플레이어가 /정보 창에서", "&7내 컬렉션 진행을 볼 수 있게 합니다.", "",
                        "&7상태 : " + (d.collectionPublic ? "&a공개" : "&c비공개"), "", "&e클릭하여 " + (d.collectionPublic ? "비공개로" : "공개로") + " 바꾸기").build(), e -> {
            d.collectionPublic = !d.collectionPublic;
            plugin.store().save(d);
            Msg.send(p, "&a[프로필] &7컬렉션 진행이 이제 " + (d.collectionPublic ? "&a공개" : "&c비공개") + "&7입니다.");
            Msg.sound(p, "ui.button.click", 0.6f, d.collectionPublic ? 1.4f : 0.9f);
            later(1, () -> profile(p));
        });
        long hidden = WeaponModule.FX_WEAPONS.stream().filter(w -> d.hideFx.contains(w.key())).count();
        g.set(31, It.of(Material.BLAZE_POWDER).name("&6&l무기 타격 파티클").lore("&8개인 설정", "&7가지고 있는 무기의 타격 파티클을", "&7내 화면에서 켜거나 끕니다. (다른 사람에게는 그대로)", "",
                "&7꺼 둔 무기 : &f" + hidden + "개", "", "&e클릭하여 설정").build(), e -> later(1, () -> hitFx(p, 1)));
        g.set(33, It.of(Material.CLOCK).name("&6&l출석").lore("&8정보", "&7연속 출석 : &f" + d.attendStreak + "일", "", "&e클릭하여 출석 현황 보기").build(),
                e -> later(1, () -> plugin.module(AttendanceModule.class).open(p)));
        OpenEventModule oe = plugin.module(OpenEventModule.class);
        if (oe != null && oe.active(java.time.LocalDate.now(java.time.ZoneId.of(plugin.getConfig().getString("hot-time.timezone", "Asia/Seoul")))))
            g.set(22, It.of(Material.CAKE).name("<b><gradient:#FF7AC6:#FFD86B:#7AE0FF>오픈 기념 보상</gradient></b>").lore("&8기간 한정", "&7기간 중 접속한 날 : &f" + d.openDays.size() + "일", "", "&e클릭하여 열기").build(),
                    e -> later(1, () -> oe.open(p)));
        g.nav(p, () -> menu(p)).fill().open(p);
    }

    /** 무기별 타격 파티클 숨기기 (보는 사람 기준) */
    private void hitFx(Player p, int page) {
        PlayerData d = data(p);
        var list = WeaponModule.FX_WEAPONS;
        java.util.Set<String> owned = ownedFxWeapons(p, d);
        int per = 14, pages = Math.max(1, (list.size() + per - 1) / per);
        Gui g = new Gui(4, "&8&l무기 타격 파티클");
        g.set(4, It.of(Material.BLAZE_POWDER).name("&6&l무기 타격 파티클").lore("&7가지고 있는 무기를 클릭하면 그 무기의", "&7타격 파티클을 내 화면에서 켜거나 끕니다.",
                "", "&8다른 플레이어 화면과 무기 성능은 바뀌지 않습니다.", "&8(천둥의 심판 번개 자체는 끌 수 없습니다)").build());
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
        for (int i = 0; i < per && (page - 1) * per + i < list.size(); i++) {
            WeaponModule.FxWeapon w = list.get((page - 1) * per + i);
            ItemStack base = w.icon().get();
            if (!owned.contains(w.key())) {
                g.set(slots[i], It.of(Material.GRAY_DYE).name("&8" + Msg.name(base))
                        .lore("", "&c아이템을 보유하고 있지 않습니다.", "", "&8이 무기를 얻으면 설정할 수 있습니다.").build(), e -> Gui.denySound(p));
                continue;
            }
            boolean off = d.hideFx.contains(w.key());
            ItemStack icon = base;   // 가진 무기는 꺼 두어도 원래 아이템 모양 (꺼짐은 반짝임만 없앰)
            var meta = icon.getItemMeta();
            if (off) meta.setEnchantmentGlintOverride(false);
            meta.lore(Msg.lore("", "&7타격 파티클 : " + (off ? "&c꺼짐" : "&a켜짐"), "", off ? "&e클릭하여 활성화" : "&e클릭하여 끄기"));
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
            icon.setItemMeta(meta);
            g.set(slots[i], icon, e -> {
                if (!d.hideFx.remove(w.key())) d.hideFx.add(w.key());
                plugin.store().save(d);
                Msg.sound(p, "ui.button.click", 0.6f, d.hideFx.contains(w.key()) ? 0.9f : 1.4f);
                later(1, () -> hitFx(p, page));
            });
        }
        g.pages(p, page, pages, n -> later(1, () -> hitFx(p, n)));
        g.nav(p, () -> profile(p)).fill().open(p);
    }

    /** 가지고 있는 무기 (인벤토리 · 엔더 상자 · 배낭과 그 안의 셜커 상자, 한 번이라도 수집한 컬렉션 무기) */
    private java.util.Set<String> ownedFxWeapons(Player p, PlayerData d) {
        java.util.List<String> names = new java.util.ArrayList<>(d.collected);
        java.util.List<ItemStack> all = new java.util.ArrayList<>();
        java.util.Collections.addAll(all, p.getInventory().getContents());
        java.util.Collections.addAll(all, p.getEnderChest().getContents());
        java.util.Collections.addAll(all, d.backpack);
        for (int i = 0; i < all.size(); i++) {
            ItemStack it = all.get(i);
            if (It.isAir(it)) continue;
            names.add(Msg.name(it));
            if (it.getItemMeta() instanceof org.bukkit.inventory.meta.BlockStateMeta bsm && bsm.getBlockState() instanceof org.bukkit.block.ShulkerBox box)
                java.util.Collections.addAll(all, box.getInventory().getContents());
        }
        java.util.Set<String> out = new java.util.HashSet<>();
        for (WeaponModule.FxWeapon w : WeaponModule.FX_WEAPONS)
            for (String n : names) if (n.contains(w.name())) out.add(w.key());
        return out;
    }

    /** 킬 특수 효과 / 크라운 표식 버튼: 상태 + 클릭 안내 (모두 같은 형식) */
    private static ItemStack toggleIcon(Material owned, Material missing, String name, boolean has, boolean active, String preview, String howToGet) {
        String state = !has ? "&c미보유" : active ? "&a적용 중" : "&7해제됨";
        It b = It.of(has ? owned : missing).name(name).lore("", "&7상태 : " + state, "", preview, "",
                has ? (active ? "&e클릭하여 해제" : "&e클릭하여 적용") : "&8" + howToGet);
        if (has && active) b.ench(Enchantment.UNBREAKING, 1);
        return b.hide().build();
    }

    private void killEffects(Player p) {
        PlayerData d = data(p);
        Gui g = new Gui(5, "&8&l킬 특수 효과 설정");
        g.set(4, It.of(Material.IRON_SWORD).hide().name("&6&l킬 특수 효과").lore("&7처치 연출과 크라운 처치 알림 표식을 고릅니다.", "&8가지고 있는 것만 보입니다.").build());
        int[] slots = g.inner();
        int n = 0;
        Object[][] fx = {
                {10, "&6킬 특수 효과 &7- &7Lightning", "supreme", 1, "Lightning", "Supreme", "&7처치 시 번개가 내리칩니다."},
                {12, "&6킬 특수 효과 &7- &eFirework (Red, White)", "exceed", 2, "Firework", "Exceed", "&7처치 시 빨강·하양 폭죽이 터집니다."},
                {14, "&6킬 특수 효과 &7- &6Explosion", "peerless", 3, "Explosion", "Peerless", "&7처치 시 폭발 효과가 일어납니다."},
                {16, "&6킬 특수 효과 &7- <gradient:" + RankModule.ULTIMATE_COLORS + ">Ultimate</gradient>", "ultimate", 4, "Ultimate", "Ultimate", "&7처치 시 황금 번개와 빛이 터집니다."},
        };
        for (Object[] f : fx) {
            boolean has = d.ranks.contains((String) f[2]);
            if (!has) continue;   // 가진 것만, 10번 칸부터
            boolean active = d.killEffect == (int) f[3];
            g.set(slots[n++], toggleIcon(Material.ENCHANTED_BOOK, Material.BOOK, (String) f[1], has, active, (String) f[6], f[5] + " 랭크 달성 보상입니다."), e -> {
                if (!d.ranks.contains((String) f[2])) {
                    Msg.send(p, "&c[!] " + f[5] + " 랭크를 달성하지 않았습니다.");
                    Msg.sound(p, "entity.villager.no", 0.8f, 1f);
                    return;
                }
                boolean on = d.killEffect != (int) f[3];
                d.killEffect = on ? (int) f[3] : 0;
                plugin.store().save(d);
                Msg.send(p, "&e[!] &7킬 특수 효과 - " + f[4] + (on ? " &a적용&7되었습니다." : " &c해제&7되었습니다."));
                Msg.sound(p, on ? "entity.player.levelup" : "block.note_block.bass", 0.6f, on ? 1.8f : 1f);
                later(1, () -> killEffects(p));
            });
        }
        // 크라운 처치 알림 표식
        if (d.crownOwned) g.set(slots[n++], toggleIcon(Material.GOLDEN_HELMET, Material.CHAINMAIL_HELMET, "<italic:false><color:#FFF9C8><b>[👑]</b></color> <gradient:#FFF176:#FFB732><italic:false><b>크라운 처치 알림 표식</b></gradient>",
                d.crownOwned, d.crownKill, "&7처치 알림 앞에 &6&l👑 &7가 붙습니다.", "오버 로드 ⭐8 달성 보상입니다."), e -> {
            if (!d.crownOwned) {
                Msg.send(p, "&c[!] 크라운 처치 알림 표식을 보유하고 있지 않습니다.");
                Msg.sound(p, "entity.villager.no", 0.8f, 1f);
                return;
            }
            d.crownKill = !d.crownKill;
            plugin.store().save(d);
            Msg.send(p, "&e[!] &7크라운 처치 알림 표식이" + (d.crownKill ? " &a적용&7되었습니다." : " &c해제&7되었습니다."));
            Msg.sound(p, d.crownKill ? "entity.player.levelup" : "block.note_block.bass", 0.6f, d.crownKill ? 1.8f : 1f);
            later(1, () -> killEffects(p));
        });
        if (d.openMarkOwned) g.set(slots[n++], toggleIcon(Material.CAKE, Material.CAKE, OpenEventModule.MARK_NAME,
                true, d.openMark, "&7처치 알림 앞에 " + OpenEventModule.MARK + " &7가 붙습니다. &8(크라운 표식이 켜져 있으면 크라운 우선)", "서비스 오픈 기념 보상입니다."), e -> {
            d.openMark = !d.openMark;
            plugin.store().save(d);
            Msg.send(p, "&e[!] &7오픈 기념 처치 알림 표식이" + (d.openMark ? " &a적용&7되었습니다." : " &c해제&7되었습니다."));
            Msg.sound(p, d.openMark ? "entity.player.levelup" : "block.note_block.bass", 0.6f, d.openMark ? 1.8f : 1f);
            later(1, () -> killEffects(p));
        });
        if (n == 0) g.set(22, none("킬 특수 효과", "Supreme · Exceed · Peerless · Ultimate 랭크, 오버 로드 ⭐8 에서 얻을 수 있습니다."));
        g.nav(p, () -> profile(p)).border().open(p);
    }

    /** 가진 것이 하나도 없을 때 가운데 안내 */
    private static ItemStack none(String what, String how) {
        return It.of(Material.GRAY_DYE).name("&7보유한 " + what + Msg.josa(what, "이/가") + " 없습니다.").lore("&8" + how).build();
    }

    private static ItemStack glow(ItemStack it) {
        var meta = it.getItemMeta();
        meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    private void nickColors(Player p) {
        PlayerData d = data(p);
        Gui g = new Gui(5, "&8&l닉네임 색상");
        g.set(4, It.of(Material.NAME_TAG).name("&6&l닉네임 색상").lore("&7채팅 · 킬 알림 · 탭 목록 · 입장 메시지의 이름 색을 고릅니다.", "&8가지고 있는 것만 보입니다.").build());
        int[] slots = g.inner();
        int n = 0;
        Object[][] colors = {
                {10, "red", 1, "&6닉네임 색상 &7- &c&lRed", "Peerless 랭크 달성 보상입니다.", "&c"},
                {12, "gold", 2, "&6닉네임 색상 &7- &6&lGold", "The Astral Fate 올 수집 보상입니다.", "&6"},
                {14, "purple", 3, "&6닉네임 색상 &7- &5&lPurple", "End Rusher 이벤트 달성 보상입니다.", "&5"},
                {16, "magenta", 4, "&6닉네임 색상 &7- &d&lMagenta", "Pre-Order Package 4 보상입니다.", "&d"},
                {20, "gradient", 5, "&6닉네임 색상 &7- <b><gradient:#FFF176:#FFB732>Gradient Gold</gradient></b>", "Pre-Order 시작의 룰렛 보상입니다.", ""},
                {24, "glacier", 6, "&6닉네임 색상 &7- <b><gradient:#39C7FF:#C2FFF5>Glacier</gradient></b>", "S6 Glacier Storm 보상입니다.", ""},
                {0, "roseshadow", 7, "&6닉네임 색상 &7- <b><gradient:#FF4D6D:#A4133C:#74182E>Rose Shadow</gradient></b>", "킬의 제왕 랭킹 1~3위 보상입니다.", ""},
                {0, "solarflare", 8, "&6닉네임 색상 &7- <b><gradient:#FFF06B:#FFB86B:#FF8A9B>Solar Flare</gradient></b>", "부의 제왕 랭킹 1~3위 보상입니다.", ""},
                {0, "electricviolet", 9, "&6닉네임 색상 &7- <b><gradient:#E0A8FF:#A99CFF:#7FD8FF>Electric Violet</gradient></b>", "결투의 제왕 랭킹 1~3위 보상입니다.", ""},
        };
        for (Object[] c : colors) {
            String key = (String) c[1];
            boolean has = d.nickPapers.contains(key);
            if (!has) continue;   // 가진 것만, 10번 칸부터
            boolean active = d.nickColor == (int) c[2];
            g.set(slots[n++], toggleIcon(Material.NAME_TAG, Material.PAPER, (String) c[3], has, active,
                    "&7미리보기 : " + nickName((int) c[2], p.getName(), "&f") + "%nl%&8채팅, 킬 알림, 탭리스트, 입장 메시지에 적용", (String) c[4]), e -> {
                if (!d.nickPapers.contains(key)) {
                    Msg.send(p, "&c[!] 보유 중이 아닌 닉네임 색상입니다.");
                    Msg.sound(p, "entity.villager.no", 0.8f, 1f);
                    return;
                }
                boolean on = d.nickColor != (int) c[2];
                plugin.module(CoreModule.class).applyNickColor(p, on ? (int) c[2] : 0);
                Msg.send(p, "&e[!] &7닉네임 색상 - " + ((String) c[3]).replace("&6닉네임 색상 &7- ", "") + (on ? " &a적용&7되었습니다." : " &c해제&7되었습니다."));
                Msg.sound(p, on ? "entity.player.levelup" : "block.note_block.bass", 0.6f, on ? 1.8f : 1f);
                later(1, () -> nickColors(p));
            });
        }
        if (n == 0) g.set(22, none("닉네임 색상", "닉네임 색상 변경권을 우클릭하면 여기에 추가됩니다."));
        g.nav(p, () -> profile(p)).border().open(p);
    }

    /** 랭크 설명: 필요 캐시 → 달성 보상 → 특수 효과 → 랭크 혜택 → 칭호 → 달성 여부 */
    private String rankLore(PlayerData d, String rank, String title, java.util.List<String> effects, java.util.List<String> perks) {
        StringBuilder sb = new StringBuilder("%nl%&7필요 : &e" + Msg.num(RankPerks.cash(rank)) + " 유료 캐시");
        sb.append("%nl%%nl%&6&l✦ 달성 보상 &8(아이템은 우편함, 상자 키는 바로)");
        for (RankModule.Reward r : RankModule.rewards(plugin, rank)) sb.append("%nl%&8 • ").append(r.label());
        if (!effects.isEmpty()) {
            sb.append("%nl%%nl%&d&l⚔ 특수 효과");
            for (String e : effects) sb.append("%nl%&8 • ").append(e);
        }
        String pl = perkLines(rank);
        if (!perks.isEmpty() || !pl.isEmpty()) {
            sb.append("%nl%%nl%&b&l★ 랭크 혜택");
            for (String e : perks) sb.append("%nl%&8 • ").append(e);
            sb.append(pl);
        }
        sb.append("%nl%%nl%&e&l👑 칭호%nl%&8 • ").append(title);
        return sb.append(d.ranks.contains(rank) ? "%nl%%nl%&a&l달성했습니다!" : "%nl%%nl%&c&l아직 달성 조건을 만족하지 못했습니다.").toString();
    }

    /** 랭크별 혜택 줄 (config ranks:) — 그 랭크가 실제로 받는 값 중, 기본보다 좋은 것만 */
    private static String perkLines(String rank) {
        var cfg = kr.wave.core.WaveCore.get().getConfig();
        StringBuilder sb = new StringBuilder();
        long baseFee = cfg.getLong("auction.fee-percent", 5), baseSlots = cfg.getLong("auction.max-per-player", 5), baseHours = cfg.getLong("auction.max-hours", 48);
        long fee = RankPerks.at(rank, "auction-fee-percent", baseFee), slots = RankPerks.at(rank, "auction-slots", baseSlots), hours = RankPerks.at(rank, "auction-max-hours", baseHours);
        if (fee < baseFee) sb.append("%nl%&8 • &e경매 판매 수수료 &f").append(fee).append("% &7(기본 ").append(baseFee).append("%)");
        if (slots > baseSlots) sb.append("%nl%&8 • &e경매 동시 등록 &f").append(slots).append("개 &7(기본 ").append(baseSlots).append("개)");
        if (hours > baseHours) sb.append("%nl%&8 • &e경매 최대 시간 &f").append(hours).append("시간 &7(기본 ").append(baseHours).append("시간)");
        long att = RankPerks.at(rank, "attendance-bonus-percent", 0), ach = RankPerks.at(rank, "achievement-bonus-percent", 0), weekly = RankPerks.exact(rank, "weekly-cash");
        if (att > 0) sb.append("%nl%&8 • &e출석 보상 &f+").append(att).append("%");
        if (ach > 0) sb.append("%nl%&8 • &e업적 보상 &f+").append(ach).append("%");
        if (weekly > 0) sb.append("%nl%&8 • &e매주 우편 &7(캐시 수표 ").append(Msg.num(weekly)).append("원)");
        return sb.toString();
    }

    private void ranks(Player p) {
        PlayerData d = data(p);
        Gui g = new Gui(4, "&8&l플레이어 랭크");
        g.set(4, It.of(Material.BOOK).name("&a현재 누적 캐시 : " + Msg.num(d.exMoneyTotal) + " Cash").build());
        OverlordModule ol = plugin.module(OverlordModule.class);
        if (ol != null) {
            boolean un = ol.unlocked(d);
            int have = ol.insignias(d);
            It o = It.of(un ? Material.NETHER_STAR : Material.GRAY_DYE).name("<b><italic:false><gradient:#FFF176:#FFB732><italic:false>[👑] OVER LORD</gradient></b>")
                    .lore("", "&7Ultimate 랭크 달성 시 해제됩니다.", "&7Ultimate 달성 후 유료 캐시를 75,000 모을 때마다 휘장 한 개가 누적됩니다.", "",
                            "&f보유 휘장 : <gradient:#FFF176:#FFB732>" + "★".repeat(have) + "</gradient>&8" + "★".repeat(10 - have),
                            "", un ? "&e클릭하여 오버 로드 보상 보기" : "&c잠김 &7(클릭하여 보상 목록 보기)");
            if (un) o.ench(Enchantment.UNBREAKING, 1);
            g.set(22, o.hide().build(), e -> later(1, () -> ol.open(p)));
        }
        var none = java.util.List.<String>of();
        g.set(11, It.of(Material.COPPER_INGOT).name("&7[Rank] &aAce").lore(rankLore(d, "ace", RankModule.title("ace"), none, none)).build());
        g.set(12, It.of(Material.IRON_INGOT).name("&b[💎] &7[Rank] &bSupreme").lore(rankLore(d, "supreme", RankModule.title("supreme"),
                java.util.List.of("&f킬 특수 효과 &7- &bLightning"), none)).build());
        g.set(13, It.of(Material.GOLD_INGOT).name("&6[💎] &7[Rank] &6Exceed").lore(rankLore(d, "exceed", RankModule.title("exceed"),
                java.util.List.of("&f킬 특수 효과 &7- &eFirework &7(Red, White)"), java.util.List.of("&esethome 개수 &f2개 &7(기본 1개)"))).build());
        g.set(14, It.of(Material.DIAMOND).name("&c[💎] &7[Rank] &cPeerless").lore(rankLore(d, "peerless", RankModule.title("peerless"),
                java.util.List.of("&f킬 특수 효과 &7- &6Explosion"), java.util.List.of("&esethome 개수 &f3개 &7(기본 1개)"))).build());
        g.set(15, It.of(Material.NETHERITE_INGOT).name("<gradient:" + RankModule.ULTIMATE_COLORS + ">[👑] [Rank] Ultimate</gradient>").lore(rankLore(d, "ultimate", RankModule.ULTIMATE_LABEL,
                java.util.List.of("&f킬 특수 효과 &7- <gradient:" + RankModule.ULTIMATE_COLORS + ">Ultimate</gradient>", "&f전용 입장 메시지 &7(Ultimate 칭호를 달면)"),
                java.util.List.of("&e오버 로드 해제", "&e서버가 꽉 차도 &f예약 입장"))).build());
        g.nav(p, () -> profile(p)).fill().open(p);
    }

    /** 칭호 표: {칸, 키, 표시, 획득 방법, LuckPerms 접두사 인자} */
    private static final Object[][] TITLE_TABLE = {
            {10, "ace", RankModule.title("ace"), "&7획득 방법 : 랭크 "+RankModule.title("ace")+" &7를 달성하기", "\""+RankModule.title("ace")+"\""},
            {11, "supreme", RankModule.title("supreme"), "&7획득 방법 : 랭크 "+RankModule.title("supreme")+" &7을 달성하기", "\""+RankModule.title("supreme")+"\""},
            {12, "exceed", RankModule.title("exceed"), "&7획득 방법 : 랭크 "+RankModule.title("exceed")+" &7를 달성하기", "\""+RankModule.title("exceed")+"\""},
            {13, "peerless", RankModule.title("peerless"), "&7획득 방법 : 랭크 "+RankModule.title("peerless")+" &7를 달성하기", "\""+RankModule.title("peerless")+"\""},
            {14, "ultimate", RankModule.ULTIMATE_LABEL, "&7획득 방법 : 랭크 [👑] Ultimate 를 달성하기", "\"" + RankModule.ULTIMATE_LABEL + "\""},
            {19, "sealed", "<b><italic:false><gradient:#00E7FF:#FFFFFF><italic:false>[✦] 얼어붙은 제왕</gradient></b>", "&7획득 방법 :%nl%&7Sealed Master Power 컬렉션의 모든 아이템을 수집하세요.", "\"<b><gradient:#00E7FF:#FFFFFF>[✦] 얼어붙은 제왕</gradient></b>\""},
            {20, "destroy", "<b><italic:false><gradient:#FF0000:#530427><italic:false>[✦] 파멸의 지배자</gradient></b>", "&7획득 방법 :%nl%&7The Ruiner's Grudge 컬렉션의 모든 아이템을 수집하세요.", "\"<b><gradient:#FF0000:#530427>[✦] 파멸의 지배자</gradient></b>\""},
            {16, "nether", "<b><italic:false><color:#C29D9D><b>[✧]</b></color> <gradient:#670B0B:#FD4141><italic:false><b>네더 로드</b></gradient></b>", "&7획득 방법 :%nl%&c???", "\"<b><italic:false><color:#C29D9D><b>[✧]</b></color> <gradient:#670B0B:#FD4141><italic:false><b>네더 로드</b></gradient></b>\""},
            {15, "7days", "&7[칭호] &e&l[💦] 파수꾼", "%nl%&7획득 방법 :%nl%&77일 연속 출석하기", "\"&e&l[💦] 파수꾼\""},
            {21, "void", "<b><italic:false><gradient:#C2C2C2:#404247><italic:false>[✦] 공허의 방랑자</gradient></b>", "&7획득 방법 :%nl%&7Whisper of the Void 컬렉션의 모든 아이템을 수집하세요.", "\"<b><gradient:#C2C2C2:#404247>[✦] 공허의 방랑자</gradient></b>\""},
            {22, "philosopher", "<b><italic:false><gradient:#2193b0:#E7F0F2><italic:false>[✦] 사유의 현자</gradient></b>", "&7획득 방법 :%nl%&7The Philosopher's Literature 컬렉션의 모든 아이템을 수집하세요.", "\"<b><gradient:#2193b0:#E7F0F2>[✦] 사유의 현자</gradient></b>\""},
            {23, "inscribed", "<b><italic:false><gradient:#1E2586:#FAD4D4><italic:false>[🌙] 초승달의 서약자</gradient></b>", "&7획득 방법 :%nl%&7Prologue of Inscribed 컬렉션의 모든 아이템을 수집하세요.", "\"<b><gradient:#1E2586:#FAD4D4>[🌙] 초승달의 서약자</gradient></b>\""},
            {24, "arbiter", "<b><italic:false><gradient:#FFF200:#FFFCD4><italic:false>[⚡] 천공의 심판자</gradient></b>", "&7획득 방법 :%nl%&7Arbiter of Heaven 컬렉션의 모든 아이템을 수집하세요.", "\"<b><gradient:#FFF200:#FFFCD4>[⚡] 천공의 심판자</gradient></b>\""},
            {25, "glacier", "<b><italic:false><gradient:#39C7FF:#C2FFF5><italic:false>[❆] 빙하의 군주</gradient></b>", "&7획득 방법 :%nl%&7Glacier Storm 컬렉션의 모든 아이템을 수집하세요.", "\"<b><gradient:#39C7FF:#C2FFF5>[❆] 빙하의 군주</gradient></b>\""},
            {27, "open", OpenEventModule.TITLE, "&7획득 방법 :%nl%&7서비스 오픈 기념 기간에 14일 접속하기", "\"" + OpenEventModule.TITLE + "\""},
            {26, "overlord", OverlordModule.OVERLORD_TITLE, "&7획득 방법 : OVER LORD ★7 보상", "\"" + OverlordModule.OVERLORD_TITLE + "\""},
            {28, "job_fish", JobModule.Job.FISH.title, "&7획득 방법 :%nl%&7낚시 직업 Lv.30 달성 (/직업)", "\"" + JobModule.Job.FISH.title + "\""},
            {29, "job_mine", JobModule.Job.MINE.title, "&7획득 방법 :%nl%&7채광 직업 Lv.30 달성 (/직업)", "\"" + JobModule.Job.MINE.title + "\""},
            {31, "raid", RaidModule.TITLE, "&7획득 방법 :%nl%&7레이드 '심연의 균열' 10회 클리어 (/레이드)", "\"" + RaidModule.TITLE + "\""},
            {30, "job_farm", JobModule.Job.FARM.title, "&7획득 방법 :%nl%&7농사 직업 Lv.30 달성 (/직업)", "\"" + JobModule.Job.FARM.title + "\""},
    };

    /** 칭호 키 → LuckPerms 접두사 인자 (따옴표 포함일 수 있음). 표에 없으면 null */
    public static String titlePrefix(String key) {
        for (Object[] r : TITLE_TABLE) if (r[1].equals(key)) return (String) r[4];
        return null;
    }

    /** 칭호 희귀도: 탭 목록에서 높을수록 위 (LuckPerms meta title-rank, 칭호 없음 = 0) */
    public static int titleWeight(String key) {
        if (key == null) return 0;
        String rank = RankingModule.titleText(key);
        if (rank != null) {
            int r = Integer.parseInt(key.substring(key.lastIndexOf('|') + 1));
            return r <= 3 ? 86 - r : 55;   // 시즌 1위 85 · 2위 84 · 3위 83 · 4~10위 55
        }
        if (AchievementModule.titleText(key) != null) return 25;
        return switch (key) {
            case "overlord" -> 100;
            case "ultimate" -> 90;
            case "nether" -> 65;
            case "sealed", "destroy", "void", "philosopher", "inscribed", "arbiter", "glacier" -> 60;
            case "peerless" -> 50;
            case "exceed" -> 45;
            case "supreme" -> 40;
            case "ace" -> 35;
            case "open" -> 30;
            case "job_fish", "job_mine", "job_farm", "raid" -> 25;
            case "7days" -> 20;
            default -> 10;
        };
    }

    /** 칭호 특수 기능 설명 (순위 1~3위 · OVER LORD · Ultimate 칭호) */
    private static final String JOIN_NOTE = "%nl%%nl%&6특수 기능 &7- 전용 입장 메시지%nl%&7이 칭호를 달고 접속하면 모두에게 특별한 입장 메시지가 보입니다.";

    private static String preview(String key, String text, Player p) {
        return "&7미리보기 : " + text + " &7- &f" + p.getName() + (RankingModule.joinTitle(key) ? JOIN_NOTE : "");
    }

    private void titles(Player p) {
        PlayerData d = data(p);
        Gui g = new Gui(5, "&8&l칭호 설정");
        g.set(4, It.of(Material.ENCHANTED_BOOK).name("&6&l칭호").lore("&7모은 칭호 중 하나를 달 수 있습니다.", "&8가지고 있는 것만 보입니다.").build());
        int[] slots = g.inner();
        int n = 0;
        Object[][] t = TITLE_TABLE.clone();
        java.util.Arrays.sort(t, java.util.Comparator.comparingInt(r -> (int) r[0]));   // 예전 화면 순서 그대로
        for (Object[] row : t) {
            String key = (String) row[1];
            boolean has = d.titles.contains(key);
            if (!has || n >= slots.length) continue;   // 가진 것만, 10번 칸부터
            boolean active = key.equals(d.activeTitle);
            g.set(slots[n++], toggleIcon(Material.ENCHANTED_BOOK, Material.BOOK, (String) row[2], has, active,
                    preview(key, (String) row[2], p), Msg.plainOf(((String) row[3]).replace("%nl%", " "))), e -> {
                if (!d.titles.contains(key)) {
                    Msg.send(p, "&c[!] 보유 중이 아닌 칭호입니다.");
                    Msg.sound(p, "entity.villager.no", 0.8f, 1f);
                    return;
                }
                boolean on = !key.equals(d.activeTitle);
                if (on) {
                    plugin.module(CoreModule.class).applyTitle(p, key, (String) row[4]);
                    d.activeTitle = key;
                } else {
                    plugin.module(CoreModule.class).clearTitle(p);
                    d.activeTitle = null;
                }
                plugin.store().save(d);
                Msg.send(p, "&e[!] &7칭호 " + row[2] + (on ? " &a적용&7되었습니다." : " &c해제&7되었습니다."));
                Msg.sound(p, on ? "entity.player.levelup" : "block.note_block.bass", 0.6f, on ? 1.8f : 1f);
                later(1, () -> titles(p));
            });
        }
        // 순위 칭호 (시즌 TOP 10 보상): 최근 시즌부터
        java.util.List<String> rankTitles = new java.util.ArrayList<>();
        for (String k : d.titles) if (RankingModule.titleText(k) != null) rankTitles.add(k);
        rankTitles.sort(RankingModule.titleOrder());
        for (String key : rankTitles) {
            if (n >= slots.length) break;
            String text = RankingModule.titleText(key);
            boolean active = key.equals(d.activeTitle);
            g.set(slots[n++], toggleIcon(Material.GOLD_INGOT, Material.GOLD_INGOT, text, true, active,
                    preview(key, text, p), "시즌 순위 TOP 10 보상"), e -> {
                boolean on = !key.equals(d.activeTitle);
                if (on) {
                    plugin.module(CoreModule.class).applyTitle(p, key, "\"" + text + "\"");
                    d.activeTitle = key;
                } else {
                    plugin.module(CoreModule.class).clearTitle(p);
                    d.activeTitle = null;
                }
                plugin.store().save(d);
                Msg.send(p, "&e[!] &7칭호 " + text + (on ? " &a적용&7되었습니다." : " &c해제&7되었습니다."));
                Msg.sound(p, on ? "entity.player.levelup" : "block.note_block.bass", 0.6f, on ? 1.8f : 1f);
                later(1, () -> titles(p));
            });
        }
        // 업적 칭호
        for (AchievementModule.Ach a : AchievementModule.ALL) {
            String key = a.titleKey();
            if (!d.titles.contains(key) || n >= slots.length) continue;
            String text = a.title();
            boolean active = key.equals(d.activeTitle);
            g.set(slots[n++], toggleIcon(Material.KNOWLEDGE_BOOK, Material.KNOWLEDGE_BOOK, text, true, active,
                    "&7미리보기 : " + text + " &7- &f" + p.getName(), "업적 " + a.name() + " 완성 보상"), e -> {
                boolean on = !key.equals(d.activeTitle);
                if (on) {
                    plugin.module(CoreModule.class).applyTitle(p, key, "\"" + text + "\"");
                    d.activeTitle = key;
                } else {
                    plugin.module(CoreModule.class).clearTitle(p);
                    d.activeTitle = null;
                }
                plugin.store().save(d);
                Msg.send(p, "&e[!] &7칭호 " + text + (on ? " &a적용&7되었습니다." : " &c해제&7되었습니다."));
                Msg.sound(p, on ? "entity.player.levelup" : "block.note_block.bass", 0.6f, on ? 1.8f : 1f);
                later(1, () -> titles(p));
            });
        }
        if (n == 0) g.set(22, none("칭호", "랭크 달성 · 컬렉션 완성 · 출석 · 업적 · 시즌 순위 TOP 10 등으로 얻을 수 있습니다."));
        g.nav(p, () -> profile(p)).border().open(p);
    }

    /* ======================= Shift + F ======================= */

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (!e.getPlayer().isSneaking()) return;
        e.setCancelled(true);
        menu(e.getPlayer());
    }

    /* ======================= 주기 공지 ======================= */

    /** 공지 한 개: 머리표 색, 제목, 설명 줄, 버튼(라벨, 명령어, 바로 실행 여부, 설명) */
    private record Notice(String tag, String title, java.util.List<String> lines, String button, String command, boolean run, String hover) {
    }

    private int announceIndex;

    /** 공지 목록 (config announcements.order 순서, 매번 다음 공지로 돌아가며) */
    private java.util.List<Notice> notices() {
        java.util.List<Notice> out = new java.util.ArrayList<>();
        java.util.List<String> order = plugin.getConfig().getStringList("announcements.order");
        if (order.isEmpty()) order = java.util.List.of("menu", "boss", "pass", "dailyshop", "rules", "vote", "discord");
        for (String key : order) {
            Notice n = notice(key);
            if (n != null) out.add(n);
        }
        for (java.util.Map<?, ?> m : plugin.getConfig().getMapList("announcements.custom")) {
            Object title = m.get("title");
            if (title == null) continue;
            java.util.List<String> lines = new java.util.ArrayList<>();
            if (m.get("lines") instanceof java.util.List<?> l) for (Object o : l) lines.add(String.valueOf(o));
            Object cmd = m.get("command");
            out.add(new Notice(m.get("tag") == null ? "&b&l[ 공지 ]" : String.valueOf(m.get("tag")), String.valueOf(title), lines,
                    m.get("button") == null ? null : String.valueOf(m.get("button")), cmd == null ? null : String.valueOf(cmd), true, "&a클릭"));
        }
        return out;
    }

    private Notice notice(String key) {
        return switch (key) {
            case "menu" -> new Notice("<gradient:#A1FF52:#45FFF6><b>[ TIP ]</b></gradient>", "&f메뉴를 빠르게 여는 방법",
                    java.util.List.of("&7웅크린 상태(&fShift&7)에서 &fF 키&7를 누르면 어디서나 서버 메뉴가 열립니다."),
                    "[메뉴 열기]", "/메뉴", true, "&a클릭하여 서버 메뉴 열기");
            case "boss" -> {
                BossModule b = plugin.module(BossModule.class);
                if (b == null) yield null;
                boolean on = b.descended();
                yield new Notice("<gradient:#FFF200:#FFFCD4><b>[ ☀ 천공의 제단 ]</b></gradient>",
                        on ? "&e천공의 심판자가 강림해 있습니다!" : "&f천공의 심판자에게 도전하세요",
                        java.util.List.of(b.statusLine(),
                                "&7처치하면 전리품을 주사위로 나눠 가지며, 아주 드물게 &6천공의 심판자 클레이모어&7가 나옵니다."),
                        "[천공의 제단]", "/천공의제단", true, "&a클릭하여 천공의 제단 메뉴 열기");
            }
            case "pass" -> new Notice("<gradient:#FFD84D:#FF9F1C><b>[ 프리미엄 패스 ]</b></gradient>", "&f오늘의 일일 퀘스트는 확인하셨나요?",
                    java.util.List.of("&7퀘스트를 깨고 패스 레벨을 올려 보상을 받아 가세요."),
                    "[패스 열기]", "/pass", true, "&a클릭하여 프리미엄 패스 열기");
            case "dailyshop" -> Bukkit.getPluginManager().isPluginEnabled("DailyShop")
                    ? new Notice("<gradient:#FFE066:#FFB300><b>[ 일일 상점 ]</b></gradient>", "&f오늘의 특가 상품이 준비되어 있습니다",
                    java.util.List.of("&7상품은 매일 바뀌며, 하루 구매 수량이 정해져 있습니다."),
                    "[일일 상점]", "/dailyshop", true, "&a클릭하여 일일 상점 열기")
                    : null;
            case "rules" -> new Notice("<gradient:#FF5555:#FFB4B4><b>[ Security Notice ]</b></gradient>", "&f서버 규칙을 지켜 주세요!",
                    java.util.List.of("&7비매너 행위나 핵 사용은 즉시 처벌됩니다.", "&7문제가 되는 유저를 보면 &e/report &7로 신고해 주세요."),
                    "[신고하기]", "/report ", false, "&a클릭하여 /report 입력");
            case "vote" -> new Notice("<gradient:#7CFF00:#C8FFB0><b>[ 서버 추천 ]</b></gradient>", "&f서버를 추천하고 보상을 받으세요!",
                    java.util.List.of("&7추천 한 번이 서버에 큰 힘이 됩니다."),
                    "[추천하기]", "/마인리스트", true, "&a클릭하여 추천 링크 보기");
            case "discord" -> new Notice("<gradient:#3A35F7:#47B2FF><b>[ Discord ]</b></gradient>", "&f공식 디스코드에서 소식을 받아 보세요",
                    java.util.List.of("&7이벤트, 업데이트, 문의는 디스코드에서 진행됩니다."),
                    "[디스코드]", "/디스코드", true, "&a클릭하여 디스코드 링크 보기");
            default -> null;
        };
    }

    /** 공지 한 개를 전체에 보냄 */
    private void announce(Notice n) {
        java.util.List<net.kyori.adventure.text.Component> out = new java.util.ArrayList<>();
        out.add(Msg.c(" "));
        out.add(Msg.c(" " + n.tag() + " " + n.title()));
        for (String l : n.lines()) out.add(Msg.c("   " + l));
        if (n.button() != null && n.command() != null) {
            net.kyori.adventure.text.Component b = Msg.c("   &e&l" + n.button())
                    .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(Msg.c(n.hover())))
                    .clickEvent(n.run() ? net.kyori.adventure.text.event.ClickEvent.runCommand(n.command())
                            : net.kyori.adventure.text.event.ClickEvent.suggestCommand(n.command()));
            out.add(b);
        }
        out.add(Msg.c(" "));
        boolean sound = plugin.getConfig().getBoolean("announcements.sound", true);
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (net.kyori.adventure.text.Component c : out) p.sendMessage(c);
            if (sound) Msg.sound(p, "block.note_block.chime", 0.4f, 1.4f);
        }
        for (net.kyori.adventure.text.Component c : out) Bukkit.getConsoleSender().sendMessage(c);
    }

    /** 다음 공지 (돌아가며) */
    public void announceNext() {
        java.util.List<Notice> list = notices();
        if (list.isEmpty()) return;
        announce(list.get(Math.floorMod(announceIndex++, list.size())));
    }

    @Override
    public void secondTick() {
        if (!plugin.getConfig().getBoolean("announcements.enabled", true)) return;
        int interval = Math.max(60, (int) (plugin.getConfig().getDouble("announcements.interval-minutes", 15) * 60));
        if (++ticks < interval) return;
        ticks = 0;
        if (Bukkit.getOnlinePlayers().isEmpty()) return;
        announceNext();
    }

    /* ======================= 신고 ======================= */

    private void reportCmd(CommandSender s, String l, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        long now = System.currentTimeMillis();
        if (now - reportCooldown.getOrDefault(p.getUniqueId(), 0L) < 120_000) {
            Msg.send(p, "§c아직은 이 명령어를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요.");
            return;
        }
        String target = Cmd.arg(a, 0) == null ? "" : Msg.esc(a[0]);
        String reason = Cmd.rest(a, 1) == null ? "" : Msg.esc(Cmd.rest(a, 1));
        Msg.send(p, "§c&l[&f&l Security Notice &c&l] &7플레이어 &e" + target + "&7 님의 신고가 접수되었습니다. 곧 시스템에서 처리할 예정이니 기다려 주세요!");
        String report = "&c-----------------------------------------------------%nl%%nl%§c&l[&f&l Security Notice &c&l] &c&l신고가 접수되었습니다.%nl%&7%nl%&7신고한 유저 : &a" + p.getName()
                + "%nl%&7신고 대상 플레이어 이름 : &a" + target + "%nl%&7사유 : &a" + reason + "%nl%%nl%&c-----------------------------------------------------";
        for (String name : plugin.getConfig().getStringList("report-receivers")) {
            Player r = Bukkit.getPlayerExact(name);
            if (r != null) Msg.send(r, report);
        }
        for (Player r : Bukkit.getOnlinePlayers()) {
            if (r.hasPermission("wave.report.receive") && !plugin.getConfig().getStringList("report-receivers").contains(r.getName())) Msg.send(r, report);
        }
        plugin.getLogger().info("[신고] " + p.getName() + " -> " + target + " : " + Cmd.rest(a, 1));
        kr.wave.core.util.Discord.send("report", "🚨 신고 접수", "**" + p.getName() + "** → **" + (target.isEmpty() ? "-" : target) + "**",
                kr.wave.core.util.Discord.ORANGE, "사유", Cmd.rest(a, 1) == null ? "-" : Cmd.rest(a, 1),
                "위치", p.getWorld().getName() + " " + p.getLocation().getBlockX() + ", " + p.getLocation().getBlockY() + ", " + p.getLocation().getBlockZ());
        reportCooldown.put(p.getUniqueId(), now);
    }
}
