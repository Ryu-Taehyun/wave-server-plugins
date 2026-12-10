package kr.wave.core.data;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 플레이어 한 명의 데이터 (Skript 변수 {money::uuid}, {level::...} 등을 모은 것) */
public class PlayerData {

    public final UUID uuid;
    public String name = "";

    /* 캐시 */
    public long money;
    public long moneyTotal;
    public long exMoney;
    public long exMoneyTotal;
    /** 도박 하루 베팅 누적 (betDay 날짜 기준, 날짜가 바뀌면 0부터) */
    public String betDay = "";
    public long betToday;
    /** 레이드 하루 입장 횟수 (raidDay 날짜 기준) */
    public String raidDay = "";
    public int raidToday;

    /* 레벨 */
    public int level = 1;
    public long exp;

    /* 치장 */
    /** 0 흰색, 1 빨강, 2 금색, 3 보라, 4 마젠타 */
    public int nickColor;
    /** 보유한 닉네임 색상 변경권: red, gold, purple, magenta */
    public final Set<String> nickPapers = new HashSet<>();
    /** 보유 칭호: ace, supreme, exceed, peerless, ultimate, sealed, destroy, nether, 7days */
    public final Set<String> titles = new HashSet<>();
    /** 지금 적용 중인 칭호 (titles 의 키, 없으면 null) */
    public String activeTitle;
    /** 상자 가상 키 (상자 이름 -> 개수) */
    public final java.util.Map<String, Integer> crateKeys = new java.util.HashMap<>();
    /** 달성 랭크: ace, supreme, exceed, peerless, ultimate */
    public final Set<String> ranks = new HashSet<>();
    /** 킬 특수 효과 0 없음, 1 번개, 2 폭죽, 3 폭발 */
    public int killEffect;
    /** 크라운 처치 알림 표식: 보유 여부 / 켜짐 여부 */
    public boolean crownOwned;
    /** 오픈 기념: 기간 중 접속한 날짜 · 받은 보상(join, d7, d14) · 🎉 처치 알림 표식 보유/켜짐 */
    public final Set<String> openDays = new HashSet<>(), openClaims = new HashSet<>();
    public boolean openMarkOwned, openMark;
    public boolean crownKill;
    /** 전용 킬 알림을 끈 무기 (claymore / frost). 끄면 일반 킬 알림 */
    public final Set<String> killLogOff = new HashSet<>();
    /** 파티클 연출을 끈 무기 (claymore / frost). 능력은 그대로 */
    public final Set<String> fxOff = new HashSet<>();
    /** 내 화면에서 숨길 무기 타격 파티클 (무기 키: chaos, claymore ...) */
    public final Set<String> hideFx = new HashSet<>();
    /** 다른 사람이 /정보 에서 내 컬렉션 진행을 볼 수 있는지 */
    public boolean collectionPublic = true;
    /** 다른 플레이어 처치 수 (순위용, 시즌 초기화 때 0) */
    public int kills;
    /** 결투 전적 (시즌 초기화 때 0): 승(결투의 제왕 순위) · 패 · 지금 연승 · 최고 연승 */
    public int duelWins, duelLosses, duelStreak, duelBest;

    /* 보관 */
    public final List<ItemStack> mailbox = new ArrayList<>();
    /** 시즌이 지나도 남는 아이템의 사본 (접속 종료 · 5분마다 갱신). 월드 플레이어 데이터가 사라졌을 때 되돌려 줌 */
    public final List<ItemStack> keepItems = new ArrayList<>();
    /** 시즌 초기화로 인벤토리를 비워야 하는데 그때 접속하지 않았던 경우 (다음 접속 때 처리). 비어 있으면 없음 */
    public String pendingWipe = "";
    /** 다음 접속 때 배낭으로 넣어 줄 시즌 유지 아이템 (시즌 초기화 · 맵 초기화) */
    public final List<ItemStack> seasonReturn = new ArrayList<>();
    /** 배낭 (최대 3줄 = 27칸 저장, 보이는 줄 수는 backpackRows) */
    public ItemStack[] backpack = new ItemStack[27];
    public int backpackRows = 2;
    /** 오버 로드: 수령한 별 단계 */
    public final Set<Integer> overlordClaimed = new HashSet<>();
    /** 컬렉션: 한 번이라도 가져 본 아이템 키 / 보상을 받은 컬렉션 키 */
    public final Set<String> collected = new HashSet<>();
    public final Set<String> collectionClaimed = new HashSet<>();
    /** 튜토리얼 */
    public boolean tutorialStarted, tutorialFinished;
    public boolean unknownGuideSeen;   // 미지의 구역 첫 입장 안내 창
    public final Set<String> tutorialSteps = new HashSet<>();
    /** 구매 제한 상품 구매 횟수 (상품 키 -> 횟수) */
    public final java.util.Map<String, Integer> purchases = new java.util.HashMap<>();
    public ItemStack savedItem;
    /** 리스폰 시 돌려줄 아이템 (뉴비 보호, 드롭 방지 아이템) */
    public final List<ItemStack> respawnItems = new ArrayList<>();

