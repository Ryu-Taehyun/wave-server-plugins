package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 서비스 오픈 기념 탭 (/오픈기념): config open-event.start 부터 open-event.days(기본 14)일 동안만.
 * - 접속 보상: 🎉 오픈 기념 처치 알림 표식 + 닉네임 색상 변경권 (Red)
 * - 7일 접속: 닉네임 색상 변경권 (Gold) + 강화석 꾸러미
 * - 14일 접속: [🎉] 오픈 기념 칭호
 * - 기간 중 매일 핫타임 (open-event.hot-time, HotTimeModule 이 일정에 더함)
 * 접속일은 연속이 아니어도 되고, 보상은 기간 안에만 받을 수 있습니다.
 */
public class OpenEventModule extends Module {

    public static final String TAG = "<b><gradient:#FF7AC6:#FFD86B:#7AE0FF>[🎉 오픈 기념]</gradient></b> ";
    public static final String MARK = "<gradient:#FF7AC6:#FFD86B><b>🎉</b></gradient>";
    public static final String MARK_NAME = "<italic:false><b><gradient:#FF7AC6:#FFD86B:#7AE0FF>[🎉] 오픈 기념 처치 알림 표식</gradient></b>";
    public static final String TITLE = "<b><gradient:#FF7AC6:#FFD86B:#7AE0FF>[🎉] 오픈 기념</gradient></b>";
    static final String SOURCE = "서비스 오픈 기념 보상입니다.";

