package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.data.GlobalData;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 집전 월드 집 구매 · 철문.
 * 문 위 표지판 첫 줄("개인집 A-1" / "T1 팀집")로 집을 알아봄 (좌표 설정 없음, 스케매틱 그대로)
 * - 빈 집 표지판 우클릭 → 구매: 개인집 30,000 유료 캐시 / 300,000 캐시 (한 사람 한 채),
 *   팀집 40,000 유료 캐시 / 400,000 캐시 (팀 마스터, 팀원 5명 이상, 팀마다 한 채, 팀 소유)
 * - 철문(2칸, 같이 열림): 주인(개인집 최대 2명) · 팀원만 열고 닫음 (안팎 모두)
 * - 집 안 상자 · 통: 주인(팀집은 팀원)만 열 수 있음 (WorldGuard 구역 house_a1 · team_1_house 로 판단)
 * - 시즌 초기화: 집 상자 아이템을 셜커 상자로 묶어 주인 우편함으로 보내고, 모든 집을 빈 집으로
 * - 미지의 구역(unknown 워프 월드): 들어오면 안에 있는 사람에게 입장 알림 · 처음이면 안내 창 한 번 · 겉날개 금지
 * - /집 · /집 안내 · /집 공동주인 <닉네임> · /집 공동주인해제 · 관리자 /집 회수 <A-1|T1>
 */
public class HouseModule extends Module {

    private static final Pattern PERSONAL = Pattern.compile("^개인집 ([A-Z]-\\d+)$");
    private static final Pattern TEAM = Pattern.compile("^(T\\d+) 팀집$");
    private static final Pattern HOUSE_REGION = Pattern.compile("^house_([a-z])(\\d+)$"), TEAM_REGION = Pattern.compile("^team_(\\d+)_house$");
    static final long PERSONAL_PAID = 30_000, PERSONAL_CASH = 300_000, TEAM_PAID = 40_000, TEAM_CASH = 400_000;
    static final int TEAM_MIN = 5, MAX_OWNERS = 2;
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    /** 집 → 지금까지 본 표지판 위치 (청크를 불러올 때 채움). 주인이 바뀌면 전부 다시 씀 */
    private final Map<String, Set<Location>> signs = new HashMap<>();