    /* 뉴비 */
    public long newbiePassUntil;
    public long newbieStart;
    /** 제재 기록 (최신이 뒤): "yyyy-MM-dd HH:mm | 종류 | 내용 | 처리자" */
    public final List<String> sanctions = new ArrayList<>();
    /** 누적 경고 수 */
    public int warnings;
    /** 채팅 금지가 풀리는 시각 (밀리초, 0 이면 없음) */
    public long muteUntil;
    public String muteReason = "";
    /** 출석: 마지막 출석 날짜 · 연속 일수 · 총 일수 */
    public String attendDay = "";
    /** 랭크 주간 우편을 받은 주 (그 주 월요일 날짜) */
    public String rankMailWeek = "";
    /** 오버 로드 휘장 획득 알림을 보낸 개수 (-1 = 아직 셈 안 함: 처음엔 알림 없이 지금 개수로) */
    public int insigniaSeen = -1;
    public int attendStreak, attendTotal;
    /** 친구 (서로 수락한 사람) */
    public final Set<UUID> friends = new HashSet<>();
    /** 지난 시즌 결산: 첫 줄 = 시즌 이름, 나머지 = 보여줄 줄. seasonReportNew = 아직 못 본 결산 */
    public List<String> seasonReport = new ArrayList<>();
    public boolean seasonReportNew;
    /** 친구 접속 알림 받기 (기본 켜짐) · 친구 돈 선물 하루 한도 계산용 */
    public boolean friendAlert = true;
    public String giftDay = "";
    public long giftToday;
    /** 마지막 퇴장 시각 (환영 메시지용) */
    public long lastSeen;

    /** 컬렉션 획득 공지 여부 (0 클레이모어, 1 · 3 (삭제된 사신의 영혼 · 심장), 2 (예전 헬멧), 4 프로스트 그레이브, 5 초승달의 서약) */
    public final boolean[] collectionAnnounced = new boolean[6];
    /** 예전 데이터(공지 칸 4개)를 읽음: 새로 생긴 공지 칸은 이미 가진 아이템이면 조용히 '공지함' 처리 (한 번) */
    public transient boolean seedNewAnnounce;

    /** 업적용 누적 기록 (시즌 초기화와 상관없이 유지): pvp, streak, duel, boss, mob, ore, playtime(분), quiz, supply */
    public final java.util.Map<String, Long> stats = new java.util.HashMap<>();
    /** 달성한 업적 단계 (알림을 보낸 것) / 보상을 받은 업적 단계. 키 = 업적id:단계번호 */
    public final Set<String> achReached = new HashSet<>();
    public final Set<String> achClaimed = new HashSet<>();

    /** global, local, team */
    public String channel = "global";

    public PlayerData(UUID uuid) {
        this.uuid = uuid;
    }

    public boolean newbiePassActive() {
        return newbiePassUntil > System.currentTimeMillis();
    }

