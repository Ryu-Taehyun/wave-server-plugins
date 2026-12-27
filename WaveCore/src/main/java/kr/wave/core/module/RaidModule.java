package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.GlobalData;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Msg;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 레이드 던전 '심연의 균열'
 * - 경기장: /wave setwarp raid (서 있는 위치가 중심, 평평한 곳 권장). 한 번에 한 파티만
 * - /레이드 시작 : 나 + 반경 15칸 안의 접속 중인 팀원 (최대 4명, 최소 config raid.min-players)
 * - 1~3웨이브 → 중간 보스 '균열의 파수꾼' → 최종 보스 '심연의 군주', 제한 시간 안에 모두 처치하면 성공
 * - 레이드 안에서 죽으면 아이템 · 경험치 유지, 그 판에서는 빠짐. 모두 빠지거나 시간이 지나면 실패
 * - 하루 입장 횟수 제한 (자정에 초기화), 클리어 보상 돈 + 강화석, 10회 클리어 칭호
 */
public class RaidModule extends Module {

    public static final String TAG = "<b><gradient:#B388FF:#7C4DFF>[ 레이드 ]</gradient></b> ";
    public static final String NAME = "<b><gradient:#B388FF:#4A148C>심연의 균열</gradient></b>";
    public static final String TITLE = "<b><italic:false><gradient:#B388FF:#4A148C>[🌀] 균열의 정복자</gradient></b>";
    private static final String[] STAGES = {"1웨이브", "2웨이브", "3웨이브", "중간 보스", "최종 보스"};
    private static final double RANGE = 60;   // 경기장 중심에서 이만큼 넘게 벗어나면 이탈

    private final NamespacedKey key;

    /** 지금 진행 중인 레이드 (없으면 null) */
    Run run;

    static final class Run {
        final Location arena;
        final Set<UUID> members = new LinkedHashSet<>(), alive = new LinkedHashSet<>();
        final List<LivingEntity> mobs = new ArrayList<>();
        int stage = -1, left, total;
        BossBar bar;

        Run(Location arena) {
            this.arena = arena;
        }
    }

    public RaidModule(WaveCore plugin) {
        super(plugin);
        key = new NamespacedKey(plugin, "raid");
    }

    @Override
    public void enable() {
        cmd("레이드", null, (s, l, a) -> {
            if (!Cmd.isPlayer(s)) return;
            Player p = (Player) s;
            if (a.length > 0 && a[0].equals("시작")) {
                String err = start(p);
                if (err != null) Msg.send(p, TAG + "&c" + err);
            } else info(p);
        }, "raid");
    }

    @Override
    public void disable() {
        if (run != null) end(false, "서버가 종료되어 레이드가 중단되었습니다.");
    }

    private int cfgInt(String k, int def) {
        return plugin.getConfig().getInt("raid." + k, def);
    }

    /** 오늘 들어간 횟수 */
    public int used(PlayerData d) {
        return LocalDate.now().toString().equals(d.raidDay) ? d.raidToday : 0;
    }

    public boolean running() {
        return run != null;
    }

    public boolean inRaid(Player p) {
        return run != null && run.alive.contains(p.getUniqueId());
    }

    private void info(Player p) {
        PlayerData d = data(p);
        int limit = cfgInt("daily-limit", 2);
        Msg.send(p, " ");
        Msg.send(p, TAG + NAME + " &7(" + cfgInt("min-players", 2) + "~" + cfgInt("max-players", 4) + "인 파티)");
        Msg.send(p, "   &71~3웨이브 → &c중간 보스 &7→ &4최종 보스 &8(제한 시간 " + cfgInt("time-limit-minutes", 10) + "분)");
        Msg.send(p, "   &7보상 : &e" + Msg.num(plugin.getConfig().getLong("raid.reward-money", 30_000)) + "원 &7+ &d강화석 " + cfgInt("reward-stones", 3) + "개 &8(10회 클리어 시 칭호 " + TITLE + "&8)");
        Msg.send(p, "   &7오늘 입장 : &f" + used(d) + " / " + limit + "회 &8· 클리어 " + d.stat("raid") + "회");
        Msg.send(p, "   &7안에서 죽어도 아이템은 잃지 않습니다.");
        Msg.send(p, "   " + (run != null ? "&c지금 다른 파티가 도전 중입니다." : "&e/레이드 시작 &7- 반경 15칸 안의 팀원과 함께 입장"));
        Msg.send(p, " ");
    }

