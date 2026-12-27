package t;

import kr.wave.test.GuiSnapshot;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.GlobalData;
import kr.wave.core.data.PlayerData;
import kr.wave.core.module.LevelModule;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import org.bukkit.Material;
import java.util.UUID;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.*;

public class WaveTest {

    ServerMock server;
    WaveCore plugin;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("spawn-world");
        server.addSimpleWorld("world");
        plugin = MockBukkit.load(WaveCore.class);
        // 출석 보상(돈)이 다른 테스트의 잔액 계산에 끼지 않게. 출석 테스트에서만 켬
        plugin.getConfig().set("attendance.enabled", false);
        plugin.getConfig().set("backup.enabled", false);
        plugin.getConfig().set("hot-time.enabled", false);   // 실제 시각이 핫타임이면 보상이 바뀌므로. 핫타임 테스트에서만 켬
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** 열린 GUI 의 슬롯을 클릭 */
    private void click(PlayerMock p, int slot, ClickType type) {
        InventoryView view = p.getOpenInventory();
        assertTrue(view.getTopInventory().getHolder() instanceof Gui, "GUI 가 열려 있어야 함");
        InventoryClickEvent e = new InventoryClickEvent(view, InventoryType.SlotType.CONTAINER, slot, type, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(e);
        assertTrue(e.isCancelled() || ((Gui) view.getTopInventory().getHolder()) != null);
    }

    /** 열린 GUI 아래 자기 인벤토리 칸 클릭 (0~8 핫바, 9~35 가방) */
    private void clickBottom(PlayerMock p, int invSlot) {
        InventoryView view = p.getOpenInventory();
        int top = view.getTopInventory().getSize();
        int raw = top + invSlot;   // MockBukkit: 위 창 크기 + 플레이어 칸 번호
        InventoryClickEvent e = new InventoryClickEvent(view, invSlot < 9 ? InventoryType.SlotType.QUICKBAR : InventoryType.SlotType.CONTAINER, raw, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(e);
    }

    private static boolean guiOpen(PlayerMock p) {
        var top = p.getOpenInventory().getTopInventory();
        return top != null && top.getHolder() instanceof Gui;
    }

    private String title(PlayerMock p) {
        return Msg.plain(p.getOpenInventory().title());
    }

    @Test
    void textConversion() {
        assertEquals("[💡 NEWBIE] 뉴비 헬퍼 패스", Msg.name(Items.newbiePass()));
        assertEquals(Items.N_CLAYMORE_SD, Msg.name(Items.claymoreSd()));
        assertEquals(Items.N_FROST, Msg.name(Items.frostGrave()));
        assertEquals(Items.N_SEALED_SWORD, Msg.name(Items.sealedSword()));
        assertEquals("[PVP] 고급 전투 패키지", Msg.name(Items.packHigh("x")));
        for (int i = 0; i <= 6; i++) assertEquals(i, Items.chronosStage(Items.chronos(i)), "stage " + i);
        // 태그가 아닌 << 는 글자로 남음
        assertTrue(Msg.plainOf("&b&l<< &7[1.20-1.21.11]").startsWith("<< "));
        // 짝 없는 </color> 가 글자로 남지 않음 (프로스트 그레이브 설명)
        for (var line : Items.frostGrave().getItemMeta().lore()) {
            assertFalse(Msg.plain(line).contains("</"), Msg.plain(line));
        }
        assertTrue(Msg.plain(Items.frostGrave().getItemMeta().lore().get(6)).contains("받는 데미지 감소 (0.8x)"));
        // 정상적인 태그는 유지
        assertEquals("가나다", Msg.plainOf("<color:#39C7FF>가</color>나<gradient:#FFF:#000>다</gradient>"));
    }

    @Test
    void firstJoinAndEconomy() {
        PlayerMock p = server.addPlayer("Alice");
        PlayerData d = plugin.store().get(p);
        assertEquals(1, d.level);
        assertTrue(d.newbieStart > 0, "첫 접속 뉴비 보호 시작");
        server.getScheduler().performTicks(5);
        assertTrue(p.getInventory().contains(Material.IRON_SWORD), "첫 접속 지급품");

        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        assertTrue(admin.performCommand("cashgive Alice 50000"));
        assertEquals(50000, d.money);
        assertEquals(50000, d.moneyTotal);
        assertTrue(admin.performCommand("excashgive Alice 80000"));
        assertEquals(80000, d.exMoney);

        // 수표 발행 -> 사용
        assertTrue(p.performCommand("수표 1000"));
        assertEquals(49000, d.money);
        ItemStack check = null;
        for (ItemStack it : p.getInventory().getContents()) if (Msg.nameIs(it, Items.N_CHECK)) check = it;
        assertNotNull(check);
        p.getInventory().setItemInMainHand(check);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, check, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals(50000, d.money, "수표 사용 후 원래 금액");

        // 권한 없는 사용자는 관리자 명령어 불가
        p.performCommand("cashgive Alice 999999");
        assertEquals(50000, d.money);

        // 자동 랭크 (누적 유료 캐시 80000 -> Ace, Supreme)
        server.getScheduler().performTicks(25);
        assertTrue(d.ranks.contains("ace"));
        assertTrue(d.ranks.contains("supreme"));
        assertFalse(d.ranks.contains("exceed"));
        assertEquals(6, d.mailbox.size(), "Ace 우편 3 (주괴·형판·수표) + Supreme 우편 2 (사과·수표) + Supreme 주간 우편 1");
        var combat = plugin.module(kr.wave.core.module.CrateModule.class).crate("combat");
        assertEquals(8, plugin.module(kr.wave.core.module.CrateModule.class).virtualKeys(p, combat), "무기 룰렛 키 Ace 3 + Supreme 5 (가상 키)");
    }

    @Test
    void shopPurchaseAndMailbox() {
        PlayerMock p = server.addPlayer("Bob");
        PlayerData d = plugin.store().get(p);
        d.money = 2000;
        assertTrue(p.performCommand("eat"));
        assertEquals("음식 상점", title(p));
        click(p, 10, ClickType.LEFT); // 황금 사과 1200
        assertEquals(800, d.money);
        assertTrue(p.getInventory().contains(Material.GOLDEN_APPLE));
        click(p, 10, ClickType.LEFT); // 잔액 부족
        assertEquals(800, d.money);

        // 광물 판매 (전부 판매)
        p.getInventory().addItem(new ItemStack(Material.DIAMOND, 3), new ItemStack(Material.IRON_INGOT, 2));
        assertTrue(p.performCommand("ore"));
        click(p, 16, ClickType.LEFT);
        assertEquals(800 + 900 + 200, d.money);
        p.getInventory().addItem(new ItemStack(Material.DIAMOND, 4));
        click(p, 14, ClickType.RIGHT);          // 1개
        assertEquals(1900 + 300, d.money);
        click(p, 14, ClickType.SHIFT_RIGHT);    // 나머지 3개 전부
        assertEquals(1900 + 1200, d.money);
        assertFalse(p.getInventory().contains(Material.DIAMOND));

        // 우편함
        d.mailbox.add(new ItemStack(Material.EMERALD, 5));
        assertTrue(p.performCommand("우편함"));
        click(p, 0, ClickType.LEFT);
        assertTrue(d.mailbox.isEmpty());
        assertTrue(p.getInventory().contains(Material.EMERALD, 5));
    }

    @Test
    void levelUpGivesMail() {
        World w = server.getWorld("world");
        PlayerMock p = server.addPlayer("Carl");
        PlayerData d = plugin.store().get(p);
        Block ore = w.getBlockAt(0, 10, 0);
        for (int i = 0; i < 4; i++) {
            ore.setType(Material.DIAMOND_ORE);
            server.getPluginManager().callEvent(new BlockBreakEvent(ore, p));
        }
        // 200 경험치 -> 레벨 2 (16 경험치 병 우편)
        assertEquals(2, d.level);
        assertEquals(0, d.exp);
        assertEquals(1, d.mailbox.size());
        assertEquals(Material.EXPERIENCE_BOTTLE, d.mailbox.get(0).getType());
        assertEquals(400, LevelModule.needed(2));
        assertTrue(p.performCommand("levelstats"));
        assertEquals("레벨 업 보상", title(p));
        click(p, 44, ClickType.LEFT);
    }

    @Test
    void teamAndMarket() {
        PlayerMock a = server.addPlayer("Dan");
        PlayerMock b = server.addPlayer("Eve");
        PlayerData da = plugin.store().get(a);
        PlayerData db = plugin.store().get(b);
        da.money = 50000;
        assertTrue(a.performCommand("팀 생성 블루"));
        assertEquals(10000, da.money);
        GlobalData.Team t = plugin.store().global().teamOf(a.getUniqueId());
        assertNotNull(t);
        a.performCommand("팀 초대 Eve");
        b.performCommand("팀 수락");
        assertEquals(t, plugin.store().global().teamOf(b.getUniqueId()));

        // 장터: 음수 가격 거부, 등록, 구매
        a.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_BLOCK, 2));
        a.performCommand("판매 -5");
        assertTrue(plugin.store().global().market.isEmpty());
        a.performCommand("판매 3000");
        assertEquals(1, plugin.store().global().market.size());
        db.money = 5000;
        assertTrue(b.performCommand("장터"));
        click(b, 9, ClickType.LEFT);
        assertTrue(plugin.store().global().market.isEmpty());
        assertEquals(2000, db.money);
        assertEquals(13000, da.money);
        assertTrue(b.getInventory().contains(Material.DIAMOND_BLOCK, 2));
    }

    @Test
    void deathKeepsProtectedItems() {
        PlayerMock p = server.addPlayer("Finn");
        PlayerData d = plugin.store().get(p);
        d.newbieStart = 0; // 뉴비 보호 해제
        p.getInventory().clear();
        p.getInventory().addItem(Items.claymoreSd(), new ItemStack(Material.DIRT, 10));
        p.setHealth(0);
        assertEquals(1, d.respawnItems.size(), "클레이모어만 보관");
        assertEquals(Items.N_CLAYMORE_SD, Msg.name(d.respawnItems.get(0)));
    }

    @Test
    void chronosUpgrade() {
        PlayerMock p = server.addPlayer("Gina");
        p.getInventory().clear();
        p.getInventory().addItem(Items.chronos(0));
        ItemStack shards = Items.timeShard();
        shards.setAmount(5);
        p.getInventory().addItem(shards);
        assertTrue(p.performCommand("chronosupgr"));
        var top = p.getOpenInventory().getTopInventory();
        assertNull(top.getItem(11), "칼날 올리는 칸은 비어 있음");
        click(p, 13, ClickType.LEFT);                  // 칼날 없이 강화 -> 거부
        int bladeSlot = -1;
        for (int i = 0; i < 36; i++) if (Items.chronosStage(p.getInventory().getItem(i)) >= 0) bladeSlot = i;
        clickBottom(p, bladeSlot);                     // 인벤토리에서 칼날 클릭 -> 올라감
        assertEquals(0, Items.chronosStage(top.getItem(11)));
        assertNull(p.getInventory().getItem(bladeSlot), "칼날은 인벤토리에서 빠짐");
        assertTrue(Msg.name(top.getItem(22)).contains("시간의 파편") && Msg.name(top.getItem(22)).contains("✔"), Msg.name(top.getItem(22)));
        click(p, 13, ClickType.LEFT);                  // 강화
        assertEquals(1, Items.chronosStage(top.getItem(11)), "올린 칼날이 그 자리에서 강화");
        assertFalse(java.util.Arrays.stream(p.getInventory().getContents()).anyMatch(it -> Msg.nameIs(it, Items.N_TIME_SHARD)), "파편 사용");
        click(p, 11, ClickType.LEFT);                  // 올린 칼날 돌려받기
        assertNull(top.getItem(11));
        int stage = -1, blades = 0;
        for (ItemStack it : p.getInventory().getContents()) if (Items.chronosStage(it) >= 0) { stage = Items.chronosStage(it); blades++; }
        assertEquals(1, stage);
        assertEquals(1, blades, "복제 없음");
        // 다시 올리고 창 닫기 -> 돌려받음
        p.performCommand("chronosupgr");
        for (int i = 0; i < 36; i++) if (Items.chronosStage(p.getInventory().getItem(i)) >= 0) bladeSlot = i;
        clickBottom(p, bladeSlot);
        p.closeInventory();
        blades = 0;
        for (ItemStack it : p.getInventory().getContents()) if (Items.chronosStage(it) >= 0) blades++;
        assertEquals(1, blades, "닫으면 돌려받음");
    }

    @Test
    void menusOpen() {
        PlayerMock p = server.addPlayer("Hank");
        String[] cmds = {"메뉴", "워프", "상점", "newbie", "enchantbook", "eat", "roulette", "yurocash", "ore", "combatshop",
                "collection", "arbiter", "glacier", "prologue", "combatpackage1", "combatpackage2", "배낭", "창열기", "levelstats"};
        for (String c : cmds) {
            assertTrue(p.performCommand(c), c);
            assertTrue(p.getOpenInventory().getTopInventory().getHolder() instanceof Gui, "GUI 열림: " + c);
            p.closeInventory();
        }
        assertTrue(p.performCommand("도움말"));
        assertTrue(p.performCommand("cash"));
        assertTrue(p.performCommand("stats Hank"));
    }

    @Test
    void navigationButtons() {
        PlayerMock p = server.addPlayer("Ivy");
        PlayerData d = plugin.store().get(p);
        d.money = 5000;
        // 음식 상점 -> 뒤로 -> 상점 -> 뒤로 -> 메뉴
        assertTrue(p.performCommand("eat"));
        Gui g = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        assertEquals(Material.OAK_DOOR, g.getInventory().getItem(g.last() + 3).getType());
        assertEquals(Material.BARRIER, g.getInventory().getItem(g.last() + 4).getType());
        assertEquals(Material.PLAYER_HEAD, g.getInventory().getItem(4).getType());
        click(p, g.last() + 3, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("상점", title(p));
        Gui shop = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        click(p, shop.last() + 3, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("서버 메뉴", title(p));
        // 구매 후 내 정보 갱신
        assertTrue(p.performCommand("eat"));
        click(p, 10, ClickType.LEFT);
        Gui food = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        String lore = Msg.plain(food.getInventory().getItem(4).getItemMeta().lore().get(0));
        assertTrue(lore.contains("3,800"), lore);
        // 프로필 -> 칭호 -> 뒤로 -> 프로필
        p.performCommand("메뉴");
        Gui menu = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("프로필", title(p));
        click(p, 10, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("칭호 설정", title(p));
        Gui t = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        click(p, t.last() + 3, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("프로필", title(p));
        // 우편함 페이지
        for (int i = 0; i < 50; i++) d.mailbox.add(new ItemStack(Material.STONE));
        p.performCommand("우편함");
        assertTrue(title(p).contains("1/2"));
        Gui mail = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        click(p, mail.last() + 8, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(title(p).contains("2/2"));
    }

    @Test
    void specialEffectsRunWithoutErrors() {
        World w = server.getWorld("world");
        PlayerMock p = server.addPlayer("Jay");
        PlayerMock v = server.addPlayer("Kim");
        p.teleport(new org.bukkit.Location(w, 0, 64, 0));
        v.teleport(new org.bukkit.Location(w, 2, 64, 0));
        ItemStack[] weapons = {Items.quantumSword(), Items.sealedSword(), Items.thunderAxe(), Items.chaosApocalypse(), Items.ruinerScythe(),
                Items.chronos(5), Items.chronos(6), Items.claymoreSd(), Items.frostGrave(), Items.timePiecerWind()};
        v.getInventory().setBoots(Items.auroraBoots());
        v.getInventory().setChestplate(Items.voidChest());
        v.getInventory().setHelmet(Items.russellHelmet());
        for (int round = 0; round < 15; round++) {
            for (ItemStack wpn : weapons) {
                p.getInventory().setItemInMainHand(wpn);
                v.setHealth(20);
                var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, v, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                        org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(p).withDirectEntity(p).build(), 5.0);
                server.getPluginManager().callEvent(ev);
            }
        }
        // 우클릭 스킬
        for (ItemStack skill : new ItemStack[]{Items.sealedSword(), Items.chronos(6), Items.newCharacteristic()}) {
            p.getInventory().setItemInMainHand(skill);
            server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, skill, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        }
        // 문 · 상자 · 레버 · 철문을 누르면 스킬 대신 블록 사용, 돌은 스킬
        p.getInventory().setItemInMainHand(Items.chaosApocalypse());
        org.bukkit.block.Block bl = p.getWorld().getBlockAt(p.getLocation().add(2, 0, 0));
        for (Material m : new Material[]{Material.CHEST, Material.OAK_DOOR, Material.LEVER, Material.IRON_DOOR, Material.STONE}) {
            bl.setType(m);
            var ie = new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK, p.getInventory().getItemInMainHand(), bl, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND);
            server.getPluginManager().callEvent(ie);
            assertEquals(m == Material.STONE, ie.isCancelled(), m + " 스킬 발동 여부");
            if (m != Material.STONE) {   // 블록을 쓴 직후 따라오는 허공 우클릭도 스킬 아님
                var air = new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND);
                server.getPluginManager().callEvent(air);
                assertNotEquals(org.bukkit.event.Event.Result.DENY, air.useItemInHand(), m + " 뒤 허공 우클릭");   // 허공 클릭은 isCancelled 가 원래 true
            }
        }
        bl.setType(Material.AIR);
        server.getScheduler().performTicks(3);
        if (p.isDead()) p.respawn();   // 앞의 효과로 죽었을 수 있음
        p.getInventory().setItemInMainHand(Items.chaosApocalypse());
        var later = new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND);
        server.getPluginManager().callEvent(later);
        assertEquals(org.bukkit.event.Event.Result.DENY, later.useItemInHand(), "조금 뒤 허공 우클릭은 스킬 (쿨타임 안내)");
        p.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, Items.newCharacteristic(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        // 애니메이션(회오리 15초 등)과 1초 오라가 끝까지 돌아가도 오류 없음
        server.getScheduler().performTicks(400);
        assertTrue(p.isOnline());
    }

    @Test
    void weaponHealthBonusSeparate() {
        plugin.getConfig().set("health.base", 20.0);
        plugin.getConfig().set("health.claymore-bonus", 6.0);
        plugin.getConfig().set("health.frost-bonus", 8.0);
        PlayerMock p = server.addPlayer("Lee");
        p.getInventory().clear();
        server.getScheduler().performTicks(21);
        assertEquals(20.0, kr.wave.core.module.WeaponModule.maxHealth(p), 0.01);
        p.getInventory().addItem(Items.claymoreSd());
        server.getScheduler().performTicks(20);
        assertEquals(26.0, kr.wave.core.module.WeaponModule.maxHealth(p), 0.01);
        assertEquals(0.25f, p.getWalkSpeed(), 0.001f);
        p.getInventory().addItem(Items.frostGrave());
        server.getScheduler().performTicks(20);
        assertEquals(28.0, kr.wave.core.module.WeaponModule.maxHealth(p), 0.01); // 둘 다: 큰 값(8) 하나만
        p.getInventory().clear();
        p.getInventory().addItem(Items.frostGrave());
        server.getScheduler().performTicks(20);
        assertEquals(28.0, kr.wave.core.module.WeaponModule.maxHealth(p), 0.01);
        assertEquals(0.2f, p.getWalkSpeed(), 0.001f);
    }

    private org.bukkit.entity.LivingEntity findBoss(World w) {
        for (var e : w.getLivingEntities()) if (e instanceof org.bukkit.entity.WitherSkeleton && !e.isDead()) return e;
        return null;
    }

    private void hit(PlayerMock p, org.bukkit.entity.LivingEntity boss) {
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, boss, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(p).withDirectEntity(p).build(), 10.0);
        server.getPluginManager().callEvent(ev);
    }

    /** 열린 전리품 창에서 아이템 칸 번호들 */
    private java.util.List<Integer> lootSlots(PlayerMock p) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        var inv = p.getOpenInventory().getTopInventory();
        for (int i = 0; i < 27; i++) {
            ItemStack it = inv.getItem(i);
            if (it != null && it.getType() != Gui.FILLER) out.add(i);
        }
        return out;
    }

    private int countInInv(PlayerMock p, Material m) {
        int n = 0;
        for (ItemStack it : p.getInventory().getContents()) if (it != null && it.getType() == m) n += it.getAmount();
        return n;
    }

    @Test
    void bossSoloKillOpensLoot() {
        World w = server.getWorld("world");
        PlayerMock p = server.addPlayer("Solo");
        p.setOp(true);
        p.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        assertTrue(p.performCommand("wave boss setcenter"));
        assertTrue(p.performCommand("wave boss spawn"));
        var boss = findBoss(w);
        assertNotNull(boss);
        assertEquals(400.0, boss.getHealth(), 0.01);
        hit(p, boss);
        server.getScheduler().performTicks(40);
        p.getInventory().clear();
        boss.setHealth(0);
        server.getScheduler().performTicks(1);

        // 혼자여도 창이 열리고 5개가 무작위 칸에
        assertTrue(guiOpen(p));
        assertEquals("천공의 전리품", title(p));
        var slots = lootSlots(p);
        assertEquals(5, slots.size(), "전리품 5개");
        int st = 0;
        for (ItemStack it : p.getInventory().getContents()) if (Items.isEnhanceStone(it)) st += it.getAmount();
        assertTrue(st >= 3 && st <= 6, "참여 보상 강화석 3~6개: " + st);
        // 좌클릭 = 바로 획득, 우클릭 = 포기(제단에 떨어짐)
        int first = slots.get(0);
        ItemStack want = p.getOpenInventory().getTopInventory().getItem(first).clone();
        click(p, first, ClickType.LEFT);
        assertTrue(countInInv(p, want.getType()) >= want.getAmount(), "좌클릭한 아이템 획득");
        assertEquals(4, lootSlots(p).size());
        click(p, slots.get(1), ClickType.RIGHT);
        assertEquals(3, lootSlots(p).size());
        long onGround = w.getEntitiesByClass(org.bukkit.entity.Item.class).size();
        assertEquals(1, onGround, "포기한 아이템은 바닥에");
        for (int sl : slots.subList(2, 5)) click(p, sl, ClickType.LEFT);
        assertFalse(guiOpen(p), "전부 결정되면 창 닫힘");
    }

    @Test
    void lootTwoPlayersAndClaymore() {
        World w = server.getWorld("world");
        PlayerMock a = server.addPlayer("Rin");
        a.setOp(true);
        a.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        a.performCommand("wave boss setcenter");
        a.performCommand("wave boss spawn");
        var boss = findBoss(w);
        PlayerMock b = server.addPlayer("Sol");
        PlayerMock c = server.addPlayer("Tae");
        server.getScheduler().performTicks(5);   // 첫 접속 처리(스폰 이동) 끝내기
        hit(a, boss);
        hit(b, boss);
        a.getInventory().clear();
        b.getInventory().clear();
        boss.setHealth(0);
        server.getScheduler().performTicks(1);
        assertTrue(guiOpen(a));
        assertTrue(guiOpen(b));
        assertFalse(guiOpen(c), "참여 안 한 사람은 창 없음");
        int slot = lootSlots(a).get(0);
        Material m = a.getOpenInventory().getTopInventory().getItem(slot).getType();
        click(a, slot, ClickType.LEFT);   // a 주사위
        assertEquals(5, lootSlots(a).size(), "b 가 아직 선택 안 함");
        click(b, slot, ClickType.RIGHT);  // b 포기 -> a 획득
        assertTrue(countInInv(a, m) > 0);
        assertEquals(0, countInInv(b, m));

        // 클레이모어가 섞인 전리품 (testloot claymore)
        server.getScheduler().performTicks(20 * 31); // 이전 분배 종료
        PlayerMock d = server.addPlayer("Uma");
        d.setOp(true);
        server.getScheduler().performTicks(5);
        assertTrue(d.performCommand("wave boss testloot claymore"));
        var ds = lootSlots(d);
        assertEquals(5, ds.size());
        int clay = -1;
        for (int sl : ds) if (Msg.nameIs(d.getOpenInventory().getTopInventory().getItem(sl), Items.N_CLAYMORE_SD)) clay = sl;
        assertTrue(clay >= 0, "클레이모어 포함");
        click(d, clay, ClickType.LEFT);
        boolean got = false;
        for (ItemStack it : d.getInventory().getContents()) if (Msg.nameIs(it, Items.N_CLAYMORE_SD)) got = true;
        assertTrue(got);
        String all = drain(d);
        assertTrue(all.contains("Arbiter of Heaven"), all);
        assertFalse(all.contains("전리품이 나타났습니다"), all);
        assertFalse(all.contains("전리품에 있습니다"), all);
    }

    @Test
    void lootTimeoutDropsRest() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("Op2");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        assertTrue(admin.performCommand("wave boss testloot"));
        assertEquals(5, lootSlots(admin).size());
        server.getScheduler().performTicks(20 * 31);
        assertFalse(guiOpen(admin));
        assertEquals(5, w.getEntitiesByClass(org.bukkit.entity.Item.class).size(), "아무도 안 고른 5개는 제단에");
    }

    /** 집 상자: 주인만 열기 · 시즌 초기화 때 셜커 상자로 묶어 우편함 + 집 비움 (WorldGuard 구역은 가짜로) */
    @Test
    void houseChestsOwnerOnlyAndSeasonMail() throws Exception {
        var hm = plugin.module(kr.wave.core.module.HouseModule.class);
        org.bukkit.World w = server.addSimpleWorld("warc");
        var f = kr.wave.core.WaveCore.class.getDeclaredField("hooks");
        f.setAccessible(true);
        Object real = f.get(plugin);
        f.set(plugin, new kr.wave.core.Hooks(plugin) {
            @Override
            public java.util.List<String> regionIds(org.bukkit.Location l) {
                boolean in = l.getWorld() == w && l.getBlockX() >= 0 && l.getBlockX() <= 8 && l.getBlockZ() >= 0 && l.getBlockZ() <= 8;
                return in ? java.util.List.of("__global__", "house_a1") : java.util.List.of("__global__");
            }

            @Override
            public java.util.Map<String, int[]> regionBounds(org.bukkit.World ww, java.util.function.Predicate<String> filter) {
                return ww == w && filter.test("house_a1") ? java.util.Map.of("house_a1", new int[]{0, 60, 0, 8, 63, 8}) : java.util.Map.of();
            }
        });
        try {
            PlayerMock owner = server.addPlayer("ChestOwner"), thief = server.addPlayer("ChestThief");
            plugin.store().global().houses.put("A-1", owner.getUniqueId().toString());
            org.bukkit.block.Block c1 = w.getBlockAt(2, 61, 2), c2 = w.getBlockAt(6, 61, 6), out = w.getBlockAt(20, 61, 20);
            for (var b : java.util.List.of(c1, c2, out)) b.setType(Material.CHEST);
            java.util.function.BiFunction<PlayerMock, org.bukkit.block.Block, Boolean> open = (pl, b) -> {
                var ev = new org.bukkit.event.player.PlayerInteractEvent(pl, org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK, null, b, org.bukkit.block.BlockFace.UP);
                server.getPluginManager().callEvent(ev);
                return ev.useInteractedBlock() != org.bukkit.event.Event.Result.DENY;
            };
            assertTrue(open.apply(owner, c1), "주인은 열 수 있음");
            assertFalse(open.apply(thief, c1), "다른 사람은 못 엶");
            assertTrue(open.apply(thief, out), "집 밖 상자는 그대로");
            // 시즌 초기화: 30개 → 셜커 상자 2개로 주인 우편함
            var inv1 = ((org.bukkit.block.Chest) c1.getState(false)).getBlockInventory();
            var inv2 = ((org.bukkit.block.Chest) c2.getState(false)).getBlockInventory();
            for (int i = 0; i < 20; i++) inv1.setItem(i, new ItemStack(Material.DIAMOND, i + 1));
            for (int i = 0; i < 10; i++) inv2.setItem(i, new ItemStack(Material.IRON_INGOT, 5));
            ((org.bukkit.block.Chest) out.getState(false)).getBlockInventory().setItem(0, new ItemStack(Material.DIRT));
            plugin.store().global().houses.put("B-2", thief.getUniqueId().toString());   // 상자 없는 집도 비움
            assertArrayEquals(new int[]{30, 2}, hm.resetHouses());
            assertTrue(plugin.store().global().houses.isEmpty(), "모든 집을 빈 집으로");
            assertTrue(inv1.isEmpty() && inv2.isEmpty(), "집 상자는 비움");
            assertFalse(((org.bukkit.block.Chest) out.getState(false)).getBlockInventory().isEmpty(), "집 밖 상자는 그대로");
            var mail = plugin.store().get(owner).mailbox;
            assertEquals(2, mail.size(), "27칸씩 셜커 상자 2개");
            assertTrue(Msg.name(mail.get(0)).contains("개인집 A-1 보관함") && Msg.name(mail.get(0)).contains("1/2"), Msg.name(mail.get(0)));
            int n = 0, diamonds = 0;
            for (ItemStack box : mail) {
                var sb = (org.bukkit.block.ShulkerBox) ((org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta()).getBlockState();
                for (ItemStack it : sb.getInventory().getContents()) if (it != null) {
                    n++;
                    if (it.getType() == Material.DIAMOND) diamonds += it.getAmount();
                }
            }
            assertEquals(30, n);
            assertEquals(210, diamonds, "개수 그대로 (1+2+…+20)");
            assertArrayEquals(new int[]{0, 0}, hm.resetHouses(), "두 번째는 빈 상자 · 빈 집");
            // 15일 미접속 회수: 16일 지난 주인만, 접속 중이거나 기록 없는 주인은 그대로
            UUID gone = UUID.randomUUID(), recent = UUID.randomUUID(), never = UUID.randomUUID();
            long day = 86_400_000L, now = System.currentTimeMillis();
            plugin.store().get(gone).lastSeen = now - 16 * day;
            plugin.store().get(recent).lastSeen = now - 14 * day;
            plugin.store().get(owner).lastSeen = now - 30 * day;   // 접속 중
            var houses = plugin.store().global().houses;
            houses.put("A-1", gone.toString());
            houses.put("B-2", recent.toString());
            houses.put("C-3", owner.getUniqueId().toString());
            houses.put("D-4", never.toString());
            inv1.setItem(0, new ItemStack(Material.EMERALD, 3));
            assertEquals(1, hm.reclaimInactive());
            assertEquals(java.util.Set.of("B-2", "C-3", "D-4"), houses.keySet());
            assertTrue(inv1.isEmpty(), "회수한 집 상자도 비움");
            var gm = plugin.store().get(gone).mailbox;
            assertEquals(1, gm.size());
            assertTrue(Msg.plain(gm.get(0).getItemMeta().lore().get(0)).contains("15일 넘게 접속하지 않아"), Msg.plain(gm.get(0).getItemMeta().lore().get(0)));
            plugin.getConfig().set("house.inactive-days", 0);
            plugin.store().get(recent).lastSeen = now - 99 * day;
            assertEquals(0, hm.reclaimInactive(), "0 = 끄기");
            plugin.getConfig().set("house.inactive-days", 15);
            houses.clear();
        } finally {
            f.set(plugin, real);
        }
    }

    /** 결투: 돈 걸기 (수락 때 둘 다 냄 · 이긴 사람이 두 배) · 전적 · 연승 공지 · 결투의 제왕 순위 · 같은 곳 내기 금지 · 장소 없으면 환불 */
    @Test
    void duelBetRecordAndRanking() {
        PlayerMock a = joinFrom("DuelA", "10.2.0.1"), b = joinFrom("DuelB", "10.2.0.2"), twin = joinFrom("DuelTwin", "10.2.0.1");
        server.getScheduler().performTicks(5);
        var da = plugin.store().get(a);
        var db = plugin.store().get(b);
        da.money = 5000;
        db.money = 5000;
        java.util.function.Consumer<PlayerMock> die = v -> server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(), new java.util.ArrayList<>(), 0, null));
        drain(a);
        assertTrue(a.performCommand("duel DuelTwin 노멀 100"));
        assertTrue(drain(a).contains("같은 곳(IP)"), "부계정끼리 내기 금지");
        assertTrue(a.performCommand("duel DuelB 노멀 99999"));
        assertTrue(drain(a).contains("소지금이 부족"));
        assertTrue(a.performCommand("duel DuelB 노멀 1000"));
        assertTrue(drain(b).contains("걸린 돈 : 1,000원"));
        assertEquals(5000, da.money, "수락 전에는 빼지 않음");
        assertTrue(b.performCommand("accept DuelA"));
        assertEquals(4000, da.money);
        assertEquals(4000, db.money);
        die.accept(b);
        assertEquals(6000, da.money, "이긴 사람이 2,000원");
        assertEquals(4000, db.money);
        assertEquals(1, da.duelWins);
        assertEquals(1, db.duelLosses);
        assertEquals("1승 0패 (100%)", kr.wave.core.module.DuelModule.record(da));
        var rm = plugin.module(kr.wave.core.module.RankingModule.class);
        assertEquals(1, rm.rankOf(kr.wave.core.module.RankingModule.Cat.DUEL, a.getUniqueId()), "결투의 제왕 순위에 바로 반영");
        assertEquals(0, rm.rankOf(kr.wave.core.module.RankingModule.Cat.DUEL, b.getUniqueId()));
        // 3연승 공지
        for (int i = 0; i < 2; i++) {
            assertTrue(a.performCommand("duel DuelB 재미"));
            assertTrue(b.performCommand("accept DuelA"));
            die.accept(b);
        }
        assertEquals(3, da.duelStreak);
        assertTrue(drain(b).contains("결투 3연승 중입니다!"));
        assertEquals("3승 0패 (100%) · 3연승", kr.wave.core.module.DuelModule.record(da));
        assertEquals("0승 3패 (0%)", kr.wave.core.module.DuelModule.record(db));
        // 대전 장소가 없으면 취소 · 환불 (대전 중으로 묶이지 않음)
        server.getScheduler().performTicks(200);
        assertTrue(a.performCommand("duel DuelB 노멀 500"));
        assertTrue(b.performCommand("accept DuelA"));
        assertEquals(5500, da.money);
        server.getScheduler().performTicks(70);
        assertEquals(6000, da.money, "환불");
        assertEquals(4000, db.money);
        assertFalse(plugin.module(kr.wave.core.module.DuelModule.class).inDuel(a));
        // 대전 장소가 있으면: 재미 모드는 죽어도 아이템 · 경험치 유지, 노멀은 그대로 떨어뜨림
        server.addSimpleWorld("1v1");
        db.newbieStart = 0;   // 뉴비 보호는 드롭을 따로 보관하므로 끔
        java.util.function.Function<PlayerMock, org.bukkit.event.entity.PlayerDeathEvent> dieWith = v -> {
            var ev = new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(),
                    new java.util.ArrayList<>(java.util.List.of(new ItemStack(Material.DIAMOND, 3))), 7, null);
            server.getPluginManager().callEvent(ev);
            return ev;
        };
        assertTrue(a.performCommand("duel DuelB 재미"));
        assertTrue(drain(b).contains("죽어도 아이템 · 경험치 유지"));
        assertTrue(b.performCommand("accept DuelA"));
        server.getScheduler().performTicks(61);
        assertEquals("1v1", a.getWorld().getName(), "대전 장소로 이동");
        var fun = dieWith.apply(b);
        assertTrue(fun.getKeepInventory() && fun.getKeepLevel() && fun.getDrops().isEmpty() && fun.getDroppedExp() == 0, "재미: 유지");
        server.getScheduler().performTicks(200);
        assertTrue(a.performCommand("duel DuelB 노멀"));
        assertTrue(b.performCommand("accept DuelA"));
        var normal = dieWith.apply(b);
        assertFalse(normal.getKeepInventory());
        assertEquals(1, normal.getDrops().size(), "노멀: 떨어뜨림");
        server.getScheduler().performTicks(200);
        // 시간 제한 (3분): 무승부 · 건 돈 환불 · 전적에 안 셈
        long ma = da.money, mb = db.money;
        int wins = da.duelWins;
        assertTrue(a.performCommand("duel DuelB 노멀 300"));
        assertTrue(b.performCommand("accept DuelA"));
        assertEquals(ma - 300, da.money);
        server.getScheduler().performTicks(60 + 150 * 20 + 5);
        assertTrue(drain(a).contains("30초 안에 승부가 나지 않으면 무승부"));
        server.getScheduler().performTicks(30 * 20);
        assertFalse(plugin.module(kr.wave.core.module.DuelModule.class).inDuel(a), "무승부로 끝남");
        assertTrue(drain(b).contains("무승부로 끝났습니다"));
        assertEquals(ma, da.money, "환불");
        assertEquals(mb, db.money);
        assertEquals(wins, da.duelWins, "무승부는 전적에 안 셈");
        assertTrue(a.performCommand("spawn"), "명령어 다시 사용 가능");
        // 프로필 결투 전적
        assertTrue(b.performCommand("정보 DuelA"));
        assertTrue(b.getOpenInventory().getTopInventory().getItem(25).getItemMeta().lore().stream().map(Msg::plain).anyMatch(l -> l.contains("5승 0패")));
    }

    /** 주간 1위 칭호는 없앰: 예전에 받은 주간 칭호는 접속할 때 지우고 해제, /순위 주간 없음 */
    @Test
    void weeklyTitlesRemoved() {
        PlayerMock w1 = server.addPlayer("Week1");
        server.getScheduler().performTicks(5);
        var d1 = plugin.store().get(w1);
        String old = "week|kills|" + (System.currentTimeMillis() + 86_400_000L);
        d1.titles.add(old);
        d1.activeTitle = old;
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(w1, net.kyori.adventure.text.Component.empty()));
        assertFalse(d1.titles.contains(old));
        assertNull(d1.activeTitle);
        assertNull(kr.wave.core.module.RankingModule.titleText(old), "주간 칭호 글자 없음");
        assertTrue(w1.performCommand("순위 주간"));
        assertTrue(title(w1).contains("순위 · 돈"), "주간 대신 순위 창: " + title(w1));
        var inv = w1.getOpenInventory().getTopInventory();
        assertFalse(allText(inv).contains("주간"), "순위판에 주간 순위 없음");
        assertTrue(Msg.name(inv.getItem(6)).contains("시즌 종료 보상"), "주간 순위 자리에 시즌 종료 보상");
    }

    @Test
    void koreanJosa() {
        assertEquals("를", Msg.josa("<b>[✦] 파멸의 지배자</b>", "을/를"));
        assertEquals("을", Msg.josa("&f초승달의 서약", "을/를"));
        assertEquals("이", Msg.josa("레벨 1", "이/가"));
        assertEquals("가", Msg.josa("2", "이/가"));
        assertEquals("로", Msg.josa("[🌙] 서약 (Prologue)", "으로/로"));
        assertEquals("로", Msg.josa("마스터", "으로/로"));
        assertEquals("으로", Msg.josa("부팀장", "으로/로"));
        assertEquals("로", Msg.josa("일반 팀원(멤버)", "으로/로"));
        assertEquals("은", Msg.josa("심해 왕궁", "은/는"));
    }

    private static String drain(PlayerMock p) {
        StringBuilder sb = new StringBuilder();
        net.kyori.adventure.text.Component c;
        while ((c = p.nextComponentMessage()) != null) sb.append(Msg.plain(c)).append('\n');
        return sb.toString();
    }

    /** 받은 채팅을 JSON 으로 저장 (-Dsnapshot.dir 이 있을 때만, 렌더링용). 저장하든 안 하든 메시지는 비움 */
    private static String dumpChat(PlayerMock p, String file) {
        StringBuilder sb = new StringBuilder();
        StringBuilder json = new StringBuilder();
        net.kyori.adventure.text.Component c;
        while ((c = p.nextComponentMessage()) != null) {
            sb.append(Msg.plain(c)).append('\n');
            json.append(net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(c)).append('\n');
        }
        String dir = System.getProperty("snapshot.dir");
        if (dir != null) {
            try {
                java.nio.file.Files.createDirectories(java.nio.file.Path.of(dir));
                java.nio.file.Files.writeString(java.nio.file.Path.of(dir, file), json.toString());
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }
        return sb.toString();
    }

    private static boolean hasHover(net.kyori.adventure.text.Component c) {
        if (c.hoverEvent() != null) return true;
        for (var ch : c.children()) if (hasHover(ch)) return true;
        return false;
    }

    @Test
    void killBroadcastHoverAndPassMenu() {
        World w = server.getWorld("world");
        PlayerMock k = server.addPlayer("Kai");
        PlayerMock v = server.addPlayer("Vee");
        server.getScheduler().performTicks(5);
        drain(k);
        for (ItemStack tool : new ItemStack[]{Items.claymoreSd(), Items.frostGrave(), Items.quantumSword()}) {
            k.getInventory().setItemInMainHand(tool);
            v.setHealth(0.0);
            var ev = new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null);
            v.setKiller(k);
            server.getPluginManager().callEvent(ev);
            boolean hover = false;
            net.kyori.adventure.text.Component c;
            StringBuilder sb = new StringBuilder();
            while ((c = k.nextComponentMessage()) != null) { sb.append(Msg.plain(c)).append('\n'); if (hasHover(c)) hover = true; }
            assertTrue(hover, "아이템 이름에 마우스 정보: " + Msg.name(tool) + "\n" + sb);
            assertTrue(sb.toString().contains(Msg.name(tool)), sb.toString());
            v.setHealth(20.0);
        }
        // Shift+F 메뉴에 프리미엄 패스
        k.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerSwapHandItemsEvent(k, new ItemStack(Material.AIR), new ItemStack(Material.AIR)));
        assertTrue(guiOpen(k));
        ItemStack pass = k.getOpenInventory().getTopInventory().getItem(25);
        assertEquals(Material.EXPERIENCE_BOTTLE, pass.getType());
        assertTrue(Msg.name(pass).contains("프리미엄 패스"));
    }

    /** 제단 밖(100,64,100)에서 들어와 보스를 소환하고 때린 상태 */
    private org.bukkit.entity.LivingEntity arenaSetup(PlayerMock admin, PlayerMock p, World w) {
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.teleport(new org.bukkit.Location(w, 500, 64, 500));
        p.teleport(new org.bukkit.Location(w, 100, 64, 100));
        p.teleport(new org.bukkit.Location(w, 3, 100, 3));         // 제단으로 이동 -> 이전 위치 기록
        admin.performCommand("wave boss spawn");
        var boss = findBoss(w);
        hit(p, boss);
        return boss;
    }

    @Test
    void arenaLockAndReturnAfterAllRolled() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("Adm");
        PlayerMock p = server.addPlayer("Pip");
        var boss = arenaSetup(admin, p, w);

        // 전투 중 명령어 / 텔레포트 차단
        var cmd = new org.bukkit.event.player.PlayerCommandPreprocessEvent(p, "/spawn");
        server.getPluginManager().callEvent(cmd);
        assertTrue(cmd.isCancelled(), "명령어 차단");
        var ok = new org.bukkit.event.player.PlayerCommandPreprocessEvent(p, "/루팅");
        server.getPluginManager().callEvent(ok);
        assertFalse(ok.isCancelled(), "/루팅 허용");
        p.teleport(new org.bukkit.Location(w, 300, 64, 300), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.COMMAND);
        assertTrue(p.getLocation().distance(new org.bukkit.Location(w, 3, 100, 3)) < 1, "텔레포트 차단: " + p.getLocation());
        p.teleport(new org.bukkit.Location(w, 300, 64, 300), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.ENDER_PEARL);
        assertTrue(p.getLocation().distance(new org.bukkit.Location(w, 3, 100, 3)) < 1, "진주로 탈출 차단");

        p.getInventory().clear();
        boss.setHealth(0);
        server.getScheduler().performTicks(1);
        assertTrue(guiOpen(p));
        // 창을 닫아도 다시 열림
        p.closeInventory();
        server.getScheduler().performTicks(2);
        assertTrue(guiOpen(p), "닫아도 다시 열림");
        // 분배 중에도 차단
        var cmd2 = new org.bukkit.event.player.PlayerCommandPreprocessEvent(p, "/home");
        server.getPluginManager().callEvent(cmd2);
        assertTrue(cmd2.isCancelled());

        for (int sl : lootSlots(p)) click(p, sl, ClickType.LEFT);   // 전부 굴림
        assertFalse(guiOpen(p), "분배 끝나면 창 닫힘");
        server.getScheduler().performTicks(20 * 8);
        assertTrue(p.getLocation().distance(new org.bukkit.Location(w, 3, 100, 3)) < 1, "10초 전에는 그대로");
        server.getScheduler().performTicks(20 * 4);
        assertEquals(new org.bukkit.Location(w, 100, 64, 100), p.getLocation(), "10초 뒤 이전 위치로");
        // 귀환 후에는 자유
        var cmd3 = new org.bukkit.event.player.PlayerCommandPreprocessEvent(p, "/spawn");
        server.getPluginManager().callEvent(cmd3);
        assertFalse(cmd3.isCancelled());
    }

    @Test
    void returnAfterOneMinuteWithoutRolling() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("Adm2");
        PlayerMock p = server.addPlayer("Quo");
        var boss = arenaSetup(admin, p, w);
        boss.setHealth(0);
        server.getScheduler().performTicks(1);
        assertTrue(guiOpen(p));
        server.getScheduler().performTicks(20 * 31);
        assertFalse(guiOpen(p), "30초 뒤 분배 종료");
        assertTrue(p.getLocation().distance(new org.bukkit.Location(w, 3, 100, 3)) < 1, "1분 전에는 그대로");
        server.getScheduler().performTicks(20 * 31);
        assertEquals(new org.bukkit.Location(w, 100, 64, 100), p.getLocation(), "1분 뒤 이전 위치로");
    }

    @Test
    void fightTimeLimitFiveMinutes() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("Adm3");
        PlayerMock p = server.addPlayer("Ray");
        arenaSetup(admin, p, w);
        for (int i = 0; i < 48; i++) { p.setHealth(20.0); server.getScheduler().performTicks(100); }   // 4분 (보스 공격에 죽지 않게)
        assertFalse(p.isDead());
        assertNotNull(findBoss(w), "4분엔 아직 있음");
        for (int i = 0; i < 13; i++) { p.setHealth(20.0); server.getScheduler().performTicks(100); }
        assertNull(findBoss(w), "5분 뒤 보스 사라짐");
        assertEquals(new org.bukkit.Location(w, 100, 64, 100), p.getLocation(), "이전 위치로");
    }

    private static int tickets(PlayerMock p) {
        int cnt = 0;
        for (ItemStack it : p.getInventory().getContents()) if (Msg.nameIs(it, Items.N_ALTAR_TICKET)) cnt += it.getAmount();
        return cnt;
    }

    private void rightClickTicket(PlayerMock p) {
        ItemStack t = null;
        for (ItemStack it : p.getInventory().getStorageContents()) if (Msg.nameIs(it, Items.N_ALTAR_TICKET)) t = it;
        p.getInventory().setItemInMainHand(t);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
    }

    @Test
    void altarTicketMenuOnly() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmT");
        PlayerMock p = server.addPlayer("Tom");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.teleport(new org.bukkit.Location(w, 500, 64, 500));
        org.bukkit.Location home = new org.bukkit.Location(w, 200, 64, 200);
        p.teleport(home);
        p.getInventory().clear();
        assertTrue(admin.performCommand("wave boss ticket Tom 2"));
        assertEquals(2, tickets(p));

        // 명령어: 메뉴만 열리고 이동 안 함
        assertTrue(p.performCommand("천공의제단"));
        assertTrue(guiOpen(p));
        assertEquals("천공의 제단", title(p));
        assertEquals(home, p.getLocation());
        assertEquals(2, tickets(p));

        // 강림 전: 메뉴에서 클릭해도 거부
        assertNull(findBoss(w));
        assertEquals(Material.BARRIER, p.getOpenInventory().getTopInventory().getItem(13).getType());
        click(p, 13, ClickType.LEFT);
        assertEquals(home, p.getLocation(), "강림 전 거부");
        assertEquals(2, tickets(p), "거부 시 소모 안 됨");
        p.closeInventory();

        // 강림 후: 우클릭 -> 메뉴 -> 클릭 = 이동, 1개 소모
        admin.performCommand("wave boss spawn");
        rightClickTicket(p);
        assertTrue(guiOpen(p), "우클릭은 메뉴만 연다");
        assertEquals(home, p.getLocation());
        assertEquals(2, tickets(p));
        assertEquals(Material.ENDER_EYE, p.getOpenInventory().getTopInventory().getItem(13).getType());
        click(p, 13, ClickType.LEFT);
        assertEquals(new org.bukkit.Location(w, 0.5, 98, 26.5, 180, 0), p.getLocation(), "남쪽 입구 도착");
        assertEquals(1, tickets(p), "1회용: 1개 소모");

        // 관리자도 이동권 없으면 거부
        admin.getInventory().clear();
        assertTrue(admin.performCommand("천공의제단"));
        click(admin, 13, ClickType.LEFT);
        assertEquals(new org.bukkit.Location(w, 500, 64, 500), admin.getLocation(), "관리자도 이동권 필요");

        // 처치 후 귀환 -> 이동권 쓰기 전 위치
        var boss = findBoss(w);
        hit(p, boss);
        boss.setHealth(0);
        server.getScheduler().performTicks(20 * 62);
        assertEquals(home, p.getLocation(), "이동권으로 오기 전 위치로 귀환");
    }

    @Test
    void bossProcsAndRespawnTimer() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmB");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        server.getScheduler().performTicks(40);
        var boss = findBoss(w);
        assertNotNull(boss);
        // 서리 무덤 즉사(15%) · 카오스 반피(10%)는 보스에게 안 걸림
        for (ItemStack weapon : new ItemStack[]{Items.frostGrave(), Items.chaosApocalypse()}) {
            admin.getInventory().setItemInMainHand(weapon);
            for (int i = 0; i < 80; i++) {
                double hp = boss.getHealth();
                var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(admin, boss, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                        org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(admin).withDirectEntity(admin).build(), 5.0);
                server.getPluginManager().callEvent(ev);
                assertTrue(ev.getDamage() < 1000, "즉사 없음");
                assertEquals(hp, boss.getHealth(), 1e-9, "반피 없음");
            }
        }
        // 다음 강림 시각은 저장되어 재시작해도 유지
        boss.remove();
        server.getScheduler().performTicks(40);
        assertNull(findBoss(w));
        long next = plugin.store().global().bossNextSpawn;
        assertTrue(next > System.currentTimeMillis() + 60_000, "처치 · 사라짐 뒤 재등장 대기");
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        assertDoesNotThrow(() -> y.loadFromString(plugin.store().global().toYaml()));
        var re = new kr.wave.core.data.GlobalData();
        re.load(y);
        assertEquals(next, re.bossNextSpawn);
    }

    @Test
    void lethalExtraHitGoesThroughDamage() {
        World w = server.getWorld("world");
        PlayerMock p = server.addPlayer("Thor");
        server.getScheduler().performTicks(5);
        p.getInventory().setItemInMainHand(Items.thunderAxe());
        var z = (org.bukkit.entity.LivingEntity) w.spawnEntity(new org.bukkit.Location(w, 3, 64, 3), org.bukkit.entity.EntityType.ZOMBIE);
        java.util.Set<Double> seen = new java.util.HashSet<>();
        for (int i = 0; i < 150; i++) {
            z.setHealth(2);
            var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, z, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                    org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(p).withDirectEntity(p).build(), 5.0);
            server.getPluginManager().callEvent(ev);
            assertEquals(2, z.getHealth(), 1e-9, "체력을 직접 0 으로 깎지 않음 (토템 · 죽음 막기가 발동하게)");
            seen.add(ev.getDamage());
        }
        assertEquals(2, seen.size(), "발동하면 이번 타격 피해에 고정 피해가 더해짐: " + seen);
    }

    @Test
    void reportTargetCannotInjectTags() {
        PlayerMock admin = server.addPlayer("RepAdm");
        admin.setOp(true);
        PlayerMock p = server.addPlayer("Reporter");
        server.getScheduler().performTicks(5);
        drain(admin);
        assertTrue(p.performCommand("report <click:run_command:/stop>Bad 욕설"));
        String got = drain(admin);
        assertTrue(got.contains("<click:run_command:/stop>Bad"), "대상 이름은 글자 그대로: " + got);
    }

    @Test
    void bossDescendsWithoutPlayersNearby() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmS");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.teleport(new org.bukkit.Location(w, 900, 64, 900));   // 제단 근처에 아무도 없음
        server.getScheduler().performTicks(40);
        assertNotNull(findBoss(w), "시간이 되면 아무도 없어도 강림");
    }

    @Test
    void skyWorldBlocksAllCommands() {
        World sky = server.addSimpleWorld("sky");
        PlayerMock p = server.addPlayer("Sky1");
        PlayerMock op = server.addPlayer("SkyOp");
        op.setOp(true);
        server.getScheduler().performTicks(10);
        p.teleport(new org.bukkit.Location(sky, 0, 100, 0));
        op.teleport(new org.bukkit.Location(sky, 0, 100, 0));
        for (String c : new String[]{"/spawn", "/home", "/msg a b", "/tpa x", "/essentials:spawn", "/메뉴"}) {
            var e = new org.bukkit.event.player.PlayerCommandPreprocessEvent(p, c);
            server.getPluginManager().callEvent(e);
            assertTrue(e.isCancelled(), "천공 월드 명령어 차단: " + c);
        }
        var opCmd = new org.bukkit.event.player.PlayerCommandPreprocessEvent(op, "/wave boss info");
        server.getPluginManager().callEvent(opCmd);
        assertFalse(opCmd.isCancelled(), "관리자 예외");
        // 다른 월드에서는 정상
        PlayerMock q = server.addPlayer("Ground");
        server.getScheduler().performTicks(5);
        q.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0));
        var e = new org.bukkit.event.player.PlayerCommandPreprocessEvent(q, "/spawn");
        server.getPluginManager().callEvent(e);
        assertFalse(e.isCancelled());
    }

    private static String allText(org.bukkit.inventory.Inventory inv) {
        StringBuilder sb = new StringBuilder();
        for (ItemStack it : inv.getContents()) {
            if (it == null || !it.hasItemMeta()) continue;
            sb.append(Msg.name(it)).append('\n');
            if (it.getItemMeta().lore() != null) for (var l : it.getItemMeta().lore()) sb.append(Msg.plain(l)).append('\n');
        }
        return sb.toString();
    }

    @Test
    void altarMenuLayoutAndLootList() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmL");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.teleport(new org.bukkit.Location(w, 500, 64, 500));
        assertTrue(admin.performCommand("천공의제단"));
        var inv = admin.getOpenInventory().getTopInventory();
        assertEquals(36, inv.getSize(), "4줄");
        assertEquals(Material.BARRIER, inv.getItem(31).getType(), "닫기 버튼 맨 아래 가운데");
        for (int i = 27; i < 36; i++) if (i != 31) assertEquals(Gui.FILLER, inv.getItem(i).getType(), "아래 줄은 닫기만");
        assertEquals(Material.CHEST, inv.getItem(15).getType());
        String t = allText(inv);
        assertFalse(t.contains("%") || t.contains("확률"), t);

        click(admin, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("천공의 전리품 목록", title(admin));
        var li = admin.getOpenInventory().getTopInventory();
        String lt = allText(li);
        assertFalse(lt.contains("%") || lt.contains("확률"), lt);
        assertTrue(Msg.nameIs(li.getItem(4), Items.N_CLAYMORE_SD));
        assertTrue(lt.contains("수량"), lt);
        int n = 0;
        for (ItemStack it : li.getContents()) if (it != null && it.getType() != Gui.FILLER && it.getType() != Material.OAK_DOOR && it.getType() != Material.BARRIER) n++;
        assertEquals(14, n, "기본 13종 + 클레이모어");
        // 뒤로 가기 -> 천공의 제단
        int back = li.getSize() - 9 + 3;
        assertEquals(Material.OAK_DOOR, li.getItem(back).getType());
        click(admin, back, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("천공의 제단", title(admin));
    }

    @Test
    void mainMenuHasDailyShopAndAltar() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmM");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.teleport(new org.bukkit.Location(w, 500, 64, 500));
        admin.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerSwapHandItemsEvent(admin, new ItemStack(Material.AIR), new ItemStack(Material.AIR)));
        var inv = admin.getOpenInventory().getTopInventory();
        assertEquals(Material.GOLD_NUGGET, inv.getItem(26).getType());
        assertTrue(Msg.name(inv.getItem(26)).contains("일일 상점"));
        assertEquals(Material.END_CRYSTAL, inv.getItem(30).getType());
        assertTrue(allText(inv).contains("다음 강림까지"), allText(inv));
        // 천공의 제단 -> 뒤로 가기 -> 서버 메뉴
        click(admin, 30, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("천공의 제단", title(admin));
        var ai = admin.getOpenInventory().getTopInventory();
        assertEquals(Material.OAK_DOOR, ai.getItem(30).getType());
        assertEquals(Material.BARRIER, ai.getItem(31).getType());
        // 전리품 목록 -> 뒤로 -> 제단(뒤로 버튼 유지)
        click(admin, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        var li = admin.getOpenInventory().getTopInventory();
        click(admin, li.getSize() - 6, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("천공의 제단", title(admin));
        assertEquals(Material.OAK_DOOR, admin.getOpenInventory().getTopInventory().getItem(30).getType());
        click(admin, 30, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("서버 메뉴", title(admin));
        // 버튼 클릭 소리
        admin.assertSoundHeard("ui.button.click");
    }

    @Test
    void skyWorldBlocksMenuElytraPearl() {
        World sky = server.addSimpleWorld("sky");
        PlayerMock p = server.addPlayer("Sky2");
        PlayerMock op = server.addPlayer("SkyOp2");
        op.setOp(true);
        server.getScheduler().performTicks(10);
        org.bukkit.Location in = new org.bukkit.Location(sky, 0, 100, 0);
        p.teleport(in);
        op.teleport(in);

        // Shift+F 메뉴 차단
        p.closeInventory();
        p.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerSwapHandItemsEvent(p, new ItemStack(Material.AIR), new ItemStack(Material.AIR)));
        server.getScheduler().performTicks(2);
        assertFalse(guiOpen(p), "제단에서 Shift+F 메뉴 차단");
        // 관리자는 가능
        op.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerSwapHandItemsEvent(op, new ItemStack(Material.AIR), new ItemStack(Material.AIR)));
        assertTrue(guiOpen(op));

        // 엔더 진주 사용 차단
        ItemStack pearl = new ItemStack(Material.ENDER_PEARL, 16);
        p.getInventory().setItemInMainHand(pearl);
        var use = new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, pearl, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND);
        server.getPluginManager().callEvent(use);
        assertEquals(org.bukkit.event.Event.Result.DENY, use.useItemInHand(), "진주 사용 차단");
        // 진주/플러그인 이동 차단 (제단 안쪽으로도, 밖으로도)
        p.teleport(new org.bukkit.Location(sky, 5, 100, 5), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.ENDER_PEARL);
        assertEquals(in, p.getLocation());
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
        assertEquals(in, p.getLocation(), "보스가 없어도 천공 월드 밖으로 이동 불가");

        // 겉날개 차단
        var glide = new org.bukkit.event.entity.EntityToggleGlideEvent(p, true);
        server.getPluginManager().callEvent(glide);
        assertTrue(glide.isCancelled(), "겉날개 차단");
        var glideOp = new org.bukkit.event.entity.EntityToggleGlideEvent(op, true);
        server.getPluginManager().callEvent(glideOp);
        assertFalse(glideOp.isCancelled());

        // 후렴과
        var chorus = new org.bukkit.event.player.PlayerItemConsumeEvent(p, new ItemStack(Material.CHORUS_FRUIT), org.bukkit.inventory.EquipmentSlot.HAND);
        server.getPluginManager().callEvent(chorus);
        assertTrue(chorus.isCancelled());
    }

    @Test
    void fightTimerPausesWhenAltarEmpty() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmP");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.performCommand("wave boss spawn");
        admin.teleport(new org.bukkit.Location(w, 900, 64, 900));   // 아무도 없음
        server.getScheduler().performTicks(20 * 60 * 7);
        assertNotNull(findBoss(w), "아무도 없으면 5분이 흐르지 않음");
        // 들어오면 그때부터 5분
        PlayerMock p = server.addPlayer("Pau");
        server.getScheduler().performTicks(5);
        p.teleport(new org.bukkit.Location(w, 100, 64, 100));
        p.teleport(new org.bukkit.Location(w, 3, 100, 3));
        for (int i = 0; i < 61; i++) { p.setHealth(20.0); server.getScheduler().performTicks(100); }
        assertNull(findBoss(w), "들어온 뒤 5분이 지나면 사라짐");
    }

    @Test
    void claymoreSplashBlindSlowDamage() {
        World w = server.getWorld("world");
        PlayerMock a = server.addPlayer("Atk");
        PlayerMock v = server.addPlayer("Vic");
        PlayerMock near = server.addPlayer("Near");
        PlayerMock far = server.addPlayer("Far");
        server.getScheduler().performTicks(5);
        a.teleport(new org.bukkit.Location(w, 0, 64, 0));
        v.teleport(new org.bukkit.Location(w, 2, 64, 0));
        near.teleport(new org.bukkit.Location(w, 4, 64, 1));   // 피격자에게서 약 2.2칸
        far.teleport(new org.bukkit.Location(w, 20, 64, 0));
        var zombie = w.spawn(new org.bukkit.Location(w, 2, 64, 2), org.bukkit.entity.Zombie.class);
        for (PlayerMock pm : new PlayerMock[]{v, near, far}) pm.setHealth(20.0);
        double zHp = zombie.getHealth();
        a.getInventory().setItemInMainHand(Items.claymoreSd());
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(a, v, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(a).withDirectEntity(a).build(), 5.0);
        server.getPluginManager().callEvent(ev);
        for (org.bukkit.entity.LivingEntity le : new org.bukkit.entity.LivingEntity[]{near, zombie}) {
            assertTrue(le.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS), "실명: " + le.getName());
            assertTrue(le.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS), "구속: " + le.getName());
        }
        assertEquals(17.0, near.getHealth(), 0.01, "약간의 피해 (3)");
        assertEquals(zHp - 3, zombie.getHealth(), 0.01);
        assertFalse(far.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS), "범위 밖");
        assertEquals(20.0, far.getHealth(), 0.01);
        assertFalse(a.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS), "공격자 제외");
    }

    @Test
    void endGatewayAbilities() throws Exception {
        World w = server.getWorld("world");
        PlayerMock a = server.addPlayer("Gate");
        PlayerMock v = server.addPlayer("GateVic");
        server.getScheduler().performTicks(5);
        a.teleport(new org.bukkit.Location(w, 0, 64, 0));
        v.teleport(new org.bukkit.Location(w, 2, 64, 0));
        ItemStack g = Items.endGateway();
        assertTrue(kr.wave.core.module.WeaponModule.isKeepOnDeath(g), "드롭 방지");
        assertTrue(Items.isSeasonKeep(g), "시즌이 지나도 유지");
        assertEquals(7, g.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.SHARPNESS));
        a.getInventory().setItemInMainHand(g);
        // Shift + 우클릭: 밀쳐내기 + 어둠, 두 번째는 쿨타임
        a.setSneaking(true);
        java.util.function.Supplier<org.bukkit.event.player.PlayerInteractEvent> rc = () -> new org.bukkit.event.player.PlayerInteractEvent(a, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, g, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND);
        server.getPluginManager().callEvent(rc.get());
        assertTrue(v.hasPotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS), "어둠");
        v.removePotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS);
        server.getPluginManager().callEvent(rc.get());
        assertFalse(v.hasPotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS), "쿨타임 45초");
        // 우클릭: 돌진
        a.setSneaking(false);
        a.setVelocity(new org.bukkit.util.Vector());
        server.getPluginManager().callEvent(rc.get());
        assertTrue(a.getVelocity().length() > 1, "돌진");
        // 드래곤 브레스: 확률 100%로 두고 타격
        plugin.getConfig().set("weapons.end-gateway.breath-chance", 1.0);
        v.setHealth(20.0);
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(a, v, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(a).withDirectEntity(a).build(), 0.0);
        server.getPluginManager().callEvent(ev);
        server.getScheduler().performTicks(65);
        assertTrue(v.getHealth() < 20.0, "장판 피해: " + v.getHealth());
        plugin.getConfig().set("weapons.end-gateway.breath-chance", null);
        // 플레이어 처치 시 무적 (인벤토리에 있기만 해도), 쿨타임 30초
        a.getInventory().setItemInMainHand(null);
        a.getInventory().setItem(20, g);
        var wm = plugin.module(kr.wave.core.module.WeaponModule.class);
        var guard = kr.wave.core.module.WeaponModule.class.getDeclaredMethod("gatewayGuard", org.bukkit.entity.Player.class);
        guard.setAccessible(true);
        guard.invoke(wm, a);
        var hurt = new org.bukkit.event.entity.EntityDamageEvent(a, org.bukkit.event.entity.EntityDamageEvent.DamageCause.LAVA,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.LAVA).build(), 5.0);
        server.getPluginManager().callEvent(hurt);
        assertTrue(hurt.isCancelled(), "무적");
        // 쿨타임 없음: 다시 처치하면 다시 5초 무적
        var until = kr.wave.core.module.WeaponModule.class.getDeclaredField("gateGuardUntil");
        until.setAccessible(true);
        ((java.util.Map<?, ?>) until.get(wm)).clear();
        guard.invoke(wm, a);
        var hurt2 = new org.bukkit.event.entity.EntityDamageEvent(a, org.bukkit.event.entity.EntityDamageEvent.DamageCause.LAVA,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.LAVA).build(), 5.0);
        server.getPluginManager().callEvent(hurt2);
        assertTrue(hurt2.isCancelled(), "연속 처치도 무적");
    }

    @Test
    void jobs() {
        PlayerMock p = server.addPlayer();
        var job = plugin.module(kr.wave.core.module.JobModule.class);
        job.roll = () -> 0.0;   // 확률 효과 항상 발동
        PlayerData d = plugin.store().get(p);
        assertEquals(1, kr.wave.core.module.JobModule.level(0));
        assertEquals(2, kr.wave.core.module.JobModule.level(kr.wave.core.module.JobModule.need(1)));
        // 채광: 자연 광석은 경험치 + 조각, 직접 설치한 광석은 무시
        World w = server.getWorld("world");
        Block b = w.getBlockAt(0, 10, 0);
        b.setType(Material.COAL_ORE);
        server.getPluginManager().callEvent(new BlockBreakEvent(b, p));
        assertEquals(2, d.stat("job_mine"));
        assertEquals(1, w.getEntitiesByClass(org.bukkit.entity.Item.class).stream().filter(i -> Items.isStoneShard(i.getItemStack())).count());
        Block c = w.getBlockAt(1, 10, 0);
        c.setType(Material.COAL_ORE);
        server.getPluginManager().callEvent(new org.bukkit.event.block.BlockPlaceEvent(c, c.getState(), w.getBlockAt(1, 9, 0), new ItemStack(Material.COAL_ORE), p, true, org.bukkit.inventory.EquipmentSlot.HAND));
        server.getPluginManager().callEvent(new BlockBreakEvent(c, p));
        assertEquals(2, d.stat("job_mine"), "설치한 광석은 경험치 없음");
        // 농사: 다 자란 작물만
        Block f = w.getBlockAt(2, 10, 0);
        f.setType(Material.WHEAT);
        server.getPluginManager().callEvent(new BlockBreakEvent(f, p));
        assertEquals(0, d.stat("job_farm"), "덜 자란 작물은 무시");
        org.bukkit.block.data.Ageable a = (org.bukkit.block.data.Ageable) f.getBlockData();
        a.setAge(a.getMaximumAge());
        f.setBlockData(a);
        server.getPluginManager().callEvent(new BlockBreakEvent(f, p));
        assertEquals(2, d.stat("job_farm"));
        // 30레벨: 보상 + 칭호
        long money0 = d.money;
        long total = 0;
        for (int lv = 1; lv < 30; lv++) total += kr.wave.core.module.JobModule.need(lv);
        job.add(p, kr.wave.core.module.JobModule.Job.FISH, total);
        assertEquals(30, job.level(p, kr.wave.core.module.JobModule.Job.FISH));
        assertEquals(money0 + 140_000, d.money, "10 · 20 · 30레벨 보상");
        assertTrue(d.titles.contains("job_fish"));
        assertNotNull(kr.wave.core.module.MenuModule.titlePrefix("job_fish"));
        // 조각 9개 → 강화석 1개 (남은 조각은 그대로)
        p.getInventory().clear();
        p.getInventory().addItem(Items.stoneShard().asQuantity(20));
        assertEquals(2, job.exchange(p));
        int shards = 0, stones = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (Items.isStoneShard(it)) shards += it.getAmount();
            if (Items.isEnhanceStone(it)) stones += it.getAmount();
        }
        assertEquals(2, shards);
        assertEquals(2, stones);
        assertTrue(p.performCommand("직업"));
        assertEquals("전문 직업", title(p));
    }

    @Test
    void raid() {
        PlayerMock a = server.addPlayer(), b = server.addPlayer();
        var raid = plugin.module(kr.wave.core.module.RaidModule.class);
        assertTrue(raid.start(a).contains("장소"), "경기장 미설정");
        World w = server.getWorld("world");
        plugin.store().global().setWarp("raid", new org.bukkit.Location(w, 100, 10, 100));
        assertTrue(raid.start(a).contains("팀원"), "기본 최소 2명");
        plugin.getConfig().set("raid.min-players", 1);
        PlayerData d = plugin.store().get(a);
        long money0 = d.money;
        assertNull(raid.start(a));
        assertEquals(100, a.getLocation().getBlockX());
        assertTrue(raid.start(b).contains("도전 중"), "한 번에 한 파티");
        // 1~3웨이브 → 중간 보스 → 최종 보스
        for (int st = 0; st < 5; st++) {
            raid.secondTick();
            assertTrue(raid.mobCount() > 0, "단계 " + st);
            raid.killAll();
        }
        raid.secondTick();
        assertFalse(raid.running());
        assertEquals(money0 + 30_000, d.money);
        assertEquals(1, d.stat("raid"));
        int stones = 0;
        for (ItemStack it : a.getInventory().getStorageContents()) if (Items.isEnhanceStone(it)) stones += it.getAmount();
        assertEquals(3, stones);
        // 두 번째: 사망 → 실패, 몹 정리, 아이템 유지
        a.getInventory().addItem(new ItemStack(Material.DIAMOND, 5));
        assertNull(raid.start(a));
        raid.secondTick();
        assertTrue(raid.mobCount() > 0);
        var ev = new org.bukkit.event.entity.PlayerDeathEvent(a, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(),
                new java.util.ArrayList<>(java.util.List.of(new ItemStack(Material.DIAMOND, 5))), 10, null);
        server.getPluginManager().callEvent(ev);
        assertTrue(ev.getKeepInventory() && ev.getDrops().isEmpty(), "레이드 안에서 죽어도 아이템 유지");
        raid.secondTick();
        assertFalse(raid.running());
        assertEquals(0, w.getLivingEntities().stream().filter(e -> !(e instanceof org.bukkit.entity.Player) && e.isValid()).count(), "남은 몹 제거");
        // 하루 2회
        assertTrue(raid.start(a).contains("입장 횟수"));
        // 서버 메뉴에 레이드 · 직업 버튼
        assertTrue(a.performCommand("메뉴"));
        String menu = allText(a.getOpenInventory().getTopInventory());
        assertTrue(menu.contains("심연의 균열") && menu.contains("오늘 남은 입장 : 0회"), menu);
        assertTrue(menu.contains("전문 직업"));
    }

    @Test
    void crateSpecials() throws Exception {
        // 상자 기본 파일의 Special 은 모두 서버 아이템이어야 함 (오타면 미리보기 아이템이 지급됨)
        for (String n : new String[]{"Sealedp", "TheRuiner", "chronos", "TheEchoesOfNatural", "combat", "enderpearl", "CatastropheOfChaos"}) {
            var y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(plugin.getResource("crates/" + n + ".yml"), java.nio.charset.StandardCharsets.UTF_8));
            var prizes = y.getConfigurationSection("Crate.Prizes");
            assertNotNull(prizes, n);
            for (String k : prizes.getKeys(false)) {
                String sp = prizes.getString(k + ".Special");
                if (sp != null) assertNotNull(Items.special(sp), n + " " + k + " " + sp);
            }
        }
        assertEquals(Msg.name(Items.sealedSword()), Msg.name(Items.special("sealed_sword")));
        assertEquals(Msg.name(Items.chronos(0)), Msg.name(Items.special("chronos")));
    }

    @Test
    void starforceArrowColor() throws Exception {
        var w = kr.wave.core.module.StarforceModule.class.getDeclaredMethod("write", ItemStack.class, int.class, boolean.class, int.class);
        w.setAccessible(true);
        for (ItemStack it : new ItemStack[]{Items.natureBoots(), Items.chaosHelmet()}) {
            var want = it.lore().stream().filter(c -> Msg.plain(c).startsWith(">>")).findFirst().orElseThrow();
            w.invoke(null, it, 12, false, 0);
            var stat = it.lore().stream().filter(c -> Msg.plain(c).startsWith(">> 방어")).findFirst().orElseThrow();
            String a = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().serialize(want);
            String b = net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().serialize(stat);
            assertEquals(a.substring(0, a.indexOf(">>")), b.substring(0, b.indexOf(">>")), "특성란 화살표와 같은 색");
        }
        // 특성란이 없는 일반 장비는 회색
        ItemStack v = new ItemStack(Material.DIAMOND_SWORD);
        w.invoke(null, v, 3, false, 0);
        assertTrue(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().serialize(v.lore().get(v.lore().size() - 1)).startsWith("§8§l>>"));
        // Fate's Call: 상자 Special 로 지급
        ItemStack f = Items.special("fates_call");
        assertEquals("[✦] [Special] Fate's Call", Msg.name(f));
        assertEquals(3, ((org.bukkit.inventory.meta.PotionMeta) f.getItemMeta()).getCustomEffects().size());
    }

    @Test
    void endRush() {
        PlayerMock a = server.addPlayer(), b = server.addPlayer();
        var er = plugin.module(kr.wave.core.module.EndRushModule.class);
        er.hit(a, 50);
        assertFalse(er.egg(a), "시작 전에는 우승 없음");
        assertTrue(er.start());
        assertFalse(er.start());
        er.hit(a, 30);
        er.hit(b, 80);
        long ma = plugin.store().get(a).money, mb = plugin.store().get(b).money;
        er.finish();
        assertTrue(er.running(), "알을 주울 때까지 진행");
        assertEquals(mb + 20_000, plugin.store().get(b).money, "피해를 준 모두 참가 보상");
        assertEquals(ma + 20_000, plugin.store().get(a).money);
        assertFalse(plugin.store().get(b).mailbox.stream().anyMatch(i -> Msg.name(i).equals(Items.N_GATEWAY)), "피해 1위여도 게이트웨이 없음");
        // 드래곤 알을 처음 주운 사람이 우승 (피해가 적어도)
        var egg = a.getWorld().dropItem(a.getLocation(), new ItemStack(Material.DRAGON_EGG));
        server.getPluginManager().callEvent(new org.bukkit.event.entity.EntityPickupItemEvent(a, egg, 0));
        assertFalse(er.running(), "드래곤 처치 + 알 → 종료");
        assertTrue(plugin.store().get(a).mailbox.stream().anyMatch(i -> Msg.name(i).equals(Items.N_GATEWAY)), "알을 주운 사람이 엔드 게이트웨이");
        assertEquals(1, plugin.store().get(a).stat("endrush_win"));
        assertFalse(er.egg(b), "두 번째는 없음");
        // 알을 먼저 주우면 드래곤이 죽을 때 종료
        assertTrue(er.start());
        assertTrue(er.egg(b));
        assertFalse(er.egg(a));
        assertTrue(er.running());
        er.finish();
        assertFalse(er.running());
        assertEquals(1, plugin.store().get(b).stat("endrush_win"));
    }

    @Test
    void starforcePityAndHotTime() throws Exception {
        var SF = kr.wave.core.module.StarforceModule.class;
        var sf = plugin.module(SF);
        PlayerMock p = server.addPlayer("Pity");
        server.getScheduler().performTicks(5);
        plugin.store().get(p).money = 100_000_000;
        var rollF = SF.getDeclaredField("roll");
        rollF.setAccessible(true);
        var enhance = SF.getDeclaredMethod("enhance", org.bukkit.entity.Player.class);
        enhance.setAccessible(true);
        var setFails = SF.getDeclaredMethod("setFails", ItemStack.class, int.class);
        setFails.setAccessible(true);
        var write = SF.getDeclaredMethod("write", ItemStack.class, int.class, boolean.class, int.class);
        write.setAccessible(true);
        p.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        rollF.set(sf, (java.util.function.DoubleSupplier) () -> 0.99);
        enhance.invoke(sf, p);
        ItemStack h = p.getInventory().getItemInMainHand();
        assertEquals(1, SF.getMethod("fails", ItemStack.class).invoke(null, h), "실패 1회");
        assertEquals(72, sf.odds(h, 0)[0], "70 + 실패 누적 2");
        var ht = plugin.module(kr.wave.core.module.HotTimeModule.class);
        while (p.nextMessage() != null) { }
        ht.start(60_000, 2);
        assertEquals(82, sf.odds(h, 0)[0], "+ 핫타임 10");
        String applied = "";
        for (String m; (m = p.nextMessage()) != null; ) if (m.contains("적용")) applied = Msg.plainOf(m);
        assertEquals(1, applied.split("스타포스 성공", -1).length - 1, "공지에 한 번만: " + applied);
        ht.end(true);
        setFails.invoke(null, h, 14);
        assertEquals(90, sf.odds(h, 0)[0], "실패 누적은 최대 +20");
        setFails.invoke(null, h, 15);
        assertArrayEquals(new int[]{100, 0}, sf.odds(h, 14), "천장 15회: 100%, 파괴 없음");
        // 성공하면 초기화
        rollF.set(sf, (java.util.function.DoubleSupplier) () -> 0.0);
        enhance.invoke(sf, p);
        h = p.getInventory().getItemInMainHand();
        assertEquals(1, kr.wave.core.module.StarforceModule.stars(h));
        assertEquals(0, SF.getMethod("fails", ItemStack.class).invoke(null, h));
        // ★14 + 실패 누적 20: 성공 34%, 파괴 칸은 그 뒤 5% (34~39)
        write.invoke(null, h, 14, false, 0);
        setFails.invoke(null, h, 10);
        assertArrayEquals(new int[]{34, 5}, sf.odds(h, 14));
        p.getInventory().addItem(Items.enhanceStone().asQuantity(64));
        rollF.set(sf, (java.util.function.DoubleSupplier) () -> 0.36);
        enhance.invoke(sf, p);
        h = p.getInventory().getItemInMainHand();
        assertTrue(kr.wave.core.module.StarforceModule.broken(h), "파괴 칸이 성공 칸 뒤로 밀림");
        assertEquals(11, SF.getMethod("fails", ItemStack.class).invoke(null, h), "파괴도 실패 누적 +1");
        // 찬스 타임 성공은 누적 유지
        write.invoke(null, h, 11, false, 2);
        rollF.set(sf, (java.util.function.DoubleSupplier) () -> 0.99);
        enhance.invoke(sf, p);
        h = p.getInventory().getItemInMainHand();
        assertEquals(12, kr.wave.core.module.StarforceModule.stars(h));
        assertEquals(11, SF.getMethod("fails", ItemStack.class).invoke(null, h), "찬스 타임 성공은 누적 유지");
        // 성공 100%면 파괴 없음
        write.invoke(null, h, 14, false, 0);
        ht.start(60_000, 2);
        p.getInventory().setItemInMainHand(h);
        assertTrue(sf.odds(h, 14)[0] + sf.odds(h, 14)[1] <= 100);
        ht.end(true);
        assertTrue(p.performCommand("강화"));
    }

    @Test
    void dismantle() throws Exception {
        var SF = kr.wave.core.module.StarforceModule.class;
        var sf = plugin.module(SF);
        PlayerMock p = server.addPlayer("Dis");
        server.getScheduler().performTicks(5);
        var write = SF.getDeclaredMethod("write", ItemStack.class, int.class, boolean.class, int.class);
        write.setAccessible(true);
        assertEquals(1, sf.shards(new ItemStack(Material.DIAMOND_SWORD)));
        assertEquals(2, sf.shards(new ItemStack(Material.NETHERITE_CHESTPLATE)));
        assertEquals(4, sf.shards(Items.quantumSword()), "Epic");
        assertEquals(9, sf.shards(Items.sealedSword()), "Legendary");
        assertEquals(18, sf.shards(Items.chaosApocalypse()), "스페셜");
        ItemStack s5 = new ItemStack(Material.NETHERITE_SWORD);
        write.invoke(null, s5, 5, false, 0);
        assertEquals(7, sf.shards(s5), "★5 → +5");
        for (ItemStack no : new ItemStack[]{Items.endGateway(), Items.frostGrave(), Items.claymoreSd(), new ItemStack(Material.IRON_SWORD), new ItemStack(Material.DIRT)})
            assertNotNull(SF.getMethod("dismantleDeny", ItemStack.class).invoke(null, no), "분해 불가: " + Msg.name(no) + " " + no.getType());
        // 두 번 눌러야 분해
        p.getInventory().setItemInMainHand(s5);
        assertTrue(p.performCommand("분해"));
        assertTrue(title(p).contains("장비 분해"), title(p));
        click(p, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals(Material.NETHERITE_SWORD, p.getInventory().getItemInMainHand().getType(), "한 번은 확인만");
        assertEquals(Material.RED_CONCRETE, p.getOpenInventory().getTopInventory().getItem(15).getType(), "확인 버튼");
        click(p, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertFalse(java.util.Arrays.stream(p.getInventory().getContents()).anyMatch(i -> i != null && i.getType() == Material.NETHERITE_SWORD), "분해됨");
        int shards = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (Items.isStoneShard(it)) shards += it.getAmount();
        assertEquals(7, shards);
        // 교환 버튼: 9개 이상이면 강화석
        p.getInventory().addItem(Items.stoneShard().asQuantity(2));
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(java.util.Arrays.stream(p.getInventory().getStorageContents()).anyMatch(Items::isEnhanceStone), "조각 9개 → 강화석");
        // 강화 창의 분해 버튼
        p.closeInventory();
        assertTrue(p.performCommand("강화"));
        click(p, 36, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(title(p).contains("장비 분해"), title(p));
    }

    @Test
    void teamLevel() throws Exception {
        var TM = kr.wave.core.module.TeamModule.class;
        assertEquals(1, kr.wave.core.module.TeamModule.level(0));
        assertEquals(2, kr.wave.core.module.TeamModule.level(20_000));
        assertEquals(3, kr.wave.core.module.TeamModule.level(60_000));
        assertEquals(10, kr.wave.core.module.TeamModule.level(10_000_000), "최대 10");
        PlayerMock p = server.addPlayer("TeamLv");
        server.getScheduler().performTicks(5);
        var t = new kr.wave.core.data.GlobalData.Team();
        t.id = "lvteam";
        t.display = "레벨팀";
        t.members.put(p.getUniqueId(), "마스터");
        t.exp = 59_990;   // Lv.2, 10 모자람
        plugin.store().global().teams.put(t.id, t);
        var gain = kr.wave.core.module.LevelModule.class.getDeclaredMethod("gain", org.bukkit.entity.Player.class, long.class, long.class, String.class);
        gain.setAccessible(true);
        var d = plugin.store().get(p);
        d.level = 30;   // 레벨업 없이 경험치만 보려고
        d.exp = 0;
        gain.invoke(plugin.module(kr.wave.core.module.LevelModule.class), p, 1000L, 1000L, "테스트");
        assertEquals(60_990, t.exp, "팀 경험치는 보너스 전 값만큼");
        assertEquals(3, kr.wave.core.module.TeamModule.level(t.exp), "Lv.3");
        assertEquals(1020, d.exp, "Lv.2 보너스 +2% 적용 (오르기 전 레벨 기준)");
        // 저장 · 불러오기
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        y.loadFromString(plugin.store().global().toYaml());
        var g2 = new kr.wave.core.data.GlobalData();
        g2.load(y);
        assertEquals(60_990, g2.teams.get("lvteam").exp);
        assertTrue(p.performCommand("팀 정보"));
    }

    @Test
    void potentialCube() throws Exception {
        var pm = plugin.module(kr.wave.core.module.PotentialModule.class);
        PlayerMock p = server.addPlayer("Cube");
        server.getScheduler().performTicks(5);
        ItemStack sword = Items.sealedSword();
        p.getInventory().setItemInMainHand(sword);
        assertTrue(p.performCommand("잠재능력"));
        assertTrue(title(p).contains("잠재능력"), title(p));
        click(p, 15, ClickType.LEFT);   // 큐브 없음
        server.getScheduler().performTicks(2);
        assertEquals(-1, kr.wave.core.module.PotentialModule.tier(p.getInventory().getItemInMainHand()));
        p.getInventory().addItem(Items.cube().asQuantity(3));
        pm.roll = () -> 0.0;   // 등급 상승 · 첫 능력
        click(p, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        ItemStack h = p.getInventory().getItemInMainHand();
        assertEquals(0, kr.wave.core.module.PotentialModule.tier(h), "처음엔 레어");
        assertEquals(2, java.util.Arrays.stream(p.getInventory().getStorageContents()).filter(Items::isCube).mapToInt(ItemStack::getAmount).sum(), "큐브 1개 사용");
        var mods = h.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ATTACK_DAMAGE);
        assertTrue(mods != null && mods.stream().anyMatch(m -> m.getKey().getKey().equals("pot_0") && m.getAmount() == 0.5), String.valueOf(mods));
        click(p, 15, ClickType.LEFT);   // 0.0 → 에픽으로 상승, 2줄
        server.getScheduler().performTicks(2);
        h = p.getInventory().getItemInMainHand();
        assertEquals(1, kr.wave.core.module.PotentialModule.tier(h));
        var lr = h.getItemMeta().lore().stream().map(Msg::plain).toList();
        int at = lr.indexOf("잠재능력 [에픽]");
        assertTrue(at > 0, String.valueOf(lr));
        assertEquals("공격력 +1", lr.get(at + 1).replace(">> ", ""), String.valueOf(lr));
        assertTrue(lr.get(lr.size() - 1).contains("시즌이 지나도"), "시즌 유지 안내는 맨 아래");
        // 스타포스 강화 후에도 · 접속 갱신 후에도 잠재능력 유지, 블록 하나씩
        var write = kr.wave.core.module.StarforceModule.class.getDeclaredMethod("write", ItemStack.class, int.class, boolean.class, int.class);
        write.setAccessible(true);
        write.invoke(null, h, 3, false, 0);
        plugin.module(kr.wave.core.module.WeaponModule.class).refresh(h);
        lr = h.getItemMeta().lore().stream().map(Msg::plain).toList();
        assertEquals(1, lr.stream().filter(l -> l.startsWith("잠재능력 [")).count(), String.valueOf(lr));
        assertEquals(1, lr.stream().filter(l -> l.startsWith("스타포스 +")).count(), String.valueOf(lr));
        assertTrue(lr.indexOf("스타포스 +3") < lr.indexOf("잠재능력 [에픽]"), "스타포스 아래에 잠재능력");
        assertTrue(lr.get(lr.size() - 1).contains("시즌이 지나도"));
        assertEquals(1, kr.wave.core.module.PotentialModule.tier(h));
        // 잠재능력 화살표 = 특성 설명 화살표 색 (스타포스 줄과 같음)
        var arrowM = kr.wave.core.module.StarforceModule.class.getDeclaredMethod("arrow", java.util.List.class);
        arrowM.setAccessible(true);
        var cl = h.getItemMeta().lore();
        int pi = lr.indexOf("잠재능력 [에픽]");
        String desc = (String) arrowM.invoke(null, Items.sealedSword().getItemMeta().lore());
        assertTrue(desc.startsWith("<color:#"), desc);
        assertEquals(desc, arrowM.invoke(null, java.util.List.of(cl.get(pi + 1))), "잠재능력 줄 화살표 색");
        assertTrue(h.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ATTACK_DAMAGE).stream().anyMatch(m -> m.getKey().getKey().equals("pot_0")), "속성도 유지");
        // 다시 뽑으면 이전 속성은 지워짐, 방어구는 방어구 능력만
        ItemStack chest = new ItemStack(Material.DIAMOND_CHESTPLATE);
        p.getInventory().setItemInMainHand(chest);
        pm.roll = () -> 0.99;
        pm.open(p);
        click(p, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        h = p.getInventory().getItemInMainHand();
        assertEquals(0, kr.wave.core.module.PotentialModule.tier(h));
        assertNull(h.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ATTACK_DAMAGE), "방어구엔 공격력 없음");
        assertEquals("cube", Items.special("cube") != null ? "cube" : null);
        // 무기 레전더리: 공격력 · 공격 속도 2줄만, 예전 최대 체력 능력은 다시 뽑으면 지워짐
        ItemStack ws = new ItemStack(Material.DIAMOND_SWORD);
        var meta = ws.getItemMeta();
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.MAX_HEALTH, new org.bukkit.attribute.AttributeModifier(new org.bukkit.NamespacedKey("wavecore", "pot_2"), 4,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER, org.bukkit.inventory.EquipmentSlotGroup.MAINHAND));
        meta.getPersistentDataContainer().set(kr.wave.core.module.PotentialModule.KEY, org.bukkit.persistence.PersistentDataType.STRING, "3;atk;aspd;hp");
        ws.setItemMeta(meta);
        p.getInventory().setItemInMainHand(ws);
        p.getInventory().addItem(Items.cube());
        pm.roll = () -> 0.0;
        pm.open(p);
        click(p, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        h = p.getInventory().getItemInMainHand();
        assertEquals(3, kr.wave.core.module.PotentialModule.tier(h));
        lr = h.getItemMeta().lore().stream().map(Msg::plain).toList();
        assertEquals(2, lr.stream().filter(l -> l.startsWith(">> ")).count(), String.valueOf(lr));
        assertFalse(lr.stream().anyMatch(l -> l.contains("최대 체력") || l.contains("이동 속도")), String.valueOf(lr));
        assertNull(h.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.MAX_HEALTH), "예전 최대 체력 속성 삭제");
    }

    @Test
    void starforceEnhance() throws Exception {
        var SF = kr.wave.core.module.StarforceModule.class;
        // 대상: Epic · Legendary 무기 · 방어구, 바닐라 다이아 · 네더라이트
        assertNull(SF.getMethod("deny", ItemStack.class).invoke(null, new ItemStack(Material.DIAMOND_SWORD)));
        assertNull(SF.getMethod("deny", ItemStack.class).invoke(null, Items.sealedSword()), "Legendary");
        assertNull(SF.getMethod("deny", ItemStack.class).invoke(null, Items.ruinerScythe()), "Legendary 낫(괭이)");
        assertNull(SF.getMethod("deny", ItemStack.class).invoke(null, Items.quantumSword()), "Epic");
        assertNull(SF.getMethod("deny", ItemStack.class).invoke(null, new ItemStack(Material.NETHERITE_CHESTPLATE)));
        for (ItemStack ok : new ItemStack[]{Items.chaosApocalypse(), Items.chaosHelmet(), Items.natureBoots(), Items.frostGrave(), Items.endGateway()})
            assertNull(SF.getMethod("deny", ItemStack.class).invoke(null, ok), "스페셜 테마 " + Msg.name(ok));
        for (ItemStack no : new ItemStack[]{Items.claymoreSd(), Items.chronos(0), Items.aristotlePickaxe(),
                Items.sealedWings(), new ItemStack(Material.IRON_SWORD), new ItemStack(Material.DIAMOND_PICKAXE)})
            assertNotNull(SF.getMethod("deny", ItemStack.class).invoke(null, no), "강화 불가: " + no.getType() + " " + Msg.name(no));

        PlayerMock p = server.addPlayer("Star");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.money = 10_000_000;
        var sf = plugin.module(SF);
        var rollF = SF.getDeclaredField("roll");
        rollF.setAccessible(true);
        var enhance = SF.getDeclaredMethod("enhance", org.bukkit.entity.Player.class);
        enhance.setAccessible(true);
        var write = SF.getDeclaredMethod("write", ItemStack.class, int.class, boolean.class, int.class);
        write.setAccessible(true);
        java.util.function.DoubleConsumer setRoll = v -> { try { rollF.set(sf, (java.util.function.DoubleSupplier) () -> v); } catch (Exception ex) { throw new RuntimeException(ex); } };

        // 성공: ★0 → ★1, 5,000원, 공격력 +0.2, 설명 첫 줄에 별
        p.getInventory().setItemInMainHand(Items.sealedSword());
        setRoll.accept(0.0);
        enhance.invoke(sf, p);
        ItemStack h = p.getInventory().getItemInMainHand();
        assertEquals(1, kr.wave.core.module.StarforceModule.stars(h));
        assertEquals(10_000_000 - 5_000, d.money);
        var mods = h.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ATTACK_DAMAGE);
        assertTrue(mods.stream().anyMatch(m -> m.getKey().equals(kr.wave.core.module.StarforceModule.MOD) && Math.abs(m.getAmount() - 0.2) < 1e-9), String.valueOf(mods));
        String nm = Msg.plain(h.getItemMeta().displayName());
        assertFalse(nm.contains("(+") || nm.contains("★"), nm);
        assertFalse(Msg.plain(h.getItemMeta().lore().get(0)).startsWith("★"), "별 줄 없음");
        var lr = h.getItemMeta().lore();
        assertEquals("스타포스 +1", Msg.plain(lr.get(lr.size() - 4)), Msg.plain(lr.get(lr.size() - 4)));
        assertTrue(Msg.plain(lr.get(lr.size() - 1)).contains("시즌이 지나도"), "시즌 유지 안내는 맨 아래");
        assertTrue(Msg.plain(lr.get(lr.size() - 2)).isBlank());
        assertEquals(Msg.name(Items.sealedSword()), Msg.name(h), "이름 판별은 별 표시를 무시");
        // 접속 시 이름 갱신에도 별이 하나만 남음
        plugin.module(kr.wave.core.module.WeaponModule.class).refresh(h);
        assertEquals(nm, Msg.plain(h.getItemMeta().displayName()));
        assertEquals(1, h.getItemMeta().lore().stream().filter(c -> Msg.plain(c).startsWith("스타포스 +")).count(), "블록 하나만");
        assertEquals(1, h.getItemMeta().lore().stream().filter(c -> Msg.plain(c).contains("시즌이 지나도")).count(), "안내 하나만");
        // 등급 아래 설명 문장(시즌이 지나도 사라지지 않습니다)은 제자리, 스타포스 블록이 맨 끝
        ItemStack gw = Items.endGateway();
        write.invoke(null, gw, 12, false, 0);
        var gl = gw.getItemMeta().lore();
        assertTrue(Msg.plain(gl.get(2)).contains("엔드 러시 우승자"), Msg.plain(gl.get(2)));
        assertTrue(Msg.plain(gl.get(gl.size() - 3)).contains("공격력 +2.4"), Msg.plain(gl.get(gl.size() - 3)));
        assertTrue(Msg.plain(gl.get(gl.size() - 2)).isBlank());
        assertTrue(Msg.plain(gl.get(gl.size() - 1)).startsWith("드롭 방지가 적용되며"), "드롭 방지 문구는 맨 아래");
        assertEquals(1, gl.stream().filter(c -> Msg.plain(c).startsWith("드롭 방지")).count());
        assertEquals(lr, h.getItemMeta().lore(), "갱신해도 순서 그대로");

        // 등급별 비용 배수 (기본 표 ★14→15: 225,000원 · 강화석 10개)
        assertEquals(225_000L, kr.wave.core.module.StarforceModule.money(new ItemStack(Material.DIAMOND_SWORD), 14));
        assertEquals(337_500L, kr.wave.core.module.StarforceModule.money(Items.quantumSword(), 14), "Epic ×1.5");
        assertEquals(450_000L, kr.wave.core.module.StarforceModule.money(Items.sealedSword(), 14), "Legendary ×2");
        assertEquals(675_000L, kr.wave.core.module.StarforceModule.money(Items.chaosApocalypse(), 14), "스페셜 ×3");
        assertEquals(10, kr.wave.core.module.StarforceModule.stoneCost(Items.quantumSword(), 14));
        assertEquals(2, kr.wave.core.module.StarforceModule.stoneCost(Items.sealedSword(), 5), "1 × 1.5 → 올림 2");
        assertEquals(20, kr.wave.core.module.StarforceModule.stoneCost(Items.chaosApocalypse(), 14));

        // 강화석 부족: ★5 는 1개 필요
        write.invoke(null, h, 5, false, 0);
        long before = d.money;
        enhance.invoke(sf, p);
        assertEquals(5, kr.wave.core.module.StarforceModule.stars(p.getInventory().getItemInMainHand()));
        assertEquals(before, d.money, "강화석이 없으면 돈도 안 나감");
        p.getInventory().addItem(Items.enhanceStone().asQuantity(64));

        // ★10 실패: 1성 하락, 2번 연속 하락하면 찬스 타임
        h = p.getInventory().getItemInMainHand();
        write.invoke(null, h, 10, false, 0);
        setRoll.accept(0.99);
        enhance.invoke(sf, p);
        assertEquals(9, kr.wave.core.module.StarforceModule.stars(p.getInventory().getItemInMainHand()));
        h = p.getInventory().getItemInMainHand();
        write.invoke(null, h, 10, false, 1);
        enhance.invoke(sf, p);
        assertEquals(9, kr.wave.core.module.StarforceModule.stars(p.getInventory().getItemInMainHand()));
        enhance.invoke(sf, p);   // 찬스 타임: 굴림이 실패여도 성공
        assertEquals(10, kr.wave.core.module.StarforceModule.stars(p.getInventory().getItemInMainHand()));

        // 파괴 (★14: 실패 누적 2회라 성공 14+4=18%, 파괴 5% → 0.20) 후 ★12 복구. 찬스 타임 성공은 누적 유지
        h = p.getInventory().getItemInMainHand();
        assertEquals(2, kr.wave.core.module.StarforceModule.fails(h));
        write.invoke(null, h, 14, false, 0);
        setRoll.accept(0.20);
        enhance.invoke(sf, p);
        h = p.getInventory().getItemInMainHand();
        assertTrue(kr.wave.core.module.StarforceModule.broken(h), "파괴");
        assertEquals(Material.DIAMOND_SWORD, h.getType(), "장비는 남음");
        assertTrue(h.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ATTACK_DAMAGE) == null
                || h.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ATTACK_DAMAGE).stream().noneMatch(m -> m.getKey().equals(kr.wave.core.module.StarforceModule.MOD)), "파괴되면 보너스 꺼짐");
        enhance.invoke(sf, p);
        h = p.getInventory().getItemInMainHand();
        assertFalse(kr.wave.core.module.StarforceModule.broken(h));
        assertEquals(12, kr.wave.core.module.StarforceModule.stars(h), "★12 복구");

        // 방어구: 방어 · 방어 강도 +0.1/★
        ItemStack chest = new ItemStack(Material.DIAMOND_CHESTPLATE);
        write.invoke(null, chest, 3, false, 0);
        assertTrue(chest.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ARMOR).stream()
                .anyMatch(m -> m.getKey().equals(kr.wave.core.module.StarforceModule.MOD) && Math.abs(m.getAmount() - 0.3) < 1e-9));
        // 설명 없는 일반 장비: 빈 줄 하나 띄우고 스타포스 줄, 다시 강화해도 빈 줄이 쌓이지 않음
        write.invoke(null, chest, 4, false, 0);
        var cl = chest.getItemMeta().lore();
        assertTrue(Msg.plain(cl.get(0)).isBlank(), String.valueOf(cl));
        assertEquals("스타포스 +4", Msg.plain(cl.get(1)));
        assertEquals(4, cl.size(), "방어 · 방어 강도는 화살표 두 줄");
        assertTrue(Msg.plain(cl.get(3)).startsWith(">> 방어 강도"), String.valueOf(cl));
        // 관리자 명령어
        p.setOp(true);
        p.getInventory().setItemInMainHand(chest);
        assertTrue(p.performCommand("스타포스설정 15"));
        assertEquals(15, kr.wave.core.module.StarforceModule.stars(p.getInventory().getItemInMainHand()));
        assertTrue(p.performCommand("잠재능력설정 레전더리"));
        assertEquals(3, kr.wave.core.module.PotentialModule.tier(p.getInventory().getItemInMainHand()));
        assertTrue(p.performCommand("잠재능력설정 없음"));
        assertEquals(-1, kr.wave.core.module.PotentialModule.tier(p.getInventory().getItemInMainHand()));
        assertTrue(p.performCommand("강화"));
    }

    @Test
    void openEventRewards() throws Exception {
        var oe = plugin.module(kr.wave.core.module.OpenEventModule.class);
        PlayerMock p = server.addPlayer("Opener");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        java.time.LocalDate day = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        var claim = kr.wave.core.module.OpenEventModule.class.getDeclaredMethod("claim", org.bukkit.entity.Player.class, String.class);
        claim.setAccessible(true);
        // 꺼져 있으면 아무것도 안 됨
        oe.markDay(d, day);
        assertTrue(d.openDays.isEmpty());
        plugin.getConfig().set("open-event.start", day.toString());
        try {
            assertTrue(oe.active(day));
            assertFalse(oe.active(day.plusDays(14)), "14일 뒤 끝");
            oe.markDay(d, day);
            assertTrue((boolean) claim.invoke(oe, p, "join"));
            assertTrue(d.openMarkOwned && d.openMark, "처치 알림 표식");
            assertFalse((boolean) claim.invoke(oe, p, "join"), "한 번만");
            assertFalse((boolean) claim.invoke(oe, p, "d7"), "1일로는 7일 보상 못 받음");
            for (int i = 1; i < 14; i++) d.openDays.add(day.minusDays(i).toString());   // 연속이 아니어도 날짜 수로
            assertTrue((boolean) claim.invoke(oe, p, "d7"));
            int stones = 0;
            for (ItemStack it : p.getInventory().getContents()) if (Items.isEnhanceStone(it)) stones += it.getAmount();
            assertEquals(20, stones);
            assertTrue((boolean) claim.invoke(oe, p, "d14"));
            assertTrue(d.titles.contains("open"));
            assertNotNull(kr.wave.core.module.MenuModule.titlePrefix("open"));
            // 기간 중에는 핫타임 일정이 하나 더
            var ht = plugin.module(kr.wave.core.module.HotTimeModule.class);
            int withEvent = ht.schedule().size();
            plugin.getConfig().set("open-event.start", "");
            assertEquals(withEvent - 1, ht.schedule().size());
            assertTrue(p.performCommand("오픈기념"));
        } finally {
            plugin.getConfig().set("open-event.start", "");
        }
    }

    @Test
    void natureBootsSeasonKeepLore() {
        ItemStack b = Items.natureBoots();
        StringBuilder sb = new StringBuilder();
        for (var l : b.getItemMeta().lore()) sb.append(Msg.plain(l)).append('\n');
        assertTrue(sb.toString().contains("해당 아이템은 시즌이 지나도 유지됩니다."), sb.toString());
        // 예전에 받은 신발(문구 없음)도 착용하면 갱신
        PlayerMock p = server.addPlayer("Boot");
        server.getScheduler().performTicks(5);
        ItemStack old = Items.natureBoots();
        var meta = old.getItemMeta();
        var lore = new java.util.ArrayList<>(meta.lore());
        lore.removeIf(c -> Msg.plain(c).contains("시즌이 지나도"));
        meta.lore(lore);
        old.setItemMeta(meta);
        p.getInventory().setBoots(old);
        server.getScheduler().performTicks(25);
        int count = 0;
        for (var l : p.getInventory().getBoots().getItemMeta().lore()) if (Msg.plain(l).contains("시즌이 지나도 유지")) count++;
        assertEquals(1, count);
    }

    @Test
    void warpMenuFourRows() {
        PlayerMock p = server.addPlayer("Wrp");
        server.getScheduler().performTicks(5);
        assertTrue(p.performCommand("워프"));
        var inv = p.getOpenInventory().getTopInventory();
        assertEquals(36, inv.getSize(), "4줄");
        assertEquals(Material.FILLED_MAP, inv.getItem(4).getType());
        assertEquals(Material.COMPASS, inv.getItem(10).getType());
        assertEquals(Material.GRASS_BLOCK, inv.getItem(12).getType());
        assertEquals(Material.RED_WOOL, inv.getItem(14).getType());
        assertEquals(Material.RECOVERY_COMPASS, inv.getItem(16).getType());
        assertEquals(Material.RED_BED, inv.getItem(19).getType());
        assertEquals(Material.WHITE_BED, inv.getItem(21).getType());
        assertEquals(Material.CRYING_OBSIDIAN, inv.getItem(23).getType(), "랭크 없이도 미지의 구역 열림");
        assertTrue(Msg.name(inv.getItem(23)).contains("미지의 구역"));
        assertEquals(Material.GRAY_WOOL, inv.getItem(25).getType(), "뉴비 패스 없음");
        assertEquals(Material.OAK_DOOR, inv.getItem(30).getType());
        assertEquals(Material.BARRIER, inv.getItem(31).getType());
        // 미지의 구역: 랭크 제한 없음, 위치는 /wave setwarp unknown
        assertTrue(p.performCommand("미지의구역"));
        assertFalse(drain(p).contains("랭크부터"));
        plugin.store().get(p).ranks.add("ace");
        org.bukkit.World home = p.getWorld(), zone = server.addSimpleWorld("war");
        plugin.store().global().setWarp("unknown", new org.bukkit.Location(zone, 10.5, 70, -20.5));
        // 겉날개: 미지의 구역 밖에서는 됨
        var glideOut = new org.bukkit.event.entity.EntityToggleGlideEvent(p, true);
        server.getPluginManager().callEvent(glideOut);
        assertFalse(glideOut.isCancelled(), "다른 월드에서는 겉날개 사용 가능");
        PlayerMock inside = server.addPlayer();
        server.getScheduler().performTicks(5);      // 접속 직후 스폰 이동이 끝난 뒤
        inside.teleport(new org.bukkit.Location(zone, 0, 70, 0));
        server.getScheduler().performTicks(15);
        drain(inside);
        assertTrue(p.performCommand("워프"));
        assertEquals(Material.CRYING_OBSIDIAN, p.getOpenInventory().getTopInventory().getItem(23).getType());
        click(p, 23, ClickType.LEFT);
        server.getScheduler().performTicks(75);
        assertEquals(zone, p.getWorld());
        assertEquals(10.5, p.getLocation().getX(), 0.01);
        assertEquals(-20.5, p.getLocation().getZ(), 0.01);
        String in = drain(inside);
        assertTrue(in.contains("[미지의 구역] ") && in.contains(" - " + p.getName() + " 님이 입장했습니다."), "안에 있던 사람에게 입장 알림 (칭호 - 닉네임): " + in);
        assertFalse(drain(p).contains(p.getName() + " 님이 입장"), "본인에게는 알림 없음");
        // 첫 입장 안내 창 (한 번만)
        assertTrue(guiOpen(p), "첫 입장 안내 창");
        assertTrue(p.getOpenInventory().getTitle().contains("미지의 구역 안내"));
        var top = p.getOpenInventory().getTopInventory();
        assertTrue(top.getItem(20).getItemMeta().lore().stream().map(Msg::plain).anyMatch(l -> l.contains("30,000")), "개인집 가격");
        assertEquals(Material.ELYTRA, top.getItem(30).getType());
        p.closeInventory();
        p.teleport(new org.bukkit.Location(home, 0, 64, 0));
        p.teleport(new org.bukkit.Location(zone, 0, 70, 0));
        server.getScheduler().performTicks(15);
        assertFalse(guiOpen(p), "두 번째 입장에는 안내 창 없음");
        assertTrue(p.performCommand("집 안내"));
        assertTrue(p.getOpenInventory().getTitle().contains("미지의 구역 안내"), "/집 안내 로 다시 보기");
        // 겉날개 금지 (미지의 구역 안)
        var glide = new org.bukkit.event.entity.EntityToggleGlideEvent(p, true);
        server.getPluginManager().callEvent(glide);
        assertTrue(glide.isCancelled());
        assertTrue(p.performCommand("워프"));
        // 전투 중에는 메뉴 버튼으로 이동 불가
        plugin.module(kr.wave.core.module.CombatTagModule.class).tag(p);
        click(p, 10, ClickType.LEFT);
        assertFalse(guiOpen(p), "전투 중 -> 창 닫고 거부");
        // 뒤로 -> 서버 메뉴
        assertTrue(p.performCommand("메뉴"));
    }

    @Test
    void anvilCannotForgeServerItemNames() {
        assertTrue(kr.wave.core.module.CoreModule.protectedName("[☀] 천공의 제단 이동권"));
        assertTrue(kr.wave.core.module.CoreModule.protectedName("[⚡] [Lv.sd] 천공의 심판자 클레이모어"));
        assertTrue(kr.wave.core.module.CoreModule.protectedName("[PVP] 고급 전투 패키지"));
        assertTrue(kr.wave.core.module.CoreModule.protectedName("[칭호] [Ace]"));
        assertTrue(kr.wave.core.module.CoreModule.protectedName("닉네임 색상 변경권 (Red)"));
        assertTrue(kr.wave.core.module.CoreModule.protectedName("[🪙] 캐시 수표"));
        assertFalse(kr.wave.core.module.CoreModule.protectedName("내 다이아 검"));
        assertFalse(kr.wave.core.module.CoreModule.protectedName("Sword of Steve"));
    }

    @Test
    void mailClickTakesTheRightItem() {
        PlayerMock p = server.addPlayer("Mailer");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        p.getInventory().clear();
        d.mailbox.add(new ItemStack(Material.DIAMOND, 1));
        d.mailbox.add(new ItemStack(Material.EMERALD, 2));
        d.mailbox.add(new ItemStack(Material.GOLD_INGOT, 3));
        assertTrue(p.performCommand("우편함"));
        click(p, 0, ClickType.LEFT);   // 다이아
        click(p, 1, ClickType.LEFT);   // 같은 틱에 두 번째 칸(에메랄드) - 예전엔 금괴가 나왔음
        assertEquals(1, countInInv(p, Material.DIAMOND));
        assertEquals(2, countInInv(p, Material.EMERALD));
        assertEquals(0, countInInv(p, Material.GOLD_INGOT));
        assertEquals(1, d.mailbox.size());
    }

    @Test
    void placedOreGivesNoLevelXp() {
        World w = server.getWorld("world");
        PlayerMock p = server.addPlayer("Miner2");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        long before = d.exp;
        var b = w.getBlockAt(10, 60, 10);
        b.setType(Material.DIAMOND_ORE);
        server.getPluginManager().callEvent(new org.bukkit.event.block.BlockPlaceEvent(b, b.getState(), w.getBlockAt(10, 59, 10), new ItemStack(Material.DIAMOND_ORE), p, true, org.bukkit.inventory.EquipmentSlot.HAND));
        server.getPluginManager().callEvent(new org.bukkit.event.block.BlockBreakEvent(b, p));
        assertEquals(before, d.exp, "설치한 광석은 경험치 없음");
        var natural = w.getBlockAt(12, 60, 12);
        natural.setType(Material.DIAMOND_ORE);
        server.getPluginManager().callEvent(new org.bukkit.event.block.BlockBreakEvent(natural, p));
        assertTrue(d.exp > before || d.level > 1, "자연 광석은 경험치");
    }

    @Test
    void welcomePanelAndJoinMessage() {
        PlayerMock other = server.addPlayer("Old1");
        server.getScheduler().performTicks(5);
        drain(other);
        PlayerMock p = server.addPlayer("Fresh1");
        PlayerData d = plugin.store().get(p);
        d.mailbox.add(new ItemStack(Material.STONE));
        server.getScheduler().performTicks(80);
        String mine = drain(p);
        assertTrue(mine.contains("읽지 않은 우편이 1개"), mine);
        assertFalse(mine.contains("Shift + F"), "간결하게: 우편/강림만");
        assertFalse(mine.contains("레벨 "), mine);
        String others = drain(other);
        assertTrue(others.contains("Fresh1"), others);
    }

    /** 러시안 룰렛 한 판을 시작해 첫 차례까지 진행 */
    private kr.wave.core.module.RouletteModule startRoulette(PlayerMock a, PlayerMock b) {
        plugin.store().get(a).newbieStart = plugin.store().get(b).newbieStart = 0;
        assertTrue(a.performCommand("러시안룰렛 " + b.getName()));
        assertTrue(drain(b).contains("아이템을 잃습니다"), "신청에 경고");
        assertTrue(b.performCommand("러시안룰렛 수락 " + a.getName()));
        server.getScheduler().performTicks(61);
        var r = plugin.module(kr.wave.core.module.RouletteModule.class);
        assertNotNull(r.shooter());
        return r;
    }

    /** 가방 + 우편 + 리스폰 보관에 있는 개수 */
    private int owned(PlayerMock p, Material m) {
        PlayerData d = plugin.store().get(p);
        int n = 0;
        java.util.List<ItemStack> all = new java.util.ArrayList<>(d.mailbox);
        all.addAll(d.respawnItems);
        all.addAll(java.util.Arrays.asList(p.getInventory().getContents()));
        for (ItemStack it : all) if (it != null && it.getType() == m) n += it.getAmount();
        return n;
    }

    @Test
    void rouletteWinLoseReturn() {
        PlayerMock a = server.addPlayer("RrA"), b = server.addPlayer("RrB");
        server.getScheduler().performTicks(100);
        World w = server.getWorld("world"), room = server.addSimpleWorld("roulette");
        a.teleport(new org.bukkit.Location(w, 10.5, 70, 10.5));
        b.teleport(new org.bukkit.Location(w, -30.5, 71, 5.5));
        assertTrue(a.performCommand("러시안룰렛 RrB"));
        assertTrue(drain(a).contains("장소가 아직"), "장소 미설정");
        plugin.store().global().setWarp("roulette", new org.bukkit.Location(room, 100.5, 50, 100.5));
        assertTrue(a.performCommand("러시안룰렛 RrB"));
        assertTrue(drain(a).contains("뉴비 보호 중"));
        var r = startRoulette(a, b);
        assertEquals(room, a.getWorld());
        assertEquals(98.5, a.getLocation().getX());
        assertEquals(102.5, b.getLocation().getX());
        assertEquals(96.5, b.getLocation().getZ());

        // 게임 중 잠금: 메뉴 · 이동 · 버리기 · 피해
        var box = server.createInventory(null, 9);
        a.openInventory(box);
        assertNotSame(box, a.getOpenInventory().getTopInventory(), "창 열기 막힘");
        assertFalse(a.teleport(new org.bukkit.Location(w, 0, 70, 0)), "다른 이동 막힘");
        org.bukkit.Location seat = a.getLocation(), look = seat.clone();
        look.setYaw(33);
        var walk = new org.bukkit.event.player.PlayerMoveEvent(a, seat.clone(), look.clone().add(0.3, 0, 0));
        server.getPluginManager().callEvent(walk);
        assertEquals(look, walk.getTo(), "걷기는 막고 시선만");
        var snap = new org.bukkit.event.player.PlayerTeleportEvent(a, seat.clone().add(0.05, 0, 0), look);
        server.getPluginManager().callEvent(snap);
        assertFalse(snap.isCancelled(), "서버가 자리 고정을 적용하는 순간이동은 허용");
        // 수표를 돈으로 바꿔 빼돌릴 수 없음
        ItemStack held = a.getInventory().getItemInMainHand();
        a.getInventory().setItemInMainHand(Items.check(5000, "RrA"));
        long cash = plugin.store().get(a).money;
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(a, org.bukkit.event.block.Action.RIGHT_CLICK_AIR,
                a.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals(cash, plugin.store().get(a).money);
        assertEquals(Material.PAPER, a.getInventory().getItemInMainHand().getType());
        a.getInventory().setItemInMainHand(held);
        var cmd = new org.bukkit.event.player.PlayerCommandPreprocessEvent(a, "/spawn", new java.util.HashSet<>());
        server.getPluginManager().callEvent(cmd);
        assertTrue(cmd.isCancelled());
        double hp = b.getHealth();
        assertTrue(b.simulateDamage(5, a).isCancelled(), "피해 없음");
        assertEquals(hp, b.getHealth());
        assertFalse(plugin.module(kr.wave.core.module.CombatTagModule.class).tagged(b));

        // 빈 방: 상대 차례로. 차례가 아닌 사람의 웅크리기는 무시
        r.roll = () -> 1;
        PlayerMock first = (PlayerMock) r.shooter(), second = first == a ? b : a;
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerToggleSneakEvent(second, true));
        assertEquals(first, r.shooter());
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerToggleSneakEvent(first, true));
        assertNull(r.shooter());
        server.getScheduler().performTicks(61);
        assertEquals(second, r.shooter());

        // 발사: 드롭 방지 아이템만 남기고 이긴 사람 몫
        PlayerMock loser = second, win = first;
        loser.getInventory().clear();
        win.getInventory().clear();
        ItemStack clay = Items.claymoreSd();
        assertTrue(kr.wave.core.module.WeaponModule.isKeepOnDeath(clay));
        loser.getInventory().addItem(clay, new ItemStack(Material.EMERALD, 40));
        loser.getInventory().setHelmet(new ItemStack(Material.NETHERITE_HELMET));
        loser.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
        r.roll = () -> 0;
        server.getScheduler().performTicks(205 + 31);   // 가만히 있으면 10초 뒤 자동으로 당김
        assertTrue(loser.isDead(), "진 사람은 죽음");
        assertNull(r.shooter());
        assertEquals(0, owned(loser, Material.EMERALD));
        var drops = room.getEntitiesByClass(org.bukkit.entity.Item.class);
        assertEquals(3, drops.size());
        // 부활한 진 사람은 못 줍고 이긴 사람은 주움
        org.bukkit.entity.Item em = drops.stream().filter(i -> i.getItemStack().getType() == Material.EMERALD).findFirst().orElseThrow();
        loser.respawn();
        assertEquals(room, loser.getWorld(), "15초 전에는 경기장에서 부활");
        var steal = new org.bukkit.event.entity.EntityPickupItemEvent(loser, em, 0);
        server.getPluginManager().callEvent(steal);
        assertTrue(steal.isCancelled());
        var take = new org.bukkit.event.entity.EntityPickupItemEvent(win, em, 0);
        server.getPluginManager().callEvent(take);
        assertFalse(take.isCancelled());
        win.getInventory().addItem(em.getItemStack());
        em.remove();
        assertEquals(room, win.getWorld());
        server.getScheduler().performTicks(300);
        // 15초 뒤: 둘 다 이전 위치로, 남은 것은 우편
        assertEquals(10, a.getLocation().getBlockX());
        assertEquals(-31, b.getLocation().getBlockX());
        assertEquals(w, a.getWorld());
        assertEquals(40, owned(win, Material.EMERALD));
        for (Material m : java.util.List.of(Material.NETHERITE_HELMET, Material.SHIELD)) {
            assertEquals(1, owned(win, m), m + " 은 우편으로");
            assertEquals(0, owned(loser, m));
        }
        assertEquals(1, owned(loser, clay.getType()), "드롭 방지는 지킴");
        assertEquals(0, owned(win, clay.getType()));
        assertEquals(0, room.getEntitiesByClass(org.bukkit.entity.Item.class).size());
        assertFalse(r.inGame(a) || r.inGame(b));
    }

    @Test
    void rouletteQuitStillDeadAndShutdown() {
        PlayerMock a = server.addPlayer("RqA"), b = server.addPlayer("RqB");
        server.getScheduler().performTicks(100);
        World w = server.getWorld("world"), room = server.addSimpleWorld("roulette");
        plugin.store().global().setWarp("roulette", new org.bukkit.Location(room, 0.5, 50, 0.5));
        org.bukkit.Location la = new org.bukkit.Location(w, 10.5, 70, 10.5), lb = new org.bukkit.Location(w, -30.5, 71, 5.5);
        a.teleport(la);
        b.teleport(lb);
        // 서버 종료: 승패 없이 취소, 아이템 그대로, 이전 위치
        var r = startRoulette(a, b);
        a.getInventory().addItem(new ItemStack(Material.EMERALD, 7));
        r.disable();
        assertEquals(7, owned(a, Material.EMERALD));
        assertEquals(w, a.getWorld());
        assertEquals(w, b.getWorld());
        assertFalse(r.inGame(a));
        // 죽은 채로 15초가 지나면 부활할 때 이전 위치로
        r = startRoulette(a, b);
        r.roll = () -> 0;
        PlayerMock loser = (PlayerMock) r.shooter();
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerToggleSneakEvent(loser, true));
        server.getScheduler().performTicks(31 + 300);
        assertFalse(r.inGame(a) || r.inGame(b));
        if (loser.isDead()) loser.respawn();
        server.getScheduler().performTicks(5);
        assertEquals((loser == a ? la : lb).getBlockX(), loser.getLocation().getBlockX());
        assertEquals(w, loser.getWorld());
        // 도중에 나가면 진 것: 이긴 사람이 못 줍고 나가도 우편으로
        r = startRoulette(a, b);
        a.getInventory().clear();
        b.getInventory().clear();
        plugin.store().get(b).mailbox.clear();
        a.getInventory().addItem(new ItemStack(Material.EMERALD, 9), Items.claymoreSd());
        a.disconnect();
        assertEquals(1, owned(a, Items.claymoreSd().getType()), "나가도 드롭 방지는 지킴");
        assertEquals(0, owned(a, Material.EMERALD));
        assertTrue(r.inGame(b));
        b.disconnect();
        assertEquals(9, owned(b, Material.EMERALD));
        assertEquals(w, b.getWorld());
        server.getScheduler().performTicks(305);
        assertEquals(9, owned(b, Material.EMERALD), "두 번 받지 않음");
    }

    @Test
    void duelAcceptBlockedWhenBusy() {
        PlayerMock a = server.addPlayer("DuA");
        PlayerMock b = server.addPlayer("DuB");
        server.getScheduler().performTicks(5);
        assertTrue(a.performCommand("duel DuB 노멀"));
        plugin.module(kr.wave.core.module.CombatTagModule.class).tag(b);
        drain(b);
        assertTrue(b.performCommand("accept DuA"));
        assertFalse(plugin.module(kr.wave.core.module.DuelModule.class).inDuel(b), "전투 중이면 대전 시작 안 됨");
    }

    /** 이 글자 조각이 실제로 어떤 효과로 보이는지 (부모 스타일 상속 포함) */
    private static boolean obfuscatedText(net.kyori.adventure.text.Component c, String needle, boolean parentObf) {
        var st = c.decoration(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED);
        boolean obf = st == net.kyori.adventure.text.format.TextDecoration.State.TRUE
                || (st == net.kyori.adventure.text.format.TextDecoration.State.NOT_SET && parentObf);
        if (c instanceof net.kyori.adventure.text.TextComponent t && t.content().contains(needle) && obf) return true;
        for (var ch : c.children()) if (obfuscatedText(ch, needle, obf)) return true;
        return false;
    }

    @Test
    void claymoreKillLineNotScrambled() {
        World w = server.getWorld("world");
        PlayerMock k = server.addPlayer("KillC");
        PlayerMock v = server.addPlayer("VicC");
        server.getScheduler().performTicks(5);
        drain(k);
        k.getInventory().setItemInMainHand(Items.claymoreSd());
        v.setHealth(0.0);
        v.setKiller(k);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
        net.kyori.adventure.text.Component c;
        boolean found = false;
        while ((c = k.nextComponentMessage()) != null) {
            if (Msg.plain(c).contains("클레이모어")) {
                found = true;
                assertFalse(obfuscatedText(c, "클레이모어", false), "아이템 이름이 &k 로 깨지면 안 됨: " + net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(c));
                assertFalse(obfuscatedText(c, "(", false), "좌표도 깨지면 안 됨");
            }
        }
        assertTrue(found);
    }

    @Test
    void menuBlockedInCombat() {
        PlayerMock p = server.addPlayer("Fighter");
        server.getScheduler().performTicks(5);
        plugin.module(kr.wave.core.module.CombatTagModule.class).tag(p);
        p.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerSwapHandItemsEvent(p, new ItemStack(Material.AIR), new ItemStack(Material.AIR)));
        server.getScheduler().performTicks(1);
        assertFalse(guiOpen(p), "전투 중 Shift+F 메뉴 차단");
        assertTrue(drain(p).contains("전투 중에는 메뉴를 사용할 수 없습니다"));
    }

    @Test
    void deathInAltarNoReentryAndRespawnAtLastPos() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmD");
        PlayerMock p = server.addPlayer("Dier");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.teleport(new org.bukkit.Location(w, 500, 64, 500));
        org.bukkit.Location home = new org.bukkit.Location(w, 200, 64, 200);
        p.teleport(home);
        p.getInventory().clear();
        admin.performCommand("wave boss ticket Dier 2");
        admin.performCommand("wave boss spawn");
        assertTrue(p.performCommand("천공의제단"));
        click(p, 13, ClickType.LEFT);
        assertTrue(p.getLocation().distance(home) > 50, "제단 도착");
        assertEquals(1, tickets(p));

        p.setHealth(0.0);   // 제단에서 사망
        assertTrue(p.isDead());
        p.respawn();
        server.getScheduler().performTicks(5);
        assertEquals(home, p.getLocation(), "이전 위치에서 부활 (스폰으로 보내지 않음)");

        // 이번 강림에는 재입장 불가, 이동권도 소모되지 않음
        assertTrue(p.performCommand("천공의제단"));
        assertEquals(Material.BARRIER, p.getOpenInventory().getTopInventory().getItem(13).getType());
        click(p, 13, ClickType.LEFT);
        assertEquals(home, p.getLocation());
        assertEquals(1, tickets(p));

        // 다음 강림에는 다시 가능
        findBoss(w).remove();
        server.getScheduler().performTicks(25);
        admin.performCommand("wave boss spawn");
        p.closeInventory();
        assertTrue(p.performCommand("천공의제단"));
        assertEquals(Material.ENDER_EYE, p.getOpenInventory().getTopInventory().getItem(13).getType(), "다음 강림엔 입장 가능");
    }

    @Test
    void natureBootsVine() {
        plugin.getConfig().set("weapons.nature-boots.vine-chance", 1.0);
        PlayerMock p = server.addPlayer("Vine");
        server.getScheduler().performTicks(5);
        String lore = String.join("\n", Items.natureBoots().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore.contains("공격자에게 구속 III를 부여합니다") && lore.contains("쿨타임 15초") && !lore.contains("배고픔"), lore);
        p.setFoodLevel(20);
        p.getInventory().setBoots(Items.natureBoots());
        var drop = new org.bukkit.event.entity.FoodLevelChangeEvent(p, 19);
        server.getPluginManager().callEvent(drop);
        assertFalse(drop.isCancelled(), "배고픔은 이제 줄어듦");
        java.util.function.Function<org.bukkit.entity.Zombie, Boolean> hit = z -> {
            server.getPluginManager().callEvent(new org.bukkit.event.entity.EntityDamageByEntityEvent(z, p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.MOB_ATTACK).withDirectEntity(z).withCausingEntity(z).build(), 1));
            var s = z.getPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS);
            return s != null && s.getAmplifier() == 2;
        };
        var z1 = p.getWorld().spawn(p.getLocation().add(2, 0, 0), org.bukkit.entity.Zombie.class);
        assertTrue(hit.apply(z1), "공격자 구속 III");
        var z2 = p.getWorld().spawn(p.getLocation().add(2, 0, 0), org.bukkit.entity.Zombie.class);
        assertFalse(hit.apply(z2), "쿨타임 중에는 안 걸림");
    }

    @Test
    void deadPlayersExcludedFromLoot() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmX");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.teleport(new org.bukkit.Location(w, 500, 64, 500));
        admin.performCommand("wave boss spawn");
        var boss = findBoss(w);
        PlayerMock alive = server.addPlayer("Alive1");
        PlayerMock dead = server.addPlayer("Dead1");
        PlayerMock late = server.addPlayer("Late1");
        server.getScheduler().performTicks(5);
        for (PlayerMock pm : new PlayerMock[]{alive, dead, late}) pm.teleport(new org.bukkit.Location(w, 3, 100, 3));
        hit(alive, boss);
        hit(dead, boss);
        hit(late, boss);
        dead.setHealth(0.0);           // 전투 중 사망 -> 분배 제외
        dead.respawn();
        server.getScheduler().performTicks(2);
        boss.setHealth(0);
        server.getScheduler().performTicks(1);
        assertTrue(guiOpen(alive));
        assertTrue(guiOpen(late));
        assertFalse(guiOpen(dead), "죽은 사람은 전리품 창 없음");
        // 분배 중 사망 -> 포기 처리, 남은 사람이 결정
        int slot = lootSlots(alive).get(0);
        Material m = alive.getOpenInventory().getTopInventory().getItem(slot).getType();
        click(late, slot, ClickType.LEFT);
        late.setHealth(0.0);
        server.getScheduler().performTicks(1);
        click(alive, slot, ClickType.LEFT);   // 이제 혼자 -> 바로 획득
        assertTrue(countInInv(alive, m) > 0, "남은 사람이 가져감");
    }

    @Test
    void lootEditorGui() {
        World w = server.getWorld("world");
        PlayerMock admin = server.addPlayer("AdmE");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        assertTrue(admin.performCommand("전리품설정"));
        assertEquals("전리품 설정 (13/45)", title(admin));
        var inv = admin.getOpenInventory().getTopInventory();
        assertEquals(54, inv.getSize());

        // 내 인벤토리 아이템 클릭 -> 추가 (이름 그대로, 수량 = 들고 있던 개수)
        admin.getInventory().clear();
        ItemStack custom = It.of(Material.DIAMOND_SWORD).name("&b보스 전용 검").build();
        custom.setAmount(1);
        admin.getInventory().setItem(0, custom);
        var view = admin.getOpenInventory();
        int rawBottom = view.getTopInventory().getSize();   // 아래 인벤토리 0번 칸(핫바 0은 raw 54+27)
        var ev = new org.bukkit.event.inventory.InventoryClickEvent(view, org.bukkit.event.inventory.InventoryType.SlotType.QUICKBAR, rawBottom + 27, ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(ev);
        assertTrue(ev.isCancelled(), "아이템을 실제로 옮기지는 않음");
        server.getScheduler().performTicks(2);
        assertEquals("전리품 설정 (14/45)", title(admin));
        assertTrue(Msg.name(admin.getOpenInventory().getTopInventory().getItem(13)).contains("보스 전용 검"));
        assertEquals(1, countInInv(admin, Material.DIAMOND_SWORD), "내 아이템은 그대로");

        // 항목 편집: 비중 +10, 최대 수량 +5
        click(admin, 13, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("전리품 편집", title(admin));
        click(admin, 34, ClickType.LEFT);   // 비중 +10
        server.getScheduler().performTicks(2);
        click(admin, 25, ClickType.LEFT);   // 최대 +5
        server.getScheduler().performTicks(2);
        var pool = plugin.getConfig().getMapList("boss.loot.pool");
        var m = pool.get(13);
        assertEquals(20, ((Number) m.get("weight")).intValue());
        assertEquals(1, ((Number) m.get("min")).intValue());
        assertEquals(6, ((Number) m.get("max")).intValue());
        assertTrue(m.get("item") instanceof ItemStack);
        plugin.reloadConfig();   // 파일에 저장된 뒤 다시 읽어도 아이템 유지
        var reloaded = plugin.getConfig().getMapList("boss.loot.pool").get(13).get("item");
        assertTrue(reloaded instanceof ItemStack, "reload 후: " + reloaded);
        assertTrue(Msg.name((ItemStack) reloaded).contains("보스 전용 검"));

        // 전리품 개수 / 클레이모어 확률
        click(admin, 49 + 3, ClickType.LEFT);   // 뒤로 -> 목록 (nav back = last+3 = 48)
        server.getScheduler().performTicks(2);
        admin.performCommand("전리품설정");
        click(admin, 46, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals(6, plugin.getConfig().getInt("boss.loot.items"));
        click(admin, 47, ClickType.SHIFT_LEFT);
        server.getScheduler().performTicks(2);
        assertEquals(1.5, plugin.getConfig().getDouble("boss.loot.claymore-chance"), 0.001);

        // 실제 전리품에 커스텀 아이템이 나올 수 있음 (다른 항목 삭제 후 확인)
        admin.performCommand("전리품설정");
        for (int i = 0; i < 13; i++) {
            click(admin, 0, ClickType.LEFT);
            server.getScheduler().performTicks(2);
            click(admin, 53, ClickType.SHIFT_RIGHT);
            server.getScheduler().performTicks(2);
        }
        assertEquals("전리품 설정 (1/45)", title(admin));
        admin.teleport(new org.bukkit.Location(w, 0.5, 100, 0.5));
        admin.performCommand("wave boss setcenter");
        admin.performCommand("wave boss testloot");
        boolean found = false;
        for (int sl : lootSlots(admin)) if (Msg.name(admin.getOpenInventory().getTopInventory().getItem(sl)).contains("보스 전용 검")) found = true;
        assertTrue(found, "GUI 로 넣은 아이템이 전리품으로 나옴");

        // 일반 유저는 사용 불가
        PlayerMock u = server.addPlayer("UserE");
        server.getScheduler().performTicks(2);
        u.performCommand("전리품설정");
        assertFalse(guiOpen(u));
    }

    @Test
    void claymoreWalkSpeedSurvivesWorldChange() {
        World other = server.addSimpleWorld("other_w");
        PlayerMock p = server.addPlayer("Speedy");
        PlayerMock q = server.addPlayer("Normal");
        server.getScheduler().performTicks(5);
        p.getInventory().addItem(Items.claymoreSd());
        server.getScheduler().performTicks(25);
        assertEquals(0.25f, p.getWalkSpeed(), 0.001f);
        // 월드 이동 후 다른 플러그인/서버가 속도를 되돌린 경우
        p.teleport(new org.bukkit.Location(other, 0, 64, 0));
        p.setWalkSpeed(0.2f);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerChangedWorldEvent(p, server.getWorld("world")));
        server.getScheduler().performTicks(3);
        assertEquals(0.25f, p.getWalkSpeed(), 0.001f, "월드 이동 직후 바로 복구");
        // 이벤트 없이 되돌려져도 1초 안에 복구
        p.setWalkSpeed(0.2f);
        server.getScheduler().performTicks(21);
        assertEquals(0.25f, p.getWalkSpeed(), 0.001f, "매초 확인");
        // 버리면 기본 속도
        p.getInventory().clear();
        server.getScheduler().performTicks(21);
        assertEquals(0.2f, p.getWalkSpeed(), 0.001f);
        // 클레이모어 없는 사람의 다른 속도 설정은 건드리지 않음
        q.setWalkSpeed(0.4f);
        server.getScheduler().performTicks(41);
        assertEquals(0.4f, q.getWalkSpeed(), 0.001f);
    }

    @Test
    void announcementsRotateWithButtons() {
        PlayerMock p = server.addPlayer("Listener");
        PlayerMock op = server.addPlayer("AnnOp");
        op.setOp(true);
        server.getScheduler().performTicks(5);
        drain(p);
        // 15분마다 하나씩, 돌아가며
        server.getScheduler().performTicks(20 * 60 * 15 + 20);
        String first = drain(p);
        assertTrue(first.contains("메뉴를 빠르게 여는 방법"), first);
        assertTrue(first.contains("[메뉴 열기]"));
        op.performCommand("공지테스트");
        String second = drain(p);
        assertTrue(second.contains("천공의 심판자"), second);
        op.performCommand("공지테스트");
        assertTrue(drain(p).contains("프리미엄 패스"));
        // 버튼은 클릭 가능
        op.performCommand("공지테스트");   // dailyshop 은 미설치라 건너뜀 -> rules
        net.kyori.adventure.text.Component c;
        boolean click = false;
        while ((c = p.nextComponentMessage()) != null) if (c.clickEvent() != null && c.clickEvent().value().startsWith("/report")) click = true;
        assertTrue(click, "신고하기 버튼");
    }

    private kr.wave.core.module.CrateModule crates() {
        return plugin.module(kr.wave.core.module.CrateModule.class);
    }

    @Test
    void crateSystemFromCrazyCratesConfigs() {
        var cm = crates();
        for (String id : new String[]{"combat", "enderpearl", "Sealedp", "TheRuiner", "chronos", "TheEchoesOfNatural", "CatastropheOfChaos"}) assertNotNull(cm.crate(id), id);
        PlayerMock p = server.addPlayer("Opener");
        PlayerMock admin = server.addPlayer("CrateAdm");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        p.getInventory().clear();
        assertTrue(p.performCommand("상자"));
        assertEquals("아이템 뽑기", title(p));
        var inv = p.getOpenInventory().getTopInventory();
        assertEquals(Material.AMETHYST_SHARD, inv.getItem(10).getType(), "Sealed (Slot 10)");
        assertEquals(Material.REDSTONE, inv.getItem(11).getType(), "Ruiner (Slot 11)");
        assertEquals(Material.NETHER_STAR, inv.getItem(12).getType(), "Chronos (Slot 12)");
        assertEquals(Material.BEACON, inv.getItem(13).getType(), "스페셜 테마 뽑기 버튼 (Slot 13)");
        assertTrue(Msg.name(inv.getItem(13)).contains("스페셜 테마 뽑기"));
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) != null) {
            assertNotEquals(Material.MOSS_BLOCK, inv.getItem(i).getType(), "Echoes 는 메인에 없음");
            assertNotEquals(Material.CRYING_OBSIDIAN, inv.getItem(i).getType(), "Chaos 는 메인에 없음");
        }
        click(p, 13, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("스페셜 테마 뽑기", title(p));
        var th = p.getOpenInventory().getTopInventory();
        assertEquals(Material.MOSS_BLOCK, th.getItem(12).getType(), "Echoes");
        assertEquals(Material.CRYING_OBSIDIAN, th.getItem(14).getType(), "Chaos");
        assertTrue(Msg.name(th.getItem(14)).contains("Catastrophe of Chaos"));
        click(p, 14, ClickType.RIGHT);
        server.getScheduler().performTicks(2);
        assertTrue(title(p).contains("Catastrophe of Chaos"), title(p));
        boolean apo = false, wave = false;
        for (ItemStack it : p.getOpenInventory().getTopInventory().getContents()) if (it != null) {
            if (Msg.name(it).contains("혼돈의 아포칼립스")) apo = true;
            if (Msg.name(it).contains("다크니스 웨이브")) wave = true;
        }
        assertTrue(apo && wave, "구성품에 혼돈 세트");
        GuiSnapshot.save(p, "chaos_preview.json");
        p.performCommand("상자");
        click(p, 13, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        GuiSnapshot.save(p, "theme_menu.json");
        p.performCommand("상자");
        GuiSnapshot.save(p, "crate_menu.json");
        inv = p.getOpenInventory().getTopInventory();
        assertEquals(Material.IRON_SWORD, inv.getItem(28).getType(), "combat (Slot 28)");
        assertEquals(Material.ENDER_PEARL, inv.getItem(29).getType(), "enderpearl (Slot 29)");
        assertTrue(allText(inv).contains("오픈 가능한 상자 : 0"));

        // 우클릭 = 구성품
        click(p, 28, ClickType.RIGHT);
        server.getScheduler().performTicks(2);
        assertTrue(title(p).contains("상자 구성품"), title(p));
        assertEquals(Material.DIAMOND_HELMET, p.getOpenInventory().getTopInventory().getItem(10).getType());
        // 키 없이 좌클릭 = 거부
        p.performCommand("상자");
        click(p, 28, ClickType.LEFT);
        assertTrue(drain(p).contains("키가 부족합니다"));

        // 가상 키 지급 -> 열기 -> 보상
        assertTrue(admin.performCommand("상자 give Opener combat 2"));
        assertEquals(2, cm.virtualKeys(p, cm.crate("combat")));
        p.performCommand("상자");
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("오픈 가능한 상자 : 2"));
        int before = p.getInventory().all(Material.DIAMOND_HELMET).size() + 0;
        click(p, 28, ClickType.LEFT);
        assertEquals(1, cm.virtualKeys(p, cm.crate("combat")), "키 1개 사용");
        assertEquals("다양한 무기 룰렛", title(p));
        server.getScheduler().performTicks(20 * 15);
        int items = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (it != null) items++;
        assertTrue(items >= 1, "보상 지급");
        assertTrue(drain(p).contains("획득했습니다"));

        // 실물 키 (교환권): 우클릭 -> 메뉴, 열면 소모
        p.getInventory().clear();
        p.getInventory().setItem(0, cm.keyItem(cm.crate("TheEchoesOfNatural"), 2));
        p.getInventory().setHeldItemSlot(0);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals("스페셜 테마 뽑기", title(p), "테마 상자 교환권은 테마 메뉴로");
        assertEquals(0, cm.physicalKeys(p, cm.crate("TheEchoesOfNatural")), "실물 키는 계정으로 옮겨짐");
        assertEquals(2, cm.virtualKeys(p, cm.crate("TheEchoesOfNatural")));
        click(p, 12, ClickType.LEFT);
        assertEquals(1, cm.virtualKeys(p, cm.crate("TheEchoesOfNatural")));
        server.getScheduler().performTicks(20 * 15);

        // 천국과 지옥: 야생에서만
        admin.performCommand("상자 give Opener enderpearl 1");
        p.teleport(new org.bukkit.Location(server.getWorld("spawn-world"), 0, 64, 0));
        p.performCommand("상자");
        click(p, 29, ClickType.LEFT);
        assertTrue(drain(p).contains("야생에서만"));
        assertEquals(1, cm.virtualKeys(p, cm.crate("enderpearl")), "거부 시 키 유지");
    }

    @Test
    void specialShopAndShopRedirects() {
        PlayerMock p = server.addPlayer("Buyer");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.exMoney = 100_000;
        d.money = 100_000;
        p.getInventory().clear();
        assertTrue(p.performCommand("상점"));
        var inv = p.getOpenInventory().getTopInventory();
        for (int sl : new int[]{11, 13, 15, 21, 23, 29, 31, 33}) {
            assertTrue(allText(inv).contains("클릭 시 이동됩니다."));
            var lore = inv.getItem(sl).getItemMeta().lore();
            assertEquals(1, lore.size(), "설명은 이동 안내 한 줄: " + sl);
        }
        // 아이템 뽑기 -> 새 상자 메뉴
        click(p, 13, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("아이템 뽑기", title(p));
        // 스페셜 상점
        p.performCommand("상점");
        click(p, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("스페셜 상점", title(p));
        GuiSnapshot.save(p, "specialshop.json");
        click(p, 14, ClickType.LEFT);   // Echoes 교환권 10개 45,000
        assertEquals(55_000, d.exMoney);
        var sp = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.plain(sp.getItem(15).getItemMeta().displayName()).contains("Catastrophe of Chaos"), "혼돈 교환권 1개");
        assertTrue(Msg.plain(sp.getItem(16).getItemMeta().displayName()).contains("Catastrophe of Chaos"), "혼돈 교환권 10개");
        assertEquals(10, crates().virtualKeys(p, crates().crate("TheEchoesOfNatural")), "교환권은 계정에 지급");
        assertEquals(0, crates().physicalKeys(p, crates().crate("TheEchoesOfNatural")));
        click(p, 10, ClickType.LEFT);   // 이동권 1개 5,000
        assertEquals(50_000, d.exMoney);
        int tickets = 0;
        for (ItemStack it : p.getInventory().getContents()) if (Msg.nameIs(it, Items.N_ALTAR_TICKET)) tickets += it.getAmount();
        assertEquals(1, tickets);
        // 룰렛 키 상점 -> 새 시스템 가상 키
        assertTrue(p.performCommand("roulette"));
        click(p, 11, ClickType.LEFT);
        assertEquals(1, crates().virtualKeys(p, crates().crate("combat")));
        // 서버 메뉴의 아이템 뽑기 -> 새 상자 메뉴
        p.performCommand("메뉴");
        click(p, 16, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("아이템 뽑기", title(p));
    }

    @Test
    void crateTenOpenSkipAndBorder() {
        var cm = crates();
        var combat = cm.crate("combat");
        PlayerMock p = server.addPlayer("Mass");
        server.getScheduler().performTicks(5);
        p.getInventory().clear();
        cm.giveKeys(p, combat, 12, false);
        assertTrue(p.performCommand("상자"));
        var inv = p.getOpenInventory().getTopInventory();
        // 테두리만 검은 유리판, 안쪽 빈칸은 비어 있음
        assertEquals(Material.BLACK_STAINED_GLASS_PANE, inv.getItem(0).getType());
        assertEquals(Material.BLACK_STAINED_GLASS_PANE, inv.getItem(17).getType());
        assertNull(inv.getItem(20), "안쪽 빈칸은 유리판 없음");
        for (ItemStack it : inv.getContents()) if (it != null && it.getType().name().endsWith("GLASS_PANE")) assertEquals(Material.BLACK_STAINED_GLASS_PANE, it.getType());
        assertTrue(allText(inv).contains("Shift + 좌클릭 시 10회 오픈됩니다."));

        // Shift + 좌클릭 = 10회
        click(p, 28, ClickType.SHIFT_LEFT);
        assertEquals(2, cm.virtualKeys(p, combat), "10개 사용");
        assertEquals("다양한 무기 룰렛 x10", title(p));
        var g = p.getOpenInventory().getTopInventory();
        assertEquals(Material.FEATHER, g.getItem(31).getType(), "스킵 버튼");
        click(p, 31, ClickType.LEFT);   // 스킵 -> 바로 지급
        int got = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (it != null) got++;
        assertTrue(got >= 1, "10회 보상 지급");
        for (int sl : new int[]{11, 12, 13, 14, 15, 20, 21, 22, 23, 24}) assertNotEquals(Material.BLACK_STAINED_GLASS_PANE, g.getItem(sl).getType(), "결과 공개: " + sl);
        assertTrue(drain(p).contains("10회 결과"));
        assertEquals(Material.LIME_DYE, g.getItem(31).getType(), "완료 버튼");
        // 스킵 후 남은 연출이 다시 지급하지 않음
        int before = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (it != null) before += it.getAmount();
        server.getScheduler().performTicks(20 * 10);
        int after = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (it != null) after += it.getAmount();
        assertEquals(before, after, "중복 지급 없음");

        // 키가 2개뿐이면 Shift+좌클릭은 2회만
        p.performCommand("상자");
        click(p, 28, ClickType.SHIFT_LEFT);
        assertEquals(0, cm.virtualKeys(p, combat));
        assertEquals("다양한 무기 룰렛 x2", title(p));
        server.getScheduler().performTicks(20 * 5);

        // 1회 룰렛 스킵
        cm.giveKeys(p, combat, 1, false);
        p.performCommand("상자");
        click(p, 28, ClickType.LEFT);
        var w = p.getOpenInventory().getTopInventory();
        assertEquals(Material.FEATHER, w.getItem(22).getType());
        assertNull(w.getItem(4) == null ? null : (w.getItem(4).getType() == Material.LIME_STAINED_GLASS_PANE ? w.getItem(4) : null), "초록 유리판 없음");
        click(p, 22, ClickType.LEFT);
        assertTrue(drain(p).contains("획득했습니다"));
        assertEquals(Material.LIME_DYE, w.getItem(22).getType());
    }

    @Test
    void crateNoBroadcastAndPaidShopKeyNames() {
        var cm = crates();
        PlayerMock p = server.addPlayer("Quiet");
        PlayerMock other = server.addPlayer("Other1");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.exMoney = 100_000;
        p.getInventory().clear();
        drain(other);
        cm.giveKeys(p, cm.crate("combat"), 1, false);
        p.performCommand("상자");
        click(p, 28, ClickType.LEFT);
        click(p, 22, ClickType.LEFT);   // 스킵
        assertFalse(drain(other).contains("[상자]"), "전체 메시지 없음");
        // 유료 캐시 상점: 상자 이름으로 된 키, 계정에 지급, 인벤토리 공간 필요 없음
        assertTrue(p.performCommand("yurocash"));
        var inv = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(inv.getItem(21)).contains("Sealed Master Power 키"), Msg.name(inv.getItem(21)));
        assertTrue(Msg.name(inv.getItem(22)).contains("The Ruiner's Grudge 키"), Msg.name(inv.getItem(22)));
        assertTrue(Msg.name(inv.getItem(19)).contains("다양한 무기 룰렛 키"));
        assertTrue(Msg.name(inv.getItem(20)).contains("천국과 지옥 룰렛 키"));
        for (int i = 0; i < 36; i++) p.getInventory().setItem(i, new ItemStack(Material.DIRT, 64));
        click(p, 21, ClickType.LEFT);
        assertEquals(1, cm.virtualKeys(p, cm.crate("Sealedp")), "인벤토리가 가득 차도 계정에 지급");
        assertEquals(95_000, d.exMoney);
    }

    @Test
    void crownAndKillEffectToggles() {
        PlayerMock p = server.addPlayer("Crowner");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.ranks.add("supreme");
        assertTrue(p.performCommand("메뉴"));
        click(p, 22, ClickType.LEFT);   // 프로필
        server.getScheduler().performTicks(2);
        assertEquals("프로필", title(p));
        assertFalse(allText(p.getOpenInventory().getTopInventory()).contains("크라운 처치 알림 표식 ["), "프로필에는 크라운 버튼 없음");
        click(p, 14, ClickType.LEFT);   // 킬 특수 효과
        server.getScheduler().performTicks(2);
        assertEquals("킬 특수 효과 설정", title(p));
        var inv = p.getOpenInventory().getTopInventory();
        assertEquals(45, inv.getSize());
        assertTrue(Msg.name(inv.getItem(10)).contains("Lightning"), "가진 것(Supreme)만 10번 칸부터");
        assertNull(inv.getItem(11), "없는 것은 안 보이고 안쪽은 비워 둠");
        assertFalse(allText(inv).contains("[👑] 크라운") || allText(inv).contains("미보유"), "없는 크라운 표식은 안 보임");
        assertEquals(Gui.FILLER, inv.getItem(9).getType(), "테두리만 판유리");

        // 킬 효과: 적용 -> 다시 클릭하면 해제
        click(p, 10, ClickType.LEFT);
        assertEquals(1, d.killEffect);
        server.getScheduler().performTicks(2);
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("적용 중"));
        click(p, 10, ClickType.LEFT);
        assertEquals(0, d.killEffect, "해제");
        server.getScheduler().performTicks(2);
        click(p, 11, ClickType.LEFT);   // 빈칸
        assertEquals(0, d.killEffect);

        // 크라운: 아이템 사용 -> 목록에 나타남 -> 해제/적용
        p.closeInventory();
        p.getInventory().setItemInMainHand(Items.crownMark());
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertTrue(d.crownOwned && d.crownKill);
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 14, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(Msg.name(p.getOpenInventory().getTopInventory().getItem(11)).contains("크라운 처치 알림 표식"), "Lightning 다음 칸");
        GuiSnapshot.save(p, "kill_owned.json");
        click(p, 11, ClickType.LEFT);
        assertFalse(d.crownKill, "해제");
        server.getScheduler().performTicks(2);
        click(p, 11, ClickType.LEFT);
        assertTrue(d.crownKill, "다시 적용");
    }

    @Test
    void crownKillGrandAndNickToggle() {
        PlayerMock k = server.addPlayer("King");
        PlayerMock v = server.addPlayer("Peon");
        PlayerMock w = server.addPlayer("Watcher");
        server.getScheduler().performTicks(5);
        PlayerData kd = plugin.store().get(k);
        kd.crownOwned = true;
        kd.crownKill = true;
        drain(w);
        k.getInventory().setItemInMainHand(Items.quantumSword());
        v.setKiller(k);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
        net.kyori.adventure.text.Component c;
        StringBuilder sb = new StringBuilder();
        boolean hover = false, scrambled = false;
        while ((c = w.nextComponentMessage()) != null) {
            sb.append(Msg.plain(c)).append('\n');
            if (hasHover(c)) hover = true;
            if (obfuscatedText(c, "King", false) || obfuscatedText(c, "앱솔루트", false)) scrambled = true;
        }
        String all = sb.toString();
        assertFalse(all.contains("CROWN KILL"), all);
        long lines = all.lines().filter(l -> l.contains("👑")).count();
        assertEquals(1, lines, "크라운 알림은 한 줄: " + all);
        assertTrue(all.lines().anyMatch(l -> l.contains("👑") && l.contains("King") && l.contains("Peon") && l.contains("(")), all);
        assertTrue(all.contains("King") && all.contains("Peon"), all);
        assertTrue(hover, "아이템 마우스 정보");
        assertFalse(scrambled, "이름이 깨지지 않음");
        w.assertSoundHeard("block.bell.use");

        // 클레이모어 · 프로스트 그레이브 킬로그에는 왕관 없음
        for (ItemStack wpn : new ItemStack[]{Items.claymoreSd(), Items.frostGrave()}) {
            drain(w);
            k.getInventory().setItemInMainHand(wpn);
            server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
            StringBuilder fb = new StringBuilder();
            boolean goldArrow = false, goldPos2 = false;
            net.kyori.adventure.text.Component cc;
            while ((cc = w.nextComponentMessage()) != null) {
                fb.append(Msg.plain(cc)).append('\n');
                String mm = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(cc).toLowerCase();
                if (Msg.plain(cc).contains("»") && mm.contains("#ffb732")) goldArrow = true;
                if (Msg.plain(cc).contains("(") && (mm.contains("#fff176") || mm.contains("#ffb732"))) goldPos2 = true;
            }
            String fl = fb.toString();
            assertTrue(fl.contains("King") && fl.contains("»") && !fl.contains("👑"), fl);
            assertTrue(goldArrow && goldPos2, "크라운: 화살표 · 좌표 금빛 " + fl);
        }

        // 닉네임 색상: 적용 -> 다시 클릭하면 해제
        kd.nickPapers.add("red");
        k.performCommand("메뉴");
        click(k, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(k, 12, ClickType.LEFT);   // 닉네임 색상 설정
        server.getScheduler().performTicks(2);
        assertEquals("닉네임 색상", title(k));
        var inv = k.getOpenInventory().getTopInventory();
        assertTrue(allText(inv).contains("해제됨"));
        assertFalse(allText(inv).contains("미보유") || allText(inv).contains("Gold"), "가진 것(Red)만");
        click(k, 10, ClickType.LEFT);
        assertEquals(1, kd.nickColor);
        server.getScheduler().performTicks(2);
        assertTrue(allText(k.getOpenInventory().getTopInventory()).contains("적용 중"));
        click(k, 10, ClickType.LEFT);
        assertEquals(0, kd.nickColor, "해제");
        server.getScheduler().performTicks(2);
        click(k, 11, ClickType.LEFT);   // 빈칸
        assertEquals(0, kd.nickColor);
    }

    @Test
    void titleToggle() {
        PlayerMock p = server.addPlayer("Titler");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.titles.add("ace");
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 10, ClickType.LEFT);   // 칭호 설정
        server.getScheduler().performTicks(2);
        assertEquals("칭호 설정", title(p));
        var inv = p.getOpenInventory().getTopInventory();
        assertTrue(allText(inv).contains("해제됨"));
        assertFalse(allText(inv).contains("미보유") || allText(inv).contains("Supreme") || allText(inv).contains("엔드 디멘셔널"), "가진 칭호(Ace)만");
        assertFalse(allText(inv).contains("칭호 제거하기"), "제거 버튼 없음 (다시 클릭하면 해제)");
        click(p, 10, ClickType.LEFT);
        assertEquals("ace", d.activeTitle);
        server.getScheduler().performTicks(2);
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("적용 중"));
        click(p, 10, ClickType.LEFT);
        assertNull(d.activeTitle, "해제");
        server.getScheduler().performTicks(2);
        click(p, 11, ClickType.LEFT);   // 빈칸
        assertNull(d.activeTitle);
        // 여러 개면 예전 화면 순서대로 10, 11, 12 ...
        d.titles.add("7days");
        d.titles.add("peerless");
        p.closeInventory();
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 10, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        var ti = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(ti.getItem(10)).contains("Ace") && Msg.name(ti.getItem(11)).contains("Peerless") && Msg.name(ti.getItem(12)).contains("파수꾼"),
                Msg.name(ti.getItem(10)) + " / " + Msg.name(ti.getItem(11)) + " / " + Msg.name(ti.getItem(12)));
        GuiSnapshot.save(p, "titles_owned.json");
    }

    @Test
    void gradientNickColorsAndCrownPos() {
        PlayerMock k = server.addPlayer("Glow");
        PlayerMock v = server.addPlayer("Vict");
        PlayerMock w = server.addPlayer("Seer");
        server.getScheduler().performTicks(5);
        PlayerData kd = plugin.store().get(k);
        // 변경권 사용 -> 보유 + 적용
        k.getInventory().setItemInMainHand(Items.nickPaper("gradient", "test"));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(k, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, k.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals(5, kd.nickColor);
        assertTrue(kd.nickPapers.contains("gradient"));
        k.getInventory().setItemInMainHand(Items.nickPaper("glacier", "test"));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(k, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, k.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals(6, kd.nickColor);
        k.getInventory().setItemInMainHand(Items.nickPaper("roseshadow", "test"));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(k, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, k.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals(7, kd.nickColor, "Rose Shadow");
        for (String[] nc : new String[][]{{"solarflare", "8"}, {"electricviolet", "9"}}) {
            k.getInventory().setItemInMainHand(Items.nickPaper(nc[0], "test"));
            server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(k, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, k.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
            assertEquals(Integer.parseInt(nc[1]), kd.nickColor, nc[0]);
        }
        assertTrue(kr.wave.core.module.Module.nickName(8, "X", "&f").contains("#FFF06B:#FFB86B:#FF8A9B") && kr.wave.core.module.Module.nickName(9, "X", "&f").contains("#E0A8FF:#A99CFF:#7FD8FF"));
        k.getInventory().setItemInMainHand(Items.nickPaper("roseshadow", "test"));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(k, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, k.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertTrue(kr.wave.core.module.Module.nickName(7, "X", "&f").contains("#FF4D6D:#A4133C:#74182E"), "로즈 섀도 그라데이션");
        // 메뉴: 6개 색상, 그라데이션 미리보기
        k.performCommand("메뉴");
        click(k, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(k, 12, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        var inv = k.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(inv.getItem(10)).contains("Gradient Gold"));
        assertTrue(Msg.name(inv.getItem(11)).contains("Glacier"));
        assertTrue(allText(inv).contains("적용 중"));
        GuiSnapshot.save(k, "nick_owned.json");
        click(k, 10, ClickType.LEFT);
        assertEquals(5, kd.nickColor, "Gradient Gold 적용");
        // 채팅 이름이 그라데이션으로 (색이 섞여 있어야 함)
        drain(w);
        chatAndWait(k, "hello");
        net.kyori.adventure.text.Component c;
        boolean grad = false;
        while ((c = w.nextComponentMessage()) != null) {
            String mm = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(c);
            if (mm.contains("Glow") || mm.contains("G</")) grad = grad || mm.toLowerCase().contains("#fff") || mm.toLowerCase().contains("#ff");
        }
        assertTrue(grad, "그라데이션 닉네임");

        // 크라운 + 클레이모어: 클레이모어 형식 그대로, 좌표만 금빛
        kd.crownOwned = true;
        kd.crownKill = true;
        drain(w);
        k.getInventory().setItemInMainHand(Items.claymoreSd());
        v.setKiller(k);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
        StringBuilder sb = new StringBuilder();
        boolean goldPos = false;
        while ((c = w.nextComponentMessage()) != null) {
            sb.append(Msg.plain(c)).append('\n');
            String mm = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(c).toLowerCase();
            if (Msg.plain(c).contains("클레이모어") && (mm.contains("#fff176") || mm.contains("#ffb732") || mm.contains("#ffd"))) goldPos = true;
        }
        String all = sb.toString();
        assertFalse(all.contains("👑"), "클레이모어 형식에는 왕관 없음: " + all);
        assertTrue(all.contains("클레이모어"), all);
        assertTrue(goldPos, "좌표 금빛");
    }

    private static net.kyori.adventure.text.Component findWithText(net.kyori.adventure.text.Component c, String text) {
        if (c instanceof net.kyori.adventure.text.TextComponent t && t.content().contains(text)) return c;
        for (var ch : c.children()) {
            var f = findWithText(ch, text);
            if (f != null) return f;
        }
        return null;
    }

    /** text 를 감싸는 가장 가까운 조상 중 hover 가 있는 것 */
    private static net.kyori.adventure.text.Component hoverOwner(net.kyori.adventure.text.Component c, String text) {
        if (c.hoverEvent() != null && Msg.plain(c).contains(text)) return c;
        for (var ch : c.children()) {
            var f = hoverOwner(ch, text);
            if (f != null) return f;
        }
        return null;
    }

    @Test
    void gradientNameNotScrambledAndNameHover() {
        PlayerMock k = server.addPlayer("Mint");
        PlayerMock v = server.addPlayer("Solar");
        PlayerMock w = server.addPlayer("Eye");
        server.getScheduler().performTicks(5);
        PlayerData kd = plugin.store().get(k);
        kd.nickColor = 6;   // Glacier (그라데이션) - 예전에는 &k 가 이어져 이름이 깨졌음
        kd.level = 7;
        for (ItemStack tool : new ItemStack[]{Items.claymoreSd(), Items.frostGrave(), Items.quantumSword()}) {
            drain(w);
            k.getInventory().setItemInMainHand(tool);
            v.setKiller(k);
            server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
            net.kyori.adventure.text.Component c;
            boolean checked = false;
            while ((c = w.nextComponentMessage()) != null) {
                if (!Msg.plain(c).contains("Mint") || !Msg.plain(c).contains("Solar")) continue;
                assertFalse(obfuscatedText(c, "M", false) || obfuscatedText(c, "Solar", false), "이름이 깨지면 안 됨 (" + Msg.name(tool) + ")");
                var owner = hoverOwner(c, "Mint");
                assertNotNull(owner, "처치자 이름 마우스 정보");
                String info = Msg.plain((net.kyori.adventure.text.Component) owner.hoverEvent().value());
                assertTrue(info.contains("Mint") && info.contains("랭크 : ") && info.contains("소속 팀 : ") && info.contains("클릭 : 플레이어 정보 보기")
                        && info.contains("Shift+클릭 : 귓속말 보내기") && !info.contains("레벨") && !info.contains("칭호"), info);
                assertEquals("/정보 Mint", owner.clickEvent().value(), "클릭 = 플레이어 정보");
                assertEquals("/귓 Mint ", owner.insertion(), "Shift+클릭 = 귓속말 입력");
                assertNotNull(hoverOwner(c, "Solar"), "상대 이름 마우스 정보");
                checked = true;
            }
            assertTrue(checked, Msg.name(tool));
        }
        // 채팅 이름도
        drain(w);
        k.chat("hi");
        for (int i = 0; i < 20; i++) {   // 채팅은 비동기 -> 다음 틱에 처리
            try {
                server.getScheduler().waitAsyncEventsFinished();
            } catch (Throwable ignored) {
            }
            server.getScheduler().performTicks(1);
        }
        net.kyori.adventure.text.Component c;
        boolean ok = false;
        while ((c = w.nextComponentMessage()) != null) {
            var owner = hoverOwner(c, "Mint");
            if (owner != null && owner.clickEvent() != null && owner.clickEvent().value().equals("/정보 Mint") && "/귓 Mint ".equals(owner.insertion())) ok = true;
        }
        assertTrue(ok, "채팅 이름: 클릭 = 정보, Shift+클릭 = 귓속말");
    }

    @Test
    void overlordRewards() {
        PlayerMock p = server.addPlayer("Lord");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        p.getInventory().clear();
        var ol = plugin.module(kr.wave.core.module.OverlordModule.class);
        // 잠김
        d.exMoneyTotal = 900_000;
        assertEquals(0, ol.insignias(d), "Ultimate 전에는 잠김");
        assertTrue(p.performCommand("오버로드"));
        assertEquals("Over Lord", title(p));
        click(p, 11, ClickType.LEFT);
        assertTrue(d.overlordClaimed.isEmpty());
        // Ultimate + 500,000 + 75,000 x 3 = 휘장 3개
        d.ranks.add("ultimate");
        d.exMoneyTotal = 500_000 + 75_000 * 3 + 10;
        assertEquals(3, ol.insignias(d));
        long money = d.money;
        p.performCommand("오버로드");
        click(p, 11, ClickType.LEFT);   // ★1
        assertEquals(money + 500_000, d.money);
        click(p, 11, ClickType.LEFT);   // 중복 수령 불가
        assertEquals(money + 500_000, d.money);
        server.getScheduler().performTicks(2);
        click(p, 12, ClickType.LEFT);   // ★2 이동권 10
        int tickets = 0;
        for (ItemStack it : p.getInventory().getContents()) if (Msg.nameIs(it, Items.N_ALTAR_TICKET)) tickets += it.getAmount();
        assertEquals(10, tickets);
        server.getScheduler().performTicks(2);
        click(p, 13, ClickType.LEFT);   // ★3 키 30
        assertEquals(30, crates().virtualKeys(p, crates().crate("TheEchoesOfNatural")));
        server.getScheduler().performTicks(2);
        click(p, 14, ClickType.LEFT);   // ★4 휘장 부족
        assertFalse(d.overlordClaimed.contains(4));
        // 휘장 10개
        d.exMoneyTotal = 500_000 + 75_000 * 10;
        for (int sl : new int[]{14, 15, 20, 21, 22, 23, 24}) {
            p.performCommand("오버로드");
            click(p, sl, ClickType.LEFT);
            server.getScheduler().performTicks(2);
        }
        assertEquals(10, d.overlordClaimed.size());
        assertEquals(3, d.backpackRows, "★4 배낭 3줄");
        assertTrue(d.crownOwned && d.crownKill, "★8 크라운");
        assertTrue(d.nickPapers.contains("gradient"), "★9 Gradient Gold 영구");
        assertEquals(5, d.nickColor);
        // 배낭 3줄
        p.closeInventory();
        assertTrue(p.performCommand("배낭"));
        assertEquals(27, p.getOpenInventory().getTopInventory().getSize());
        p.closeInventory();
        // 교환권 설명 (렌더링용 스냅샷)
        for (ItemStack vv : new ItemStack[]{Items.legendVoucher(), Items.mythicVoucher()}) {
            String lore = String.join("\n", vv.getItemMeta().lore().stream().map(Msg::plain).toList());
            assertTrue(lore.contains("우클릭") && lore.contains("교환권 1장이 사라집니다") && !lore.contains("<"), lore);
        }
        Gui vg = new Gui(3, "&8교환권");
        vg.set(11, Items.legendVoucher()).set(15, Items.mythicVoucher());
        vg.open(p);
        GuiSnapshot.save(p, "vouchers.json");
        p.closeInventory();
        // ★10 전설의 무기 교환권 -> 클레이모어 선택
        int slotV = -1;
        for (int i = 0; i < 36; i++) if (Msg.nameIs(p.getInventory().getItem(i), Items.N_MYTHIC_VOUCHER)) slotV = i;
        assertTrue(slotV >= 0 && slotV < 9, "교환권이 핫바에 있음: " + slotV);
        p.getInventory().setHeldItemSlot(slotV);
        ItemStack v = p.getInventory().getItemInMainHand();
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, v, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals("전설의 무기 교환", title(p));
        var mi = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(mi.getItem(11)).contains("초승달의 서약"), "스킬 -> 천공 -> 프로스트");
        assertTrue(Msg.name(mi.getItem(13)).contains("천공의 심판자 클레이모어"));
        assertTrue(Msg.name(mi.getItem(15)).contains("프로스트 그레이브"));
        PlayerMock watcher = server.addPlayer("Watch2");
        server.getScheduler().performTicks(2);
        drain(watcher);
        click(p, 13, ClickType.LEFT);
        String seen = drain(watcher);
        assertTrue(seen.contains("Arbiter of Heaven") && seen.contains("전설의 무기 교환권"), "제단과 같은 획득 연출: " + seen);
        boolean clay = false, still = false;
        for (ItemStack it : p.getInventory().getContents()) {
            if (Msg.nameIs(it, Items.N_CLAYMORE_SD)) clay = true;
            if (Msg.nameIs(it, Items.N_MYTHIC_VOUCHER)) still = true;
        }
        assertTrue(clay);
        assertFalse(still, "교환권 소모");
        // 프로스트 그레이브로 교환해도 획득 공지 (이미 공지된 적이 있어도)
        plugin.store().get(p).collectionAnnounced[4] = true;
        p.getInventory().setItemInMainHand(Items.mythicVoucher());
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        drain(watcher);
        click(p, 15, ClickType.LEFT);
        seen = drain(watcher);
        assertTrue(seen.contains("Glacier Storm") && seen.contains("전설의 무기 교환권"), "프로스트 교환 공지: " + seen);
        plugin.module(kr.wave.core.module.CollectionModule.class).secondTick();
        assertFalse(drain(watcher).contains("Glacier Storm"), "두 번 공지하지 않음");
        // ★5 Legendary 교환권: 얼어붙은 제왕 -> 파괴 -> 공허 -> 철학자
        int slotL = -1;
        for (int i = 0; i < 36; i++) if (Msg.nameIs(p.getInventory().getItem(i), Items.N_LEGEND_VOUCHER)) slotL = i;
        assertTrue(slotL >= 0 && slotL < 9, "[👑] Legendary 교환권: " + slotL);
        p.getInventory().setHeldItemSlot(slotL);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        var li = p.getOpenInventory().getTopInventory();
        assertEquals(36, li.getSize());
        assertTrue(Msg.name(li.getItem(10)).contains("얼어붙은 제왕의 검"));
        assertTrue(Msg.name(li.getItem(19)).contains("얼어붙은 제왕의 날개"));
        assertTrue(Msg.name(li.getItem(12)).contains("파괴의 낫"));
        assertTrue(Msg.name(li.getItem(21)).contains("재앙의 서막 바지"));
        assertTrue(Msg.name(li.getItem(14)).contains("공허의 속삭임"));
        assertTrue(Msg.name(li.getItem(23)).contains("뒤틀린 차원의 갑옷"));
        assertTrue(Msg.name(li.getItem(16)).contains("아리스토텔레스"));
        assertTrue(Msg.name(li.getItem(25)).contains("러셀의 패러독스"));
        click(p, 21, ClickType.LEFT);   // 방어구 선택
        boolean pants = false;
        for (ItemStack it : p.getInventory().getContents()) if (Msg.nameIs(it, Items.N_RUINER_PANTS)) pants = true;
        assertTrue(pants, "세트 방어구로 교환");
        // ★7 OVER LORD 칭호 (받으면 바로 달림 → 특수 기능: 입장 메시지)
        assertTrue(plugin.store().get(p).titles.contains("overlord") && "overlord".equals(plugin.store().get(p).activeTitle));
        // (테스트 서버는 모든 접속을 첫 접속으로 처리해 입장 메시지를 지우므로 오버 로드 처리만 직접 호출)
        var je = new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.text("x"));
        ol.onJoin(je);
        String joinSeen = Msg.plain(je.joinMessage());
        assertTrue(joinSeen.contains("OVER LORD") && joinSeen.contains("Lord") && joinSeen.contains("님이 접속했습니다"), joinSeen);
        assertFalse(obfuscatedText(je.joinMessage(), "Lord", false), "이름이 깨지지 않음");
        // 랭크 메뉴에 오버 로드 버튼
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 16, ClickType.LEFT);   // 랭크 확인
        server.getScheduler().performTicks(2);
        assertTrue(Msg.name(p.getOpenInventory().getTopInventory().getItem(22)).contains("OVER LORD"));
    }

    @Test
    void newbiePassLimitAndWhisperReply() {
        PlayerMock a = server.addPlayer("Wa");
        PlayerMock b = server.addPlayer("Wb");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(a);
        d.exMoney = 10_000;
        a.getInventory().clear();
        a.performCommand("yurocash");
        click(a, 28, ClickType.LEFT);
        assertEquals(7_000, d.exMoney);
        server.getScheduler().performTicks(2);
        click(a, 28, ClickType.LEFT);
        assertEquals(7_000, d.exMoney, "두 번째 구매 불가");
        assertTrue(allText(a.getOpenInventory().getTopInventory()).contains("이미 구매했습니다"));
        // 귓속말: 받은 사람은 이름 클릭으로 답장
        drain(b);
        assertTrue(a.performCommand("귓 Wb 안녕"));
        net.kyori.adventure.text.Component c;
        boolean reply = false;
        while ((c = b.nextComponentMessage()) != null) {
            var owner = hoverOwner(c, "Wa");
            if (owner != null && owner.clickEvent() != null && owner.clickEvent().value().equals("/귓 Wa ")) reply = true;
        }
        assertTrue(reply, "보낸 사람 이름 클릭 = 답장");
        drain(a);
        assertTrue(b.performCommand("답장 반가워"));
        assertTrue(drain(a).contains("반가워"));
    }

    private org.bukkit.event.entity.EntityDamageByEntityEvent hitEv(PlayerMock a, org.bukkit.entity.LivingEntity v) {
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(a, v, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(a).withDirectEntity(a).build(), 4.0);
        server.getPluginManager().callEvent(ev);
        return ev;
    }

    @Test
    void claymoreTrueDamage() {
        PlayerMock a = server.addPlayer("DmgA");
        PlayerMock v = server.addPlayer("DmgV");
        server.getScheduler().performTicks(5);
        a.getInventory().setItemInMainHand(Items.claymoreSd());
        plugin.getConfig().set("weapons.claymore.judgment-damage", 0.0);
        // 체력 40 (하트 20칸): 방어구 무시 20 제거 -> 20
        var hp = v.getAttribute(org.bukkit.Registry.ATTRIBUTE.get(org.bukkit.NamespacedKey.minecraft("max_health")));
        hp.setBaseValue(40);
        v.setHealth(40.0);
        v.getInventory().setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
        var ev = hitEv(a, v);
        assertEquals(20.0, v.getHealth(), 0.001, "하트 10칸 제거 (방어구 무시)");
        assertTrue(ev.getDamage() < 0.01, "바닐라 피해는 없음");
        // 남은 체력 10칸 이하 -> 1칸 남김
        v.setHealth(15.0);
        hitEv(a, v);
        assertEquals(2.0, v.getHealth(), 0.001, "1칸 남기기");
        // 이미 1칸 이하 -> 일반 공격으로 마무리 가능
        v.setHealth(2.0);
        var ev3 = hitEv(a, v);
        assertEquals(2.0, v.getHealth(), 0.001);
        assertEquals(4.0, ev3.getDamage(), 0.001, "일반 데미지 그대로");
        // 몬스터는 hit-damage 설정
        plugin.getConfig().set("weapons.claymore.hit-damage", 9.0);
        var z = server.getWorld("world").spawn(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0), org.bukkit.entity.Zombie.class);
        assertEquals(9.0, hitEv(a, z).getDamage(), 0.001);
        plugin.getConfig().set("weapons.claymore.hit-damage", 0);
        plugin.getConfig().set("weapons.claymore.judgment-damage", 6.0);
    }

    private void killWith(PlayerMock k, PlayerMock v, ItemStack tool) {
        k.getInventory().setItemInMainHand(tool);
        v.setKiller(k);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
    }

    @Test
    void crownOverridesKillEffectAndWorksWithSpecialWeapons() {
        PlayerMock k = server.addPlayer("Kfx");
        PlayerMock v = server.addPlayer("Vfx");
        server.getScheduler().performTicks(5);
        PlayerData kd = plugin.store().get(k);
        kd.killEffect = 3;   // Explosion (처치자에게 위더 소리)
        // 크라운 꺼짐: 기존 킬 효과
        killWith(k, v, Items.quantumSword());
        k.assertSoundHeard("entity.wither.spawn");
        k.clearSounds();
        // 크라운 켜짐: 기존 킬 효과 없음, 크라운 연출
        kd.crownOwned = true;
        kd.crownKill = true;
        killWith(k, v, Items.quantumSword());
        k.assertSoundHeard("ui.toast.challenge_complete");
        assertFalse(k.getHeardSounds().stream().anyMatch(sd -> sd.getSound().toString().contains("wither.spawn")), "크라운이면 기존 킬 효과 없음");
        // 클레이모어 / 프로스트로 죽여도 크라운 연출
        for (ItemStack tool : new ItemStack[]{Items.claymoreSd(), Items.frostGrave()}) {
            k.clearSounds();
            killWith(k, v, tool);
            k.assertSoundHeard("ui.toast.challenge_complete");
        }
        // 크라운 끄면 클레이모어로도 기존 킬 효과
        kd.crownKill = false;
        k.clearSounds();
        killWith(k, v, Items.claymoreSd());
        k.assertSoundHeard("entity.wither.spawn");
    }

    @Test
    void hiddenCommandsForPlayers() {
        PlayerMock p = server.addPlayer("Plain");
        PlayerMock op = server.addPlayer("OpGuy");
        op.setOp(true);
        server.getScheduler().performTicks(5);
        java.util.Collection<String> cmds = new java.util.ArrayList<>(java.util.List.of("wave", "cashgive", "상자", "메뉴", "wavecore:메뉴", "전리품설정", "귓"));
        var e = new org.bukkit.event.player.PlayerCommandSendEvent(p, cmds);
        server.getPluginManager().callEvent(e);
        assertFalse(cmds.contains("wave"), "관리자 명령어 숨김");
        assertFalse(cmds.contains("cashgive"));
        assertFalse(cmds.contains("전리품설정"));
        assertFalse(cmds.contains("wavecore:메뉴"), "플러그인:명령어 숨김");
        assertTrue(cmds.contains("메뉴") && cmds.contains("상자") && cmds.contains("귓"), "일반 명령어는 보임");
        java.util.Collection<String> opCmds = new java.util.ArrayList<>(java.util.List.of("wave", "cashgive"));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerCommandSendEvent(op, opCmds));
        assertEquals(2, opCmds.size(), "관리자는 전부 보임");
    }

    @Test
    void collectionRenewal() {
        PlayerMock p = server.addPlayer("Collector");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        p.getInventory().clear();
        assertTrue(p.performCommand("컬렉션"));
        var inv = p.getOpenInventory().getTopInventory();
        for (int sl : new int[]{10, 12, 14, 16, 20, 22, 24}) assertNotNull(inv.getItem(sl), "컬렉션 칸 " + sl);
        assertTrue(Msg.name(inv.getItem(14)).contains("Whisper of the Void"));
        assertTrue(Msg.name(inv.getItem(24)).contains("Glacier Storm"));
        // 아이템을 가지면 수집 기록 (버려도 유지)
        p.closeInventory();
        p.getInventory().addItem(Items.frostGrave());
        server.getScheduler().performTicks(25);
        p.getInventory().clear();
        server.getScheduler().performTicks(25);
        p.performCommand("컬렉션");
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("보상 수령 가능"));
        click(p, 24, ClickType.LEFT);   // Glacier Storm
        server.getScheduler().performTicks(2);
        assertEquals("Glacier Storm", title(p));
        {   // 상태 문구 앞 빈 줄은 한 줄만
            var lore = p.getOpenInventory().getTopInventory().getItem(13).lore();
            for (int i = 1; i < lore.size(); i++)
                assertFalse(Msg.plain(lore.get(i)).isBlank() && Msg.plain(lore.get(i - 1)).isBlank(), "빈 줄 두 개 연속");
            assertTrue(Msg.plain(lore.get(lore.size() - 1)).contains("상태"));
        }
        GuiSnapshot.save(p, "collection_sub.json");
        click(p, 31, ClickType.LEFT);   // 보상
        boolean book = false, paper = false;
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null) continue;
            if (Msg.name(it).contains("[칭호]") && Msg.name(it).contains("빙하의 군주")) book = true;
            if (Msg.name(it).contains("닉네임 색상 변경권") && Msg.name(it).contains("Glacier")) paper = true;
        }
        assertTrue(book, "칭호북");
        assertTrue(paper, "Glacier 닉네임 색상권");
        assertTrue(d.collectionClaimed.contains("glacier"));
        // 두 번 받기 불가
        int before = 0;
        for (ItemStack it : p.getInventory().getContents()) if (it != null) before++;
        server.getScheduler().performTicks(2);
        click(p, 31, ClickType.LEFT);
        int after = 0;
        for (ItemStack it : p.getInventory().getContents()) if (it != null) after++;
        assertEquals(before, after);
        // 미완성 컬렉션은 보상 불가 (Sealed: 검만)
        p.getInventory().clear();
        p.getInventory().addItem(Items.sealedSword());
        server.getScheduler().performTicks(25);
        p.performCommand("컬렉션");
        click(p, 10, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 31, ClickType.LEFT);
        assertFalse(d.collectionClaimed.contains("sealed"));
        // 칭호북 사용 -> 칭호 보유 + 적용
        p.closeInventory();
        p.getInventory().clear();
        p.getInventory().setItemInMainHand(Items.collectionTitleBook("void", "Whisper of the Void"));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertTrue(d.titles.contains("void"));
        assertEquals("void", d.activeTitle);
    }

    @Test
    void guideBookOnFirstJoin() {
        plugin.getConfig().set("attendance.enabled", true);
        plugin.getConfig().set("links.discord", "https://discord.gg/x");
        java.util.List<net.kyori.adventure.inventory.Book> opened = new java.util.ArrayList<>();
        PlayerMock p = new PlayerMock(server, "Newbie2") {
            @Override
            public void openBook(net.kyori.adventure.inventory.Book b) {
                opened.add(b);
            }
        };
        server.addPlayer(p);
        server.getScheduler().performTicks(70);
        assertEquals(0, opened.size(), "접속 타이틀이 끝나기 전에는 열지 않음");
        assertTrue(p.performCommand("메뉴"));
        server.getScheduler().performTicks(40);
        assertEquals(0, opened.size(), "메뉴를 보는 동안에는 기다림");
        assertTrue(guiOpen(p), "열어 둔 메뉴를 닫지 않음");
        p.closeInventory();
        server.getScheduler().performTicks(20);
        assertEquals(1, opened.size(), "첫 접속 안내 책");
        assertTrue(p.performCommand("가이드"));
        assertEquals(2, opened.size());

        var pages = opened.get(0).pages();
        assertEquals(4, pages.size());
        assertTrue(Msg.plain(pages.get(0)).contains("Newbie2 님,"));
        assertTrue(Msg.plain(pages.get(1)).contains("30,000 캐시"));
        java.util.List<String> clicks = new java.util.ArrayList<>();
        for (var page : pages) {
            String text = Msg.plain(page);
            assertFalse(text.contains("<") || text.contains("&"), text);
            String[] lines = text.split("\n", -1);
            assertTrue(lines.length <= 14, text);
            for (String l : lines) assertTrue(kr.wave.core.module.TutorialModule.width(l, true) <= 114 || kr.wave.core.module.TutorialModule.width(l, false) <= 108, l);
            for (var c : page.iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST))
                if (c.clickEvent() != null) clicks.add(c.clickEvent().toString());
        }
        String all = String.join(" ", clicks);
        for (String want : new String[]{"/튜토리얼", "/메뉴", "/레이드", "/직업", "/강화", "/팀", "/출석", "/디스코드", "change_page"}) assertTrue(all.contains(want), want + " / " + all);

        // 다시 접속하면 뜨지 않음
        p.disconnect();
        p.reconnect();
        server.getScheduler().performTicks(100);
        assertEquals(2, opened.size(), "두 번째 접속에는 안 뜸");

        // 관리자 테스트: 권한 있는 사람만, 책만 다시 뜨고 데이터 · 가방은 그대로
        p.performCommand("첫접속테스트");
        server.getScheduler().performTicks(100);
        assertEquals(2, opened.size(), "일반 플레이어는 사용 불가");
        p.setOp(true);
        PlayerData d = plugin.store().get(p);
        long newbie = d.newbieStart, money = d.money;
        int level = d.level = 7;
        ItemStack[] inv = p.getInventory().getContents();
        assertTrue(p.performCommand("첫접속테스트"));
        server.getScheduler().performTicks(100);
        assertEquals(3, opened.size(), "관리자 테스트로 책이 다시 뜸");
        assertArrayEquals(inv, p.getInventory().getContents());
        assertEquals(level, d.level);
        assertEquals(newbie, d.newbieStart);
        assertEquals(money, d.money);
        plugin.getConfig().set("links.discord", "");
        assertFalse(Msg.plain(plugin.module(kr.wave.core.module.TutorialModule.class).guide(p).pages().get(3)).contains("디스코드"), "주소가 없으면 버튼 숨김");
    }

    @Test
    void tutorialFlowAndReward() {
        PlayerMock p = server.addPlayer("Newbie1");
        server.getScheduler().performTicks(30);
        PlayerData d = plugin.store().get(p);
        assertTrue(d.tutorialStarted, "첫 접속 시 자동 시작");
        long money = d.money;
        p.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerSwapHandItemsEvent(p, new ItemStack(Material.AIR), new ItemStack(Material.AIR)));
        click(p, 13, ClickType.LEFT);   // 이동 메뉴
        server.getScheduler().performTicks(2);
        p.performCommand("상점");
        p.performCommand("배낭");
        p.closeInventory();
        p.performCommand("상자");
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerCommandPreprocessEvent(p, "/pass"));
        p.performCommand("컬렉션");
        assertEquals(7, d.tutorialSteps.size());
        assertFalse(d.tutorialFinished);
        p.closeInventory();
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerChangedWorldEvent(p, server.getWorld("spawn-world")));
        assertTrue(d.tutorialFinished, "모든 단계 완료");
        assertEquals(money + 30_000, d.money, "보상 캐시");
        boolean pack = false;
        for (ItemStack it : p.getInventory().getContents()) if (Msg.nameIs(it, Items.N_NEWBIE_PACKAGE)) pack = true;
        assertTrue(pack, "뉴비 지원 패키지");
        assertTrue(p.performCommand("튜토리얼"));
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("튜토리얼을 완료했습니다"));
    }

    @Test
    void noColoredGlassPanes() {
        PlayerMock p = server.addPlayer("Panes");
        server.getScheduler().performTicks(5);
        for (String c : new String[]{"메뉴", "levelstats", "상점", "컬렉션", "상자", "워프", "오버로드", "튜토리얼"}) {
            p.closeInventory();
            p.performCommand(c);
            server.getScheduler().performTicks(2);
            for (ItemStack it : p.getOpenInventory().getTopInventory().getContents()) {
                if (it != null && it.getType().name().endsWith("GLASS_PANE")) assertEquals(Material.BLACK_STAINED_GLASS_PANE, it.getType(), "/" + c + " 에 색 유리판");
            }
        }
    }

    @Test
    void premiumPassVoucherAndLevelPurchase() {
        MockBukkit.load(com.premiumpass.PremiumPass.class);   // 진짜 PremiumPass
        PlayerMock p = server.addPlayer("PassBuyer");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.exMoney = 100_000;
        p.getInventory().clear();
        com.premiumpass.api.PremiumPassAPI.addLevels(p, 95 - com.premiumpass.api.PremiumPassAPI.getLevel(p));
        assertEquals(95, com.premiumpass.api.PremiumPassAPI.getLevel(p));
        assertTrue(p.performCommand("yurocash"));
        GuiSnapshot.save(p, "paidshop.json");
        var inv = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.plain(inv.getItem(29).getItemMeta().displayName()).contains("프리미엄 패스권") || inv.getItem(29).getItemMeta().getDisplayName().contains("프리미엄 패스권"));
        assertTrue(allText(inv).contains("25,000"));
        assertFalse(allText(inv).contains("패스 레벨 구매"), "유료 캐시 상점에는 레벨 구매 없음");
        for (int i = 10; i <= 13; i++) assertNotNull(inv.getItem(i), "왼쪽부터 채움 " + i);
        click(p, 29, ClickType.LEFT);   // 패스권 25,000
        assertEquals(75_000, d.exMoney);
        assertTrue(java.util.Arrays.stream(p.getInventory().getContents()).anyMatch(it -> it != null && it.getType() == Material.PAPER));
        // 레벨 구매: 1레벨 1,750
        server.getScheduler().performTicks(2);
        assertTrue(p.performCommand("패스레벨구매"));   // /pass 메뉴의 레벨 구매 버튼이 실행하는 명령어
        server.getScheduler().performTicks(2);
        assertEquals("패스 레벨 구매", title(p));
        GuiSnapshot.save(p, "passlevel.json");
        click(p, 11, ClickType.LEFT);   // +1
        assertEquals(96, com.premiumpass.api.PremiumPassAPI.getLevel(p));
        assertEquals(75_000 - 1_750, d.exMoney);
        server.getScheduler().performTicks(2);
        click(p, 15, ClickType.LEFT);   // +10 -> 최대 100 까지 4레벨만, 4 x 1,750
        assertEquals(100, com.premiumpass.api.PremiumPassAPI.getLevel(p));
        assertEquals(75_000 - 1_750 * 5, d.exMoney, "최대 레벨까지만 결제");
        server.getScheduler().performTicks(2);
        click(p, 11, ClickType.LEFT);   // 최대 -> 결제 안 됨
        assertEquals(75_000 - 1_750 * 5, d.exMoney);
        // 명령어로도 열림 (PremiumPass 메뉴 버튼이 이 명령어를 실행)
        p.closeInventory();
        assertTrue(p.performCommand("패스레벨구매"));
        assertEquals("패스 레벨 구매", title(p));
    }

    @Test
    void arbiterTitleAndChronosScreen() {
        assertTrue(Msg.plainOf(Items.COLLECTION_TITLES[5][1]).contains("천공의 심판자"));
        PlayerMock p = server.addPlayer("Chrono");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        p.getInventory().clear();
        p.getInventory().addItem(Items.claymoreSd());
        server.getScheduler().performTicks(25);
        p.performCommand("컬렉션");
        GuiSnapshot.save(p, "collection.json");
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("1 / 1"), "Arbiter: 클레이모어만으로 완성");
        // 크로노스 강화 화면: 빈 상태, 칼날 올린 상태
        p.getInventory().clear();
        p.getInventory().setItem(0, Items.chronos(1));
        for (int i = 0; i < 4; i++) p.getInventory().addItem(Items.timeShard());
        p.getInventory().addItem(new ItemStack(Material.NETHERITE_SCRAP, 3));
        assertTrue(p.performCommand("chronosupgr"));
        GuiSnapshot.save(p, "chronos_empty.json");
        clickBottom(p, 0);
        GuiSnapshot.save(p, "chronos.json");
        var inv = p.getOpenInventory().getTopInventory();
        assertEquals(1, Items.chronosStage(inv.getItem(11)));
        assertTrue(Msg.name(inv.getItem(13)).contains("재료가 부족"), Msg.name(inv.getItem(13)));
        assertTrue(Msg.name(inv.getItem(21)).contains("✘") && Msg.name(inv.getItem(21)).contains("x10"), Msg.name(inv.getItem(21)));
        assertTrue(Msg.name(inv.getItem(23)).contains("✔") && Msg.name(inv.getItem(23)).contains("네더라이트 파편"), Msg.name(inv.getItem(23)));
        assertEquals(2, Items.chronosStage(inv.getItem(15)), "결과 미리보기 +2");
        assertEquals(Material.ARROW, inv.getItem(12).getType());
    }

    @Test
    void shopScreens() {
        PlayerMock p = server.addPlayer("Shopper");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.money = 52_300;
        d.exMoney = 31_500;
        for (String[] c : new String[][]{{"상점", "mainshop"}, {"combatshop", "combatshop"}, {"ore", "oreshop"}, {"enchantbook", "enchantshop"}, {"eat", "foodshop"}}) {
            assertTrue(p.performCommand(c[0]));
            GuiSnapshot.save(p, c[1] + ".json");
            String t = allText(p.getOpenInventory().getTopInventory());
            assertFalse(t.contains("구매 가격:") || t.contains(" Cash"), c[0] + " 옛 가격 표시 남음: " + t);
        }
        assertTrue(p.performCommand("yurocash"));
        assertFalse(allText(p.getOpenInventory().getTopInventory()).contains(" Cash"));
    }

    private void chatAndWait(PlayerMock p, String msg) {
        p.chat(msg);
        for (int i = 0; i < 20; i++) {
            try {
                server.getScheduler().waitAsyncEventsFinished();
            } catch (Throwable ignored) {
            }
            server.getScheduler().performTicks(1);
        }
    }

    @Test
    void teamGui() {
        PlayerMock a = server.addPlayer("Master");
        PlayerMock b = server.addPlayer("Joiner");
        server.getScheduler().performTicks(5);
        PlayerData da = plugin.store().get(a);
        da.money = 50_000;
        assertTrue(a.performCommand("팀"));
        assertEquals("팀", title(a));
        click(a, 11, ClickType.LEFT);                 // 팀 만들기 -> 채팅으로 이름
        chatAndWait(a, "x");                          // 너무 짧음 -> 거부
        assertNull(plugin.store().global().teamOf(a.getUniqueId()));
        a.performCommand("팀");
        click(a, 11, ClickType.LEFT);
        chatAndWait(a, "레드팀");
        GlobalData.Team t = plugin.store().global().teamOf(a.getUniqueId());
        assertNotNull(t, "채팅으로 팀 생성");
        assertEquals("레드팀", t.id);
        assertEquals(10_000, da.money);
        server.getScheduler().performTicks(2);
        assertEquals("팀 · 레드팀", title(a));
        // 초대: 플레이어 고르기
        click(a, 12, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("팀원 초대", title(a));
        GuiSnapshot.save(a, "team_invite.json");
        assertTrue(Msg.name(a.getOpenInventory().getTopInventory().getItem(0)).contains("Joiner"));
        click(a, 0, ClickType.LEFT);
        // 초대받은 사람: 팀 없음 화면에서 수락
        assertTrue(b.performCommand("팀"));
        GuiSnapshot.save(b, "team_none.json");
        assertEquals(Material.PAPER, b.getOpenInventory().getTopInventory().getItem(15).getType());
        click(b, 15, ClickType.LEFT);
        assertEquals(t, plugin.store().global().teamOf(b.getUniqueId()));
        // 팀 메뉴: 팀원 목록 (마스터 먼저)
        a.performCommand("팀");
        var inv = a.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(inv.getItem(19)).contains("Master") && Msg.name(inv.getItem(19)).contains("★"));
        assertTrue(Msg.name(inv.getItem(20)).contains("Joiner"));
        assertTrue(allText(inv).contains("팀원 관리"));
        // 팀 채팅 켜기
        click(a, 13, ClickType.LEFT);
        assertEquals("team", da.channel);
        server.getScheduler().performTicks(2);
        // 역할: 명령어로 승급 (팀원 -> 엘리트 -> 부마스터), 강등
        assertTrue(a.performCommand("팀 승급 Joiner"));
        assertEquals("엘리트", t.members.get(b.getUniqueId()));
        a.performCommand("팀 역할 Joiner 부마스터");
        assertEquals("부마스터", t.members.get(b.getUniqueId()));
        b.performCommand("팀 추방 Master");                       // 부마스터는 마스터 추방 불가
        assertTrue(t.members.containsKey(a.getUniqueId()));
        a.performCommand("팀 강등 Joiner");
        assertEquals("엘리트", t.members.get(b.getUniqueId()));
        // 엘리트는 초대 가능, 추방 불가
        PlayerMock c = server.addPlayer("Third");
        server.getScheduler().performTicks(2);
        b.performCommand("팀 초대 Third");
        c.performCommand("팀 수락");
        assertEquals("팀원", t.members.get(c.getUniqueId()));
        b.performCommand("팀 추방 Third");
        assertTrue(t.members.containsKey(c.getUniqueId()), "엘리트는 추방 불가");
        // 접속 중인 팀원 화면
        assertTrue(a.performCommand("팀 접속"));
        assertEquals("접속 중인 팀원 (3/3)", title(a));
        assertTrue(allText(a.getOpenInventory().getTopInventory()).contains("위치 :"));
        GuiSnapshot.save(a, "team_online.json");
        a.performCommand("팀");
        GuiSnapshot.save(a, "team_menu.json");
        assertTrue(Msg.name(a.getOpenInventory().getTopInventory().getItem(20)).contains("◆ Joiner"), "역할 순으로 표시");
        // 팀원 관리 화면 (GUI): 승급 -> 부마스터
        click(a, 20, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("팀원 관리 · Joiner", title(a));
        GuiSnapshot.save(a, "team_member.json");
        click(a, 10, ClickType.LEFT);
        assertEquals("부마스터", t.members.get(b.getUniqueId()));
        server.getScheduler().performTicks(2);
        // 부마스터는 팀원을 추방할 수 있음
        b.performCommand("팀 추방 Third");
        assertFalse(t.members.containsKey(c.getUniqueId()));
        // 마스터 넘기기 (Shift + 좌클릭) -> 나는 부마스터
        a.performCommand("팀");
        click(a, 20, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(a, 14, ClickType.LEFT);                 // 그냥 클릭은 안 됨
        assertEquals("부마스터", t.members.get(b.getUniqueId()));
        click(a, 14, ClickType.SHIFT_LEFT);
        assertEquals("마스터", t.members.get(b.getUniqueId()));
        assertEquals("부마스터", t.members.get(a.getUniqueId()));
        assertTrue(a.performCommand("팀 도움말"));
        // 마스터가 탈퇴하면 남은 팀원이 마스터
        server.getScheduler().performTicks(2);
        b.performCommand("팀");
        click(b, 16, ClickType.LEFT);                 // 그냥 클릭은 탈퇴 안 됨
        assertEquals(t, plugin.store().global().teamOf(b.getUniqueId()));
        click(b, 16, ClickType.SHIFT_RIGHT);
        assertNull(plugin.store().global().teamOf(b.getUniqueId()));
        assertEquals("마스터", t.members.get(a.getUniqueId()));
    }

    @Test
    void echoesKeyLimitsSoulSplitterAndWeaponShop() {
        PlayerMock p = server.addPlayer("Buyer2");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.exMoney = 20_000;
        d.money = 100_000;
        kr.wave.core.module.CrateModule cm = plugin.module(kr.wave.core.module.CrateModule.class);
        assertTrue(p.performCommand("yurocash"));
        var inv = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(inv.getItem(23)).contains("The Echoes of Natural"), Msg.name(inv.getItem(23)));
        assertTrue(allText(inv).contains("영구 구매 제한 : 0/1"), allText(inv));
        click(p, 23, ClickType.LEFT);
        assertEquals(1, cm.virtualKeys(p, cm.crate("TheEchoesOfNatural")));
        assertEquals(15_000, d.exMoney);
        // Soul Splitter: 새 이름/설명, 예전 이름도 인식
        ItemStack ss = Items.soulSplitter(plugin, 120);
        assertTrue(Msg.name(ss).contains("[Harvest] [Lv.♱] 망령 수확자"), Msg.name(ss));
        String lore = String.join("\n", ss.getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore.contains("깃든 망령 : 120 / 250") && lore.contains("✦ 두 번째 각성") && lore.contains("✧ 마지막 각성") && lore.contains("날카로움 VI · 약탈 V"), lore);
        assertEquals(5, ss.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.SHARPNESS));
        ItemStack old = It.of(Material.NETHERITE_SWORD).name("<gradient:#FF0000:#FFA9B4:#6B5760>[✦] [Counter] Soul Splitter</gradient>").build();
        assertTrue(Items.isSoulSplitter(old), "예전 Soul Splitter 도 같은 무기로 인식");
        assertTrue(Items.isSoulSplitter(ss));
        assertTrue(Msg.plain(Msg.lore(Items.soulSplitterLore(300)).get(Msg.lore(Items.soulSplitterLore(300)).size() - 1)).contains("완전 각성"));
        // 무기 상점
        p.getInventory().clear();
        assertTrue(p.performCommand("combatshop"));
        inv = p.getOpenInventory().getTopInventory();
        assertFalse(allText(inv).contains("철퇴") || allText(inv).contains("삼지창"));
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) != null) assertNotEquals(Material.MACE, inv.getItem(i).getType());
        assertTrue(Msg.name(inv.getItem(10)).contains("망령 수확자"));
        assertTrue(Msg.name(inv.getItem(12)).contains("잿불 낙인검"));
        for (int i = 19; i <= 23; i++) assertTrue(inv.getItem(i).getEnchantments().isEmpty(), "인챈트된 장비 없음 " + i);
        for (int i = 19; i <= 25; i++) if (inv.getItem(i) != null) {   // 전투 장비 줄
            assertNotEquals(Material.DIAMOND_SWORD, inv.getItem(i).getType(), "다이아몬드 검 없음");
            assertNotEquals(Material.NETHERITE_SWORD, inv.getItem(i).getType(), "네더라이트 검 없음");
        }
        assertEquals(Material.IRON_AXE, inv.getItem(19).getType());
        assertEquals(Material.FISHING_ROD, inv.getItem(20).getType());
        click(p, 19, ClickType.LEFT);
        assertEquals(97_500, d.money);
        assertTrue(p.getInventory().getItem(p.getInventory().first(Material.IRON_AXE)).getEnchantments().isEmpty());
    }

    @Test
    void emberBrand() {
        PlayerMock p = server.addPlayer("Ember");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.money = 100_000;
        p.getInventory().clear();
        assertTrue(p.performCommand("combatshop"));
        click(p, 12, ClickType.LEFT);
        assertEquals(30_000, d.money);
        ItemStack sword = p.getInventory().getItem(p.getInventory().first(Material.DIAMOND_SWORD));
        assertTrue(Msg.nameHas(sword, Items.N_EMBER));
        assertTrue(sword.getEnchantments().isEmpty() && !sword.getItemMeta().isUnbreakable());
        String el = String.join("\n", sword.getItemMeta().lore().stream().map(Msg::plain).toList());
        assertFalse(el.contains("부서지지 않습니다") || el.contains("회복") || el.contains("타오른다"), el);
        assertTrue(el.contains("등급 : Epic") && el.contains("4~7개"), el);
        plugin.getConfig().set("weapons.ember.min-stacks", 5);
        plugin.getConfig().set("weapons.ember.max-stacks", 5);
        p.getInventory().setItemInMainHand(sword);
        p.closeInventory();
        var z = (org.bukkit.entity.LivingEntity) server.getWorld("world").spawnEntity(new org.bukkit.Location(server.getWorld("world"), 3, 70, 3), org.bukkit.entity.EntityType.ZOMBIE);
        double[] dmg = new double[5];
        for (int i = 0; i < 5; i++) {
            var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, z, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 5.0);
            server.getPluginManager().callEvent(ev);
            dmg[i] = ev.getDamage();
            if (i == 0) {   // 바로 연타 -> 낙인 안 쌓임
                var spam = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, z, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 5.0);
                server.getPluginManager().callEvent(spam);
                assertEquals(5.0, spam.getDamage(), 1e-9);
            }
            try { Thread.sleep(480); } catch (InterruptedException ignored) { }
        }
        for (int i = 0; i < 4; i++) assertEquals(5.0, dmg[i], 1e-9, "적중 " + (i + 1));
        assertEquals(9.0, dmg[4], 1e-9, "설정한 개수(5)에서 낙인 폭발 +4");
        // 기본 4~7: 3번째까지는 절대 폭발하지 않음
        plugin.getConfig().set("weapons.ember.min-stacks", 4);
        plugin.getConfig().set("weapons.ember.max-stacks", 7);
        assertTrue(z.getFireTicks() > 0, "화염");
    }

    @Test
    void umbralChain() {
        plugin.getConfig().set("weapons.shade.chance", 1.0);
        PlayerMock p = server.addPlayer("Chainer");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.money = 60_000;
        p.getInventory().clear();
        assertTrue(p.performCommand("combatshop"));
        var inv = p.getOpenInventory().getTopInventory();
        assertEquals(Items.chainMaterial(), inv.getItem(13).getType());
        assertTrue(Msg.name(inv.getItem(13)).contains("[✦] 그림자 사슬"));
        String lore = String.join("\n", inv.getItem(13).getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore.contains("등급 : Epic") && lore.contains("끌어당기고 묶어버립니다"), lore);
        GuiSnapshot.save(p, "combatshop.json");
        click(p, 13, ClickType.LEFT);
        assertEquals(5_000, d.money);
        p.closeInventory();
        ItemStack chain = p.getInventory().getItem(p.getInventory().first(Items.chainMaterial()));
        p.getInventory().clear();
        p.getInventory().setItemInMainHand(chain);
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 70, 0));
        PlayerMock v = server.addPlayer("Chained");
        v.teleport(new org.bukkit.Location(server.getWorld("world"), 5, 70, 0));
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, v, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 1.0);
        server.getPluginManager().callEvent(ev);
        assertTrue(v.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS), "묶임");
        server.getScheduler().performTicks(5);
        assertTrue(v.getVelocity().getX() < 0, "공격자 쪽으로 끌려옴: " + v.getVelocity());
    }
    @Test
    void echoBell() {
        plugin.getConfig().set("weapons.bell.chance", 1.0);
        PlayerMock p = server.addPlayer("Ringer");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.money = 60_000;
        p.getInventory().clear();
        assertTrue(p.performCommand("combatshop"));
        var inv = p.getOpenInventory().getTopInventory();
        assertEquals(Material.BELL, inv.getItem(14).getType());
        assertTrue(Msg.name(inv.getItem(14)).contains("[✦] 메아리 종"));
        GuiSnapshot.save(p, "combatshop.json");
        click(p, 14, ClickType.LEFT);
        assertEquals(10_000, d.money);
        p.closeInventory();
        p.getInventory().setItemInMainHand(p.getInventory().getItem(p.getInventory().first(Material.BELL)));
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 70, 0));
        PlayerMock v = server.addPlayer("Rung");
        v.teleport(new org.bukkit.Location(server.getWorld("world"), 2, 70, 0));
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, v, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 1.0);
        server.getPluginManager().callEvent(ev);
        assertTrue(v.hasPotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS) && v.hasPotionEffect(org.bukkit.potion.PotionEffectType.NAUSEA));
        assertTrue(v.getVelocity().getX() > 0, "공격자 반대쪽으로 밀려남: " + v.getVelocity());
        server.getScheduler().performTicks(12);
    }
    @Test
    void soulHarvesterMonstersAndLegacyNames() {
        PlayerMock p = server.addPlayer("Harvester");
        server.getScheduler().performTicks(5);
        // 고유 번호가 없는 칼 (상자 보상 등): 처음 처치 때 번호가 붙고 셈
        ItemStack bare = Items.soulSplitterDisplay();
        String lore0 = String.join("\n", bare.getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore0.contains("등급 : Epic") && lore0.contains("플레이어나 몬스터") && !lore0.contains("다음 사냥을 부른다"), lore0);
        p.getInventory().clear();
        p.getInventory().setItemInMainHand(bare);
        var w = server.getWorld("world");
        for (var type : new org.bukkit.entity.EntityType[]{org.bukkit.entity.EntityType.ZOMBIE, org.bukkit.entity.EntityType.SLIME, org.bukkit.entity.EntityType.PIG}) {
            var mob = (org.bukkit.entity.LivingEntity) w.spawnEntity(new org.bukkit.Location(w, 1, 70, 1), type);
            ((org.mockbukkit.mockbukkit.entity.LivingEntityMock) mob).setKiller(p);
            server.getPluginManager().callEvent(new org.bukkit.event.entity.EntityDeathEvent(mob, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), new java.util.ArrayList<>()));
        }
        String lore = String.join("\n", p.getInventory().getItemInMainHand().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore.contains("깃든 망령 : 2 / 50"), "좀비 + 슬라임은 셈, 돼지는 안 셈: " + lore);
        // 예전 영어 이름의 보조 무기: 그대로 작동하고, 쓰는 순간 한국어 이름으로
        plugin.getConfig().set("weapons.bell.chance", 1.0);
        ItemStack old = It.of(Material.BELL).name("<gradient:#FFD86B:#8A6BFF>[✦] Echo Bell</gradient>").build();
        p.getInventory().setItemInMainHand(old);
        PlayerMock v = server.addPlayer("OldVictim");
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, v, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 1.0);
        server.getPluginManager().callEvent(ev);
        assertTrue(v.hasPotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS), "예전 이름도 작동");
        assertTrue(Msg.name(p.getInventory().getItemInMainHand()).contains("[✦] 메아리 종"), Msg.name(p.getInventory().getItemInMainHand()));
        assertTrue(Msg.name(Items.timePiecerWind()).contains("[✦] 시간을 가르는 바람"));
    }
    @Test
    void weaponLoreHighlights() {
        PlayerMock p = server.addPlayer("LoreView");
        server.getScheduler().performTicks(5);
        ItemStack[] all = {Items.claymoreSd(), Items.frostGrave(), Items.newCharacteristic(), Items.sealedSword(), Items.ruinerScythe(), Items.chaosApocalypse(),
                Items.voidBow(), Items.quantumSword(), Items.thunderAxe(), Items.voidChest(), Items.russellHelmet(), Items.chaosHelmet(), Items.natureBoots(), Items.ruinerPants(), Items.auroraBoots(), Items.chronos(5),
                Items.timePiecerWind(), Items.umbralChain(), Items.echoBell(), Items.emberBrand(), Items.soulSplitterDisplay()};
        kr.wave.core.util.Gui g = new kr.wave.core.util.Gui(3, "&8&l무기 · 방어구");
        for (int i = 0; i < all.length; i++) g.set(i, all[i]);
        g.open(p);
        GuiSnapshot.save(p, "weapons.json");
        String chaos = String.join("\n", Items.chaosApocalypse().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(chaos.contains("적의 체력을 절반") && chaos.contains("우클릭 시 주변 5칸의 적에게") && !chaos.contains("혼돈의 파열") && !chaos.contains("화염 저항") && !chaos.contains("세트 :"), chaos);
    }
    @Test
    void newCharacteristicKoreanName() {
        assertTrue(Msg.name(Items.newCharacteristic()).contains("[🌙] [Lv.DD] 초승달의 서약"), Msg.name(Items.newCharacteristic()));
        PlayerMock p = server.addPlayer("Inscriber");
        server.getScheduler().performTicks(5);
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0));
        ItemStack old = It.of(Material.MUSIC_DISC_5).name("<gradient:#1E2586:#C8B0B0><b>[🌙] [Lv.DD] The New Characteristic</b></gradient>").build();
        p.getInventory().clear();
        p.getInventory().setItemInMainHand(old);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, old, null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        assertTrue(Msg.name(p.getInventory().getItemInMainHand()).contains("초승달의 서약"), "우클릭하면 새 이름: " + Msg.name(p.getInventory().getItemInMainHand()));
        assertTrue(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH), "예전 이름도 능력 발동");
        assertTrue(kr.wave.core.module.CoreModule.protectedName("[🌙] [Lv.DD] The New Characteristic") && kr.wave.core.module.CoreModule.protectedName("새 시대의 각인") && kr.wave.core.module.CoreModule.protectedName("신월의 기록") && kr.wave.core.module.CoreModule.protectedName("초승달의 서약"));
    }
    @Test
    void chaosSet() {
        PlayerMock p = server.addPlayer("ChaosUser");
        server.getScheduler().performTicks(5);
        var w = server.getWorld("world");
        p.teleport(new org.bukkit.Location(w, 0, 70, 0));
        p.getInventory().clear();
        p.getInventory().setItemInMainHand(Items.chaosApocalypse());
        // 고정 데미지 6.5
        var z = (org.bukkit.entity.LivingEntity) w.spawnEntity(new org.bukkit.Location(w, 2, 70, 0), org.bukkit.entity.EntityType.ZOMBIE);
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, z, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 1.0);
        server.getPluginManager().callEvent(ev);
        assertTrue(ev.getDamage() == 6.5 || ev.getDamage() < 6.5 * 1.01, "고정 데미지: " + ev.getDamage());
        assertEquals(6.5, ev.getDamage(), 1e-9);
        // 우클릭: 혼돈의 파열 -> 주변 적 몹에 위더 + 피해, 팀원은 제외
        PlayerMock mate = server.addPlayer("ChaosMate");
        mate.teleport(new org.bukkit.Location(w, 1, 70, 1));
        plugin.store().get(p).money = 50_000;
        p.performCommand("팀 생성 혼돈팀");
        p.performCommand("팀 초대 ChaosMate");
        mate.performCommand("팀 수락");
        p.closeInventory();
        double zh = z.getHealth();
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        assertTrue(z.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER) && z.getHealth() < zh, "몹 피해 + 위더");
        assertFalse(mate.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER), "팀원 제외");
        // 다크니스 웨이브: 1번 어둠+구속, 2번 투명화+신속
        p.getInventory().setItemInMainHand(Items.darknessWave());
        var z2 = (org.bukkit.entity.LivingEntity) w.spawnEntity(new org.bukkit.Location(w, -3, 70, 0), org.bukkit.entity.EntityType.SKELETON);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        assertTrue(z2.hasPotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS) && z2.getPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS).getAmplifier() == 2, "구속 III");
        assertNull(Items.special("abyss_helmet"), "심연의 공포 삭제");
        p.setSneaking(true);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        server.getScheduler().performTicks(6);
        assertTrue(z2.hasPotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS), "어둠의 장막: 주변 적 실명");
        assertFalse(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.INVISIBILITY), "투명화 없음");
        assertEquals(Items.N_DARK_WAVE, Msg.name(Items.special("darkness_wave")));
        server.getScheduler().performTicks(15);
        // 화면용
        kr.wave.core.util.Gui g = new kr.wave.core.util.Gui(3, "&8&l혼돈의 아포칼립스 세트");
        g.set(11, Items.chaosApocalypse()); g.set(15, Items.darknessWave());
        g.set(19, Items.aristotlePickaxe()); g.set(21, Items.melon(1)); g.set(23, Items.newbiePass());
        g.open(p);
        GuiSnapshot.save(p, "chaosset.json");
    }
    @Test
    void joinRefreshesItems() {
        PlayerMock p = server.addPlayer("Returner");
        server.getScheduler().performTicks(30);
        // 예전 모습의 아이템들: 옛 설명의 공허의 속삭임(인챈트 유지 확인), 영어 이름 보조 무기, 옛 새 시대의 각인
        ItemStack bow = Items.voidBow();
        var bm = bow.getItemMeta();
        bm.lore(Msg.lore("&7예전 설명"));
        bow.setItemMeta(bm);
        bow.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.PUNCH, 2);   // 플레이어가 붙인 인챈트
        ItemStack wind = It.of(Material.BREEZE_ROD).name("<gradient:#00FF7C:#FFAFCA>[✦] Time piecer Wind</gradient>").lore("&7옛 설명").build();
        ItemStack nc = It.of(Material.MUSIC_DISC_5).name("&5[🌙] [Lv.DD] The New Characteristic").build();
        ItemStack dirt = It.of(Material.DIRT).name("&7그냥 흙").lore("&7건드리면 안 됨").build();
        p.getInventory().clear();
        p.getInventory().addItem(bow, wind, nc, dirt);
        PlayerData d = plugin.store().get(p);
        d.backpack[0] = It.of(Material.DIAMOND_SWORD).name("<gradient:#FF7A18:#FFD36E>[Ember] [Lv.✹] 잿불 낙인검</gradient>").lore("&7옛 설명").build();
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(25);
        var inv = p.getInventory();
        ItemStack nb = inv.getItem(inv.first(Material.BOW));
        assertEquals(Items.voidBow().getItemMeta().lore(), nb.getItemMeta().lore(), "설명 최신화");
        assertEquals(2, nb.getEnchantmentLevel(org.bukkit.enchantments.Enchantment.PUNCH), "인챈트 유지");
        assertTrue(Msg.name(inv.getItem(inv.first(Material.BREEZE_ROD))).contains("시간을 가르는 바람"));
        assertEquals(Items.N_NEW_CHAR, Msg.name(inv.getItem(inv.first(Material.MUSIC_DISC_5))));
        assertEquals(Items.emberBrand().getItemMeta().lore(), d.backpack[0].getItemMeta().lore(), "배낭 안 아이템도");
        assertEquals("그냥 흙", Msg.name(inv.getItem(inv.first(Material.DIRT))));
        assertTrue(Msg.plain(inv.getItem(inv.first(Material.DIRT)).getItemMeta().lore().get(0)).contains("건드리면 안 됨"));
        assertEquals("[🌙] [Lv.DD] 초승달의 서약", Msg.name(Items.newCharacteristic()));
        assertEquals(Items.N_NEW_CHAR, Msg.name(Items.template("[🌙] [Lv.DD] 신월의 기록").get()));
        // 직전 이름(새 시대의 각인)도 접속 시 새 이름으로
        assertEquals(Items.N_NEW_CHAR, Msg.name(Items.template("[🌙] [Lv.DD] 새 시대의 각인").get()));
        assertTrue(Items.isNewChar("[🌙] [Lv.DD] 새 시대의 각인"));
    }
    @Test
    void subWeaponNamesBold() {
        for (ItemStack it : new ItemStack[]{Items.timePiecerWind(), Items.umbralChain(), Items.echoBell()}) {
            var n = it.getItemMeta().displayName();
            boolean bold = n.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD) == net.kyori.adventure.text.format.TextDecoration.State.TRUE
                    || n.children().stream().anyMatch(c -> c.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD) == net.kyori.adventure.text.format.TextDecoration.State.TRUE);
            assertTrue(bold, Msg.name(it));
        }
        assertEquals(Items.N_TIME_WIND, Msg.name(Items.timePiecerWind()));
    }
    @Test
    void weaponActionBars() {
        PlayerMock p = server.addPlayer("BarUser");
        server.getScheduler().performTicks(5);
        var wm = plugin.module(kr.wave.core.module.WeaponModule.class);
        java.util.function.Supplier<String> bar = () -> {
            while (p.nextActionBar() != null) { }
            wm.secondTick();
            String last = null;
            net.kyori.adventure.text.Component c;
            while ((c = p.nextActionBar()) != null) last = Msg.plain(c);
            return last;
        };
        p.getInventory().clear();
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0));
        p.getInventory().setItemInMainHand(Items.sealedSword());
        String ready = bar.get();
        assertTrue(ready.contains("❄ 혹한의 연쇄") && ready.contains("» 사용 가능") && !ready.contains("✔") && ready.contains("우클릭"), ready);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        String cool = bar.get();
        assertTrue(cool.contains("발동 중") && cool.contains("6초"), cool);
        p.getInventory().setItemInMainHand(Items.newCharacteristic());
        String two = bar.get();
        assertTrue(two.contains("🌙 월광의 힘") && two.contains("달빛 치유") && two.contains("│"), two);
        p.getInventory().setItemInMainHand(Items.claymoreSd());
        assertTrue(bar.get().contains("⚡ 심판의 빛 » 사용 가능 (타격 시 발동)"));
        // 화면용: 여러 상태의 액션바 (색 포함)
        java.util.function.Supplier<String> raw = () -> {
            while (p.nextActionBar() != null) { }
            wm.secondTick();
            String last = null;
            net.kyori.adventure.text.Component c;
            while ((c = p.nextActionBar()) != null) last = GuiSnapshot.legacy(c);
            return last;
        };
        StringBuilder out = new StringBuilder();
        p.getInventory().setItemInMainHand(Items.sealedSword()); out.append(raw.get()).append("\n");
        try {
            var f = wm.getClass().getDeclaredField("sealedCd"); f.setAccessible(true);
            ((java.util.Map<java.util.UUID, Long>) f.get(wm)).put(p.getUniqueId(), System.currentTimeMillis() + 18_000);
            out.append(raw.get()).append("\n");
            p.getInventory().setItemInMainHand(Items.chronos(6)); out.append(raw.get()).append("\n");
            var fs = wm.getClass().getDeclaredField("sandStormUntil"); fs.setAccessible(true);
            ((java.util.Map<java.util.UUID, Long>) fs.get(wm)).put(p.getUniqueId(), System.currentTimeMillis() + 9_000);
            out.append(raw.get()).append("\n");
            p.getInventory().setItemInMainHand(Items.newCharacteristic());
            var f1 = wm.getClass().getDeclaredField("newCharCd1"); f1.setAccessible(true);
            ((java.util.Map<java.util.UUID, Long>) f1.get(wm)).put(p.getUniqueId(), System.currentTimeMillis() + 40_000);
            out.append(raw.get()).append("\n");
            p.getInventory().setItemInMainHand(Items.claymoreSd());
            var fc = wm.getClass().getDeclaredField("claymoreCd"); fc.setAccessible(true);
            ((java.util.Map<java.util.UUID, Long>) fc.get(wm)).put(p.getUniqueId(), System.currentTimeMillis() + 8_000);
            out.append(raw.get()).append("\n");
            p.getInventory().setItemInMainHand(Items.chaosApocalypse()); out.append(raw.get()).append("\n");
            p.getInventory().setItemInMainHand(Items.darknessWave());
            var fw = wm.getClass().getDeclaredField("waveCd2"); fw.setAccessible(true);
            ((java.util.Map<java.util.UUID, Long>) fw.get(wm)).put(p.getUniqueId(), System.currentTimeMillis() + 70_000);
            out.append(raw.get()).append("\n");
            GuiSnapshot.text("actionbars.txt", out.toString());
        } catch (Exception ex) { throw new RuntimeException(ex); }
    }
    @Test
    void sealedSwordRebuild() {
        plugin.getConfig().set("weapons.sealed.chain-chance", 1.0);
        plugin.getConfig().set("weapons.sealed.crit-chance", 0.0);
        PlayerMock p = server.addPlayer("Emperor");
        server.getScheduler().performTicks(5);
        var w = server.getWorld("world");
        p.teleport(new org.bukkit.Location(w, 0, 70, 0));
        p.getInventory().clear();
        p.getInventory().setItemInMainHand(Items.sealedSword());
        String lore = String.join("\n", Items.sealedSword().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore.contains("우클릭 시 6초간 타격이 주변 적에게 튀어 피해 1칸") && !lore.contains("냉기") && lore.contains("피해 1칸 (쿨타임 40초)") && !lore.contains("최대 5명") && !lore.contains("최대 3명") && !lore.contains("서리 균열"), lore);
        plugin.module(kr.wave.core.module.WeaponModule.class).secondTick();
        assertFalse(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE), "저항 I 대신 받는 피해 0.9x");
        assertTrue(lore.contains("받는 데미지가 감소합니다 (0.9x)") && !lore.contains("저항 I"), lore);
        var zz = (org.bukkit.entity.LivingEntity) w.spawnEntity(new org.bukkit.Location(w, -3, 70, 0), org.bukkit.entity.EntityType.ZOMBIE);
        var taken = new org.bukkit.event.entity.EntityDamageByEntityEvent(zz, p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.MOB_ATTACK).withDirectEntity(zz).withCausingEntity(zz).build(), 10.0);
        server.getPluginManager().callEvent(taken);
        assertEquals(9.0, taken.getDamage(), 1e-9, "들고 있으면 0.9x");
        zz.remove();
        // 예전 설명(저항 I)이 붙은 봉인검은 들고 있으면 새 설명으로 바뀜
        ItemStack old = Items.sealedSword();
        var om = old.getItemMeta();
        om.lore(java.util.List.of(Msg.c("&7무기를 들고 있으면 저항 I이 부여됩니다")));
        old.setItemMeta(om);
        p.getInventory().setItemInMainHand(old);
        plugin.module(kr.wave.core.module.WeaponModule.class).secondTick();
        String now = String.join("\n", p.getInventory().getItemInMainHand().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(now.contains("0.9x") && !now.contains("저항 I"), now);
        p.getInventory().setItemInMainHand(Items.sealedSword());
        org.bukkit.entity.LivingEntity[] mobs = new org.bukkit.entity.LivingEntity[6];
        for (int i = 0; i < 6; i++) mobs[i] = (org.bukkit.entity.LivingEntity) w.spawnEntity(new org.bukkit.Location(w, 2 + i * 2, 70, 0), org.bukkit.entity.EntityType.ZOMBIE);
        double[] hp = new double[6];
        for (int i = 0; i < 6; i++) hp[i] = mobs[i].getHealth();
        java.util.function.Consumer<org.bukkit.entity.LivingEntity> hit = t -> server.getPluginManager().callEvent(new org.bukkit.event.entity.EntityDamageByEntityEvent(p, t, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 5.0));
        hit.accept(mobs[0]);
        server.getScheduler().performTicks(20);
        int chained = 0;
        for (int i = 1; i < 6; i++) if (mobs[i].getHealth() < hp[i]) chained++;
        assertEquals(0, chained, "평소 타격에는 연쇄 없음");
        // 우클릭: 혹한의 연쇄 -> 확률 없이 최대 5명
        plugin.getConfig().set("weapons.sealed.chain-chance", 0.0);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        for (int i = 0; i < 6; i++) hp[i] = mobs[i].getHealth();
        hit.accept(mobs[0]);
        server.getScheduler().performTicks(20);
        chained = 0;
        for (int i = 1; i < 6; i++) if (mobs[i].getHealth() < hp[i]) chained++;
        assertEquals(5, chained, "혹한의 연쇄 중 5명");
        assertEquals(hp[1] - 2.0, mobs[1].getHealth(), 1e-9, "피해 1칸");
        // 데미지 1.3배
        plugin.getConfig().set("weapons.sealed.crit-chance", 1.0);
        var crit = new org.bukkit.event.entity.EntityDamageByEntityEvent(p, mobs[0], org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(p).withCausingEntity(p).build(), 10.0);
        server.getPluginManager().callEvent(crit);
        assertEquals(13.0, crit.getDamage(), 1e-9);
        assertTrue(lore.contains("데미지의 1.3배"), lore);
    }

    @Test
    void chaosHelmet() {
        plugin.getConfig().set("weapons.chaos-helmet.wither-chance", 1.0);
        PlayerMock p = server.addPlayer("Doom");
        server.getScheduler().performTicks(5);
        p.getInventory().setHelmet(Items.chaosHelmet());
        assertEquals(Items.chaosHelmet(), Items.template(Msg.name(Items.chaosHelmet())).get(), "접속 갱신 대상");
        assertNotNull(Items.special("chaos_helmet"));
        String lore = String.join("\n", Items.chaosHelmet().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore.contains("방어구가 부서지지 않습니다") && lore.contains("위더 I") && lore.contains("나약함과 구속에 걸리지 않습니다")
                && lore.contains("30% 미만이 되면 3초간 받는 데미지가 20% 감소") && lore.contains("쿨타임 1분") && !lore.contains("어둠"), lore);
        assertTrue(Items.chaosHelmet().getItemMeta().isUnbreakable());
        // 나약함 · 구속 면역
        p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.WEAKNESS, 100, 0));
        p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 100, 1));
        plugin.module(kr.wave.core.module.WeaponModule.class).secondTick();
        assertFalse(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.WEAKNESS));
        assertFalse(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS));
        // 공격자 위더
        var z = p.getWorld().spawn(p.getLocation().add(2, 0, 0), org.bukkit.entity.Zombie.class);
        p.setHealth(20);
        var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(z, p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.MOB_ATTACK).withDirectEntity(z).withCausingEntity(z).build(), 4);
        server.getPluginManager().callEvent(ev);
        assertTrue(z.hasPotionEffect(org.bukkit.potion.PotionEffectType.WITHER), "공격자 위더");
        assertEquals(4.0, ev.getDamage(), 1e-9, "체력 많을 때는 감소 없음");
        // 위기의 장막: 30% 미만이 되면 3초간 20% 감소, 쿨타임 60초
        java.util.function.Supplier<Double> hitP = () -> {
            var ev2 = new org.bukkit.event.entity.EntityDamageByEntityEvent(z, p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.MOB_ATTACK).withDirectEntity(z).withCausingEntity(z).build(), 4);
            server.getPluginManager().callEvent(ev2);
            return ev2.getDamage();
        };
        plugin.getConfig().set("weapons.chaos-helmet.low-health-seconds", 0.05);
        p.setHealth(9);
        assertEquals(3.2, hitP.get(), 1e-9, "이번 피해로 30% 미만이 되면 켜짐 (이번 피해도 감소)");
        p.setHealth(5);
        assertEquals(3.2, hitP.get(), 1e-9, "켜져 있는 동안 감소");
        try { Thread.sleep(80); } catch (InterruptedException ignored) { }
        p.setHealth(5);
        assertEquals(4.0, hitP.get(), 1e-9, "끝난 뒤 쿨타임 동안은 감소 없음");
        plugin.getConfig().set("weapons.chaos-helmet.low-health-seconds", 3);
        // 상자 구성품
        var cm = plugin.module(kr.wave.core.module.CrateModule.class);
        boolean inCrate = false;
        p.performCommand("상자");
        click(p, 13, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 14, ClickType.RIGHT);
        server.getScheduler().performTicks(2);
        for (ItemStack it : p.getOpenInventory().getTopInventory().getContents()) if (it != null && Msg.name(it).contains("종말의 투구")) inCrate = true;
        assertTrue(inCrate, "혼돈 상자 구성품");
        GuiSnapshot.save(p, "chaos_preview.json");
    }

    @Test
    void reviewFixes() throws Exception {
        PlayerMock admin = server.addPlayer("GiveAdm");
        admin.setOp(true);
        PlayerMock p = server.addPlayer("Getter");
        server.getScheduler().performTicks(5);
        var wm = plugin.module(kr.wave.core.module.WeaponModule.class);
        // /아이템: 이름 목록 + 지급 + 자동완성
        var ids = wm.getClass().getDeclaredMethod("giveIds");
        ids.setAccessible(true);
        @SuppressWarnings("unchecked") var map = (java.util.Map<String, ?>) ids.invoke(wm);
        GuiSnapshot.text("giveids.txt", String.join("\n", map.keySet()));
        for (String k : new String[]{"혼돈의아포칼립스", "종말의투구", "다크니스웨이브", "잿불낙인검", "초승달의서약", "망령수확자", "프로스트그레이브"}) assertTrue(map.containsKey(k), k + " in " + map.keySet());
        p.getInventory().clear();
        assertTrue(admin.performCommand("아이템 종말의투구 Getter"));
        assertTrue(Msg.name(p.getInventory().getItem(0)).contains("종말의 투구"));
        assertTrue(admin.performCommand("아이템 시간의파편 Getter 10"));
        int shards = 0;
        for (ItemStack it : p.getInventory().getContents()) if (it != null && Msg.name(it).contains("시간의 파편")) shards += it.getAmount();
        assertEquals(10, shards);
        var tab = server.getCommandMap().getCommand("아이템").tabComplete(admin, "아이템", new String[]{"혼돈"});
        assertTrue(tab.contains("혼돈의아포칼립스"), tab.toString());
        assertTrue(server.getCommandMap().getCommand("아이템").tabComplete(p, "아이템", new String[]{""}).isEmpty(), "권한 없으면 자동완성 없음");
        drain(p);
        assertTrue(p.performCommand("아이템 종말의투구"));
        assertTrue(drain(p).contains("권한"));
        // 파괴의 낫 · 천둥의 심판 설명은 원래대로
        String th = String.join("\n", Items.thunderAxe().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(th.contains("고정 피해 2칸"), th);
        String sc = String.join("\n", Items.ruinerScythe().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(sc.contains("기본 데미지가 6으로 고정"), sc);
        {   // 실제 기본 데미지도 6
            PlayerMock atk = server.addPlayer("ScytheUser");
            PlayerMock vic = server.addPlayer("ScytheVictim");
            server.getScheduler().performTicks(5);
            atk.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0));
            vic.teleport(new org.bukkit.Location(server.getWorld("world"), 1, 64, 0));
            atk.getInventory().setItemInMainHand(Items.ruinerScythe());
            var ev = new org.bukkit.event.entity.EntityDamageByEntityEvent(atk, vic, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withDirectEntity(atk).withCausingEntity(atk).build(), 1.0);
            server.getPluginManager().callEvent(ev);
            assertEquals(6.0, ev.getDamage(), 1e-9, "파괴의 낫 기본 데미지 6");
        }
        String nc = String.join("\n", Items.newCharacteristic().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(nc.contains("[초승달의 각인]") && !nc.contains("새로운 시대"), nc);
        assertTrue(Msg.plainOf(Items.COLLECTION_TITLES[4][1]).contains("초승달의 서약자"));
        // 접속 시 다시 적용할 칭호 접두사: 메뉴 · 칭호책 · 컬렉션 표가 같은 값
        assertEquals(Items.COLLECTION_TITLES[4][2], kr.wave.core.module.MenuModule.titlePrefix("inscribed"));
        assertTrue(kr.wave.core.module.MenuModule.titlePrefix("supreme").contains("&b[💎] Supreme"));
        assertNull(kr.wave.core.module.MenuModule.titlePrefix("rank|S1|money|1"));
        // 상자 구성품 확률
        p.performCommand("상자");
        click(p, 13, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 14, ClickType.RIGHT);
        server.getScheduler().performTicks(2);
        String prev = allText(p.getOpenInventory().getTopInventory());
        assertTrue(prev.contains("확률 : 1.5%") && prev.contains("확률 : 16.5%") && prev.contains("확률 : 13%"), prev);
        GuiSnapshot.save(p, "chaos_preview.json");
        // 팀 창고 갱신
        var g = plugin.store().global();
        p.closeInventory();
        var team = new kr.wave.core.data.GlobalData.Team();
        team.id = "storeteam";
        team.display = "storeteam";
        team.members.put(p.getUniqueId(), "마스터");
        g.teams.put(team.id, team);
        team.storage[0] = It.of(Material.NETHERITE_HELMET).name("<gray>[Chaos] [Lv.✦] 종말의 투구").lore("old").build();
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(25);
        assertTrue(String.join("\n", team.storage[0].getItemMeta().lore().stream().map(Msg::plain).toList()).contains("받는 데미지"), "팀 창고 갱신");
    }

    @Test
    void skillBlockedInSpawnAndPaidLog() throws Exception {
        PlayerMock p = server.addPlayer("SpawnCaster");
        server.getScheduler().performTicks(5);
        var wm = plugin.module(kr.wave.core.module.WeaponModule.class);
        p.teleport(new org.bukkit.Location(server.getWorld("spawn-world"), 0, 64, 0));
        assertTrue(wm.skillBlocked(p), "스폰 월드");
        p.getInventory().setItemInMainHand(Items.newCharacteristic());
        drain(p);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        assertFalse(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH), "스폰에서는 스킬 안 나감");
        String bar = "";
        net.kyori.adventure.text.Component ab;
        while ((ab = p.nextActionBar()) != null) bar += Msg.plain(ab);
        assertTrue(bar.contains("스폰에서는 스킬을 사용할 수 없습니다"), "액션바로 안내: " + bar);
        assertFalse(drain(p).contains("스킬을 사용할 수 없습니다"), "채팅에는 안 남김");
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        assertFalse(drain(p).contains("스킬을 사용할 수 없습니다"), "연타해도 채팅이 밀리지 않음");
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 0, 64, 0));
        assertFalse(wm.skillBlocked(p), "야생은 가능");
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, p.getInventory().getItemInMainHand(), null, org.bukkit.block.BlockFace.SELF, org.bukkit.inventory.EquipmentSlot.HAND));
        assertTrue(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH), "야생에서는 발동");

        // 유료 캐시 기록
        PlayerMock admin = server.addPlayer("LogAdmin");
        admin.setOp(true);
        assertTrue(admin.performCommand("excashgive SpawnCaster 20000"));
        var data = plugin.store().get(p);
        assertEquals(20000, data.exMoney);
        assertTrue(plugin.module(kr.wave.core.module.EconomyModule.class).take(p, 5000, true, "테스트 구매"));
        assertTrue(kr.wave.core.api.WaveAPI.takeCash(p, 1000, true));
        kr.wave.core.util.TxLog.shutdown();   // 기록이 다 써질 때까지 기다림
        java.io.File f = new java.io.File(plugin.getDataFolder(), "logs/paid-cash-" + java.time.LocalDate.now() + ".log");
        assertTrue(f.exists(), f.toString());
        String log = java.nio.file.Files.readString(f.toPath());
        assertTrue(log.contains("관리자 지급") && log.contains("SpawnCaster") && log.contains("+20000") && log.contains("잔액 20000") && log.contains("지급자 LogAdmin"), log);
        assertTrue(log.contains("사용") && log.contains("-5000") && log.contains("잔액 15000") && log.contains("테스트 구매"), log);
        assertTrue(log.contains("-1000") && log.contains("WaveAPI"), log);
        // 상자 오픈 기록
        var cm = plugin.module(kr.wave.core.module.CrateModule.class);
        cm.giveKeys(p, cm.crate("combat"), 1, false);
        p.getInventory().clear();
        p.performCommand("상자");
        click(p, 28, ClickType.LEFT);
        server.getScheduler().performTicks(20 * 15);
        kr.wave.core.util.TxLog.shutdown();
        java.io.File cf = new java.io.File(plugin.getDataFolder(), "logs/crate-" + java.time.LocalDate.now() + ".log");
        String clog = java.nio.file.Files.readString(cf.toPath());
        assertTrue(clog.contains("상자 오픈") && clog.contains("SpawnCaster") && clog.contains("combat x1"), clog);
        GuiSnapshot.text("sample-logs.txt", log + "\n" + clog);
    }

    @Test
    void gambleGuiAndGiveAll() {
        PlayerMock p = server.addPlayer("Gambler");
        PlayerMock q = server.addPlayer("Bystander");
        PlayerMock admin = server.addPlayer("GiveAllAdm");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        d.money = 100_000;
        assertTrue(p.performCommand("도박"));
        assertEquals("홀짝 도박", title(p));
        var inv = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(inv.getItem(13)).contains("1,000원"), Msg.name(inv.getItem(13)));
        click(p, 15, ClickType.LEFT);   // +1만
        assertTrue(Msg.name(p.getOpenInventory().getTopInventory().getItem(13)).contains("11,000원"));
        click(p, 10, ClickType.LEFT);   // -10만 -> 최소
        assertTrue(Msg.name(p.getOpenInventory().getTopInventory().getItem(13)).contains("1,000원"));
        click(p, 14, ClickType.LEFT);   // +1천 -> 2,000
        GuiSnapshot.save(p, "gamble.json");
        click(p, 29, ClickType.LEFT);   // 홀
        assertEquals(98_000, d.money, "베팅금 먼저 차감");
        click(p, 33, ClickType.LEFT);   // 결과 대기 중에는 또 못 검
        assertEquals(98_000, d.money);
        server.getScheduler().performTicks(70);
        assertTrue(d.money == 102_000 || d.money == 98_000, "승리 +2,000 / 패배 -2,000 : " + d.money);
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("최근 결과"));
        GuiSnapshot.save(p, "gamble_result.json");
        // 잔액 부족
        d.money = 500;
        drain(p);
        click(p, 33, ClickType.LEFT);
        assertTrue(drain(p).contains("소지금이 부족"));
        assertEquals(500, d.money);

        // 전체 지급: 접속자
        p.closeInventory();
        p.getInventory().clear();
        q.getInventory().clear();
        assertTrue(admin.performCommand("전체지급 시간의파편 3"));
        int a1 = 0, a2 = 0;
        for (ItemStack it : p.getInventory().getContents()) if (it != null && Msg.name(it).contains("시간의 파편")) a1 += it.getAmount();
        for (ItemStack it : q.getInventory().getContents()) if (it != null && Msg.name(it).contains("시간의 파편")) a2 += it.getAmount();
        assertEquals(3, a1);
        assertEquals(3, a2);
        // 손에 든 아이템
        admin.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 5));
        assertTrue(admin.performCommand("전체지급 손"));
        assertEquals(5, p.getInventory().all(Material.DIAMOND).values().stream().mapToInt(ItemStack::getAmount).sum());
        // 가득 차면 우편함
        q.getInventory().clear();
        for (int i = 0; i < q.getInventory().getSize(); i++) q.getInventory().setItem(i, new ItemStack(Material.STONE, 64));
        var qd = plugin.store().get(q);
        int mailBefore = qd.mailbox.size();
        assertTrue(admin.performCommand("전체지급 종말의투구"));
        assertEquals(mailBefore + 1, qd.mailbox.size(), "인벤토리 가득 -> 우편함");
        // 우편 전체 지급: 확인 한 번 더
        int pm = d.mailbox.size();
        drain(admin);
        assertTrue(admin.performCommand("전체지급 종말의투구 1 우편"));
        assertTrue(drain(admin).contains("한 번 더"));
        assertEquals(pm, d.mailbox.size(), "확인 전에는 지급 안 됨");
        assertTrue(admin.performCommand("전체지급 종말의투구 1 우편"));
        assertEquals(pm + 1, d.mailbox.size(), "우편함 지급");
        assertTrue(p.performCommand("전체지급 손") && plugin.store().get(p).mailbox.size() == pm + 1, "권한 없음");
    }

    @Test
    void baccarat() throws Exception {
        // 세 번째 카드 규칙 (카드 c: 숫자 = c % 13 + 1)
        var deal = kr.wave.core.module.EconomyModule.class.getDeclaredMethod("baccaratDeal", java.util.function.IntSupplier.class);
        deal.setAccessible(true);
        java.util.function.Function<int[], java.util.List<java.util.List<Integer>>> run = seq -> {
            int[] i = {0};
            try {
                @SuppressWarnings("unchecked") var r = (java.util.List<java.util.List<Integer>>) deal.invoke(null, (java.util.function.IntSupplier) () -> seq[i[0]++]);
                return r;
            } catch (Exception ex) { throw new RuntimeException(ex); }
        };
        var nat = run.apply(new int[]{3, 12, 4, 12});            // P 4+5=9 내추럴, B 0
        assertEquals(2, nat.get(0).size());
        assertEquals(2, nat.get(1).size());
        var b3 = run.apply(new int[]{1, 0, 2, 1, 7});             // P 2+3=5 -> 8 받음, B 1+2=3 + 상대 세 번째가 8 -> 멈춤
        assertEquals(3, b3.get(0).size());
        assertEquals(2, b3.get(1).size(), "뱅커 3점, 플레이어 세 번째 8 -> 안 받음");
        var b5 = run.apply(new int[]{5, 1, 12, 2, 9});            // P 6 멈춤, B 2+3=5 -> 받음
        assertEquals(2, b5.get(0).size());
        assertEquals(3, b5.get(1).size(), "플레이어가 멈추면 뱅커 5 이하 받음");
        var b6 = run.apply(new int[]{0, 5, 3, 12, 6, 9});            // P 1+4=5 -> 7 받음, B 6 + 상대 세 번째 7 -> 받음
        assertEquals(3, b6.get(1).size());

        // GUI 한 판
        PlayerMock p = server.addPlayer("Baccara");
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        d.money = 100_000;
        assertTrue(p.performCommand("바카라 10000"));
        assertEquals("바카라", title(p));
        assertTrue(Msg.name(p.getOpenInventory().getTopInventory().getItem(31)).contains("10,000원"));
        GuiSnapshot.save(p, "baccarat.json");
        click(p, 38, ClickType.LEFT);   // 플레이어
        assertEquals(90_000, d.money, "베팅금 먼저 차감");
        click(p, 42, ClickType.LEFT);
        assertEquals(90_000, d.money, "진행 중에는 또 못 검");
        server.getScheduler().performTicks(120);
        assertTrue(d.money == 110_000 || d.money == 90_000 || d.money == 100_000, "승 +1만 / 패 -1만 / 타이 반환 : " + d.money);
        var inv = p.getOpenInventory().getTopInventory();
        assertEquals(Material.PAPER, inv.getItem(12).getType(), "카드 공개");
        assertTrue(allText(inv).contains("최근 결과"));
        GuiSnapshot.save(p, "baccarat_result.json");
        // 홀짝 <-> 바카라 이동
        click(p, 53, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("홀짝 도박", title(p));
        click(p, 44, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("바카라", title(p));
        // 뱅커 수수료 / 타이 배당 계산: 여러 판 돌려 돈이 가능한 값으로만 바뀌는지
        for (int k = 0; k < 20; k++) {
            long before = d.money;
            click(p, k % 2 == 0 ? 42 : 40, ClickType.LEFT);
            server.getScheduler().performTicks(120);
            long diff = d.money - before;
            if (k % 2 == 0) assertTrue(diff == 9_500 || diff == -10_000 || diff == 0, "뱅커: " + diff);
            else assertTrue(diff == 80_000 || diff == -10_000, "타이: " + diff);
            if (d.money < 20_000) d.money = 100_000;
        }
    }

    @Test
    void dailyBetLimitSupplyDropQuiz() {
        PlayerMock p = server.addPlayer("Limited");
        PlayerMock admin = server.addPlayer("EventAdm");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        d.money = 5_000_000;
        d.exMoney = 5_000_000;
        // 기본은 한도 없음
        assertEquals(0, plugin.getConfig().getLong("gamble.daily-bet-limit"));
        // 하루 한도 100만: 90만 쓴 상태에서 20만 베팅은 거부
        plugin.getConfig().set("gamble.daily-bet-limit", 1_000_000);
        d.betDay = java.time.LocalDate.now().toString();
        d.betToday = 900_000;
        assertTrue(p.performCommand("바카라 200000"));
        drain(p);
        click(p, 38, ClickType.LEFT);
        assertTrue(drain(p).contains("하루 베팅 한도"));
        assertEquals(5_000_000, d.money, "거부되면 차감 없음");
        assertEquals(5_000_000, d.exMoney, "유료 캐시는 건드리지 않음");
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("900,000 / 1,000,000"));
        GuiSnapshot.save(p, "baccarat_limit.json");
        // 10만은 가능 -> 누적 100만
        p.performCommand("도박 100000");
        click(p, 29, ClickType.LEFT);
        assertEquals(4_900_000, d.money);
        assertEquals(1_000_000, d.betToday);
        server.getScheduler().performTicks(70);
        // 날짜가 바뀌면 초기화
        d.betDay = "2000-01-01";
        p.performCommand("도박 1000");
        click(p, 29, ClickType.LEFT);
        assertEquals(1000, d.betToday, "다음 날은 0부터");
        server.getScheduler().performTicks(70);
        assertEquals(5_000_000, d.exMoney, "도박은 유료 캐시를 안 씀");

        // 보급 상자
        var em = plugin.module(kr.wave.core.module.EventModule.class);
        drain(p);
        assertTrue(admin.performCommand("보급 지금"));
        var b = em.dropBlock();
        assertNotNull(b, "보급 상자 생성");
        assertEquals(Material.CHEST, b.getType());
        assertTrue(drain(p).contains("보급 상자가 떨어졌습니다"));
        var brk = new org.bukkit.event.block.BlockBreakEvent(b, p);
        server.getPluginManager().callEvent(brk);
        assertTrue(brk.isCancelled(), "부술 수 없음");
        var open = new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK, null, b, org.bukkit.block.BlockFace.UP);
        server.getPluginManager().callEvent(open);
        assertTrue(open.useInteractedBlock() == org.bukkit.event.Event.Result.DENY || open.isCancelled(), "진짜 상자 창은 안 열림");
        assertTrue(drain(admin).contains("Limited님이 보급 상자를 열었습니다"));
        assertEquals("보급 상자", title(p));
        var sup = p.getOpenInventory().getTopInventory();
        assertEquals(36, sup.getSize(), "4줄");
        for (int sl : new int[]{0, 8, 9, 17, 18, 26, 27, 35}) assertEquals(Material.ORANGE_STAINED_GLASS_PANE, sup.getItem(sl).getType(), "테두리 " + sl);
        int filled = 0;
        boolean gap = false;
        for (int sl : new int[]{10, 11, 12, 13, 14, 15, 16, 19}) {
            if (sup.getItem(sl) != null) {
                assertFalse(gap, "빈칸 없이 순서대로");
                filled++;
            } else gap = true;
        }
        assertTrue(filled >= 1 && filled <= 6, "rolls 6 (같은 아이템은 합침): " + filled);
        GuiSnapshot.save(p, "supply.json");
        p.getInventory().clear();
        click(p, 10, ClickType.LEFT);
        assertNull(sup.getItem(10), "클릭하면 가져감");
        assertTrue(java.util.Arrays.stream(p.getInventory().getContents()).anyMatch(java.util.Objects::nonNull));
        click(p, 0, ClickType.LEFT);
        assertEquals(Material.ORANGE_STAINED_GLASS_PANE, sup.getItem(0).getType(), "테두리는 못 가져감");
        for (int sl : new int[]{11, 12, 13, 14, 15, 16}) click(p, sl, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertNull(em.dropBlock(), "다 가져가면 끝");
        assertEquals(Material.AIR, b.getType());
        assertTrue(drain(admin).contains("모두 가져갔습니다"));
        assertTrue(admin.performCommand("보급 지금"));
        b = em.dropBlock();
        assertTrue(admin.performCommand("보급 취소"));
        assertNull(em.dropBlock());
        assertEquals(Material.AIR, b.getType(), "회수되면 상자 사라짐");

        // 채팅 퀴즈
        assertTrue(admin.performCommand("퀴즈 지금"));
        String ans = em.quizAnswer();
        assertNotNull(ans);
        long before = d.money;
        var msg = net.kyori.adventure.text.Component.text(ans);
        server.getPluginManager().callEvent(new io.papermc.paper.event.player.AsyncChatEvent(false, p, new java.util.HashSet<>(),
                io.papermc.paper.chat.ChatRenderer.defaultRenderer(), msg, msg, null));
        server.getScheduler().performTicks(3);
        assertNull(em.quizAnswer(), "맞히면 끝");
        assertTrue(d.money - before >= 1000 && d.money - before <= 5000, "보상 " + (d.money - before));
        assertTrue(drain(admin).contains("Limited님 정답"));
    }

    @Test
    void preloadedButNeverJoinedIsDropped() {
        var id = java.util.UUID.randomUUID();
        preLogin(new org.bukkit.event.player.AsyncPlayerPreLoginEvent("Ghost", java.net.InetAddress.getLoopbackAddress(), id));
        assertEquals(1, plugin.store().preloadedCount());
        server.getScheduler().performTicks(20 * 95);
        boolean cached = false;
        for (PlayerData x : plugin.store().cached()) if (x.uuid.equals(id)) cached = true;
        assertFalse(cached, "접속 안 하면 캐시에서 내림");
        assertEquals(0, plugin.store().preloadedCount());
    }

    @Test
    void crateLock() {
        PlayerMock admin = server.addPlayer("LockAdm");
        admin.setOp(true);
        PlayerMock p = server.addPlayer("LockUser");
        server.getScheduler().performTicks(5);
        var cm = plugin.module(kr.wave.core.module.CrateModule.class);
        var combat = cm.crate("combat");
        assertTrue(admin.performCommand("상자 give LockUser combat 2"));
        assertTrue(admin.performCommand("상자 잠금 combat 확률 점검"));
        assertTrue(cm.locked(combat));
        assertEquals("확률 점검", plugin.getConfig().getString("crate-locks.combat"), "config 에 저장 (재시작해도 유지)");
        // 메뉴 표시 + 열기 거부, 키는 그대로
        p.performCommand("상자");
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("점검 중"));
        drain(p);
        click(p, 28, ClickType.LEFT);
        assertTrue(drain(p).contains("점검 중이라 열 수 없습니다"));
        assertEquals(2, cm.virtualKeys(p, combat), "키 유지");
        // 구성품 보기는 됨
        p.performCommand("상자");
        click(p, 28, ClickType.RIGHT);
        server.getScheduler().performTicks(2);
        assertTrue(title(p).contains("상자 구성품"));
        // 유료 캐시 상점의 키 판매도 멈춤
        var d = plugin.store().get(p);
        d.exMoney = 100_000;
        p.performCommand("yurocash");
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("지금은 판매하지 않습니다"));
        click(p, 19, ClickType.LEFT);
        assertEquals(100_000, d.exMoney, "잠긴 상자 키는 결제 안 됨");
        // 목록 · 해제
        drain(admin);
        assertTrue(admin.performCommand("상자 잠금목록"));
        assertTrue(drain(admin).contains("combat"));
        assertTrue(admin.performCommand("상자 해제 combat"));
        assertFalse(cm.locked(combat));
        p.closeInventory();
        p.performCommand("상자");
        click(p, 28, ClickType.LEFT);
        assertEquals(1, cm.virtualKeys(p, combat), "풀면 다시 열림");
        server.getScheduler().performTicks(20 * 15);
    }

    @Test
    void seasonReset() throws Exception {
        PlayerMock admin = server.addPlayer("SeasonAdm");
        admin.setOp(true);
        PlayerMock p = server.addPlayer("Seasoner");
        PlayerMock seller = server.addPlayer("Seller");
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        d.money = 50_000;
        d.moneyTotal = 80_000;
        d.exMoney = 30_000;
        d.exMoneyTotal = 30_000;
        d.level = 12;
        d.exp = 500;
        d.collected.add("glacier");
        d.betDay = java.time.LocalDate.now().toString();
        d.betToday = 400_000;
        var li = new kr.wave.core.data.GlobalData.Listing();
        li.id = 1;
        li.seller = seller.getUniqueId();
        li.sellerName = "Seller";
        li.price = 1000;
        li.item = new ItemStack(Material.DIAMOND, 3);
        plugin.store().global().market.add(li);
        var au = new kr.wave.core.data.GlobalData.Auction();
        au.id = 1;
        au.seller = seller.getUniqueId();
        au.sellerName = "Seller";
        au.item = new ItemStack(Material.EMERALD, 2);
        au.bid = 5000;
        au.bidder = p.getUniqueId();
        au.endsAt = System.currentTimeMillis() + 3_600_000;
        plugin.store().global().auctions.add(au);
        d.savedItem = new ItemStack(Material.DIAMOND_SWORD);
        int sellerMail = plugin.store().get(seller).mailbox.size();
        // 미리보기 없이 확인하면 거부
        drain(admin);
        assertTrue(admin.performCommand("시즌 초기화 확인"));
        assertTrue(drain(admin).contains("먼저"));
        assertEquals(50_000, d.money);
        // 미리보기: 아무것도 안 바뀜
        assertTrue(admin.performCommand("시즌 초기화"));
        String pv = drain(admin);
        assertTrue(pv.contains("미리보기") && pv.contains("장터") && pv.contains("1개"), pv);
        assertEquals(50_000, d.money, "미리보기는 바꾸지 않음");
        // 실행
        assertTrue(admin.performCommand("시즌 초기화 확인"));
        // 돈은 지운 뒤, 지우기 전 순위로 TOP 10 보상 (돈 1위 = 1,000,000) + 트로피
        assertEquals(1_000_000, d.money, "초기화 뒤 순위 보상만 남음");
        assertEquals(1_000_000, d.moneyTotal);
        // 지난 시즌 결산: 지워지기 전의 기록 (번 돈 80,000 · 레벨 12)
        String rep = String.join("\n", d.seasonReport);
        assertTrue(rep.contains("80,000원") && rep.contains("Lv.12") && rep.contains("돈 순위"), rep);
        assertFalse(d.seasonReportNew, "접속 중이면 바로 보여 주고 본 것으로 처리");
        String after = drain(p);
        assertTrue(after.contains("[미지의 구역] 모든 집이 빈 집이 되었습니다! 먼저 차지하세요. [지금 이동]"), after);
        assertFalse(p.isOnline(), "시즌 초기화 뒤 실행자 외 전원 추방");
        assertTrue(admin.isOnline(), "실행자는 남음");
        assertTrue(p.performCommand("시즌결산"));
        assertTrue(dumpChat(p, "season_report.jsonl").contains("시즌 결산"), "/시즌결산 으로 다시 보기");
        assertEquals(1, d.mailbox.stream().filter(it -> Msg.name(it).contains("부의 제왕 트로피 · 1위")).count());
        assertTrue(d.titles.contains(kr.wave.core.module.RankingModule.titleKey("S1", kr.wave.core.module.RankingModule.Cat.MONEY, 1)), "끝난 시즌(1) 칭호");
        assertEquals(2, plugin.getConfig().getInt("season-reset.number"), "다음 시즌으로");
        assertEquals(30_000, d.exMoney, "유료 캐시는 기본으로 유지");
        assertEquals(30_000, d.exMoneyTotal);
        assertEquals(1, d.level);
        assertEquals(0, d.exp);
        assertTrue(d.collected.contains("glacier"), "컬렉션은 기본으로 유지");
        assertEquals(0, d.betToday);
        assertTrue(plugin.store().global().market.isEmpty(), "장터 비움");
        assertEquals(sellerMail + 2, plugin.store().get(seller).mailbox.size(), "매물 · 경매 물건은 판매자 우편함으로");
        assertTrue(plugin.store().global().auctions.isEmpty(), "진행 중인 경매도 정리 (입찰금은 캐시 초기화 전에 돌려줌)");
        assertNull(d.savedItem, "/등록 칸도 비움");
        var backups = new java.io.File(plugin.getDataFolder(), "backups").listFiles((dir, n) -> n.startsWith("season-") && n.endsWith(".zip"));
        assertNotNull(backups);
        assertEquals(1, backups.length, "백업 생성");
        try (var z = new java.util.zip.ZipFile(backups[0])) {
            assertNotNull(z.getEntry("global.yml"));
            assertTrue(z.stream().anyMatch(en -> en.getName().startsWith("playerdata/")));
        }
        assertTrue(new java.io.File(plugin.getDataFolder(), "logs/season-reset.log").exists());
        assertNotNull(plugin.getConfig().getString("season-reset.last"));
        // 한 번 더 확인만 입력하면 거부 (미리보기 다시 필요)
        drain(admin);
        admin.performCommand("시즌 초기화 확인");
        assertTrue(drain(admin).contains("먼저"));
    }

    @Test
    void seasonKeepItemsSurviveReset() {
        PlayerMock admin = server.addPlayer("KeepAdm");
        admin.setOp(true);
        PlayerMock p = server.addPlayer("Keeper");
        PlayerMock away = server.addPlayer("Away");
        server.getScheduler().performTicks(5);
        assertTrue(Items.isSeasonKeep(Items.chaosHelmet()));
        assertFalse(Items.isSeasonKeep(new ItemStack(Material.DIAMOND)));
        var d = plugin.store().get(p);
        // 접속 중: 가방 · 갑옷 · 엔더 상자 · 엔더 상자 안의 셜커 상자 · 배낭 · 팀 창고
        p.getInventory().clear();
        p.getInventory().addItem(Items.chaosHelmet(), new ItemStack(Material.DIRT, 64));
        p.getInventory().setChestplate(Items.voidChest());
        ItemStack shulker = new ItemStack(Material.SHULKER_BOX);
        var bsm = (org.bukkit.inventory.meta.BlockStateMeta) shulker.getItemMeta();
        var box = (org.bukkit.block.ShulkerBox) bsm.getBlockState();
        box.getInventory().addItem(Items.frostGrave(), new ItemStack(Material.COBBLESTONE, 32));
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);
        p.getEnderChest().addItem(Items.claymoreSd(), new ItemStack(Material.DIAMOND, 10), shulker);
        d.backpack = new ItemStack[27];
        d.backpack[0] = Items.natureBoots();
        d.backpack[1] = new ItemStack(Material.GOLD_INGOT, 5);
        var team = new kr.wave.core.data.GlobalData.Team();
        team.id = "keepteam";
        team.display = "keepteam";
        team.members.put(p.getUniqueId(), "마스터");
        team.storage[0] = Items.sealedSword();
        team.storage[1] = new ItemStack(Material.EMERALD, 9);
        plugin.store().global().teams.put(team.id, team);
        p.setLevel(30);
        // 오프라인: 나갈 때 사본, 배낭은 WaveCore 데이터
        away.getInventory().clear();
        away.getInventory().addItem(Items.ruinerPants(), new ItemStack(Material.IRON_INGOT, 20));
        var ad = plugin.store().get(away);
        ad.backpack = new ItemStack[27];
        ad.backpack[3] = Items.russellHelmet();
        away.disconnect();
        server.getScheduler().performTicks(2);
        assertEquals(1, ad.keepItems.size(), "나갈 때 시즌 유지 아이템 사본");
        // 시즌 초기화
        assertTrue(admin.performCommand("시즌 초기화"));
        assertTrue(admin.performCommand("시즌 초기화 확인"));
        assertTrue(java.util.Arrays.stream(p.getInventory().getContents()).allMatch(java.util.Objects::isNull), "인벤토리 비움");
        assertTrue(p.getEnderChest().isEmpty(), "엔더 상자 비움");
        assertEquals(0, p.getLevel());
        assertTrue(java.util.Arrays.stream(team.storage).allMatch(java.util.Objects::isNull), "팀 창고 비움");
        java.util.List<String> bag = new java.util.ArrayList<>();
        for (ItemStack it : d.backpack) if (it != null) bag.add(Msg.name(it));
        assertEquals(6, bag.size(), "시즌 유지 아이템 6개가 배낭으로: " + bag);
        for (String n : new String[]{"종말의 투구", "뒤틀린 차원의 갑옷", "클레이모어", "프로스트 그레이브", "대자연의 황혼", "얼어붙은 제왕의 검"})
            assertTrue(bag.stream().anyMatch(x -> x.contains(n)), n + " in " + bag);
        assertFalse(bag.stream().anyMatch(x -> x.isEmpty()), "일반 아이템은 없음");
        // 오프라인이던 사람: 배낭은 이미 비우고, 다음 접속 때 인벤토리를 비우며 배낭으로
        assertFalse(ad.pendingWipe.isEmpty());
        assertEquals(1, ad.seasonReturn.size(), "배낭 안 시즌 유지 아이템은 모아 둠");
        away.reconnect();
        server.getScheduler().performTicks(3);
        assertTrue(away.hasPlayedBefore(), "다시 접속한 사람은 월드 데이터가 있음");
        assertTrue(java.util.Arrays.stream(away.getInventory().getContents()).allMatch(java.util.Objects::isNull), "다음 접속 때 인벤토리 비움");
        java.util.List<String> abag = new java.util.ArrayList<>();
        for (ItemStack it : ad.backpack) if (it != null) abag.add(Msg.name(it));
        assertEquals(2, abag.size(), abag.toString());
        assertTrue(abag.stream().anyMatch(x -> x.contains("재앙의 서막 바지")) && abag.stream().anyMatch(x -> x.contains("러셀의 패러독스")), abag.toString());
        assertTrue(ad.pendingWipe.isEmpty() && ad.seasonReturn.isEmpty());
        // 맵 초기화 (월드 플레이어 데이터 없음) 후 첫 접속: 사본을 배낭으로
        PlayerMock lost = server.addPlayer("LostWorld");
        server.getScheduler().performTicks(2);
        var ld = plugin.store().get(lost);
        ld.keepItems.add(Items.chaosApocalypse());
        assertFalse(lost.hasPlayedBefore(), "월드 데이터가 없는 상태");
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(lost, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(2);
        assertTrue(java.util.Arrays.stream(ld.backpack).anyMatch(it -> it != null && Msg.name(it).contains("혼돈의 아포칼립스")), "사본을 배낭으로");
        assertTrue(ld.keepItems.isEmpty() || ld.keepItems.stream().noneMatch(it -> Msg.name(it).contains("혼돈의 아포칼립스")), "한 번만 지급");
        // 배낭이 가득 차면 우편함
        PlayerMock full = server.addPlayer("FullBag");
        server.getScheduler().performTicks(2);
        var fd = plugin.store().get(full);
        for (int k = 0; k < 27; k++) fd.backpack[k] = new ItemStack(Material.STONE);
        fd.keepItems.add(Items.thunderAxe());
        int mail = fd.mailbox.size();
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(full, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(2);
        assertEquals(mail + 1, fd.mailbox.size(), "배낭이 차면 우편함");
    }

    @Test
    void chatItemInventoryEnderShare() {
        PlayerMock p = server.addPlayer("Sharer");
        PlayerMock w = server.addPlayer("Viewer");
        server.getScheduler().performTicks(5);
        p.getInventory().clear();
        p.getInventory().setItemInMainHand(Items.chaosHelmet());
        p.getInventory().setItem(20, new ItemStack(Material.DIAMOND, 7));
        p.getInventory().setHelmet(Items.russellHelmet());
        p.getEnderChest().setItem(0, Items.claymoreSd());
        drain(w);
        var msg = net.kyori.adventure.text.Component.text("내 템 [item] 이랑 인벤 [inv], 엔더상자 [ec] 봐");
        server.getPluginManager().callEvent(new io.papermc.paper.event.player.AsyncChatEvent(false, p, new java.util.HashSet<>(),
                io.papermc.paper.chat.ChatRenderer.defaultRenderer(), msg, msg, null));
        server.getScheduler().performTicks(2);
        net.kyori.adventure.text.Component got = null, c;
        while ((c = w.nextComponentMessage()) != null) if (Msg.plain(c).contains("Sharer")) got = c;
        assertNotNull(got);
        String plain = Msg.plain(got);
        assertTrue(plain.contains("내 템 [") && plain.contains("종말의 투구") && plain.contains("이랑 인벤 [Sharer의 인벤토리], 엔더상자 [Sharer의 엔더 상자] 봐"), plain);
        // 아이템 마우스 정보 · 클릭 명령어
        java.util.List<String> cmds = new java.util.ArrayList<>();
        java.util.Map<String, String> byLabel = new java.util.HashMap<>();
        boolean[] itemHover = {false};
        java.util.function.Consumer<net.kyori.adventure.text.Component>[] walk = new java.util.function.Consumer[1];
        walk[0] = comp -> {
            if (comp.clickEvent() != null) {
                cmds.add(comp.clickEvent().value());
                byLabel.put(Msg.plain(comp).contains("엔더") ? "ec" : "inv", comp.clickEvent().value());
            }
            if (comp.hoverEvent() != null && comp.clickEvent() == null) itemHover[0] = true;   // 아이템 설명 (보기 링크 제외)
            comp.children().forEach(walk[0]);
        };
        walk[0].accept(got);
        assertTrue(itemHover[0], "[item] 에 아이템 설명");
        assertEquals(2, cmds.stream().filter(x -> x.startsWith("/공유보기 ")).count(), cmds.toString());
        // 공유 후 내용이 바뀌어도 보낸 순간 모습
        p.getEnderChest().clear();
        String ecCmd = byLabel.get("ec").substring(1);
        assertTrue(w.performCommand(ecCmd));
        assertEquals("Sharer의 엔더 상자", title(w));
        var top = w.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(top.getItem(0)).contains("클레이모어"), "보낸 순간의 엔더 상자");
        // 보기 전용: 클릭해도 못 꺼냄
        var ev = new InventoryClickEvent(w.getOpenInventory(), InventoryType.SlotType.CONTAINER, 0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(ev);
        assertTrue(ev.isCancelled(), "꺼낼 수 없음");
        assertTrue(w.performCommand(byLabel.get("inv").substring(1)));
        assertEquals("Sharer의 인벤토리", title(w));
        top = w.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(top.getItem(0)).contains("러셀의 패러독스"), "투구 칸");
        assertEquals(Material.DIAMOND, top.getItem(20).getType(), "가방 칸 그대로");
        assertTrue(Msg.name(top.getItem(45)).contains("종말의 투구"), "핫바는 맨 아래 줄");
        GuiSnapshot.save(w, "share_inv.json");
        // 10분 뒤 만료
        server.getScheduler().performTicks(20 * 60 * 11);
        drain(w);
        w.closeInventory();
        w.performCommand(ecCmd);
        assertTrue(drain(w).contains("10분이 지나"));
        // 한 메시지 최대 3개
        var shareMod = plugin.module(kr.wave.core.module.ShareModule.class);
        String many = Msg.plain(shareMod.render(p, "[i][i][i][i]"));
        assertEquals(3, many.split("종말의 투구", -1).length - 1, "앞의 3개만 아이템으로: " + many);
        assertTrue(many.endsWith("[i]"), "4번째는 글자 그대로: " + many);
    }

    @Test
    void shareShulkerAndWeaponToggles() {
        PlayerMock p = server.addPlayer("ShulkerSharer");
        PlayerMock w = server.addPlayer("ShulkerViewer");
        server.getScheduler().performTicks(5);
        // [inv] 연두색
        var share = plugin.module(kr.wave.core.module.ShareModule.class);
        net.kyori.adventure.text.Component inv = share.render(p, "[inv]");
        java.util.List<net.kyori.adventure.text.Component> all = new java.util.ArrayList<>(java.util.List.of(inv));
        for (int i = 0; i < all.size(); i++) all.addAll(all.get(i).children());
        assertTrue(all.stream().anyMatch(c -> net.kyori.adventure.text.format.NamedTextColor.GREEN.equals(c.color()) && Msg.plain(c).contains("인벤토리")), "연두색");
        // 엔더 상자 속 셜커 상자 -> 클릭하면 안이 보임
        ItemStack shulker = new ItemStack(Material.SHULKER_BOX);
        var bsm = (org.bukkit.inventory.meta.BlockStateMeta) shulker.getItemMeta();
        var box = (org.bukkit.block.ShulkerBox) bsm.getBlockState();
        box.getInventory().setItem(4, Items.chaosHelmet());
        bsm.setBlockState(box);
        shulker.setItemMeta(bsm);
        p.getEnderChest().setItem(2, shulker);
        net.kyori.adventure.text.Component ec = share.render(p, "[ec]");
        String cmd = null;
        java.util.List<net.kyori.adventure.text.Component> q = new java.util.ArrayList<>(java.util.List.of(ec));
        for (int i = 0; i < q.size(); i++) {
            if (q.get(i).clickEvent() != null) cmd = q.get(i).clickEvent().value();
            q.addAll(q.get(i).children());
        }
        assertNotNull(cmd);
        assertTrue(w.performCommand(cmd.substring(1)));
        assertTrue(allText(w.getOpenInventory().getTopInventory()).contains("안에 든 아이템 보기"));
        click(w, 2, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("셜커 상자 안", title(w));
        assertTrue(Msg.name(w.getOpenInventory().getTopInventory().getItem(4)).contains("종말의 투구"));
        GuiSnapshot.save(w, "share_shulker.json");
        click(w, 27, ClickType.LEFT);   // 뒤로
        server.getScheduler().performTicks(2);
        assertTrue(title(w).contains("엔더 상자"));
        // 컬렉션: 천공의 심판자 화면에서 클레이모어 킬 알림 · 파티클 끄기
        var d = plugin.store().get(p);
        p.closeInventory();
        assertTrue(p.performCommand("컬렉션"));
        click(p, 22, ClickType.LEFT);   // Arbiter of Heaven
        server.getScheduler().performTicks(2);
        assertTrue(title(p).contains("Arbiter of Heaven"), title(p));
        var top = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(top.getItem(29)).contains("전용 킬 알림 : 켜짐"));
        assertTrue(Msg.name(top.getItem(33)).contains("무기 파티클 : 켜짐"));
        GuiSnapshot.save(p, "collection_toggles.json");
        click(p, 29, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 33, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(d.killLogOff.contains("claymore") && d.fxOff.contains("claymore"));
        assertFalse(d.killLogOff.contains("frost"), "무기별로 따로");
        assertTrue(Msg.name(p.getOpenInventory().getTopInventory().getItem(29)).contains("꺼짐"));
        // 킬 알림: 끄면 일반 형식 (한 줄, 무기 이름 괄호)
        PlayerMock v = server.addPlayer("ToggleVictim");
        PlayerMock obs = server.addPlayer("ToggleObs");
        p.getInventory().setItemInMainHand(Items.claymoreSd());
        v.setKiller(p);
        drain(obs);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(p).withDirectEntity(p).build(), new java.util.ArrayList<>(), 0, null));
        String log = drain(obs);
        assertTrue(log.lines().anyMatch(l -> l.contains("ShulkerSharer") && l.contains("ToggleVictim") && l.contains("( ") && l.contains("클레이모어")), "일반 킬 알림: " + log);
        // 다시 켜면 전용 형식 (두 줄)
        d.killLogOff.remove("claymore");
        drain(obs);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(p).withDirectEntity(p).build(), new java.util.ArrayList<>(), 0, null));
        String log2 = drain(obs);
        assertFalse(log2.lines().anyMatch(l -> l.contains("ShulkerSharer") && l.contains("( ")), "전용 형식: " + log2);
        // 저장 · 불러오기
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        try { y.loadFromString(d.toYaml()); } catch (Exception ex) { throw new RuntimeException(ex); }
        var re = new kr.wave.core.data.PlayerData(p.getUniqueId());
        re.load(y);
        assertTrue(re.fxOff.contains("claymore"));
    }

    @Test
    void ruinerPantsProtectionLoweredOnJoin() {
        PlayerMock p = server.addPlayer("OldPants");
        ItemStack old = Items.ruinerPants();
        old.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.PROTECTION, 6);
        p.getInventory().setItem(0, old);
        ItemStack sharp = Items.frostGrave();
        p.getInventory().setItem(1, sharp);
        ItemStack anvil = Items.quantumSword();   // 날카로움 IV → 모루로 V
        anvil.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.SHARPNESS, 5);
        p.getInventory().setItem(2, anvil);
        server.getScheduler().performTicks(25);
        assertEquals(5, p.getInventory().getItem(0).getEnchantmentLevel(org.bukkit.enchantments.Enchantment.PROTECTION), "예전 바지 보호 VI → V");
        assertEquals(7, p.getInventory().getItem(1).getEnchantmentLevel(org.bukkit.enchantments.Enchantment.SHARPNESS), "같은 수치는 그대로");
        assertEquals(5, p.getInventory().getItem(2).getEnchantmentLevel(org.bukkit.enchantments.Enchantment.SHARPNESS), "모루로 올린 바닐라 최대치는 그대로");
    }

    @Test
    void ruinerPantsRework() {
        plugin.getConfig().set("weapons.ruiner-pants.deny-death-chance", 1.0);
        PlayerMock p = server.addPlayer("Ruined");
        server.getScheduler().performTicks(5);
        p.getInventory().setLeggings(Items.ruinerPants());
        String lore = String.join("\n", Items.ruinerPants().getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(lore.contains("낙하 피해와 화염 피해가 20% 감소") && lore.contains("25% 이하") && !lore.contains("넉백") && lore.contains("힘 II") && lore.contains("죽음을 거부") && !lore.contains("저항 I이") && !lore.contains("드롭되지 않습니다"), lore);
        var wm = plugin.module(kr.wave.core.module.WeaponModule.class);
        wm.secondTick();
        var kb = org.bukkit.Registry.ATTRIBUTE.get(org.bukkit.NamespacedKey.minecraft("knockback_resistance"));
        for (var cause : new org.bukkit.event.entity.EntityDamageEvent.DamageCause[]{org.bukkit.event.entity.EntityDamageEvent.DamageCause.FALL, org.bukkit.event.entity.EntityDamageEvent.DamageCause.LAVA, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FIRE_TICK}) {
            var ev = new org.bukkit.event.entity.EntityDamageEvent(p, cause, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(), 4);
            server.getPluginManager().callEvent(ev);
            assertEquals(3.2, ev.getDamage(), 1e-9, cause + " 20% 감소");
        }
        var melee = new org.bukkit.event.entity.EntityDamageEvent(p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(), 4);
        server.getPluginManager().callEvent(melee);
        assertEquals(4.0, melee.getDamage(), 1e-9, "다른 피해는 그대로");
        assertFalse(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH), "체력 많을 때는 없음");
        p.setHealth(4);
        wm.secondTick();
        assertTrue(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH) && p.getPotionEffect(org.bukkit.potion.PotionEffectType.STRENGTH).getAmplifier() == 1, "힘 II");
        assertFalse(p.hasPotionEffect(org.bukkit.potion.PotionEffectType.SPEED), "신속 없음");
        // 치명상 -> 죽음 거부, 체력 절반
        var lethal = new org.bukkit.event.entity.EntityDamageEvent(p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.GENERIC).build(), 100);
        server.getPluginManager().callEvent(lethal);
        assertTrue(lethal.isCancelled());
        assertEquals(WeaponModuleAccess.max(p) / 2, p.getHealth(), 1e-9);
        p.getInventory().setLeggings(null);
        wm.secondTick();
    }

    @Test
    void sanctionsWarnMuteTempBan() {
        PlayerMock admin = server.addPlayer("Op1");
        admin.setOp(true);
        PlayerMock t = server.addPlayer("Bad");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(t);
        var sm = plugin.module(kr.wave.core.module.SanctionModule.class);
        // 경고 3회 -> 자동 채팅 금지 1시간
        for (int i = 0; i < 3; i++) assertTrue(admin.performCommand("경고 Bad 욕설"));
        assertEquals(3, d.warnings);
        assertTrue(d.muteUntil > System.currentTimeMillis() + 50 * 60_000L, "3회 = 자동 뮤트");
        assertTrue(d.sanctions.stream().anyMatch(x -> x.contains("채팅 금지") && x.contains("경고 3회 누적")), d.sanctions.toString());
        // 채팅 · 귓속말 막힘
        drain(t);
        assertNull(sm.check(t, "안녕", false));
        assertTrue(drain(t).contains("채팅이 금지된 상태"));
        drain(admin);
        t.performCommand("귓 Op1 몰래");
        assertFalse(drain(admin).contains("몰래"), "뮤트 중 귓속말 불가");
        assertTrue(admin.performCommand("뮤트해제 Bad"));
        assertNotNull(sm.check(t, "다시 안녕", false));
        // /경고목록, /경고삭제
        drain(t);
        assertTrue(t.performCommand("경고목록"));
        assertTrue(drain(t).contains("3회"));
        assertTrue(admin.performCommand("경고삭제 Bad 2"));
        assertEquals(1, d.warnings);
        // 임시 차단: 바로 내보내고, 기간이 지나면 저절로 풀림
        drain(admin);
        assertTrue(admin.performCommand("임시밴 Bad 2h 핵 사용"));
        String banNotice = dumpChat(admin, "chat_ban_temp.jsonl");
        assertTrue(banNotice.contains("SECURITY NOTICE") && banNotice.contains("Bad") && banNotice.contains("사유 : 핵 사용") && banNotice.contains("해제 :"), banNotice);
        GlobalData.Ban ban = plugin.store().global().bans.get(t.getUniqueId());
        assertNotNull(ban);
        assertFalse(ban.permanent());
        assertEquals("Op1", ban.by);
        assertTrue(Math.abs(ban.until - System.currentTimeMillis() - 2 * 3_600_000L) < 60_000);
        assertFalse(t.isOnline(), "접속 중이면 내보냄");
        var ev = new org.bukkit.event.player.AsyncPlayerPreLoginEvent("Bad", java.net.InetAddress.getLoopbackAddress(), t.getUniqueId());
        preLogin(ev);
        assertEquals(org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.KICK_BANNED, ev.getLoginResult());
        assertTrue(Msg.plain(ev.kickMessage()).contains("일시적으로 차단"), Msg.plain(ev.kickMessage()));
        ban.until = System.currentTimeMillis() - 1;
        var ev2 = new org.bukkit.event.player.AsyncPlayerPreLoginEvent("Bad", java.net.InetAddress.getLoopbackAddress(), t.getUniqueId());
        preLogin(ev2);
        assertEquals(org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.ALLOWED, ev2.getLoginResult(), "기간이 지나면 풀림");
        assertNull(plugin.store().global().bans.get(t.getUniqueId()));
        // 잘못된 기간
        drain(admin);
        admin.performCommand("임시밴 Bad 이틀 x");
        assertTrue(drain(admin).contains("기간 형식"));
        // 영구 차단도 기록됨
        drain(admin);
        admin.performCommand("serverban Bad 테스트");
        assertTrue(dumpChat(admin, "chat_ban_perm.jsonl").contains("영구 차단"));
        assertTrue(plugin.store().global().bans.get(t.getUniqueId()).permanent());
        assertTrue(d.sanctions.stream().anyMatch(x -> x.contains("영구 차단")));
        admin.performCommand("unserverban Bad");
        assertTrue(d.sanctions.get(d.sanctions.size() - 1).contains("차단 해제"));
        assertTrue(new java.io.File(plugin.getDataFolder(), "logs/sanctions.log").isFile());
        assertEquals(-1, kr.wave.core.util.Dur.parse("abc"));
        assertEquals(0, kr.wave.core.util.Dur.parse("영구"));
        assertEquals(36 * 3_600_000L, kr.wave.core.util.Dur.parse("1d12h"));
        assertEquals("1일 12시간", kr.wave.core.util.Dur.text(36 * 3_600_000L));
    }

    @Test
    void chatFilter() {
        plugin.getConfig().set("chat-filter.bad-words", java.util.List.of("바보"));
        plugin.getConfig().set("links.discord", "https://discord.gg/ourserver");
        plugin.getConfig().set("chat-filter.min-interval-ms", 0);
        PlayerMock p = server.addPlayer("Chatty");
        server.getScheduler().performTicks(5);
        var sm = plugin.module(kr.wave.core.module.SanctionModule.class);
        assertEquals("너 ** 야", sm.check(p, "너 바보 야", false));
        String masked = sm.check(p, "너 바 . 보 야", false);
        assertFalse(masked.contains("바") || masked.contains("보"), "띄어쓰기 · 기호를 넣어도 가림: " + masked);
        drain(p);
        assertNull(sm.check(p, "123.45.67.89 로 와", false), "IP 광고");
        assertNull(sm.check(p, "놀러와 abcserver.kr", false), "다른 서버 주소");
        assertNull(sm.check(p, "놀러와 abcserver 점 kr", false), "한글로 쓴 주소");
        assertTrue(drain(p).contains("서버 주소"));
        assertNotNull(sm.check(p, "디코 discord.gg 들어와", false), "우리 서버 링크는 허용");
        assertNotNull(sm.check(p, "가격은 1.5 배", false), "숫자는 광고 아님");
        // 같은 말 반복
        assertNotNull(sm.check(p, "ㅎㅇ", false));
        assertNotNull(sm.check(p, "ㅎ ㅇ", false));
        assertNull(sm.check(p, "ㅎㅇ", false), "같은 말 3번째");
        // 너무 빠름
        plugin.getConfig().set("chat-filter.min-interval-ms", 60_000);
        drain(p);
        assertNull(sm.check(p, "둘째 말", false));
        assertTrue(drain(p).contains("너무 빠르게"));
        // 관리자는 필터 없음
        p.setOp(true);
        assertEquals("바보", sm.check(p, "바보", false));
    }

    @Test
    void lookupRefundAndProfile() {
        PlayerMock admin = server.addPlayer("Op2");
        admin.setOp(true);
        PlayerMock t = server.addPlayer("Payer");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(t);
        d.money = 12_345;
        d.exMoney = 1_000;
        d.exMoneyTotal = 50_000;
        d.level = 12;
        d.ranks.add("supreme");
        d.attendStreak = 4;
        d.attendTotal = 20;
        admin.performCommand("경고 Payer 도배");
        // 환불: 잔액만 늘고 누적 충전액은 그대로
        assertTrue(admin.performCommand("환불 Payer 3000 결제 오류"));
        assertEquals(4_000, d.exMoney);
        assertEquals(50_000, d.exMoneyTotal);
        assertTrue(drain(t).contains("환불"));
        kr.wave.core.util.TxLog.shutdown();
        // 조회 GUI
        assertTrue(admin.performCommand("조회 Payer"));
        assertTrue(title(admin).contains("관리자 조회"));
        String all = allText(admin.getOpenInventory().getTopInventory());
        assertTrue(all.contains("12,345") && all.contains("4,000") && all.contains("50,000") && all.contains("도배") && all.contains("Supreme"), all);
        assertTrue(all.contains("환불"), "최근 유료 캐시 기록에 환불: " + all);
        GuiSnapshot.save(admin, "lookup.json");
        click(admin, 37, ClickType.LEFT);   // 경고 버튼 -> 명령어 입력 안내
        server.getScheduler().performTicks(2);
        // 일반 유저는 /조회 불가, /정보 가능
        assertFalse(guiOpen(t) && title(t).contains("관리자"));
        t.performCommand("조회 Op2");
        assertFalse(guiOpen(t) && title(t).contains("관리자"));
        PlayerMock v = server.addPlayer("Viewer");
        server.getScheduler().performTicks(2);
        assertTrue(v.performCommand("정보 Payer"));
        assertTrue(title(v).contains("플레이어 정보"));
        String info = allText(v.getOpenInventory().getTopInventory());
        assertTrue(info.contains("레벨 : 12") && info.contains("Supreme") && info.contains("컬렉션") && info.contains("자세히 보기") && !info.contains("Arbiter of Heaven")
                && !info.contains("12,345") && !info.contains("연속 출석") && !info.contains("칭호"), info);
        GuiSnapshot.save(v, "profile.json");
        d.collected.add(Msg.name(Items.claymoreSd()));
        assertTrue(v.performCommand("정보 Payer"));
        click(v, 23, ClickType.LEFT);   // 컬렉션 자세히 (보기 전용)
        server.getScheduler().performTicks(2);
        assertTrue(title(v).contains("Payer 의 컬렉션"), title(v));
        String cols = allText(v.getOpenInventory().getTopInventory());
        assertTrue(cols.contains("✔") && cols.contains("✘") && cols.contains("1 / 1"), cols);
        GuiSnapshot.save(v, "profile_collection.json");
        click(v, 39, ClickType.LEFT);   // 뒤로 가기 -> 정보 창
        server.getScheduler().performTicks(2);
        assertTrue(title(v).contains("플레이어 정보"));
        drain(v);
        click(v, 31, ClickType.LEFT);   // 귓속말 버튼
        server.getScheduler().performTicks(2);
        net.kyori.adventure.text.Component c;
        boolean suggest = false;
        while ((c = v.nextComponentMessage()) != null) {
            var ev = clickOwner(c);
            if (ev != null && ev.value().equals("/귓 Payer ")) suggest = true;
        }
        assertTrue(suggest, "귓속말 입력 버튼");
    }

    private void waitBackup(kr.wave.core.module.OpsModule ops) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            server.getScheduler().waitAsyncTasksFinished();
            server.getScheduler().performTicks(1);
            if (!ops.backupRunning()) break;
            Thread.sleep(50);
        }
        Thread.sleep(50);
        server.getScheduler().performTicks(2);
    }

    @Test
    void profileSettingsCollectionPrivacyAndHitFx() {
        PlayerMock a = server.addPlayer("Owner");
        PlayerMock b = server.addPlayer("Looker");
        server.getScheduler().performTicks(5);
        PlayerData da = plugin.store().get(a);
        assertTrue(a.performCommand("메뉴"));
        click(a, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("프로필", title(a));
        String all = allText(a.getOpenInventory().getTopInventory());
        assertTrue(all.contains("컬렉션 공개") && all.contains("무기 타격 파티클") && all.contains("칭호") && all.contains("닉네임 색상"), all);
        GuiSnapshot.save(a, "profile_settings.json");
        // 컬렉션 비공개
        click(a, 29, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertFalse(da.collectionPublic);
        assertTrue(allText(a.getOpenInventory().getTopInventory()).contains("비공개"));
        assertTrue(b.performCommand("정보 Owner"));
        String info = allText(b.getOpenInventory().getTopInventory());
        assertTrue(info.contains("비공개") && !info.contains("자세히 보기"), info);
        click(b, 23, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(title(b).contains("플레이어 정보"), "비공개면 컬렉션 창이 안 열림");
        assertTrue(a.performCommand("정보 Owner"));
        assertTrue(allText(a.getOpenInventory().getTopInventory()).contains("자세히 보기"), "본인은 볼 수 있음");
        // 무기 타격 파티클: 가진 무기(클레이모어)만 설정 가능
        a.getInventory().addItem(Items.claymoreSd());
        assertTrue(a.performCommand("메뉴"));
        click(a, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(a, 31, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals("무기 타격 파티클", title(a));
        var inv = a.getOpenInventory().getTopInventory();
        int slot = -1;
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) != null && Msg.name(inv.getItem(i)).contains("천공의 심판자 클레이모어")) slot = i;
        assertTrue(slot > 0, allText(inv));
        String fxAll = allText(inv);
        assertTrue(fxAll.contains("아이템을 보유하고 있지 않습니다.") && fxAll.contains("클릭하여 끄기") && !fxAll.contains("숨기기"), fxAll);
        click(a, slot, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(da.hideFx.contains("claymore"));
        assertTrue(allText(a.getOpenInventory().getTopInventory()).contains("클릭하여 활성화"));
        // 없는 무기는 눌러도 안 바뀜
        var inv2 = a.getOpenInventory().getTopInventory();
        for (int i = 0; i < inv2.getSize(); i++) if (inv2.getItem(i) != null && Msg.name(inv2.getItem(i)).contains("혼돈의 아포칼립스")) {
            click(a, i, ClickType.LEFT);
            server.getScheduler().performTicks(2);
        }
        assertFalse(da.hideFx.contains("chaos"));
        assertEquals(java.util.Set.of("claymore"), da.hideFx);
        assertFalse(allText(a.getOpenInventory().getTopInventory()).contains("모두"), "모두 켜기 · 끄기 버튼 없음");
        GuiSnapshot.save(a, "hit_fx.json");
        assertEquals("claymore", kr.wave.core.module.WeaponModule.fxKey(Items.N_CLAYMORE_SD));
        assertEquals("chaos", kr.wave.core.module.WeaponModule.fxKey(Msg.name(Items.chaosApocalypse())));
        assertNull(kr.wave.core.module.WeaponModule.fxKey("돌 검"));
        // 저장 후 다시 읽어도 유지
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        try {
            y.loadFromString(da.toYaml());
        } catch (org.bukkit.configuration.InvalidConfigurationException ex) {
            throw new RuntimeException(ex);
        }
        PlayerData copy = new PlayerData(a.getUniqueId());
        copy.load(y);
        assertTrue(copy.hideFx.contains("claymore") && !copy.collectionPublic);
        // 클레이모어로 때리면: 숨긴 a 에게는 파티클 안 감, b 에게는 감 (Fx 범위 확인)
        int[] seen = {0, 0};
        kr.wave.core.util.Fx.hides((pl, k) -> {
            if (pl == a) seen[0]++;
            if (pl == b) seen[1]++;
            return plugin.store().get(pl).hideFx.contains(k);
        });
        kr.wave.core.util.Fx.scoped("claymore", () -> kr.wave.core.util.Fx.p(a.getLocation(), org.bukkit.Particle.CRIT, 3, 0.2, 0));
        assertTrue(seen[0] > 0 && seen[1] > 0, "보는 사람마다 확인");
        kr.wave.core.util.Fx.hides((pl, k) -> plugin.store().get(pl).hideFx.contains(k));
        // 다시 클릭하면 활성화
        click(a, slot, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(da.hideFx.isEmpty());
        // 여러 무기를 가진 경우 (렌더링용): 4개 보유, 프로스트 그레이브만 꺼 둠
        a.getInventory().addItem(Items.frostGrave(), Items.chaosApocalypse(), Items.sealedSword());
        da.hideFx.add("frost");
        a.closeInventory();
        assertTrue(a.performCommand("메뉴"));
        click(a, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(a, 31, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        String mixed = allText(a.getOpenInventory().getTopInventory());
        assertTrue(mixed.contains("켜짐") && mixed.contains("꺼짐") && mixed.contains("아이템을 보유하고 있지 않습니다."), mixed);
        var mi = a.getOpenInventory().getTopInventory();
        for (int i = 0; i < mi.getSize(); i++) {
            var it = mi.getItem(i);
            if (it != null && Msg.name(it).contains("프로스트 그레이브")) {
                assertEquals(Items.frostGrave().getType(), it.getType(), "꺼 둬도 원래 아이템 모양");
                assertEquals(Boolean.FALSE, it.getItemMeta().getEnchantmentGlintOverride(), "꺼짐은 반짝임 없음");
            }
        }
        GuiSnapshot.save(a, "hit_fx_mixed.json");
    }

    @Test
    void levelUpTo50() {
        assertEquals(50, kr.wave.core.module.LevelModule.MAX_LEVEL);
        assertEquals(60_000, kr.wave.core.module.LevelModule.needed(17));
        assertEquals(65_000, kr.wave.core.module.LevelModule.needed(18));
        assertEquals(220_000, kr.wave.core.module.LevelModule.needed(49));
        PlayerMock p = server.addPlayer("Grinder");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.level = 49;
        d.exp = 219_990;
        var ore0 = server.getWorld("world").getBlockAt(0, 10, 0);
        ore0.setType(Material.DIAMOND_ORE);
        server.getPluginManager().callEvent(new BlockBreakEvent(ore0, p));
        assertEquals(50, d.level, "49 -> 50");
        assertTrue(d.mailbox.stream().anyMatch(it -> Msg.name(it).contains("Legendary 무기 교환권")), "50레벨 보상");
        d.exp = 999_999;
        var ore1 = server.getWorld("world").getBlockAt(1, 10, 0);
        ore1.setType(Material.DIAMOND_ORE);
        server.getPluginManager().callEvent(new BlockBreakEvent(ore1, p));
        assertEquals(50, d.level, "50 이 최고");
        assertTrue(p.performCommand("levelstats"));
        Gui g = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        for (int i = 0; i < 5; i++) {
            click(p, g.last() + 8, ClickType.LEFT);
            server.getScheduler().performTicks(2);
            g = (Gui) p.getOpenInventory().getTopInventory().getHolder();
        }
        String last = allText(p.getOpenInventory().getTopInventory());
        assertTrue(last.contains("레벨 50") && last.contains("Legendary 무기 교환권") && !last.contains("레벨 51"), last);
        GuiSnapshot.save(p, "level_last.json");
    }

    @Test
    void joinMessageByTitle() {
        PlayerMock lord = joinFrom("Lord2", "10.2.0.2");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(lord);
        d.titles.add("overlord");
        d.titles.add("supreme");
        String rk = kr.wave.core.module.RankingModule.titleKey("S1", kr.wave.core.module.RankingModule.Cat.MONEY, 1);
        d.titles.add(rk);
        String rk5 = kr.wave.core.module.RankingModule.titleKey("S1", kr.wave.core.module.RankingModule.Cat.KILLS, 5);
        d.titles.add(rk5);
        // 프로필에 입장 메시지 설정은 없음
        assertTrue(lord.performCommand("메뉴"));
        click(lord, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertFalse(allText(lord.getOpenInventory().getTopInventory()).contains("입장 메시지"), "입장 메시지 설정 없음");
        assertEquals(Material.CLOCK, lord.getOpenInventory().getTopInventory().getItem(33).getType(), "출석은 33번 칸 (아래 줄 29 · 31 · 33 가운데 정렬)");
        // 칭호 창: 특수 기능은 순위 · OVER LORD 칭호에만
        click(lord, 10, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        var inv = lord.getOpenInventory().getTopInventory();
        int special = 0;
        for (ItemStack it : inv.getContents()) {
            if (it == null || it.getItemMeta() == null || it.getItemMeta().lore() == null) continue;
            String lore = String.join("\n", it.getItemMeta().lore().stream().map(Msg::plain).toList());
            boolean sp = lore.contains("전용 입장 메시지");
            if (sp) special++;
            if (Msg.name(it).contains("Supreme")) assertFalse(sp, "랭크 칭호는 특수 기능 없음");
        }
        assertEquals(2, special, "OVER LORD · 순위 1위 칭호 (5위 칭호는 없음)");
        // 칭호 없음 / 일반 칭호: 기본 줄 ([+] 닉네임, 퇴장 메시지와 같은 모양)
        String none = joinLine(lord);
        assertTrue(none.contains("[+] Lord2 님이 접속했습니다.") && !none.contains(" | "), none);
        d.activeTitle = "supreme";
        String sup = joinLine(lord);
        assertTrue(sup.contains("[+] Lord2 님이 접속했습니다.") && !sup.contains("OVER LORD") && !sup.contains("제왕"), sup);
        // OVER LORD 칭호
        d.activeTitle = "overlord";
        String lo = joinLine(lord);
        assertTrue(lo.contains("OVER LORD | Lord2 님이 접속했습니다.") && !lo.contains("제왕"), lo);
        // 순위 칭호: 칭호에 새겨진 시즌 · 순위 그대로 (지금 순위와 상관없음)
        d.activeTitle = rk;
        String rl = joinLine(lord);
        assertTrue(rl.contains("a [👑] S1 부의 제왕 1위 | Lord2 님이 접속했습니다. a"), rl);
        drain(lord);
        chatAndWait(lord, "안녕");
        String said = drain(lord);
        assertTrue(said.contains(" - Lord2 : 안녕") && !said.contains("a  - "), "채팅에는 난독화 글자 없음 (입장 메시지만): " + said);
        // 메뉴 머리의 "랭크" 는 칭호가 아니라 랭크
        lord.performCommand("메뉴");
        String head = String.join("\n", lord.getOpenInventory().getTopInventory().getItem(19).getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(head.contains("랭크 : " + Msg.plainOf(kr.wave.core.module.ProfileModule.rankLabel(d))) && !head.contains("제왕"), head);
        lord.closeInventory();
        // 4~10위 순위 칭호는 기본 줄
        d.activeTitle = rk5;
        String r5 = joinLine(lord);
        assertTrue(r5.contains("[+] Lord2 님이 접속했습니다.") && !r5.contains(" | "), r5);
        d.activeTitle = rk;
        // 가지지 않은 칭호 키면 기본
        d.titles.remove(rk);
        assertTrue(joinLine(lord).contains("[+] Lord2 님이 접속했습니다."));
        // 예전 ★7 (입장 메시지) 를 받은 사람은 불러올 때 OVER LORD 칭호가 생김
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        y.set("overlord-claimed", java.util.List.of(7));
        y.set("ranks", java.util.List.of("ultimate"));
        var old = new PlayerData(java.util.UUID.randomUUID());
        old.load(y);
        assertTrue(old.titles.contains("overlord") && old.titles.contains("ultimate"));
    }

    /** 실제 입장 이벤트를 다시 보내 입장 메시지 한 줄을 얻음 (MockBukkit 은 입장 메시지를 채팅으로 보내지 않음) */
    private String joinLine(PlayerMock p) {
        if (!p.hasPlayedBefore()) {   // 처음 접속은 환영 화면(입장 줄 없음) -> 다시 접속한 상태로
            p.disconnect();
            p.reconnect();
            server.getScheduler().performTicks(2);
        }
        var je = new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.text("x"));
        server.getPluginManager().callEvent(je);
        server.getScheduler().performTicks(10);
        return je.joinMessage() == null ? "" : Msg.plain(je.joinMessage());
    }

    @Test
    void altGuard() throws Exception {
        PlayerMock admin = joinFrom("Guard", "10.0.0.9");
        admin.setOp(true);
        PlayerMock main = joinFrom("MainAcc", "10.0.0.5");
        server.getScheduler().performTicks(5);
        UUID mainId = main.getUniqueId();
        assertTrue(admin.performCommand("임시밴 MainAcc 1d 핵"));
        // 같은 곳에서 다른 계정 접속 -> 알림 (기본 alert: 접속은 됨)
        drain(admin);
        var ev = new org.bukkit.event.player.AsyncPlayerPreLoginEvent("SubAcc", java.net.InetAddress.getByName("10.0.0.5"), UUID.randomUUID());
        preLogin(ev);
        assertEquals(org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.ALLOWED, ev.getLoginResult());
        server.getScheduler().performTicks(2);
        String seen = drain(admin);
        assertTrue(seen.contains("[부계정]") && seen.contains("SubAcc") && seen.contains("MainAcc"), seen);
        // 다른 곳은 조용
        var other = new org.bukkit.event.player.AsyncPlayerPreLoginEvent("Clean", java.net.InetAddress.getByName("10.0.0.77"), UUID.randomUUID());
        preLogin(other);
        server.getScheduler().performTicks(2);
        assertFalse(drain(admin).contains("[부계정]"));
        // block 이면 막음, allow 목록은 통과
        plugin.getConfig().set("alt-guard.action", "block");
        var ev2 = new org.bukkit.event.player.AsyncPlayerPreLoginEvent("SubAcc2", java.net.InetAddress.getByName("10.0.0.5"), UUID.randomUUID());
        preLogin(ev2);
        assertEquals(org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.KICK_BANNED, ev2.getLoginResult());
        plugin.getConfig().set("alt-guard.allow", java.util.List.of("Brother"));
        var ev3 = new org.bukkit.event.player.AsyncPlayerPreLoginEvent("Brother", java.net.InetAddress.getByName("10.0.0.5"), UUID.randomUUID());
        preLogin(ev3);
        assertEquals(org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.ALLOWED, ev3.getLoginResult());
        // 접속한 계정은 /부계정 · /조회 에 나옴
        plugin.getConfig().set("alt-guard.action", "alert");
        joinFrom("SubAcc", "10.0.0.5");
        server.getScheduler().performTicks(2);
        drain(admin);
        assertTrue(admin.performCommand("부계정 MainAcc"));
        String alts = drain(admin);
        assertTrue(alts.contains("SubAcc") && !alts.contains("Guard"), alts);
        assertTrue(admin.performCommand("조회 SubAcc"));
        assertTrue(allText(admin.getOpenInventory().getTopInventory()).contains("MainAcc"));
        // 주소는 그대로 저장하지 않음
        var alt = plugin.module(kr.wave.core.module.AltModule.class);
        alt.save();
        String file = java.nio.file.Files.readString(new java.io.File(plugin.getDataFolder(), "alts.yml").toPath());
        assertFalse(file.contains("10.0.0.5") || file.contains("10_0_0_5"), file);
        assertTrue(alt.sameNetwork(mainId, server.getPlayerExact("SubAcc").getUniqueId()));
    }

    @Test
    void rankingTop200AndRewards() {
        plugin.getConfig().set("ranking.rewards.1.money", 1000);
        plugin.getConfig().set("ranking.rewards.2-3.money", 500);
        plugin.getConfig().set("ranking.rewards.4-10.money", 100);
        PlayerMock admin = joinFrom("RankOp", "10.1.0.1");
        admin.setOp(true);
        plugin.getConfig().set("ranking.exclude", java.util.List.of("RankOp"));
        java.util.List<PlayerMock> ps = new java.util.ArrayList<>();
        for (int i = 1; i <= 12; i++) ps.add(joinFrom("R" + i, "10.1.1." + i));
        server.getScheduler().performTicks(5);
        for (int i = 0; i < 12; i++) plugin.store().get(ps.get(i)).money = (i + 1) * 10_000L;   // R12 가 1위
        plugin.store().get(admin).money = 999_999_999L;   // 제외 목록
        var rm = plugin.module(kr.wave.core.module.RankingModule.class);
        ps.get(0).performCommand("메뉴");
        var mi = ps.get(0).getOpenInventory().getTopInventory();
        int rs = -1, as = -1;
        for (int i = 0; i < mi.getSize(); i++) {
            if (mi.getItem(i) == null) continue;
            if (Msg.name(mi.getItem(i)).equals("랭킹")) rs = i;
            if (Msg.name(mi.getItem(i)).equals("경매")) as = i;
        }
        assertEquals(as + 1, rs, "랭킹은 경매 바로 옆");
        click(ps.get(0), rs, ClickType.LEFT);   // 메뉴의 랭킹 버튼
        server.getScheduler().performTicks(2);
        assertTrue(title(ps.get(0)).contains("순위 · "), "메뉴에서 랭킹 열림: " + title(ps.get(0)));
        ps.get(0).closeInventory();
        assertTrue(ps.get(0).performCommand("순위 돈"));
        assertTrue(title(ps.get(0)).contains("순위 · 돈"), title(ps.get(0)));
        var inv = ps.get(0).getOpenInventory().getTopInventory();
        assertTrue(Msg.name(inv.getItem(9)).contains("#1") && Msg.name(inv.getItem(9)).contains("R12"), Msg.name(inv.getItem(9)));
        assertTrue(Msg.name(inv.getItem(20)).contains("#12") && Msg.name(inv.getItem(20)).contains("R1"));
        assertFalse(allText(inv).contains("RankOp"), "제외 목록");
        assertTrue(allText(inv).contains("TOP 10"));
        GuiSnapshot.save(ps.get(0), "ranking.json");
        assertEquals(1, rm.rankOf(kr.wave.core.module.RankingModule.Cat.MONEY, ps.get(11).getUniqueId()));
        // 탭 이동
        assertFalse(allText(inv).contains("레벨 순위") || allText(inv).contains("컬렉션 순위"), "레벨 · 컬렉션 분야 없음");
        click(ps.get(0), 3, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(title(ps.get(0)).contains("처치"));
        click(ps.get(0), 5, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertTrue(title(ps.get(0)).contains("결투"));
        // 처치 수: 같은 상대를 바로 다시 처치해도 셈
        PlayerMock k = ps.get(0), v = ps.get(1);
        for (int i = 0; i < 2; i++) {
            v.setKiller(k);
            server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(v, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
        }
        assertEquals(2, plugin.store().get(k).kills);
        assertTrue(rm.rankOf(kr.wave.core.module.RankingModule.Cat.KILLS, k.getUniqueId()) > 0, "처치 순위에 바로 반영");
        PlayerMock twin = joinFrom("Twin", "10.1.1.1");   // R1 과 같은 곳
        server.getScheduler().performTicks(2);
        twin.setKiller(k);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(twin, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
        assertEquals(3, plugin.store().get(k).kills, "같은 곳(부계정) 처치도 셈 (ranking.count-same-ip 기본 true)");
        plugin.getConfig().set("ranking.count-same-ip", false);
        PlayerMock twin2 = joinFrom("Twin2", "10.1.1.1");
        server.getScheduler().performTicks(2);
        twin2.setKiller(k);
        server.getPluginManager().callEvent(new org.bukkit.event.entity.PlayerDeathEvent(twin2, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(k).withDirectEntity(k).build(), new java.util.ArrayList<>(), 0, null));
        assertEquals(3, plugin.store().get(k).kills, "false 면 같은 곳 처치는 세지 않음");
        plugin.getConfig().set("ranking.count-same-ip", true);
        // TOP 10 입장 메시지
        // 순위 칭호를 단 사람만 (칭호 특수 기능)
        for (var e : java.util.Map.of(11, 1, 5, 7).entrySet()) {
            var dd = plugin.store().get(ps.get(e.getKey()));
            String key = kr.wave.core.module.RankingModule.titleKey("S1", kr.wave.core.module.RankingModule.Cat.MONEY, e.getValue());
            dd.titles.add(key);
            dd.activeTitle = key;
        }
        String join = joinLine(ps.get(11));
        assertTrue(join.contains("a [👑] S1 부의 제왕 1위 | R12 님이 접속했습니다. a") && !join.contains("서버에"), "기본 줄을 바꿔 씀: " + join);
        assertTrue(!join.contains("!"), "느낌표 대신 마침표: " + join);
        // 4~10위는 Ranking #순위
        var jl = Msg.c(kr.wave.core.module.RankingModule.joinLine(kr.wave.core.module.RankingModule.Cat.MONEY, 1, "S1").replace("%name%", "X"));
        assertTrue(net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(jl).contains("<bold>"), "태그는 굵게");
        // 닉네임과 "님이 입장했습니다" 는 굵지 않음
        var full = Msg.fill(kr.wave.core.module.RankingModule.joinLine(kr.wave.core.module.RankingModule.Cat.MONEY, 1, "S1"), "%name%", Msg.c("&fNAMEX"));
        java.util.List<String> boldTexts = new java.util.ArrayList<>();
        java.util.function.BiConsumer<net.kyori.adventure.text.Component, Boolean>[] walk = new java.util.function.BiConsumer[1];
        walk[0] = (comp, parentBold) -> {
            var st = comp.decoration(net.kyori.adventure.text.format.TextDecoration.BOLD);
            boolean b = st == net.kyori.adventure.text.format.TextDecoration.State.TRUE || (st == net.kyori.adventure.text.format.TextDecoration.State.NOT_SET && parentBold);
            if (b && comp instanceof net.kyori.adventure.text.TextComponent tc && !tc.content().isBlank()) boldTexts.add(tc.content());
            for (var ch : comp.children()) walk[0].accept(ch, b);
        };
        walk[0].accept(full, false);
        String bt = String.join("", boldTexts);
        assertTrue(bt.contains("부의") && !bt.contains("NAMEX") && !bt.contains("접속"), "굵은 글자: " + bt);
        String join7 = joinLine(ps.get(5));
        assertTrue(join7.contains("[+] R6 님이 접속했습니다.") && !join7.contains("7위"), "4~10위 칭호는 특수 기능 없음 (기본 줄): " + join7);
        plugin.store().get(ps.get(11)).activeTitle = null;   // 아래에서 칭호 창으로 다시 달아 봄
        plugin.store().get(ps.get(5)).activeTitle = null;
        // 보상: 미리보기 -> 확인
        drain(admin);
        assertTrue(admin.performCommand("순위 보상"));
        assertTrue(drain(admin).contains("R12"));
        long before = plugin.store().get(ps.get(11)).money;
        assertTrue(admin.performCommand("순위 보상 확인"));
        PlayerData top = plugin.store().get(ps.get(11));
        assertEquals(before + 1000, top.money, "1위 보상");
        assertTrue(top.mailbox.stream().anyMatch(it -> Msg.name(it).contains("부의 제왕 트로피 · 1위")), "순위가 새겨진 트로피");
        assertTrue(plugin.store().get(k).mailbox.stream().anyMatch(it -> Msg.name(it).equals("닉네임 색상 변경권 (Rose Shadow)")), "킬의 제왕 1~3위: Rose Shadow");
        for (PlayerMock x : ps) {
            int kRank = rm.rankOf(kr.wave.core.module.RankingModule.Cat.KILLS, x.getUniqueId());
            assertEquals(kRank >= 1 && kRank <= 3, plugin.store().get(x).mailbox.stream().anyMatch(it -> Msg.name(it).contains("Rose Shadow")), "처치 1~3위만: " + x.getName());
        }
        ItemStack trophy = top.mailbox.stream().filter(it -> Msg.name(it).contains("트로피")).findFirst().orElseThrow();
        assertFalse(Items.seasonKeepIn(new ItemStack[]{trophy}).isEmpty(), "트로피는 시즌이 지나도 유지");
        assertTrue(top.mailbox.stream().anyMatch(it -> Msg.name(it).equals("닉네임 색상 변경권 (Solar Flare)")), "부의 제왕 1위: Solar Flare");
        ItemStack paper = plugin.store().get(k).mailbox.stream().filter(it -> Msg.name(it).contains("Rose Shadow")).findFirst().orElseThrow();
        assertTrue(paper.getItemMeta().lore().stream().map(Msg::plain).anyMatch(l -> l.contains("킬의 제왕 랭킹 1위 보상입니다.")), "변경권 설명에 시즌 · 순위 지정");
        // 트로피: 드롭 방지 · 우편 금지 (GUI) · 주인만 줍기 · 폭발 · 불 · 사라짐 방지
        PlayerMock owner = ps.get(11), other = ps.get(0);
        assertTrue(kr.wave.core.module.WeaponModule.isKeepOnDeath(trophy), "드롭 방지 · 사망 시 유지");
        var dropped = owner.getWorld().dropItem(owner.getLocation(), trophy.clone());
        var dropEv = new org.bukkit.event.player.PlayerDropItemEvent(owner, dropped);
        server.getPluginManager().callEvent(dropEv);
        assertTrue(dropEv.isCancelled(), "버릴 수 없음");
        var pickOther = new org.bukkit.event.entity.EntityPickupItemEvent(other, dropped, 0);
        server.getPluginManager().callEvent(pickOther);
        assertTrue(pickOther.isCancelled(), "다른 플레이어는 못 주움");
        var pickOwner = new org.bukkit.event.entity.EntityPickupItemEvent(owner, dropped, 0);
        server.getPluginManager().callEvent(pickOwner);
        assertFalse(pickOwner.isCancelled(), "주인은 주움");
        var boom = new org.bukkit.event.entity.EntityDamageEvent(dropped, org.bukkit.event.entity.EntityDamageEvent.DamageCause.BLOCK_EXPLOSION, org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.EXPLOSION).build(), 10);
        server.getPluginManager().callEvent(boom);
        assertTrue(boom.isCancelled(), "폭발 · 불에 안 사라짐");
        var despawn = new org.bukkit.event.entity.ItemDespawnEvent(dropped, dropped.getLocation());
        server.getPluginManager().callEvent(despawn);
        assertTrue(despawn.isCancelled(), "시간이 지나도 안 사라짐");
        var dirt = owner.getWorld().dropItem(owner.getLocation(), new ItemStack(Material.DIRT));
        var pickDirt = new org.bukkit.event.entity.EntityPickupItemEvent(other, dirt, 0);
        server.getPluginManager().callEvent(pickDirt);
        assertFalse(pickDirt.isCancelled(), "다른 아이템은 그대로");
        owner.getInventory().setItemInMainHand(trophy.clone());
        int otherMail = plugin.store().get(other).mailbox.size();
        assertTrue(owner.performCommand("메일 보내기 R1"));
        assertTrue(title(owner).contains("전송 불가"), title(owner));
        assertEquals(otherMail, plugin.store().get(other).mailbox.size(), "트로피는 우편으로 못 보냄");
        assertTrue(Items.isTrophy(owner.getInventory().getItemInMainHand()), "손에 그대로");
        GuiSnapshot.save(owner, "trophy_block.json");
        owner.closeInventory();
        var box = new ItemStack(Material.SHULKER_BOX);
        var bm = (org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta();
        var sb = (org.bukkit.block.ShulkerBox) bm.getBlockState();
        sb.getInventory().addItem(Items.endGateway());
        bm.setBlockState(sb); box.setItemMeta(bm);
        for (ItemStack gw : java.util.List.of(Items.endGateway(), box)) {
            owner.getInventory().setItemInMainHand(gw);
            assertTrue(owner.performCommand("메일 보내기 R1"));
            assertEquals(otherMail, plugin.store().get(other).mailbox.size(), "게이트웨이 우편 불가");
            assertEquals(gw.getType(), owner.getInventory().getItemInMainHand().getType(), "손에 그대로");
        }
        owner.getInventory().setItemInMainHand(trophy.clone());
        int auctions = plugin.store().global().auctions.size(), market = plugin.store().global().market.size();
        assertTrue(owner.performCommand("경매 등록 1000"));
        assertTrue(title(owner).contains("등록 불가"), "경매: " + title(owner));
        owner.closeInventory();
        assertTrue(owner.performCommand("판매 1000"));
        assertTrue(title(owner).contains("등록 불가"), "장터: " + title(owner));
        assertEquals(auctions, plugin.store().global().auctions.size(), "경매에 안 올라감");
        assertEquals(market, plugin.store().global().market.size(), "장터에 안 올라감");
        assertTrue(Items.isTrophy(owner.getInventory().getItemInMainHand()), "손에 그대로");
        owner.closeInventory();
        owner.getInventory().setItemInMainHand(null);
        // 순위판: 시즌 종료 보상 안내
        assertTrue(other.performCommand("순위 처치"));
        String rw = String.join("\n", other.getOpenInventory().getTopInventory().getItem(6).getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(rw.contains("칭호 - [👑] S1 킬의 제왕 1위") && rw.contains("트로피 - [✦] 킬의 제왕 트로피 · 2~3위") && rw.contains("캐시 - 1,000원") && rw.contains("닉네임 색상 - Rose Shadow"), rw);
        GuiSnapshot.save(other, "ranking_rewards.json");
        assertTrue(other.performCommand("순위 돈"));
        assertTrue(String.join("\n", other.getOpenInventory().getTopInventory().getItem(6).getItemMeta().lore().stream().map(Msg::plain).toList()).contains("닉네임 색상 - Solar Flare"), "돈 순위: Solar Flare");
        for (int r = 1; r <= 10; r++) for (String bad : new String[]{"🥇", "🥈", "🥉", "🏆"}) {
            assertFalse(Msg.plainOf(kr.wave.core.module.RankingModule.joinTag(kr.wave.core.module.RankingModule.Cat.MONEY, r, "S1")).contains(bad), "잘리는 이모지 없음");
            assertFalse(Msg.name(Items.rankTrophy("부의 제왕", "#FFFFFF:#000000", r, "x", "1", "S1")).contains(bad));
        }
        String tl = String.join("\n", trophy.getItemMeta().lore().stream().map(Msg::plain).toList());
        assertTrue(tl.contains("등급 : TOP 1"), tl);
        assertTrue(String.join("\n", Items.rankTrophy("부의 제왕", kr.wave.core.module.RankingModule.titleColors(kr.wave.core.module.RankingModule.Cat.MONEY, 7), 7, "x", "1원", "S").getItemMeta().lore().stream().map(Msg::plain).toList()).contains("등급 : Ranking"));
        PlayerData r1 = plugin.store().get(ps.get(0));   // 돈 12위지만 처치 1위
        assertTrue(r1.mailbox.stream().anyMatch(it -> Msg.name(it).contains("킬의 제왕 트로피 · 1위")));
        assertFalse(r1.mailbox.stream().anyMatch(it -> Msg.name(it).contains("부의 제왕 트로피")), "돈 12위는 돈 보상 없음");
        assertEquals(30_000 + 100, plugin.store().get(ps.get(2)).money, "10위(R3) 100");
        // 순위 칭호 (영구): 칭호 창에 나오고 적용 가능
        String season = rm.defaultSeason();
        assertEquals("S1", season);
        String tkey = kr.wave.core.module.RankingModule.titleKey(season, kr.wave.core.module.RankingModule.Cat.MONEY, 1);
        assertTrue(top.titles.contains(tkey), top.titles.toString());
        assertEquals("[👑] S1 부의 제왕 1위", Msg.plainOf(kr.wave.core.module.RankingModule.titleText(tkey)));
        assertEquals("[★] S1 킬의 제왕 4위", Msg.plainOf(kr.wave.core.module.RankingModule.titleText(kr.wave.core.module.RankingModule.titleKey("S1", kr.wave.core.module.RankingModule.Cat.KILLS, 4))));
        assertTrue(plugin.store().get(ps.get(5)).titles.stream().anyMatch(tk -> Msg.plainOf(String.valueOf(kr.wave.core.module.RankingModule.titleText(tk))).contains("S1 부의 제왕 7위")));
        PlayerMock champ = ps.get(11);
        top.titles.add("ace");
        top.titles.add(kr.wave.core.module.RankingModule.titleKey("S9", kr.wave.core.module.RankingModule.Cat.KILLS, 3));
        top.titles.add(kr.wave.core.module.RankingModule.titleKey("S10", kr.wave.core.module.RankingModule.Cat.MONEY, 5));
        champ.closeInventory();
        assertTrue(champ.performCommand("메뉴"));
        click(champ, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(champ, 10, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        var tinv = champ.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(tinv.getItem(10)).contains("Ace"), "일반 칭호 먼저");
        assertTrue(Msg.name(tinv.getItem(11)).contains("S10 부의 제왕 5위"), "최근 시즌(10) 먼저: " + Msg.name(tinv.getItem(11)));
        assertTrue(Msg.name(tinv.getItem(12)).contains("S9 킬의 제왕 3위"), Msg.name(tinv.getItem(12)));
        assertTrue(Msg.name(tinv.getItem(13)).contains("S1 부의 제왕 1위"), Msg.name(tinv.getItem(13)));
        GuiSnapshot.save(champ, "titles_rank.json");
        click(champ, 13, ClickType.LEFT);
        assertEquals(tkey, top.activeTitle, "순위 칭호 적용");
        champ.closeInventory();
        assertTrue(admin.performCommand("조회 R12"));
        assertTrue(allText(admin.getOpenInventory().getTopInventory()).contains("S1 부의 제왕 1위"), "조회에도 칭호 글자로 표시");
        admin.closeInventory();
        Gui g = new Gui(1, "&8트로피");
        g.set(2, Items.rankTrophy("부의 제왕", kr.wave.core.module.RankingModule.titleColors(kr.wave.core.module.RankingModule.Cat.MONEY, 1), 1, "R12", "120,000원", "S1"));
        g.set(4, Items.rankTrophy("킬의 제왕", kr.wave.core.module.RankingModule.titleColors(kr.wave.core.module.RankingModule.Cat.KILLS, 2), 2, "R5", "87킬", "S1"));
        g.set(6, Items.rankTrophy("부의 제왕", kr.wave.core.module.RankingModule.titleColors(kr.wave.core.module.RankingModule.Cat.MONEY, 7), 7, "R6", "60,000원", "S1"));
        g.open(admin);
        GuiSnapshot.save(admin, "trophies.json");
        // 보상 확인 없이 다시 확인하면 거부
        drain(admin);
        admin.performCommand("순위 보상 확인");
        assertTrue(drain(admin).contains("미리보기"));
    }

    private static net.kyori.adventure.text.event.ClickEvent clickOwner(net.kyori.adventure.text.Component c) {
        if (c.clickEvent() != null) return c.clickEvent();
        for (var ch : c.children()) {
            var f = clickOwner(ch);
            if (f != null) return f;
        }
        return null;
    }

    @Test
    void attendance() {
        plugin.getConfig().set("attendance.enabled", true);
        PlayerMock p = server.addPlayer("Daily");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        var am = plugin.module(kr.wave.core.module.AttendanceModule.class);
        long m0 = d.money;
        server.getScheduler().performTicks(60);
        assertEquals(1, d.attendStreak, "접속하면 자동 출석");
        assertEquals(m0 + 1000, d.money);
        java.time.LocalDate day = java.time.LocalDate.now();
        assertFalse(am.check(p, day), "하루 한 번");
        for (int i = 1; i <= 6; i++) assertTrue(am.check(p, day.plusDays(i)));
        assertEquals(7, d.attendStreak);
        assertEquals(m0 + 1000 + 2000 + 3000 + 4000 + 5000 + 6000 + 10000, d.money);
        assertTrue(d.titles.contains("7days"), "7일 연속 = 파수꾼");
        int stones = 0;
        for (ItemStack it : p.getInventory().getContents()) if (Items.isEnhanceStone(it)) stones += it.getAmount();
        assertEquals(1 + 1 + 1 + 2 + 2 + 2 + 5, stones, "출석 강화석 7일");
        // 하루 빠지면 1일차부터
        assertTrue(am.check(p, day.plusDays(9)));
        assertEquals(1, d.attendStreak);
        assertEquals(8, d.attendTotal);
        d.attendStreak = 3;
        d.attendDay = java.time.LocalDate.now().toString();
        assertTrue(p.performCommand("출석"));
        String all = allText(p.getOpenInventory().getTopInventory());
        assertTrue(all.contains("연속 출석 : 3일") && all.contains("7일차") && all.contains("파수꾼") && all.contains("내일 받을 수 있음"), all);
        GuiSnapshot.save(p, "attendance.json");
    }

    @Test
    void noticeScheduleAndBackup() throws Exception {
        PlayerMock admin = server.addPlayer("Op3");
        admin.setOp(true);
        server.getScheduler().performTicks(5);
        var ops = plugin.module(kr.wave.core.module.OpsModule.class);
        drain(admin);
        assertTrue(admin.performCommand("공지 오늘 저녁 9시 보스 레이드!"));
        assertTrue(drain(admin).contains("오늘 저녁 9시 보스 레이드!"));
        assertTrue(admin.performCommand("공지 예약 10m 예약된 공지"));
        assertTrue(admin.performCommand("공지 매일 21:00 매일 공지"));
        assertEquals(2, plugin.getConfig().getMapList("announcements.scheduled").size());
        drain(admin);
        assertTrue(admin.performCommand("공지 목록"));
        String list = drain(admin);
        assertTrue(list.contains("예약된 공지") && list.contains("매일 21:00"), list);
        // 시간이 된 것처럼: 한 번짜리는 사라지고 매일 공지는 다음 날로
        var l = new java.util.ArrayList<java.util.Map<?, ?>>(plugin.getConfig().getMapList("announcements.scheduled"));
        for (int i = 0; i < l.size(); i++) {
            var m = new java.util.LinkedHashMap<String, Object>();
            l.get(i).forEach((k, v) -> m.put(String.valueOf(k), v));
            m.put("at", 1L);
            l.set(i, m);
        }
        plugin.getConfig().set("announcements.scheduled", l);
        drain(admin);
        ops.secondTick();
        String got = drain(admin);
        assertTrue(got.contains("예약된 공지") && got.contains("매일 공지"), got);
        var left = plugin.getConfig().getMapList("announcements.scheduled");
        assertEquals(1, left.size());
        assertTrue(((Number) left.get(0).get("at")).longValue() > System.currentTimeMillis());
        assertTrue(admin.performCommand("공지 취소 1"));
        assertTrue(plugin.getConfig().getMapList("announcements.scheduled").isEmpty());
        // 백업
        plugin.store().get(admin).money = 777;
        ops.runBackup(admin, "daily-20000101");   // 아주 오래된 이름 -> 다음 백업 때 정리됨
        waitBackup(ops);
        java.io.File dir = new java.io.File(plugin.getDataFolder(), "backups");
        assertTrue(new java.io.File(dir, "daily-20000101.zip").isFile());
        String today = "daily-" + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"));
        ops.runBackup(admin, today);
        waitBackup(ops);
        assertFalse(new java.io.File(dir, "daily-20000101.zip").exists(), "keep-days 지난 백업 삭제");
        try (var z = new java.util.zip.ZipFile(new java.io.File(dir, today + ".zip"))) {
            assertNotNull(z.getEntry("playerdata/" + admin.getUniqueId() + ".yml"));
        }
        assertTrue(drain(admin).contains("완료"));
    }

    @Test
    void achievements() {
        PlayerMock p = server.addPlayer("Achiever");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        var ach = plugin.module(kr.wave.core.module.AchievementModule.class);
        drain(p);
        // 연속 처치 3 -> 전장의 사냥꾼은 아직, 멈추지 않는 칼날 I 달성
        for (int i = 0; i < 3; i++) kr.wave.core.module.AchievementModule.pvpKill(plugin, p);
        assertEquals(3, d.stat("pvp"));
        assertEquals(3, d.stat("streak"));
        assertTrue(d.achReached.contains("streak:0"));
        assertFalse(d.achReached.contains("pvp:0"));
        assertTrue(drain(p).contains("멈추지 않는 칼날 I"));
        // 죽으면 연속 처치는 0부터, 최고 기록은 유지
        assertEquals(3, ach.streakOf(p));
        p.setHealth(0);
        assertEquals(0, ach.streakOf(p));
        kr.wave.core.module.AchievementModule.pvpKill(plugin, p);
        assertEquals(3, d.stat("streak"));
        // 레벨처럼 다른 곳에서 바뀌는 기록: 확인할 때 한 번에 (여러 개면 한 줄 요약)
        d.level = 30;
        ach.check(p, false);
        assertTrue(d.achReached.containsAll(java.util.List.of("level:0", "level:1", "level:2")));
        assertTrue(drain(p).contains("업적 3개"));
        assertEquals(4, ach.claimable(d));
        // GUI: 클릭해서 받기
        long m0 = d.money;
        assertTrue(p.performCommand("업적"));
        assertEquals("업적", title(p));
        String all = allText(p.getOpenInventory().getTopInventory());
        assertTrue(all.contains("멈추지 않는 칼날") && all.contains("클릭하여 보상 받기") && all.contains("모두 받기") && all.contains("받을 보상 : 4개"), all);
        click(p, 12, ClickType.LEFT);   // 멈추지 않는 칼날
        assertEquals(m0 + 3_000, d.money);
        assertTrue(d.achClaimed.contains("streak:0"));
        server.getScheduler().performTicks(2);
        click(p, p.getOpenInventory().getTopInventory().getSize() - 3, ClickType.LEFT);   // 모두 받기
        assertEquals(m0 + 3_000 + 5_000 + 10_000 + 20_000, d.money);
        assertEquals(0, ach.claimable(d));
        server.getScheduler().performTicks(2);
        GuiSnapshot.save(p, "achievements.json");
        // 마지막 단계: 칭호 + 전체 공지, 칭호 창에 나옴
        d.stats.put("supply", 20L);
        drain(p);
        ach.check(p, false);
        assertTrue(drain(p).contains("보급병"));
        assertEquals(3, ach.claimable(d));
        assertEquals(3, ach.claim(p, kr.wave.core.module.AchievementModule.byId("supply")));
        assertTrue(d.titles.contains("ach|supply"));
        assertEquals(0, ach.claim(p, kr.wave.core.module.AchievementModule.byId("supply")), "두 번 받을 수 없음");
        assertNotNull(kr.wave.core.module.AchievementModule.titleText("ach|supply"));
        // 보상 배율
        plugin.getConfig().set("achievements.reward-multiplier", 0.5);
        d.stats.put("quiz", 1L);
        ach.check(p, false);
        long m1 = d.money;
        ach.claim(p, kr.wave.core.module.AchievementModule.byId("quiz"));
        assertEquals(m1 + 500, d.money);
        // 저장 후 다시 읽어도 유지
        org.bukkit.configuration.file.YamlConfiguration y = new org.bukkit.configuration.file.YamlConfiguration();
        assertDoesNotThrow(() -> y.loadFromString(d.toYaml()));
        PlayerData back = new PlayerData(p.getUniqueId());
        back.load(y);
        assertEquals(d.stats, back.stats);
        assertEquals(d.achClaimed, back.achClaimed);
        // 서버 메뉴에 업적 버튼
        p.closeInventory();
        assertTrue(p.performCommand("메뉴"));
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("업적"));
        plugin.module(kr.wave.core.module.HotTimeModule.class).start(45 * 60_000L, 2);
        assertTrue(p.performCommand("메뉴"));
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("진행 중"));
        GuiSnapshot.save(p, "menu_hot.json");
    }

    @Test
    void hotTime() {
        PlayerMock p = server.addPlayer("Hotter");
        PlayerMock op = server.addPlayer("HotOp");
        op.setOp(true);
        server.getScheduler().performTicks(5);
        var hot = plugin.module(kr.wave.core.module.HotTimeModule.class);
        plugin.getConfig().set("hot-time.enabled", true);
        plugin.getConfig().set("hot-time.schedule", java.util.List.of("20:00 60", "토,일 14:00 120", "이상한 줄"));
        java.time.LocalDateTime base = java.time.LocalDate.of(2026, 11, 25).atTime(19, 55);   // 수요일
        hot.clock = () -> base;
        assertEquals(2, hot.schedule().size(), "잘못된 줄은 건너뜀");
        assertEquals(base.withHour(20).withMinute(0), hot.next(base));
        assertEquals(100, kr.wave.core.module.HotTimeModule.boost(plugin, "level-exp", 100), "핫타임 전에는 그대로");
        // 5분 전 알림
        drain(p);
        hot.secondTick();
        assertTrue(drain(p).contains("5분 뒤 핫타임"));
        hot.secondTick();
        assertFalse(drain(p).contains("5분 뒤"), "알림은 한 번만");
        // 시작 시각
        hot.clock = () -> base.withHour(20).withMinute(10);
        hot.secondTick();
        assertTrue(hot.active());
        assertTrue(drain(p).contains("보상 x2"));
        assertEquals(200, kr.wave.core.module.HotTimeModule.boost(plugin, "level-exp", 100));
        assertEquals(200, kr.wave.core.module.HotTimeModule.boost(plugin, "sell", 100));
        plugin.getConfig().set("hot-time.boost.sell", false);
        assertEquals(100, kr.wave.core.module.HotTimeModule.boost(plugin, "sell", 100), "끈 항목은 그대로");
        // 레벨 경험치 2배 (다이아몬드 채굴 50)
        PlayerData d = plugin.store().get(p);
        long exp0 = d.exp;
        int lv0 = d.level;
        World w = server.getWorld("world");
        Block b = w.getBlockAt(0, 10, 0);
        b.setType(Material.DIAMOND_ORE);
        server.getPluginManager().callEvent(new BlockBreakEvent(b, p));
        assertTrue(d.level > lv0 || d.exp == exp0 + 100, "50 x 2 = 100");
        assertTrue(drain(p).contains("🔥x2"));
        assertEquals(1, d.stat("ore"), "업적 기록도 같이");
        // 메뉴에 표시
        assertTrue(p.performCommand("핫타임"));
        assertTrue(drain(p).contains("진행 중"));
        // 같은 일정은 다시 시작하지 않음: 관리자가 끝내면 그 시간대 동안 그대로 꺼짐
        assertTrue(op.performCommand("핫타임 종료"));
        assertFalse(hot.active());
        hot.secondTick();
        assertFalse(hot.active());
        // 관리자 수동 시작 (배율 지정)
        assertTrue(op.performCommand("핫타임 시작 30 1.5"));
        assertTrue(hot.active());
        assertEquals(150, kr.wave.core.module.HotTimeModule.boost(plugin, "quiz", 100));
        assertFalse(p.performCommand("핫타임 시작 30") && !hot.active());
        // 다음 일정: 주말 14시 (토요일)
        java.time.LocalDateTime fri = java.time.LocalDate.of(2026, 11, 27).atTime(21, 30);
        plugin.getConfig().set("hot-time.schedule", java.util.List.of("주말 14:00 60"));
        assertEquals(java.time.LocalDate.of(2026, 11, 28).atTime(14, 0), hot.next(fri));
    }

    /** 부제목을 기록하는 플레이어 (MockBukkit 은 Adventure 타이틀을 기록하지 않음) */
    private PlayerMock titled(String name, java.util.List<String> subs) {
        PlayerMock p = new PlayerMock(server, name) {
            @Override
            public void showTitle(net.kyori.adventure.title.Title t) {
                subs.add(Msg.plain(t.subtitle()));
            }
        };
        server.addPlayer(p);
        return p;
    }

    @Test
    void spawnAndProtectTeleport() throws Exception {
        World spawnW = server.getWorld("spawn-world"), wild = server.getWorld("world");
        PlayerMock admin = server.addPlayer("WarpOp");
        admin.setOp(true);
        java.util.List<String> subs = new java.util.ArrayList<>();
        PlayerMock p = titled("Walker", subs);
        server.getScheduler().performTicks(100);
        // 스폰 위치 지정
        admin.teleport(new org.bukkit.Location(spawnW, 10.5, 70, -3.5, 180, 0));
        assertTrue(admin.performCommand("wave setwarp spawn"));
        admin.teleport(new org.bukkit.Location(wild, -50.5, 80, 20.5));
        assertTrue(admin.performCommand("wave setwarp protect"));
        // /spawn: 3초 뒤 지정한 위치로
        p.teleport(new org.bukkit.Location(wild, 100, 64, 100));
        drain(p);
        subs.clear();
        assertTrue(p.performCommand("spawn"));
        server.getScheduler().performTicks(61);
        assertEquals(spawnW, p.getWorld());
        assertEquals(10.5, p.getLocation().getX(), 0.01);
        assertEquals(java.util.List.of("●●●  3초 뒤 이동", "●●●  2초 뒤 이동", "●●●  1초 뒤 이동", "도착했습니다."), subs);
        assertFalse(drain(p).contains("[🌍]"), "채팅은 쓰지 않음");
        // 움직이면 취소
        assertTrue(p.performCommand("보호구역"));
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerMoveEvent(p, p.getLocation(), p.getLocation().add(2, 0, 0)));
        assertEquals("움직여서 이동이 취소되었습니다", subs.getLast());
        server.getScheduler().performTicks(80);
        assertEquals(spawnW, p.getWorld(), "취소되면 이동하지 않음");
        // /보호구역
        assertTrue(p.performCommand("보호구역"));
        server.getScheduler().performTicks(61);
        assertEquals(wild, p.getWorld());
        assertEquals(-50.5, p.getLocation().getX(), 0.01);
        // 고개를 돌리거나 같은 블록 안에서 살짝 움직여도 취소되지 않음
        assertTrue(p.performCommand("spawn"));
        org.bukkit.Location from = p.getLocation(), to = from.clone().add(0.2, 0, 0.2);
        to.setYaw(90);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerMoveEvent(p, from, to));
        server.getScheduler().performTicks(61);
        assertEquals(spawnW, p.getWorld(), "살짝 움직여도 이동");
        // 저장 후 다시 읽어도 (월드 이름으로) 그대로
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        y.loadFromString(plugin.store().global().toYaml());
        assertEquals("spawn-world", y.getString("warps.spawn.world"));
        GlobalData g2 = new GlobalData();
        g2.load(y);
        assertEquals(spawnW, g2.warp("spawn").getWorld());
        assertEquals(-3.5, g2.warp("spawn").getZ(), 0.01);
        assertEquals(180f, g2.warp("spawn").getYaw(), 0.01);
        // 지정한 위치가 없으면 월드 스폰 · 처음 접속 · 리스폰도 같은 스폰 위치
        PlayerMock fresh = server.addPlayer("FreshWalker");
        server.getScheduler().performTicks(5);
        assertEquals(spawnW, fresh.getWorld());
        assertEquals(10.5, fresh.getLocation().getX(), 0.01, "처음 접속하면 지정한 스폰 위치로");
    }

    private static void putSign(World w, int x, int y, int z, org.bukkit.Material type, String... lines) {
        w.getBlockAt(x, y, z).setType(type);
        var s = (org.bukkit.block.Sign) w.getBlockAt(x, y, z).getState();
        for (int i = 0; i < lines.length; i++) s.getSide(org.bukkit.block.sign.Side.FRONT).line(i, net.kyori.adventure.text.Component.text(lines[i]));
        s.update(true);
    }

    @Test
    void spawnIslandPortalsSignsAndBoard() {
        World w = server.getWorld("spawn-world"), wild = server.getWorld("world");
        plugin.store().global().setWarp("spawn", new org.bukkit.Location(w, 0.5, 70, 0.5, 180, 0));
        plugin.store().global().setWarp("protect", new org.bukkit.Location(wild, 40.5, 80, 0.5));
        java.util.List<String> ran = new java.util.ArrayList<>();
        PlayerMock p = new PlayerMock(server, "Islander") {
            @Override
            public boolean performCommand(String c) {
                ran.add(c);
                return super.performCommand(c);
            }
        };
        server.addPlayer(p);
        plugin.store().get(p).money = 987_654;
        p.teleport(new org.bukkit.Location(w, 0.5, 70, 0.5));
        for (int x = -2; x <= 2; x++) for (int z = -6; z <= 3; z++) w.loadChunk(x, z);
        // 표지판이 없는 (다른) 스폰 맵: 아무것도 만들지 않음
        var island = plugin.module(kr.wave.core.module.SpawnIslandModule.class);
        island.secondTick();
        assertEquals(0, w.getEntitiesByClass(org.bukkit.entity.TextDisplay.class).size());
        // 스폰 지점에서 한 칸 어긋나게 붙인 경우도 찾음: 섬 기준점 (1, 70, 0)
        putSign(w, 1, 73, 29, org.bukkit.Material.SPRUCE_WALL_SIGN, "랭킹", "/순위", "시즌 TOP 10 보상");
        putSign(w, 16, 70, -45, org.bukkit.Material.SPRUCE_SIGN, "보호구역", "/보호구역", "안전 지대");
        plugin.module(kr.wave.core.module.RankingModule.class).refreshOnline();
        island.secondTick();
        var texts = w.getEntitiesByClass(org.bukkit.entity.TextDisplay.class);
        assertEquals(6, texts.size(), "글자판 3 + 이름 3");
        assertEquals(3, w.getEntitiesByClass(org.bukkit.entity.ArmorStand.class).size());
        String all = texts.stream().map(t -> Msg.plain(t.text())).collect(java.util.stream.Collectors.joining("\n"));
        assertTrue(all.contains("1. Islander 987,654원"), all);
        assertTrue(texts.stream().noneMatch(org.bukkit.entity.Entity::isPersistent), "저장하지 않음");
        // 지워지면 다시 만들고 겹치지 않음
        texts.iterator().next().remove();
        island.secondTick();
        assertEquals(6, w.getEntitiesByClass(org.bukkit.entity.TextDisplay.class).size());
        // 포탈: 지나가기만 하면 그대로, 멈춰 서면 실행 (같은 칸에서 한 번만)
        ran.clear();
        p.teleport(new org.bukkit.Location(w, 16.5, 70, -46.5));
        server.getScheduler().performTicks(10);
        p.teleport(new org.bukkit.Location(w, 16.5, 70, -40.5));
        server.getScheduler().performTicks(20);
        assertEquals(java.util.List.of(), ran, "지나감");
        p.teleport(new org.bukkit.Location(w, 16.5, 70, -46.5));
        server.getScheduler().performTicks(100);
        assertEquals(java.util.List.of("보호구역"), ran);
        assertEquals(wild, p.getWorld(), "포탈로 이동");
        // 표지판 우클릭: 정해진 명령어만, 스폰 월드에서만
        p.teleport(new org.bukkit.Location(w, 0.5, 70, 0.5));
        ran.clear();
        putSign(w, 3, 70, 3, org.bukkit.Material.SPRUCE_WALL_SIGN, "업적 · 출석", "/업적", "/출석");
        putSign(w, 4, 70, 3, org.bukkit.Material.SPRUCE_WALL_SIGN, "공짜", "/송금 나쁜놈 10000");
        putSign(wild, 3, 70, 3, org.bukkit.Material.SPRUCE_WALL_SIGN, "상점", "/상점");
        java.util.function.Consumer<org.bukkit.block.Block> click = b -> {
            server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK,
                    null, b, org.bukkit.block.BlockFace.NORTH, org.bukkit.inventory.EquipmentSlot.HAND));
            server.getScheduler().performTicks(2);
        };
        click.accept(w.getBlockAt(4, 70, 3));
        assertEquals(java.util.List.of(), ran, "목록에 없는 명령어는 실행 안 함");
        click.accept(w.getBlockAt(3, 70, 3));
        p.setSneaking(true);
        click.accept(w.getBlockAt(3, 70, 3));
        assertEquals(java.util.List.of("업적", "출석"), ran);
        p.teleport(new org.bukkit.Location(wild, 0.5, 70, 0.5));
        click.accept(wild.getBlockAt(3, 70, 3));
        assertEquals(2, ran.size(), "다른 월드의 표지판은 실행 안 함");
        // 맵 표지판의 명령어가 모두 실제로 있는지 (/일일상점 은 DailyShop, /pass 는 PremiumPass 플러그인)
        for (String c : java.util.List.of("랜덤스폰", "천공의제단", "보호구역", "상점", "yurocash", "장터", "상자", "순위", "메뉴", "튜토리얼", "핫타임", "업적", "출석"))
            assertNotNull(server.getCommandMap().getCommand(c), c);
        island.disable();
        assertEquals(0, w.getEntitiesByClass(org.bukkit.entity.TextDisplay.class).size());
    }

    @Test
    void randomSpawnFindsSafeSpot() {
        World wild = server.getWorld("world");
        plugin.getConfig().set("random-spawn.min-radius", 50);
        plugin.getConfig().set("random-spawn.max-radius", 400);
        java.util.List<String> subs = new java.util.ArrayList<>();
        PlayerMock p = titled("Rtp", subs);
        server.getScheduler().performTicks(100);
        p.teleport(server.getWorld("spawn-world").getSpawnLocation());
        drain(p);
        assertTrue(p.performCommand("랜덤스폰"));
        for (int i = 0; i < 100 && p.getWorld() != wild; i++) server.getScheduler().performTicks(1);
        String msg = drain(p);
        assertEquals(wild, p.getWorld(), msg);
        double d = Math.hypot(p.getLocation().getX(), p.getLocation().getZ());
        assertTrue(d >= 49 && d <= 401, "범위 안: " + d);
        assertTrue(p.getLocation().clone().add(0, -1, 0).getBlock().getType().isSolid(), "발밑이 단단한 블록");
        String sub = subs.getLast();
        assertTrue(sub.startsWith("도착했습니다. " + p.getLocation().getBlockX() + ", "), sub);
        // 야생에서는 쓸 수 없음 · 쿨타임
        assertTrue(p.performCommand("랜덤스폰"));
        assertTrue(drain(p).contains("스폰에서만"));
        p.teleport(server.getWorld("spawn-world").getSpawnLocation());
        assertTrue(p.performCommand("랜덤스폰"));
        assertTrue(drain(p).contains("초 후에 다시"));
    }

    @Test
    void worldNamesFallBackToDefaults() {
        // config 에 worlds: 가 두 번 들어가 앞의 값이 지워진 경우 (worlds 아래에 다른 키만 남음)
        plugin.getConfig().set("worlds", null);
        plugin.getConfig().set("worlds.tutorial", "tutorial");
        PlayerMock p = server.addPlayer("WorldFallback");
        server.getScheduler().performTicks(5);
        p.teleport(new org.bukkit.Location(server.getWorld("world"), 5, 64, 5));
        assertTrue(p.performCommand("spawn"));
        server.getScheduler().performTicks(61);
        assertEquals(server.getWorld("spawn-world"), p.getWorld(), "기본값 spawn-world 로 이동");
    }

    @Test
    void frostAndCrescentAnnounced() {
        PlayerMock p = server.addPlayer("Lucky");
        PlayerMock other = server.addPlayer("Watcher");
        server.getScheduler().performTicks(5);
        var col = plugin.module(kr.wave.core.module.CollectionModule.class);
        drain(other);
        // 비교용: 보스 전리품 클레이모어 공지
        plugin.module(kr.wave.core.module.BossModule.class).claymoreFanfare(p, Items.claymoreSd(), "&eLucky &f님이 주사위 &e87 &f(으)로");
        drain(p);
        dumpChat(other, "chat_claymore_boss.jsonl");
        drain(p);
        p.getInventory().addItem(Items.frostGrave());
        col.secondTick();
        dumpChat(p, "chat_frost_self.jsonl");
        String got = dumpChat(other, "chat_frost.jsonl");
        assertTrue(got.contains("Lucky") && got.contains("프로스트 그레이브") && got.contains("획득했습니다"), got);
        col.secondTick();
        assertFalse(drain(other).contains("프로스트 그레이브"), "한 번만");
        p.getInventory().addItem(Items.newCharacteristic());
        col.secondTick();
        dumpChat(p, "chat_crescent_self.jsonl");
        got = dumpChat(other, "chat_crescent.jsonl");
        assertTrue(got.contains("초승달의 서약") && got.contains("을 획득했습니다"), got);
        // 예전 데이터(공지 칸 4개)로 이미 가지고 있던 사람은 공지하지 않음
        PlayerMock old = server.addPlayer("OldOwner");
        server.getScheduler().performTicks(2);
        PlayerData od = plugin.store().get(old);
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        y.set("collection-announced", java.util.List.of(true, false, false, false));
        od.load(y);
        assertTrue(od.seedNewAnnounce);
        old.getInventory().addItem(Items.frostGrave());
        drain(other);
        col.secondTick();
        assertFalse(drain(other).contains("OldOwner"), "이미 가지고 있던 것은 공지 없음");
        assertTrue(od.collectionAnnounced[4]);
        // 새로 얻은 초승달의 서약은 공지
        old.getInventory().addItem(Items.newCharacteristic());
        col.secondTick();
        assertTrue(drain(other).contains("OldOwner"));
    }

    @Test
    void removedReaperItemsArePurged() {
        java.util.function.Supplier<ItemStack> soul = () -> It.of(Material.DIAMOND_SWORD).unbreakable().name("&8&l[&7&l✦&8&l] &7&l[Lv.&kjs&7&l] &5&l사신의 영혼").build();
        java.util.function.Supplier<ItemStack> heart = () -> It.of(Material.NETHERITE_BOOTS).unbreakable().name("&8&l[&7&l✦&8&l] &7&l[Lv.&kjs&7&l] &c&l사신의 심장").build();
        PlayerMock p = server.addPlayer("ReaperOwner");
        server.getScheduler().performTicks(30);
        PlayerData d = plugin.store().get(p);
        p.getInventory().addItem(soul.get(), new ItemStack(Material.DIAMOND, 3));
        p.getEnderChest().addItem(heart.get());
        d.backpack[0] = soul.get();
        d.mailbox.add(heart.get());
        // 셜커 상자 안
        ItemStack box = new ItemStack(Material.SHULKER_BOX);
        var bsm = (org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta();
        var sb = (org.bukkit.block.ShulkerBox) bsm.getBlockState();
        sb.getInventory().addItem(soul.get(), new ItemStack(Material.EMERALD, 5));
        bsm.setBlockState(sb);
        box.setItemMeta(bsm);
        p.getInventory().addItem(box);
        drain(p);
        plugin.module(kr.wave.core.module.ItemCleanupModule.class).purgePlayer(p);
        String all = allText(p.getInventory()) + allText(p.getEnderChest());
        assertFalse(all.contains("사신의"), all);
        assertTrue(p.getInventory().contains(Material.DIAMOND, 3), "다른 아이템은 그대로");
        assertNull(d.backpack[0]);
        assertTrue(d.mailbox.isEmpty());
        ItemStack boxNow = null;
        for (ItemStack it : p.getInventory().getContents()) if (it != null && it.getType() == Material.SHULKER_BOX) boxNow = it;
        var inside = ((org.bukkit.block.ShulkerBox) ((org.bukkit.inventory.meta.BlockStateMeta) boxNow.getItemMeta()).getBlockState()).getInventory();
        assertFalse(allText(inside).contains("사신의"));
        assertTrue(inside.contains(Material.EMERALD, 5), "셜커 안 다른 아이템은 그대로");
        String msg = dumpChat(p, "chat_cleanup.jsonl");
        assertTrue(msg.contains("서버에서 없어진 아이템") && msg.contains("사신의 영혼 x3") && msg.contains("사신의 심장 x2"), msg);
        // 팀 창고 · 장터
        var g = plugin.store().global();
        GlobalData.Team t = new GlobalData.Team();
        t.id = "reaperteam";
        t.storage[3] = heart.get();
        g.teams.put(t.id, t);
        GlobalData.Listing l = new GlobalData.Listing();
        l.id = 999;
        l.item = soul.get();
        g.market.add(l);
        plugin.module(kr.wave.core.module.ItemCleanupModule.class).purgeGlobal();
        assertNull(t.storage[3]);
        assertFalse(g.market.contains(l));
        // 컬렉션 공지도 없음
        PlayerMock other = server.addPlayer("ReaperWatcher");
        server.getScheduler().performTicks(2);
        drain(other);
        PlayerMock q = server.addPlayer("ReaperNew");
        server.getScheduler().performTicks(2);
        q.getInventory().addItem(soul.get());
        plugin.module(kr.wave.core.module.CollectionModule.class).secondTick();
        assertFalse(drain(other).contains("사신의"), "획득 공지 없음");
    }

    /** 이 IP 로 접속한 플레이어 */
    private PlayerMock joinFrom(String name, String ip) {
        PlayerMock pm = new PlayerMock(server, name);
        pm.setAddress(new java.net.InetSocketAddress(ip, 25565));
        server.addPlayer(pm);
        return pm;
    }

    static final class WeaponModuleAccess {
        static double max(PlayerMock p) { return kr.wave.core.module.WeaponModule.maxHealth(p); }
    }

    /** 접속 전 이벤트는 실제 서버처럼 별도 스레드에서 */
    private void preLogin(org.bukkit.event.player.AsyncPlayerPreLoginEvent ev) {
        Thread t = new Thread(() -> server.getPluginManager().callEvent(ev));
        t.start();
        try {
            t.join();
        } catch (InterruptedException ex) {
            throw new RuntimeException(ex);
        }
    }

    @Test
    void reloadPlayerDropsStaleCache() throws Exception {
        PlayerMock admin = server.addPlayer("RelAdm");
        admin.setOp(true);
        java.util.UUID id = java.util.UUID.randomUUID();
        var d = plugin.store().get(id);
        d.money = 111;
        plugin.store().saveAuto(d);
        plugin.store().flush(5);
        server.getScheduler().performTicks(2);
        assertEquals(111, plugin.store().get(id).money);
        // 관리 도구가 백업에서 파일을 되돌렸다고 치고
        java.nio.file.Path f = new java.io.File(plugin.store().folder(), id + ".yml").toPath();
        java.nio.file.Files.writeString(f, java.nio.file.Files.readString(f).replace("money: 111", "money: 999"));
        assertEquals(111, plugin.store().get(id).money, "캐시는 낡은 값을 들고 있음");
        assertTrue(admin.performCommand("wave reloadplayer " + id));
        assertEquals(999, plugin.store().get(id).money, "다시 읽음");
        // 접속 중이면 거부, 잘못된 값은 사용법
        var mine = plugin.store().get(admin);
        assertTrue(admin.performCommand("wave reloadplayer " + admin.getUniqueId()));
        assertSame(mine, plugin.store().get(admin), "접속 중인 플레이어는 캐시를 그대로 둠");
        assertTrue(admin.performCommand("wave reloadplayer abc"));
    }

    @Test
    void auctionBidRefundSettleAndPersist() {
        PlayerMock seller = server.addPlayer("AucSeller");
        PlayerMock a = server.addPlayer("AucA");
        PlayerMock b = server.addPlayer("AucB");
        server.getScheduler().performTicks(5);
        var sd = plugin.store().get(seller);
        var da = plugin.store().get(a);
        var db = plugin.store().get(b);
        sd.money = 0;
        da.money = 10_000;
        db.money = 10_000;
        var g = plugin.store().global();
        g.auctions.clear();
        // 등록: 잘못된 값 거부, 손에 든 아이템이 올라감
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        seller.performCommand("경매 등록 0");
        seller.performCommand("경매 등록 1000 999");
        assertTrue(g.auctions.isEmpty());
        seller.performCommand("경매 등록 1000 1");
        assertEquals(1, g.auctions.size());
        assertTrue(It.isAir(seller.getInventory().getItemInMainHand()), "아이템이 경매로 넘어감");
        var au = g.auctions.get(0);
        // 내 경매 · 너무 낮은 입찰 · 돈 부족은 거부
        seller.performCommand("경매 입찰 " + au.id + " 5000");
        a.performCommand("경매 입찰 " + au.id + " 999");
        a.performCommand("경매 입찰 " + au.id + " 99999");
        assertEquals(0, au.bid);
        assertEquals(10_000, da.money);
        // 입찰 -> 입찰금을 받아 둠, 더 높게 부르면 바로 돌려줌
        a.performCommand("경매 입찰 " + au.id + " 1000");
        assertEquals(1000, au.bid);
        assertEquals(9_000, da.money);
        assertEquals(1050, plugin.module(kr.wave.core.module.AuctionModule.class).minNext(au), "최소 5% 위");
        b.performCommand("경매 입찰 " + au.id + " 1049");
        assertEquals(1000, au.bid);
        b.performCommand("경매 입찰 " + au.id + " 2000");
        assertEquals(10_000, da.money, "밀린 사람은 입찰금을 돌려받음");
        assertEquals(8_000, db.money);
        assertEquals(b.getUniqueId(), au.bidder);
        // 입찰이 있으면 취소 불가
        seller.performCommand("경매");
        click(seller, 9, ClickType.RIGHT);
        assertEquals(1, g.auctions.size());
        // 마감 직전 입찰은 연장
        au.endsAt = System.currentTimeMillis() + 10_000;
        a.performCommand("경매 입찰 " + au.id + " 2100");
        assertTrue(au.endsAt - System.currentTimeMillis() > 50_000, "마감 직전 입찰은 60초 연장");
        assertEquals(8_000 + 2_000, db.money);
        // 마감: 판매자는 수수료 5% 를 뗀 금액, 낙찰자는 아이템
        au.endsAt = System.currentTimeMillis() - 1;
        assertEquals(1, plugin.module(kr.wave.core.module.AuctionModule.class).settle());
        assertTrue(g.auctions.isEmpty());
        assertEquals(2100 - 105, sd.money);
        assertTrue(a.getInventory().contains(Material.DIAMOND, 3));
        assertEquals(10_000 - 2100, da.money);
        // 입찰 없이 끝나면 판매자 우편함
        seller.getInventory().setItemInMainHand(new ItemStack(Material.EMERALD, 2));
        seller.performCommand("경매 등록 500 1");
        int mail = sd.mailbox.size();
        g.auctions.get(0).endsAt = 1;
        plugin.module(kr.wave.core.module.AuctionModule.class).settle();
        assertEquals(mail + 1, sd.mailbox.size());
        // 취소: 입찰 없을 때는 아이템을 돌려받음
        seller.getInventory().setItemInMainHand(new ItemStack(Material.GOLD_INGOT, 4));
        seller.performCommand("경매 등록 500");
        seller.performCommand("경매");
        click(seller, 9, ClickType.RIGHT);
        assertTrue(g.auctions.isEmpty());
        assertTrue(seller.getInventory().contains(Material.GOLD_INGOT, 4));
        // 판매자가 오프라인이어도 정산, 저장했다 다시 읽어도 그대로
        java.util.UUID off = java.util.UUID.randomUUID();
        var oa = new kr.wave.core.data.GlobalData.Auction();
        oa.id = g.nextAuctionId++;
        oa.seller = off;
        oa.sellerName = "Gone";
        oa.item = new ItemStack(Material.NETHERITE_INGOT);
        oa.start = 100;
        oa.bid = 5000;
        oa.bidder = b.getUniqueId();
        oa.bidderName = "AucB";
        oa.endsAt = System.currentTimeMillis() + 60_000;
        g.auctions.add(oa);
        var copy = new kr.wave.core.data.GlobalData();
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        try {
            y.loadFromString(g.toYaml());
        } catch (org.bukkit.configuration.InvalidConfigurationException e) {
            fail(e);
        }
        copy.load(y);
        assertEquals(1, copy.auctions.size());
        assertEquals(5000, copy.auctions.get(0).bid);
        assertEquals("AucB", copy.auctions.get(0).bidderName);
        assertEquals(Material.NETHERITE_INGOT, copy.auctions.get(0).item.getType());
        oa.endsAt = 1;
        plugin.module(kr.wave.core.module.AuctionModule.class).settle();
        assertEquals(4750, plugin.store().get(off).money, "오프라인 판매자도 수수료 뗀 금액을 받음");
        assertTrue(b.getInventory().contains(Material.NETHERITE_INGOT));
    }

    /** 경매 화면 · 메시지 미리보기용 (-Dsnapshot.dir 이 있을 때만 파일을 남김) */
    @Test
    void auctionPreview() {
        PlayerMock seller = server.addPlayer("Rich_01");
        PlayerMock a = server.addPlayer("Hunter");
        PlayerMock b = server.addPlayer("Lucky");
        PlayerMock viewer = server.addPlayer("Neo");
        server.getScheduler().performTicks(5);
        plugin.store().get(a).money = 5_000_000;
        plugin.store().get(b).money = 5_000_000;
        plugin.store().get(viewer).money = 800_000;
        var g = plugin.store().global();
        g.auctions.clear();
        seller.getInventory().setItemInMainHand(It.of(Material.NETHERITE_SWORD).name("<gradient:#FF6B6B:#B71C1C><b><italic:false>[Chaos] 혼돈의 검</gradient></b>")
                .ench(org.bukkit.enchantments.Enchantment.SHARPNESS, 5).ench(org.bukkit.enchantments.Enchantment.UNBREAKING, 3).build());
        seller.performCommand("경매 등록 250000 24");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 32));
        seller.performCommand("경매 등록 40000 6");
        seller.getInventory().setItemInMainHand(It.of(Material.ELYTRA).name("&f겉날개").build());
        seller.performCommand("경매 등록 90000 12");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.GOLDEN_APPLE, 8));
        seller.performCommand("경매 등록 12000 2");
        var sword = g.auctions.get(0);
        var dia = g.auctions.get(1);
        a.performCommand("경매 입찰 " + sword.id + " 250000");
        b.performCommand("경매 입찰 " + sword.id + " 300000");     // Hunter 가 밀림
        a.performCommand("경매 입찰 " + dia.id + " 40000");
        sword.endsAt = System.currentTimeMillis() + 3 * 3_600_000L + 25 * 60_000L;
        dia.endsAt = System.currentTimeMillis() + 5 * 3_600_000L + 40 * 60_000L;
        g.auctions.get(2).endsAt = System.currentTimeMillis() + 11 * 3_600_000L + 20 * 60_000L;
        g.auctions.get(3).endsAt = System.currentTimeMillis() + 90 * 60_000L;
        dumpChat(a, "auction_hunter_1.jsonl");
        // 화면: 구경하는 사람(Neo) 에게 보이는 목록
        viewer.performCommand("경매");
        GuiSnapshot.save(viewer, "auction.json");
        // 서버 메뉴의 경매 버튼
        viewer.performCommand("메뉴");
        GuiSnapshot.save(viewer, "menu_auction.json");
        dumpChat(viewer, "auction_viewer.jsonl");
        // 마감: 칼은 Lucky 가 300000 에 낙찰 → 판매자 수수료 5%
        sword.endsAt = 1;
        plugin.module(kr.wave.core.module.AuctionModule.class).settle();
        dumpChat(b, "auction_lucky.jsonl");
        dumpChat(seller, "auction_seller.jsonl");
        PlayerMock admin = server.addPlayer("Admin");
        admin.setOp(true);
        admin.performCommand("wave reloadplayer " + java.util.UUID.randomUUID());
        dumpChat(admin, "reloadplayer.jsonl");
        dumpChat(a, "auction_hunter_2.jsonl");
    }

    /** 레벨업 · 랭크 승급 · 첫 접속 환영: 같은 틀(선 · ✦ 제목 ✦ · 문장 · 선) */
    @Test
    void unifiedLevelRankAndFirstJoinAnnouncements() throws Exception {
        PlayerMock watcher = server.addPlayer("Watcher");
        watcher.setOp(true);
        server.getScheduler().performTicks(5);
        dumpChat(watcher, "unify_drop.jsonl");
        PlayerMock fresh = server.addPlayer("NewbieKim");
        server.getScheduler().performTicks(5);
        String join = dumpChat(watcher, "unify_join.jsonl");
        assertTrue(join.contains("✦ NEW ADVENTURER ✦") && join.contains("NewbieKim") && join.contains("[👋 환영하기]"), join);
        assertFalse(dumpChat(fresh, "unify_join_self.jsonl").contains("[👋 환영하기]"), "본인에게는 환영하기 버튼이 없음");
        // 랭크 승급
        assertTrue(watcher.performCommand("랭크업 NewbieKim peerless"));
        String rank = dumpChat(watcher, "unify_rank.jsonl");
        assertTrue(rank.contains("✦ RANK UP ✦") && rank.contains("NewbieKim") && rank.contains("Peerless"), rank);
        // 레벨업
        dumpChat(fresh, "unify_x.jsonl");
        var d = plugin.store().get(fresh);
        d.level = 6;
        d.exp = kr.wave.core.module.LevelModule.needed(6);
        var m = kr.wave.core.module.LevelModule.class.getDeclaredMethod("checkLevelUp", org.bukkit.entity.Player.class, PlayerData.class);
        m.setAccessible(true);
        m.invoke(plugin.module(kr.wave.core.module.LevelModule.class), fresh, d);
        String lv = dumpChat(fresh, "unify_level.jsonl");
        assertTrue(lv.contains("✦ LEVEL UP ✦") && lv.contains("우편함으로 레벨업 보상"), lv);
        assertFalse(lv.contains("[Level UP]"), "예전 형식은 없음");
    }

    @Test
    void ultimateRankPromotionRewardsAndMenus() {
        PlayerMock p = server.addPlayer("UltiPlayer");
        PlayerMock watcher = server.addPlayer("UltiWatcher");
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        d.exMoneyTotal = kr.wave.core.util.RankPerks.cash("ultimate") - 1;
        server.getScheduler().performTicks(25);
        assertFalse(d.ranks.contains("ultimate"), "400,000 미만은 아님");
        assertTrue(d.ranks.contains("peerless"), "그 아래 랭크는 받음");
        dumpChat(watcher, "ult_drop.jsonl");
        d.exMoneyTotal = kr.wave.core.util.RankPerks.cash("ultimate");
        server.getScheduler().performTicks(25);
        assertTrue(d.ranks.contains("ultimate") && d.ranks.contains("peerless"), "Peerless 도 가지고 있어 오버 로드도 열림");
        assertTrue(d.titles.contains("ultimate"));
        assertTrue(plugin.module(kr.wave.core.module.OverlordModule.class).unlocked(d));
        server.getScheduler().performTicks(25);
        java.util.function.Predicate<org.bukkit.inventory.ItemStack> weekly = it -> Msg.name(it).contains("캐시 수표") && it.getItemMeta().lore().stream().map(Msg::plain).anyMatch(l -> l.contains("주간 우편"));
        long checks = d.mailbox.stream().filter(weekly).count();
        assertEquals(1, checks, "이번 주 우편 1통");
        assertEquals(5, d.mailbox.stream().filter(it -> Msg.name(it).contains("캐시 수표") && it.getItemMeta().lore().stream().map(Msg::plain).anyMatch(l -> l.contains("랭크 달성 보상"))).count(), "랭크마다 달성 보상 수표");
        assertEquals(3, plugin.module(kr.wave.core.module.CrateModule.class).virtualKeys(p, plugin.module(kr.wave.core.module.CrateModule.class).crate("chronos")), "Ultimate 크로노스 키 3");
        assertFalse(d.mailbox.stream().anyMatch(it -> Msg.name(it).contains("룰렛 키") || Msg.name(it).contains("Gradient Gold")), "룰렛 키 · Gradient Gold 닉네임 색상권은 없음");
        server.getScheduler().performTicks(25);
        assertEquals(1, d.mailbox.stream().filter(weekly).count(), "같은 주에는 한 번만");
        d.rankMailWeek = "2000-01-03";
        server.getScheduler().performTicks(25);
        assertEquals(2, d.mailbox.stream().filter(weekly).count(), "다음 주에 또 한 통");
        String chat = dumpChat(watcher, "ult_rank.jsonl");
        assertTrue(chat.contains("✦ RANK UP ✦") && chat.contains("Ultimate") && chat.contains("UltiPlayer"), chat);
        assertEquals("<gradient:#FFE259:#FFA751>[👑] Ultimate</gradient>", kr.wave.core.module.ProfileModule.rankLabel(d));
        // 두 번째 승급은 없음
        server.getScheduler().performTicks(25);
        assertFalse(dumpChat(watcher, "ult_again.jsonl").contains("RANK UP"));
        // 킬 특수 효과 메뉴에 Ultimate 가 나오고 켜짐
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 14, ClickType.LEFT);   // 킬 특수 효과
        server.getScheduler().performTicks(2);
        assertEquals("킬 특수 효과 설정", title(p));
        var inv = p.getOpenInventory().getTopInventory();
        int slot = -1;
        for (int i = 0; i < inv.getSize(); i++) if (inv.getItem(i) != null && Msg.name(inv.getItem(i)).contains("Ultimate")) slot = i;
        assertTrue(slot >= 0, allText(inv));
        click(p, slot, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals(4, d.killEffect);
        // 랭크 화면: 5개 랭크 + 오버 로드(22)
        p.closeInventory();
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 16, ClickType.LEFT);   // 랭크 확인
        server.getScheduler().performTicks(2);
        var ri = p.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(ri.getItem(15)).contains("Ultimate") && Msg.name(ri.getItem(14)).contains("Peerless") && Msg.name(ri.getItem(22)).contains("OVER LORD"));
        assertTrue(allText(ri).contains("달성했습니다"));
        assertTrue(allText(ri).contains("✦ 달성 보상") && allText(ri).contains("Chronos's Judgment 키 x 3") && allText(ri).contains("★ 랭크 혜택"), allText(ri));
        GuiSnapshot.save(p, "ult_ranks.json");
        // 칭호 목록
        p.closeInventory();
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 10, ClickType.LEFT);   // 칭호 설정
        server.getScheduler().performTicks(2);
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("Ultimate"));
        // 예약 입장: 꽉 차서 거절돼도 Ultimate 는 통과
        var full = new org.bukkit.event.player.PlayerLoginEvent(p, "localhost", java.net.InetAddress.getLoopbackAddress());
        full.disallow(org.bukkit.event.player.PlayerLoginEvent.Result.KICK_FULL, net.kyori.adventure.text.Component.text("full"));
        server.getPluginManager().callEvent(full);
        assertEquals(org.bukkit.event.player.PlayerLoginEvent.Result.ALLOWED, full.getResult());
        var plainFull = new org.bukkit.event.player.PlayerLoginEvent(watcher, "localhost", java.net.InetAddress.getLoopbackAddress());
        plainFull.disallow(org.bukkit.event.player.PlayerLoginEvent.Result.KICK_FULL, net.kyori.adventure.text.Component.text("full"));
        server.getPluginManager().callEvent(plainFull);
        assertEquals(org.bukkit.event.player.PlayerLoginEvent.Result.KICK_FULL, plainFull.getResult(), "다른 랭크는 그대로 거절");
        // 입장 메시지
        var join = new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.text("x"));
        join.joinMessage(net.kyori.adventure.text.Component.text("x"));   // (진짜 첫 접속 처리는 따로 비움)
        d.activeTitle = "ultimate";   // Ultimate 칭호를 단 상태
        assertEquals("ultimate", plugin.module(kr.wave.core.module.RankingModule.class).resolveJoin(p));
        plugin.module(kr.wave.core.module.RankModule.class).onJoin(join);
        assertTrue(Msg.plain(join.joinMessage()).contains("[👑] Ultimate | UltiPlayer 님이 접속했습니다."), Msg.plain(join.joinMessage()));
        // 출석 +30%
        var at = plugin.module(kr.wave.core.module.AttendanceModule.class);
        long base = at.reward(1);
        d.attendDay = "";
        long before = d.money;
        at.check(p, java.time.LocalDate.now());
        assertEquals(base + base * 30 / 100, d.money - before, "출석 보상 +30%");
        // 경매 우대
        var g = plugin.store().global();
        g.auctions.clear();
        d.money = 0;
        p.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 2));
        p.performCommand("경매 등록 1000 72");
        assertEquals(1, g.auctions.size(), "72시간까지 가능");
        PlayerMock plain = server.addPlayer("UltiPlain");
        server.getScheduler().performTicks(5);
        plain.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 2));
        plain.performCommand("경매 등록 1000 72");
        assertEquals(1, g.auctions.size(), "일반 랭크는 48시간까지");
        plugin.store().get(plain).money = 100_000;
        g.auctions.get(0).bid = 100_000;
        g.auctions.get(0).bidder = plain.getUniqueId();
        g.auctions.get(0).bidderName = "UltiPlain";
        g.auctions.get(0).endsAt = 1;
        plugin.module(kr.wave.core.module.AuctionModule.class).settle();
        assertEquals(98_000, d.money, "Ultimate 판매자 수수료 2%");
    }

    @Test
    void rankThresholdsAndPerksByRank() {
        assertEquals(25_000, kr.wave.core.util.RankPerks.cash("ace"));
        assertEquals(50_000, kr.wave.core.util.RankPerks.cash("supreme"));
        assertEquals(125_000, kr.wave.core.util.RankPerks.cash("exceed"));
        assertEquals(250_000, kr.wave.core.util.RankPerks.cash("peerless"));
        assertEquals(500_000, kr.wave.core.util.RankPerks.cash("ultimate"));
        PlayerMock p = server.addPlayer("PerkMan");
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        d.ranks.clear();
        var at = plugin.module(kr.wave.core.module.AttendanceModule.class);
        long base = at.reward(1);
        // 랭크별 출석 보너스: 없음 → Ace 5 → Supreme 10 → Exceed 15 → Peerless 20 → Ultimate 30
        int[] pct = {0, 5, 10, 15, 20, 30};
        String[] ranks = {null, "ace", "supreme", "exceed", "peerless", "ultimate"};
        for (int i = 0; i < ranks.length; i++) {
            d.ranks.clear();
            if (ranks[i] != null) d.ranks.add(ranks[i]);
            d.attendDay = "";
            long before = d.money;
            at.check(p, java.time.LocalDate.now());
            assertEquals(base + base * pct[i] / 100, d.money - before, "출석 " + ranks[i]);
        }
        // 업적 보너스는 Supreme 부터
        assertEquals(0, kr.wave.core.util.RankPerks.of(plainData("ace"), "achievement-bonus-percent", 0));
        assertEquals(5, kr.wave.core.util.RankPerks.of(plainData("exceed"), "achievement-bonus-percent", 0), "Exceed 5");
        assertEquals(10, kr.wave.core.util.RankPerks.of(plainData("peerless"), "achievement-bonus-percent", 0));
        // 경매: 수수료 5 5 4 3 3 2, 동시 5 6 7 8 9 10
        int[] fee = {5, 5, 4, 3, 3, 2};
        int[] slots = {5, 6, 7, 8, 9, 10};
        for (int i = 0; i < ranks.length; i++) {
            var pd = ranks[i] == null ? plainData() : plainData(ranks[i]);
            assertEquals(fee[i], kr.wave.core.util.RankPerks.of(pd, "auction-fee-percent", 5), "수수료 " + ranks[i]);
            assertEquals(slots[i], kr.wave.core.util.RankPerks.of(pd, "auction-slots", 5), "동시 " + ranks[i]);
        }
        // 주간 우편은 그 랭크 자체의 값: Ace 없음, Supreme 5,000 … Ultimate 30,000
        assertEquals(0, kr.wave.core.util.RankPerks.exact("ace", "weekly-cash"));
        assertEquals(5_000, kr.wave.core.util.RankPerks.exact("supreme", "weekly-cash"));
        assertEquals(30_000, kr.wave.core.util.RankPerks.exact("ultimate", "weekly-cash"));
        // 자동 승급 기준
        d.ranks.clear();
        d.exMoneyTotal = 249_999;
        server.getScheduler().performTicks(25);
        assertTrue(d.ranks.contains("exceed") && !d.ranks.contains("peerless"), "250,000 미만은 Peerless 아님");
        d.exMoneyTotal = 250_000;
        server.getScheduler().performTicks(25);
        assertTrue(d.ranks.contains("peerless") && !d.ranks.contains("ultimate"));
    }

    private static PlayerData plainData(String... ranks) {
        var pd = new PlayerData(java.util.UUID.randomUUID());
        pd.ranks.addAll(java.util.List.of(ranks));
        return pd;
    }

    /** 오늘 바뀐 화면 미리보기용 (-Dsnapshot.dir 이 있을 때만 파일을 남김) */
    @Test
    void todayPreview() {
        PlayerMock p = server.addPlayer("Rich_01");
        PlayerMock watcher = server.addPlayer("Watcher");
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        d.exMoneyTotal = 520_000;
        d.money = 1_250_000;
        d.exMoney = 3_400;
        d.level = 34;
        d.mailbox.clear();
        server.getScheduler().performTicks(60);   // 승급 · 주간 우편
        assertTrue(d.mailbox.stream().anyMatch(it -> Msg.name(it).contains("캐시 수표") && it.getItemMeta().lore().stream().anyMatch(l -> Msg.plain(l).contains("30000"))), "한 번에 Ultimate 까지 올라도 Ultimate 금액(30,000)");
        dumpChat(p, "today_p_login.jsonl");
        // 서버 메뉴 (Ultimate 플레이어)
        p.performCommand("메뉴");
        GuiSnapshot.save(p, "today_menu.json");
        // 킬 특수 효과 · 칭호 · 오버 로드
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 14, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        GuiSnapshot.save(p, "today_killfx.json");
        p.closeInventory();
        p.performCommand("오버로드");
        GuiSnapshot.save(p, "today_overlord.json");
        p.closeInventory();
        // 입장 메시지 · 출석 보너스
        var join = new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.text("x"));
        join.joinMessage(net.kyori.adventure.text.Component.text("x"));
        plugin.module(kr.wave.core.module.RankModule.class).onJoin(join);
        try {
            java.nio.file.Files.createDirectories(java.nio.file.Path.of(System.getProperty("snapshot.dir", "target/snap")));
            java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("snapshot.dir", "target/snap"), "today_join.jsonl"),
                    net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(join.joinMessage()) + "\n");
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
        d.attendDay = "";
        plugin.module(kr.wave.core.module.AttendanceModule.class).check(p, java.time.LocalDate.now());
        dumpChat(p, "today_attend.jsonl");
        // 경매 우대: 등록 메시지
        p.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 16));
        p.performCommand("경매 등록 30000 72");
        dumpChat(p, "today_auction.jsonl");
    }

    private static void dumpComponent(net.kyori.adventure.text.Component c, String file) {
        String dir = System.getProperty("snapshot.dir");
        if (dir == null) return;
        try {
            java.nio.file.Files.createDirectories(java.nio.file.Path.of(dir));
            java.nio.file.Files.writeString(java.nio.file.Path.of(dir, file),
                    net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(c) + "\n");
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }

    /** 입장 메시지 전부 미리보기 (-Dsnapshot.dir 이 있을 때만 파일을 남김) */
    @Test
    void joinMessagesPreview() {
        PlayerMock p = server.addPlayer("Rich_01");
        server.getScheduler().performTicks(5);
        var d = plugin.store().get(p);
        var core = plugin.module(kr.wave.core.module.CoreModule.class);
        String nick = kr.wave.core.module.Module.nickName(d.nickColor, p.getName(), "&f");
        var name = core.nameTag(p, nick);
        // 기본
        dumpComponent(Msg.c("&8[&a+&8] " + nick + "&f 님이 서버에 &a접속&f했습니다."), "join_basic.jsonl");
        // OVER LORD
        d.titles.add("overlord");
        d.activeTitle = "overlord";
        var je = new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.text("x"));
        plugin.module(kr.wave.core.module.OverlordModule.class).onJoin(je);
        assertTrue(Msg.plain(je.joinMessage()).contains("OVER LORD"));
        dumpComponent(je.joinMessage(), "join_overlord.jsonl");
        // 순위 (부의 제왕 · 킬의 제왕 × TOP 1 · 2 · 3 · Ranking)
        int n = 0;
        for (var cat : kr.wave.core.module.RankingModule.Cat.values()) for (int r : new int[]{1, 2, 3, 6}) {
            dumpComponent(Msg.fill(kr.wave.core.module.RankingModule.joinLine(cat, r, "S1"), "%name%", name), String.format("join_rank_%d.jsonl", n++));
        }
        // Ultimate
        d.ranks.add("ultimate");
        d.titles.add("ultimate");
        d.activeTitle = "ultimate";
        je = new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.text("x"));
        plugin.module(kr.wave.core.module.RankModule.class).onJoin(je);
        assertTrue(Msg.plain(je.joinMessage()).contains("[👑] Ultimate | Rich_01 님이 접속했습니다."), Msg.plain(je.joinMessage()));
        dumpComponent(je.joinMessage(), "join_ultimate.jsonl");
        // 칭호 창: 특수 기능 설명
        p.performCommand("메뉴");
        click(p, 22, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        click(p, 10, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        GuiSnapshot.save(p, "title_gui.json");
        assertTrue(allText(p.getOpenInventory().getTopInventory()).contains("전용 입장 메시지"));
    }

    @Test
    void friendsRequestAcceptNotifyAndTeleport() {
        PlayerMock a = server.addPlayer("FrA");
        PlayerMock b = server.addPlayer("FrB");
        server.getScheduler().performTicks(5);
        // 요청 → 받은 사람에게 버튼
        drain(b);
        assertTrue(a.performCommand("친구 추가 FrB"));
        assertTrue(dumpChat(b, "fr_request.jsonl").contains("친구 요청"), "받은 사람에게 요청 안내");
        assertTrue(b.performCommand("친구 수락 FrA"));
        var da = plugin.store().get(a);
        var db = plugin.store().get(b);
        assertTrue(da.friends.contains(b.getUniqueId()) && db.friends.contains(a.getUniqueId()), "서로 친구");
        // 요청 없이 수락 / 자기 자신
        drain(a);
        a.performCommand("친구 추가 FrA");
        assertTrue(drain(a).contains("자기 자신"));
        // 목록
        drain(a);
        a.performCommand("친구 목록");
        String list = dumpChat(a, "fr_list.jsonl");
        assertTrue(list.contains("FrB") && list.contains("1/30"), list);
        // 이동 요청: 친구가 수락해야 이동
        b.teleport(new org.bukkit.Location(b.getWorld(), 100, 70, 100));
        a.teleport(new org.bukkit.Location(a.getWorld(), 0, 70, 0));
        drain(b);
        assertTrue(a.performCommand("친구 텔레포트 FrB"));
        dumpChat(b, "fr_tp.jsonl");
        assertTrue(a.getLocation().getX() < 1, "수락 전에는 안 움직임");
        assertTrue(b.performCommand("친구 tp수락 FrA"));
        assertEquals(100, a.getLocation().getX(), 1);
        // 친구가 접속하면 알림
        a.disconnect();
        server.getScheduler().performTicks(2);
        drain(b);
        a.reconnect();
        server.getScheduler().performTicks(3);
        String note = dumpChat(b, "fr_join.jsonl");
        assertTrue(note.contains("[ 친구 ] FrA"), "친구 접속 알림: " + note);
        // 접속 알림 끄기: 알림이 안 옴
        assertTrue(b.performCommand("친구 알림"));
        assertFalse(plugin.store().get(b).friendAlert);
        a.disconnect();
        server.getScheduler().performTicks(2);
        drain(b);
        a.reconnect();
        server.getScheduler().performTicks(3);
        assertFalse(drain(b).contains("[ 친구 ] FrA"), "알림 끄면 안 옴");
        b.performCommand("친구 알림");
        // 친구 창 · 선물
        da = plugin.store().get(a);
        db = plugin.store().get(b);
        da.money = 5_000;
        db.money = 0;
        assertTrue(a.performCommand("친구"));
        assertTrue(title(a).contains("친구"), title(a));
        GuiSnapshot.save(a, "fr_gui.json");
        click(a, 0, ClickType.LEFT);                 // 친구 머리 → 친구 메뉴
        assertTrue(title(a).contains("FrB"), title(a));
        GuiSnapshot.save(a, "fr_menu.json");
        click(a, 12, ClickType.LEFT);                // 돈 선물 1,000
        assertEquals(1_000, db.money);
        assertEquals(4_000, da.money);
        assertTrue(a.performCommand("친구 선물 FrB 돈 500"));
        assertEquals(1_500, db.money);
        drain(a);
        a.performCommand("친구 선물 FrB 돈 999999999");
        assertEquals(1_500, db.money, "돈이 모자라거나 한도 초과면 안 보내짐");
        // 희귀 아이템 선물: 고위험 조작 알림 (아이템 이름 그대로 · 받는 사람 닉네임 색)
        db.nickColor = 1;
        a.getInventory().setItemInMainHand(kr.wave.core.Items.claymoreSd());
        int gm = db.mailbox.size();
        assertTrue(a.performCommand("친구 선물 FrB 아이템"));
        assertTrue(title(a).contains("고위험 조작 알림"), title(a) + " / " + drain(a));
        var warnLore = a.getOpenInventory().getTopInventory().getItem(4).getItemMeta().lore();
        String wl = String.join("\n", warnLore.stream().map(Msg::plain).toList());
        assertTrue(wl.contains("보내는 아이템 : [⚡] [Lv.sd] 천공의 심판자 클레이모어") && !wl.contains(" x "), wl);
        assertTrue(net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(warnLore.get(2)).contains("red"), "받는 사람 닉네임 색 (Red)");
        click(a, 15, ClickType.LEFT);   // 취소
        assertEquals(gm, db.mailbox.size());
        db.nickColor = 0;
        a.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        int mail = db.mailbox.size();
        assertTrue(a.performCommand("친구 선물 FrB 아이템"));
        assertEquals(mail + 1, db.mailbox.size(), "아이템은 우편함으로");
        assertTrue(a.getInventory().getItemInMainHand().getType().isAir());
        // 편지: 글만 적어 우편함으로 (5초에 한 통)
        int before = db.mailbox.size();
        assertTrue(a.performCommand("메일 편지 FrB 안녕하세요 반가워요"));
        assertEquals(before + 1, db.mailbox.size());
        var letter = db.mailbox.get(db.mailbox.size() - 1);
        assertEquals(Material.PAPER, letter.getType());
        assertTrue(Msg.name(letter).contains("[편지]") && letter.getItemMeta().lore().stream().map(Msg::plain).anyMatch(l -> l.contains("안녕하세요 반가워요")));
        a.performCommand("메일 편지 FrB 또 보내기");
        assertEquals(before + 1, db.mailbox.size(), "5초 안에 다시 보내면 막힘");
        // 아이템 메일: 희귀 아이템은 고위험 조작 알림 창 · 15초 쿨타임
        assertTrue(kr.wave.core.module.MailModule.rare(kr.wave.core.Items.claymoreSd()) && kr.wave.core.module.MailModule.rare(kr.wave.core.Items.legendVoucher()));
        assertFalse(kr.wave.core.module.MailModule.rare(new ItemStack(Material.DIAMOND)));
        // (FrA 는 방금 친구 선물로 아이템을 보내 15초 쿨타임 중 → FrB 가 보냄)
        drain(a);
        a.getInventory().setItemInMainHand(new ItemStack(Material.DIRT));
        a.performCommand("메일 보내기 FrB");
        assertTrue(drain(a).contains("15초"), "친구 선물과 메일은 같은 15초 쿨타임");
        a.getInventory().setItemInMainHand(null);
        b.getInventory().setItemInMainHand(kr.wave.core.Items.claymoreSd());
        int m0 = da.mailbox.size();
        assertTrue(b.performCommand("메일 보내기 FrA"));
        assertTrue(title(b).contains("고위험 조작 알림"), title(b));
        assertEquals(m0, da.mailbox.size(), "확인 전에는 안 보냄");
        click(b, 15, ClickType.LEFT);   // 취소
        assertEquals(m0, da.mailbox.size());
        assertFalse(b.getInventory().getItemInMainHand().getType().isAir(), "취소하면 손에 그대로");
        b.performCommand("메일 보내기 FrA");
        click(b, 11, ClickType.LEFT);   // 보내기
        assertEquals(m0 + 1, da.mailbox.size());
        assertTrue(b.getInventory().getItemInMainHand().getType().isAir());
        b.getInventory().setItemInMainHand(new ItemStack(Material.DIRT));
        drain(b);
        b.performCommand("메일 보내기 FrA");
        assertEquals(m0 + 1, da.mailbox.size(), "15초 안에는 막힘");
        assertTrue(drain(b).contains("15초"));
        // 플레이어 정보는 누구나, 장비 보기(/스탯)는 Ace 랭크 이상부터
        da.ranks.clear();
        a.performCommand("친구");
        click(a, 0, ClickType.LEFT);
        click(a, 11, ClickType.LEFT);
        assertTrue(title(a).contains("플레이어 정보"), "랭크 없어도 정보는 볼 수 있음: " + title(a));
        drain(a);
        a.performCommand("스탯 FrB");
        assertTrue(drain(a).contains("Ace"), "랭크 없으면 장비 못 봄");
        da.ranks.add("ace");
        a.performCommand("스탯 FrB");
        assertTrue(title(a).contains("유저 정보"), "Ace 이상은 장비를 봄: " + title(a));
        // 하루 한도
        da.money = 10_000_000;
        da.giftToday = 0;
        a.performCommand("친구 선물 FrB 돈 400000");
        drain(a);
        a.performCommand("친구 선물 FrB 돈 200000");
        assertTrue(drain(a).contains("하루 선물 한도"));
        // 삭제는 양쪽에서
        assertTrue(b.performCommand("친구 삭제 FrA"));
        assertFalse(plugin.store().get(a).friends.contains(b.getUniqueId()));
        assertFalse(plugin.store().get(b).friends.contains(a.getUniqueId()));
        // 친구 아닌 사람에게는 이동 요청 불가
        drain(a);
        a.performCommand("친구 텔레포트 FrB");
        assertTrue(drain(a).contains("친구에게만"));
    }

    @Test
    void houseBuyRules() throws Exception {
        var hm = plugin.module(kr.wave.core.module.HouseModule.class);
        var buy = hm.getClass().getDeclaredMethod("buy", org.bukkit.entity.Player.class, String.class, boolean.class);
        var cannot = hm.getClass().getDeclaredMethod("cannotBuy", org.bukkit.entity.Player.class, String.class);
        var lines = hm.getClass().getDeclaredMethod("lines", String.class);
        var idOf = hm.getClass().getDeclaredMethod("idOf", String.class);
        for (var m : new java.lang.reflect.Method[]{buy, cannot, lines, idOf}) m.setAccessible(true);
        assertEquals("A-1", idOf.invoke(null, "개인집 A-1"));
        assertEquals("T12", idOf.invoke(null, "T12 팀집"));
        assertNull(idOf.invoke(null, "구덩이"));
        var g = plugin.store().global();
        PlayerMock a = server.addPlayer("HouseA"), b = server.addPlayer("HouseB");
        // 개인집: 캐시 부족 → 그대로, 충분 → 주인
        plugin.store().get(a).money = 299_999;
        buy.invoke(hm, a, "A-1", false);
        assertFalse(g.houses.containsKey("A-1"));
        plugin.store().get(a).exMoney = 30_000;
        buy.invoke(hm, a, "A-1", true);
        assertEquals(a.getUniqueId().toString(), g.houses.get("A-1"));
        assertEquals(0, plugin.store().get(a).exMoney);
        assertEquals("HouseA", Msg.plain(Msg.c(((String[]) lines.invoke(hm, "A-1"))[2])));
        assertNotNull(cannot.invoke(hm, a, "A-2"), "한 사람 한 채");
        assertNotNull(cannot.invoke(hm, b, "A-1"), "주인 있는 집");
        // 공동 주인 최대 2명
        server.dispatchCommand(a, "집 공동주인 HouseB");
        assertEquals(a.getUniqueId() + "," + b.getUniqueId(), g.houses.get("A-1"));
        PlayerMock c = server.addPlayer("HouseC");
        server.dispatchCommand(a, "집 공동주인 HouseC");
        assertEquals(2, g.houses.get("A-1").split(",").length);
        // 팀집: 마스터 · 5명 이상
        var team = new GlobalData.Team();
        team.id = "hteam";
        team.display = "hteam";
        team.members.put(c.getUniqueId(), "마스터");
        g.teams.put(team.id, team);
        plugin.store().get(c).money = 400_000;
        assertTrue(String.valueOf(cannot.invoke(hm, c, "T1")).contains("5명"));
        for (int i = 0; i < 4; i++) team.members.put(UUID.randomUUID(), "팀원");
        assertNull(cannot.invoke(hm, c, "T1"));
        buy.invoke(hm, c, "T1", false);
        assertEquals("team:hteam", g.houses.get("T1"));
        assertEquals(0, plugin.store().get(c).money);
        assertNotNull(cannot.invoke(hm, c, "T2"), "팀마다 한 채");
        g.teams.remove("hteam");   // 팀이 없어지면 빈 집
        assertTrue(Msg.plain(Msg.c(((String[]) lines.invoke(hm, "T1"))[1])).contains("구매 가능"));
        assertFalse(g.houses.containsKey("T1"));
    }

    @Test
    void trophyBoxesInsigniaNoticeAndTabRank() {
        PlayerMock a = server.addPlayer("Box");
        PlayerMock b = server.addPlayer("Mate");
        server.getScheduler().performTicks(25);
        ItemStack trophy = Items.rankTrophy("킬의 제왕", kr.wave.core.module.RankingModule.titleColors(kr.wave.core.module.RankingModule.Cat.KILLS, 1), 1, "Box", "9킬", "S1");
        assertTrue(Items.isTrophy(trophy));
        // 셜커 상자: 커서 · 숫자키 · Shift 클릭 모두 막힘, 일반 아이템은 됨
        a.getInventory().clear();
        a.openInventory(server.createInventory(null, InventoryType.SHULKER_BOX));
        InventoryView v = a.getOpenInventory();
        a.setItemOnCursor(trophy.clone());
        var e1 = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, 0, ClickType.LEFT, InventoryAction.PLACE_ALL);
        server.getPluginManager().callEvent(e1);
        assertTrue(e1.isCancelled(), "커서로 넣기");
        a.setItemOnCursor(new ItemStack(Material.DIRT));
        var ok = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, 0, ClickType.LEFT, InventoryAction.PLACE_ALL);
        server.getPluginManager().callEvent(ok);
        assertFalse(ok.isCancelled(), "흙은 넣을 수 있음");
        a.setItemOnCursor(null);
        a.getInventory().setItem(0, trophy.clone());
        var e2 = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, 1, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP, 0);
        server.getPluginManager().callEvent(e2);
        assertTrue(e2.isCancelled(), "숫자키");
        a.getInventory().setItem(9, trophy.clone());
        var e3 = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, v.getTopInventory().getSize() + 9, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        server.getPluginManager().callEvent(e3);
        assertTrue(e3.isCancelled(), "Shift 클릭");
        var drag = new org.bukkit.event.inventory.InventoryDragEvent(v, null, trophy.clone(), false, java.util.Map.of(2, trophy.clone()));
        server.getPluginManager().callEvent(drag);
        assertTrue(drag.isCancelled(), "끌어 넣기");
        a.closeInventory();
        // 번들: 트로피 → 번들, 번들 → 트로피 모두 막힘, 흙은 됨
        a.openInventory(server.createInventory(null, 27));
        v = a.getOpenInventory();
        v.getTopInventory().setItem(3, new ItemStack(Material.BUNDLE));
        v.getTopInventory().setItem(4, trophy.clone());
        a.setItemOnCursor(trophy.clone());
        var b1 = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, 3, ClickType.RIGHT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(b1);
        assertTrue(b1.isCancelled(), "트로피를 번들에");
        a.setItemOnCursor(new ItemStack(Material.BUNDLE));
        var b2 = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, 4, ClickType.RIGHT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(b2);
        assertTrue(b2.isCancelled(), "번들로 트로피를");
        a.setItemOnCursor(new ItemStack(Material.DIRT));
        var b3 = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, 3, ClickType.RIGHT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(b3);
        assertFalse(b3.isCancelled(), "흙은 번들에 넣을 수 있음");
        a.setItemOnCursor(null);
        a.closeInventory();
        // 트로피가 든 셜커 상자는 우편으로도 못 보냄
        ItemStack box = new ItemStack(Material.SHULKER_BOX);
        var bm = (org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta();
        var sb = (org.bukkit.block.ShulkerBox) bm.getBlockState();
        sb.getInventory().setItem(0, trophy.clone());
        bm.setBlockState(sb);
        box.setItemMeta(bm);
        assertTrue(Items.containsTrophy(box));
        assertFalse(Items.containsTrophy(new ItemStack(Material.SHULKER_BOX)));
        // 팀 창고: 클릭 막힘 + 닫을 때 들어 있으면 돌려줌
        plugin.store().get(a).money = 50000;
        assertTrue(a.performCommand("팀 생성 상자팀"));
        assertTrue(a.performCommand("팀 창고"));
        v = a.getOpenInventory();
        assertTrue(title(a).contains("팀 창고"), title(a));
        a.setItemOnCursor(trophy.clone());
        var e4 = new InventoryClickEvent(v, InventoryType.SlotType.CONTAINER, 0, ClickType.LEFT, InventoryAction.PLACE_ALL);
        server.getPluginManager().callEvent(e4);
        assertTrue(e4.isCancelled(), "팀 창고 커서");
        a.setItemOnCursor(null);
        a.getInventory().clear();
        v.getTopInventory().setItem(5, trophy.clone());
        a.closeInventory();
        assertNull(plugin.store().global().teamOf(a.getUniqueId()).storage[5], "창고에 안 남음");
        assertTrue(java.util.Arrays.stream(a.getInventory().getContents()).anyMatch(Items::isTrophy), "닫은 사람에게 돌려줌");

        // OVER LORD 휘장: 처음 확인은 조용히, 늘면 알림
        PlayerData d = plugin.store().get(b);
        var ol = plugin.module(kr.wave.core.module.OverlordModule.class);
        d.ranks.add("ultimate");
        d.exMoneyTotal = 500_000 + 75_000 + 10;
        ol.secondTick();
        assertEquals(1, d.insigniaSeen);
        drain(b);
        ol.secondTick();
        assertFalse(drain(b).contains("휘장"), "그대로면 알림 없음");
        d.exMoneyTotal = 500_000 + 75_000 * 3 + 10;
        ol.secondTick();
        String m = drain(b);
        assertTrue(m.contains("휘장") && m.contains("3"), m);
        assertEquals(3, d.insigniaSeen);
        d.exMoneyTotal = 0;   // 시즌 초기화로 줄면 조용히 맞춤
        ol.secondTick();
        assertEquals(0, d.insigniaSeen);
        assertFalse(drain(b).contains("휘장"));

        // 탭 목록 정렬: 희귀도 순
        String[] order = {"overlord", "ultimate", "rank|S1|kills|1", "rank|S1|kills|3", "nether", "glacier", "rank|S1|money|7", "peerless", "ace", "7days"};
        for (int i = 1; i < order.length; i++)
            assertTrue(kr.wave.core.module.MenuModule.titleWeight(order[i - 1]) > kr.wave.core.module.MenuModule.titleWeight(order[i]), order[i - 1] + " > " + order[i]);
        assertEquals(0, kr.wave.core.module.MenuModule.titleWeight(null));
        assertTrue(kr.wave.core.module.MenuModule.titleWeight("7days") > 0);
    }

    @Test
    void galePlumeDash() {
        PlayerMock p = server.addPlayer("Dash");
        server.getScheduler().performTicks(5);
        p.teleport(new org.bukkit.Location(p.getWorld(), 0, 70, 0, 0, 0));   // 남쪽(+Z) 바라봄
        ItemStack f = Items.galePlume();
        assertEquals("질풍의깃털", Msg.plain(Msg.c(Msg.name(f))).replaceAll("^(\\s*\\[[^\\]]*\\])+\\s*", "").replace(" ", ""));
        p.getInventory().setItemInMainHand(f);
        if (plugin.module(kr.wave.core.module.WeaponModule.class).skillBlocked(p)) {   // 스폰 등 스킬 금지 구역에서는 대시 안 됨
            server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, f, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
            assertEquals(0, p.getVelocity().length(), 1e-9, "금지 구역");
            plugin.getConfig().set("skills.block-in-spawn", false);
        }
        assertFalse(plugin.module(kr.wave.core.module.WeaponModule.class).skillBlocked(p));
        var use = new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, f, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND);
        server.getPluginManager().callEvent(use);
        assertTrue(p.getVelocity().getZ() > 1.1 && p.getVelocity().getZ() < 1.4 && p.getVelocity().getY() >= 0.25 && p.getVelocity().getY() <= 0.6, "앞으로 대시: " + p.getVelocity());
        var fall = new org.bukkit.event.entity.EntityDamageEvent(p, org.bukkit.event.entity.EntityDamageEvent.DamageCause.FALL,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.FALL).build(), 5);
        server.getPluginManager().callEvent(fall);
        assertTrue(fall.isCancelled(), "대시 직후 낙하 피해 없음");
        p.setVelocity(new org.bukkit.util.Vector());
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerInteractEvent(p, org.bukkit.event.block.Action.RIGHT_CLICK_AIR, f, null, org.bukkit.block.BlockFace.UP, org.bukkit.inventory.EquipmentSlot.HAND));
        assertEquals(0, p.getVelocity().length(), 1e-9, "쿨타임 중");
        Gui g = new Gui(1, "&8질풍의 깃털");
        g.set(4, f);
        g.open(p);
        GuiSnapshot.save(p, "flash_step.json");
        assertTrue(String.join("\n", f.getItemMeta().lore().stream().map(Msg::plain).toList()).contains("등급 : Epic"));
        assertTrue(Items.seasonKeepIn(new ItemStack[]{f}).isEmpty(), "에픽: 시즌 유지 아님");
        // 예전 이름(섬광의 발걸음) 아이템도 접속 시 새 모습으로 바뀜
        ItemStack old = It.of(Material.FEATHER).name("<gradient:#FFF06B:#FFFFFF><italic:false><b>[⚡] [Lv.✦] 섬광의 발걸음</b></gradient>").lore("옛 설명").build();
        p.getInventory().setItem(8, old);
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(25);
        assertTrue(Msg.name(p.getInventory().getItem(8)).contains(Items.N_GALE), Msg.name(p.getInventory().getItem(8)));
        p.getInventory().setItem(7, It.of(Material.FEATHER).name("<b><gradient:#7FF7D2:#B8F2FF:#FFFFFF><italic:false>[Zephyr] [Lv.≫] 질풍의 깃</gradient></b>").build());
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(p, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(25);
        assertEquals(Items.N_GALE, Msg.name(p.getInventory().getItem(7)), "질풍의 깃 -> 질풍의 깃털");
        assertTrue(Items.N_GALE.startsWith("[Swift]"));
    }

    @Test
    void repelStickKnockback() {
        PlayerMock a = server.addPlayer("Pusher");
        PlayerMock b = server.addPlayer("Target");
        server.getScheduler().performTicks(25);
        plugin.getConfig().set("skills.block-in-spawn", false);
        a.teleport(new org.bukkit.Location(a.getWorld(), 0, 70, 0));
        b.teleport(new org.bukkit.Location(a.getWorld(), 0, 70, 2));   // 남쪽(+Z)에 있음
        ItemStack st = Items.repelStick();
        assertTrue(String.join("\n", st.getItemMeta().lore().stream().map(Msg::plain).toList()).contains("등급 : Epic"));
        a.getInventory().setItemInMainHand(st);
        java.util.function.Supplier<org.bukkit.event.entity.EntityDamageByEntityEvent> hit = () -> new org.bukkit.event.entity.EntityDamageByEntityEvent(a, b,
                org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                org.bukkit.damage.DamageSource.builder(org.bukkit.damage.DamageType.PLAYER_ATTACK).withCausingEntity(a).withDirectEntity(a).build(), 1.0);
        server.getPluginManager().callEvent(hit.get());
        server.getScheduler().performTicks(1);
        assertTrue(b.getVelocity().getZ() > 1 && b.getVelocity().getY() > 0.3, "밀려남: " + b.getVelocity());
        b.setVelocity(new org.bukkit.util.Vector());
        server.getPluginManager().callEvent(hit.get());   // 1초 안에 다시 때림
        server.getScheduler().performTicks(1);
        assertEquals(0, b.getVelocity().length(), 1e-9, "같은 대상 1초에 한 번");
        // 일반 막대기는 효과 없음
        a.getInventory().setItemInMainHand(new ItemStack(Material.STICK));
        b.setVelocity(new org.bukkit.util.Vector());
        server.getScheduler().performTicks(25);
        server.getPluginManager().callEvent(hit.get());
        server.getScheduler().performTicks(1);
        assertEquals(0, b.getVelocity().length(), 1e-9, "일반 막대기");
        a.getInventory().setItemInMainHand(st);
        Gui g = new Gui(1, "&8파동의 지팡이");
        g.set(4, st);
        g.open(a);
        GuiSnapshot.save(a, "repel_stick.json");
        assertTrue(Items.N_REPEL.startsWith("[Impact]"));
        // 예전 이름([Repel]) 아이템도 접속 시 새 이름으로
        a.getInventory().setItem(8, It.of(Material.STICK).name("<b><gradient:#FFE5B4:#FFFFFF><italic:false>[Repel] [Lv.↩] 반발의 막대</gradient></b>").build());
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(a, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(25);
        assertEquals(Items.N_REPEL, Msg.name(a.getInventory().getItem(8)));
        a.getInventory().setItem(7, It.of(Material.STICK).name("<b><gradient:#FFE5B4:#FFFFFF><italic:false>[Impact] [Lv.↩] 반발의 막대</gradient></b>").build());
        server.getPluginManager().callEvent(new org.bukkit.event.player.PlayerJoinEvent(a, net.kyori.adventure.text.Component.empty()));
        server.getScheduler().performTicks(25);
        assertEquals("[Impact] [Lv.↩] 파동의 지팡이", Msg.name(a.getInventory().getItem(7)));
        // 상점: 무기 상점(캐시) 45,000 · 유료 캐시 상점 8,000
        PlayerMock a2 = server.addPlayer("Shopper");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(a2);
        d.money = 50_000;
        d.exMoney = 10_000;
        assertTrue(a2.performCommand("combatshop"));
        assertTrue(Msg.name(a2.getOpenInventory().getTopInventory().getItem(15)).contains("파동의 지팡이"));
        GuiSnapshot.save(a2, "combatshop_staff.json");
        click(a2, 15, ClickType.LEFT);
        assertEquals(5_000, d.money);
        assertTrue(a2.getInventory().containsAtLeast(Items.repelStick(), 1), "캐시로 구매");
        server.getScheduler().performTicks(2);
        a2.closeInventory();
        assertTrue(a2.performCommand("yurocash"));
        var paid = a2.getOpenInventory().getTopInventory();
        assertTrue(Msg.name(paid.getItem(37)).contains("파동의 지팡이"));
        assertTrue(Msg.name(paid.getItem(38)).contains("질풍의 깃털"));
        assertTrue(Msg.plain(Msg.c(Items.SHADE_NAME)).equals(Msg.name(paid.getItem(39))), Msg.name(paid.getItem(39)));
        assertTrue(Msg.plain(Msg.c(Items.BELL_NAME)).equals(Msg.name(paid.getItem(40))), Msg.name(paid.getItem(40)));
        GuiSnapshot.save(a2, "paidshop_staff.json");
        click(a2, 37, ClickType.LEFT);
        assertEquals(2_000, d.exMoney);
        assertTrue(a2.getInventory().containsAtLeast(Items.repelStick(), 2), "유료 캐시로 구매");
        d.exMoney = 30_000;
        for (int sl : new int[]{38, 39, 40}) {
            server.getScheduler().performTicks(2);
            click(a2, sl, ClickType.LEFT);
        }
        assertEquals(30_000 - 9_000 - 9_000 - 8_000, d.exMoney);
        assertTrue(a2.getInventory().containsAtLeast(Items.galePlume(), 1) && a2.getInventory().containsAtLeast(Items.umbralChain(), 1) && a2.getInventory().containsAtLeast(Items.echoBell(), 1));
        // 무기 상점에 질풍의 깃털 (50,000 캐시)
        a2.closeInventory();
        d.money = 50_000;
        assertTrue(a2.performCommand("combatshop"));
        assertTrue(Msg.name(a2.getOpenInventory().getTopInventory().getItem(16)).contains("질풍의 깃털"));
        click(a2, 16, ClickType.LEFT);
        assertEquals(0, d.money);
        assertTrue(a2.getInventory().containsAtLeast(Items.galePlume(), 2));
    }

    @Test
    void shutdownPaysCrateAndRouletteInProgress() {
        var cm = crates();
        var combat = cm.crate("combat");
        PlayerMock p = server.addPlayer("Stopper");
        server.getScheduler().performTicks(5);
        p.getInventory().clear();
        cm.giveKeys(p, combat, 10, false);
        cm.open(p, combat, 10);
        assertEquals(0, cm.virtualKeys(p, combat), "키는 먼저 사용");
        drain(p);
        cm.disable();   // 연출 도중 서버 종료
        assertTrue(drain(p).contains("10회 결과"), "종료 시 바로 지급");
        cm.disable();   // 두 번 불러도 다시 지급하지 않음
        assertFalse(drain(p).contains("10회 결과"));

        var pm = plugin.module(kr.wave.core.module.PackageModule.class);
        p.getInventory().clear();
        pm.startRoulette(p);
        pm.disable();
        int got = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (it != null) got++;
        assertEquals(1, got, "룰렛 보상 즉시 지급");
        server.getScheduler().performTicks(20 * 30);   // 남은 연출이 또 지급하지 않음
        got = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (it != null) got++;
        assertEquals(1, got, "중복 지급 없음");
    }

    @Test
    void seasonGateOpensRoadmap() throws Exception {
        var sm = plugin.module(kr.wave.core.module.SeasonModule.class);
        var cm = crates();
        PlayerMock admin = server.addPlayer("SeasonAdmin");
        admin.setOp(true);
        assertFalse(sm.gateOn(), "기본은 잠금 꺼짐 (라이브 서버 상자가 갑자기 잠기지 않게)");
        assertFalse(cm.locked(cm.crate("TheRuiner")));

        assertTrue(admin.performCommand("시즌 설정 1"));
        assertTrue(sm.gateOn());
        assertEquals(1, sm.season());
        assertTrue(cm.locked(cm.crate("Sealedp")), "Sealed 는 S2 부터");
        assertTrue(cm.locked(cm.crate("TheRuiner")), "Ruiner 는 S3 부터");
        assertFalse(cm.locked(cm.crate("combat")));
        assertFalse(cm.locked(cm.crate("enderpearl")), "시즌이 정해지지 않은 상자는 열림");
        assertEquals(java.util.List.of("enderpearl"), cm.unseasonedWithClosedPrizes(), "/시즌 정보 경고: 시즌 없는 상자에 닫힌 구성품");
        // 섞인 상자: 양자 물질(S2)은 빠지고, 미리보기 확률과 실제 뽑기가 같은 목록
        var live = kr.wave.core.module.CrateModule.class.getDeclaredMethod("live", kr.wave.core.module.CrateModule.Crate.class);
        live.setAccessible(true);
        java.util.List<?> pz = (java.util.List<?>) live.invoke(cm, cm.crate("enderpearl"));
        assertEquals(4, pz.size(), "구성품 5개 중 양자 물질 제외");
        assertTrue(sm.notYet(Items.voidBow()), "레벨 보상 공허의 속삭임은 S4 전까지 우편에서 못 받음");
        assertFalse(sm.allowed(Items.altarTicket()));
        assertTrue(sm.allowed(Items.timePiecerWind()), "S1 통상");

        // 유료 상점: 아직 안 열린 상자 교환권 · 이동권은 팔지 않음
        PlayerMock p = server.addPlayer("SeasonBuyer");
        server.getScheduler().performTicks(5);
        PlayerData d = plugin.store().get(p);
        d.exMoney = 100_000;
        p.performCommand("상점");
        click(p, 15, ClickType.LEFT);
        server.getScheduler().performTicks(2);
        assertEquals(Material.BLACK_STAINED_GLASS_PANE, p.getOpenInventory().getTopInventory().getItem(14).getType(), "안 열린 시즌 상자 교환권은 칸째 숨김");
        assertEquals(Material.BLACK_STAINED_GLASS_PANE, p.getOpenInventory().getTopInventory().getItem(15).getType());
        click(p, 14, ClickType.LEFT);   // Echoes 교환권 (S5)
        click(p, 10, ClickType.LEFT);   // 천공의 제단 이동권 (S4)
        assertEquals(100_000, d.exMoney, "닫힌 시즌 상품은 결제되지 않음");

        assertTrue(admin.performCommand("시즌 설정 3"));
        assertFalse(cm.locked(cm.crate("TheRuiner")));
        assertTrue(cm.locked(cm.crate("chronos")), "정수(S3)가 들어 있어도 크로노스 상자는 S4");
        assertTrue(admin.performCommand("시즌 설정 5"));
        assertFalse(cm.locked(cm.crate("TheEchoesOfNatural")));
        assertTrue(sm.allowed(Items.natureBoots()));
        assertFalse(sm.notYet(Items.claymoreSd()), "S5 에도 전설의 무기 교환권으로 지난 한정 클레이모어 선택 가능");
        assertTrue(admin.performCommand("시즌 설정 6"));
        assertTrue(cm.locked(cm.crate("TheEchoesOfNatural")), "대자연의 황혼은 S5 한정");
        assertFalse(sm.allowed(Items.natureBoots()));
        assertFalse(sm.notYet(Items.natureBoots()), "지난 한정 아이템은 우편으로 돌려받을 수 있음");
        assertFalse(sm.allowed(Items.claymoreSd()), "클레이모어는 S4 한정");
        assertFalse(cm.locked(cm.crate("CatastropheOfChaos")));

        assertTrue(admin.performCommand("시즌 설정 해제"));
        assertFalse(cm.locked(cm.crate("TheEchoesOfNatural")), "해제하면 모두 열림");
    }
}
