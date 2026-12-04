package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.GlobalData;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Discord;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 순위 (돈 · 처치 · 결투 승리), 1~200위.
 * - 주간 1위 : 매주 월요일 0시에 지난주 분야별 1위에게 7일 칭호 ([👑] 주간 킬의 제왕 1위 등). /순위 주간
 * - /순위 [돈|처치] : 순위 창
 * - TOP 10 : 시즌이 끝나면 순위가 새겨진 트로피 + 순위 칭호(1~3위는 달면 입장 메시지) + 보상(config ranking.rewards)
 * - /순위 보상 [확인] : 지금 순위로 TOP 10 보상 지급 (관리자). 시즌 초기화 때는 자동 (ranking.reward-on-season-reset)
 * 계산은 ranking.yml 의 요약 값으로 하고, 접속 중인 사람은 ranking.update-seconds 마다 갱신합니다.
 */
public class RankingModule extends Module {

    public enum Cat {
        MONEY("money", "돈", Material.GOLD_INGOT, "#FFD84D", "#FF9F1C", "💰", "부의 제왕"),
        KILLS("kills", "처치", Material.IRON_SWORD, "#FF5A5A", "#FFC2C2", "⚔", "킬의 제왕"),
        DUEL("duel", "결투", Material.SHIELD, "#5C7CFA", "#C5D0FF", "⚔", "결투의 제왕");

        public final String key, label, from, to, emoji, titleName;
        public final Material icon;

        Cat(String key, String label, Material icon, String from, String to, String emoji, String titleName) {
            this.titleName = titleName;
            this.key = key;
            this.label = label;
            this.icon = icon;
            this.from = from;
            this.to = to;
            this.emoji = emoji;
        }

        String grad(String text) {
            return "<gradient:" + from + ":" + to + ">" + text + "</gradient>";
        }

        static Cat of(String s) {
            if (s == null) return null;
            for (Cat c : values()) if (c.key.equalsIgnoreCase(s) || c.label.equals(s)) return c;
            return switch (s) {
                case "캐시", "cash" -> MONEY;
                case "킬", "kill" -> KILLS;
                case "대전", "결투승리" -> DUEL;
                default -> null;
            };
        }
    }

    /** 순위 계산용 요약 */
    public record Entry(UUID id, String name, long money, int level, long exp, int collection, int kills, int duel) {
        long value(Cat c) {
            return switch (c) {
                case MONEY -> money;
                case KILLS -> kills;
                case DUEL -> duel;
            };
        }

        String shown(Cat c) {
            return fmt(c, value(c));
        }
    }

    static String fmt(Cat c, long v) {
        return switch (c) {
            case MONEY -> Msg.num(v) + "원";
            case KILLS -> Msg.num(v) + "킬";
            case DUEL -> Msg.num(v) + "승";
        };
    }

    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();
    private final Map<Cat, List<Entry>> sorted = new EnumMap<>(Cat.class);
    private final Map<String, Long> confirm = new HashMap<>();
    private boolean dirty;
    private int tick;

    public RankingModule(WaveCore plugin) {
        super(plugin);
    }

    private File file() {
        return new File(plugin.getDataFolder(), "ranking.yml");
    }

    @Override
    public void enable() {
        cmd("순위", null, this::rankCmd, (s, a) -> a.length <= 1 ? List.of("돈", "처치", "결투", "주간", "보상") : List.of(), "ranking", "랭킹");
        if (file().exists()) load();
        else rebuild();
        resort();
        checkWeek();
    }

    @Override
    public void disable() {
        for (Player p : Bukkit.getOnlinePlayers()) put(data(p));
        save();
    }

    /* ======================= 요약 값 ======================= */

    public void put(PlayerData d) {
        String name = d.name == null || d.name.isEmpty() ? String.valueOf(Bukkit.getOfflinePlayer(d.uuid).getName()) : d.name;
        entries.put(d.uuid, new Entry(d.uuid, name, d.money, d.level, d.exp, d.collected.size(), d.kills, d.duelWins));
        dirty = true;
    }

    /** 모든 플레이어 데이터를 읽어 다시 만듦 (처음 켤 때 · 시즌 초기화 뒤) */
    public void rebuild() {
        entries.clear();
        plugin.store().scanAll(this::put);
        for (Player p : Bukkit.getOnlinePlayers()) put(data(p));
        resort();
        save();
    }

