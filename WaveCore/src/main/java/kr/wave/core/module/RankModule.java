package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Fx;
import kr.wave.core.util.It;
import kr.wave.core.util.Fanfare;
import kr.wave.core.util.Msg;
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
        cmd("test2", ADMIN, (s, l, a) -> {
            if (s instanceof Player p) It.give(p, Items.supremeRoulette());
            console("minecraft:team modify default prefix '§7[유저] §7- '");
            console("minecraft:team modify ace prefix '§e[Ace] §7- §7'");
            console("minecraft:team modify supreme prefix '§a[💎] §bSupreme §7- '");
            console("minecraft:team modify exceed prefix '§a[💎] §6Exceed §7- '");
            console("minecraft:team modify peerles prefix '§4[💎] §cPeerless §7- '");
            console("minecraft:team add ultimate");
            console("minecraft:team modify ultimate prefix " + gradientPrefix("[👑] Ultimate", 0xFFE259, 0xFFA751));
            console("minecraft:scoreboard objectives add showhealth health '§c♥'");
        });
    }

    /** Ultimate: 금색 그라데이션 (Ace 의 연한 노랑과 구분되는 진한 금색) */
    /** Ultimate 승급에 필요한 누적 유료 캐시 */
    public static final long ULTIMATE_CASH = 400_000;
    public static final String ULTIMATE_COLORS = "#FFE259:#FFA751";
    public static final String ULTIMATE_LABEL = "<b><gradient:" + ULTIMATE_COLORS + ">[👑] Ultimate</gradient></b>";

    /** 팀 이름 앞에 붙는 글자(JSON): text 를 from → to 색으로 한 글자씩 칠하고 뒤에 회색 " - " */
    public static String gradientPrefixForTest(String text) {
        return gradientPrefix(text, 0xFFE259, 0xFFA751);
    }

    static String gradientPrefix(String text, int from, int to) {
        StringBuilder sb = new StringBuilder("[");
        int n = text.codePointCount(0, text.length());
        int i = 0;
        for (int off = 0; off < text.length(); ) {
            int cp = text.codePointAt(off);
            double t = n <= 1 ? 0 : (double) i++ / (n - 1);
            int r = (int) Math.round(((from >> 16) & 255) * (1 - t) + ((to >> 16) & 255) * t);
            int g = (int) Math.round(((from >> 8) & 255) * (1 - t) + ((to >> 8) & 255) * t);
            int b = (int) Math.round((from & 255) * (1 - t) + (to & 255) * t);
            sb.append(String.format("{\"text\":\"%s\",\"color\":\"#%02X%02X%02X\",\"bold\":true},", new String(Character.toChars(cp)), r, g, b));
            off += Character.charCount(cp);
        }
        return sb.append("{\"text\":\" - \",\"color\":\"gray\",\"bold\":false}]").toString();
    }

    private void rankUp(Player t, String rank) {
        String label, colors;
        switch (rank) {
            case "ace" -> {
                label = "&eAce";
                colors = "#FFF59D:#FFD54F";
            }
            case "supreme" -> {
                label = "&bSupreme";
                colors = "#80DEEA:#26C6DA";
            }
            case "exceed" -> {
                label = "&6Exceed";
                colors = "#FFCC80:#FFA726";
            }
            case "peerless" -> {
                label = "&cPeerless";
                colors = "#EF9A9A:#E53935";
            }
            case "ultimate" -> {
                label = ULTIMATE_LABEL;
                colors = ULTIMATE_COLORS;
            }
            default -> {
                return;
            }
        }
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
            MailModule mail = plugin.module(MailModule.class);
            if (total >= 30000 && !d.ranks.contains("ace")) {
                rankUp(p, "ace");
                console("minecraft:team join ace " + p.getName());
                d.titles.add("ace");
                mail.send(p.getUniqueId(), new ItemStack(Material.NETHERITE_INGOT, 10));
                mail.send(p.getUniqueId(), new ItemStack(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 10));
            }
            if (total >= 70000 && !d.ranks.contains("supreme")) {
                rankUp(p, "supreme");
                console("minecraft:team join supreme " + p.getName());
                d.titles.add("supreme");
                mail.send(p.getUniqueId(), Items.supremeRoulette());
            }
            if (total >= 130000 && !d.ranks.contains("exceed")) {
                rankUp(p, "exceed");
                console("minecraft:team join exceed " + p.getName());
                d.titles.add("exceed");
            }
            if (total >= 200000 && !d.ranks.contains("peerless")) {
                rankUp(p, "peerless");
                console("minecraft:team join peerles " + p.getName());
                d.titles.add("peerless");
                mail.send(p.getUniqueId(), Items.nickPaper("red", "Peerless 랭크 달성 보상입니다."));
            }
            if (total >= ULTIMATE_CASH && !d.ranks.contains("ultimate")) {
                rankUp(p, "ultimate");
                console("minecraft:team join ultimate " + p.getName());
                d.titles.add("ultimate");
                mail.send(p.getUniqueId(), Items.nickPaper("gradient", "Ultimate 랭크 달성 보상입니다."));
                mail.send(p.getUniqueId(), Items.weaponKey(5, null));
                mail.send(p.getUniqueId(), Items.heavenKey(3, null));
            }
        }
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
