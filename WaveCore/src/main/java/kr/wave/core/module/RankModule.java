package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Fx;
import kr.wave.core.util.It;
import kr.wave.core.util.Fanfare;
import kr.wave.core.util.Msg;
import kr.wave.core.util.RankPerks;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Particle;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;

import java.util.List;

/** rank.sk : 랭크 (Ace/Supreme/Exceed/Peerless), test.sk : 킬 특수 효과 */
public class RankModule extends Module {

    public RankModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("랭크업", ADMIN, (s, l, a) -> {
            Player t = Cmd.online(Cmd.arg(a, 0));
            if (t == null || a.length < 2) {
                Msg.send(s, "&c/랭크업 <플레이어> <Ace|supreme|exceed|peerless|ultimate>");
                return;
            }
            rankUp(t, a[1].toLowerCase());
        });
        cmd("랭크초기화", ADMIN, this::resetCmd);
    }

    /** Ultimate: 금색 그라데이션 (Ace 의 연한 노랑과 구분되는 진한 금색) */
    public static final String ULTIMATE_COLORS = "#FFE259:#FFA751";
    public static final String ULTIMATE_LABEL = "<gradient:" + ULTIMATE_COLORS + ">[👑] Ultimate</gradient>";

    /** 랭크 칭호 */
    public static String title(String rank) {
        return switch (rank) {
            case "ace" -> "&e[Ace]";
            case "supreme" -> "&b[💎] Supreme";
            case "exceed" -> "&6[💎] Exceed";
            case "peerless" -> "&c[💎] Peerless";
            case "ultimate" -> ULTIMATE_LABEL;
            default -> null;
        };
    }

    private void rankUp(Player t, String rank) {
        String label = title(rank);
        String colors = switch (rank) {
            case "ace" -> "#FFF59D:#FFD54F";
            case "supreme" -> "#80DEEA:#26C6DA";
            case "exceed" -> "#FFCC80:#FFA726";
            case "peerless" -> "#EF9A9A:#E53935";
            case "ultimate" -> ULTIMATE_COLORS;
            default -> null;
        };
        if (colors == null) return;
        console("lp user " + t.getName() + " parent set " + rank);
        PlayerData d = data(t);
        d.ranks.add(rank);
        plugin.store().save(d);
        Fanfare.shine(t, colors);
        Fanfare.announce(colors, "RANK UP", null, "&e" + t.getName() + " &f님이 " + label + " &f랭크로 승급했습니다!");
        Msg.title(t, "<gradient:" + colors + "><b>RANK UP</b></gradient>", label, 10, 70, 20);
        for (org.bukkit.entity.Player o : org.bukkit.Bukkit.getOnlinePlayers()) Msg.sound(o, "ui.toast.challenge_complete", o == t ? 1f : 0.6f, 1.2f);
    }

    private void resetCmd(CommandSender s, String l, String[] a) {
        OfflinePlayer t = Cmd.offline(Cmd.arg(a, 0));
        if (t == null) {
            Msg.send(s, "&c/랭크초기화 <플레이어>");
            return;
        }
        PlayerData d = plugin.store().get(t);
        d.ranks.clear();
        plugin.store().saveAuto(d);
        console("minecraft:team leave " + a[0]);
        console("lp user " + a[0] + " parent set default");
        Msg.send(s, "&a[System] &7플레이어 &a" + a[0] + "&7 님의 랭크가 &c초기화 &7되었습니다.");
    }

    /** 누적 유료 캐시에 따라 자동 승급 */
    @Override
    public void secondTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = data(p);
            long total = d.exMoneyTotal;
            for (String rank : RANKS) {
                if (total < RankPerks.cash(rank) || d.ranks.contains(rank)) continue;
                rankUp(p, rank);
                if (!rank.equals("ultimate")) console("minecraft:team join " + (rank.equals("peerless") ? "peerles" : rank) + " " + p.getName());
                d.titles.add(rank);
                for (Reward r : rewards(plugin, rank)) r.give().accept(p);
                Msg.send(p, "&e[!] &f" + title(rank) + " &f랭크 달성 보상이 도착했습니다! &7(아이템은 /우편함, 상자 키는 바로 지급)");
            }
            weeklyMail(p, d);   // 승급을 모두 마친 뒤: 그 순간 가장 높은 랭크의 금액
        }
    }

    public static final String[] RANKS = {"ace", "supreme", "exceed", "peerless", "ultimate"};

    /** 랭크 달성 보상 한 줄: 랭크 창에 보이는 글자 + 지급 (창 목록과 실제 지급이 같은 표) */
    public record Reward(String label, java.util.function.Consumer<Player> give) {
    }

    private static Reward mail(WaveCore pl, String label, java.util.function.Supplier<ItemStack> item) {
        return new Reward(label, p -> pl.module(MailModule.class).send(p.getUniqueId(), item.get()));
    }

    /** 상자 키 (가상 키: 상자 메뉴에서 바로 사용) */
    private static Reward keys(WaveCore pl, String label, String crate, int n) {
        return new Reward(label + " &7x " + n, p -> {
            CrateModule cm = pl.module(CrateModule.class);
            var c = cm == null ? null : cm.crate(crate);
            if (c != null) cm.giveKeys(p, c, n, false);
            else pl.getLogger().warning("[랭크] 달성 보상 상자 '" + crate + "' 를 찾을 수 없습니다.");
        });
    }

    private static Reward check(WaveCore pl, String rank, long amount) {
        String name = rank.substring(0, 1).toUpperCase() + rank.substring(1);
        return mail(pl, "&e[🪙] 캐시 수표 &f" + Msg.num(amount) + "원", () -> Items.check(amount, name + " 랭크 달성 보상"));
    }

    private static final String K_WEAPON = "<gradient:#67BFE8:#755C6E>다양한 무기 룰렛 키</gradient>", K_HEAVEN = "<gradient:#F83131:#00FF4F>천국과 지옥 룰렛 키</gradient>",
            K_SEALED = "<gradient:#3DE8FA:#FFFFFF>Sealed Master Power 키</gradient>", K_RUINER = "<gradient:#FF0000:#530427>The Ruiner's Grudge 키</gradient>",
            K_CHRONOS = "<gradient:#BFA66E:#FFE2E2:#B2D6B6>Chronos's Judgment 키</gradient>", ALTAR = "<gradient:#FFF200:#FFFCD4>[☀] 천공의 제단 이동권</gradient>";

    /** 랭크 달성 보상 (랭크가 오를수록 커짐). 아이템은 우편함, 상자 키는 가상 키로 바로 */
    public static List<Reward> rewards(WaveCore pl, String rank) {
        return switch (rank) {
            case "ace" -> List.of(
                    mail(pl, "&f네더라이트 주괴 &7x 10", () -> new ItemStack(Material.NETHERITE_INGOT, 10)),
                    mail(pl, "&f네더라이트 업그레이드 형판 &7x 10", () -> new ItemStack(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 10)),
                    keys(pl, K_WEAPON, "combat", 3),
                    check(pl, rank, 10_000));
            case "supreme" -> List.of(
                    keys(pl, K_WEAPON, "combat", 5),
                    keys(pl, K_HEAVEN, "enderpearl", 3),
                    mail(pl, "&6마법이 부여된 황금 사과 &7x 2", () -> new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 2)),
                    check(pl, rank, 30_000));
            case "exceed" -> List.of(
                    keys(pl, K_SEALED, "sealedp", 3),
                    keys(pl, K_WEAPON, "combat", 5),
                    mail(pl, "&6마법이 부여된 황금 사과 &7x 4", () -> new ItemStack(Material.ENCHANTED_GOLDEN_APPLE, 4)),
                    check(pl, rank, 50_000));
            case "peerless" -> List.of(
                    mail(pl, "&a닉네임 색상 변경권 &c&l(Red)", () -> Items.nickPaper("red", "Peerless 랭크 달성 보상입니다.")),
                    keys(pl, K_RUINER, "theruiner", 3),
                    keys(pl, K_SEALED, "sealedp", 3),
                    mail(pl, ALTAR + " &7x 3", () -> { ItemStack t = Items.altarTicket(); t.setAmount(3); return t; }),
                    check(pl, rank, 100_000));
            case "ultimate" -> List.of(
                    keys(pl, K_CHRONOS, "chronos", 3),
                    keys(pl, K_RUINER, "theruiner", 5),
                    keys(pl, K_SEALED, "sealedp", 5),
                    mail(pl, ALTAR + " &7x 5", () -> { ItemStack t = Items.altarTicket(); t.setAmount(5); return t; }),
                    check(pl, rank, 200_000));
            default -> List.of();
        };
    }

    /* ======================= Ultimate 혜택 ======================= */

    /** 입장 메시지 한 줄 (%name% 자리에 이름): [👑] Ultimate | 이름님이 접속했습니다. */
    public static String joinLine(String name) {
        return Module.joinLine(ULTIMATE_LABEL, name, "<gradient:" + ULTIMATE_COLORS + ">님이 접속했습니다.</gradient>");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = data(p);
        if (!d.ranks.contains("ultimate") || e.joinMessage() == null) return;
        RankingModule rk = plugin.module(RankingModule.class);
        if (rk != null && !rk.resolveJoin(p).equals("ultimate")) return;   // Ultimate 칭호를 달았을 때만
        CoreModule core = plugin.module(CoreModule.class);
        String nick = nickName(d.nickColor, p.getName(), "&f");
        net.kyori.adventure.text.Component name = core == null ? Msg.c(nick) : core.nameTag(p, nick);
        e.joinMessage(Msg.fill(joinLine("%name%"), "%name%", name));
        later(10, () -> {
            if (!p.isOnline()) return;
            Fx.shockwave(p.getLocation().add(0, 0.1, 0), Fx.rgb(0xFFC233), 3.0, 12);
            Fx.burst(p.getLocation().add(0, 1.2, 0), Particle.TOTEM_OF_UNDYING, 40, 0.4);
            for (Player o : Bukkit.getOnlinePlayers()) Msg.sound(o, "block.bell.use", 0.4f, 1.3f);
        });
    }

    /** 서버가 꽉 찼을 때도 Ultimate 는 들어올 수 있음 (예약 입장) */
    @EventHandler(priority = EventPriority.HIGH)
    public void onLogin(org.bukkit.event.player.PlayerLoginEvent e) {
        if (e.getResult() != org.bukkit.event.player.PlayerLoginEvent.Result.KICK_FULL) return;
        if (plugin.store().get(e.getPlayer().getUniqueId()).ranks.contains("ultimate")) e.allow();
    }

    /** 이번 주 랭크 우편 (접속 중일 때 한 번): 가진 가장 높은 랭크의 캐시 수표 */
    private void weeklyMail(Player p, PlayerData d) {
        String top = RankPerks.top(d);
        long cash = top == null ? 0 : RankPerks.exact(top, "weekly-cash");
        if (cash <= 0) return;
        String week = java.time.LocalDate.now().with(java.time.DayOfWeek.MONDAY).toString();
        if (week.equals(d.rankMailWeek)) return;
        d.rankMailWeek = week;
        String name = top.substring(0, 1).toUpperCase() + top.substring(1);
        plugin.module(MailModule.class).send(p.getUniqueId(), Items.check(cash, name + " 주간 우편"));
        Msg.send(p, "&e[ " + name + " ] &f이번 주 " + name + " 우편이 도착했습니다! &7(캐시 수표 " + Msg.num(cash) + "원 · /우편함)");
        Msg.sound(p, "entity.player.levelup", 0.6f, 1.6f);
        plugin.store().save(d);
    }

    /* ======================= 킬 특수 효과 ======================= */

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer == victim) return;
        Location loc = victim.getLocation();
        // 크라운 처치 알림 표식이 켜져 있으면 크라운 연출(CoreModule)만, 기존 킬 특수 효과는 쓰지 않음
        if (data(killer).crownKill) return;
        switch (data(killer).killEffect) {
            case 1 -> Fx.lightning(loc);
            case 2 -> {
                Location fl = loc.clone().subtract(0, 0.1, 0);
                Firework fw = loc.getWorld().spawn(fl, Firework.class, f -> {
                    FireworkMeta meta = f.getFireworkMeta();
                    meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.STAR).flicker(true).trail(true)
                            .withColor(Color.RED, Color.WHITE).withFade(Color.BLACK).build());
                    meta.setPower(0);
                    f.setFireworkMeta(meta);
                });
                later(1, fw::detonate);
            }
            case 3 -> {
                Fx.lightning(loc);
                Fx.p(loc, Particle.EXPLOSION_EMITTER, 20, 1, 1, 1, 0.1);
                Msg.sound(killer, "entity.wither.spawn", 2, 1);
                Msg.sound(killer, "entity.dragon_fireball.explode", 2, 1.5f);
            }
            case 4 -> {   // Ultimate: 황금 번개 + 토템 빛 + 금빛 파동
                Fx.lightning(loc);
                Fx.burst(loc.clone().add(0, 1, 0), Particle.TOTEM_OF_UNDYING, 60, 0.5);
                Fx.shockwave(loc.clone().add(0, 0.1, 0), Fx.rgb(0xFFC233), 3.0, 10);
                Msg.sound(killer, "ui.toast.challenge_complete", 1, 1.6f);
            }
            default -> {
            }
        }
    }
}
