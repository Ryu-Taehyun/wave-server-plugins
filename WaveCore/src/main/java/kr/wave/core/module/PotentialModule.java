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
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * 잠재능력 (/잠재능력, /큐브): 잠재능력 큐브 1개로 손에 든 장비의 추가 능력 줄을 다시 뽑음.
 * 등급 레어(1줄) → 에픽(2줄) → 유니크(3줄) → 레전더리(3줄, 수치 최고). 큐브를 쓸 때마다 확률로 등급이 오름 (내려가지 않음).
 * 능력치는 바닐라 속성으로만 붙음 (무기: 공격력 · 공격 속도, 방어구: 방어 · 방어 강도 · 밀치기 저항).
 * 대상은 스타포스로 강화할 수 있는 장비와 같음. 설명 줄은 StarforceModule.decorate 가 PDC 값으로 그림.
 */
public class PotentialModule extends Module {

    public static final NamespacedKey KEY = new NamespacedKey("wavecore", "potential");
    static final String[] TIERS = {"레어", "에픽", "유니크", "레전더리"};
    static final String[] COLORS = {"#55FFFF", "#7CFF5B", "#D17BFF", "#FFC23D"};
    /** 레전더리는 스타포스 ★15 와 같은 금빛 그라데이션 */
    static final String LEGEND = "#FFE259:#FF7A00:#FF2D55";

    static String tierName(int t) {
        return t == 3 ? "<gradient:" + LEGEND + "><bold:true>" + TIERS[t] + "</gradient>" : "<color:" + COLORS[t] + "><b>" + TIERS[t] + "</b></color>";
    }
    /** 큐브 1개당 다음 등급으로 오를 확률 (레어→에픽, 에픽→유니크, 유니크→레전더리) */
    static final double[] UP = {0.10, 0.04, 0.015};
    static final String TAG = "<gradient:#C77DFF:#7B2CBF><b>[◆ 잠재능력]</b></gradient> ";

    /** 능력 종류: 이름, 속성, 백분율인지, 등급별 수치 */
    record Stat(String id, String name, Attribute attr, boolean pct, double[] v) {
    }

    static final List<Stat> WEAPON = List.of(
            new Stat("atk", "공격력", Attribute.ATTACK_DAMAGE, false, new double[]{0.5, 1.0, 1.5, 2.5}),
            new Stat("aspd", "공격 속도", Attribute.ATTACK_SPEED, true, new double[]{0.03, 0.05, 0.08, 0.12}));
    static final List<Stat> ARMOR = List.of(
            new Stat("def", "방어", Attribute.ARMOR, false, new double[]{0.5, 1.0, 1.5, 2.0}),
            new Stat("tough", "방어 강도", Attribute.ARMOR_TOUGHNESS, false, new double[]{0.5, 1.0, 1.5, 2.0}),
            new Stat("kb", "밀치기 저항", Attribute.KNOCKBACK_RESISTANCE, true, new double[]{0.02, 0.04, 0.06, 0.10}));

    public java.util.function.DoubleSupplier roll = Math::random;

