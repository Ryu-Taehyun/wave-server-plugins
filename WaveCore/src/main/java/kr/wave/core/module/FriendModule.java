package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Msg;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 친구
 * - /친구 추가 <이름>      : 접속 중인 사람에게 친구 요청 (상대는 클릭으로 수락 · 거절)
 * - /친구 수락 · 거절 <이름>
 * - /친구 삭제 <이름>
 * - /친구 목록 (기본)      : 접속 여부 · 클릭으로 귓속말
 * - /친구 텔레포트 <이름>  : 접속 중인 친구에게 이동 요청 (친구가 수락하면 이동)
 * 친구가 접속하면 알림이 옵니다. 친구 수 제한: friends.max (기본 30)
 */
public class FriendModule extends Module {

    private static final String TAG = "<b><gradient:#7EE787:#2EA043>[ 친구 ]</gradient></b> ";
    private static final long EXPIRE = 60_000;

    /** 받는 사람 → (보낸 사람 → 만료 시각) */
    private final Map<UUID, Map<UUID, Long>> friendReq = new HashMap<>();
    private final Map<UUID, Map<UUID, Long>> tpReq = new HashMap<>();

    public FriendModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("친구", null, this::command, (s, a) -> {
            if (a.length <= 1) return List.of("목록", "추가", "수락", "거절", "삭제", "텔레포트");
            List<String> names = new ArrayList<>();
            if (s instanceof Player p) {
                if (a[0].equals("삭제") || a[0].equals("텔레포트"))
                    for (UUID f : data(p).friends) names.add(Bukkit.getOfflinePlayer(f).getName());
                else for (Player o : Bukkit.getOnlinePlayers()) if (o != p) names.add(o.getName());
            }
            return names.stream().filter(n -> n != null && n.toLowerCase().startsWith(a[a.length - 1].toLowerCase())).toList();
        }, "friend", "friends");
    }

    private void command(CommandSender s, String label, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        String sub = a.length == 0 ? "목록" : a[0];
        if (sub.equals("목록")) {
            list(p);
            return;
        }
        if (a.length < 2) {
            Msg.send(p, TAG + "&c/친구 " + sub + " <이름>");
            return;
        }
        switch (sub) {
            case "추가" -> add(p, a[1]);
            case "수락" -> accept(p, a[1]);
            case "거절" -> deny(p, a[1]);
            case "삭제" -> remove(p, a[1]);
            case "텔레포트", "tp" -> tp(p, a[1]);
            case "tp수락" -> tpAccept(p, a[1]);
            case "tp거절" -> {
                take(tpReq, p, a[1]);
                Msg.send(p, TAG + "&7이동 요청을 거절했습니다.");
            }
            default -> Msg.send(p, TAG + "&c/친구 [목록|추가|수락|거절|삭제|텔레포트] <이름>");
        }
    }

    private void list(Player p) {
        PlayerData d = data(p);
        Msg.send(p, " ");
        Msg.send(p, TAG + "&f내 친구 &7(" + d.friends.size() + "/" + max() + ")");
        if (d.friends.isEmpty()) Msg.send(p, " &8아직 친구가 없습니다. &7/친구 추가 <이름>");
        List<UUID> sorted = new ArrayList<>(d.friends);
        sorted.sort((x, y) -> Boolean.compare(Bukkit.getPlayer(y) != null, Bukkit.getPlayer(x) != null));
        for (UUID f : sorted) {
            OfflinePlayer o = Bukkit.getOfflinePlayer(f);
            Player on = Bukkit.getPlayer(f);
            String name = o.getName() == null ? "?" : o.getName();
            Component line = Msg.c(on != null ? " &a● &f" + Msg.esc(name) + " &8[귓속말]" : " &8○ &7" + Msg.esc(name) + " &8" + ago(o.getLastSeen()));
            if (on != null) line = line.clickEvent(ClickEvent.suggestCommand("/귓 " + name + " ")).hoverEvent(HoverEvent.showText(Msg.c("&a클릭하여 귓속말")));
            p.sendMessage(line);
        }
        Msg.send(p, " &8/친구 추가 · 삭제 · 텔레포트 <이름>");
    }

    private static String ago(long ms) {
        if (ms <= 0) return "";
        long m = Math.max(0, (System.currentTimeMillis() - ms) / 60_000);
        return m < 60 ? m + "분 전" : m < 1440 ? m / 60 + "시간 전" : m / 1440 + "일 전";
    }

    private int max() {
        return plugin.getConfig().getInt("friends.max", 30);
    }

    private void add(Player p, String name) {
        Player t = Bukkit.getPlayerExact(name);
        PlayerData d = data(p);
        if (t == null) { Msg.send(p, TAG + "&c접속 중인 플레이어만 추가할 수 있습니다."); return; }
        if (t == p) { Msg.send(p, TAG + "&c자기 자신은 추가할 수 없습니다."); return; }
        if (d.friends.contains(t.getUniqueId())) { Msg.send(p, TAG + "&7이미 친구입니다."); return; }
        if (d.friends.size() >= max()) { Msg.send(p, TAG + "&c친구는 최대 " + max() + "명까지입니다."); return; }
        // 상대도 나에게 요청해 둔 상태면 바로 친구
        if (friendReq.getOrDefault(p.getUniqueId(), Map.of()).containsKey(t.getUniqueId())) { accept(p, t.getName()); return; }
        friendReq.computeIfAbsent(t.getUniqueId(), k -> new HashMap<>()).put(p.getUniqueId(), System.currentTimeMillis() + EXPIRE);
        Msg.send(p, TAG + "&f" + Msg.esc(t.getName()) + "&7님에게 친구 요청을 보냈습니다. &8(60초)");
        request(t, p, "친구 요청", "/친구 수락 ", "/친구 거절 ");
    }

    /** 받는 사람에게 [수락] [거절] 버튼 */
    private void request(Player to, Player from, String what, String yes, String no) {
        Msg.send(to, " ");
        to.sendMessage(Msg.c(TAG + "&e" + Msg.esc(from.getName()) + "&f님의 " + what + "  ")
                .append(Msg.c("&a&l[수락]").clickEvent(ClickEvent.runCommand(yes + from.getName())).hoverEvent(HoverEvent.showText(Msg.c("&a클릭하여 수락"))))
                .append(Msg.c("  "))
                .append(Msg.c("&c&l[거절]").clickEvent(ClickEvent.runCommand(no + from.getName())).hoverEvent(HoverEvent.showText(Msg.c("&c클릭하여 거절")))));
        Msg.sound(to, "entity.experience_orb.pickup", 1f, 1.4f);
    }

    /** 유효한 요청이면 꺼냄 (없거나 만료면 null) */
    private UUID take(Map<UUID, Map<UUID, Long>> reqs, Player me, String fromName) {
        Player from = Bukkit.getPlayerExact(fromName);
        Map<UUID, Long> m = reqs.get(me.getUniqueId());
        if (from == null || m == null) return null;
        Long until = m.remove(from.getUniqueId());
        return until != null && until > System.currentTimeMillis() ? from.getUniqueId() : null;
    }

    private void accept(Player p, String name) {
        UUID id = take(friendReq, p, name);
        Player f = id == null ? null : Bukkit.getPlayer(id);
        if (f == null) { Msg.send(p, TAG + "&c받은 친구 요청이 없거나 만료되었습니다."); return; }
        PlayerData a = data(p), b = data(f);
        if (a.friends.size() >= max() || b.friends.size() >= max()) { Msg.send(p, TAG + "&c친구 수가 가득 찼습니다."); return; }
        a.friends.add(f.getUniqueId());
        b.friends.add(p.getUniqueId());
        plugin.store().save(a);
        plugin.store().save(b);
        Msg.send(p, TAG + "&f" + Msg.esc(f.getName()) + "&a님과 친구가 되었습니다!");
        Msg.send(f, TAG + "&f" + Msg.esc(p.getName()) + "&a님과 친구가 되었습니다!");
        Msg.sound(p, "entity.player.levelup", 0.6f, 1.6f);
        Msg.sound(f, "entity.player.levelup", 0.6f, 1.6f);
    }

    private void deny(Player p, String name) {
        UUID id = take(friendReq, p, name);
        Msg.send(p, TAG + (id == null ? "&c받은 친구 요청이 없거나 만료되었습니다." : "&7친구 요청을 거절했습니다."));
        Player f = id == null ? null : Bukkit.getPlayer(id);
        if (f != null) Msg.send(f, TAG + "&f" + Msg.esc(p.getName()) + "&7님이 친구 요청을 거절했습니다.");
    }

    private void remove(Player p, String name) {
        PlayerData d = data(p);
        OfflinePlayer o = Bukkit.getOfflinePlayer(name);
        if (!d.friends.remove(o.getUniqueId())) { Msg.send(p, TAG + "&c친구 목록에 없는 이름입니다."); return; }
        plugin.store().save(d);
        PlayerData od = plugin.store().get(o);
        od.friends.remove(p.getUniqueId());
        plugin.store().save(od);
        Msg.send(p, TAG + "&f" + Msg.esc(String.valueOf(o.getName())) + "&7님을 친구에서 삭제했습니다.");
    }

    /** 친구에게 이동 요청 */
    private void tp(Player p, String name) {
        Player t = Bukkit.getPlayerExact(name);
        if (t == null || !data(p).friends.contains(t.getUniqueId())) { Msg.send(p, TAG + "&c접속 중인 친구에게만 요청할 수 있습니다."); return; }
        CombatTagModule ct = plugin.module(CombatTagModule.class);
        if (ct != null && ct.tagged(p)) { Msg.send(p, TAG + "&c전투 중에는 이동 요청을 보낼 수 없습니다."); return; }
        tpReq.computeIfAbsent(t.getUniqueId(), k -> new HashMap<>()).put(p.getUniqueId(), System.currentTimeMillis() + EXPIRE);
        Msg.send(p, TAG + "&f" + Msg.esc(t.getName()) + "&7님에게 이동 요청을 보냈습니다. &8(60초)");
        request(t, p, "이동 요청", "/친구 tp수락 ", "/친구 tp거절 ");
    }

    private void tpAccept(Player p, String name) {
        UUID id = take(tpReq, p, name);
        Player f = id == null ? null : Bukkit.getPlayer(id);
        if (f == null) { Msg.send(p, TAG + "&c받은 이동 요청이 없거나 만료되었습니다."); return; }
        CombatTagModule ct = plugin.module(CombatTagModule.class);
        if (ct != null && (ct.tagged(p) || ct.tagged(f))) { Msg.send(p, TAG + "&c전투 중에는 이동할 수 없습니다."); return; }
        f.teleport(p.getLocation());
        Msg.send(f, TAG + "&f" + Msg.esc(p.getName()) + "&a님에게 이동했습니다!");
        Msg.send(p, TAG + "&f" + Msg.esc(f.getName()) + "&7님이 이동해 왔습니다.");
        Msg.sound(f, "entity.enderman.teleport", 0.5f, 1);
    }

    /* 접속 알림 */

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        notifyFriends(e.getPlayer(), "&a접속했습니다");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        friendReq.remove(e.getPlayer().getUniqueId());
        tpReq.remove(e.getPlayer().getUniqueId());
    }

    private void notifyFriends(Player p, String what) {
        for (UUID f : data(p).friends) {
            Player o = Bukkit.getPlayer(f);
            if (o == null) continue;
            Msg.send(o, TAG + "&f" + Msg.esc(p.getName()) + "&7님이 " + what + "&7.");
            Msg.sound(o, "block.note_block.chime", 0.6f, 1.5f);
        }
    }
}
