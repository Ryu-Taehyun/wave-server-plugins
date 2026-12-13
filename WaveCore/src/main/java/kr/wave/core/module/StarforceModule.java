package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * 스타포스 강화 (/강화): 손에 든 장비를 ★0 → ★15 까지.
 * 대상: Epic · Legendary 등급 무기 · 방어구, 바닐라 다이아 · 네더라이트 무기 · 방어구 (활 · 석궁 · 삼지창 · 철퇴 포함).
 * ★10 이상은 실패 시 1성 하락, 낮은 확률로 파괴(장비는 남고 보너스가 꺼짐, 돈으로 ★12 복구). 2번 연속 하락하면 다음은 100% 성공.
 */
public class StarforceModule extends Module {

    public static final NamespacedKey STAR = new NamespacedKey("wavecore", "starforce"), BROKEN = new NamespacedKey("wavecore", "starforce_broken"),
            DROPS = new NamespacedKey("wavecore", "starforce_drops"), MOD = new NamespacedKey("wavecore", "starforce"),
            MOD_T = new NamespacedKey("wavecore", "starforce_tough"),
            FAILS = new NamespacedKey("wavecore", "starforce_fails");   // 같은 키를 두 속성에 쓰면 Paper 가 거부함
    public static final int MAX = 15;
    /** 단계별 {성공 %, 파괴 %, 돈, 강화석} */
    static final int[][] TABLE = {{70, 0, 2_500, 0}, {66, 0, 5_000, 0}, {62, 0, 7_500, 0}, {58, 0, 10_000, 0}, {54, 0, 15_000, 0},
            {50, 0, 20_000, 1}, {46, 0, 30_000, 1}, {42, 0, 40_000, 2}, {38, 0, 50_000, 2}, {34, 0, 65_000, 3},
            {30, 1, 85_000, 4}, {26, 2, 110_000, 5}, {22, 3, 140_000, 6}, {18, 4, 175_000, 8}, {14, 5, 225_000, 10}};

    /** 등급별 {돈 배수, 강화석 배수}: 일반 ×1 · Epic ×1.5/×1 · Legendary ×2/×1.5 · 스페셜 테마 ×3/×2 */
    static double[] mult(ItemStack it) {
        String g = It.isAir(it) ? null : grade(it);
        if (g == null) return new double[]{1, 1};
        return switch (g) {
            case "Epic" -> new double[]{1.5, 1};
            case "Legendary" -> new double[]{2, 1.5};
            case "Catastrophe of Chaos", "The Echoes of Nature", "Glacier Storm", "Dragon Ascendant" -> new double[]{3, 2};
            default -> new double[]{1, 1};
        };
    }

    public static long money(ItemStack it, int n) {
        return Math.round(TABLE[n][2] * mult(it)[0]);
    }

    public static int stoneCost(ItemStack it, int n) {
        return (int) Math.ceil(TABLE[n][3] * mult(it)[1]);   // 1개 × 1.5 → 2개
    }
    static final double ATK = 0.2, DEF = 0.1;
    static final String TAG = "<gradient:#FFE34D:#FFB800><b>[★ 스타포스]</b></gradient> ";
    private java.util.function.DoubleSupplier roll = Math::random;