    public PotentialModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("잠재능력", null, (s, l, a) -> {
            if (s instanceof Player p) open(p);
        }, "큐브", "potential");
        cmd("잠재능력설정", ADMIN, (s, l, a) -> {
            if (!(s instanceof Player p)) return;
            ItemStack hand = p.getInventory().getItemInMainHand();
            int t = a.length == 0 ? -2 : a[0].equals("없음") ? -1 : List.of(TIERS).indexOf(a[0]);
            if (t < -1) { Msg.send(p, TAG + "&c/잠재능력설정 <레어|에픽|유니크|레전더리|없음>"); return; }
            String why = StarforceModule.deny(hand);
            if (why != null) { Msg.send(p, TAG + "&c" + why); return; }
            List<String> ids = new ArrayList<>();
            List<Stat> pool = armor(hand) ? ARMOR : WEAPON;
            for (int i = 0; t >= 0 && i < Math.min(t + 1, pool.size()); i++) ids.add(pool.get(i).id);   // 등급 최대 줄 수만큼 위에서부터
            write(hand, t, ids);
            p.getInventory().setItemInMainHand(hand);
            Msg.send(p, TAG + (t < 0 ? "&7잠재능력을 지웠습니다." : "&a잠재능력을 " + tierName(t) + "&a로 설정했습니다."));
        }, (s, a) -> a.length == 1 ? List.of("레어", "에픽", "유니크", "레전더리", "없음") : List.of(), "potset");
    }

    /* ======================= 데이터 ======================= */

    static boolean armor(ItemStack it) {
        String n = it.getType().name();
        return n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS");
    }

    /** 저장 형식 "등급;id;id;id" (없으면 null) */
    static String raw(PersistentDataContainer pdc) {
        return pdc.get(KEY, PersistentDataType.STRING);
    }

    /** 등급 (없으면 -1) */
    public static int tier(ItemStack it) {
        if (It.isAir(it) || !it.hasItemMeta()) return -1;
        String r = raw(it.getItemMeta().getPersistentDataContainer());
        return r == null ? -1 : Integer.parseInt(r.split(";")[0]);
    }

    private static Stat stat(boolean armor, String id) {
        for (Stat s : armor ? ARMOR : WEAPON) if (s.id.equals(id)) return s;
        return null;
    }

    private static String value(Stat s, int tier) {
        double v = s.v[tier];
        return s.pct ? "+" + Math.round(v * 100) + "%" : "+" + (v == Math.floor(v) ? String.valueOf((long) v) : String.valueOf(v));
    }

    /** 설명에 붙일 잠재능력 줄 (없으면 빈 목록). 첫 줄 "잠재능력 [등급]" 으로 StarforceModule.strip 이 찾아 지움 */
    /** arrow: 특성 설명 첫 ">>" 와 같은 색 화살표 (StarforceModule.arrow) */
    public static List<Component> lore(ItemMeta m, ItemStack type, String arrow) {
        List<String> l = lines(m, type, arrow);
        return l.isEmpty() ? List.of() : Msg.lore(l.toArray(new String[0]));
    }

    static List<String> lines(ItemMeta m, ItemStack type, String arrow) {
        String r = raw(m.getPersistentDataContainer());
        if (r == null) return List.of();
        String[] p = r.split(";");
        int t = Integer.parseInt(p[0]);
        List<String> lines = new ArrayList<>();
        lines.add(t == 3 ? "<gradient:" + LEGEND + "><bold:true>잠재능력 [" + TIERS[t] + "]</gradient>" : "<color:" + COLORS[t] + "><b>잠재능력</b> [" + TIERS[t] + "]</color>");
        for (int i = 1; i < p.length; i++) {
            Stat s = stat(armor(type), p[i]);
            if (s != null) lines.add(arrow + "&7" + s.name + " &f" + value(s, t));
        }
        return lines;
    }

    /** 새 잠재능력을 저장하고 속성을 다시 붙임 */
    static void write(ItemStack it, int tier, List<String> ids) {
        ItemMeta m = it.getItemMeta();
        boolean ar = armor(it);
        StarforceModule.ensureDefaults(m, it);
        // 예전에 있던 능력(최대 체력 · 이동 속도)까지 모든 속성에서 잠재능력 키를 지움
        for (Attribute a : List.of(Attribute.ATTACK_DAMAGE, Attribute.ATTACK_SPEED, Attribute.MOVEMENT_SPEED, Attribute.MAX_HEALTH,
                Attribute.ARMOR, Attribute.ARMOR_TOUGHNESS, Attribute.KNOCKBACK_RESISTANCE)) {
            var old = m.getAttributeModifiers(a);
            if (old != null) for (AttributeModifier am : List.copyOf(old)) if (am.getKey().getKey().startsWith("pot_")) m.removeAttributeModifier(a, am);
        }
        EquipmentSlotGroup g = ar ? EquipmentSlotGroup.ARMOR : EquipmentSlotGroup.MAINHAND;
        for (int i = 0; i < ids.size(); i++) {
            Stat s = stat(ar, ids.get(i));
            m.addAttributeModifier(s.attr, new AttributeModifier(new NamespacedKey("wavecore", "pot_" + i), s.v[tier],
                    s.pct ? AttributeModifier.Operation.ADD_SCALAR : AttributeModifier.Operation.ADD_NUMBER, g));
        }
        if (tier < 0) m.getPersistentDataContainer().remove(KEY);
        else m.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, tier + ";" + String.join(";", ids));
        m.lore(StarforceModule.decorate(m, it, m.lore()));
        it.setItemMeta(m);
    }

    /** 큐브 1번: 등급이 오를 수 있고, 줄 수(등급+1, 최대 3)만큼 서로 다른 능력을 새로 뽑음 */
    int[] reroll(ItemStack it) {
        int t = Math.max(0, tier(it));
        boolean fresh = tier(it) < 0;
        if (!fresh && t < 3 && roll.getAsDouble() < UP[t]) t++;
        List<Stat> pool = new ArrayList<>(armor(it) ? ARMOR : WEAPON);
        List<String> ids = new ArrayList<>();
        int n = Math.min(Math.min(3, t + 1), pool.size());   // 무기는 능력이 2종이라 최대 2줄
        for (int i = 0; i < n; i++) ids.add(pool.remove((int) Math.min(pool.size() - 1, roll.getAsDouble() * pool.size())).id);
        int before = tier(it);
        write(it, t, ids);
        return new int[]{before, t};
    }

    /* ======================= 창 ======================= */

    private static int cubes(Player p) {
        int n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (Items.isCube(it)) n += it.getAmount();
        return n;
    }

    private static void takeCube(Player p) {
        ItemStack[] inv = p.getInventory().getStorageContents();
        for (int i = 0; i < inv.length; i++) {
            if (!Items.isCube(inv[i])) continue;
            inv[i] = inv[i].getAmount() == 1 ? null : inv[i].asQuantity(inv[i].getAmount() - 1);
            break;
        }
        p.getInventory().setStorageContents(inv);
    }

    public void open(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        String why = StarforceModule.deny(hand);
        Gui g = new Gui(4, "&8&l잠재능력");
        g.border();
        if (why != null) {
            g.set(11, It.of(Material.BARRIER).name("&c설정할 수 없습니다").lore("", "&7" + why.replace("강화", "설정")).build());
        } else {
            g.set(11, hand.clone());
            int t = tier(hand);
            List<String> info = new ArrayList<>(List.of("", t < 0 ? "&7아직 잠재능력이 없습니다." : "&7현재 등급 : " + tierName(t)));
            if (t >= 0) {
                List<String> l = lines(hand.getItemMeta(), hand, StarforceModule.arrow(hand.getItemMeta().lore() == null ? List.of() : hand.getItemMeta().lore()));
                info.addAll(l.subList(1, l.size()));
            }
            info.addAll(List.of("", "&7큐브를 쓰면 능력 줄을 &f새로 뽑습니다&7.", t < 0 ? "&7처음 쓰면 &b레어 &7등급 1줄이 붙습니다." : t < 3 ? "&7다음 등급으로 오를 확률 : &a" + pct(UP[t]) : "&a최고 등급입니다.",
                    "&8등급은 내려가지 않습니다. 레어 1줄 · 에픽 2줄 · 유니크 · 레전더리 3줄 (무기는 2줄)"));
            g.set(13, It.of(Material.ENCHANTED_BOOK).name("&d&l잠재능력 정보").lore(info.toArray(new String[0])).build());
            int have = cubes(p);
            g.set(15, It.of(have > 0 ? Material.ECHO_SHARD : Material.GRAY_DYE).name(have > 0 ? "&d&l큐브 사용" : "&7큐브가 없습니다")
                    .lore("", "&7보유 큐브 : &d" + have + "개", "&8━━━━━━━━━━━━━━", have > 0 ? "&e» 좌클릭 &f큐브 1개 사용" : "&8레이드 클리어 · 이벤트 보상으로 얻을 수 있습니다.").build(), e -> {
                if (!e.isLeftClick()) return;
                use(p);
                later(1, () -> open(p));
            });
        }
        g.set(31, It.of(Material.BOOK).name("&f능력 목록").lore("", "&7무기 : 공격력 · 공격 속도 &8(최대 2줄)", "&7방어구 : 방어 · 방어 강도 · 밀치기 저항",
                "", "&7등급 상승 확률 (큐브 1개)", "&b레어 &7→ &d에픽 &a" + pct(UP[0]), "&d에픽 &7→ &6유니크 &a" + pct(UP[1]), "&6유니크 &7→ &a레전더리 &a" + pct(UP[2])).build());
        g.open(p);
    }

    private static String pct(double v) {
        double x = v * 100;
        return (x == Math.floor(x) ? String.valueOf((long) x) : String.valueOf(x)) + "%";
    }

    /** 손에 든 장비에 큐브 1개 사용 */
    void use(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        String why = StarforceModule.deny(hand);
        if (why != null || cubes(p) == 0) {
            Msg.send(p, TAG + "&c" + (why != null ? why.replace("강화", "설정") : "잠재능력 큐브가 없습니다."));
            Gui.denySound(p);
            return;
        }
        takeCube(p);
        int[] r = reroll(hand);
        p.getInventory().setItemInMainHand(hand);
        String tn = tierName(r[1]);
        boolean up = r[0] >= 0 && r[1] > r[0];
        Msg.send(p, TAG + (up ? "&6&l등급 상승! " + tn : r[0] < 0 ? "&f잠재능력이 생겼습니다. " + tn : "&7능력을 다시 뽑았습니다. " + tn));
        Msg.sound(p, up ? "ui.toast.challenge_complete" : "block.enchantment_table.use", 0.7f, up ? 1.2f : 1f);
        if (up && r[1] == 3) Msg.broadcast(TAG + "&f" + p.getName() + "&7님의 장비가 " + tn + " &7잠재능력이 되었습니다!");
    }
}