    private void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file());
        ConfigurationSection sec = y.getConfigurationSection("players");
        if (sec == null) return;
        for (String k : sec.getKeys(false)) {
            try {
                UUID id = UUID.fromString(k);
                ConfigurationSection e = sec.getConfigurationSection(k);
                if (e == null) continue;
                entries.put(id, new Entry(id, e.getString("name", "?"), e.getLong("money"), e.getInt("level", 1), e.getLong("exp"),
                        e.getInt("collection"), e.getInt("kills"), e.getInt("duel")));
            } catch (IllegalArgumentException ignored) {   // 잘못된 줄은 건너뜀
            }
        }
        ConfigurationSection wb = y.getConfigurationSection("week-base");
        if (wb != null) for (String k : wb.getKeys(false)) {
            try {
                List<Long> v = wb.getLongList(k);
                long[] b = new long[Cat.values().length];
                for (int i = 0; i < Math.min(b.length, v.size()); i++) b[i] = v.get(i);
                weekBase.put(UUID.fromString(k), b);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("순위 계산용 요약 (자동으로 만들어짐). 직접 고치지 마세요."));
        for (Entry e : entries.values()) {
            String b = "players." + e.id() + ".";
            y.set(b + "name", e.name());
            y.set(b + "money", e.money());
            y.set(b + "level", e.level());
            y.set(b + "exp", e.exp());
            y.set(b + "collection", e.collection());
            y.set(b + "kills", e.kills());
            y.set(b + "duel", e.duel());
        }
        for (var en : weekBase.entrySet()) {
            List<Long> v = new ArrayList<>();
            for (long x : en.getValue()) v.add(x);
            y.set("week-base." + en.getKey(), v);
        }
        try {
            y.save(file());
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("ranking.yml 을 저장하지 못했습니다: " + ex.getMessage());
        }
    }

    /** 접속 중인 사람 값을 반영해 다시 정렬 */
    public void refreshOnline() {
        for (Player p : Bukkit.getOnlinePlayers()) put(data(p));
        resort();
    }

    private boolean excluded(Entry e) {
        for (String n : plugin.getConfig().getStringList("ranking.exclude")) if (n.equalsIgnoreCase(e.name())) return true;
        GlobalData.Ban b = global().bans.get(e.id());
        return b != null && (b.permanent() || b.until > System.currentTimeMillis());
    }

    /** 다시 정렬 (값이 0 인 사람은 순위에 넣지 않음) */
    public void resort() {
        int size = Math.max(10, Math.min(1000, plugin.getConfig().getInt("ranking.size", 200)));
        List<Entry> all = new ArrayList<>();
        for (Entry e : entries.values()) if (!excluded(e)) all.add(e);
        for (Cat c : Cat.values()) {
            Comparator<Entry> cmp = Comparator.comparingLong((Entry e) -> e.value(c)).reversed()
                    .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER);
            List<Entry> list = new ArrayList<>();
            for (Entry e : all) if (e.value(c) > 0) list.add(e);
            list.sort(cmp);
            synchronized (sorted) {
                sorted.put(c, List.copyOf(list.subList(0, Math.min(size, list.size()))));
            }
        }
    }

    public List<Entry> top(Cat c) {
        synchronized (sorted) {
            return sorted.getOrDefault(c, List.of());
        }
    }

    /** 순위 (1부터). 범위 밖이면 0 */
    public int rankOf(Cat c, UUID id) {
        List<Entry> list = top(c);
        for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(id)) return i + 1;
        return 0;
    }

    @Override
    public void secondTick() {
        int every = Math.max(10, plugin.getConfig().getInt("ranking.update-seconds", 60));
        if (++tick % every != 0) return;
        refreshOnline();
        checkWeek();
        for (Player p : Bukkit.getOnlinePlayers()) expireTitles(p);
        if (dirty) save();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        put(data(e.getPlayer()));
    }

    /** 처치 수: 처치할 때마다 셈. 같은 곳(부계정) 끼리는 ranking.count-same-ip 가 false 면 안 셈 (업적은 늘 안 셈) */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer == victim) return;
        AltModule alt = plugin.module(AltModule.class);
        boolean sameIp = alt != null && alt.sameNetwork(killer.getUniqueId(), victim.getUniqueId());
        if (sameIp && !plugin.getConfig().getBoolean("ranking.count-same-ip", true)) {
            Msg.actionBar(killer, "&7같은 곳(IP)에서 접속한 계정 처치는 처치 순위에 들어가지 않습니다.");
            return;
        }
        PlayerData d = data(killer);
        d.kills++;
        plugin.store().saveAuto(d);
        put(d);   // 순위에 바로 반영 (기다리지 않음)
        resort();
        if (!sameIp) AchievementModule.pvpKill(plugin, killer);   // 업적 보상은 부계정으로 못 모음
    }

    /* ======================= 순위 칭호 입장 메시지 ======================= */

    /** TOP 10 안에서 가장 높은 순위 (분야, 순위). 없으면 null */
    public Map.Entry<Cat, Integer> bestTop10(UUID id) {
        Cat best = null;
        int bestRank = 0;
        for (Cat c : Cat.values()) {
            int r = rankOf(c, id);
            if (r > 0 && r <= 10 && (bestRank == 0 || r < bestRank)) {
                best = c;
                bestRank = r;
            }
        }
        return best == null ? null : Map.entry(best, bestRank);
    }

    /** 입장 태그 (예: [👑] S1 부의 제왕 1위) */
    public static String joinTag(Cat c, int r, String season) {
        return "<b><gradient:" + titleColors(c, r) + ">[" + medal(r) + "] " + season + " " + c.titleName + " " + r + "위</gradient></b>";
    }

    /** 실제 입장 메시지 한 줄 (%name% 자리에 이름) */
    public static String joinLine(Cat c, int r, String season) {
        // 칭호 | 이름님이 접속했습니다. (1 · 2 · 3위는 순위 색, 4~10위는 회색)
        String tail = r <= 3 ? c.grad("님이 접속했습니다.") : "<gray>님이 접속했습니다.</gray>";
        return Module.joinLine((r == 1 ? obfHead(c) : "") + joinTag(c, r, season), "%name%", tail + (r == 1 ? obfTail(c) : ""));
    }

    /* 시즌 순위 1위 입장 메시지: 줄 맨 앞과 맨 끝(접속했습니다. 뒤)에 난독화 글자 (칭호 글자 자체에는 넣지 않음) */
    public static String obfHead(Cat c) {
        return "<b><color:" + titleColors(c, 1).split(":")[0] + "><obf>a</obf></color></b> ";
    }

    public static String obfTail(Cat c) {
        String[] cols = titleColors(c, 1).split(":");
        return " <b><color:" + cols[cols.length - 1] + "><obf>a</obf></color></b>";
    }

    /**
     * 순위 표시 기호. 마인크래프트 글꼴에 없는 메달 이모지(🥇🥈🥉🏆)는 잘려 보여서 게임에서 그려지는 기호만 씀
     * 1위 👑 · 2위 ✦ · 3위 ✧ · 4~10위 ★
     */
    public static String medal(int r) {
        return r == 1 ? "👑" : r == 2 ? "✦" : r == 3 ? "✧" : "★";
    }

    /** 등급 이름: 1 · 2 · 3위는 TOP 1/2/3, 4~10위는 Ranking */
    public static String tier(int rank) {
        return rank <= 3 ? "TOP " + rank : "Ranking";
    }

    /**
     * 입장 메시지 = 지금 단 칭호의 특수 기능 (하나만): ultimate · overlord · ranking(순위 칭호) · basic
     */
    public String resolveJoin(Player p) {
        PlayerData d = data(p);
        String a = d.activeTitle;
        if (a == null || !d.titles.contains(a)) return "basic";
        if (a.equals("ultimate") && d.ranks.contains("ultimate")) return "ultimate";
        if (a.equals("overlord")) return "overlord";
        if (joinTitle(a) && plugin.getConfig().getBoolean("ranking.join-message", true)) return "ranking";
        return "basic";
    }

    /** 입장 메시지 특수 기능이 있는 칭호인지: Ultimate · OVER LORD · 순위 칭호 1~3위 (주간 칭호는 없음) */
    public static boolean joinTitle(String key) {
        if (key.equals("ultimate") || key.equals("overlord")) return true;
        if (isWeekly(key)) return false;
        if (titleText(key) == null) return false;
        return Integer.parseInt(key.substring(key.lastIndexOf('|') + 1)) <= 3;   // titleText 가 숫자인지 확인함
    }

    /** 순위 입장 메시지: 기본 입장 줄을 바꿔 씀 (한 줄만) */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (e.joinMessage() == null) return;   // 점검 중 등
        put(data(p));
        resort();
        if (!resolveJoin(p).equals("ranking")) return;
        PlayerData d = data(p);
        String[] k = d.activeTitle.split("\\|");   // rank|시즌|분야|순위 (resolveJoin 에서 확인됨)
        Cat c = Cat.of(k[2]);
        int r = Integer.parseInt(k[3]);
        CoreModule core = plugin.module(CoreModule.class);
        var name = core == null ? Msg.c(nickName(d.nickColor, p.getName(), "&f")) : core.nameTag(p, nickName(d.nickColor, p.getName(), "&f"));
        // 짧게, 강조만: 순위가 높을수록 글자 · 효과가 강해짐
        e.joinMessage(Msg.fill(joinLine(c, r, k[1]), "%name%", name));
        later(5, () -> {
            if (!p.isOnline()) return;
            if (r == 1) {
                for (Player o : Bukkit.getOnlinePlayers()) Msg.sound(o, "ui.toast.challenge_complete", 0.5f, 1.3f);
                kr.wave.core.util.Fx.burst(p.getLocation().add(0, 1, 0), org.bukkit.Particle.TOTEM_OF_UNDYING, 60, 0.45);
            } else if (r <= 3) {
                for (Player o : Bukkit.getOnlinePlayers()) Msg.sound(o, "block.note_block.chime", 0.5f, 1.4f);
                kr.wave.core.util.Fx.burst(p.getLocation().add(0, 1, 0), org.bukkit.Particle.END_ROD, 25, 0.12);
            }
        });
    }

    /* ======================= 순위 창 ======================= */

    private void rankCmd(CommandSender s, String l, String[] a) {
        if (a.length >= 1 && a[0].equals("보상")) {
            rewardCmd(s, a);
            return;
        }
        if (a.length >= 1 && a[0].equals("주간")) {
            weeklyList(s);
            return;
        }
        if (!Cmd.isPlayer(s)) {
            for (Cat c : Cat.values()) {
                Msg.send(s, "&6[순위] " + c.label);
                List<Entry> list = top(c);
                for (int i = 0; i < Math.min(10, list.size()); i++) Msg.send(s, " &e" + (i + 1) + ". &f" + list.get(i).name() + " &7" + list.get(i).shown(c));
            }
            return;
        }
        Cat c = a.length >= 1 ? Cat.of(a[0]) : Cat.MONEY;
        open((Player) s, c == null ? Cat.MONEY : c, 1);
    }

    private static final int PER = 36;

    public void open(Player p, Cat c, int page) {
        refreshOnline();
        List<Entry> list = top(c);
        int pages = Math.max(1, (list.size() + PER - 1) / PER);
        int pg = Math.max(1, Math.min(page, pages));
        Gui g = new Gui(6, "&8&l순위 · " + c.label + " (" + pg + "/" + pages + ")");
        int[] tabs = {2, 3, 5};
        for (int i = 0; i < Cat.values().length; i++) {
            Cat t = Cat.values()[i];
            It tab = It.of(t.icon).hide().name(t.grad(t.label + " 순위")).lore(t == c ? "&a보는 중" : "&e클릭하여 보기");
            if (t == c) tab.ench(Enchantment.UNBREAKING, 1);
            g.set(tabs[i], tab.build(), e -> later(1, () -> open(p, t, 1)));
        }
        int mine = rankOf(c, p.getUniqueId());
        Entry me = entries.get(p.getUniqueId());
        g.set(4, It.of(Material.PLAYER_HEAD).skull(p).name("&e내 순위").lore("&7" + c.label + " : " + (mine > 0 ? "&f" + mine + "위" : "&8순위 밖"),
                "&7기록 : &f" + (me == null ? "-" : me.shown(c)), "", "&8TOP 10 은 시즌이 끝나면", "&8순위 트로피와 보상을 받습니다.").build());
        for (int i = 0; i < PER; i++) {
            int idx = (pg - 1) * PER + i;
            if (idx >= list.size()) break;
            Entry e = list.get(idx);
            int rank = idx + 1;
            boolean self = e.id().equals(p.getUniqueId());
            Material m = rank == 1 ? Material.GOLD_BLOCK : rank == 2 ? Material.IRON_BLOCK : rank == 3 ? Material.COPPER_BLOCK
                    : rank <= 10 ? Material.AMETHYST_SHARD : self ? Material.LIME_DYE : Material.PAPER;
            String color = rank == 1 ? "&6" : rank == 2 ? "&f" : rank == 3 ? "<color:#E07A4F>" : rank <= 10 ? "&d" : "&7";
            It it = It.of(m).name(color + "#" + rank + " &f" + e.name() + (self ? " &a(나)" : ""))
                    .lore("&7" + c.label + " : &f" + e.shown(c));
            if (rank <= 10) it.lore("", "&6★ TOP 10 &7· 시즌 종료 보상 대상");
            if (self) it.ench(Enchantment.UNBREAKING, 1);
            g.set(9 + i, it.hide().build());
        }
        g.set(6, It.of(Material.CLOCK).name("&6주간 순위").lore("&7이번 주 1위는 다음 주 월요일에", "&77일 동안 쓰는 칭호를 받습니다.", "", "&e클릭하여 보기").build(), e -> {
            p.closeInventory();
            weeklyList(p);
        });
        g.set(7, It.of(Material.CHEST_MINECART).name("&6&l시즌 종료 보상 &7· " + c.label).lore(rewardLore(c).toArray(new String[0])).build());
        if (list.isEmpty()) g.set(22, It.of(Material.BARRIER).name("&7아직 순위가 없습니다.").build());
        g.pages(p, pg, pages, n -> later(1, () -> open(p, c, n)));
        g.nav(p, null).fill().open(p);
    }

    /* ======================= TOP 10 보상 ======================= */

    /** 지금 시즌 번호 (config season-reset.number, /시즌 초기화 때마다 1 올라감) */
    public int seasonNumber() {
        return Math.max(1, plugin.getConfig().getInt("season-reset.number", 1));
    }

    /** 시즌 이름을 정하지 않았을 때: "SN" (예: S7) */
    public String defaultSeason() {
        return "S" + seasonNumber();
    }

    /* ---------------- 순위 칭호 (시즌 보상, 영구) ---------------- */

    private static final String TITLE_PREFIX = "rank|";

    /** 칭호 키: rank|시즌|분야|순위 */
    public static String titleKey(String season, Cat c, int rank) {
        return TITLE_PREFIX + season.replace("|", "/") + "|" + c.key + "|" + rank;
    }

    /** 순위 칭호 키면 보이는 글자 (예: 👑 S7 부의 제왕 1위), 아니면 null */
    public static String titleText(String key) {
        if (isWeekly(key)) return weeklyText(key);
        if (key == null || !key.startsWith(TITLE_PREFIX)) return null;
        String[] p = key.split("\\|");
        if (p.length < 4) return null;
        Cat c = Cat.of(p[2]);
        int r;
        try {
            r = Integer.parseInt(p[3]);
        } catch (NumberFormatException e) {
            return null;
        }
        if (c == null) return null;
        return joinTag(c, r, p[1]);   // 예: [👑] S7 부의 제왕 1위 (굵게, 순위별 그라데이션, 1위는 양옆 난독화)
    }

    /** "S12" -> 12 (숫자가 없으면 0) */
    private static long seasonNo(String season) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\D*$").matcher(season);
        return m.find() ? Long.parseLong(m.group(1)) : 0;
    }

    /**
     * 순위 칭호 그라데이션: 분야는 색 계열(부 = 금빛, 킬 = 붉은빛), 순위는 화려함으로 구분
     * 1위 = 세 가지 색으로 가장 진하게, 2위 = 밝게, 3위 = 따뜻하게, 4~10위 = 차분하게
     */
    public static String titleColors(Cat c, int r) {
        // 부의 제왕 = 금색 계열, 킬의 제왕 = 빨간색 계열. 진한 색 → 밝은 색, 순위가 높을수록 화려하게
        if (c == Cat.DUEL) return switch (r) {
            case 1 -> "#3949AB:#7C8CFF:#D6DCFF";   // 남색 → 파랑 → 연파랑
            case 2 -> "#283593:#5C6BC0:#E8EAF6";
            case 3 -> "#4F63D2:#B3C1FF";
            default -> "#6E78B0:#C3C8E6";           // 바랜 파랑
        };
        if (c == Cat.MONEY) return switch (r) {
            case 1 -> "#FFB300:#FFD54F:#FFF3B0";   // 진금 → 금 → 연금
            case 2 -> "#FFA000:#FFE082:#FFF8E1";   // 진한 호박 → 연금 → 크림
            case 3 -> "#E0A84A:#FFE0A3";           // 고금 → 연호박
            default -> "#C9AE5D:#E8DCA8";           // 바랜 금
        };
        return switch (r) {
            case 1 -> "#D32F2F:#FF5252:#FF8A80";   // 진홍 → 빨강 → 연빨강
            case 2 -> "#B71C1C:#EF5350:#FFCDD2";   // 진한 빨강 → 빨강 → 분홍빛 빨강
            case 3 -> "#E53935:#FFAB91";           // 빨강 → 연주홍
            default -> "#B85C5C:#E6B0B0";           // 바랜 빨강
        };
    }

    /** 순위 칭호 정렬: 최근 시즌 먼저 (S10 > S9), 같은 시즌이면 돈 → 처치, 순위 순 */
    public static java.util.Comparator<String> titleOrder() {
        return java.util.Comparator.comparingLong((String k) -> -seasonNo(k.split("\\|")[1]))
                .thenComparing((String k) -> k.split("\\|")[1], java.util.Comparator.reverseOrder())
                .thenComparing(k -> k.split("\\|")[2])
                .thenComparingInt(k -> {
                    try {
                        return Integer.parseInt(k.split("\\|")[3]);
                    } catch (RuntimeException e) {
                        return 99;
                    }
                });
    }

    /** 트로피에 새길 시즌 이름 (config ranking.season-name, 비어 있으면 fallback) */
    public String seasonName(String fallback) {
        String s = plugin.getConfig().getString("ranking.season-name", "");
        return s == null || s.isBlank() ? fallback : s;
    }

    /** 지금 TOP 10 (분야별) */
    public Map<Cat, List<Entry>> snapshotTop10() {
        refreshOnline();
        Map<Cat, List<Entry>> out = new EnumMap<>(Cat.class);
        for (Cat c : Cat.values()) {
            List<Entry> l = top(c);
            out.put(c, List.copyOf(l.subList(0, Math.min(10, l.size()))));
        }
        return out;
    }

    private void rewardCmd(CommandSender s, String[] a) {
        if (!s.hasPermission(ADMIN)) {
            Msg.send(s, "&c권한이 없습니다.");
            return;
        }
        if (a.length >= 2 && a[1].equals("확인")) {
            Long until = confirm.remove(s.getName());
            if (until == null || until < System.currentTimeMillis()) {
                Msg.send(s, "&c먼저 &f/순위 보상 &c으로 미리보기를 확인한 뒤 60초 안에 입력하세요.");
                return;
            }
            int n = payout(snapshotTop10(), seasonName(defaultSeason()));
            Msg.send(s, "&a[순위] &7TOP 10 보상을 &f" + n + "명&7에게 우편함으로 보냈습니다.");
            return;
        }
        Map<Cat, List<Entry>> snap = snapshotTop10();
        Msg.send(s, "&6[순위] &7지금 순위로 TOP 10 보상을 보냅니다. (우편함 · 접속하지 않아도 받음)");
        for (Cat c : Cat.values()) {
            List<Entry> l = snap.get(c);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < l.size(); i++) sb.append(i == 0 ? "" : "&7, ").append("&f").append(i + 1).append(". ").append(l.get(i).name());
            Msg.send(s, " &e" + c.label + " &8: " + (l.isEmpty() ? "&8없음" : sb));
        }
        String last = plugin.getConfig().getString("ranking.last-payout", "");
        if (!last.isEmpty()) Msg.send(s, " &c마지막 지급 : " + last + " &7(같은 시즌에 두 번 주지 않게 확인하세요)");
        Msg.send(s, "&7보내려면 60초 안에 &f/순위 보상 확인");
        confirm.put(s.getName(), System.currentTimeMillis() + 60_000);
    }

    /** TOP 10 에게 트로피 + 보상. 받은 사람 수 (중복 포함 아님: 분야별로 받음) */
    public int payout(Map<Cat, List<Entry>> snap, String season) {
        int count = 0;
        StringBuilder log = new StringBuilder();
        for (Cat c : Cat.values()) {
            List<Entry> l = snap.getOrDefault(c, List.of());
            for (int i = 0; i < l.size(); i++) {
                Entry e = l.get(i);
                int rank = i + 1;
                OfflinePlayer op = Bukkit.getOfflinePlayer(e.id());
                PlayerData d = plugin.store().get(op);
                d.mailbox.add(Items.rankTrophy(c.titleName, titleColors(c, rank), rank, e.name(), e.shown(c), season));
                d.titles.add(titleKey(season, c, rank));   // 순위 칭호 (영구, 프로필 → 칭호에서 사용)
                giveReward(rewardFor(rank), op, d, e.name(), rank, c);
                if (c == Cat.KILLS && rank <= 3) d.mailbox.add(Items.nickPaper("roseshadow", season + " 킬의 제왕 랭킹 " + rank + "위 보상입니다."));
                plugin.store().saveAuto(d);
                Player online = op.getPlayer();
                if (online != null) {
                    Msg.send(online, joinTag(c, rank, season) + " &f시즌 순위 보상이 &e우편함&f으로 도착했습니다!");
                    Msg.send(online, "&7순위 칭호 " + titleText(titleKey(season, c, rank)) + " &7획득! &8(프로필 → 칭호)");
                    Msg.sound(online, "ui.toast.challenge_complete", 0.8f, 1.2f);
                }
                log.append(c.label).append(' ').append(rank).append(". ").append(e.name()).append('\n');
                count++;
            }
        }
        plugin.getConfig().set("ranking.last-payout", kr.wave.core.util.Dur.now() + " (" + season + ")");
        plugin.saveConfig();
        plugin.getLogger().info("[순위] TOP 10 보상 지급 (" + season + ") " + count + "건");
        Discord.send("season", "🏆 순위 보상 지급", season, Discord.GREEN, "지급", count + "건", "TOP 10", log.length() > 900 ? log.substring(0, 900) + "…" : log.toString());
        return count;
    }

    /** 보상 칸 (money · keys · commands) 지급. 준 돈 */
    private long giveReward(ConfigurationSection r, OfflinePlayer op, PlayerData d, String name, int rank, Cat c) {
        if (r == null) return 0;
        long money = r.getLong("money", 0);
        if (money > 0) {
            d.money += money;
            d.moneyTotal += money;
        }
        CrateModule crates = plugin.module(CrateModule.class);
        ConfigurationSection keys = r.getConfigurationSection("keys");
        if (keys != null && crates != null) for (String k : keys.getKeys(false)) {
            var crate = crates.crate(k);
            if (crate != null) crates.giveKeys(op, crate, keys.getInt(k), false);
            else plugin.getLogger().warning("ranking 보상: 없는 상자 '" + k + "'");
        }
        for (String cmd : r.getStringList("commands"))
            console(cmd.replace("{player}", name).replace("{rank}", String.valueOf(rank)).replace("{category}", c.label));
        return Math.max(0, money);
    }

    /** 순위판에 보여 줄 보상 (config ranking.rewards 칸마다 + 트로피 · 칭호 + 처치 1~3위 Rose Shadow) */
    private List<String> rewardLore(Cat c) {
        List<String> out = new ArrayList<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("ranking.rewards");
        CrateModule crates = plugin.module(CrateModule.class);
        if (sec != null) for (String k : sec.getKeys(false)) {
            ConfigurationSection r = sec.getConfigurationSection(k);
            if (r == null) continue;
            int lo;
            try {
                lo = Integer.parseInt(k.split("-")[0].trim());
            } catch (NumberFormatException ex) {
                continue;
            }
            out.add("");
            out.add("&e&l" + k.trim().replace("-", "~") + "위");
            out.add("&7- &f" + c.titleName + " 트로피 &8· &f순위 칭호");
            if (r.getLong("money", 0) > 0) out.add("&7- &f" + Msg.num(r.getLong("money")) + "원");
            ConfigurationSection keys = r.getConfigurationSection("keys");
            if (keys != null) for (String key : keys.getKeys(false)) {
                var crate = crates == null ? null : crates.crate(key);
                out.add("&7- &f" + (crate == null ? key : crate.name()) + " &7x" + keys.getInt(key));
            }
            if (c == Cat.KILLS && lo <= 3) out.add("&7- &f닉네임 색상 <b>" + ROSE_SHADOW + "Rose Shadow</gradient></b>" + (k.contains("-") && Integer.parseInt(k.split("-")[1].trim()) > 3 ? " &8(3위까지)" : ""));
        }
        out.add("");
        out.add("&8보상은 시즌이 끝나면 우편함으로 옵니다.");
        return out;
    }

    /* ---------------- 트로피 보호: 주인만 줍기 · 폭발 · 불 · 사라짐 방지 ---------------- */

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTrophyPickup(org.bukkit.event.entity.EntityPickupItemEvent e) {
        ItemStack it = e.getItem().getItemStack();
        if (!Items.isTrophy(it)) return;
        // shortcut: 주인은 설명의 이름으로 확인, 닉네임을 바꾼 주인은 못 주움 (생기면 UUID 를 아이템에 저장)
        if (e.getEntity() instanceof Player p && p.getName().equalsIgnoreCase(Items.trophyOwner(it))) return;
        e.setCancelled(true);
        if (e.getEntity() instanceof Player p && actionCd.getOrDefault(p.getUniqueId(), 0L) < System.currentTimeMillis()) {
            actionCd.put(p.getUniqueId(), System.currentTimeMillis() + 3000);
            Msg.actionBar(p, "&c다른 플레이어의 트로피는 주울 수 없습니다.");
        }
    }

    private final Map<UUID, Long> actionCd = new HashMap<>();

    @EventHandler(ignoreCancelled = true)
    public void onTrophyHopper(org.bukkit.event.inventory.InventoryPickupItemEvent e) {
        if (Items.isTrophy(e.getItem().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTrophyDamage(org.bukkit.event.entity.EntityDamageEvent e) {
        if (e.getEntity() instanceof org.bukkit.entity.Item i && Items.isTrophy(i.getItemStack())) e.setCancelled(true);   // 폭발 · 불 · 용암 · 선인장
    }

    @EventHandler(ignoreCancelled = true)
    public void onTrophyBurn(org.bukkit.event.entity.EntityCombustEvent e) {
        if (e.getEntity() instanceof org.bukkit.entity.Item i && Items.isTrophy(i.getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTrophyDespawn(org.bukkit.event.entity.ItemDespawnEvent e) {
        if (Items.isTrophy(e.getEntity().getItemStack())) e.setCancelled(true);
    }

    /** config ranking.rewards 의 "1", "2-3", "4-10" 같은 칸 */
    private ConfigurationSection rewardFor(int rank) {
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("ranking.rewards");
        if (sec == null) return null;
        for (String k : sec.getKeys(false)) {
            String[] p = k.split("-");
            try {
                int lo = Integer.parseInt(p[0].trim()), hi = p.length > 1 ? Integer.parseInt(p[1].trim()) : lo;
                if (rank >= lo && rank <= hi) return sec.getConfigurationSection(k);
            } catch (NumberFormatException ignored) {
                plugin.getLogger().warning("ranking.rewards: 순위 범위 '" + k + "' 를 읽을 수 없습니다 (예: 1, 2-3, 4-10)");
            }
        }
        return null;
    }

    /* ======================= 주간 1위 (7일 칭호) ======================= */

    private static final String WEEK_PREFIX = "week|";
    private static final long WEEK_MS = 7 * 86_400_000L;
    /** 이번 주가 시작될 때의 값 (Cat 순서: 돈 · 처치 · 결투 승). 주중에 처음 생긴 사람은 0 에서 시작 */
    private final Map<UUID, long[]> weekBase = new ConcurrentHashMap<>();

    /** 주 이름 = 그 주 월요일 날짜 (서버 시간) */
    static String weekOf(LocalDate day) {
        return day.with(java.time.DayOfWeek.MONDAY).toString();
    }

    /** 주간 칭호 키: week|분야|끝나는 시각(ms) */
    public static boolean isWeekly(String key) {
        return key != null && key.startsWith(WEEK_PREFIX);
    }

    public static long weekUntil(String key) {
        try {
            return Long.parseLong(key.substring(key.lastIndexOf('|') + 1));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** 예: [👑] 주간 킬의 제왕 1위 */
    public static String weekTag(Cat c) {
        return "<b><gradient:" + titleColors(c, 1) + ">[👑] 주간 " + c.titleName + " 1위</gradient></b>";
    }

    static String weeklyText(String key) {
        String[] p = key.split("\\|");
        Cat c = p.length >= 3 ? Cat.of(p[1]) : null;
        return c == null ? null : weekTag(c);
    }

    /** 이번 주 기록 = 지금 값 - 주 시작 값 (줄었으면 0) */
    public long weekly(Cat c, Entry e) {
        long[] b = weekBase.get(e.id());
        return Math.max(0, e.value(c) - (b == null ? 0 : b[c.ordinal()]));
    }

    public List<Entry> weekTop(Cat c) {
        List<Entry> list = new ArrayList<>();
        for (Entry e : entries.values()) if (!excluded(e) && weekly(c, e) > 0) list.add(e);
        list.sort(Comparator.comparingLong((Entry e) -> weekly(c, e)).reversed().thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    /** 지금 값을 이번 주 시작 값으로 (주가 바뀔 때 · 시즌 초기화 뒤) */
    public void snapshotWeek() {
        weekBase.clear();
        for (Entry e : entries.values()) {
            long[] b = new long[Cat.values().length];
            for (Cat c : Cat.values()) b[c.ordinal()] = e.value(c);
            weekBase.put(e.id(), b);
        }
        save();
    }

    /** 주가 바뀌었으면 지난주 1위에게 칭호를 주고 새 주 시작. 처음 켤 때는 시작 값만 기록 */
    public void checkWeek() {
        String now = weekOf(LocalDate.now());
        String last = plugin.getConfig().getString("ranking.week", "");
        if (now.equals(last)) return;
        refreshOnline();
        Map<Cat, Entry> winners = new EnumMap<>(Cat.class);
        Map<Cat, Long> values = new EnumMap<>(Cat.class);
        if (!last.isEmpty()) for (Cat c : Cat.values()) {
            List<Entry> l = weekTop(c);
            if (l.isEmpty()) continue;
            winners.put(c, l.get(0));
            values.put(c, weekly(c, l.get(0)));
        }
        plugin.getConfig().set("ranking.week", now);   // 먼저 저장: 도중에 꺼져도 두 번 주지 않음
        plugin.saveConfig();
        for (var en : winners.entrySet()) grantWeekly(en.getKey(), en.getValue(), values.get(en.getKey()));
        snapshotWeek();
        if (!winners.isEmpty()) plugin.getLogger().info("[주간 순위] " + last + " 주 1위 : " + winners.entrySet().stream().map(en -> en.getKey().label + " " + en.getValue().name()).toList());
    }

    private void grantWeekly(Cat c, Entry e, long value) {
        OfflinePlayer op = Bukkit.getOfflinePlayer(e.id());
        PlayerData d = plugin.store().get(op);
        String key = WEEK_PREFIX + c.key + "|" + (System.currentTimeMillis() + WEEK_MS);
        String old = null;
        for (String k : d.titles) if (k.startsWith(WEEK_PREFIX + c.key + "|")) old = k;
        if (old != null) d.titles.remove(old);   // 연속 1위: 기간을 새로 7일
        d.titles.add(key);
        if (old != null && old.equals(d.activeTitle)) d.activeTitle = key;   // 달고 있던 칭호는 그대로
        long money = giveReward(plugin.getConfig().getConfigurationSection("ranking.weekly-rewards"), op, d, e.name(), 1, c);
        plugin.store().save(d);
        Msg.broadcast("&6[주간 순위] &f지난주 " + weekTag(c) + " &f: " + nickName(d.nickColor, e.name(), "&f") + " &7(" + fmt(c, value) + ")");
        Player online = Bukkit.getPlayer(e.id());
        if (online != null) {
            Msg.send(online, "&e7일 동안 쓸 수 있는 칭호를 받았습니다! " + weekTag(c) + (money > 0 ? " &e+" + Msg.num(money) + "원" : "") + " &8(프로필 → 칭호)");
            Msg.sound(online, "ui.toast.challenge_complete", 0.8f, 1.2f);
        }
    }

    /** 기간이 끝난 주간 칭호를 지움 (달고 있었으면 해제) */
    public void expireTitles(Player p) {
        PlayerData d = data(p);
        long now = System.currentTimeMillis();
        boolean wasActive = d.activeTitle != null && isWeekly(d.activeTitle) && weekUntil(d.activeTitle) <= now;
        if (!d.titles.removeIf(k -> isWeekly(k) && weekUntil(k) <= now)) return;
        if (wasActive) {
            d.activeTitle = null;
            console("lp user " + p.getName() + " meta clear");
        }
        plugin.store().save(d);
        Msg.send(p, "&7주간 순위 칭호의 기간(7일)이 끝났습니다.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoinExpire(PlayerJoinEvent e) {
        expireTitles(e.getPlayer());
    }

    /** /순위 주간 : 분야별 이번 주 TOP 3 · 내 기록 */
    private void weeklyList(CommandSender s) {
        refreshOnline();
        long next = LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY))
                .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        Msg.send(s, "&6[주간 순위] &7매주 월요일 0시, 분야별 1위가 7일 동안 쓰는 칭호를 받습니다. &8(" + kr.wave.core.util.Dur.left(next) + " 남음)");
        for (Cat c : Cat.values()) {
            List<Entry> l = weekTop(c);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(3, l.size()); i++)
                sb.append(i == 0 ? "" : "&7, ").append("&f").append(i + 1).append(". ").append(l.get(i).name()).append(" &7").append(fmt(c, weekly(c, l.get(i))));
            Msg.send(s, " " + weekTag(c) + " &8: " + (l.isEmpty() ? "&8아직 없음" : sb));
        }
        if (s instanceof Player p) {
            Entry me = entries.get(p.getUniqueId());
            if (me != null) {
                StringBuilder sb = new StringBuilder("&7이번 주 내 기록 &8: ");
                for (Cat c : Cat.values()) sb.append("&7").append(c.label).append(" &f").append(fmt(c, weekly(c, me))).append(c.ordinal() < Cat.values().length - 1 ? " &8· " : "");
                Msg.send(s, sb.toString());
            }
        }
    }
}
