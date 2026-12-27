package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Fx;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.function.Supplier;

/**
 * 오버 로드: Ultimate 랭크 달성 후 유료 캐시 75,000 을 모을 때마다 휘장 1개, 휘장 수만큼 ★ 보상 수령
 */
public class OverlordModule extends Module {

    private static final String TITLE = "<b><gradient:#FFF176:#FFB732>OVER LORD</gradient></b>";

    /** ★ 단계별 보상 (이름, 아이콘, 설명 두 줄) */
    private record Star(int n, String name, Material icon, String... desc) {
    }

    private static final Star[] STARS = {
            new Star(1, "&e500,000 캐시", Material.GOLD_INGOT,
                    "&7왕좌에 오른 첫걸음을 기념하는 축하금.", "&f받는 즉시 &e캐시 &f로 들어옵니다."),
            new Star(2, "&e천공의 제단 이동권 &f10개", Material.PAPER,
                    "&7구름 위 <gradient:#FFF200:#FFFCD4>천공의 제단</gradient>&7으로 언제든 날아가세요.", "&e이동권 &f10장을 받습니다."),
            new Star(3, "<gradient:#F5E400:#95FFBE>The Echoes of Natural</gradient> &f키 30개", Material.LIME_DYE,
                    "&7숲의 메아리가 잠든 상자의 열쇠.", "&f상자를 &a30번 &f열 수 있습니다."),
            new Star(4, "&a배낭 슬롯 증가 &f1줄 &7(2줄 → 3줄)", Material.CHEST,
                    "&7더 많은 전리품을 짊어지고 다니세요.", "&f배낭이 &a3줄 &f로 늘어납니다. &8(영구)"),
            new Star(5, "<gradient:#29FF00:#EEEEEE>Legendary 무기 교환권</gradient>", Material.DIAMOND_SWORD,
                    "&7네 전설 세트 중 마음에 드는 하나를 고르세요.", "&f무기 · 방어구 8종 중 &a1개 &f선택."),
            new Star(6, "&e750,000 캐시", Material.GOLD_BLOCK,
                    "&7여섯 번째 휘장, 금고가 한층 무거워집니다.", "&f받는 즉시 &e캐시 &f로 들어옵니다."),
            new Star(7, "<gradient:#FFF176:#FFB732>OVER LORD - 칭호</gradient>", Material.OAK_SIGN,
                    "&7칭호를 달고 접속하면 서버 전체가 알게 됩니다.", "&6황금 파동 &f· &e빛기둥 &f· &6종소리&f와 함께 강림."),
            new Star(8, "<gradient:#FFF176:#FFB732>OVER LORD - 크라운 킬 알림 표식</gradient>", Material.GOLDEN_HELMET,
                    "&7처치 알림 맨 앞에 &6👑 &7왕관이 새겨집니다.", "&f좌표까지 금빛으로 빛나는 &6왕관 연출&f."),
            new Star(9, "<gradient:#FFF176:#FFB732>OVER LORD 닉네임 색상 - Gradient Gold (영구)</gradient>", Material.NAME_TAG,
                    "&7이름 자체가 황금빛으로 물듭니다.", "&f닉네임 색상이 <gradient:#FFF176:#FFB732>Gradient Gold</gradient>&f로."),
            new Star(10, "<gradient:#FFF176:#FFB732>전설의 무기 교환권</gradient>", Material.NETHER_STAR,
                    "&7마지막 휘장, 가장 강한 무기를 손에 넣으세요.", "&c전설 무기 3종 &f중 &a1개 &f선택."),
    };
    private static final int[] SLOTS = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24};

    public static final String OVERLORD_TITLE = "<b><gradient:#FFF176:#FFB732>[👑] OVER LORD</gradient></b>";

    public OverlordModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("오버로드", null, (s, l, a) -> {
            if (Cmd.isPlayer(s)) open((Player) s);
        }, "overlord");
    }

    /* ======================= 진행도 ======================= */

    private long start() {
        return plugin.getConfig().getLong("overlord.start", kr.wave.core.util.RankPerks.cash("ultimate"));
    }

    private long per() {
        return Math.max(1, plugin.getConfig().getLong("overlord.per-insignia", 75_000));
    }

    public boolean unlocked(PlayerData d) {
        SeasonModule sm = plugin.module(SeasonModule.class);
        return d.ranks.contains("ultimate") && (sm == null || sm.featureOpen(SeasonModule.OVERLORD));
    }

    /** 모은 휘장 수 (Ultimate 달성 기준 금액 이후 75,000 유료 캐시마다 1개, 최대 10) */
    public int insignias(PlayerData d) {
        if (!unlocked(d)) return 0;
        return (int) Math.max(0, Math.min(10, (d.exMoneyTotal - start()) / per()));
    }

    /** 다음 휘장까지 남은 유료 캐시 */
    private long untilNext(PlayerData d) {
        long over = Math.max(0, d.exMoneyTotal - start());
        return per() - over % per();
    }

    /** 휘장이 늘면 본인에게 알림 (유료 캐시는 여러 곳에서 늘어서 매초 확인). 처음 · 줄었을 때는 알림 없이 맞춤 */
    @Override
    public void secondTick() {
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            PlayerData d = data(p);
            int have = insignias(d);
            if (have == d.insigniaSeen) continue;
            boolean gained = d.insigniaSeen >= 0 && have > d.insigniaSeen;
            d.insigniaSeen = have;
            plugin.store().saveAuto(d);
            if (!gained) continue;
            kr.wave.core.util.Fanfare.tell(p, "#FFF176:#FFB732", "👑 OVER LORD", "&f휘장 &e" + have + "&f개 획득",
                    "&f오버 로드 휘장을 획득했습니다! &7(보유 <gradient:#FFF176:#FFB732>" + "★".repeat(have) + "</gradient>&8" + "★".repeat(10 - have) + "&7)",
                    "&e★" + have + " 보상 &f" + STARS[have - 1].name() + Msg.josa(STARS[have - 1].name(), "을/를") + " 받을 수 있습니다.",
                    "&7/오버로드 에서 수령하세요.");
        }
    }

    /* ======================= GUI ======================= */

    public void open(Player p) {
        PlayerData d = data(p);
        boolean unlocked = unlocked(d);
        int have = insignias(d);
        Gui g = new Gui(5, "&8&lOver Lord");
        It head = It.of(Material.PLAYER_HEAD).skull(p).name(TITLE)
                .lore("", "&7Ultimate 랭크 달성 시 해제됩니다.", "&7Ultimate 달성 후 유료 캐시를 75,000 모을 때마다 휘장 한 개가 누적됩니다.", "",
                        unlocked ? "&f상태 : &a해제됨" : "&f상태 : &c잠김 &7(Ultimate 랭크 필요)",
                        "&f보유 휘장 : <gradient:#FFF176:#FFB732>" + "★".repeat(have) + "</gradient>&8" + "★".repeat(10 - have) + " &7(" + have + "/10)",
                        unlocked && have < 10 ? "&f다음 휘장까지 : &6" + Msg.num(untilNext(d)) + " &7유료 캐시" : "");
        if (unlocked) head.ench(Enchantment.UNBREAKING, 1);
        g.set(4, head.hide().build());
        for (int i = 0; i < STARS.length; i++) {
            Star st = STARS[i];
            boolean claimed = d.overlordClaimed.contains(st.n());
            boolean ready = unlocked && have >= st.n() && !claimed;
            String state = claimed ? "&a수령 완료" : ready ? "&e수령 가능" : !unlocked ? "&c잠김 (Ultimate 랭크 필요)" : "&c휘장 " + st.n() + "개 필요 &7(보유 " + have + "개)";
            It b = It.of(claimed ? Material.LIME_DYE : st.icon())
                    .name((claimed ? "&a" : ready ? "<gradient:#FFF176:#FFB732>" : "&7") + "★" + st.n() + (ready ? "</gradient>" : ""))
                    .lore("", st.name(), "", st.desc()[0], st.desc()[1], "", "&7상태 : " + state, ready ? "&e클릭하여 수령" : "");
            if (ready) b.ench(Enchantment.UNBREAKING, 1);
            g.set(SLOTS[i], b.hide().build(), e -> claim(p, st));
        }
        g.nav(p, () -> p.performCommand("메뉴")).fill().open(p);
    }

    private void claim(Player p, Star st) {
        PlayerData d = data(p);
        if (d.overlordClaimed.contains(st.n())) {
            Msg.send(p, "&c이미 수령한 보상입니다.");
            Gui.denySound(p);
            return;
        }
        if (!unlocked(d)) {
            Msg.send(p, "&c오버 로드는 Ultimate 랭크 달성 시 해제됩니다.");
            Gui.denySound(p);
            return;
        }
        if (insignias(d) < st.n()) {
            Msg.send(p, "&c휘장이 부족합니다. &7(필요 " + st.n() + "개, 보유 " + insignias(d) + "개)");
            Gui.denySound(p);
            return;
        }
        d.overlordClaimed.add(st.n());
        switch (st.n()) {
            case 1 -> d.money += 500_000;
            case 2 -> It.give(p, Items.altarTicket(), 10);
            case 3 -> {
                CrateModule cm = plugin.module(CrateModule.class);
                CrateModule.Crate c = cm == null ? null : cm.crate(plugin.getConfig().getString("special-shop.echoes-voucher.crate", "TheEchoesOfNatural"));
                if (c != null) cm.giveKeys(p, c, 30, false);
            }
            case 4 -> d.backpackRows = Math.max(d.backpackRows, 3);
            case 5 -> It.give(p, Items.legendVoucher());
            case 6 -> d.money += 750_000;
            case 7 -> {   // OVER LORD 칭호 (특수 기능: 입장 메시지), 받으면 바로 달아 줌
                d.titles.add("overlord");
                d.activeTitle = "overlord";
                plugin.module(CoreModule.class).applyTitle(p, "overlord", MenuModule.titlePrefix("overlord"));
            }
            case 8 -> {
                d.crownOwned = true;
                d.crownKill = true;
            }
            case 9 -> {
                d.nickPapers.add("gradient");
                plugin.module(CoreModule.class).applyNickColor(p, 5);
            }
            case 10 -> It.give(p, Items.mythicVoucher());
            default -> {
            }
        }
        plugin.store().save(d);
        Msg.send(p, "<gradient:#FFF176:#FFB732><b>[👑 OVER LORD]</b></gradient> &f★" + st.n() + " 보상 " + st.name() + " &f" + Msg.josa(st.name(), "을/를") + " 수령했습니다!");
        Msg.sound(p, "ui.toast.challenge_complete", 0.8f, 1.2f);
        Fx.burst(p.getLocation().add(0, 1.2, 0), Particle.TOTEM_OF_UNDYING, 50, 0.4);
        Fx.ring(p.getLocation().add(0, 2.2, 0), 0.6, 20, Fx.rgb(0xFFB732), 1.2f);
        later(1, () -> open(p));
    }

    /* ======================= 무기 교환권 ======================= */

    @EventHandler(priority = EventPriority.HIGH)
    public void onVoucher(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || inRoulette(e.getPlayer())) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        String n = Msg.name(p.getInventory().getItemInMainHand());
        if (n.equals(Items.N_LEGEND_VOUCHER) || n.equals(Items.N_LEGEND_VOUCHER_OLD)) {
            e.setCancelled(true);
            // 얼어붙은 제왕 -> 파괴 -> 공허 -> 철학자
            // 세트별 세로 2칸 (위: 무기, 아래: 같은 세트 방어구)
            chooseAt(p, n, "&8&lLegendary 무기 교환", 4, new int[]{10, 19, 12, 21, 14, 23, 16, 25},
                    Items::sealedSword, Items::sealedWings, Items::ruinerScythe, Items::ruinerPants,
                    Items::voidBow, Items::voidChest, Items::aristotlePickaxe, Items::russellHelmet);
        } else if (n.equals(Items.N_MYTHIC_VOUCHER) || n.equals(Items.N_MYTHIC_VOUCHER_OLD)) {
            e.setCancelled(true);
            // 스킬 -> 천공 -> 프로스트
            choose(p, n, "&8&l전설의 무기 교환", Items::newCharacteristic, Items::claymoreSd, Items::frostGrave);
        }
    }

    @SafeVarargs
    private void choose(Player p, String voucher, String title, Supplier<ItemStack>... options) {
        chooseAt(p, voucher, title, 3, new int[]{11, 13, 15}, options);
    }

    @SafeVarargs
    private void chooseAt(Player p, String voucher, String title, int rows, int[] slots, Supplier<ItemStack>... options) {
        Gui g = new Gui(rows, title);
        for (int i = 0; i < options.length && i < slots.length; i++) {
            Supplier<ItemStack> opt = options[i];
            ItemStack shown = opt.get();
            SeasonModule sm = plugin.module(SeasonModule.class);
            if (sm != null && sm.notYet(shown)) {   // 아직 열리지 않은 시즌 무기만 막음. 지난 한정 무기는 교환 가능 (교환권은 그대로)
                var lm = shown.getItemMeta();
                lm.lore(Msg.append(lm.lore(), "%nl%&c🔒 " + sm.closedText(shown) + " &7- 지금은 교환할 수 없습니다."));
                shown.setItemMeta(lm);
                g.set(slots[i], shown, e -> Gui.denySound(p));
                continue;
            }
            var meta = shown.getItemMeta();
            java.util.List<net.kyori.adventure.text.Component> lore = meta.lore() == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(meta.lore());
            lore = Msg.append(lore, "&e클릭하여 이 무기로 교환");
            meta.lore(lore);
            shown.setItemMeta(meta);
            g.set(slots[i], shown, e -> {
                if (!takeVoucher(p, voucher)) {
                    Msg.send(p, "&c교환권이 없습니다.");
                    Gui.denySound(p);
                    p.closeInventory();
                    return;
                }
                ItemStack got = opt.get();
                It.give(p, got);
                p.closeInventory();
                Msg.send(p, "<color:#FFF9C8><b>[👑]</b></color> &f" + Items.describeShort(got) + " &f" + Msg.josa(Items.describeShort(got), "으로/로") + " 교환했습니다!");
                BossModule boss = plugin.module(BossModule.class);
                CollectionModule col = plugin.module(CollectionModule.class);
                String how = "&e" + p.getName() + " &f님이 <gradient:#FFF176:#FFB732>전설의 무기 교환권</gradient>&f으로";   // 공지 대상(클레이모어 · 프로스트 · 초승달)은 전설의 무기 교환권에만 있음
                if (Msg.nameIs(got, Items.N_CLAYMORE_SD) && boss != null) {
                    boss.claymoreFanfare(p, got, how);   // 제단에서 얻었을 때와 같은 연출
                } else if (col == null || !col.fanfare(p, got, how)) {   // 프로스트 그레이브 · 초승달의 서약: 컬렉션 획득 공지
                    Msg.sound(p, "ui.toast.challenge_complete", 0.8f, 1.2f);
                    Fx.burst(p.getLocation().add(0, 1.2, 0), Particle.TOTEM_OF_UNDYING, 60, 0.4);
                }
            });
        }
        g.nav(p, null).fill().open(p);
    }

    private boolean takeVoucher(Player p, String name) {
        ItemStack[] inv = p.getInventory().getStorageContents();
        for (int i = 0; i < inv.length; i++) {
            if (!Msg.nameIs(inv[i], name)) continue;
            if (inv[i].getAmount() <= 1) p.getInventory().setItem(i, null);
            else inv[i].setAmount(inv[i].getAmount() - 1);
            return true;
        }
        return false;
    }

    /* ======================= 입장 ======================= */

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = data(p);
        if (e.joinMessage() == null) return;
        RankingModule rk = plugin.module(RankingModule.class);
        if (rk == null || !rk.resolveJoin(p).equals("overlord")) return;   // OVER LORD 칭호를 달았을 때만
        CoreModule core = plugin.module(CoreModule.class);
        net.kyori.adventure.text.Component name = core == null ? Msg.c(nickName(d.nickColor, p.getName(), "&f"))
                : core.nameTag(p, nickName(d.nickColor, p.getName(), "&f"));
        // 한 줄: ✦ 👑 OVER LORD ✦  닉네임  님이 강림하셨습니다  (양옆 금빛 깜빡임)
        e.joinMessage(Msg.fill(joinLine(OVERLORD_TITLE, "%name%", "<gradient:#FFE9A8:#FFB732>님이 접속했습니다.</gradient>"), "%name%", name));
        later(10, () -> {
            if (!p.isOnline()) return;
            // 강림 연출: 발밑 황금 원 + 빛기둥 + 왕관 고리, 모두에게 종소리와 액션바
            org.bukkit.Location l = p.getLocation();
            Fx.shockwave(l.clone().add(0, 0.1, 0), Fx.rgb(0xFFB732), 3.0, 12);
            Fx.pillar(l, 8, Fx.rgb(0xFFF176), Particle.END_ROD);
            Fx.ring(l.clone().add(0, 2.3, 0), 0.55, 20, Fx.rgb(0xFFB732), 1.3f);
            Fx.burst(l.clone().add(0, 1.2, 0), Particle.TOTEM_OF_UNDYING, 40, 0.4);
            for (Player o : org.bukkit.Bukkit.getOnlinePlayers()) {
                Msg.sound(o, "block.bell.use", 0.5f, 1.0f);
                if (o != p) Msg.actionBar(o, "<gradient:#FFF176:#FFB732><b>👑 OVER LORD</b></gradient> &f" + p.getName() + " <gradient:#FFE9A8:#FFB732>님이 강림하셨습니다</gradient>");
            }
            later(6, () -> {
                for (Player o : org.bukkit.Bukkit.getOnlinePlayers()) Msg.sound(o, "block.bell.use", 0.5f, 1.4f);
            });
        });
    }
}
