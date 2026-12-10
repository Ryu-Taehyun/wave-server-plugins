package kr.wave.core.module;

import kr.wave.core.Items;
import kr.wave.core.WaveCore;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** post.sk : 우편함 */
public class MailModule extends Module {

    public MailModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("메일", null, this::mailCmd, "mail");
        cmd("우편함", null, (s, l, a) -> {
            if (Cmd.isPlayer(s)) open((Player) s);
        });
        cmd("전체우편초기화", ADMIN, (s, l, a) -> {
            int n = plugin.store().forAll(d -> d.mailbox.clear());
            Msg.send(s, "&e[📬] &f모든 플레이어의 우편함 데이터가 성공적으로 초기화되었습니다. &7(" + n + "명)");
            Msg.broadcast("&e[📬] &f서버 관리자에 의해 전체 우편함 데이터가 초기화되었습니다.");
        });
    }

    /** 다른 기능(레벨업, 랭크 보상 등)에서 우편 보내기 */
    public void send(UUID to, ItemStack item) {
        if (It.isAir(item)) return;
        PlayerData d = plugin.store().get(to);
        d.mailbox.add(item.clone());
        plugin.store().saveAuto(d);
    }

    private void mailCmd(CommandSender s, String l, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        if (a.length >= 1 && a[0].equals("편지")) {
            letter(p, a);
            return;
        }
        if (a.length == 0 || !a[0].equals("보내기")) {
            Msg.send(p, "&e[📬] §f올바른 명령어: /메일 보내기 [닉네임] &7(손에 든 아이템) · /메일 편지 [닉네임] [내용]");
            return;
        }
        OfflinePlayer t = Cmd.offline(Cmd.arg(a, 1));
        if (t == null) {
            Msg.send(p, "&c[📬] 메일을 보낼 플레이어의 닉네임을 적어주세요. (/메일 보내기 [닉네임])");
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (It.isAir(hand)) {
            Msg.send(p, "&c[📬] §c보낼 아이템을 손에 들어주세요!");
            return;
        }
        String name = t.getName() == null ? a[1] : t.getName();
        sendHand(p, t, name, () -> deliver(p, t, name));
    }

    private static final long SEND_COOLDOWN = 15_000;
    private final java.util.Map<UUID, Long> sendAt = new java.util.HashMap<>();

    /**
     * 손에 든 아이템을 우편으로 보낼 때 공통 (/메일 보내기 · 친구 선물): 15초 쿨타임 → 희귀하면 고위험 조작 알림 창 → send 실행.
     * 경고 창을 띄웠으면 true (부른 쪽은 다른 창을 열지 말 것)
     */
    public boolean sendHand(Player p, OfflinePlayer t, String name, Runnable send) {
        if (Items.containsTrophy(p.getInventory().getItemInMainHand())) {
            blockTrophy(p, p.getInventory().getItemInMainHand().clone(), "전송 불가", "다른 플레이어에게 보낼 수 없습니다.");
            return true;
        }
        if (Items.containsGateway(p.getInventory().getItemInMainHand())) {
            Msg.send(p, "&c[📬] 엔드 게이트웨이는 다른 플레이어에게 보낼 수 없습니다.");
            Gui.denySound(p);
            return true;
        }
        long left = SEND_COOLDOWN - (System.currentTimeMillis() - sendAt.getOrDefault(p.getUniqueId(), 0L));
        if (left > 0) {
            Msg.send(p, "&c[📬] 아이템은 15초에 한 번 보낼 수 있습니다. &7(" + (left + 999) / 1000 + "초 남음)");
            return false;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        Runnable go = () -> {
            sendAt.put(p.getUniqueId(), System.currentTimeMillis());
            send.run();
        };
        if (!rare(hand)) {
            go.run();
            return false;
        }
        warnRare(p, t, name, hand.clone(), go);
        return true;
    }

    /** 손에 든 아이템을 실제로 보냄 */
    private void deliver(Player p, OfflinePlayer t, String name) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (It.isAir(hand)) return;
        send(t.getUniqueId(), hand);
        p.getInventory().setItemInMainHand(null);
        Msg.send(p, "&e[📬] §f" + name + "님에게 성공적으로 메일을 보냈습니다!");
        notifyArrived(t);
    }

    /** 희귀 아이템: Legendary 이상 등급(Epic · Upgrade 제외 전부) · 천공의 심판자 클레이모어 */
    public static boolean rare(ItemStack it) {
        if (It.isAir(it)) return false;
        if (Msg.name(it).contains("천공의 심판자 클레이모어")) return true;
        var lore = it.getItemMeta() == null ? null : it.getItemMeta().lore();
        if (lore == null) return false;
        for (var c : lore) {
            String l = Msg.plain(c).trim();
            if (!l.startsWith("등급 :")) continue;
            String g = l.substring(4).trim();
            if (!g.isEmpty() && !g.equals("Epic") && !g.equals("Upgrade")) return true;
        }
        return false;
    }

    /** 순위 트로피는 우편 · 친구 선물 · 경매 · 장터 모두 막힘 (막힌 이유를 창으로) */
    public static void blockTrophy(Player p, ItemStack item, String title, String why) {
        Gui g = new Gui(3, "&4&l✖ " + title);
        g.set(4, It.of(org.bukkit.Material.BARRIER).name("&c&l✖ " + title)
                .lore("&f순위 트로피는 " + why, "", "&7트로피는 순위를 달성한 주인만의 증표입니다.", "&8우편 · 친구 선물 · 경매 · 장터 모두 막혀 있습니다.").build());
        g.set(13, item);
        g.set(22, It.of(org.bukkit.Material.RED_CONCRETE).name("&c&l닫기").build(), e -> p.closeInventory());
        g.fill().open(p);
        Msg.sound(p, "entity.villager.no", 1f, 1f);
    }

    /** 고위험 조작 알림: 희귀 아이템을 보내기 전에 한 번 더 확인 */
    private void warnRare(Player p, OfflinePlayer t, String name, ItemStack item, Runnable go) {
        Gui g = new Gui(3, "&4&l⚠ 고위험 조작 알림");
        String nick = nickName(plugin.store().get(t.getUniqueId()).nickColor, Msg.esc(name), "&f");
        ItemStack warn = It.of(org.bukkit.Material.BARRIER).name("&c&l⚠ 고위험 조작 알림").build();
        var lore = new java.util.ArrayList<>(Msg.lore("&f희귀한 아이템을 다른 플레이어에게 보내려고 합니다.", "", "&7받는 사람 : " + nick));
        var im = item.getItemMeta();   // 아이템 이름 그대로 (색 · 그라데이션), 이름 없는 아이템은 기본 이름
        lore.add(Msg.item("&7보내는 아이템 : ").append(im != null && im.hasDisplayName() ? im.displayName()
                : net.kyori.adventure.text.Component.translatable(item.getType().translationKey(), net.kyori.adventure.text.format.NamedTextColor.WHITE)));
        lore.addAll(Msg.lore("", "&c보낸 아이템은 되돌릴 수 없습니다.", "&c거래 사기 · 계정 도용에 주의하세요."));
        var meta = warn.getItemMeta();
        meta.lore(lore);
        warn.setItemMeta(meta);
        g.set(4, warn);
        g.set(13, item);
        g.set(11, It.of(org.bukkit.Material.LIME_CONCRETE).name("&a&l보내기").lore("&7이 아이템을 " + nick + "&7님에게 보냅니다.").build(), e -> {
            p.closeInventory();
            if (!item.equals(p.getInventory().getItemInMainHand())) {   // 확인 창을 띄운 뒤 손의 아이템이 바뀜
                Msg.send(p, "&c[📬] 손에 든 아이템이 바뀌어 보내지 않았습니다. 다시 시도해 주세요.");
                return;
            }
            go.run();
        });
        g.set(15, It.of(org.bukkit.Material.RED_CONCRETE).name("&c&l취소").lore("&7보내지 않습니다.").build(), e -> {
            p.closeInventory();
            Msg.send(p, "&7[📬] 보내기를 취소했습니다.");
        });
        g.fill().open(p);
        Msg.sound(p, "block.note_block.bass", 1f, 0.5f);
    }

    private static final int LETTER_MAX = 200;
    private final java.util.Map<UUID, Long> letterAt = new java.util.HashMap<>();

    /** /메일 편지 <닉네임> <내용> : 글만 적은 편지(종이)를 우편함으로. 5초에 한 통 */
    private void letter(Player p, String[] a) {
        OfflinePlayer t = a.length >= 2 ? Cmd.offline(a[1]) : null;
        if (t == null || a.length < 3) {
            Msg.send(p, "&e[📬] §f/메일 편지 [닉네임] [내용]");
            return;
        }
        if (t.getUniqueId().equals(p.getUniqueId())) {
            Msg.send(p, "&c[📬] 자기 자신에게는 보낼 수 없습니다.");
            return;
        }
        long now = System.currentTimeMillis();
        if (now - letterAt.getOrDefault(p.getUniqueId(), 0L) < 5_000) {
            Msg.send(p, "&c[📬] 편지는 5초에 한 통만 보낼 수 있습니다.");
            return;
        }
        String text = String.join(" ", java.util.Arrays.copyOfRange(a, 2, a.length));
        if (text.length() > LETTER_MAX) {
            Msg.send(p, "&c[📬] 편지는 " + LETTER_MAX + "자까지 쓸 수 있습니다. &7(지금 " + text.length() + "자)");
            return;
        }
        letterAt.put(p.getUniqueId(), now);
        send(t.getUniqueId(), letterItem(p.getName(), text));
        Msg.send(p, "&e[📬] §f" + t.getName() + "님에게 편지를 보냈습니다!");
        notifyArrived(t);
    }

    /** 편지 아이템: 보낸 사람 · 날짜 · 내용(24자씩 줄바꿈) */
    public static ItemStack letterItem(String from, String text) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        lines.add("&7보낸 사람 : &f" + Msg.esc(from));
        lines.add("&7" + java.time.LocalDate.now());
        lines.add("");
        for (int i = 0; i < text.length(); i += 24) lines.add("&f" + Msg.esc(text.substring(i, Math.min(text.length(), i + 24))));
        return It.of(org.bukkit.Material.PAPER).name("&e&l[편지] &f" + Msg.esc(from)).lore(lines.toArray(new String[0])).build();
    }

    /** 우편이 도착했다고 알림 (접속 중일 때만) */
    private void notifyArrived(OfflinePlayer t) {
        if (t.getPlayer() != null) {
            Player r = t.getPlayer();
            Msg.send(r, "");
            Msg.send(r, "<gradient:#00FF1F:#00FF9B><bold:true>[Mail</gradient><gradient:#00FF9B:#00FF9B><bold:true>box]</gradient>");
            Msg.send(r, "<gradient:#00FF1F:#84FFCF>새로운 우편이 도착했습니다!</gradient>");
            Msg.send(r, "");
            sendOpenLink(r, "&e/우편함 &7을 입력하여 도착한 우편을 확인하세요.");
            Msg.send(r, "");
        }
    }

    private void sendOpenLink(Player r, String text) {
        r.sendMessage(Msg.c(text).clickEvent(ClickEvent.runCommand("/우편함")).hoverEvent(HoverEvent.showText(Msg.c("&a클릭하여 우편함 열기"))));
    }

    private static final int PER_PAGE = 45;

    private void open(Player p) {
        PlayerData d = data(p);
        if (d.mailbox.isEmpty()) {
            Msg.send(p, "&c[📬] §c도착한 메일이 없습니다.");
            return;
        }
        open(p, 1);
    }

    private void open(Player p, int page) {
        PlayerData d = data(p);
        int pages = Math.max(1, (d.mailbox.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.max(1, Math.min(page, pages));
        Gui g = new Gui(6, "&8&l내 우편함 &7(" + pg + "/" + pages + ")");
        int start = (pg - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < d.mailbox.size(); i++) {
            final ItemStack ref = d.mailbox.get(start + i);
            ItemStack shown = ref.clone();
            g.set(i, shown, e -> {
                // 같은 틱에 여러 칸을 누르면 번호가 밀리므로, 번호가 아니라 그 우편 자체를 찾음
                int idx = -1;
                for (int k = 0; k < d.mailbox.size(); k++) if (d.mailbox.get(k) == ref) idx = k;
                if (idx < 0) return;
                ItemStack item = ref;
                SeasonModule sm = plugin.module(SeasonModule.class);
                if (sm != null && sm.notYet(item)) {
                    Msg.send(p, "&c[📬] §c이 아이템은 " + sm.closedText(item) + "이라 아직 받을 수 없습니다. &7(우편함에 그대로 남습니다)");
                    Gui.denySound(p);
                    return;
                }
                if (!canHold(p, item)) {
                    Msg.send(p, "&c[📬] §c인벤토리에 공간이 부족합니다!");
                    Msg.sound(p, "entity.villager.no", 0.8f, 1f);
                    return;
                }
                d.mailbox.remove(idx);
                It.give(p, item);
                plugin.store().save(d);
                Msg.send(p, "&e[📬] §e아이템을 수령했습니다.");
                Msg.sound(p, "entity.experience_orb.pickup", 0.6f, 1.2f);
                if (d.mailbox.isEmpty()) p.closeInventory();
                else later(1, () -> open(p, pg));
            });
        }
        g.set(g.last() + 5, It.of(org.bukkit.Material.HOPPER).name("&a&l모두 수령").lore("&7인벤토리에 들어가는 만큼 모두 받습니다.").build(), e -> {
            int got = 0, held = 0;
            SeasonModule sm = plugin.module(SeasonModule.class);
            for (java.util.Iterator<ItemStack> it = d.mailbox.iterator(); it.hasNext(); ) {
                ItemStack m = it.next();
                if (sm != null && sm.notYet(m)) {   // 아직 열리지 않은 시즌 아이템은 남김
                    held++;
                    continue;
                }
                if (!canHold(p, m)) break;
                it.remove();
                It.give(p, m);
                got++;
            }
            plugin.store().save(d);
            if (got > 0) Msg.send(p, "&e[📬] §e아이템 " + got + "개를 수령했습니다.");
            if (held > 0) Msg.send(p, "&7[📬] 아직 열리지 않은 시즌 아이템 " + held + "개는 우편함에 남겨 두었습니다.");
            else if (got == 0) Msg.send(p, "&c[📬] §c인벤토리에 공간이 부족합니다!");
            Msg.sound(p, got > 0 ? "entity.experience_orb.pickup" : "entity.villager.no", 0.6f, 1.2f);
            if (d.mailbox.isEmpty()) p.closeInventory();
            else later(1, () -> open(p, 1));
        });
        g.pages(p, pg, pages, n -> later(1, () -> open(p, n)))
                .nav(p, () -> plugin.module(MenuModule.class).menu(p)).fill().open(p);
    }

    private static boolean canHold(Player p, ItemStack item) {
        if (It.freeSlots(p) > 0) return true;
        int room = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it != null && it.isSimilar(item)) room += it.getMaxStackSize() - it.getAmount();
        }
        return room >= item.getAmount();
    }

    // 접속 시 우편 안내는 CoreModule 의 환영 안내에 포함됨
}
