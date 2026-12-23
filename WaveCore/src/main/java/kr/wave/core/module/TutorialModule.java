package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Fx;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 튜토리얼: 처음 들어온 플레이어에게 서버 기능을 하나씩 해보게 하고, 모두 마치면 보상
 * 진행은 화면 위 보스바로 안내, /튜토리얼 로 목록 확인
 */
public class TutorialModule extends Module {

    /** 단계: 키, 할 일, 아이콘 */
    private record Step(String id, String text, Material icon) {
    }

    private static final List<Step> STEPS = List.of(
            new Step("menu", "&fShift + F &7로 서버 메뉴 열기", Material.COMPASS),
            new Step("warp", "&f서버 메뉴 → 이동 메뉴 &7열기", Material.ENDER_PEARL),
            new Step("shop", "&f상점 &7열기 &8(/상점)", Material.EMERALD),
            new Step("backpack", "&f배낭 &7열기 &8(/배낭)", Material.CHEST),
            new Step("crate", "&f아이템 뽑기 &7메뉴 열기 &8(/상자)", Material.MAGMA_CREAM),
            new Step("pass", "&f프리미엄 패스 &7열기 &8(/pass)", Material.EXPERIENCE_BOTTLE),
            new Step("collection", "&f컬렉션 &7확인하기 &8(/컬렉션)", Material.NETHER_STAR),
            new Step("wild", "&f야생 &7으로 이동하기 &8(이동 메뉴 → 야생)", Material.GRASS_BLOCK));

    private final Map<UUID, BossBar> bars = new HashMap<>();

