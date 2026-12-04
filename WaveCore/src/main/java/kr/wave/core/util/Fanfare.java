package kr.wave.core.util;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * 특별 아이템 획득 전체 공지 (보스 전리품 'Arbiter of Heaven' 형식으로 통일)
 *   ──────── (그라데이션 줄)
 *        ✦ 제목 ✦
 *     how (예: OOO 님이 주사위 87 (으)로)
 *     [아이템 이름] 를 획득했습니다!   (이름에 마우스를 올리면 아이템 설명)
 *   ────────
 * 얻은 사람: 빛기둥 · 토템 · 번개 · 충격파 · 타이틀 · 효과음
 */
public final class Fanfare {

    private Fanfare() {
    }

    /**
     * w: 얻은 사람 (오프라인이면 null), item: 마우스를 올렸을 때 보일 아이템, name: 채팅에 보일 아이템 이름(색 포함)
     * colors: 그라데이션 색 ("#FFF200:#F6E47C:#FFFCD4"), title: 가운데 제목, how: 앞 문장, josa: 을/를
     */
    public static void broadcast(Player w, ItemStack item, String name, String colors, String title, String how, String josa) {
        String first = colors.split(":")[0];
        if (w != null) {
            org.bukkit.Color c = Fx.rgb(Integer.parseInt(first.substring(1), 16));
            Fx.pillar(w.getLocation(), 12, c, Particle.END_ROD);
            Fx.burst(w.getLocation().add(0, 1, 0), Particle.TOTEM_OF_UNDYING, 120, 0.6);
            Msg.sound(w, "ui.toast.challenge_complete", 1, 1);
            Msg.title(w, "<gradient:" + colors + "><b>" + title + "</b></gradient>", name, 10, 70, 20);
            // 번개(피해 없음) · 큰 충격파 · 주변에 들리는 신호기 소리
            Msg.soundAt(w.getLocation(), "block.beacon.activate", 10, 1);
            Fx.lightning(w.getLocation());
            Fx.shockwave(w.getLocation().add(0, 0.1, 0), c, 6, 14);
        }
        Component it = Msg.hoverItem(item, name);
        String line = "<gradient:" + colors + "><st>                                                            </st></gradient>";
        Msg.broadcast(" ");
        Msg.broadcast(line);
        Msg.broadcast(" ");
        Msg.broadcast("            <b><gradient:" + colors + ">✦ " + title + " ✦</gradient></b>");
        Msg.broadcast(" ");
        Msg.broadcastItem("  " + how, it);
        Msg.broadcastItem("  " + Msg.ITEM + " &f" + josa + " 획득했습니다!", it);
        Msg.broadcast(" ");
        Msg.broadcast(line);
        Msg.broadcast(" ");
        for (Player o : Bukkit.getOnlinePlayers()) Msg.sound(o, "ui.toast.challenge_complete", 0.6f, 1.2f);
    }

    private static final String BAR = "                                                            ";

    /** 같은 틀 (선 · ✦ 제목 ✦ · 문장 · 선) 을 한 사람에게 보냄. extra 는 문장 아래에 붙일 줄 (없으면 null) */
    private static void frame(CommandSender to, String colors, String title, Component extra, String[] lines) {
        String line = "<gradient:" + colors + "><st>" + BAR + "</st></gradient>";
        Msg.send(to, " ");
        Msg.send(to, line);
        Msg.send(to, " ");
        Msg.send(to, "            <b><gradient:" + colors + ">✦ " + title + " ✦</gradient></b>");
        Msg.send(to, " ");
        for (String l : lines) Msg.send(to, "  " + l);
        if (extra != null) to.sendMessage(extra);
        Msg.send(to, " ");
        Msg.send(to, line);
        Msg.send(to, " ");
    }

    /** 아이템 없는 전체 공지 (레벨 · 랭크 · 첫 접속 …). extra: 보는 사람마다 붙일 줄 (null 이면 없음) */
    public static void announce(String colors, String title, java.util.function.Function<CommandSender, Component> extra, String... lines) {
        java.util.List<CommandSender> to = new java.util.ArrayList<>(Bukkit.getOnlinePlayers());
        to.add(Bukkit.getConsoleSender());
        for (CommandSender v : to) frame(v, colors, title, extra == null ? null : extra.apply(v), lines);
    }

    /** 한 사람에게만, 채팅 상자만 (화면 제목 · 효과음은 이미 다른 연출이 냈을 때) */
    public static void box(Player p, String colors, String title, String... lines) {
        frame(p, colors, title, null, lines);
    }

    /** 한 사람에게만 (레벨업처럼 개인 알림) + 화면 가운데 제목 · 효과음 */
    public static void tell(Player p, String colors, String title, String subtitle, String... lines) {
        frame(p, colors, title, null, lines);
        Msg.title(p, "<gradient:" + colors + "><b>" + title + "</b></gradient>", subtitle, 10, 50, 15);
        Msg.sound(p, "ui.toast.challenge_complete", 0.8f, 1.2f);
    }

    /** 얻은 사람 연출: 빛기둥 · 토템 */
    public static void shine(Player w, String colors) {
        if (w == null) return;
        org.bukkit.Color c = Fx.rgb(Integer.parseInt(colors.split(":")[0].substring(1), 16));
        Fx.pillar(w.getLocation(), 12, c, Particle.END_ROD);
        Fx.burst(w.getLocation().add(0, 1, 0), Particle.TOTEM_OF_UNDYING, 120, 0.6);
    }
}
