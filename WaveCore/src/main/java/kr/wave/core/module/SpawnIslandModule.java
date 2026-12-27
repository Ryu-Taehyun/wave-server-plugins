package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 스폰 섬 (maps/wave_spawn.schem): 포탈 · 표지판 · 랭킹보드.
 * 스폰 지점 근처에서 랭킹 단상의 '/순위' 표지판을 찾아 그 자리를 기준으로 삼음 (gen_spawn_map.py 와 같은 배치).
 */
public class SpawnIslandModule extends Module {

    /** 표지판으로 실행할 수 있는 명령어. 누가 세운 표지판이든 이 밖의 명령어는 실행하지 않음 */
    private static final Set<String> COMMANDS = Set.of("랜덤스폰", "천공의제단", "보호구역", "상점", "yurocash", "일일상점", "장터", "상자",
            "pass", "순위", "메뉴", "튜토리얼", "핫타임", "업적", "출석");
    private static final Material[][] ARMOR = {
            {Material.GOLDEN_CHESTPLATE, Material.GOLDEN_LEGGINGS, Material.GOLDEN_BOOTS},
            {Material.IRON_CHESTPLATE, Material.IRON_LEGGINGS, Material.IRON_BOOTS},
            {Material.COPPER_CHESTPLATE, Material.COPPER_LEGGINGS, Material.COPPER_BOOTS}};
    private static final String[] RANK_COLOR = {"&e", "&f", "&6"};

    private Location anchor;   // 랭킹 단상 뒤 벽의 '/순위' 표지판
    private boolean warned;
    private int tick;
    private final List<TextDisplay> boards = new ArrayList<>(), names = new ArrayList<>();
    private final List<ArmorStand> statues = new ArrayList<>();
    /** 포탈 앞에 서 있는 칸, 그 칸에서 이미 실행했는지 */
    private final Map<UUID, Map.Entry<Block, Boolean>> standing = new HashMap<>();

