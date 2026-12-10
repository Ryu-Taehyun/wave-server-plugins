package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.function.DoubleSupplier;

/**
 * 전문 직업: 낚시 · 채광 · 농사 (각 Lv.1~30)
 * - 경험치는 PlayerData.stats(job_fish / job_mine / job_farm, 누적값)에 저장 → 시즌이 바뀌어도 유지
 * - 낚시: 레벨% 확률로 희귀 물고기 (바로 돈으로 지급)
 * - 채광: 광석을 캐면 일정 확률로 강화석 조각 (직접 설치한 광석은 LevelModule 이 걸러서 호출하지 않음)
 * - 농사: 다 자란 작물을 캐면 레벨% 확률로 추가 수확
 * - 10 · 20 · 30레벨 보상, 30레벨 칭호
 * /직업 : 레벨 확인 + 강화석 조각 9개 → 강화석 1개 교환
 */
public class JobModule extends Module {

    public static final String TAG = "<b><gradient:#7CFF6B:#2ECC71>[ 직업 ]</gradient></b> ";
    public static final int MAX = 30;

    public enum Job {
        FISH("job_fish", "낚시", Material.FISHING_ROD, "&b", "<b><italic:false><gradient:#4FC3F7:#E1F5FE>[🎣] 바다의 강태공</gradient></b>"),
        MINE("job_mine", "채광", Material.IRON_PICKAXE, "&7", "<b><italic:false><gradient:#B0BEC5:#FFD54F>[⛏] 대지의 광부왕</gradient></b>"),
        FARM("job_farm", "농사", Material.WHEAT, "&e", "<b><italic:false><gradient:#AED581:#FFF176>[🌾] 풍요의 농부</gradient></b>");

        public final String key, name, color, title;
        public final Material icon;

        Job(String key, String name, Material icon, String color, String title) {
            this.key = key;
            this.name = name;
            this.icon = icon;
            this.color = color;
            this.title = title;
        }
    }

    private static final Map<Material, Material> CROPS = Map.of(
            Material.WHEAT, Material.WHEAT, Material.CARROTS, Material.CARROT, Material.POTATOES, Material.POTATO,
            Material.BEETROOTS, Material.BEETROOT, Material.NETHER_WART, Material.NETHER_WART);

    /** 테스트에서 확률을 고정할 수 있게 */
    public DoubleSupplier roll = Math::random;