    public void load(YamlConfiguration y) {
        name = y.getString("name", "");
        money = y.getLong("money");
        moneyTotal = y.getLong("money-total");
        exMoney = y.getLong("exmoney");
        exMoneyTotal = y.getLong("exmoney-total");
        betDay = y.getString("bet-day", "");
        betToday = y.getLong("bet-today");
        raidDay = y.getString("raid-day", "");
        raidToday = y.getInt("raid-today");
        level = Math.max(1, y.getInt("level", 1));
        exp = y.getLong("exp");
        nickColor = y.getInt("nick-color");
        nickPapers.addAll(y.getStringList("nick-papers"));
        titles.addAll(y.getStringList("titles"));
        activeTitle = y.getString("active-title");
        ConfigurationSection ck = y.getConfigurationSection("crate-keys");
        if (ck != null) for (String k : ck.getKeys(false)) crateKeys.put(k, ck.getInt(k));
        ranks.addAll(y.getStringList("ranks"));
        killEffect = y.getInt("kill-effect");
        crownKill = y.getBoolean("crown-kill");
        killLogOff.addAll(y.getStringList("kill-log-off"));
        openDays.addAll(y.getStringList("open-days"));
        openClaims.addAll(y.getStringList("open-claims"));
        openMarkOwned = y.getBoolean("open-mark-owned");
        openMark = y.getBoolean("open-mark");
        fxOff.addAll(y.getStringList("fx-off"));
        hideFx.addAll(y.getStringList("hide-fx"));
        collectionPublic = y.getBoolean("collection-public", true);
        kills = y.getInt("kills", 0);
        duelWins = y.getInt("duel-wins");
        duelLosses = y.getInt("duel-losses");
        duelStreak = y.getInt("duel-streak");
        duelBest = y.getInt("duel-best");
        crownOwned = y.getBoolean("crown-owned", crownKill);
        readItems(y.getList("mailbox"), mailbox);
        readItems(y.getList("keep-items"), keepItems);
        pendingWipe = y.getString("pending-wipe", "");
        readItems(y.getList("season-return"), seasonReturn);
        backpackRows = Math.max(2, Math.min(3, y.getInt("backpack-rows", 2)));
        for (Object o : y.getList("overlord-claimed", new ArrayList<>())) if (o instanceof Number n) overlordClaimed.add(n.intValue());
        if (overlordClaimed.contains(7)) titles.add("overlord");   // 예전 ★7 입장 메시지 → OVER LORD 칭호
        if (ranks.contains("ultimate")) titles.add("ultimate");
        collected.addAll(y.getStringList("collected"));
        collectionClaimed.addAll(y.getStringList("collection-claimed"));
        tutorialStarted = y.getBoolean("tutorial.started");
        tutorialFinished = y.getBoolean("tutorial.finished");
        unknownGuideSeen = y.getBoolean("unknown-guide");
        tutorialSteps.addAll(y.getStringList("tutorial.steps"));
        ConfigurationSection pu = y.getConfigurationSection("purchases");
        if (pu != null) for (String k : pu.getKeys(false)) purchases.put(k, pu.getInt(k));
        ConfigurationSection bp = y.getConfigurationSection("backpack");
        if (bp != null) {
            for (String k : bp.getKeys(false)) {
                try {
                    int i = Integer.parseInt(k);
                    if (i >= 0 && i < backpack.length) backpack[i] = bp.getItemStack(k);
                } catch (NumberFormatException e) {
                    kr.wave.core.util.Log.warn("플레이어 " + name + " 데이터: 배낭 칸 번호가 올바르지 않아 건너뜁니다: " + k);
                }
            }
        }
        savedItem = y.getItemStack("saved-item");
        readItems(y.getList("respawn-items"), respawnItems);
        newbiePassUntil = y.getLong("newbie-pass-until");
        newbieStart = y.getLong("newbie-start");
        sanctions.addAll(y.getStringList("sanctions"));
        warnings = y.getInt("warnings");
        muteUntil = y.getLong("mute-until");
        muteReason = y.getString("mute-reason", "");
        attendDay = y.getString("attend-day", "");
        rankMailWeek = y.getString("rank-mail-week", y.getString("ultimate-week", ""));
        insigniaSeen = y.getInt("insignia-seen", -1);
        attendStreak = y.getInt("attend-streak");
        for (String f : y.getStringList("friends")) {
            try {
                friends.add(UUID.fromString(f));
            } catch (IllegalArgumentException ignored) {
            }
        }
        seasonReport = new ArrayList<>(y.getStringList("season-report"));
        seasonReportNew = y.getBoolean("season-report-new");
        friendAlert = y.getBoolean("friend-alert", true);
        giftDay = y.getString("gift-day", "");
        giftToday = y.getLong("gift-today");
        attendTotal = y.getInt("attend-total");
        lastSeen = y.getLong("last-seen");
        List<Boolean> ann = y.getBooleanList("collection-announced");
        for (int i = 0; i < Math.min(ann.size(), collectionAnnounced.length); i++) collectionAnnounced[i] = ann.get(i);
        seedNewAnnounce = !ann.isEmpty() && ann.size() < collectionAnnounced.length;
        channel = y.getString("channel", "global");
        ConfigurationSection st = y.getConfigurationSection("stats");
        if (st != null) for (String k : st.getKeys(false)) stats.put(k, st.getLong(k));
        achReached.addAll(y.getStringList("ach-reached"));
        achClaimed.addAll(y.getStringList("ach-claimed"));
    }