    public SpawnIslandModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::portals, 10, 10);
    }

    @Override
    public void disable() {
        removeBoard();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        standing.remove(e.getPlayer().getUniqueId());
    }

    /* ======================= 표지판 ======================= */

    /** 표지판에 적힌 실행 가능한 명령어 (앞의 / 제외) */
    private static List<String> commands(Block b) {
        if (!Tag.ALL_SIGNS.isTagged(b.getType()) || !(b.getState() instanceof Sign s)) return List.of();
        List<String> out = new ArrayList<>();
        for (var line : s.getSide(Side.FRONT).lines()) {
            String t = Msg.plain(line).trim();
            if (t.startsWith("/") && COMMANDS.contains(t.substring(1))) out.add(t.substring(1));
            else if (t.matches("[123]위")) out.add("순위");
        }
        return out;
    }

    /** 명령어가 둘이면 웅크리고 우클릭할 때 두 번째 */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSign(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null || e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || !inWorld(e.getPlayer(), "spawn")) return;
        List<String> cmds = commands(b);
        if (cmds.isEmpty()) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        boolean second = cmds.size() > 1 && p.isSneaking();
        if (cmds.size() > 1 && !second) Msg.actionBar(p, "&7웅크리고 우클릭: &f/" + cmds.get(1));
        plugin.module(MenuModule.class).run(p, cmds.get(second ? 1 : 0));
    }

    /* ======================= 포탈 ======================= */

    /** 문 앞 두 칸 안에 0.5초 멈춰 서면 앞 표지판의 명령어 실행. 같은 칸에서는 한 번만 (움직여 취소되면 멈춘 칸에서 다시) */
    private void portals() {
        if (anchor == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Block at = p.getLocation().getBlock();
            Block sign = p.isDead() || p.getGameMode() == GameMode.SPECTATOR ? null : portalSign(at);
            if (sign == null) {
                standing.remove(p.getUniqueId());
                continue;
            }
            Map.Entry<Block, Boolean> before = standing.get(p.getUniqueId());
            boolean same = before != null && before.getKey().equals(at);
            standing.put(p.getUniqueId(), Map.entry(at, same));
            if (!same || before.getValue()) continue;
            List<String> cmds = commands(sign);
            if (!cmds.isEmpty()) plugin.module(MenuModule.class).run(p, cmds.get(0));
        }
    }

    private Block portalSign(Block at) {
        if (!at.getWorld().equals(anchor.getWorld())) return null;
        int dx = at.getX() - anchor.getBlockX(), dy = at.getY() - anchor.getBlockY(), dz = at.getZ() - anchor.getBlockZ();
        if (dz < -76 || dz > -75 || dy < -4 || dy > 2) return null;
        for (int px : new int[]{-15, 0, 15}) if (Math.abs(dx - px) <= 2) return anchor.clone().add(px, -3, -74).getBlock();
        return null;
    }

    /* ======================= 랭킹보드 ======================= */

    @Override
    public void secondTick() {
        Location spawn = spawnPoint();
        if (spawn == null || spawn.getWorld() == null || spawn.getWorld().getPlayers().isEmpty()) return;
        Location at = new Location(spawn.getWorld(), spawn.getBlockX(), spawn.getBlockY() + 3, spawn.getBlockZ() + 29);
        // 스폰을 다시 지정했으면(섬을 옮긴 경우) 처음부터
        if (anchor != null && (!anchor.getWorld().equals(at.getWorld()) || anchor.distanceSquared(at) > 12)) {
            removeBoard();
            anchor = null;
            warned = false;
        }
        World w = at.getWorld();
        for (int x : new int[]{-8, 8}) for (int z : new int[]{-5, 3}) if (!w.isChunkLoaded(at.getBlockX() + x >> 4, at.getBlockZ() + z >> 4)) return;
        tick++;
        if (anchor == null || tick % 10 == 0) {
            anchor = find(at);
            if (anchor == null) {
                removeBoard();
                if (!warned) plugin.getLogger().info("[스폰 섬] 랭킹 단상의 '/순위' 표지판을 찾지 못해 포탈 · 랭킹보드를 켜지 않았습니다. (스폰 맵을 쓴다면 섬의 스폰 지점에서 /wave setwarp spawn)");
                warned = true;
                return;
            }
        }
        List<Entity> all = new ArrayList<>(boards);
        all.addAll(names);
        all.addAll(statues);
        boolean missing = all.isEmpty() || !all.stream().allMatch(Entity::isValid);   // 청크가 내려갔거나 다른 플러그인이 지운 경우
        if (missing) {
            removeBoard();
            spawnBoard();
        }
        if (missing || tick % 10 == 0) update();
    }

    /** 스폰 지점을 몇 칸 빗나가게 지정해도 되도록 둘레 2칸까지 찾음 */
    private static Location find(Location at) {
        for (int x = -2; x <= 2; x++) for (int y = -2; y <= 2; y++) for (int z = -2; z <= 2; z++) {
            Block b = at.clone().add(x, y, z).getBlock();
            if (Tag.WALL_SIGNS.isTagged(b.getType()) && commands(b).contains("순위")) return b.getLocation();
        }
        return null;
    }

    private void removeBoard() {
        for (List<? extends Entity> l : List.of(boards, names, statues)) {
            l.forEach(Entity::remove);
            l.clear();
        }
    }

    /** 저장하지 않는 엔티티라 서버가 갑자기 꺼져도 겹쳐 쌓이지 않음 */
    private void spawnBoard() {
        for (int i = 0; i < 3; i++) {   // 벽 위: 북쪽에서 볼 때 왼쪽부터 돈 · 처치 · 결투
            boards.add(text(5.2 - 5.2 * i, 4.3, 1.5, Display.Billboard.FIXED));
        }
        for (int i = 0; i < 3; i++) {   // 1 · 2 · 3위 받침대
            double x = new int[]{0, -4, 4}[i];
            statues.add(anchor.getWorld().spawn(pos(x, -i, -1.5), ArmorStand.class, a -> {
                a.setPersistent(false);
                a.setMarker(true);   // 누르거나 부술 수 없음
                a.setGravity(false);
                a.setInvulnerable(true);
                a.setBasePlate(false);
                a.setArms(true);
            }));
            names.add(text(x, 2.1 - i, -1.5, Display.Billboard.VERTICAL));
        }
    }

    private Location pos(double x, double y, double z) {
        Location l = anchor.clone().add(0.5 + x, y, z);
        l.setYaw(180);   // 북쪽(광장)을 바라봄
        return l;
    }

    private TextDisplay text(double x, double y, double z, Display.Billboard billboard) {
        return anchor.getWorld().spawn(pos(x, y, z), TextDisplay.class, t -> {
            t.setPersistent(false);
            try {   // shortcut: 목 서버에서 없는 기능은 건너뜀
                t.setBillboard(billboard);
                t.setLineWidth(400);
            } catch (RuntimeException ignored) {
            }
        });
    }

    /** 10초마다: TOP 10 글자판 + 받침대 분야 바꾸기 */
    private void update() {
        RankingModule rank = plugin.module(RankingModule.class);
        RankingModule.Cat[] cats = RankingModule.Cat.values();
        for (int i = 0; i < 3; i++) {
            RankingModule.Cat c = cats[i];
            StringBuilder b = new StringBuilder("<b>" + c.grad(c.emoji + " " + c.titleName) + "</b>&r%nl%&7" + c.label + " TOP 10");
            List<RankingModule.Entry> top = rank.top(c);
            for (int r = 0; r < 10; r++) {
                b.append("%nl%").append(r < 3 ? RANK_COLOR[r] : "&7").append(r + 1).append(". ");
                if (r < top.size()) b.append("&f").append(Msg.esc(top.get(r).name())).append(" &7").append(top.get(r).shown(c));
                else b.append("&8-");
            }
            boards.get(i).text(Msg.c(b.toString()));
        }
        RankingModule.Cat c = cats[tick / 10 % cats.length];
        List<RankingModule.Entry> top = rank.top(c);
        for (int i = 0; i < 3; i++) {
            RankingModule.Entry e = i < top.size() ? top.get(i) : null;
            ArmorStand a = statues.get(i);
            a.setInvisible(e == null);
            var eq = a.getEquipment();
            eq.setHelmet(e == null ? null : It.of(Material.PLAYER_HEAD).skull(Bukkit.getOfflinePlayer(e.id())).build());
            eq.setChestplate(e == null ? null : new ItemStack(ARMOR[i][0]));
            eq.setLeggings(e == null ? null : new ItemStack(ARMOR[i][1]));
            eq.setBoots(e == null ? null : new ItemStack(ARMOR[i][2]));
            names.get(i).text(Msg.c("<b>" + c.grad(c.titleName + " " + (i + 1) + "위") + "</b>&r%nl%"
                    + (e == null ? "&8비어 있음" : "&f" + Msg.esc(e.name()) + "%nl%&7" + e.shown(c))));
        }
    }
}