    public TutorialModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("튜토리얼", null, (s, l, a) -> {
            if (Cmd.isPlayer(s)) open((Player) s);
        }, "tutorial");
        cmd("가이드", null, (s, l, a) -> {
            if (Cmd.isPlayer(s)) openGuide((Player) s);
        }, "guide");
        for (Player p : Bukkit.getOnlinePlayers()) updateBar(p);
    }

    @Override
    public void disable() {
        for (Map.Entry<UUID, BossBar> en : bars.entrySet()) {
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null) p.hideBossBar(en.getValue());
        }
        bars.clear();
    }

    private boolean active(PlayerData d) {
        return d.tutorialStarted && !d.tutorialFinished;
    }

    private int done(PlayerData d) {
        int n = 0;
        for (Step s : STEPS) if (d.tutorialSteps.contains(s.id())) n++;
        return n;
    }

    private Step next(PlayerData d) {
        for (Step s : STEPS) if (!d.tutorialSteps.contains(s.id())) return s;
        return null;
    }

    /** 다른 기능에서 호출: 이 단계를 했다 */
    public void step(Player p, String id) {
        PlayerData d = data(p);
        if (!active(d) || !d.tutorialSteps.add(id)) return;
        plugin.store().save(d);
        Step st = STEPS.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null);
        Msg.sound(p, "entity.experience_orb.pickup", 0.7f, 1.4f);
        Msg.actionBar(p, "&a✔ 튜토리얼 &f" + (st == null ? id : st.text()) + " &a완료! &7(" + done(d) + "/" + STEPS.size() + ")");
        if (done(d) >= STEPS.size()) finish(p, d);
        updateBar(p);
    }

    private void finish(Player p, PlayerData d) {
        d.tutorialFinished = true;
        long money = plugin.getConfig().getLong("tutorial.reward-cash", 30_000);
        d.money += money;
        if (plugin.getConfig().getBoolean("tutorial.reward-newbie-package", true)) It.give(p, Items.newbiePackage());
        int tickets = plugin.getConfig().getInt("tutorial.reward-altar-tickets", 0);
        if (tickets > 0) It.give(p, Items.altarTicket(), tickets);
        plugin.store().save(d);
        Msg.send(p, " ");
        Msg.send(p, "<gradient:#A1FF52:#45FFF6><b>[ 튜토리얼 완료 ]</b></gradient> &f모든 단계를 마쳤습니다!");
        Msg.send(p, "&7보상 : &e" + Msg.num(money) + " 캐시" + (plugin.getConfig().getBoolean("tutorial.reward-newbie-package", true) ? " &7+ &a뉴비 지원 패키지" : "")
                + (tickets > 0 ? " &7+ &e천공의 제단 이동권 " + tickets + "개" : ""));
        Msg.send(p, " ");
        Msg.title(p, "<gradient:#A1FF52:#45FFF6><b>튜토리얼 완료!</b></gradient>", "&7보상이 지급되었습니다", 10, 50, 15);
        Msg.sound(p, "ui.toast.challenge_complete", 1, 1.2f);
        Fx.burst(p.getLocation().add(0, 1.2, 0), Particle.TOTEM_OF_UNDYING, 60, 0.4);
    }

    /* ======================= 보스바 안내 ======================= */

    private void updateBar(Player p) {
        PlayerData d = data(p);
        BossBar bar = bars.get(p.getUniqueId());
        if (!active(d)) {
            if (bar != null) {
                p.hideBossBar(bar);
                bars.remove(p.getUniqueId());
            }
            return;
        }
        Step nx = next(d);
        String text = "<gradient:#A1FF52:#45FFF6><b>튜토리얼</b></gradient> &7(" + done(d) + "/" + STEPS.size() + ") &8· "
                + (nx == null ? "&a완료!" : nx.text()) + " &8· &7/튜토리얼";
        float prog = (float) done(d) / STEPS.size();
        if (bar == null) {
            bar = BossBar.bossBar(Msg.c(text), prog, BossBar.Color.GREEN, BossBar.Overlay.NOTCHED_10);
            bars.put(p.getUniqueId(), bar);
            p.showBossBar(bar);
        } else {
            bar.name(Msg.c(text));
            bar.progress(prog);
        }
    }

    /* ======================= GUI ======================= */

    public void open(Player p) {
        PlayerData d = data(p);
        if (!d.tutorialStarted && !d.tutorialFinished) {
            d.tutorialStarted = true;   // 기존 플레이어도 직접 열면 시작
            plugin.store().save(d);
            updateBar(p);
        }
        Gui g = new Gui(4, "&8&l튜토리얼");
        long money = plugin.getConfig().getLong("tutorial.reward-cash", 30_000);
        g.set(4, It.of(Material.WRITABLE_BOOK).name("<gradient:#A1FF52:#45FFF6><b>튜토리얼</b></gradient>")
                .lore("", "&7서버의 주요 기능을 하나씩 해 보세요.", "&7순서는 상관없습니다.", "",
                        "&f진행 : &e" + done(d) + " &7/ " + STEPS.size(),
                        "&f완료 보상 : &e" + Msg.num(money) + " 캐시" + (plugin.getConfig().getBoolean("tutorial.reward-newbie-package", true) ? " &7+ &a뉴비 지원 패키지" : ""),
                        "", d.tutorialFinished ? "&a&l튜토리얼을 완료했습니다!" : "").build());
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 22};
        for (int i = 0; i < STEPS.size(); i++) {
            Step s = STEPS.get(i);
            boolean ok = d.tutorialSteps.contains(s.id()) || d.tutorialFinished;
            It b = It.of(ok ? Material.LIME_DYE : s.icon()).name((ok ? "&a✔ " : "&e" + (i + 1) + ". ") + s.text())
                    .lore("", ok ? "&a완료" : "&7아직 하지 않았습니다.");
            if (ok) b.ench(Enchantment.UNBREAKING, 1);
            g.set(slots[i], b.hide().build());
        }
        if (!d.tutorialFinished) {
            g.set(g.last() + 8, It.of(Material.BARRIER).name("&c튜토리얼 건너뛰기").lore("", "&7보상 없이 튜토리얼을 끝냅니다.", "&cShift + 우클릭 &7으로 실행").build(), e -> {
                if (e.getClick() != ClickType.SHIFT_RIGHT) {
                    Msg.send(p, "&7건너뛰려면 &cShift + 우클릭 &7하세요. &8(보상 없음)");
                    return;
                }
                d.tutorialFinished = true;
                plugin.store().save(d);
                updateBar(p);
                p.closeInventory();
                Msg.send(p, "&7튜토리얼을 건너뛰었습니다. &8(/튜토리얼 로 다시 볼 수 있습니다)");
            });
            g.quiet(g.last() + 8);
        }
        g.nav(p, () -> plugin.module(MenuModule.class).menu(p)).fill().open(p);
    }

    /* ======================= 안내 책 ======================= */

    private void openGuide(Player p) {
        p.closeInventory();   // 열린 창이 서버에 남지 않게
        p.openBook(guide(p));
    }

    /** 메뉴를 열어 둔 채면 닫을 때까지 1초마다 기다림 */
    private void firstGuide(Player p) {
        if (!p.isOnline()) return;
        var top = p.getOpenInventory().getTopInventory();
        if (p.isDead() || top != null && top.getHolder() instanceof Gui) later(20, () -> firstGuide(p));
        else openGuide(p);
    }

    /** 안내 책 (첫 접속 때 자동, /가이드). 한 쪽은 14줄, 한 줄은 114px 까지 */
    public Book guide(Player p) {
        var cfg = plugin.getConfig();
        String line = mid("&6- - - - - - - -");
        String discord = cfg.getString("links.discord", "");
        List<String> start = new java.util.ArrayList<>(List.of(head("바로 시작하기"), line,
                "&1&l1. 서버 메뉴", "&0Shift + F 를 누르면", "&0어디서나 열려요.", "",
                "&1&l2. 튜토리얼", "&0" + STEPS.size() + "단계를 마치면",
                "<color:#B35A00><b>" + Msg.num(cfg.getLong("tutorial.reward-cash", 30_000)) + " 캐시</b></color>"));
        if (cfg.getBoolean("tutorial.reward-newbie-package", true)) start.add("&2&l+ 뉴비 지원 패키지");
        start.addAll(List.of("", mid(run("/튜토리얼", "&2&l", "[ 튜토리얼 열기 ]")), mid(run("/메뉴", "&1&l", "[ 메뉴 열기 ]"))));

        List<String> play = new java.util.ArrayList<>(List.of(head("즐길 거리"), line));
        if (cfg.getBoolean("raid.enabled", true)) play.addAll(List.of("&1&l레이드 &0파티로 보스", "  " + run("/레이드", "&2", "▶ /레이드")));
        play.addAll(List.of("&1&l직업 &0낚시·채광·농사", "  " + run("/직업", "&2", "▶ /직업"),
                "&1&l스타포스 &0장비 강화", "  " + run("/강화", "&2", "▶ /강화"),
                "&1&l팀 &0함께 성장하기", "  " + run("/팀", "&2", "▶ /팀")));
        if (cfg.getBoolean("attendance.enabled", true)) play.addAll(List.of("&1&l출석 &0매일 받는 보상", "  " + run("/출석", "&2", "▶ /출석")));

        // 책에서는 명령어를 채팅창에 적어 주는 클릭이 안 되므로 /report 는 글자로만
        List<String> rules = new java.util.ArrayList<>(List.of(head("서버 규칙"), line,
                "&4&l✖ 핵 사용 금지", "&4&l✖ 비매너 행위 금지", "&0어기면 바로 처벌돼요.", "",
                "&0규칙을 어긴 사람을", "&0보면 신고해 주세요.", "&1&l/report 이름 사유", ""));
        if (discord != null && !discord.isBlank()) rules.add(mid(run("/디스코드", "&9&l", "[ 디스코드 ]")));
        rules.add(mid("&2&l즐거운 모험 되세요!"));

        return Book.book(Component.text("Wave Online"), Component.text("Wave Online"),
                page(List.of("", head("Wave Online"), mid("&8반야생 약탈 서버"), line,
                        mid("&1&l" + Msg.esc(p.getName()) + " &0님,"), mid("&0환영합니다!"), "",
                        mid("&0처음이라면 이 책만"), mid("&0읽어도 충분해요."), "",
                        mid(jump(2, "&2&l", "▶ 바로 시작하기")), mid(jump(3, "&1&l", "▶ 즐길 거리")), mid(jump(4, "&4&l", "▶ 서버 규칙")))),
                page(start), page(play), page(rules));
    }

    private static Component page(List<String> lines) {
        // 기본 색은 종이 위에서 튀어서 같은 계열의 차분한 색으로
        return Msg.c(String.join("&r%nl%", lines).replace("&1", "&r<color:#0B4F8A>").replace("&2", "&r<color:#1E7B34>")
                .replace("&6", "&r<color:#A08A63>").replace("&8", "&r<color:#4A4A4A>").replace("&9", "&r<color:#4752C4>"));
    }

    private static String head(String t) {
        return mid("<b><gradient:#00589A:#0096C7>" + t + "</gradient></b>");
    }

    private static String run(String command, String style, String t) {
        return style + "&n<click:run_command:'" + command + "'>" + t + "</click>&r";   // & 색 코드는 앞의 태그를 모두 지우므로 click 을 뒤에
    }

    private static String jump(int page, String style, String t) {
        return style + "&n<click:change_page:" + page + ">" + t + "</click>&r";
    }

    /** 가운데 맞춤 (책에는 정렬이 없어 4px 공백을 앞에 붙임) */
    private static String mid(String s) {
        return " ".repeat(Math.max(0, (114 - width(Msg.plainOf(s), s.contains("&l") || s.contains("<b>"))) / 8)) + s;
    }

    /** 기본 글꼴의 대략적인 너비(px) */
    public static int width(String s, boolean bold) {
        return s.chars().map(c -> ("i.,!:'|".indexOf(c) >= 0 ? 2 : c == 'l' ? 3 : " tI[]".indexOf(c) >= 0 ? 4 : c < 128 ? 6 : c >= 0xAC00 && c <= 0xD7A3 ? 8 : 9) + (bold ? 1 : 0)).sum();
    }

    /* ======================= 이벤트 ======================= */

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = data(p);
        // 맵 초기화로 월드 기록만 사라진 기존 플레이어(튜토리얼 기록 있음)는 제외. 80틱 = 접속 타이틀이 끝난 뒤
        if (!p.hasPlayedBefore() && !d.tutorialStarted && !d.tutorialFinished) later(80, () -> firstGuide(p));
        if (!p.hasPlayedBefore() && !d.tutorialStarted && plugin.getConfig().getBoolean("tutorial.enabled", true)) {
            d.tutorialStarted = true;
            plugin.store().save(d);
            later(100, () -> {
                if (!p.isOnline()) return;
                Msg.send(p, "<gradient:#A1FF52:#45FFF6><b>[ 튜토리얼 ]</b></gradient> &f화면 위 안내를 따라 해 보세요! 모두 마치면 보상을 드립니다. &7(/튜토리얼)");
                Msg.sound(p, "block.note_block.chime", 0.8f, 1.4f);
            });
        }
        later(20, () -> {
            if (p.isOnline()) updateBar(p);
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        BossBar bar = bars.remove(e.getPlayer().getUniqueId());
        if (bar != null) e.getPlayer().hideBossBar(bar);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String label = e.getMessage().substring(1).split(" ", 2)[0].toLowerCase();
        if (label.contains(":")) label = label.substring(label.indexOf(':') + 1);
        if (label.equals("pass") || label.equals("패스") || label.equals("프리미엄패스")) step(e.getPlayer(), "pass");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent e) {
        if (e.getPlayer().getWorld().getName().equalsIgnoreCase(world("wild"))) step(e.getPlayer(), "wild");
    }
}