    public OpenEventModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("오픈기념", null, (s, l, a) -> {
            if (s instanceof Player p) open(p);
        }, "오픈이벤트", "openevent");
    }

    private ZoneId zone() {
        try {
            return ZoneId.of(plugin.getConfig().getString("hot-time.timezone", "Asia/Seoul"));
        } catch (Exception e) {
            return ZoneId.of("Asia/Seoul");
        }
    }

    LocalDate today() {
        return LocalDate.now(zone());
    }

    /** 시작일 (설정 안 했거나 잘못 적으면 null = 꺼짐) */
    LocalDate start() {
        String s = plugin.getConfig().getString("open-event.start", "");
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException e) {
            plugin.getLogger().warning("[오픈 기념] open-event.start 를 읽을 수 없습니다 (예: 2026-12-20): " + s);
            return null;
        }
    }

    int days() {
        return Math.max(1, plugin.getConfig().getInt("open-event.days", 14));
    }

    public boolean active(LocalDate day) {
        LocalDate st = start();
        return st != null && !day.isBefore(st) && day.isBefore(st.plusDays(days()));
    }

    /** 기간 중 접속한 날로 기록 */
    public void markDay(PlayerData d, LocalDate day) {
        if (active(day) && d.openDays.add(day.toString())) plugin.store().save(d);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        later(40, () -> {
            if (!p.isOnline() || !active(today())) return;
            PlayerData d = data(p);
            markDay(d, today());
            if (claimable(d) > 0)
                Msg.send(p, TAG + "&f받을 수 있는 보상이 있습니다! "
                        + "<click:run_command:'/오픈기념'><hover:show_text:'<gray>클릭하면 오픈 기념 탭이 열립니다'><yellow><u>[보상 받기]</u></yellow></hover></click>");
        });
    }

    /** 보상 키 → 필요한 접속일 */
    static final String[] KEYS = {"join", "d7", "d14"};
    static final int[] NEED = {1, 7, 14};

    int claimable(PlayerData d) {
        int n = 0;
        for (int i = 0; i < KEYS.length; i++) if (!d.openClaims.contains(KEYS[i]) && d.openDays.size() >= NEED[i]) n++;
        return n;
    }

    private int stones() {
        return plugin.getConfig().getInt("open-event.d7-stones", 20);
    }

    private List<String> rewardLines(String key) {
        return switch (key) {
            case "join" -> List.of(MARK_NAME, "&a&l닉네임 색상 변경권 &c&l(Red)");
            case "d7" -> List.of("&a&l닉네임 색상 변경권 &6&l(Gold)", "<gradient:#FFE34D:#FFB800><b>[★] 강화석</b></gradient> &7x" + stones());
            default -> List.of("&7[칭호] " + TITLE);
        };
    }

    public void open(Player p) {
        PlayerData d = data(p);
        LocalDate today = today(), st = start();
        boolean on = active(today);
        Gui g = new Gui(4, "&8&l서비스 오픈 기념");
        String period = st == null ? "&c아직 일정이 정해지지 않았습니다." : "&7기간 : &f" + st + " &7~ &f" + st.plusDays(days() - 1);
        long left = st == null ? 0 : java.time.temporal.ChronoUnit.DAYS.between(today, st.plusDays(days()));
        g.set(4, It.of(Material.CAKE).name(TAG.trim()).lore("", period,
                on ? "&7남은 기간 : &e" + left + "일" : "&c지금은 기간이 아닙니다.",
                "&7기간 중 접속한 날 : &a" + d.openDays.size() + "일 &8/ " + days() + "일", "",
                "&8접속일은 연속이 아니어도 됩니다.", "&8기간이 끝나면 보상을 받을 수 없습니다.").build());
        Material[] icons = {Material.FIREWORK_ROCKET, Material.CHEST, Material.NETHER_STAR};
        String[] names = {"&e&l접속 보상", "&e&l7일 접속 보상", "&6&l14일 접속 보상"};
        int[] slots = {20, 22, 24};
        for (int i = 0; i < KEYS.length; i++) {
            String key = KEYS[i];
            boolean got = d.openClaims.contains(key), ready = d.openDays.size() >= NEED[i];
            It it = It.of(got ? Material.LIME_STAINED_GLASS_PANE : icons[i]).name(names[i] + (got ? " &a✔" : "")).lore("");
            for (String r : rewardLines(key)) it.lore("&8- " + r);
            it.lore("", got ? "&a받음" : !on ? "&c기간이 아닙니다" : ready ? "&e» 클릭하여 받기" : "&7접속 " + d.openDays.size() + " / " + NEED[i] + "일");
            if (!got && ready && on) it.ench(org.bukkit.enchantments.Enchantment.UNBREAKING, 1).hide();
            g.set(slots[i], it.build(), e -> {
                claim(p, key);
                later(1, () -> open(p));
            });
        }
        g.set(31, It.of(Material.BLAZE_POWDER).name("&6&l오픈 기념 핫타임").lore("",
                "&7기간 중 매일 &f" + plugin.getConfig().getString("open-event.hot-time", "21:00 60").replaceFirst(" (\\d+)$", " &7부터 &f$1분"),
                "&7경험치 · 보상 배율이 올라갑니다.").build());
        g.fill().nav(p, null).open(p);
    }

    /** 보상 받기. 받았으면 true */
    boolean claim(Player p, String key) {
        PlayerData d = data(p);
        int i = java.util.Arrays.asList(KEYS).indexOf(key);
        if (i < 0 || d.openClaims.contains(key)) return false;
        if (!active(today())) {
            Msg.send(p, TAG + "&c지금은 오픈 기념 기간이 아닙니다.");
            Gui.denySound(p);
            return false;
        }
        if (d.openDays.size() < NEED[i]) {
            Msg.send(p, TAG + "&c기간 중 " + NEED[i] + "일 접속하면 받을 수 있습니다. &7(지금 " + d.openDays.size() + "일)");
            Gui.denySound(p);
            return false;
        }
        d.openClaims.add(key);
        switch (key) {
            case "join" -> {
                d.openMarkOwned = true;
                d.openMark = true;
                give(p, Items.nickPaper("red", SOURCE));
            }
            case "d7" -> {
                give(p, Items.nickPaper("gold", SOURCE));
                give(p, Items.enhanceStone().asQuantity(stones()));
            }
            default -> d.titles.add("open");
        }
        plugin.store().save(d);
        Msg.send(p, TAG + "&f보상을 받았습니다: " + String.join("&7, ", rewardLines(key)));
        if (key.equals("join")) Msg.send(p, "   &7처치 알림 표식은 &f/메뉴 → 프로필 → 킬 특수 효과&7에서 끄고 켤 수 있습니다.");
        if (key.equals("d14")) Msg.send(p, "   &7칭호는 &f/메뉴 → 칭호&7에서 달 수 있습니다.");
        Msg.sound(p, "entity.player.levelup", 0.7f, 1.4f);
        return true;
    }

    /** 가방이 꽉 차면 우편으로 */
    private void give(Player p, ItemStack it) {
        for (ItemStack left : p.getInventory().addItem(it).values()) plugin.module(MailModule.class).send(p.getUniqueId(), left);
    }
}