    public JobModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("직업", null, (s, l, a) -> {
            if (Cmd.isPlayer(s)) open((Player) s);
        }, "전문직업", "jobs", "job");
    }

    /* ======================= 레벨 ======================= */

    /** lv → lv+1 에 필요한 경험치 */
    public static long need(int lv) {
        return 50 + 25L * lv;
    }

    /** 누적 경험치 → 레벨 */
    public static int level(long exp) {
        int lv = 1;
        while (lv < MAX && exp >= need(lv)) exp -= need(lv++);
        return lv;
    }

    /** 이번 레벨에서 쌓은 경험치 */
    public static long progress(long exp) {
        int lv = 1;
        while (lv < MAX && exp >= need(lv)) exp -= need(lv++);
        return exp;
    }

    public int level(Player p, Job j) {
        return level(data(p).stat(j.key));
    }

    public void add(Player p, Job j, long xp) {
        PlayerData d = data(p);
        int before = level(d.stat(j.key));
        d.stats.merge(j.key, xp, Long::sum);
        int after = level(d.stat(j.key));
        for (int lv = before + 1; lv <= after; lv++) levelUp(p, d, j, lv);
        if (after > before) plugin.store().save(d);
        else plugin.store().saveAuto(d);
    }

    private void levelUp(Player p, PlayerData d, Job j, int lv) {
        Msg.send(p, TAG + j.color + j.name + " &f레벨 업! &7Lv." + (lv - 1) + " → &a&lLv." + lv);
        Msg.sound(p, "entity.player.levelup", 0.6f, 1.6f);
        if (lv % 10 != 0) return;
        long money = lv == 30 ? 100_000 : lv == 20 ? 30_000 : 10_000;
        int stones = lv == 30 ? 5 : lv == 20 ? 3 : 1;
        d.money += money;
        d.moneyTotal += money;
        for (ItemStack left : p.getInventory().addItem(Items.enhanceStone().asQuantity(stones)).values())
            plugin.module(MailModule.class).send(p.getUniqueId(), left);   // 가방이 꽉 차면 우편으로
        Msg.send(p, "   &7Lv." + lv + " 보상 : &e" + Msg.num(money) + "원 &7+ &d강화석 " + stones + "개");
        if (lv == MAX && d.titles.add(j.key)) {
            Msg.send(p, "   &6칭호 획득 : " + j.title + " &7(/메뉴 → 칭호)");
            Msg.broadcast(TAG + "&f" + p.getName() + "&7님이 " + j.color + j.name + " &7Lv.30 을 달성해 칭호 " + j.title + "&7를 얻었습니다!");
        }
    }

    /* ======================= 낚시 ======================= */

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() != PlayerFishEvent.State.CAUGHT_FISH || !(e.getCaught() instanceof Item)) return;
        Player p = e.getPlayer();
        int lv = level(p, Job.FISH);
        if (roll.getAsDouble() < lv * 0.01) {
            long money = 300 + lv * 30L;
            PlayerData d = data(p);
            d.money += money;
            d.moneyTotal += money;
            Msg.send(p, TAG + "&b희귀 물고기&7를 낚아 &e" + Msg.num(money) + "원&7에 팔았습니다!");
            Msg.sound(p, "entity.player.splash.high_speed", 0.6f, 1.4f);
        }
        add(p, Job.FISH, 12);
    }

    /* ======================= 채광 (LevelModule.onMine 에서 호출) ======================= */

    private static int oreXp(Material m) {
        String n = m.name();
        if (m == Material.ANCIENT_DEBRIS) return 15;
        if (n.contains("DIAMOND")) return 12;
        if (n.contains("EMERALD")) return 10;
        if (n.equals("GOLD_ORE") || n.equals("DEEPSLATE_GOLD_ORE")) return 6;
        if (n.contains("IRON") || n.contains("LAPIS")) return 4;
        if (n.contains("REDSTONE")) return 3;
        return n.endsWith("_ORE") ? 2 : 0;   // 석탄 · 구리 · 네더 금 · 석영
    }

    /** 자연 생성 광석을 캤을 때 (직접 설치한 광석은 LevelModule 이 걸러냄) */
    public static void mined(WaveCore plugin, Player p, Block b) {
        JobModule m = plugin.module(JobModule.class);
        if (m == null) return;
        int xp = oreXp(b.getType());
        if (xp == 0) return;
        int lv = m.level(p, Job.MINE);
        if (m.roll.getAsDouble() < 0.01 + lv * 0.001) {
            b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), Items.stoneShard());
            Msg.actionBar(p, "&d강화석 조각&7을 발견했습니다!");
        }
        m.add(p, Job.MINE, xp);
    }

    /* ======================= 농사 ======================= */

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHarvest(BlockBreakEvent e) {
        Block b = e.getBlock();
        Material product = CROPS.get(b.getType());
        if (product == null || !(b.getBlockData() instanceof Ageable a) || a.getAge() < a.getMaximumAge()) return;
        Player p = e.getPlayer();
        int lv = level(p, Job.FARM);
        if (roll.getAsDouble() < lv * 0.01) b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), new ItemStack(product, 2));
        add(p, Job.FARM, 2);
    }

    /* ======================= GUI ======================= */

    /** 가방의 강화석 조각 9개마다 강화석 1개로. 바꾼 강화석 개수 */
    public int exchange(Player p) {
        int have = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (Items.isStoneShard(it)) have += it.getAmount();
        int stones = have / 9;
        int take = stones * 9;
        ItemStack[] inv = p.getInventory().getStorageContents();
        for (int i = 0; i < inv.length && take > 0; i++) {
            if (!Items.isStoneShard(inv[i])) continue;
            int n = Math.min(take, inv[i].getAmount());
            take -= n;
            inv[i] = n == inv[i].getAmount() ? null : inv[i].asQuantity(inv[i].getAmount() - n);
        }
        p.getInventory().setStorageContents(inv);
        if (stones > 0) It.give(p, Items.enhanceStone(), stones);
        return stones;
    }

    private static String bar(long cur, long max) {
        int n = (int) Math.min(10, cur * 10 / Math.max(1, max));
        return "&a" + "■".repeat(n) + "&8" + "■".repeat(10 - n);
    }

    public void open(Player p) {
        PlayerData d = data(p);
        Gui g = new Gui(4, "&8&l전문 직업");
        g.set(4, It.of(Material.BOOK).name("&a&l전문 직업").lore("&7낚시 · 채광 · 농사로 경험치를 얻습니다.", "&710 · 20 · 30레벨에 보상, 30레벨에 칭호", "&8기록은 시즌이 바뀌어도 유지됩니다.").build());
        String[] perk = {
                "&7희귀 물고기 확률 &f" + level(d.stat(Job.FISH.key)) + "% &8(바로 돈으로 지급)",
                "&7강화석 조각 확률 &f" + String.format("%.1f", 1 + level(d.stat(Job.MINE.key)) * 0.1) + "% &8(광석 1개당)",
                "&7추가 수확 확률 &f" + level(d.stat(Job.FARM.key)) + "% &8(다 자란 작물)"};
        String[] how = {"&8물고기를 낚으면 +12", "&8광석을 캐면 +2~15 (직접 설치한 광석 제외)", "&8다 자란 밀 · 당근 · 감자 · 비트 · 네더 사마귀 +2"};
        int[] slots = {11, 13, 15};
        for (Job j : Job.values()) {
            long exp = d.stat(j.key);
            int lv = level(exp);
            It it = It.of(j.icon).name(j.color + "&l" + j.name + " &7Lv." + lv + (lv >= MAX ? " &6(MAX)" : ""))
                    .lore(lv >= MAX ? "&6최고 레벨 달성!" : bar(progress(exp), need(lv)) + " &7" + Msg.num(progress(exp)) + " / " + Msg.num(need(lv)),
                            "", perk[j.ordinal()], how[j.ordinal()], "",
                            "&7칭호 : " + j.title + (d.titles.contains(j.key) ? " &a✔" : " &8(Lv.30)"));
            g.set(slots[j.ordinal()], it.hide().build());
        }
        int shards = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (Items.isStoneShard(it)) shards += it.getAmount();
        g.set(22, It.of(Material.AMETHYST_SHARD).name("&d&l강화석 교환").lore("&7강화석 조각 &f9개 &7→ &d강화석 1개", "&7가진 조각 : &f" + shards + "개", "", shards >= 9 ? "&e클릭하여 모두 교환" : "&8조각이 부족합니다").build(), e -> {
            int n = exchange(p);
            if (n == 0) Gui.denySound(p);
            else {
                Msg.send(p, TAG + "&d강화석 " + n + "개&7로 교환했습니다.");
                Msg.sound(p, "block.amethyst_block.chime", 0.8f, 1.2f);
            }
            later(1, () -> open(p));
        });
        g.fill().nav(p, null).open(p);
    }
}