    /** 레이드 시작. 실패하면 이유, 성공하면 null */
    public String start(Player p) {
        if (!plugin.getConfig().getBoolean("raid.enabled", true)) return "레이드가 꺼져 있습니다.";
        Location arena = global().warp("raid");
        if (arena == null || arena.getWorld() == null) return "레이드 장소가 아직 정해지지 않았습니다. (관리자: /wave setwarp raid)";
        if (run != null) return "지금 다른 파티가 도전 중입니다. 잠시 후 다시 시도하세요.";
        List<Player> party = new ArrayList<>();
        party.add(p);
        GlobalData.Team t = global().teamOf(p.getUniqueId());
        if (t != null) for (UUID id : t.members.keySet()) {
            Player m = Bukkit.getPlayer(id);
            if (m == null || m == p || party.size() >= cfgInt("max-players", 4)) continue;
            if (m.getWorld() == p.getWorld() && m.getLocation().distanceSquared(p.getLocation()) <= 15 * 15 && !m.isDead()) party.add(m);
        }
        int min = cfgInt("min-players", 2);
        if (party.size() < min) return "반경 15칸 안에 팀원이 " + (min - 1) + "명 이상 있어야 합니다. (지금 " + (party.size() - 1) + "명)";
        CombatTagModule ct = plugin.module(CombatTagModule.class);
        int limit = cfgInt("daily-limit", 2);
        RouletteModule rl = plugin.module(RouletteModule.class);
        for (Player m : party) {
            if (rl != null && rl.inGame(m)) return m.getName() + " 님이 러시안 룰렛 중입니다.";
            if (ct != null && ct.tagged(m)) return m.getName() + " 님이 전투 중입니다.";
            if (used(data(m)) >= limit) return m.getName() + " 님은 오늘 입장 횟수(" + limit + "회)를 다 썼습니다.";
        }
        String today = LocalDate.now().toString();
        run = new Run(arena.clone());
        run.total = run.left = cfgInt("time-limit-minutes", 10) * 60;
        run.bar = BossBar.bossBar(Msg.c(NAME), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
        try {
            arena.getChunk().addPluginChunkTicket(plugin);   // 경기장 청크 유지
        } catch (RuntimeException | LinkageError e) {
            kr.wave.core.util.Log.once("raid:ticket", "레이드 경기장 청크를 고정하지 못했습니다: " + e);
        }
        for (Player m : party) {
            PlayerData d = data(m);
            d.raidToday = used(d) + 1;
            d.raidDay = today;
            plugin.store().save(d);
            run.members.add(m.getUniqueId());
            run.alive.add(m.getUniqueId());
            m.teleport(arena);
            m.showBossBar(run.bar);
            Msg.title(m, NAME, "&7곧 첫 웨이브가 시작됩니다", 5, 40, 10);
            Msg.send(m, TAG + "&f" + NAME + " &7에 입장했습니다. &8(오늘 " + d.raidToday + "/" + limit + "회)");
        }
        return null;
    }

    /* ======================= 진행 ======================= */

    @Override
    public void secondTick() {
        Run r = run;
        if (r == null) return;
        r.left--;
        r.mobs.removeIf(m -> !m.isValid() || m.isDead());
        for (UUID id : new ArrayList<>(r.alive)) {
            Player m = Bukkit.getPlayer(id);
            if (m != null && m.getWorld() == r.arena.getWorld() && m.getLocation().distanceSquared(r.arena) <= RANGE * RANGE) continue;
            r.alive.remove(id);
            if (m != null) {
                m.hideBossBar(r.bar);
                Msg.send(m, TAG + "&c경기장을 벗어나 레이드에서 빠졌습니다.");
            }
        }
        if (r.alive.isEmpty()) {
            end(false, "파티가 모두 쓰러졌습니다.");
            return;
        }
        if (r.left <= 0) {
            end(false, "제한 시간이 지났습니다.");
            return;
        }
        if (r.mobs.isEmpty()) {
            if (r.stage >= STAGES.length - 1) {
                end(true, null);
                return;
            }
            spawnStage(r, ++r.stage);
        }
        r.bar.name(Msg.c(NAME + " &8| &f" + STAGES[Math.max(0, r.stage)] + " &8| &7남은 적 &f" + r.mobs.size() + " &8| &e" + r.left / 60 + ":" + String.format("%02d", r.left % 60)));
        r.bar.progress(Math.max(0f, Math.min(1f, r.left / (float) r.total)));
    }

    private void spawnStage(Run r, int st) {
        int n = r.members.size();
        double scale = 0.5 + 0.25 * n;   // 2명 = 1배
        switch (st) {
            case 0 -> {
                for (int i = 0; i < 3 + 2 * n; i++) spawn(r, Zombie.class, null, 30 * scale, 5);
            }
            case 1 -> {
                for (int i = 0; i < 2 + n; i++) spawn(r, Zombie.class, null, 30 * scale, 5);
                for (int i = 0; i < 2 + n; i++) spawn(r, Skeleton.class, null, 25 * scale, 4);
            }
            case 2 -> {
                for (int i = 0; i < 2 + n; i++) spawn(r, WitherSkeleton.class, null, 40 * scale, 8);
            }
            case 3 -> spawn(r, Ravager.class, "<b><gradient:#FF5252:#B71C1C>균열의 파수꾼</gradient></b>", plugin.getConfig().getDouble("raid.mid-boss-health", 150) * scale, 10);
            default -> {
                spawn(r, WitherSkeleton.class, "<b><gradient:#B388FF:#311B92>심연의 군주</gradient></b>", plugin.getConfig().getDouble("raid.boss-health", 400) * scale, 14);
                for (int i = 0; i < n; i++) spawn(r, WitherSkeleton.class, null, 40 * scale, 8);
            }
        }
        for (UUID id : r.alive) {
            Player m = Bukkit.getPlayer(id);
            if (m == null) continue;
            Msg.title(m, (st >= 3 ? "&c&l" : "&f&l") + STAGES[st], "&7적 " + r.mobs.size() + "마리", 5, 30, 10);
            Msg.sound(m, st >= 3 ? "entity.wither.spawn" : "event.raid.horn", 0.6f, 1f);
        }
    }

    private void spawn(Run r, Class<? extends LivingEntity> type, String name, double hp, double dmg) {
        double a = Math.random() * Math.PI * 2, d = 5 + Math.random() * 3;
        Location l = r.arena.clone().add(Math.cos(a) * d, 0, Math.sin(a) * d);
        LivingEntity e = r.arena.getWorld().spawn(l, type, m -> {
            m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            if (name != null) {
                m.customName(Msg.c(name));
                m.setCustomNameVisible(true);
            }
            BossModule.setAttr(m, hp, "max_health", "generic.max_health");
            BossModule.setAttr(m, dmg, "attack_damage", "generic.attack_damage");
            BossModule.setAttr(m, 40, "follow_range", "generic.follow_range");
            org.bukkit.attribute.Attribute at = BossModule.attr("max_health", "generic.max_health");
            org.bukkit.attribute.AttributeInstance mh = at == null ? null : m.getAttribute(at);
            m.setHealth(mh == null ? m.getHealth() : Math.min(hp, mh.getValue()));
            try {   // shortcut: 목 서버에서 없는 기능은 건너뜀
                m.setRemoveWhenFarAway(false);
                if (m instanceof Zombie z) z.setShouldBurnInDay(false);
                if (m instanceof AbstractSkeleton s) s.setShouldBurnInDay(false);
            } catch (RuntimeException ignored) {
            }
        });
        r.mobs.add(e);
        if (e instanceof Mob mob && !r.alive.isEmpty()) {
            List<UUID> ids = new ArrayList<>(r.alive);
            Player target = Bukkit.getPlayer(ids.get((int) (Math.random() * ids.size())));
            if (target != null) mob.setTarget(target);
        }
    }

    /** 레이드 끝: 남은 몹 제거, 보상, 스폰으로 이동 */
    void end(boolean win, String reason) {
        Run r = run;
        if (r == null) return;
        run = null;
        for (LivingEntity m : r.mobs) if (m.isValid()) m.remove();
        try {
            r.arena.getChunk().removePluginChunkTicket(plugin);
        } catch (RuntimeException | LinkageError ignored) {
        }
        long money = plugin.getConfig().getLong("raid.reward-money", 30_000);
        int stones = cfgInt("reward-stones", 3);
        List<String> names = new ArrayList<>();
        for (UUID id : r.members) {
            Player m = Bukkit.getPlayer(id);
            if (m == null) continue;
            m.hideBossBar(r.bar);
            names.add(m.getName());
            if (r.alive.contains(id)) m.teleport(spawnPoint() != null ? spawnPoint() : m.getWorld().getSpawnLocation());
            if (!win) {
                Msg.title(m, "&c&l레이드 실패", "&7" + reason, 5, 50, 15);
                Msg.send(m, TAG + "&c레이드 실패 &7- " + reason);
                continue;
            }
            PlayerData d = data(m);
            d.money += money;
            d.moneyTotal += money;
            d.stats.merge("raid", 1L, Long::sum);
            int cubes = cfgInt("reward-cubes", 1);
            List<ItemStack> give = new ArrayList<>(List.of(Items.enhanceStone().asQuantity(stones)));
            if (cubes > 0) give.add(Items.cube().asQuantity(cubes));
            for (ItemStack left : m.getInventory().addItem(give.toArray(new ItemStack[0])).values())
                plugin.module(MailModule.class).send(id, left);   // 가방이 꽉 차면 우편으로
            boolean title = d.stat("raid") >= 10 && d.titles.add("raid");
            plugin.store().save(d);
            Msg.title(m, "<gradient:#B388FF:#FFFFFF><b>레이드 클리어!</b></gradient>", "&e" + Msg.num(money) + "원 &7+ &d강화석 " + stones + "개", 5, 60, 15);
            Msg.send(m, TAG + "&a클리어! &7보상 &e" + Msg.num(money) + "원 &7+ &d강화석 " + stones + "개" + (cubes > 0 ? " &7+ &5잠재능력 큐브 " + cubes + "개" : "") + " &8(누적 클리어 " + d.stat("raid") + "회)");
            if (title) Msg.send(m, "   &6칭호 획득 : " + TITLE + " &7(/메뉴 → 칭호)");
            Msg.sound(m, "ui.toast.challenge_complete", 0.7f, 1f);
        }
        if (win && !names.isEmpty()) Msg.broadcast(TAG + "&f" + String.join(", ", names) + " &7파티가 " + NAME + "&7을 클리어했습니다!");
    }

    /* ======================= 이벤트 ======================= */

    private boolean raidMob(LivingEntity e) {
        return e.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    /** 레이드 몹은 전리품 없음 (강화석 드롭 포함) */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMobDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Player || !raidMob(e.getEntity())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
    }

    /** 레이드 중 사망: 아이템 · 경험치 유지 (다른 사망 처리보다 먼저, 결투 재미 모드와 같은 방식) */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Run r = run;
        Player p = e.getEntity();
        if (r == null || !r.alive.contains(p.getUniqueId())) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        r.alive.remove(p.getUniqueId());
        p.hideBossBar(r.bar);
        for (UUID id : r.members) {
            Player m = Bukkit.getPlayer(id);
            if (m != null) Msg.send(m, TAG + "&c" + p.getName() + " &7님이 쓰러졌습니다. &8(남은 인원 " + r.alive.size() + "명)");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Run r = run;
        Player p = e.getPlayer();
        if (r == null || !r.alive.remove(p.getUniqueId())) return;
        p.hideBossBar(r.bar);
        Location s = spawnPoint();
        if (s != null) p.teleport(s);   // 다시 접속했을 때 빈 경기장에 남지 않게
    }

    /** 테스트용: 레이드 몹 수 */
    public int mobCount() {
        return run == null ? 0 : run.mobs.size();
    }

    /** 테스트용: 지금 웨이브 몹 모두 제거 */
    public void killAll() {
        if (run != null) for (LivingEntity m : run.mobs) m.remove();
    }
}