    public HouseModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("집", null, this::command, "house");
        for (World w : Bukkit.getWorlds()) for (Chunk c : w.getLoadedChunks()) scan(c);
        Bukkit.getScheduler().runTaskTimer(plugin, this::reclaimInactive, 20L * 60 * 5, 20L * 60 * 60);   // 켜고 5분 뒤, 그 뒤 1시간마다
    }

    /* ---------------- 집 이름 · 주인 ---------------- */

    static String idOf(String firstLine) {
        Matcher m = PERSONAL.matcher(firstLine.trim());
        if (m.matches()) return m.group(1);
        m = TEAM.matcher(firstLine.trim());
        return m.matches() ? m.group(1) : null;
    }

    private static String idOf(Sign s) {
        return idOf(Msg.plain(s.getSide(Side.FRONT).line(0)));
    }

    /* ---------------- 미지의 구역 (= /wave setwarp unknown 이 있는 월드) ---------------- */

    boolean inZone(Player p) {
        Location w = global().warp("unknown");
        return w != null && p.getWorld().equals(w.getWorld());
    }

    /** 겉날개: 미지의 구역에서만 금지 (관리자 제외) */
    @EventHandler(ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (!e.isGliding() || !(e.getEntity() instanceof Player p) || p.hasPermission(ADMIN) || !inZone(p)) return;
        e.setCancelled(true);
        Msg.actionBar(p, "&c미지의 구역에서는 겉날개를 사용할 수 없습니다.");
    }

    /** 처음 들어올 때 한 번만 집전 안내 창 */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        if (!inZone(p)) return;
        if (p.isGliding() && !p.hasPermission(ADMIN)) p.setGliding(false);
        PlayerData d = data(p);
        if (!p.hasPermission(ADMIN)) {               // 관리자는 몰래 들어감
            String who = plugin.module(CoreModule.class).titledName(p, d) + " &7님이 입장했습니다.";
            for (Player o : Bukkit.getOnlinePlayers()) {
                if (o == p || !o.getWorld().equals(p.getWorld())) continue;
                Msg.send(o, "&5[미지의 구역] " + who);
                Msg.sound(o, "block.respawn_anchor.charge", 0.6f, 1.4f);
            }
        }
        if (d.unknownGuideSeen) return;
        d.unknownGuideSeen = true;
        later(10, () -> { if (p.isOnline() && inZone(p)) guide(p); });
    }

    public void guide(Player p) {
        Gui g = new Gui(5, "&8미지의 구역 안내");
        g.set(4, It.of(Material.CRYING_OBSIDIAN).name("&5&l미지의 구역").lore("&7집을 사고 지키며 싸우는 &cPVP &7구역입니다.",
                "&7가운데 &a안전 스폰&7(상점 · 수리 · 창고)만 PVP 가 없습니다.").build());
        g.set(20, It.of(Material.OAK_SIGN).name("&e&l개인집").lore("&7빈 집 문 위 &f표지판&7을 우클릭해 삽니다.", "",
                "&7가격 : &e" + Msg.num(PERSONAL_PAID) + " 유료 캐시 &7또는 &f" + Msg.num(PERSONAL_CASH) + " 캐시",
                "&7한 사람 한 채 · 공동 주인 최대 &f" + MAX_OWNERS + "명", "&7큰 상자 3개 + 안쪽 &f쪽방").build());
        g.set(22, It.of(Material.WHITE_BANNER).name("&b&l팀집").lore("&7팀 마스터가 문 위 &f표지판&7을 우클릭해 삽니다.", "",
                "&7가격 : &e" + Msg.num(TEAM_PAID) + " 유료 캐시 &7또는 &f" + Msg.num(TEAM_CASH) + " 캐시",
                "&7팀원 &f" + TEAM_MIN + "명 &7이상 · 팀마다 한 채", "&7팀원 모두 철문을 열 수 있습니다.").build());
        g.set(24, It.of(Material.IRON_DOOR).name("&f&l철문 · 상자").lore("&7안팎 모두 &f주인 · 팀원&7만 열고 닫습니다.", "&72칸 문은 두 짝이 같이 열립니다.", "",
                "&7집 안 상자도 &f주인 · 팀원&7만 열 수 있습니다.", "&7시즌이 끝나면 상자 아이템은 &e우편함&7으로 오고,", "&7집은 다시 빈 집이 됩니다.",
                plugin.getConfig().getInt("house.inactive-days", 15) > 0 ? "&c" + plugin.getConfig().getInt("house.inactive-days", 15) + "일&7 넘게 접속하지 않아도 같습니다." : "").build());
        g.set(30, It.of(Material.ELYTRA).name("&c&l금지").lore("&7미지의 구역에서는 &c겉날개&7를 쓸 수 없습니다.").build());
        g.set(32, It.of(Material.BOOK).name("&a&l명령어").lore("&e/집 &7- 내 집 확인", "&e/집 공동주인 <닉네임> &7- 공동 주인 추가",
                "&e/집 공동주인해제 &7- 공동 주인 빼기", "&e/집 안내 &7- 이 창 다시 보기").build());
        g.nav(p, null).fill().open(p);
        Msg.sound(p, "block.enchantment_table.use", 0.8f, 1f);
    }

    /* ---------------- 집 상자 (주인만) · 시즌 초기화 ---------------- */

    /** WorldGuard 구역 이름 → 집 (house_a1 → A-1, team_1_house → T1). 집 구역이 아니면 null */
    static String houseOfRegion(String rid) {
        Matcher m = HOUSE_REGION.matcher(rid);
        if (m.matches()) return m.group(1).toUpperCase() + "-" + m.group(2);
        m = TEAM_REGION.matcher(rid);
        return m.matches() ? "T" + m.group(1) : null;
    }

    private String houseAt(Location l) {
        for (String rid : plugin.hooks().regionIds(l)) {
            String id = houseOfRegion(rid);
            if (id != null) return id;
        }
        return null;
    }

    /** 집 안 상자 · 통 등: 주인(팀집은 팀원)만 열 수 있음 */
    @EventHandler(priority = EventPriority.HIGH)
    public void onContainer(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || b == null || !(b.getState(false) instanceof Container)) return;
        Player p = e.getPlayer();
        if (p.hasPermission(ADMIN)) return;
        String id = houseAt(b.getLocation());
        if (id == null || isOwner(p, id)) return;
        e.setCancelled(true);
        Msg.actionBar(p, "&c" + label(id) + " 상자는 집 주인만 열 수 있습니다.");
        Msg.sound(p, "block.chest.locked", 0.8f, 1f);
    }

    /** 시즌 초기화: 상자 아이템을 주인 우편함으로 보낸 뒤 모든 집을 빈 집으로. {옮긴 아이템 수, 비운 집 수} */
    public int[] resetHouses() {
        int moved = emptyChests(id -> true, "시즌 초기화로");   // 주인을 지우기 전에 (받을 사람이 필요)
        List<String> ids = new ArrayList<>(global().houses.keySet());
        global().houses.clear();
        plugin.store().saveGlobal();
        for (String id : ids) render(id);   // 불러오지 않은 표지판은 청크를 불러올 때 다시 씀
        return new int[]{moved, ids.size()};
    }

    /** 주인(팀집은 팀원 모두)이 house.inactive-days 일 넘게 접속하지 않은 집을 회수. 상자 아이템은 우편함으로. 회수한 집 수 */
    public int reclaimInactive() {
        int days = plugin.getConfig().getInt("house.inactive-days", 15);
        if (days <= 0) return 0;
        long cut = System.currentTimeMillis() - days * 86_400_000L;
        List<String> gone = new ArrayList<>();
        for (String id : new ArrayList<>(global().houses.keySet())) {
            GlobalData.Team t = isTeam(id) ? ownerTeam(id) : null;
            Collection<UUID> who = isTeam(id) ? (t == null ? List.of() : t.members.keySet()) : owners(id);
            if (!who.isEmpty() && who.stream().allMatch(u -> inactive(u, cut))) gone.add(id);
        }
        if (gone.isEmpty()) return 0;
        int moved = emptyChests(gone::contains, days + "일 넘게 접속하지 않아");
        for (String id : gone) global().houses.remove(id);
        plugin.store().saveGlobal();
        for (String id : gone) render(id);
        plugin.getLogger().info("[집] " + days + "일 미접속 집 " + gone.size() + "채 회수 " + gone + " (상자 아이템 " + moved + "개 우편 발송)");
        return gone.size();
    }

    private boolean inactive(UUID u, long cut) {
        if (Bukkit.getPlayer(u) != null) return false;
        long seen = plugin.store().get(u).lastSeen;
        return seen > 0 && seen < cut;   // 0 = 기록 없음 → 회수하지 않음
    }

    /** 고른 집 안 보관함을 셜커 상자로 묶어 주인(팀집은 팀 마스터) 우편함으로 보내고 비움. 옮긴 아이템 수 */
    int emptyChests(Predicate<String> which, String why) {
        int moved = 0;
        for (World w : Bukkit.getWorlds()) {
            for (var en : plugin.hooks().regionBounds(w, r -> houseOfRegion(r) != null && which.test(houseOfRegion(r))).entrySet()) {
                String id = houseOfRegion(en.getKey());
                int[] r = en.getValue();
                List<ItemStack> items = new ArrayList<>();
                for (int x = r[0]; x <= r[3]; x++) for (int y = r[1]; y <= r[4]; y++) for (int z = r[2]; z <= r[5]; z++) {
                    if (!(w.getBlockAt(x, y, z).getState(false) instanceof Container c)) continue;
                    var inv = c instanceof org.bukkit.block.Chest ch ? ch.getBlockInventory() : c.getInventory();   // 큰 상자는 칸마다 한 번씩
                    for (ItemStack it : inv.getContents()) if (it != null && !it.getType().isAir()) items.add(it.clone());
                    inv.clear();
                }
                if (items.isEmpty()) continue;
                UUID to = mailTo(id);
                if (to == null) {
                    plugin.getLogger().warning("[집] 주인 없는 " + label(id) + " 상자의 아이템 " + items.size() + "개를 비웠습니다.");
                    continue;
                }
                List<ItemStack> boxes = pack(items, label(id), why);
                for (ItemStack box : boxes) plugin.module(MailModule.class).send(to, box);
                moved += items.size();
            }
        }
        return moved;
    }

    /** 우편 받을 사람: 개인집은 처음 산 사람, 팀집은 팀 마스터(없으면 첫 팀원) */
    private UUID mailTo(String id) {
        if (!isTeam(id)) return owners(id).isEmpty() ? null : owners(id).get(0);
        GlobalData.Team t = ownerTeam(id);
        if (t == null) return null;
        UUID first = null;
        for (var en : t.members.entrySet()) {
            if ("마스터".equals(en.getValue())) return en.getKey();
            if (first == null) first = en.getKey();
        }
        return first;
    }

    /** 아이템을 셜커 상자(27칸)에 나눠 담음 */
    static List<ItemStack> pack(List<ItemStack> items, String label, String why) {
        List<ItemStack> out = new ArrayList<>();
        int total = (items.size() + 26) / 27;
        for (int i = 0; i < items.size(); i += 27) {
            ItemStack box = new ItemStack(Material.SHULKER_BOX);
            var meta = (org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta();
            var sb = (org.bukkit.block.ShulkerBox) meta.getBlockState();
            sb.getInventory().setContents(items.subList(i, Math.min(items.size(), i + 27)).toArray(new ItemStack[0]));
            meta.setBlockState(sb);
            meta.displayName(Msg.item("&e" + label + " 보관함" + (total > 1 ? " &7(" + (i / 27 + 1) + "/" + total + ")" : "")));
            meta.lore(Msg.lore("&7" + why + " 집 상자에 있던 아이템을 묶었습니다.", "&7설치해서 열면 꺼낼 수 있습니다."));
            box.setItemMeta(meta);
            out.add(box);
        }
        return out;
    }

    static boolean isTeam(String id) {
        return id.startsWith("T");
    }

    private static String label(String id) {
        return isTeam(id) ? id + " 팀집" : "개인집 " + id;
    }

    /** 팀집 주인 팀 (없어진 팀이면 집을 비움) */
    private GlobalData.Team ownerTeam(String id) {
        String v = global().houses.get(id);
        if (v == null || !v.startsWith("team:")) return null;
        GlobalData.Team t = global().teams.get(v.substring(5));
        if (t == null) {
            global().houses.remove(id);
            plugin.store().saveGlobal();
        }
        return t;
    }

    /** 개인집 주인들 (첫 번째 = 산 사람) */
    private List<UUID> owners(String id) {
        List<UUID> out = new ArrayList<>();
        String v = global().houses.get(id);
        if (v == null || v.startsWith("team:")) return out;
        for (String u : v.split(",")) {
            try {
                out.add(UUID.fromString(u));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return out;
    }

    private boolean owned(String id) {
        return isTeam(id) ? ownerTeam(id) != null : !owners(id).isEmpty();
    }

    private boolean isOwner(Player p, String id) {
        if (!isTeam(id)) return owners(id).contains(p.getUniqueId());
        GlobalData.Team t = ownerTeam(id);
        return t != null && t.members.containsKey(p.getUniqueId());
    }

    /** 이 사람이 주인(공동 주인 포함)인 개인집, 없으면 null */
    private String personalOf(UUID u) {
        for (String id : global().houses.keySet()) if (!isTeam(id) && owners(id).contains(u)) return id;
        return null;
    }

    private String teamHouseOf(GlobalData.Team t) {
        for (Map.Entry<String, String> e : global().houses.entrySet()) if (e.getValue().equals("team:" + t.id)) return e.getKey();
        return null;
    }

    private static String name(UUID u) {
        String n = Bukkit.getOfflinePlayer(u).getName();
        return n == null ? "?" : n;
    }

    private void setOwners(String id, List<UUID> list) {
        if (list.isEmpty()) global().houses.remove(id);
        else global().houses.put(id, String.join(",", list.stream().map(UUID::toString).toList()));
        plugin.store().saveGlobal();
        render(id);
    }

    /* ---------------- 표지판 ---------------- */

    String[] lines(String id) {
        String head = "&0&l" + label(id);
        if (isTeam(id)) {
            GlobalData.Team t = ownerTeam(id);
            if (t != null) return new String[]{head, "&8팀 소유", "&1" + t.display, ""};
            return new String[]{head, "&2구매 가능 (" + TEAM_MIN + "인+)", "&6" + Msg.num(TEAM_PAID) + " 유료캐시", "&8또는 " + Msg.num(TEAM_CASH) + " 캐시"};
        }
        List<UUID> o = owners(id);
        if (!o.isEmpty()) return new String[]{head, "&8주인", "&1" + name(o.get(0)), o.size() > 1 ? "&1" + name(o.get(1)) : ""};
        return new String[]{head, "&2구매 가능", "&6" + Msg.num(PERSONAL_PAID) + " 유료캐시", "&8또는 " + Msg.num(PERSONAL_CASH) + " 캐시"};
    }

    private void write(Sign s, String id) {
        String[] l = lines(id);
        SignSide f = s.getSide(Side.FRONT);
        for (int i = 0; i < 4; i++) f.line(i, Msg.c(l[i]));
        s.setWaxed(true);   // 손으로 고치지 못하게
        s.update(false, false);
    }

    private void render(String id) {
        for (Location l : signs.getOrDefault(id, Set.of())) {
            if (!l.isChunkLoaded()) continue;   // 다음에 청크를 불러올 때 다시 씀
            if (l.getBlock().getState() instanceof Sign s && id.equals(idOf(s))) write(s, id);
        }
    }

    private void remember(Sign s, String id) {
        signs.computeIfAbsent(id, k -> new HashSet<>()).add(s.getLocation());
    }

    private void scan(Chunk c) {
        for (BlockState st : c.getTileEntities(b -> Tag.ALL_SIGNS.isTagged(b.getType()), false)) {
            if (!(st instanceof Sign s)) continue;
            String id = idOf(s);
            if (id == null) continue;
            remember(s, id);
            Location l = s.getLocation();
            later(1, () -> {   // 청크를 불러오는 도중에는 블록을 바꾸지 않음
                if (l.isChunkLoaded() && l.getBlock().getState() instanceof Sign now && id.equals(idOf(now))) write(now, id);
            });
        }
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent e) {
        scan(e.getChunk());
    }

    /* ---------------- 우클릭: 표지판 · 철문 ---------------- */

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        if (b == null) return;
        Player p = e.getPlayer();
        if (Tag.ALL_SIGNS.isTagged(b.getType()) && b.getState() instanceof Sign s) {
            String id = idOf(s);
            if (id == null) return;
            e.setCancelled(true);
            remember(s, id);
            write(s, id);
            clickSign(p, id);
            return;
        }
        if (b.getType() != Material.IRON_DOOR || !(b.getBlockData() instanceof Door d)) return;
        Block lower = d.getHalf() == Bisected.Half.TOP ? b.getRelative(BlockFace.DOWN) : b;
        // 2칸 문: 표지판은 한쪽 위에만 있어서 옆의 같은 방향 철문 위까지 찾음
        List<Block> leaves = new ArrayList<>(List.of(lower));
        for (BlockFace f : SIDES) {
            Block n = lower.getRelative(f);
            if (n.getBlockData() instanceof Door nd && n.getType() == Material.IRON_DOOR && nd.getHalf() == Bisected.Half.BOTTOM && nd.getFacing() == d.getFacing()) leaves.add(n);
        }
        for (Block leaf : leaves) {
            Block above = leaf.getRelative(BlockFace.UP, 2);
            for (BlockFace f : SIDES) {
                Block n = above.getRelative(f);
                if (!Tag.WALL_SIGNS.isTagged(n.getType()) || !(n.getBlockData() instanceof WallSign ws) || ws.getFacing() != f) continue;
                if (!(n.getState() instanceof Sign s)) continue;
                String id = idOf(s);
                if (id == null) continue;
                e.setCancelled(true);
                if (!isOwner(p, id) && !p.hasPermission(ADMIN)) {   // 안쪽에서도 주인 · 팀원만
                    Msg.actionBar(p, "&c" + label(id) + " &7문은 " + (isTeam(id) ? "팀원" : "주인") + "만 열 수 있습니다.");
                    Gui.denySound(p);
                    return;
                }
                // 2칸 문: 경첩이 반대인 옆 짝까지 같이 (옆집 문이 붙어 있어도 경첩이 같으면 안 열림)
                Door ld = (Door) lower.getBlockData();
                List<Block> pair = new ArrayList<>(List.of(lower));
                for (Block o : leaves) if (o != lower && ((Door) o.getBlockData()).getHinge() != ld.getHinge()) pair.add(o);
                toggle(pair, !ld.isOpen());
                return;
            }
        }
    }

    static void toggle(List<Block> leaves, boolean open) {
        for (Block lower : leaves)
            for (Block x : new Block[]{lower, lower.getRelative(BlockFace.UP)}) {
                if (!(x.getBlockData() instanceof Door dd)) continue;
                dd.setOpen(open);
                x.setBlockData(dd, false);
            }
        Block l = leaves.get(0);
        l.getWorld().playSound(l.getLocation().add(0.5, 1, 0.5), open ? Sound.BLOCK_IRON_DOOR_OPEN : Sound.BLOCK_IRON_DOOR_CLOSE, 1f, 1f);
    }

    private void clickSign(Player p, String id) {
        if (!owned(id)) {
            buyMenu(p, id);
            return;
        }
        if (isTeam(id)) {
            GlobalData.Team t = ownerTeam(id);
            Msg.send(p, "&7[집] &f" + label(id) + " &7: &f" + (t == null ? "?" : t.display) + " &7팀 소유" + (isOwner(p, id) ? " &a(우리 팀)" : ""));
            return;
        }
        List<UUID> o = owners(id);
        Msg.send(p, "&7[집] &f" + label(id) + " &7주인 : &f" + String.join("&7, &f", o.stream().map(HouseModule::name).toList()));
        if (!o.isEmpty() && o.get(0).equals(p.getUniqueId()) && o.size() < MAX_OWNERS)
            Msg.send(p, "&7공동 주인 추가 : &e/집 공동주인 <닉네임> &8(최대 " + MAX_OWNERS + "명)");
    }

    /* ---------------- 구매 ---------------- */

    private void buyMenu(Player p, String id) {
        PlayerData d = data(p);
        boolean t = isTeam(id);
        long paid = t ? TEAM_PAID : PERSONAL_PAID, cash = t ? TEAM_CASH : PERSONAL_CASH;
        String cond = t ? "&7팀 마스터만, 팀원 " + TEAM_MIN + "명 이상 · 팀 소유" : "&7한 사람 한 채 · 공동 주인 최대 " + MAX_OWNERS + "명";
        Gui g = new Gui(3, "&8&l" + label(id) + " 구매");
        g.set(4, It.of(t ? Material.RED_BED : Material.WHITE_BED).name("&f&l" + label(id)).lore(cond, "&7철문은 " + (t ? "팀원" : "주인") + "만 열고 닫을 수 있습니다.").build());
        g.set(11, It.of(Material.EMERALD).name("&6&l유료 캐시로 구매").lore("&7가격 : &6" + Msg.num(paid) + "원", "&7보유 : &6" + Msg.num(d.exMoney) + "원", "", "&e클릭하여 구매").build(),
                e -> buy(p, id, true));
        g.set(15, It.of(Material.GOLD_INGOT).name("&e&l캐시로 구매").lore("&7가격 : &e" + Msg.num(cash) + "원", "&7보유 : &e" + Msg.num(d.money) + "원", "", "&e클릭하여 구매").build(),
                e -> buy(p, id, false));
        g.fill().open(p);
    }

    /** 살 수 없는 이유 (살 수 있으면 null) */
    String cannotBuy(Player p, String id) {
        if (owned(id)) return "이미 주인이 있는 집입니다.";
        if (!isTeam(id)) {
            String mine = personalOf(p.getUniqueId());
            return mine == null ? null : "개인집은 한 채만 가질 수 있습니다. &7(지금 " + mine + ")";
        }
        GlobalData.Team t = global().teamOf(p.getUniqueId());
        if (t == null) return "팀에 속해 있어야 팀집을 살 수 있습니다.";
        if (!"마스터".equals(t.members.get(p.getUniqueId()))) return "팀 마스터만 팀집을 살 수 있습니다.";
        if (t.members.size() < TEAM_MIN) return "팀원이 " + TEAM_MIN + "명 이상이어야 합니다. &7(지금 " + t.members.size() + "명)";
        String has = teamHouseOf(t);
        return has == null ? null : "팀집은 팀마다 한 채만 가질 수 있습니다. &7(지금 " + has + ")";
    }

    private void buy(Player p, String id, boolean paid) {
        p.closeInventory();
        String why = cannotBuy(p, id);
        if (why != null) {
            Msg.send(p, "&c[!] " + why);
            Gui.denySound(p);
            return;
        }
        boolean t = isTeam(id);
        long price = t ? (paid ? TEAM_PAID : TEAM_CASH) : (paid ? PERSONAL_PAID : PERSONAL_CASH);
        if (!plugin.module(EconomyModule.class).take(p, price, paid, "집 구매 " + id)) {
            Msg.send(p, "&c[!] " + (paid ? "유료 캐시" : "캐시") + "가 부족합니다. &7(" + Msg.num(price) + "원 필요)");
            Gui.denySound(p);
            return;
        }
        if (t) {
            GlobalData.Team team = global().teamOf(p.getUniqueId());
            global().houses.put(id, "team:" + team.id);
            plugin.store().saveGlobal();
            render(id);
            for (UUID u : team.members.keySet()) {
                Player m = Bukkit.getPlayer(u);
                if (m != null) Msg.send(m, "&a[집] &f" + p.getName() + "&7님이 팀집 &f" + label(id) + "&7을 샀습니다. 팀원 모두 철문을 열 수 있습니다.");
            }
        } else {
            setOwners(id, List.of(p.getUniqueId()));
            Msg.send(p, "&a[집] &f" + label(id) + "&7을 샀습니다! 철문을 우클릭해 열고 닫으세요. &8(공동 주인 : /집 공동주인 <닉네임>)");
        }
        Msg.sound(p, "entity.player.levelup", 0.7f, 1.2f);
    }

    /* ---------------- 명령어 ---------------- */

    private void command(CommandSender s, String label, String[] a) {
        String sub = a.length == 0 ? "" : a[0];
        if (sub.equals("회수") && s.hasPermission(ADMIN)) {
            if (a.length < 2) {
                Msg.send(s, "&c/집 회수 <A-1|T1>");
                return;
            }
            String id = a[1].toUpperCase();
            if (global().houses.remove(id) == null) {
                Msg.send(s, "&c[!] 주인이 없는 집입니다: " + id);
                return;
            }
            plugin.store().saveGlobal();
            render(id);
            Msg.send(s, "&a[집] " + id + Msg.josa(id, "을/를") + " 빈 집으로 돌렸습니다.");
            return;
        }
        if (!(s instanceof Player p)) return;
        String mine = personalOf(p.getUniqueId());
        switch (sub) {
            case "안내" -> guide(p);
            case "공동주인" -> {
                if (a.length < 2) {
                    Msg.send(p, "&c/집 공동주인 <닉네임>");
                    return;
                }
                List<UUID> o = mine == null ? List.of() : owners(mine);
                if (o.isEmpty() || !o.get(0).equals(p.getUniqueId())) {
                    Msg.send(p, "&c[!] 개인집을 산 사람만 공동 주인을 정할 수 있습니다.");
                    return;
                }
                if (o.size() >= MAX_OWNERS) {
                    Msg.send(p, "&c[!] 주인은 최대 " + MAX_OWNERS + "명입니다. &7(/집 공동주인해제 후 다시)");
                    return;
                }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null || t == p) {
                    Msg.send(p, "&c[!] 접속 중인 다른 플레이어만 공동 주인으로 정할 수 있습니다.");
                    return;
                }
                String other = personalOf(t.getUniqueId());
                if (other != null) {
                    Msg.send(p, "&c[!] " + t.getName() + "님은 이미 개인집이 있습니다. &7(" + other + ")");
                    return;
                }
                List<UUID> n = new ArrayList<>(o);
                n.add(t.getUniqueId());
                setOwners(mine, n);
                Msg.send(p, "&a[집] &f" + t.getName() + "&7님을 " + label(mine) + " 공동 주인으로 정했습니다.");
                Msg.send(t, "&a[집] &f" + p.getName() + "&7님이 당신을 " + label(mine) + " 공동 주인으로 정했습니다. 철문을 열 수 있습니다.");
            }
            case "공동주인해제" -> {
                List<UUID> o = mine == null ? List.of() : owners(mine);
                if (o.size() < 2 || !o.get(0).equals(p.getUniqueId())) {
                    Msg.send(p, "&c[!] 해제할 공동 주인이 없습니다.");
                    return;
                }
                String gone = name(o.get(1));
                setOwners(mine, List.of(o.get(0)));
                Msg.send(p, "&a[집] &f" + gone + "&7님을 공동 주인에서 뺐습니다.");
            }
            default -> {
                GlobalData.Team t = global().teamOf(p.getUniqueId());
                String th = t == null ? null : teamHouseOf(t);
                Msg.send(p, "&7[집] 개인집 : &f" + (mine == null ? "없음" : mine + " &7(주인 " + String.join(", ", owners(mine).stream().map(HouseModule::name).toList()) + ")"));
                Msg.send(p, "&7[집] 팀집 : &f" + (th == null ? "없음" : th));
                Msg.send(p, "&8빈 집 문 위 표지판을 우클릭하면 살 수 있습니다. · /집 공동주인 <닉네임> · /집 공동주인해제 · /집 안내");
            }
        }
    }
}
