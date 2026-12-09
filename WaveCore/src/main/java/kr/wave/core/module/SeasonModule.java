package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.data.GlobalData;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 시즌 초기화 (/시즌)
 * - /시즌 초기화        : 무엇이 얼마나 지워지는지 미리보기 (아무것도 바꾸지 않음)
 * - /시즌 초기화 확인   : 미리보기 후 60초 안에 실행. 자동 백업 후 config.yml season-reset 에서 켠 항목만 초기화
 * - /시즌 정보          : 설정과 마지막 초기화 시각 · 지금 열린 콘텐츠
 * - /시즌 설정 <번호>   : 시즌 번호만 바꾸고 시즌 오픈(로드맵) 잠금을 켬. /시즌 설정 해제 로 잠금 끔
 */
public class SeasonModule extends Module {

    private static final String TAG = "<gradient:#FFD84D:#FF9F1C><b>[시즌]</b></gradient> ";
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter SHOW_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** 미리보기를 본 관리자 -> 확인 마감 시각 */
    private final Map<String, Long> confirmUntil = new HashMap<>();

    public SeasonModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("시즌", ADMIN, this::command, (s, a) -> a.length <= 1 ? List.of("초기화", "정보", "설정")
                : a.length == 2 && a[0].equals("초기화") ? List.of("확인") : List.of(), "season");
        cmd("시즌결산", null, (s, l, a) -> {
            if (kr.wave.core.util.Cmd.isPlayer(s)) showReport((Player) s, false);
        }, "결산");
    }

    /** 초기화 항목 (config.yml season-reset.<key>) */
    private enum Part {
        MONEY("money", true, "일반 캐시 (보유 · 누적)"),
        EXMONEY("exmoney", false, "유료 캐시 (보유 · 누적 · 랭크 진행)"),
        LEVEL("level", true, "레벨 · 경험치"),
        INVENTORIES("inventories", true, "인벤토리 · 엔더 상자 · 바닐라 경험치 (시즌 유지 아이템은 남김)"),
        MARKET("market", true, "장터 매물 · 진행 중인 경매 (판매자 우편함으로 돌려줌, 입찰금은 입찰자에게)"),
        COLLECTIONS("collections", false, "컬렉션 수집 · 보상 수령 기록"),
        BACKPACK("backpack", true, "배낭(개인 창고)"),
        TEAM_STORAGE("team-storage", true, "팀 창고"),
        BET_LIMIT("bet-limit", true, "오늘 도박 베팅 누적"),
        KILLS("kills", true, "처치 수 (순위)"),
        DUELS("duels", true, "결투 전적 (결투의 제왕 순위)"),
        HOUSES("houses", true, "미지의 구역 집 (상자 아이템은 셜커 상자로 묶어 주인 우편함, 모든 집을 빈 집으로)");

        final String key, label;
        final boolean def;

        Part(String key, boolean def, String label) {
            this.key = key;
            this.def = def;
            this.label = label;
        }
    }

    private boolean on(Part p) {
        return plugin.getConfig().getBoolean("season-reset." + p.key, p.def);
    }

    private void command(CommandSender s, String l, String[] a) {
        String sub = a.length == 0 ? "" : a[0];
        switch (sub) {
            case "초기화" -> {
                if (a.length >= 2 && a[1].equals("확인")) run(s);
                else preview(s);
            }
            case "정보" -> info(s);
            case "설정" -> setSeason(s, a);
            default -> {
                Msg.send(s, "&e/시즌 초기화 &7- 무엇이 지워지는지 미리보기");
                Msg.send(s, "&e/시즌 초기화 확인 &7- 미리보기 후 60초 안에 실행 (자동 백업)");
                Msg.send(s, "&e/시즌 정보 &7- 설정과 마지막 초기화 시각 · 지금 열린 콘텐츠");
                Msg.send(s, "&e/시즌 설정 <번호> &7- 시즌 번호만 바꾸고 로드맵대로 콘텐츠를 엶 (초기화 없음) &8| &e/시즌 설정 해제");
            }
        }
    }

    private void info(CommandSender s) {
        Msg.send(s, TAG + "&f초기화 설정 &7(config.yml season-reset)");
        for (Part p : Part.values()) Msg.send(s, " " + (on(p) ? "&a● 초기화" : "&8○ 유지") + " &f" + p.label);
        List<String> cmds = plugin.getConfig().getStringList("season-reset.commands");
        if (!cmds.isEmpty()) Msg.send(s, " &7초기화 후 실행: &f" + String.join(" &7/ &f", cmds));
        Msg.send(s, " &7마지막 초기화: &f" + plugin.getConfig().getString("season-reset.last", "없음"));
        if (!gateOn()) {
            Msg.send(s, TAG + "&7시즌 오픈 잠금 &c꺼짐 &8(모든 콘텐츠 열림. /시즌 설정 <번호> 로 켬)");
            return;
        }
        int n = season();
        Msg.send(s, TAG + "&f지금 &eS" + n + " &7(시즌 오픈 잠금 켜짐)");
        Msg.send(s, " &a열림: &f" + String.join("&7, &f", names(n, true)));
        List<String> next = names(n + 1, false);
        if (!next.isEmpty()) Msg.send(s, " &eS" + (n + 1) + " 오픈 예정: &f" + String.join("&7, &f", next));
        CrateModule cm = plugin.module(CrateModule.class);
        List<String> loose = cm == null ? List.of() : cm.unseasonedWithClosedPrizes();
        if (!loose.isEmpty()) Msg.send(s, " &c시즌이 정해지지 않은 상자: &f" + String.join(", ", loose)
                + " &7- 닫힌 구성품만 빠진 채 열립니다. 상자째 잠그려면 config season-open.crates.<상자>: \"시즌\"");
    }

    private void setSeason(CommandSender s, String[] a) {
        if (a.length >= 2 && a[1].equals("해제")) {
            plugin.getConfig().set("season-open.enabled", false);
            plugin.saveConfig();
            Msg.send(s, TAG + "&7시즌 오픈 잠금을 껐습니다. 모든 콘텐츠가 열립니다.");
            return;
        }
        int n;
        try {
            n = Integer.parseInt(a.length >= 2 ? a[1].replaceAll("(?i)^s", "") : "");
        } catch (NumberFormatException e) {
            Msg.send(s, "&c/시즌 설정 <번호> &7(예: /시즌 설정 1) &8| &c/시즌 설정 해제");
            return;
        }
        if (n < 1) {
            Msg.send(s, "&c시즌 번호는 1 이상이어야 합니다.");
            return;
        }
        plugin.getConfig().set("season-reset.number", n);
        plugin.getConfig().set("season-open.enabled", true);
        plugin.saveConfig();
        log(s.getName() + " | 시즌 번호 설정 S" + n);
        Msg.send(s, TAG + "&f시즌을 &eS" + n + "&f(으)로 설정했습니다. &7(초기화 없음, 시즌 오픈 잠금 켜짐)");
        info(s);
    }

    /* ---------------- 시즌 오픈 (로드맵) ---------------- */
    // 값 "N" = N 시즌부터 계속, "N-M" = N~M 시즌에만. 없는 것은 항상 열림.
    // config season-open.items / crates / features 로 덮어쓰거나 추가 (live config 에는 기본값이 안 들어가므로 기본은 코드에 둠)

    /** 아이템 이름(색 없는 글자)에 이 글자가 들어가면 해당 시즌 */
    private static final Map<String, String> ITEMS = new java.util.LinkedHashMap<>();
    static {
        for (String k : new String[]{"얼어붙은 제왕의", "잿불 낙인검", "양자 물질", "비브라늄"}) ITEMS.put(k, "2");
        ITEMS.put("네더 로드", "2-2");
        for (String k : new String[]{"파괴의 낫", "재앙의 서막 바지", "파멸자의 봉인된 정수", "앱솔루트 퀀텀", "오로라 퀸트라늄"}) ITEMS.put(k, "3");
        for (String k : new String[]{"공허의 속삭임", "뒤틀린 차원의 갑옷", "질풍의 깃털", "파동의 지팡이", "크로노스", "시간의 파편", "천공의 제단 이동권"}) ITEMS.put(k, "4");
        ITEMS.put("천공의 심판자 클레이모어", "4-4");
        ITEMS.put("초승달의 서약", "4-4");
        for (String k : new String[]{"러셀의 패러독스", "아리스토텔레스의 이데아", "그림자 사슬"}) ITEMS.put(k, "5");
        ITEMS.put("대자연의 황혼", "5-5");
        for (String k : new String[]{"혼돈의 아포칼립스", "종말의 투구", "다크니스 웨이브", "메아리 종"}) ITEMS.put(k, "6");
        ITEMS.put("프로스트 그레이브", "6-6");
    }
    /** 상자 id(소문자). 여기 없는 상자는 구성품으로 판단 (시즌 아이템이 있는데 모두 닫혀 있으면 잠김) */
    private static final Map<String, String> CRATES = Map.of("sealedp", "2", "theruiner", "3", "chronos", "4",
            "theechoesofnatural", "5-5", "catastropheofchaos", "6");
    public static final String BOSS = "boss", OVERLORD = "overlord";
    private static final Map<String, String> FEATURES = Map.of(BOSS, "4", OVERLORD, "5");
    private static final Map<String, String> FEATURE_NAMES = Map.of(BOSS, "천공의 심판자 보스", OVERLORD, "오버 로드");

    private Map<String, String> table(String sec, Map<String, String> defs) {
        Map<String, String> m = new java.util.LinkedHashMap<>(defs);
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("season-open." + sec);
        if (c != null) for (String k : c.getKeys(false)) m.put(sec.equals("crates") ? k.toLowerCase() : k, c.getString(k, ""));
        return m;
    }

    public boolean gateOn() {
        return plugin.getConfig().getBoolean("season-open.enabled", false);
    }

    public int season() {
        return Math.max(1, plugin.getConfig().getInt("season-reset.number", 1));
    }

    /** {시작, 끝} (끝이 없으면 MAX). 읽을 수 없으면 null = 항상 열림 */
    static int[] range(String spec) {
        if (spec == null || spec.isBlank()) return null;
        try {
            String[] p = spec.trim().split("-");
            int from = Integer.parseInt(p[0].trim());
            return new int[]{from, p.length > 1 ? Integer.parseInt(p[1].trim()) : Integer.MAX_VALUE};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private int[] itemRange(ItemStack it) {
        String n = Msg.name(it);
        if (n.isEmpty()) return null;
        for (Map.Entry<String, String> e : table("items", ITEMS).entrySet()) if (n.contains(e.getKey())) return range(e.getValue());
        return null;
    }

    /** 지금 시즌에 얻을 수 있는 아이템인가 (상자 · 상점 · 보상) */
    public boolean allowed(ItemStack it) {
        int[] r = gateOn() ? itemRange(it) : null;
        return r == null || (season() >= r[0] && season() <= r[1]);
    }

    /** 아직 열리지 않은 시즌의 아이템인가 (지난 시즌 한정 아이템은 false: 이미 가진 것을 돌려받는 경우) */
    public boolean notYet(ItemStack it) {
        int[] r = gateOn() ? itemRange(it) : null;
        return r != null && season() < r[0];
    }

    /** 상자 시즌. null 이면 상자에 정해진 시즌이 없음 */
    public int[] crateRange(String id) {
        return range(table("crates", CRATES).get(id.toLowerCase()));
    }

    public boolean open(int[] r) {
        return !gateOn() || r == null || (season() >= r[0] && season() <= r[1]);
    }

    public boolean featureOpen(String key) {
        return open(range(table("features", FEATURES).get(key)));
    }

    /** 잠긴 이유: "S4 오픈 예정" / "시즌 종료" */
    public String closedText(int[] r) {
        return r != null && season() < r[0] ? "S" + r[0] + " 오픈 예정" : "시즌 종료";
    }

    public String closedText(ItemStack it) {
        return closedText(itemRange(it));
    }

    public String featureText(String key) {
        return closedText(range(table("features", FEATURES).get(key)));
    }

    /** n 시즌에 열린 것 (all=false 면 n 시즌에 새로 열리는 것만) */
    private List<String> names(int n, boolean all) {
        List<String> out = new ArrayList<>();
        java.util.function.BiConsumer<String, String> add = (name, spec) -> {
            int[] r = range(spec);
            if (r != null && (all ? n >= r[0] && n <= r[1] : n == r[0])) out.add(name + (r[1] != Integer.MAX_VALUE ? " &8(S" + r[1] + "까지)&f" : ""));
        };
        table("items", ITEMS).forEach(add);
        table("features", FEATURES).forEach((k, v) -> add.accept(FEATURE_NAMES.getOrDefault(k, k), v));
        return out;
    }

    /* ---------------- 미리보기 ---------------- */

    private void preview(CommandSender s) {
        long[] money = {0}, ex = {0}, lv = {0}, col = {0}, bp = {0}, players = {0};
        int n = plugin.store().scanAll(d -> {
            players[0]++;
            money[0] += d.money;
            ex[0] += d.exMoney;
            if (d.level > 1 || d.exp > 0) lv[0]++;
            if (!d.collected.isEmpty() || !d.collectionClaimed.isEmpty()) col[0]++;
            for (ItemStack it : d.backpack) if (it != null) {
                bp[0]++;
                break;
            }
        });
        GlobalData g = global();
        int teamItems = 0;
        for (GlobalData.Team t : g.teams.values()) for (ItemStack it : t.storage) if (it != null) teamItems++;
        Msg.send(s, " ");
        Msg.send(s, TAG + "&f시즌 초기화 미리보기 &7(아직 아무것도 바뀌지 않았습니다)");
        Msg.send(s, " &7대상 플레이어 : &f" + n + "명");
        line(s, Part.MONEY, "합계 " + Msg.num(money[0]) + "원");
        line(s, Part.EXMONEY, "합계 " + Msg.num(ex[0]));
        line(s, Part.LEVEL, lv[0] + "명");
        int online = Bukkit.getOnlinePlayers().size();
        line(s, Part.INVENTORIES, "접속 중 " + online + "명은 바로, 나머지 " + Math.max(0, n - online) + "명은 다음 접속 때");
        Msg.send(s, " &a● 시즌 유지 아이템 &7: 인벤토리 · 엔더 상자 · 배낭 · 팀 창고 · 셜커 상자 · 꾸러미 안까지 찾아 다음 접속 때 &f배낭&7으로");
        line(s, Part.MARKET, g.market.size() + "개");
        line(s, Part.COLLECTIONS, col[0] + "명");
        line(s, Part.BACKPACK, bp[0] + "명");
        line(s, Part.TEAM_STORAGE, g.teams.size() + "팀, 아이템 " + teamItems + "칸");
        line(s, Part.BET_LIMIT, "전원");
        if (on(Part.EXMONEY)) Msg.send(s, " &c&l⚠ 유료 캐시도 초기화됩니다. 결제한 금액이 사라지므로 꼭 확인하세요.");
        Msg.send(s, " &7실행하면 먼저 &fplugins/WaveCore/backups/ &7에 전체 백업을 만듭니다.");
        Msg.send(s, " &e60초 안에 &f/시즌 초기화 확인 &e을 입력하면 실행합니다.");
        confirmUntil.put(s.getName(), System.currentTimeMillis() + 60_000);
    }

    private void line(CommandSender s, Part p, String what) {
        Msg.send(s, " " + (on(p) ? "&c● 초기화 " : "&8○ 유지   ") + "&f" + p.label + " &7: " + what);
    }

    /* ---------------- 실행 ---------------- */

    private void run(CommandSender s) {
        Long until = confirmUntil.remove(s.getName());
        if (until == null || until < System.currentTimeMillis()) {
            Msg.send(s, "&c먼저 &f/시즌 초기화 &c로 미리보기를 확인한 뒤 60초 안에 입력하세요.");
            return;
        }
        // 열린 창(장터 · 팀 창고 · 배낭 등)을 닫아 초기화 중에 아이템이 오가지 않게
        for (Player p : Bukkit.getOnlinePlayers()) {
            var top = p.getOpenInventory().getTopInventory();
            if (top != null && top.getHolder() instanceof kr.wave.core.util.Gui) p.closeInventory();
        }
        // 1. 백업
        plugin.store().saveAll();
        plugin.store().flush(15);
        File backup;
        try {
            backup = backup();
        } catch (IOException e) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "시즌 초기화 백업 실패", e);
            Msg.send(s, "&c백업을 만들지 못해 초기화를 멈췄습니다. 서버 콘솔을 확인하세요.");
            return;
        }
        List<String> done = new ArrayList<>();
        // 2. 장터: 판매자 우편함으로 돌려준 뒤 비움
        GlobalData g = global();
        if (on(Part.MARKET)) {
            int n = 0;
            for (GlobalData.Listing li : new ArrayList<>(g.market)) {
                if (li.item != null && li.seller != null) {
                    plugin.module(MailModule.class).send(li.seller, li.item);
                    n++;
                }
            }
            g.market.clear();
            // 진행 중인 경매: 물건은 판매자 우편함, 입찰금은 입찰자에게 돌려줌 (아래 캐시 초기화가 켜져 있으면 함께 지워짐)
            int au = 0;
            for (GlobalData.Auction a : new ArrayList<>(g.auctions)) {
                if (a.item != null && a.seller != null) plugin.module(MailModule.class).send(a.seller, a.item);
                if (a.bidder != null && a.bid > 0) plugin.store().get(a.bidder).money += a.bid;
                au++;
            }
            g.auctions.clear();
            done.add("장터 " + n + "개 · 경매 " + au + "개 반환");
        }
        if (on(Part.TEAM_STORAGE)) {
            for (GlobalData.Team t : g.teams.values()) {
                java.util.UUID owner = null;   // 팀 창고의 시즌 유지 아이템은 팀 마스터(없으면 첫 팀원)에게
                for (var en : t.members.entrySet()) {
                    if (owner == null) owner = en.getKey();
                    if ("마스터".equals(en.getValue())) owner = en.getKey();
                }
                List<ItemStack> keep = kr.wave.core.Items.seasonKeepIn(t.storage);
                if (owner != null && !keep.isEmpty()) plugin.store().get(owner).seasonReturn.addAll(keep);
                t.storage = new ItemStack[54];
            }
            done.add("팀 창고");
        }
        if (on(Part.HOUSES)) {
            int[] h = plugin.module(HouseModule.class).resetHouses();
            done.add("집 " + h[1] + "채 비움 (상자 아이템 " + h[0] + "개 우편 발송)");
        }
        plugin.store().saveGlobal();
        // 3. 플레이어 데이터
        String resetId = LocalDateTime.now().format(FILE_TIME);
        // 순위 TOP 10: 지우기 전에 순위를 정해 두고, 지운 뒤에 보상 (돈 보상이 같이 지워지지 않게)
        RankingModule ranking = plugin.module(RankingModule.class);
        java.util.Map<RankingModule.Cat, java.util.List<RankingModule.Entry>> top10 = null;
        if (ranking != null && plugin.getConfig().getBoolean("ranking.reward-on-season-reset", true)) {
            top10 = ranking.snapshotTop10();
        }
        // 지난 시즌 결산: 초기화로 지워지기 전의 기록을 사람마다 남겨 둠
        String reportSeason = ranking != null ? ranking.seasonName(ranking.defaultSeason()) : "S" + plugin.getConfig().getInt("season-reset.number", 1);
        plugin.store().forAll(d -> buildReport(d, reportSeason, ranking));
        // 접속 중인 사람: 인벤토리 · 엔더 상자를 바로 비우고 시즌 유지 아이템을 모아 둠 (아래에서 배낭으로)
        if (on(Part.INVENTORIES)) for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = data(p);
            d.seasonReturn.addAll(keepItemsOf(p));
            clearVanilla(p);
            d.keepItems.clear();
        }
        int players = plugin.store().forAll(d -> {
            if (on(Part.MONEY)) {
                d.money = 0;
                d.moneyTotal = 0;
            }
            if (on(Part.EXMONEY)) {
                d.exMoney = 0;
                d.exMoneyTotal = 0;
            }
            if (on(Part.LEVEL)) {
                d.level = 1;
                d.exp = 0;
            }
            if (on(Part.COLLECTIONS)) {
                d.collected.clear();
                d.collectionClaimed.clear();
            }
            if (on(Part.BACKPACK)) {
                d.seasonReturn.addAll(kr.wave.core.Items.seasonKeepIn(d.backpack));
                d.backpack = new ItemStack[27];
            }
            if (on(Part.INVENTORIES)) {
                d.seasonReturn.addAll(kr.wave.core.Items.seasonKeepIn(d.respawnItems.toArray(new ItemStack[0])));   // 사망 보관 아이템
                d.respawnItems.clear();
                if (d.savedItem != null) {   // /등록 보관 칸
                    d.seasonReturn.addAll(kr.wave.core.Items.seasonKeepIn(new ItemStack[]{d.savedItem}));
                    d.savedItem = null;
                }
                if (Bukkit.getPlayer(d.uuid) == null) d.pendingWipe = resetId;   // 다음 접속 때 비움
            }
            if (on(Part.BET_LIMIT)) {
                d.betDay = "";
                d.betToday = 0;
            }
            if (on(Part.KILLS)) d.kills = 0;
            if (on(Part.DUELS)) {
                d.duelWins = 0;
                d.duelLosses = 0;
                d.duelStreak = 0;
                d.duelBest = 0;
            }
        });
        for (Part p : Part.values()) if (on(p) && p != Part.MARKET && p != Part.TEAM_STORAGE && p != Part.HOUSES) done.add(p.label);
        for (Player p : Bukkit.getOnlinePlayers()) deliver(p, data(p), true);   // 접속 중인 사람은 바로 배낭으로
        for (Player p : Bukkit.getOnlinePlayers()) showReport(p, true);
        if (ranking != null) {
            if (top10 != null) {
                int n = ranking.payout(top10, ranking.seasonName(ranking.defaultSeason()));
                done.add("순위 TOP 10 보상 " + n + "건");
            }
            ranking.rebuild();
        }
        // 4. 추가 명령어 (예: passadmin season next)
        for (String c : plugin.getConfig().getStringList("season-reset.commands")) {
            String line = c.startsWith("/") ? c.substring(1) : c;
            console(line);
            done.add("명령어: " + line);
        }
        String now = LocalDateTime.now().format(SHOW_TIME);
        plugin.getConfig().set("season-reset.last", now);
        // 시즌 번호: 끝난 시즌의 보상을 준 뒤 다음 시즌으로
        plugin.getConfig().set("season-reset.number", Math.max(1, plugin.getConfig().getInt("season-reset.number", 1)) + 1);
        plugin.saveConfig();
        String summary = String.join(", ", done);
        log(s.getName() + " | 플레이어 " + players + "명 | " + summary + " | 백업 " + backup.getName());
        plugin.getLogger().info("[시즌 초기화] " + s.getName() + " -> " + summary + " (백업 " + backup.getName() + ")");
        Msg.broadcast(" ");
        Msg.broadcast(TAG + "&e새 시즌이 시작되었습니다! &7(" + now + ")");
        kr.wave.core.util.Discord.send("season", "🌱 시즌 초기화", "새 시즌이 시작되었습니다.", kr.wave.core.util.Discord.GREEN,
                "실행자", s.getName(), "플레이어", players + "명", "내용", summary, "백업", backup.getName());
        if (on(Part.HOUSES)) Msg.broadcast("&5[미지의 구역] &f모든 집이 &d빈 집&f이 되었습니다! 먼저 차지하세요. "
                + "<click:run_command:'/미지의구역'><hover:show_text:'<gray>클릭하면 미지의 구역으로 이동합니다'><light_purple><u>[지금 이동]</u></light_purple></hover></click>");
        Msg.broadcast(" ");
        for (Player p : Bukkit.getOnlinePlayers()) {
            Msg.title(p, "<gradient:#FFD84D:#FF9F1C><b>새 시즌 시작!</b></gradient>", "&7모두 같은 출발선에서 다시 시작합니다", 10, 60, 20);
            Msg.sound(p, "ui.toast.challenge_complete", 0.8f, 1f);
        }
        Msg.send(s, "&a[!] 시즌 초기화를 마쳤습니다. &7(플레이어 " + players + "명, 백업: backups/" + backup.getName() + ")");
    }

    /* ---------------- 시즌 유지 아이템 ---------------- */

    /** 지금 들고 있는 시즌 유지 아이템 (가방 · 핫바 · 갑옷 · 왼손 · 엔더 상자, 셜커 상자 안 포함) */
    private static List<ItemStack> keepItemsOf(Player p) {
        List<ItemStack> out = new ArrayList<>(kr.wave.core.Items.seasonKeepIn(p.getInventory().getContents()));
        out.addAll(kr.wave.core.Items.seasonKeepIn(p.getEnderChest().getContents()));
        return out;
    }

    /** 사본 갱신: 월드 플레이어 데이터가 사라졌을 때 되돌려 줄 목록 */
    private void snapshot(Player p) {
        PlayerData d = data(p);
        d.keepItems.clear();
        d.keepItems.addAll(keepItemsOf(p));
    }

    /** 인벤토리(가방 · 핫바 · 갑옷 · 왼손) · 엔더 상자 · 바닐라 경험치 비우기 */
    private static void clearVanilla(Player p) {
        p.getInventory().clear();
        p.getEnderChest().clear();
        p.setLevel(0);
        p.setExp(0);
        p.setTotalExperience(0);
    }

    /** 모아 둔 시즌 유지 아이템을 배낭 빈칸에 넣음 (배낭이 차면 우편함) */
    private void deliver(Player p, PlayerData d, boolean now) {
        if (d.seasonReturn.isEmpty()) return;
        int slots = Math.max(2, Math.min(3, d.backpackRows)) * 9, inBag = 0, mailed = 0;
        for (ItemStack it : d.seasonReturn) {
            boolean put = false;
            for (int i = 0; i < slots && i < d.backpack.length; i++) {
                if (d.backpack[i] == null || d.backpack[i].getType().isAir()) {
                    d.backpack[i] = it.clone();
                    put = true;
                    inBag++;
                    break;
                }
            }
            if (!put) {
                plugin.module(MailModule.class).send(p.getUniqueId(), it.clone());
                mailed++;
            }
        }
        int total = d.seasonReturn.size();
        d.seasonReturn.clear();
        plugin.store().save(d);
        Msg.send(p, TAG + "&f" + (now ? "새 시즌이 시작되었습니다." : "새 시즌이 시작되었습니다. (지난 접속 이후)")
                + " 시즌이 지나도 남는 아이템 &e" + total + "개&f를 &e배낭&f에 넣어 드렸습니다. &7(/배낭)"
                + (mailed > 0 ? " &8(배낭이 가득 차 " + mailed + "개는 우편함)" : ""));
        plugin.getLogger().info("[시즌 유지 아이템] " + p.getName() + " : 배낭 " + inBag + "개, 우편함 " + mailed + "개");
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.NORMAL)
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerData d = data(p);
        boolean worldLost = !p.hasPlayedBefore() && !d.keepItems.isEmpty();
        if (!worldLost && d.pendingWipe.isEmpty() && d.seasonReturn.isEmpty()) return;
        later(1, () -> {
            if (!p.isOnline()) return;
            boolean changed = false;
            if (worldLost) {
                // 맵 초기화 등으로 월드의 플레이어 데이터가 없음: 마지막 사본을 씀 (인벤토리는 이미 비어 있음)
                d.seasonReturn.addAll(d.keepItems);
                plugin.getLogger().info("[시즌 유지 아이템] " + p.getName() + " 님의 월드 데이터가 없어 사본 " + d.keepItems.size() + "개로 복구");
                changed = true;
            } else if (!d.pendingWipe.isEmpty()) {
                // 시즌 초기화 때 접속하지 않았음: 지금 실제로 가진 것에서 시즌 유지 아이템을 모으고 비움
                d.seasonReturn.addAll(keepItemsOf(p));
                clearVanilla(p);
                changed = true;
            }
            d.pendingWipe = "";
            d.keepItems.clear();
            if (changed || !d.seasonReturn.isEmpty()) deliver(p, d, false);
            snapshot(p);
        });
    }

    /** 나갈 때 사본 갱신 (Store 가 저장하기 전에) */
    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        snapshot(e.getPlayer());
    }

    private int snapTimer;

    /** 5분마다 접속 중인 사람의 사본 갱신 (서버가 갑자기 꺼져도 최근 상태로) */
    @Override
    public void secondTick() {
        if (++snapTimer < 300) return;
        snapTimer = 0;
        for (Player p : Bukkit.getOnlinePlayers()) snapshot(p);
    }

    private File backup() throws IOException {
        return kr.wave.core.util.Backup.zip(plugin, "season-" + LocalDateTime.now().format(FILE_TIME));
    }

    private void log(String line) {
        File dir = new File(plugin.getDataFolder(), "logs");
        dir.mkdirs();
        try {
            Files.writeString(new File(dir, "season-reset.log").toPath(), LocalDateTime.now().format(SHOW_TIME) + " | " + line + System.lineSeparator(),
                    StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            plugin.getLogger().warning("시즌 초기화 기록을 남기지 못했습니다: " + e.getMessage());
        }
    }

    /** 지난 시즌 결산 저장 (초기화 전에 호출) */
    private void buildReport(PlayerData d, String season, RankingModule ranking) {
        if (d.moneyTotal == 0 && d.kills == 0 && d.level <= 1) return;   // 활동이 없던 사람은 만들지 않음
        java.util.List<String> r = new java.util.ArrayList<>();
        r.add(season);
        r.add("&7번 돈 &8: &e" + Msg.num(d.moneyTotal) + "원");
        r.add("&7처치 &8: &c" + Msg.num(d.kills) + "회");
        r.add("&7레벨 &8: &bLv." + d.level);
        if (ranking != null) for (RankingModule.Cat c : RankingModule.Cat.values()) {
            int k = ranking.rankOf(c, d.uuid);
            r.add("&7" + c.label + " 순위 &8: " + (k > 0 ? "&f" + k + "위" : "&8순위 밖")
                    + (k >= 1 && k <= 10 ? " &8- " + RankingModule.titleText(RankingModule.titleKey(season, c, k)) : ""));
        }
        d.seasonReport = r;
        d.seasonReportNew = true;
    }

    /** 결산 보여 주기. onlyNew 면 아직 못 본 것만 */
    public void showReport(Player p, boolean onlyNew) {
        PlayerData d = data(p);
        if (d.seasonReport.isEmpty() || (onlyNew && !d.seasonReportNew)) {
            if (!onlyNew) Msg.send(p, TAG + "&7아직 시즌 결산이 없습니다. 시즌이 끝나면 만들어집니다.");
            return;
        }
        d.seasonReportNew = false;
        plugin.store().save(d);
        String season = d.seasonReport.get(0);
        kr.wave.core.util.Fanfare.tell(p, "#FFE259:#FFA751", season + " 시즌 결산", "&f수고하셨습니다!",
                d.seasonReport.subList(1, d.seasonReport.size()).toArray(new String[0]));
    }

    @org.bukkit.event.EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onJoinReport(org.bukkit.event.player.PlayerJoinEvent e) {
        Player p = e.getPlayer();
        later(80, () -> {
            if (p.isOnline()) showReport(p, true);
        });
    }
}