    public long stat(String key) {
        return stats.getOrDefault(key, 0L);
    }

    public String toYaml() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", name);
        y.set("money", money);
        y.set("money-total", moneyTotal);
        y.set("exmoney", exMoney);
        y.set("exmoney-total", exMoneyTotal);
        y.set("bet-day", betDay);
        y.set("bet-today", betToday);
        y.set("raid-day", raidDay);
        y.set("raid-today", raidToday);
        y.set("level", level);
        y.set("exp", exp);
        y.set("nick-color", nickColor);
        y.set("nick-papers", new ArrayList<>(nickPapers));
        y.set("titles", new ArrayList<>(titles));
        y.set("active-title", activeTitle);
        for (java.util.Map.Entry<String, Integer> en : crateKeys.entrySet()) if (en.getValue() > 0) y.set("crate-keys." + en.getKey(), en.getValue());
        y.set("ranks", new ArrayList<>(ranks));
        y.set("kill-effect", killEffect);
        y.set("crown-kill", crownKill);
        y.set("kill-log-off", new java.util.ArrayList<>(killLogOff));
        y.set("open-days", new java.util.ArrayList<>(openDays));
        y.set("open-claims", new java.util.ArrayList<>(openClaims));
        y.set("open-mark-owned", openMarkOwned);
        y.set("open-mark", openMark);
        y.set("fx-off", new java.util.ArrayList<>(fxOff));
        y.set("hide-fx", new java.util.ArrayList<>(hideFx));
        y.set("collection-public", collectionPublic);
        y.set("kills", kills);
        y.set("duel-wins", duelWins);
        y.set("duel-losses", duelLosses);
        y.set("duel-streak", duelStreak);
        y.set("duel-best", duelBest);
        y.set("crown-owned", crownOwned);
        y.set("mailbox", new ArrayList<>(mailbox));
        y.set("keep-items", new ArrayList<>(keepItems));
        y.set("pending-wipe", pendingWipe);
        y.set("season-return", new ArrayList<>(seasonReturn));
        for (int i = 0; i < backpack.length; i++) if (backpack[i] != null) y.set("backpack." + i, backpack[i]);
        y.set("backpack-rows", backpackRows);
        y.set("overlord-claimed", new ArrayList<>(overlordClaimed));
        y.set("collected", new ArrayList<>(collected));
        y.set("collection-claimed", new ArrayList<>(collectionClaimed));
        y.set("tutorial.started", tutorialStarted);
        y.set("tutorial.finished", tutorialFinished);
        y.set("unknown-guide", unknownGuideSeen);
        y.set("tutorial.steps", new ArrayList<>(tutorialSteps));
        for (java.util.Map.Entry<String, Integer> en : purchases.entrySet()) y.set("purchases." + en.getKey(), en.getValue());
        y.set("saved-item", savedItem);
        y.set("respawn-items", new ArrayList<>(respawnItems));
        y.set("newbie-pass-until", newbiePassUntil);
        y.set("newbie-start", newbieStart);
        y.set("sanctions", new ArrayList<>(sanctions));
        y.set("warnings", warnings);
        y.set("mute-until", muteUntil);
        y.set("mute-reason", muteReason);
        y.set("attend-day", attendDay);
        y.set("rank-mail-week", rankMailWeek);
        y.set("insignia-seen", insigniaSeen);
        y.set("attend-streak", attendStreak);
        y.set("friends", friends.stream().map(UUID::toString).toList());
        y.set("season-report", seasonReport);
        y.set("season-report-new", seasonReportNew);
        y.set("friend-alert", friendAlert);
        y.set("gift-day", giftDay);
        y.set("gift-today", giftToday);
        y.set("attend-total", attendTotal);
        y.set("last-seen", lastSeen);
        List<Boolean> ann = new ArrayList<>();
        for (boolean b : collectionAnnounced) ann.add(b);
        y.set("collection-announced", ann);
        y.set("channel", channel);
        for (java.util.Map.Entry<String, Long> en : stats.entrySet()) y.set("stats." + en.getKey(), en.getValue());
        y.set("ach-reached", new ArrayList<>(achReached));
        y.set("ach-claimed", new ArrayList<>(achClaimed));
        return y.saveToString();
    }

    private static void readItems(List<?> list, List<ItemStack> into) {
        if (list == null) return;
        for (Object o : list) if (o instanceof ItemStack it) into.add(it);
    }
}
