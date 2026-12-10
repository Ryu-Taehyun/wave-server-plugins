package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ComplexEntityPart;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 엔드 러시: 관리자가 연 동안 드래곤 알을 가장 먼저 주운 플레이어가 우승
 * - /엔드러시 시작 : 공지 + 엔드 드래곤 다시 소환 시도 (이미 있으면 그대로)
 * - /엔드러시 종료 : 보상 없이 닫기
 * - 드래곤이 죽으면 피해를 준 참가자 모두: 돈 + 강화석 (config end-rush.*)
 * - 드래곤 알을 처음 주운 1명: 엔드 게이트웨이 + 닉네임 색상 변경권(Purple). 드래곤 처치와 알 둘 다 끝나면 종료
 * - 보상 아이템은 우편함으로
 */
public class EndRushModule extends Module {

    public static final String TAG = "<b><gradient:#1A4A55:#8FF0E0>[ 엔드 러시 ]</gradient></b> ";

    private boolean running, dragonDown;
    private UUID winner;
    private final Map<UUID, Double> damage = new HashMap<>();

    public EndRushModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("엔드러시", null, (s, l, a) -> command(s, a), "endrush");
    }

    public boolean running() {
        return running;
    }

    private void command(CommandSender s, String[] a) {
        String sub = a.length == 0 ? "" : a[0];
        boolean admin = s.hasPermission(ADMIN);
        if (admin && sub.equals("시작")) {
            Msg.send(s, start() ? "&a엔드 러시를 시작했습니다." : "&c이미 진행 중입니다.");
            return;
        }
        if (admin && sub.equals("종료")) {
            if (!running) Msg.send(s, "&c진행 중인 엔드 러시가 없습니다.");
            else {
                stop();
                Msg.broadcast(TAG + "&7엔드 러시가 종료되었습니다. &8(보상 없음)");
            }
            return;
        }
        Msg.send(s, TAG + (running ? "&a진행 중! &7엔더 드래곤을 쓰러뜨리고 드래곤 알을 가장 먼저 주우세요." : "&7지금은 진행 중이 아닙니다."));
        Msg.send(s, "   &71위 &8(드래곤 알을 처음 주운 사람) &7: " + Items.GATEWAY_NAME + " &7+ &5닉네임 색상 변경권 (Purple)");
        Msg.send(s, "   &7참가 : &e" + Msg.num(plugin.getConfig().getLong("end-rush.reward-money", 20_000)) + "원 &7+ &d강화석 " + plugin.getConfig().getInt("end-rush.reward-stones", 2) + "개 &8(드래곤에게 피해를 준 사람)");
        if (running && winner != null) Msg.send(s, "   &7우승 : &f" + nameOf(winner));
        if (admin) Msg.send(s, "&8관리자: /엔드러시 시작 · /엔드러시 종료");
    }

    public boolean start() {
        if (running) return false;
        running = true;
        dragonDown = false;
        winner = null;
        damage.clear();
        World end = Bukkit.getWorld(world("end"));
        try {   // 드래곤이 없으면 다시 소환 (엔드 수정 4개를 놓는 것과 같은 연출)
            if (end != null && end.getEnderDragonBattle() != null && end.getEnderDragonBattle().getEnderDragon() == null)
                end.getEnderDragonBattle().initiateRespawn();
        } catch (RuntimeException | LinkageError e) {
            kr.wave.core.util.Log.once("endrush:respawn", "엔더 드래곤을 다시 소환하지 못했습니다 (엔드 수정으로 직접 소환하세요): " + e);
        }
        Msg.broadcast(" ");
        Msg.broadcast(TAG + "&f엔드 러시가 시작되었습니다!");
        Msg.broadcast("   &f드래곤 알&7을 가장 먼저 주운 플레이어가 " + Items.GATEWAY_NAME + " &7를 얻습니다.");
        Msg.broadcast(" ");
        for (Player p : Bukkit.getOnlinePlayers()) {
            Msg.title(p, "<gradient:#1A4A55:#8FF0E0><b>END RUSH</b></gradient>", "&7엔더 드래곤을 쓰러뜨려라!", 10, 60, 20);
            Msg.sound(p, "entity.ender_dragon.growl", 0.6f, 1f);
        }
        return true;
    }

    public void stop() {
        running = false;
        damage.clear();
    }

    /** 드래곤에게 준 피해 기록 */
    public void hit(Player p, double dmg) {
        if (running && dmg > 0) damage.merge(p.getUniqueId(), dmg, Double::sum);
    }

    private List<Map.Entry<UUID, Double>> rank() {
        List<Map.Entry<UUID, Double>> l = new ArrayList<>(damage.entrySet());
        l.sort(Map.Entry.<UUID, Double>comparingByValue().reversed());
        return l;
    }

    private String nameOf(UUID id) {
        String n = Bukkit.getOfflinePlayer(id).getName();
        return n == null ? "?" : n;
    }

    /** 드래곤 처치: 피해를 준 모두에게 참가 보상 (피해 1~3위는 공지만). 알까지 주워졌으면 종료 */
    public void finish() {
        if (!running || dragonDown) return;
        dragonDown = true;
        List<Map.Entry<UUID, Double>> r = rank();
        long money = plugin.getConfig().getLong("end-rush.reward-money", 20_000);
        int stones = plugin.getConfig().getInt("end-rush.reward-stones", 2);
        MailModule mail = plugin.module(MailModule.class);
        Msg.broadcast(" ");
        Msg.broadcast(TAG + "&f엔더 드래곤이 쓰러졌습니다!");
        for (int i = 0; i < r.size(); i++) {
            UUID id = r.get(i).getKey();
            if (i < 3) Msg.broadcast("   &7피해 " + (i + 1) + "위 &f" + nameOf(id) + " &8(" + String.format("%.0f", r.get(i).getValue()) + ")");
            PlayerData d = plugin.store().get(id);
            d.money += money;
            d.moneyTotal += money;
            plugin.store().saveAuto(d);
            if (mail != null) mail.send(id, Items.enhanceStone().asQuantity(stones));
            Player p = Bukkit.getPlayer(id);
            if (p != null) Msg.send(p, TAG + "&7참가 보상 &e" + Msg.num(money) + "원 &7+ &d강화석 " + stones + "개 &8(강화석은 /우편함)");
        }
        if (winner != null) stop();
        else Msg.broadcast("   &7이제 &f드래곤 알&7을 가장 먼저 줍는 사람이 " + Items.GATEWAY_NAME + " &7의 주인이 됩니다!");
        Msg.broadcast(" ");
    }

    /** 진행 중 드래곤 알을 처음 주운 플레이어: 우승 보상. 이미 우승자가 있으면 false */
    public boolean egg(Player p) {
        if (!running || winner != null) return false;
        winner = p.getUniqueId();
        PlayerData d = plugin.store().get(winner);
        d.stats.merge("endrush_win", 1L, Long::sum);
        plugin.store().saveAuto(d);
        MailModule mail = plugin.module(MailModule.class);
        if (mail != null) {
            mail.send(winner, Items.endGateway());
            mail.send(winner, Items.nickPaper("purple", "End Rusher 이벤트 달성 보상입니다."));
        }
        Msg.send(p, TAG + "&6&l우승! &7" + Items.GATEWAY_NAME + " &7+ &5닉네임 색상 변경권 &8(/우편함)");
        Msg.broadcast(" ");
        Msg.broadcast(TAG + "&f" + p.getName() + " &7님이 드래곤 알을 가장 먼저 주웠습니다!");
        Msg.broadcast("   " + Items.GATEWAY_NAME + " &7는 &f" + p.getName() + " &7님에게 돌아갔습니다!");
        Msg.broadcast(" ");
        if (dragonDown) stop();
        return true;
    }

    /* ======================= 이벤트 ======================= */

    private static Player attacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!running) return;
        Entity t = e.getEntity() instanceof ComplexEntityPart part ? part.getParent() : e.getEntity();
        if (!(t instanceof EnderDragon)) return;
        Player p = attacker(e.getDamager());
        if (p != null) hit(p, e.getFinalDamage());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEggPickup(org.bukkit.event.entity.EntityPickupItemEvent e) {
        if (running && e.getEntity() instanceof Player p && e.getItem().getItemStack().getType() == org.bukkit.Material.DRAGON_EGG) egg(p);
    }

    @EventHandler
    public void onDragonDeath(EntityDeathEvent e) {
        if (running && e.getEntity() instanceof EnderDragon) finish();
    }
}
