package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Fx;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;

/** 러시안 룰렛 (/러시안룰렛): 번갈아 방아쇠를 당겨 1/6 확률로 죽고, 진 사람의 아이템은 이긴 사람 몫 (드롭 방지 아이템 제외) */
public class RouletteModule extends Module {

    private static final String TAG = "&4[러시안 룰렛] ";
    private static final int AUTO_PULL = 10, RETURN = 15;   // 초

    private record Request(UUID target) {
    }

    /** 신청자 -> 신청 */
    private final Map<UUID, Request> requests = new HashMap<>();
    /** 죽은 채로 나갔거나 아직 부활하지 않은 사람이 부활할 곳 */
    private final Map<UUID, Location> pending = new HashMap<>();
    /** 진행 중인 게임 (장소가 하나라 한 번에 한 판, 끝난 뒤 이동할 때까지 유지) */
    private Game game;
    /** 직접 이동시키는 중 (그 밖의 이동은 막음) */
    private boolean moving;
    /** 0 이면 발사 (테스트에서 바꿈) */
    public IntSupplier roll = () -> ThreadLocalRandom.current().nextInt(6);

    private static class Game {
        final Player[] players;
        /** 참가자 -> 이전 위치. 돌려보낸 사람은 지움 */
        final Map<UUID, Location> from = new HashMap<>();
        final List<Item> drops = new ArrayList<>();
        final Location center;
        int turn = -1, pulls;
        boolean ready;
        Player winner, loser;

        Game(Location center, Player... players) {
            this.center = center;
            this.players = players;
        }
    }

