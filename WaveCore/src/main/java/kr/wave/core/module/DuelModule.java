package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.attribute.Attributable;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 1v1.sk : 1대1 대전 (돈 걸기 · 전적 · 결투의 제왕 순위) */
public class DuelModule extends Module {

    /** 신청자 -> 대상 */
    private final Map<UUID, UUID> requests = new HashMap<>();
    private final Map<UUID, String> modes = new HashMap<>();
    /** 신청자 -> 걸 돈 (수락할 때 두 사람에게서 뺌) */
    private final Map<UUID, Long> bets = new HashMap<>();
    /** 대전 중: 플레이어 -> 상대 */
    private final Map<UUID, UUID> opponents = new HashMap<>();
    /** 대전 중: 플레이어 -> 이미 낸 돈 (이긴 사람이 두 배로 받음) */
    private final Map<UUID, Long> stakes = new HashMap<>();
    /** 대전 중: 플레이어 -> 모드 (재미 = 죽어도 아이템 · 경험치 유지) / 대전 번호 (시간 제한이 다음 대전을 끝내지 않게) */
    private final Map<UUID, String> activeMode = new HashMap<>();
    private final Map<UUID, Integer> token = new HashMap<>();
    private int seq;

    public DuelModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("duel", null, this::duelCmd, "대전");
        cmd("accept", null, this::acceptCmd);
        cmd("deny", null, this::denyCmd);
    }

    /** 끄는 동안 끝나지 않은 대전의 건 돈은 돌려줌 */
    @Override
    public void disable() {
        for (var en : stakes.entrySet()) refund(en.getKey(), en.getValue());
        stakes.clear();
    }

    private void refund(UUID id, long bet) {
        if (bet <= 0) return;
        PlayerData d = plugin.store().get(id);
        d.money += bet;
        plugin.store().save(d);
    }

    static String modeDesc(String mode) {
        return "재미".equals(mode) ? "죽어도 아이템 · 경험치 유지" : "죽으면 평소처럼 떨어뜨림";
    }

    /** 대전이 끝났을 때 (승패 · 무승부 · 취소) 대전 상태를 지움 */
    private void clearDuel(UUID id) {
        opponents.remove(id);
        activeMode.remove(id);
        token.remove(id);
    }

    private void clearRequest(UUID id) {
        requests.remove(id);
        modes.remove(id);
        bets.remove(id);
    }

    public boolean inDuel(Player p) {
        return opponents.containsKey(p.getUniqueId());
    }

    private void duelCmd(CommandSender s, String l, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        Player t = Cmd.online(Cmd.arg(a, 0));
        String mode = Cmd.arg(a, 1);
        if (mode == null || !(mode.equals("재미") || mode.equals("노멀"))) {
            Msg.send(p, "&c모드를 선택하세요! /duel [상대] [재미/노멀] [걸 돈] &7(재미 = 죽어도 아이템 · 경험치 유지, 노멀 = 평소처럼 떨어뜨림)");
            return;
        }
        long bet = 0;
        if (a.length >= 3) {
            Long b = Cmd.num(a[2]);
            if (b == null || b <= 0) {
                Msg.send(p, "&c걸 돈은 1원 이상 숫자로 입력하세요. /duel [상대] [재미/노멀] [걸 돈]");
                return;
            }
            bet = b;
        }
        if (t == null) {
            Msg.send(p, "&c접속 중인 플레이어가 아닙니다.");
            return;
        }
        if (t == p) {
            Msg.send(p, "&c자기 자신에게는 대전을 신청할 수 없습니다.");
            return;
        }
        if (inDuel(p)) {
            Msg.send(p, "&c당신은 이미 대전 중입니다!");
            return;
        }
        if (inDuel(t)) {
            Msg.send(p, "&c" + t.getName() + "님은 이미 다른 사람과 대전 중입니다.");
            return;
        }
        if (!canDuel(t)) {
            Msg.send(p, "&c" + t.getName() + "님은 지금 대전을 받을 수 없습니다.");
            return;
        }
        if (requests.containsKey(p.getUniqueId())) {
            Msg.send(p, "&c이미 대전 신청을 보냈습니다!");
            return;
        }
        if (bet > 0) {
            AltModule alt = plugin.module(AltModule.class);
            if (alt != null && alt.sameNetwork(p.getUniqueId(), t.getUniqueId())) {   // 부계정끼리 돈 옮기기 막음
                Msg.send(p, "&c같은 곳(IP)에서 접속한 계정끼리는 돈을 걸 수 없습니다.");
                return;
            }
            if (data(p).money < bet) {
                Msg.send(p, "&c소지금이 부족합니다. &7(보유 " + Msg.num(data(p).money) + "원)");
                return;
            }
            bets.put(p.getUniqueId(), bet);
        }
        requests.put(p.getUniqueId(), t.getUniqueId());
        modes.put(p.getUniqueId(), mode);
        Msg.send(p, "&a" + t.getName() + "님에게 " + mode + " 모드로 대전 신청을 보냈습니다." + (bet > 0 ? " &e(걸린 돈 " + Msg.num(bet) + "원)" : ""));
        Msg.send(t, " ");
        Msg.send(t, " ");
        Msg.send(t, "                        <i><b><gradient:#FF3636:#FF5353><i><b>1V1 DUEL</b></i></gradient></b></i>");
        Msg.send(t, " ");
        Msg.send(t, "      &7" + p.getName() + " 님이 대전 신청을 보냈습니다! &c(모드 : " + mode + " &7- " + modeDesc(mode) + "&c)");
        if (bet > 0) Msg.send(t, "      &e걸린 돈 : " + Msg.num(bet) + "원 &7(수락하면 두 사람 모두 내고, 이긴 사람이 다 가져감)");
        Msg.send(t, "               &7해당 요청은 30초 후 만료됩니다.");
        Msg.send(t, " ");
        t.sendMessage(Msg.c("              &a[대전 수락]").clickEvent(ClickEvent.runCommand("/accept " + p.getName()))
                .hoverEvent(HoverEvent.showText(Msg.c("&a클릭하여 대전 수락하기")))
                .append(Msg.c("        &c[대전 거절]").clickEvent(ClickEvent.runCommand("/deny " + p.getName()))
                        .hoverEvent(HoverEvent.showText(Msg.c("&c클릭하여 대전 거절하기")))));
        Msg.send(t, " ");
        Msg.send(t, " ");
        UUID pid = p.getUniqueId();
        UUID tid = t.getUniqueId();
        later(600, () -> {
            if (tid.equals(requests.get(pid))) {
                clearRequest(pid);
                Player tp = Bukkit.getPlayer(tid);
                Player pp = Bukkit.getPlayer(pid);
                if (tp != null) Msg.send(tp, "&c" + (pp != null ? pp.getName() : "상대") + "님과의 대전 신청이 만료되었습니다.");
                if (pp != null) Msg.send(pp, "&c대전 신청이 만료되었습니다.");
            }
        });
    }

    private void acceptCmd(CommandSender s, String l, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        Player req = Cmd.online(Cmd.arg(a, 0));
        if (req == null || !p.getUniqueId().equals(requests.get(req.getUniqueId()))) {
            Msg.send(p, "&c대전 신청이 없습니다.");
            return;
        }
        if (inDuel(p) || inDuel(req)) {
            Msg.send(p, "&c이미 대전 중인 플레이어가 있습니다.");
            return;
        }
        if (!canDuel(p) || !canDuel(req)) {
            Msg.send(p, "&c지금은 대전을 시작할 수 없는 상태입니다. &7(전투 중 또는 천공의 제단)");
            Msg.send(req, "&c" + p.getName() + "님과의 대전을 시작할 수 없습니다. &7(전투 중 또는 천공의 제단)");
            clearRequest(req.getUniqueId());
            return;
        }
        long bet = bets.getOrDefault(req.getUniqueId(), 0L);
        PlayerData pd = data(p), rd = data(req);
        if (bet > 0 && (pd.money < bet || rd.money < bet)) {
            String who = pd.money < bet ? p.getName() : req.getName();
            Msg.send(p, "&c" + who + "님의 소지금이 걸린 돈(" + Msg.num(bet) + "원)보다 적어 대전을 시작할 수 없습니다.");
            Msg.send(req, "&c" + who + "님의 소지금이 걸린 돈(" + Msg.num(bet) + "원)보다 적어 대전을 시작할 수 없습니다.");
            clearRequest(req.getUniqueId());
            return;
        }
        requests.remove(req.getUniqueId());
        bets.remove(req.getUniqueId());
        if (bet > 0) {
            pd.money -= bet;
            rd.money -= bet;
            plugin.store().save(pd);
            plugin.store().save(rd);
            stakes.put(p.getUniqueId(), bet);
            stakes.put(req.getUniqueId(), bet);
            Msg.send(p, "&e걸린 돈 " + Msg.num(bet) + "원을 냈습니다. 이기면 " + Msg.num(bet * 2) + "원을 받습니다.");
            Msg.send(req, "&e걸린 돈 " + Msg.num(bet) + "원을 냈습니다. 이기면 " + Msg.num(bet * 2) + "원을 받습니다.");
        }
        opponents.put(p.getUniqueId(), req.getUniqueId());
        opponents.put(req.getUniqueId(), p.getUniqueId());
        String mode = modes.getOrDefault(req.getUniqueId(), "노멀");
        int id = ++seq;
        for (Player x : List.of(p, req)) {
            activeMode.put(x.getUniqueId(), mode);
            token.put(x.getUniqueId(), id);
        }
        // 시간 제한: 끝나지 않으면 무승부 (건 돈은 돌려줌)
        long limit = Math.max(30, plugin.getConfig().getInt("duel.time-limit-seconds", 180)) * 20L;
        UUID pid = p.getUniqueId(), rid = req.getUniqueId();
        if (limit > 600) later(60 + limit - 600, () -> {
            if (!same(pid, rid, id)) return;
            for (Player x : List.of(p, req)) if (x.isOnline()) Msg.send(x, "&e[!] 30초 안에 승부가 나지 않으면 무승부로 끝납니다.");
        });
        later(60 + limit, () -> draw(pid, rid, id));
        for (int i = 3; i >= 1; i--) {
            int sec = i;
            later((3 - i) * 20L, () -> {
                if (!p.isOnline()) return;
                Msg.title(p, "&a" + sec + "초 뒤 전장으로 이동합니다...", "&7준비하세요!", 10, 20, 10);
                Msg.soundAt(p.getLocation(), "entity.arrow.hit_player", 1, 2);
            });
        }
        later(60, () -> {
            if (!inDuel(p) || !inDuel(req)) return;
            Msg.send(p, "&a대전 시작!");
            Msg.send(req, "&a대전 시작!");
            World w = Bukkit.getWorld(world("duel"));
            if (w == null) {
                plugin.getLogger().warning("대전 월드 '" + world("duel") + "' 를 찾을 수 없습니다.");
                for (Player x : List.of(p, req)) {   // 대전 중으로 묶이지 않게 풀고 건 돈은 돌려줌
                    clearDuel(x.getUniqueId());
                    modes.remove(x.getUniqueId());
                    Long b = stakes.remove(x.getUniqueId());
                    if (b != null) refund(x.getUniqueId(), b);
                    Msg.send(x, "&c대전 장소를 찾을 수 없어 대전을 취소했습니다." + (b != null ? " &7(걸린 돈은 돌려 드렸습니다)" : ""));
                }
                return;
            }
            p.teleport(pos(w, "duel.pos1", -44.55, -50.0, 32.54));
            req.teleport(pos(w, "duel.pos2", -44.55, -50.0, 100.0));
            later(1, () -> Msg.soundAt(p.getLocation(), "entity.ender_dragon.growl", 1, 1));
        });
    }

    private boolean same(UUID a, UUID b, int id) {
        return b.equals(opponents.get(a)) && token.getOrDefault(a, -1) == id && token.getOrDefault(b, -1) == id;
    }

    /** 시간 제한: 무승부 (전적에 안 셈, 건 돈은 돌려주고 스폰으로) */
    private void draw(UUID a, UUID b, int id) {
        if (!same(a, b, id)) return;
        for (UUID u : List.of(a, b)) {
            clearDuel(u);
            modes.remove(u);
            Long bet = stakes.remove(u);
            if (bet != null) refund(u, bet);
            Player x = Bukkit.getPlayer(u);
            if (x == null) continue;
            Msg.send(x, "&e[!] 시간이 다 되어 무승부로 끝났습니다." + (bet != null ? " &7(걸린 돈 " + Msg.num(bet) + "원을 돌려 드렸습니다)" : ""));
            Msg.sound(x, "block.note_block.bass", 0.8f, 1f);
            tpWorld(x, "spawn");
        }
    }

    /** 전투 태그 중이거나 천공의 제단에 있으면 대전 불가 */
    private boolean canDuel(Player p) {
        CombatTagModule ct = plugin.module(CombatTagModule.class);
        if (ct != null && ct.tagged(p)) return false;
        RouletteModule r = plugin.module(RouletteModule.class);
        if (r != null && r.inGame(p)) return false;
        BossModule b = plugin.module(BossModule.class);
        return b == null || !b.restricted(p);
    }

    private Location pos(World w, String path, double x, double y, double z) {
        List<Double> c = plugin.getConfig().getDoubleList(path);
        if (c.size() >= 3) return new Location(w, c.get(0), c.get(1), c.get(2));
        return new Location(w, x, y, z);
    }

    private void denyCmd(CommandSender s, String l, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        Player req = Cmd.online(Cmd.arg(a, 0));
        if (req == null || !p.getUniqueId().equals(requests.get(req.getUniqueId()))) {
            Msg.send(p, "&c거절할 대전 신청이 없습니다.");
            return;
        }
        clearRequest(req.getUniqueId());
        Msg.send(req, "&c" + p.getName() + "님이 대전 신청을 거절했습니다.");
        Msg.send(p, "&c대전 신청을 거절했습니다.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!inDuel(e.getPlayer())) return;
        e.setCancelled(true);
        Msg.send(e.getPlayer(), "&c대전 중에는 명령어를 사용할 수 없습니다!");
    }

    /** 재미 모드: 죽어도 아이템 · 경험치 유지 (다른 사망 처리보다 먼저) */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeathKeep(PlayerDeathEvent e) {
        if (!"재미".equals(activeMode.get(e.getEntity().getUniqueId()))) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        end(e.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clearRequest(e.getPlayer().getUniqueId());
        end(e.getPlayer());
    }

    /** loser 가 졌을 때 대전 종료 (죽음 · 나감) */
    private void end(Player loser) {
        UUID lid = loser.getUniqueId();
        UUID oid = opponents.get(lid);
        if (oid == null) return;
        clearDuel(lid);
        clearDuel(oid);
        modes.remove(oid);
        modes.remove(lid);
        long bet = stakes.getOrDefault(lid, 0L);
        stakes.remove(lid);
        stakes.remove(oid);
        PlayerData wd = plugin.store().get(oid), ld = data(loser);
        if (bet > 0) wd.money += bet * 2;
        AltModule alt = plugin.module(AltModule.class);
        boolean sameIp = alt != null && alt.sameNetwork(oid, lid);
        boolean counted = !sameIp || plugin.getConfig().getBoolean("ranking.count-same-ip", true);   // 같은 IP 끼리 전적 · 순위에 셀지 (업적은 늘 안 셈)
        if (counted) {
            wd.duelWins++;
            wd.duelStreak++;
            wd.duelBest = Math.max(wd.duelBest, wd.duelStreak);
            ld.duelLosses++;
            ld.duelStreak = 0;
        }
        plugin.store().save(wd);
        plugin.store().saveAuto(ld);
        RankingModule rk = plugin.module(RankingModule.class);
        if (rk != null && counted) {
            rk.put(wd);
            rk.resort();
        }
        if (loser.isOnline()) Msg.send(loser, "&c결투에서 졌습니다." + (bet > 0 ? " &7(걸린 돈 " + Msg.num(bet) + "원)" : "") + " &8전적 " + record(ld));
        Player winner = Bukkit.getPlayer(oid);
        if (winner == null) return;
        if (counted && !sameIp) AchievementModule.add(plugin, winner, "duel", 1);
        if (counted && wd.duelStreak >= 3)
            Msg.broadcast("&c[결투] &f" + nickName(wd.nickColor, winner.getName(), "&f") + " &f님이 결투 &e" + wd.duelStreak + "연승&f 중입니다!");
        Msg.send(winner, " ");
        Msg.send(winner, " ");
        Msg.send(winner, "                         <i><b><gradient:#FF3636:#FF5353><i><b>1V1 DUEL</b></i></gradient></b></i>");
        Msg.send(winner, " ");
        Msg.send(winner, "         &7대전이 종료되었습니다! " + winner.getName() + " 님이 승리했습니다.");
        if (bet > 0) Msg.send(winner, "                    &e+" + Msg.num(bet * 2) + "원 &7(걸린 돈)");
        Msg.send(winner, "                 &8전적 " + record(wd));
        Msg.send(winner, " ");
        Msg.send(winner, "                 &77초 뒤 스폰으로 이동됩니다...");
        Msg.send(winner, " ");
        Msg.send(winner, " ");
        double max = winner instanceof Attributable ? WeaponModule.maxHealth(winner) : 20;
        winner.setHealth(Math.min(max, 20));
        later(120, () -> {
            if (winner.isOnline()) tpWorld(winner, "spawn");
        });
    }

    /** 예: 12승 3패 (80%) · 4연승 */
    public static String record(PlayerData d) {
        int all = d.duelWins + d.duelLosses;
        return d.duelWins + "승 " + d.duelLosses + "패" + (all > 0 ? " (" + (d.duelWins * 100 / all) + "%)" : "") + (d.duelStreak >= 2 ? " · " + d.duelStreak + "연승" : "");
    }

    /** 대전 월드에서 겉날개 착용 금지 */
    @Override
    public void secondTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!inWorld(p, "duel")) continue;
            ItemStack chest = p.getInventory().getChestplate();
            if (chest != null && chest.getType() == Material.ELYTRA) {
                p.getInventory().setChestplate(null);
                It.give(p, chest);   // 바닥에 떨어뜨리지 않고 인벤토리로 (가득 차면 발밑)
                Msg.send(p, "&c대전 중에는 겉날개를 사용할 수 없습니다!");
            }
        }
    }
}