    public StarforceModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("강화", null, (s, l, a) -> {
            if (s instanceof Player p) open(p);
        }, "스타포스");
        cmd("분해", null, (s, l, a) -> {
            if (s instanceof Player p) dismantleGui(p, false);
        }, "dismantle");
        cmd("스타포스설정", ADMIN, (s, l, a) -> {
            if (!(s instanceof Player p)) return;
            ItemStack hand = p.getInventory().getItemInMainHand();
            int n;
            try { n = Integer.parseInt(a[0]); } catch (Exception e) { n = -1; }
            if (n < 0 || n > MAX) { Msg.send(p, TAG + "&c/스타포스설정 <0~" + MAX + ">"); return; }
            String why = deny(hand);
            if (why != null) { Msg.send(p, TAG + "&c" + why); return; }
            setFails(hand, 0);
            write(hand, n, false, 0);
            p.getInventory().setItemInMainHand(hand);
            Msg.send(p, TAG + "&a손에 든 장비를 &e★" + n + "&a로 설정했습니다.");
        }, (s, a) -> a.length == 1 ? java.util.stream.IntStream.rangeClosed(0, MAX).mapToObj(String::valueOf).toList() : List.of(), "sfset");
    }

    /* ======================= 판별 ======================= */

    public static int stars(ItemStack it) {
        if (It.isAir(it) || !it.hasItemMeta()) return 0;
        return it.getItemMeta().getPersistentDataContainer().getOrDefault(STAR, PersistentDataType.INTEGER, 0);
    }

    /** 무기 스타포스 공격력 (피해를 고정값으로 정하는 무기가 더할 때 씀) */
    public static double attackBonus(ItemStack it) {
        return broken(it) ? 0 : stars(it) * ATK;
    }

    public static boolean broken(ItemStack it) {
        return !It.isAir(it) && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(BROKEN);
    }

    private static boolean weaponType(Material m, boolean graded) {
        String n = m.name();
        if (m == Material.BOW || m == Material.CROSSBOW || m == Material.TRIDENT || m == Material.MACE) return true;
        if (graded) return n.endsWith("_SWORD") || n.endsWith("_AXE") || n.endsWith("_HOE");   // 파괴의 낫 = 괭이
        return (n.startsWith("DIAMOND_") || n.startsWith("NETHERITE_")) && (n.endsWith("_SWORD") || n.endsWith("_AXE"));
    }

    private static boolean armorType(Material m, boolean graded) {
        String n = m.name();
        boolean piece = n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS");
        return piece && (graded || n.startsWith("DIAMOND_") || n.startsWith("NETHERITE_"));
    }

    /** 설명의 "등급 : X" 글자 (없으면 null) */
    static String grade(ItemStack it) {
        if (!it.hasItemMeta() || it.getItemMeta().lore() == null) return null;
        for (Component c : it.getItemMeta().lore()) {
            String s = Msg.plain(c);
            int i = s.indexOf("등급 : ");
            if (i >= 0) return s.substring(i + 5).trim();
        }
        return null;
    }

    /** 강화할 수 없으면 이유, 되면 null */
    /** 강화할 수 있는 등급: Epic · Legendary · 스페셜 테마 상자(혼돈 · 대자연) */
    private static final java.util.Set<String> GRADES = java.util.Set.of("Epic", "Legendary", "Catastrophe of Chaos", "The Echoes of Nature", "Glacier Storm", "Dragon Ascendant");

    public static String deny(ItemStack it) {
        if (It.isAir(it)) return "강화할 장비를 손에 들고 사용하세요.";
        String g = grade(it);
        boolean graded = g != null;
        if (graded && !GRADES.contains(g)) return "시즌 한정 · 특수 등급 장비는 강화할 수 없습니다.";
        if (!weaponType(it.getType(), graded) && !armorType(it.getType(), graded))
            return graded ? "무기와 방어구만 강화할 수 있습니다." : "다이아 · 네더라이트 무기와 방어구, Epic · Legendary 장비만 강화할 수 있습니다.";
        if (it.getAmount() != 1) return "장비는 1개씩만 강화할 수 있습니다.";
        return null;
    }

    /* ======================= 설명 · 능력치 ======================= */

    /** 원래 설명(base)에 스타포스 줄을 붙여 돌려줌. 강화한 적 없는 장비는 그대로 */
    public static List<Component> decorate(ItemMeta m, ItemStack type, List<Component> base) {
        PersistentDataContainer pdc = m.getPersistentDataContainer();
        List<Component> out = strip(base);
        List<Component> pot = PotentialModule.lore(m, type, arrow(out));
        if (!pdc.has(STAR) && pot.isEmpty()) return out;
        int n = pdc.getOrDefault(STAR, PersistentDataType.INTEGER, 0);
        boolean br = pdc.has(BROKEN);
        List<Component> head = br ? Msg.lore("&8&l[파괴된 장비] &7/강화 에서 &e★12&7로 복구할 수 있습니다") : new ArrayList<>();
        head.addAll(out);
        boolean weapon = !armorType(type.getType(), true);
        String a = arrow(out);
        String[] stat = br ? new String[]{tier(n, br), a + "&8파괴되어 보너스가 적용되지 않습니다"}
                : weapon ? new String[]{tier(n, br), a + "&7공격력 &f+" + fmt(n * ATK)}
                : new String[]{tier(n, br), a + "&7방어 &f+" + fmt(n * DEF), a + "&7방어 강도 &f+" + fmt(n * DEF)};
        List<Component> keep = pullKeep(head);
        List<Component> res = pdc.has(STAR) ? Msg.append(head, stat) : Msg.append(head);
        if (!pot.isEmpty()) {   // 잠재능력은 스타포스 블록 아래
            if (!res.isEmpty()) res.add(Msg.item(""));
            res.addAll(pot);
        }
        if (head.isEmpty()) res.add(0, Msg.item(""));   // 설명 없는 일반 장비: 마법부여 줄과 한 줄 띄움
        if (!keep.isEmpty()) {   // 시즌 유지 · 드롭 방지 안내는 스타포스 줄 아래 맨 끝으로
            res.add(Msg.item(""));
            res.addAll(keep);
        }
        return res;
    }

    /** 아이템 특성란 첫 ">>" 화살표와 같은 색 (없으면 회색) */
    static String arrow(List<Component> lines) {
        for (Component c : lines) {
            if (!Msg.plain(c).startsWith(">>")) continue;
            net.kyori.adventure.text.format.TextColor col = arrowColor(c, null);
            if (col != null) return "<color:" + col.asHexString() + "><b>>></b></color> ";
        }
        return "&8&l>> ";
    }

    private static net.kyori.adventure.text.format.TextColor arrowColor(Component c, net.kyori.adventure.text.format.TextColor inherited) {
        net.kyori.adventure.text.format.TextColor col = c.color() != null ? c.color() : inherited;
        if (c instanceof net.kyori.adventure.text.TextComponent t && t.content().contains(">")) return col;
        if (c instanceof net.kyori.adventure.text.TextComponent t && !t.content().isBlank()) return null;   // 화살표 앞에 다른 글자
        for (Component ch : c.children()) {
            if (Msg.plain(ch).isBlank()) continue;
            return arrowColor(ch, col);
        }
        return null;
    }

    /** 맨 아래로 옮기는 안내: "해당 아이템은 시즌이 지나도 유지됩니다." · "드롭 방지가 적용되며…". 등급 아래 설명 문장("…시즌이 지나도 아이템이 사라지지 않습니다.")은 제자리 */
    private static boolean keepLine(Component c) {
        String t = Msg.plain(c);
        return t.contains("시즌이 지나도 유지") || t.startsWith("드롭 방지가 적용되며");
    }

    /** 시즌 유지 · 드롭 방지 안내 줄(과 바로 위 빈 줄)을 빼서 돌려줌 */
    private static List<Component> pullKeep(List<Component> lines) {
        List<Component> keep = new ArrayList<>();
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (!keepLine(lines.get(i))) continue;
            keep.add(0, lines.remove(i));
            if (i > 0 && Msg.plain(lines.get(i - 1)).isBlank()) lines.remove(--i);
        }
        return keep;
    }

    /** 단계가 높을수록 눈에 띄는 색: 회색 → 흰색 → 하늘 → 초록 → 보라 → ★15 금빛 그라데이션 */
    static String tier(int n, boolean broken) {
        if (broken) return "&8&l스타포스 &8+" + n;
        if (n >= 15) return "<gradient:#FFE259:#FF7A00:#FF2D55><bold:true>스타포스 +" + n + "</gradient>";
        String c = n >= 12 ? "&d&l스타포스 &5+" : n >= 10 ? "&a&l스타포스 &2+" : n >= 5 ? "&b&l스타포스 &3+" : "&f&l스타포스 &7+";
        return c + n;
    }

    /** 예전에 이름 끝에 붙였던 " ★n" / " (+n)" 표시를 뗌. 강화 단계는 설명 마지막 줄에만 표시 */
    public static Component title(ItemMeta m, ItemStack it, Component base) {
        if (!m.getPersistentDataContainer().has(STAR)) return base;   // 크로노스의 칼날 (+n) 같은 다른 표시는 건드리지 않음
        if (base == null) {
            if (m.hasItemName() && !m.itemName().children().isEmpty()) m.itemName(null);   // 바닐라 장비에 붙였던 표시
            return null;
        }
        return untitle(base);
    }

    private static Component untitle(Component c) {
        var ch = c.children();
        if (!ch.isEmpty() && Msg.plain(ch.get(ch.size() - 1)).matches(" (★\\d+|\\(\\+\\d+\\))")) return c.children(ch.subList(0, ch.size() - 1));
        return c;
    }

    private static String fmt(double v) {
        return String.format("%.1f", v);
    }

    private static List<Component> strip(List<Component> base) {
        List<Component> out = base == null ? new ArrayList<>() : new ArrayList<>(base);
        if (!out.isEmpty()) {
            String first = Msg.plain(out.get(0));
            if (first.matches("^[★☆ ]+$") || first.startsWith("[파괴된 장비]")) out.remove(0);
        }
        for (int i = 0; i < out.size(); i++) {   // 스타포스 · 잠재능력 블록 중 먼저 나오는 줄부터 끝까지
            String pl = Msg.plain(out.get(i));
            if (pl.startsWith("스타포스 +") || pl.startsWith("잠재능력 [")) {
                int from = i > 0 && Msg.plain(out.get(i - 1)).isBlank() ? i - 1 : i;
                List<Component> tail = out.subList(from, out.size());
                List<Component> keep = tail.stream().filter(StarforceModule::keepLine).toList();   // 아래로 옮겨 둔 시즌 유지 안내는 살림
                tail.clear();
                if (!keep.isEmpty()) {
                    out.add(Msg.item(""));
                    out.addAll(keep);
                }
                break;
            }
        }
        return out;
    }

    /** 단계 · 파괴 · 연속 하락을 저장하고 설명 · 능력치를 다시 붙임 */
    static void write(ItemStack it, int n, boolean br, int drops) {
        ItemMeta m = it.getItemMeta();
        PersistentDataContainer pdc = m.getPersistentDataContainer();
        pdc.set(STAR, PersistentDataType.INTEGER, n);
        pdc.set(DROPS, PersistentDataType.INTEGER, drops);
        if (br) pdc.set(BROKEN, PersistentDataType.BYTE, (byte) 1);
        else pdc.remove(BROKEN);
        boolean armor = armorType(it.getType(), true);
        ensureDefaults(m, it);
        for (Attribute a : List.of(Attribute.ATTACK_DAMAGE, Attribute.ARMOR, Attribute.ARMOR_TOUGHNESS)) {
            var old = m.getAttributeModifiers(a);
            if (old != null) for (AttributeModifier am : List.copyOf(old)) if (am.getKey().equals(MOD) || am.getKey().equals(MOD_T)) m.removeAttributeModifier(a, am);
        }
        if (!br && n > 0) {
            if (armor) {
                EquipmentSlotGroup g = EquipmentSlotGroup.ARMOR;   // 방어구는 자기 칸에만 입혀지므로 ARMOR 그룹이면 충분
                m.addAttributeModifier(Attribute.ARMOR, new AttributeModifier(MOD, n * DEF, AttributeModifier.Operation.ADD_NUMBER, g));
                m.addAttributeModifier(Attribute.ARMOR_TOUGHNESS, new AttributeModifier(MOD_T, n * DEF, AttributeModifier.Operation.ADD_NUMBER, g));
            } else {
                m.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(MOD, n * ATK, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
            }
        }
        m.lore(decorate(m, it, m.lore()));
        Component t = title(m, it, m.displayName());
        if (t != null) m.displayName(t);
        it.setItemMeta(m);
    }

    /** 직접 붙인 능력치가 하나라도 생기면 바닐라 기본값이 사라지므로 먼저 옮겨 둠 (스타포스 · 잠재능력) */
    static void ensureDefaults(ItemMeta m, ItemStack it) {
        if (m.hasAttributeModifiers()) return;
        try {
            m.setAttributeModifiers(it.getType().getDefaultAttributeModifiers());
        } catch (RuntimeException testServer) {
            // shortcut: 테스트용 가짜 서버는 기본값을 모름. 실제 Paper 에서는 항상 읽힘
        }
    }

    /* ======================= 강화 창 ======================= */

    private int stones(Player p) {
        int n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (Items.isEnhanceStone(it)) n += it.getAmount();
        return n;
    }

    private void takeStones(Player p, int need) {
        ItemStack[] inv = p.getInventory().getStorageContents();
        for (int i = 0; i < inv.length && need > 0; i++) {
            if (!Items.isEnhanceStone(inv[i])) continue;
            int t = Math.min(need, inv[i].getAmount());
            inv[i].setAmount(inv[i].getAmount() - t);
            need -= t;
        }
        p.getInventory().setStorageContents(inv);
    }

    private long restoreCost() {
        return plugin.getConfig().getLong("starforce.restore-cost", 300_000);
    }

    public void open(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        String why = deny(hand);
        Gui g = new Gui(5, "&8&l스타포스 강화");
        g.border();
        for (int s : new int[]{19, 21, 23, 25}) g.set(s, It.pane(Material.YELLOW_STAINED_GLASS_PANE, " "));
        if (why != null) {
            g.set(20, It.of(Material.BARRIER).name("&c강화할 수 없습니다").lore("", "&7" + why).build());
        } else {
            g.set(20, hand.clone());
            int n = stars(hand);
            boolean br = broken(hand);
            It info = It.of(Material.NETHER_STAR).name("&e&l★ 스타포스 강화");
            It btn = It.of(Material.ANVIL).ench(org.bukkit.enchantments.Enchantment.UNBREAKING, 1).hide();
            if (br) {
                info.lore("&8&l[파괴된 장비]", "", "&7복구하면 &e★12&7가 됩니다.", "", "&7필요 비용 : &f" + Msg.num(restoreCost()) + "원");
                btn.name("&e&l복구하기").lore("", "&e» 좌클릭 &f" + Msg.num(restoreCost()) + "원으로 ★12 복구");
            } else if (n >= MAX) {
                info.lore("&7현재 &e★" + n, "", "&6최대 단계입니다.");
                btn.name("&7최대 단계");
            } else {
                int[] r = TABLE[n], o = odds(hand, n);
                boolean chance = data(hand) >= 2;
                int pity = pity(hand), hot = hot(), ceil = ceiling();
                String extra = chance ? " &6(찬스 타임)" : ceil > 0 && fails(hand) >= ceil ? " &6(천장)" : pity + hot == 0 ? "" : " &8(기본 " + r[0] + "%" + (pity > 0 ? " &e+실패 누적 " + pity + "%" : "") + (hot > 0 ? " &6+🔥핫타임 " + hot + "%" : "") + "&8)";
                info.lore("&7현재 &e★" + n + " &7→ 다음 &e★" + (n + 1), "",
                        "&7성공 확률 : &a" + (chance ? 100 : o[0]) + "%" + extra,
                        "&7실패 시 : " + (n >= 10 ? "&c1성 하락" : "&f단계 유지"),
                        "&7파괴 확률 : " + (o[1] > 0 && !chance ? "&4" + o[1] + "%" : "&80%"),
                        "&7실패 누적 : &f" + fails(hand) + (ceil > 0 ? " / " + ceil : "") + "회 &8(실패할 때마다 성공 +" + plugin.getConfig().getInt("starforce.fail-bonus", 2) + "%, 최대 +" + plugin.getConfig().getInt("starforce.fail-bonus-max", 20) + "%" + (ceil > 0 ? ", " + ceil + "회면 100%" : "") + ")", "",
                        "&7필요 비용 : &f" + Msg.num(money(hand, n)) + "원",
                        "&7필요 강화석 : &d" + stoneCost(hand, n) + "개 &8(보유 " + stones(p) + "개)");
                btn.name("&e&l★ 강화하기").lore("", "&e» 좌클릭 &f강화하기");
            }
            g.set(22, info.build());
            g.set(24, btn.build(), e -> {
                if (!e.isLeftClick()) return;
                enhance(p);
                later(1, () -> open(p));
            });
        }
        g.set(36, It.of(Material.GRINDSTONE).name("&c&l장비 분해").lore("", "&7안 쓰는 장비를 &b강화석 조각&7으로 바꿉니다.", "&8━━━━━━━━━━━━━━", "&e» 좌클릭 &f분해 창 열기").build(),
                e -> later(1, () -> dismantleGui(p, false)));
        g.set(38, It.of(Material.AMETHYST_SHARD).name("&d강화석").lore("", "&7보유 : &d" + stones(p) + "개", "&8몹 사냥으로 얻을 수 있습니다.").build());
        g.set(40, It.of(Material.EMERALD).name("&a보유 돈").lore("", "&f" + Msg.num(data(p).money) + "원").build());
        List<String> table = new ArrayList<>(List.of("", "&7단계 &8| &7성공 &8| &7파괴 &8| &7비용"));
        for (int i = 0; i < MAX; i++)
            table.add("&e★" + i + "→" + (i + 1) + " &8| &a" + TABLE[i][0] + "% &8| " + (TABLE[i][1] > 0 ? "&4" + TABLE[i][1] + "%" : "&8-") + " &8| &f" + Msg.num(money(hand, i)) + "원" + (stoneCost(hand, i) > 0 ? " &d+" + stoneCost(hand, i) : ""));
        table.addAll(List.of("", "&7★10 이상은 실패하면 &c1성 하락&7합니다.", "&7파괴된 장비는 사라지지 않고, 돈을 내면 &e★12&7로 복구됩니다.", "&62번 연속 하락하면 다음 강화는 100% 성공합니다.",
                "&e실패 · 파괴할 때마다 다음 성공 확률이 올라갑니다.", "&e실패가 " + ceiling() + "번 쌓이면 다음 강화는 100% 성공(천장)합니다.", "&8실패 누적은 찬스 타임이 아닌 성공을 해야 초기화됩니다.", "&6핫타임에는 성공 확률이 더 올라갑니다."));
        g.set(42, It.of(Material.BOOK).name("&f확률표").lore(table.toArray(new String[0])).build());
        g.open(p);
    }

    /** 실패 누적 횟수: 유지 · 하락 · 파괴 때 +1, 찬스 타임이 아닌 성공 때만 0 */
    public static int fails(ItemStack it) {
        return It.isAir(it) || !it.hasItemMeta() ? 0 : it.getItemMeta().getPersistentDataContainer().getOrDefault(FAILS, PersistentDataType.INTEGER, 0);
    }

    private static void setFails(ItemStack it, int n) {
        ItemMeta m = it.getItemMeta();
        if (n > 0) m.getPersistentDataContainer().set(FAILS, PersistentDataType.INTEGER, n);
        else m.getPersistentDataContainer().remove(FAILS);
        it.setItemMeta(m);
    }

    /** 실패 누적 보너스 %p: 실패 1번마다 +starforce.fail-bonus (기본 2), 최대 starforce.fail-bonus-max (기본 20) */
    int pity(ItemStack it) {
        var c = plugin.getConfig();
        return Math.min(c.getInt("starforce.fail-bonus-max", 20), fails(it) * c.getInt("starforce.fail-bonus", 2));
    }

    /** 천장: 실패 누적이 이 횟수 이상이면 다음 강화 100% 성공 (0 이면 끔) */
    int ceiling() {
        return plugin.getConfig().getInt("starforce.ceiling", 15);
    }

    /** 핫타임 스타포스 보너스 %p (핫타임이 아니거나 꺼져 있으면 0) */
    int hot() {
        HotTimeModule ht = plugin.module(HotTimeModule.class);
        return ht == null || !ht.active() || !plugin.getConfig().getBoolean("hot-time.boost.starforce", true) ? 0 : plugin.getConfig().getInt("hot-time.starforce-bonus", 10);
    }

    /** {성공 %, 파괴 %}: 기본 + 실패 누적 + 핫타임 (최대 100), 파괴는 남은 칸 안에서 */
    public int[] odds(ItemStack it, int n) {
        int ceil = ceiling();
        int succ = ceil > 0 && fails(it) >= ceil ? 100 : Math.min(100, TABLE[n][0] + pity(it) + hot());
        return new int[]{succ, Math.min(TABLE[n][1], 100 - succ)};
    }

    private static int data(ItemStack it) {
        return it.hasItemMeta() ? it.getItemMeta().getPersistentDataContainer().getOrDefault(DROPS, PersistentDataType.INTEGER, 0) : 0;
    }

    /** 손에 든 장비 강화 (또는 파괴된 장비 복구) */
    void enhance(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        String why = deny(hand);
        if (why != null) {
            Msg.send(p, TAG + "&c" + why);
            Gui.denySound(p);
            return;
        }
        EconomyModule eco = plugin.module(EconomyModule.class);
        int n = stars(hand);
        if (broken(hand)) {
            if (!eco.take(p, restoreCost(), false, "스타포스 복구")) {
                Msg.send(p, TAG + "&c돈이 부족합니다.");
                Gui.denySound(p);
                return;
            }
            write(hand, 12, false, 0);
            p.getInventory().setItemInMainHand(hand);
            Msg.send(p, TAG + "&a장비를 &e★12&a로 복구했습니다.");
            Msg.sound(p, "block.anvil.use", 0.8f, 1.2f);
            return;
        }
        if (n >= MAX) {
            Msg.send(p, TAG + "&7이미 최대 단계입니다.");
            return;
        }
        long cost = money(hand, n);
        int need = stoneCost(hand, n);
        if (stones(p) < need) {
            Msg.send(p, TAG + "&c강화석이 부족합니다. &7(" + stones(p) + " / " + need + "개)");
            Gui.denySound(p);
            return;
        }
        if (!eco.take(p, cost, false, "스타포스 강화 ★" + n)) {
            Msg.send(p, TAG + "&c돈이 부족합니다. &7(" + Msg.num(cost) + "원 필요)");
            Gui.denySound(p);
            return;
        }
        takeStones(p, need);
        int drops = data(hand), fails = fails(hand);
        int[] o = odds(hand, n);
        double x = roll.getAsDouble() * 100;
        if (drops >= 2 || x < o[0]) {
            if (drops < 2) setFails(hand, 0);   // 찬스 타임 성공은 원래 자리 회복일 뿐이라 누적 유지
            write(hand, n + 1, false, 0);
            Msg.send(p, TAG + "&a강화 성공! &e★" + (n + 1) + (drops >= 2 ? " &6(찬스 타임)" : ""));
            Msg.sound(p, "block.anvil.use", 0.8f, 1.4f);
            Msg.sound(p, "entity.player.levelup", 0.6f, 1.6f);
        } else if (x < o[0] + o[1]) {
            setFails(hand, fails + 1);
            write(hand, n, true, 0);
            Msg.send(p, TAG + "&4장비가 파괴되었습니다... &7(/강화 에서 ★12로 복구할 수 있습니다)");
            Msg.sound(p, "entity.item.break", 1f, 0.6f);
            if (n >= 12) Msg.broadcast(TAG + "&f" + p.getName() + "&7님의 &e★" + n + " &7장비가 파괴되었습니다.");
        } else if (n >= 10) {
            setFails(hand, fails + 1);
            write(hand, n - 1, false, drops + 1);
            Msg.send(p, TAG + "&c강화 실패, 1성 하락 &e★" + (n - 1) + (drops + 1 >= 2 ? " &6다음 강화는 찬스 타임!" : ""));
            Msg.sound(p, "block.anvil.land", 0.6f, 0.8f);
        } else {
            setFails(hand, fails + 1);
            write(hand, n, false, drops);
            Msg.send(p, TAG + "&7강화 실패, 단계가 유지됩니다. &e★" + n);
            Msg.sound(p, "block.anvil.land", 0.6f, 1f);
        }
        p.getInventory().setItemInMainHand(hand);
        if (n + 1 >= 12 && stars(hand) == n + 1) Msg.broadcast(TAG + "&f" + p.getName() + "&7님이 &e★" + (n + 1) + " &7강화에 성공했습니다!");
    }

    /* ======================= 장비 분해 (/분해) ======================= */

    /** 분해할 수 없으면 이유, 되면 null. 강화할 수 있는 장비 중 시즌 유지 · 드롭 방지 · 트로피는 제외 */
    public static String dismantleDeny(ItemStack it) {
        String why = deny(it);
        if (why != null) return why.replace("강화", "분해");
        if (Items.isSeasonKeep(it) || WeaponModule.isKeepOnDeath(it) || Items.isTrophy(it)) return "시즌 유지 · 드롭 방지 장비는 분해할 수 없습니다.";
        return null;
    }

    /** 분해하면 얻는 강화석 조각 수 (config dismantle.*) */
    public int shards(ItemStack it) {
        var c = plugin.getConfig();
        String g = grade(it);
        String n = it.getType().name();
        int base = g == null ? (n.startsWith("NETHERITE_") || it.getType() == Material.MACE || it.getType() == Material.TRIDENT ? c.getInt("dismantle.netherite", 2) : c.getInt("dismantle.diamond", 1))
                : g.equals("Epic") ? c.getInt("dismantle.epic", 4) : g.equals("Legendary") ? c.getInt("dismantle.legendary", 9) : c.getInt("dismantle.special", 18);
        return base + (broken(it) ? 0 : stars(it) * c.getInt("dismantle.per-star", 1));
    }

    /** armed: 한 번 누른 상태 (한 번 더 누르면 분해) */
    void dismantleGui(Player p, boolean armed) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        String why = dismantleDeny(hand);
        Gui g = new Gui(3, "&8&l장비 분해");
        g.border();
        if (why != null) {
            g.set(11, It.of(Material.BARRIER).name("&c분해할 수 없습니다").lore("", "&7" + why, "", "&8분해할 장비를 손에 들고 /분해").build());
        } else {
            int n = shards(hand);
            ItemStack snap = hand.clone();
            g.set(11, snap.clone());
            g.set(13, It.of(Material.PRISMARINE_SHARD).name("&b&l얻는 재료").lore("", "&b강화석 조각 &f" + n + "개", "&89개 = 강화석 1개",
                    "", "&7기본 : 다이아 1 · 네더라이트 2 · Epic 4 · Legendary 9 · 스페셜 18", "&7강화 단계 ★1마다 +1").build());
            It btn = armed ? It.of(Material.RED_CONCRETE).name("&4&l정말 분해할까요?").lore("", "&c장비와 강화 단계가 사라지고 되돌릴 수 없습니다.", "&8━━━━━━━━━━━━━━", "&c» 좌클릭 &f분해하기")
                    : It.of(Material.GRINDSTONE).name("&c&l분해하기").lore("", "&7손에 든 장비를 분해합니다.", "&8━━━━━━━━━━━━━━", "&e» 좌클릭 &f확인");
            g.set(15, btn.build(), e -> {
                if (!e.isLeftClick()) return;
                if (!armed) {
                    Msg.sound(p, "ui.button.click", 0.6f, 1f);
                    later(1, () -> dismantleGui(p, true));
                    return;
                }
                if (!snap.isSimilar(p.getInventory().getItemInMainHand())) {   // 창을 연 뒤 손 아이템이 바뀜
                    Gui.denySound(p);
                    later(1, () -> dismantleGui(p, false));
                    return;
                }
                dismantle(p);
                later(1, () -> dismantleGui(p, false));
            });
        }
        int have = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (Items.isStoneShard(it)) have += it.getAmount();
        JobModule job = plugin.module(JobModule.class);
        g.set(22, It.of(Material.AMETHYST_SHARD).name("&d&l조각 → 강화석 교환").lore("", "&7보유 조각 : &b" + have + "개", "&7조각 9개마다 강화석 1개", "&8━━━━━━━━━━━━━━", "&e» 좌클릭 &f모두 교환").build(), e -> {
            int got = job == null ? 0 : job.exchange(p);
            Msg.send(p, got > 0 ? TAG + "&a강화석 &d" + got + "개&a로 바꿨습니다." : TAG + "&c조각이 9개 이상 있어야 합니다.");
            if (got == 0) Gui.denySound(p);
            later(1, () -> dismantleGui(p, false));
        });
        g.open(p);
    }

    /** 손에 든 장비 분해. 얻은 조각 수 (분해 못 하면 0) */
    int dismantle(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        String why = dismantleDeny(hand);
        if (why != null) {
            Msg.send(p, TAG + "&c" + why);
            Gui.denySound(p);
            return 0;
        }
        int n = shards(hand);
        p.getInventory().setItemInMainHand(null);
        It.give(p, Items.stoneShard(), n);
        Msg.send(p, TAG + "&7장비를 분해해 &b강화석 조각 " + n + "개&7를 얻었습니다.");
        Msg.sound(p, "block.grindstone.use", 0.8f, 1f);
        return n;
    }

    /* ======================= 활 · 석궁 · 삼지창 투사체 ======================= */

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        int n = broken(e.getBow()) ? 0 : stars(e.getBow());
        if (n > 0) e.getProjectile().getPersistentDataContainer().set(STAR, PersistentDataType.INTEGER, n);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onProjectileHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Projectile pr)) return;
        int n = pr.getPersistentDataContainer().getOrDefault(STAR, PersistentDataType.INTEGER, 0);
        if (n == 0 && pr instanceof Trident t && !broken(t.getItemStack())) n = stars(t.getItemStack());
        if (n > 0 && pr instanceof AbstractArrow) e.setDamage(e.getDamage() + n * ATK);
    }

    /* ======================= 강화석 드롭 ======================= */

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        if (e.getEntity().getKiller() == null || !(e.getEntity() instanceof org.bukkit.entity.Enemy)) return;
        if (roll.getAsDouble() < plugin.getConfig().getDouble("starforce.stone-drop-chance", 0.03)) e.getDrops().add(Items.enhanceStone());
    }
}