    public RouletteModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("러시안룰렛", null, this::command, "룰렛");
    }

    /** 진행 중이면 승패 없이 취소, 끝난 뒤라면 남은 아이템을 우편으로 보내고 마무리 */
    @Override
    public void disable() {
        if (game == null) return;
        if (game.winner == null) cancel("서버가 종료되어 게임을 취소했습니다. (아이템은 그대로입니다)");
        else settle(game);
    }

    public boolean inGame(Player p) {
        return game != null && game.from.containsKey(p.getUniqueId());
    }

    /** 지금 방아쇠를 당길 사람 (없으면 null) */
    public Player shooter() {
        return game != null && game.ready ? game.players[game.turn] : null;
    }

    /* ======================= 신청 ======================= */

    private void command(CommandSender s, String l, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        String sub = Cmd.arg(a, 0);
        if (sub == null) info(p);
        else if (sub.equals("수락")) accept(p, Cmd.online(Cmd.arg(a, 1)));
        else if (sub.equals("거절")) deny(p, Cmd.online(Cmd.arg(a, 1)));
        else request(p, Cmd.online(sub));
    }

    private void info(Player p) {
        Msg.send(p, " ");
        Msg.send(p, TAG + "&f/러시안룰렛 [플레이어]");
        Msg.send(p, "   &7번갈아 방아쇠를 당깁니다. 당길 때마다 &c6분의 1&7 확률로 죽습니다.");
        warn(p);
        Msg.send(p, "   &7끝나고 " + RETURN + "초 뒤 이전 위치로 돌아갑니다.");
        Msg.send(p, " ");
    }

    private void warn(Player p) {
        Msg.send(p, "   &c&l진 사람은 장비와 가방의 아이템을 잃습니다. &7(드롭 방지 무기 · 트로피는 지킴)");
    }

    /** 참가할 수 없는 이유 (없으면 null) */
    private String busy(Player p) {
        String n = p.getName() + "님은 ";
        if (inGame(p)) return n + "이미 게임 중입니다.";
        if (p.isDead()) return n + "지금 참가할 수 없습니다.";
        if (CoreModule.newbieProtected(data(p))) return n + "뉴비 보호 중이라 참가할 수 없습니다. (첫 접속 후 2시간)";   // 잃을 것 없이 따기만 하지 못하게
        DuelModule duel = plugin.module(DuelModule.class);
        if (duel != null && duel.inDuel(p)) return n + "대전 중입니다.";
        RaidModule raid = plugin.module(RaidModule.class);
        if (raid != null && raid.inRaid(p)) return n + "레이드 중입니다.";
        CombatTagModule ct = plugin.module(CombatTagModule.class);
        if (ct != null && ct.tagged(p)) return n + "전투 중입니다.";
        BossModule b = plugin.module(BossModule.class);
        if (b != null && b.restricted(p)) return n + "천공의 제단에 있습니다.";
        return null;
    }

    /** 지금 시작할 수 없는 이유 (없으면 null) */
    private String blocked(Player a, Player b) {
        if (global().warp("roulette") == null) return "게임 장소가 아직 정해지지 않았습니다. (관리자: /wave setwarp roulette)";
        String r = busy(a);
        if (r == null) r = busy(b);
        if (r == null && game != null) r = "지금 다른 사람들이 게임 중입니다. 잠시 후 다시 시도하세요.";
        return r;
    }

    private void request(Player p, Player t) {
        if (t == null || t == p) {
            Msg.send(p, TAG + (t == null ? "&c접속 중인 플레이어가 아닙니다." : "&c자기 자신에게는 신청할 수 없습니다."));
            return;
        }
        String err = requests.containsKey(p.getUniqueId()) ? "이미 신청을 보냈습니다." : blocked(p, t);
        if (err != null) {
            Msg.send(p, TAG + "&c" + err);
            return;
        }
        Request r = new Request(t.getUniqueId());
        UUID pid = p.getUniqueId();
        requests.put(pid, r);
        Msg.send(p, TAG + "&a" + t.getName() + "님에게 신청을 보냈습니다. &7(30초 후 만료)");
        warn(p);
        Msg.send(t, " ");
        Msg.send(t, TAG + "&f" + p.getName() + "님이 러시안 룰렛을 신청했습니다! &7(30초 후 만료)");
        Msg.send(t, "   &7번갈아 방아쇠를 당깁니다. 당길 때마다 &c6분의 1&7 확률로 죽습니다.");
        warn(t);
        t.sendMessage(Msg.c("   &a[수락]").clickEvent(ClickEvent.runCommand("/러시안룰렛 수락 " + p.getName()))
                .hoverEvent(HoverEvent.showText(Msg.c("&c지면 장비와 가방의 아이템을 잃습니다")))
                .append(Msg.c("     &c[거절]").clickEvent(ClickEvent.runCommand("/러시안룰렛 거절 " + p.getName()))
                        .hoverEvent(HoverEvent.showText(Msg.c("&7클릭하여 거절하기")))));
        Msg.send(t, " ");
        Msg.sound(t, "block.note_block.bell", 1f, 0.6f);
        later(600, () -> {
            if (requests.get(pid) != r) return;
            requests.remove(pid);
            if (p.isOnline()) Msg.send(p, TAG + "&c신청이 만료되었습니다.");
            if (t.isOnline()) Msg.send(t, TAG + "&c" + p.getName() + "님의 신청이 만료되었습니다.");
        });
    }

    private boolean noRequest(Player p, Player req) {
        Request r = req == null ? null : requests.get(req.getUniqueId());
        if (r != null && r.target.equals(p.getUniqueId())) return false;
        Msg.send(p, TAG + "&c받은 신청이 없습니다.");
        return true;
    }

    private void deny(Player p, Player req) {
        if (noRequest(p, req)) return;
        requests.remove(req.getUniqueId());
        Msg.send(req, TAG + "&c" + p.getName() + "님이 신청을 거절했습니다.");
        Msg.send(p, TAG + "&7신청을 거절했습니다.");
    }

    private void accept(Player p, Player req) {
        if (noRequest(p, req)) return;
        requests.remove(req.getUniqueId());
        String err = blocked(p, req);
        if (err != null) {
            Msg.send(p, TAG + "&c" + err);
            Msg.send(req, TAG + "&c" + err);
            return;
        }
        start(req, p);
    }

    /* ======================= 진행 ======================= */

    /** 자리: 지정한 바닥에서 북쪽 4칸이 탁자 가운데, 그 서쪽 · 동쪽 (tools/gen_roulette.py 와 같은 값) */
    private static Location seat(Location c, int i) {
        return new Location(c.getWorld(), c.getBlockX() + 0.5 + (i == 0 ? -2 : 2), c.getY(), c.getBlockZ() + 0.5 - 4, i == 0 ? -90 : 90, 0);
    }

    private boolean move(Player p, Location to) {
        boolean was = moving;
        moving = true;
        try {
            return p.teleport(to);
        } finally {
            moving = was;
        }
    }

    private void start(Player a, Player b) {
        Game g = game = new Game(global().warp("roulette"), a, b);
        for (Player p : g.players) {
            p.leaveVehicle();
            p.closeInventory();
            g.from.put(p.getUniqueId(), p.getLocation());
        }
        if (!move(a, seat(g.center, 0)) || !move(b, seat(g.center, 1))) {
            cancel("게임 장소로 이동하지 못해 취소했습니다.");
            return;
        }
        for (Player p : g.players) {
            p.setGliding(false);
            p.setFallDistance(0);
        }
        for (int i = 3; i >= 1; i--) {
            int sec = i;
            step(g, (3 - i) * 20L, () -> both(g, "&4&l" + sec, "&7지면 아이템을 잃습니다", "block.note_block.hat", 0.7f));
        }
        step(g, 60, () -> next(g, ThreadLocalRandom.current().nextInt(2)));   // 먼저 당기는 쪽이 조금 불리해서 무작위
    }

    /** 이 게임이 아직 승부 중일 때만 실행 */
    private void step(Game g, long ticks, Runnable r) {
        later(ticks, () -> {
            if (game == g && g.winner == null) r.run();
        });
    }

    private void both(Game g, String title, String sub, String sound, float pitch) {
        for (Player p : g.players) {
            if (!p.isOnline()) continue;
            Msg.title(p, title, sub, 0, 40, 5);
            Msg.sound(p, sound, 1f, pitch);
        }
    }

    private void next(Game g, int turn) {
        g.turn = turn;
        g.ready = true;
        int no = ++g.pulls;
        Player me = g.players[turn], other = g.players[1 - turn];
        Msg.title(me, "&c&l당신의 차례", "&f웅크리기(Shift)&7로 방아쇠를 당기세요", 0, AUTO_PULL * 20, 5);
        Msg.title(other, "&7" + me.getName() + "님의 차례", "&8숨죽여 지켜보세요...", 0, AUTO_PULL * 20, 5);
        Msg.sound(me, "block.note_block.bell", 1f, 0.6f);
        for (int i = 0; i <= AUTO_PULL; i++) {
            int left = AUTO_PULL - i;
            step(g, i * 20L, () -> {
                if (!g.ready || g.pulls != no) return;
                if (left == 0) pull(g);
                else for (Player p : g.players) Msg.actionBar(p, "&7" + left + "초 뒤 자동으로 당겨집니다 &8· &7" + no + "번째 방아쇠");
            });
        }
    }

    private void pull(Game g) {
        g.ready = false;
        Player me = g.players[g.turn];
        both(g, "&8. . .", "&7" + me.getName() + "님이 방아쇠를 당깁니다", "item.crossbow.loading_middle", 0.6f);
        step(g, 30, () -> {
            if (roll.getAsInt() == 0) {
                lose(g, me, false);
                return;
            }
            both(g, "&f찰칵", "&a" + me.getName() + "님 생존", "block.lever.click", 1.4f);
            step(g, 30, () -> next(g, 1 - g.turn));
        });
    }

    /* ======================= 끝 ======================= */

    /**
     * 죽기 전에 아이템을 직접 꺼내 떨어뜨린다. 사망 이벤트의 드롭에 맡기면 keepInventory 월드에서 떨어지지 않고, 이긴 사람 몫으로 추적할 수 없기 때문.
     * quit: 도중에 나간 사람은 죽이지 않고 이전 위치로만 보냄
     */
    private void lose(Game g, Player loser, boolean quit) {
        g.ready = false;
        g.loser = loser;
        g.winner = g.players[0] == loser ? g.players[1] : g.players[0];
        Location at = loser.getLocation();
        for (ItemStack it : takeAll(loser)) {
            Item drop = at.getWorld().dropItemNaturally(at, it);
            if (!drop.isValid()) {   // 다른 플러그인이 아이템 생성을 막은 월드: 사라지지 않게 우편으로
                drop.remove();
                plugin.module(MailModule.class).send(g.winner.getUniqueId(), it);
                continue;
            }
            g.drops.add(drop);
            try {
                drop.setOwner(g.winner.getUniqueId());
            } catch (RuntimeException ignored) {   // 목 서버에 없는 기능. 줍기는 onPickup 이 막음
            }
        }
        plugin.getLogger().info("[러시안 룰렛] 승 " + g.winner.getName() + " / 패 " + loser.getName() + (quit ? " (나감)" : "") + " / 아이템 " + g.drops.size() + "칸");
        Msg.soundAt(at, "entity.generic.explode", 1f, 1.6f);
        Fx.p(at.clone().add(0, 1.5, 0), Particle.LARGE_SMOKE, 20, 0.2, 0.05);
        if (quit) home(g, loser);
        else {
            Msg.title(loser, "&4&l탕!", "&c" + RETURN + "초 뒤 이전 위치로 돌아갑니다", 0, 60, 10);
            loser.setHealth(0);
        }
        Msg.broadcast(TAG + "&f" + g.winner.getName() + "&7님이 &f" + loser.getName() + "&7님을 이기고 아이템을 차지했습니다! &8(" + g.pulls + "번째 방아쇠)");
        Msg.title(g.winner, "&6&l승리!", quit ? "&7상대가 나갔습니다" : "&7떨어진 아이템을 주우세요", 0, 60, 10);
        Msg.sound(g.winner, "ui.toast.challenge_complete", 0.7f, 1f);
        Msg.send(g.winner, TAG + "&a승리! &7떨어진 아이템은 모두 당신 것입니다. 다 줍지 못해도 &e우편함&7으로 보내 드립니다.");
        for (int i = 0; i < RETURN; i++) {
            int left = RETURN - i;
            later(i * 20L, () -> {
                if (game == g) for (Player p : g.players) if (inGame(p) && p.isOnline()) Msg.actionBar(p, "&e" + left + "초 뒤 이전 위치로 돌아갑니다");
            });
        }
        later(RETURN * 20L, () -> {
            if (game == g) settle(g);
        });
    }

    /** 인벤토리 · 장비 · 커서 · 2x2 조합칸을 비우고 돌려줌. 드롭 방지 아이템은 남겨 둠 (죽으면 CoreModule 이 부활 때 돌려줌) */
    private static List<ItemStack> takeAll(Player p) {
        List<ItemStack> all = new ArrayList<>();
        all.add(p.getItemOnCursor());
        p.setItemOnCursor(null);
        if (p.getOpenInventory().getTopInventory() instanceof CraftingInventory c) {
            all.addAll(java.util.Arrays.asList(c.getMatrix()));
            c.setMatrix(new ItemStack[c.getMatrix().length]);
        }
        all.removeIf(It::isAir);
        List<ItemStack> keep = all.stream().filter(WeaponModule::isKeepOnDeath).toList();
        all.removeAll(keep);
        ItemStack[] inv = p.getInventory().getContents();   // 갑옷 · 왼손 포함
        for (int i = 0; i < inv.length; i++) {
            if (It.isAir(inv[i]) || WeaponModule.isKeepOnDeath(inv[i])) continue;
            all.add(inv[i]);
            p.getInventory().setItem(i, null);
        }
        It.give(p, keep);   // 들고 있던 드롭 방지 아이템은 가방으로
        return all;
    }

    /** 아직 바닥에 있는 아이템을 이긴 사람 우편으로 */
    private void collect(Game g) {
        int n = 0;
        for (Item it : g.drops) {
            if (!it.isValid()) continue;   // 이미 주웠거나 다른 더미와 합쳐짐
            plugin.module(MailModule.class).send(g.winner.getUniqueId(), it.getItemStack());
            it.remove();
            n++;
        }
        g.drops.clear();
        if (n > 0 && g.winner.isOnline()) Msg.send(g.winner, TAG + "&7줍지 못한 아이템 &e" + n + "칸&7을 우편함으로 보냈습니다. &8(/우편함)");
    }

    /** 이전 위치로 돌려보냄. 죽어 있거나 나가 있으면 부활할 때 */
    private void home(Game g, Player p) {
        Location to = g.from.remove(p.getUniqueId());
        if (to == null) return;
        if (p.isDead() || !p.isOnline()) {
            pending.put(p.getUniqueId(), to);
            if (p.isOnline()) try {
                p.spigot().respawn();
            } catch (RuntimeException ignored) {   // 목 서버에 없는 기능
            }
            return;
        }
        p.setFallDistance(0);
        boolean ok = false;
        try {
            ok = move(p, to);
        } catch (RuntimeException e) {   // 그 사이 월드가 내려간 경우
            plugin.getLogger().warning("[러시안 룰렛] " + p.getName() + " 이전 위치로 이동 실패: " + e);
        }
        if (!ok) tpWorld(p, "spawn");
    }

    private void settle(Game g) {
        collect(g);
        for (Player p : g.players) home(g, now(p));
        game = null;
    }

    /** 나갔다 다시 들어온 사람은 새 Player 객체 */
    private static Player now(Player p) {
        Player n = Bukkit.getPlayer(p.getUniqueId());
        return n == null ? p : n;
    }

    private void cancel(String why) {
        Game g = game;
        for (Player p : g.players) {
            home(g, p);
            if (p.isOnline()) Msg.send(p, TAG + "&c" + why);
        }
        game = null;
    }

    /** CoreModule 사망 처리: 사망 알림을 따로 내므로 건너뜀 */
    boolean isLoser(Player p) {
        return game != null && game.loser == p && inGame(p);
    }

    /** CoreModule 리스폰 처리: 룰렛이 위치를 정했으면 true */
    boolean respawn(Player p, PlayerRespawnEvent e) {
        Location to = pending.remove(p.getUniqueId());
        if (to == null && inGame(p)) to = game.center;   // 15초가 지나기 전: 경기장에서 부활했다가 함께 이동
        if (to == null || !to.isWorldLoaded()) return false;
        e.setRespawnLocation(to);
        return true;
    }

    /* ======================= 이벤트 ======================= */

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        requests.remove(p.getUniqueId());
        if (!inGame(p)) return;
        Game g = game;
        if (g.winner == null) lose(g, p, true);
        else if (!p.isDead()) {   // 죽은 채 나가면 부활할 때 돌려보냄
            if (p == g.winner) collect(g);
            home(g, p);
        }
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (e.isSneaking() && e.getPlayer() == shooter()) pull(game);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!inGame(e.getPlayer()) || game.winner != null) return;
        Location f = e.getFrom(), t = e.getTo();
        if (f.getX() == t.getX() && f.getY() == t.getY() && f.getZ() == t.getZ()) return;
        Location stay = f.clone();
        stay.setYaw(t.getYaw());
        stay.setPitch(t.getPitch());
        e.setTo(stay);
    }

    /** 이긴 사람만 주울 수 있음 (부활한 진 사람 · 구경꾼 · 몹 제외) */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (game != null && game.drops.contains(e.getItem()) && !e.getEntity().equals(game.winner)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        Player by = e instanceof EntityDamageByEntityEvent ee ? CoreModule.playerAttacker(ee) : null;
        if (e.getEntity() instanceof Player p && inGame(p) || by != null && inGame(by)) e.setCancelled(true);
    }

    private void lock(Player p, Cancellable e) {
        if (inGame(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        if (!inGame(e.getPlayer())) return;
        e.setCancelled(true);
        Msg.send(e.getPlayer(), TAG + "&c게임 중에는 명령어를 사용할 수 없습니다.");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTeleport(PlayerTeleportEvent e) {
        // 제자리 이동은 허용: onMove 의 자리 고정을 서버가 순간이동으로 적용함
        if (moving || e.getFrom().getWorld() == e.getTo().getWorld() && e.getFrom().distanceSquared(e.getTo()) < 1) return;
        lock(e.getPlayer(), e);
    }

    /** 가방 · 메뉴 · 상자로 아이템을 빼돌리지 못하게 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p) lock(p, e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent e) {
        lock(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        lock(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        lock(e.getPlayer(), e);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBreak(BlockBreakEvent e) {
        lock(e.getPlayer(), e);
    }
}
