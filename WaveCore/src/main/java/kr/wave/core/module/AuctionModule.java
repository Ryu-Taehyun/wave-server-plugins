package kr.wave.core.module;

import kr.wave.core.WaveCore;
import kr.wave.core.data.GlobalData;
import kr.wave.core.data.PlayerData;
import kr.wave.core.util.Cmd;
import kr.wave.core.util.Dur;
import kr.wave.core.util.Gui;
import kr.wave.core.util.It;
import kr.wave.core.util.Msg;
import kr.wave.core.util.RankPerks;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 경매 (/경매): 기한 안에 가장 높게 부른 사람이 가져감. (고정 가격 판매는 /장터)
 * 입찰금은 부르는 순간 받아 두고, 더 높게 부른 사람이 나오면 바로 돌려줌. 끝나면 판매자는 수수료를 뗀 금액을 받고
 * 낙찰자는 아이템을 받음 (인벤토리가 가득하거나 오프라인이면 우편함). 입찰이 없으면 판매자 우편함으로 돌아감.
 * 마감 직전(anti-snipe-seconds) 입찰이 들어오면 그만큼 연장. 시간은 서버 재시작과 상관없이 global.yml 에 저장.
 */
public class AuctionModule extends Module {

    private static final String TAG = "<b><gradient:#FFB347:#FFCC33>[ 경매 ]</gradient></b> ";
    private static final int PER_PAGE = 36;

    public AuctionModule(WaveCore plugin) {
        super(plugin);
    }

    @Override
    public void enable() {
        cmd("경매", null, this::auctionCmd, "auction", "ah");
    }

    /** 메시지 안의 %item% 를 마우스를 올리면 정보가 보이는 아이템 이름으로 (이름이 없는 아이템도 클라이언트 언어로 나옴) */
    private void say(org.bukkit.command.CommandSender to, String s, ItemStack item) {
        if (to != null) to.sendMessage(Msg.withItem(s, item.displayName()));
    }

    private void sayAll(String s, ItemStack item) {
        Bukkit.broadcast(Msg.withItem(s, item.displayName()));
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("auction.enabled", true);
    }

    private long feePercent() {
        return Math.max(0, Math.min(50, plugin.getConfig().getLong("auction.fee-percent", 5)));
    }

    /** 랭크 우대 (config ranks:): 수수료 · 동시에 올릴 수 있는 개수 · 최대 시간 */
    private long feePercent(PlayerData seller) {
        return Math.max(0, Math.min(50, RankPerks.of(seller, "auction-fee-percent", feePercent())));
    }

    private int maxPerPlayer(PlayerData d) {
        return (int) RankPerks.of(d, "auction-slots", plugin.getConfig().getInt("auction.max-per-player", 5));
    }

    private int maxHours(PlayerData d) {
        return (int) Math.max(maxHours(), RankPerks.of(d, "auction-max-hours", 0));
    }

    /** 다음 입찰의 최소 금액 */
    public long minNext(GlobalData.Auction a) {
        if (a.bid <= 0) return Math.max(1, a.start);
        long step = Math.max(1, (a.bid * Math.max(1, plugin.getConfig().getLong("auction.min-increase-percent", 5)) + 99) / 100);
        return a.bid + step;
    }

    private GlobalData.Auction find(int id) {
        for (GlobalData.Auction a : global().auctions) if (a.id == id) return a;
        return null;
    }

    private void auctionCmd(CommandSender s, String l, String[] a) {
        if (!Cmd.isPlayer(s)) return;
        Player p = (Player) s;
        if (!enabled()) {
            Msg.send(p, TAG + "&c경매가 꺼져 있습니다.");
            return;
        }
        String sub = Cmd.arg(a, 0);
        if (sub == null || sub.isEmpty()) {
            open(p, 1);
        } else if (sub.equals("등록")) {
            register(p, Cmd.num(Cmd.arg(a, 1)), Cmd.arg(a, 2));
        } else if (sub.equals("입찰")) {
            Long id = Cmd.num(Cmd.arg(a, 1)), amount = Cmd.num(Cmd.arg(a, 2));
            if (id == null || amount == null) Msg.send(p, TAG + "&c사용법: /경매 입찰 [번호] [금액]");
            else bid(p, id.intValue(), amount);
        } else {
            Msg.send(p, TAG + "&f/경매 &7- 목록   &f/경매 등록 [시작가] [시간] &7- 손에 든 아이템 등록 (시간 기본 " + defaultHours() + "시간, 최대 " + maxHours(data(p)) + ")   &f/경매 입찰 [번호] [금액]");
        }
    }

    private int defaultHours() {
        return Math.max(1, plugin.getConfig().getInt("auction.default-hours", 12));
    }

    private int maxHours() {
        return Math.max(defaultHours(), plugin.getConfig().getInt("auction.max-hours", 48));
    }

    /* ======================= 등록 · 입찰 · 취소 ======================= */

    public void register(Player p, Long start, String hoursText) {
        if (start == null || start < 1) {
            Msg.send(p, TAG + "&c사용법: /경매 등록 [시작가] [시간]  &7(손에 아이템을 들고)");
            return;
        }
        long hours = hoursText == null || hoursText.isEmpty() ? defaultHours() : Cmd.num(hoursText) == null ? -1 : Cmd.num(hoursText);
        if (hours < 1 || hours > maxHours(data(p))) {
            Msg.send(p, TAG + "&c시간은 1 ~ " + maxHours(data(p)) + " 시간으로 적어 주세요.");
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (It.isAir(hand)) {
            Msg.send(p, TAG + "&c경매에 올릴 아이템을 손에 들어 주세요.");
            return;
        }
        if (kr.wave.core.Items.containsTrophy(hand)) {
            MailModule.blockTrophy(p, hand.clone(), "등록 불가", "경매에 올릴 수 없습니다.");
            return;
        }
        GlobalData g = global();
        long mine = g.auctions.stream().filter(x -> x.seller.equals(p.getUniqueId())).count();
        int max = maxPerPlayer(data(p));
        if (mine >= max) {
            Msg.send(p, TAG + "&c한 번에 " + max + "개까지 올릴 수 있습니다.");
            return;
        }
        GlobalData.Auction a = new GlobalData.Auction();
        a.id = g.nextAuctionId++;
        a.seller = p.getUniqueId();
        a.sellerName = p.getName();
        a.item = hand.clone();
        a.start = start;
        a.endsAt = System.currentTimeMillis() + hours * 3_600_000L;
        g.auctions.add(a);
        p.getInventory().setItemInMainHand(null);
        plugin.store().saveGlobal();
        Msg.send(p, TAG + "&a경매에 올렸습니다. &7(번호 " + a.id + " · 시작가 " + Msg.num(start) + " · " + hours + "시간 · 수수료 " + feePercent(data(p)) + "%)");
        Msg.sound(p, "entity.experience_orb.pickup", 0.8f, 1.2f);
    }

    public boolean bid(Player p, int id, long amount) {
        GlobalData.Auction a = find(id);
        if (a == null || a.endsAt <= System.currentTimeMillis()) {
            Msg.send(p, TAG + "&c이미 끝났거나 없는 경매입니다.");
            return false;
        }
        if (a.seller.equals(p.getUniqueId())) {
            Msg.send(p, TAG + "&c내가 올린 경매에는 입찰할 수 없습니다.");
            return false;
        }
        long min = minNext(a);
        if (amount < min) {
            Msg.send(p, TAG + "&c최소 &e" + Msg.num(min) + " 캐시 &c이상 불러야 합니다.");
            Msg.sound(p, "entity.villager.no", 0.8f, 1f);
            return false;
        }
        if (!plugin.module(EconomyModule.class).take(p, amount, false)) {
            Msg.send(p, TAG + "&c캐시가 부족합니다. &7(필요 " + Msg.num(amount) + ")");
            Msg.sound(p, "entity.villager.no", 0.8f, 1f);
            return false;
        }
        UUID oldBidder = a.bidder;
        long oldBid = a.bid;
        a.bid = amount;
        a.bidder = p.getUniqueId();
        a.bidderName = p.getName();
        long snipe = plugin.getConfig().getLong("auction.anti-snipe-seconds", 60) * 1000;
        if (snipe > 0 && a.endsAt - System.currentTimeMillis() < snipe) a.endsAt = System.currentTimeMillis() + snipe;
        if (oldBidder != null) {
            refund(oldBidder, oldBid);
            Player prev = Bukkit.getPlayer(oldBidder);
            if (prev != null && !oldBidder.equals(p.getUniqueId()))
                say(prev, TAG + "&c%item% &f경매에서 밀렸습니다. 입찰금 &e" + Msg.num(oldBid) + " 캐시&f를 돌려받았습니다. &7(/경매)", a.item);
        }
        plugin.store().saveGlobal();
        say(p, TAG + "&a입찰했습니다! &7(%item% · " + Msg.num(amount) + " 캐시 · 남은 시간 " + Dur.left(a.endsAt) + ")", a.item);
        Msg.sound(p, "entity.experience_orb.pickup", 0.8f, 1.4f);
        Player seller = Bukkit.getPlayer(a.seller);
        if (seller != null) say(seller, TAG + "&e" + p.getName() + "&f님이 &6%item%&f에 &e" + Msg.num(amount) + " 캐시&f를 불렀습니다.", a.item);
        return true;
    }

    public boolean cancel(Player p, GlobalData.Auction a) {
        if (!a.seller.equals(p.getUniqueId())) {
            Msg.send(p, TAG + "&c본인이 올린 경매만 취소할 수 있습니다.");
            return false;
        }
        if (a.bidder != null) {
            Msg.send(p, TAG + "&c이미 입찰이 있어 취소할 수 없습니다.");
            return false;
        }
        global().auctions.remove(a);
        plugin.store().saveGlobal();
        giveOrMail(a.seller, a.item);
        Msg.send(p, TAG + "&c경매를 취소했습니다. 아이템을 돌려받았습니다.");
        return true;
    }

    /* ======================= 마감 ======================= */

    private void refund(UUID id, long amount) {
        PlayerData d = plugin.store().get(id);
        d.money += amount;
        plugin.store().saveAuto(d);
    }

    /** 온라인이고 자리가 있으면 바로, 아니면 우편함으로 */
    private boolean giveOrMail(UUID id, ItemStack item) {
        Player p = Bukkit.getPlayer(id);
        if (p != null && It.freeSlots(p) > 0) {
            It.give(p, item.clone());
            return true;
        }
        plugin.module(MailModule.class).send(id, item);
        return false;
    }

    @Override
    public void secondTick() {
        if (++ticks % 5 == 0) settle();
    }

    private int ticks;

    /** 끝난 경매 처리. 처리한 개수 */
    public int settle() {
        long now = System.currentTimeMillis();
        List<GlobalData.Auction> done = new ArrayList<>();
        for (GlobalData.Auction a : global().auctions) if (a.endsAt <= now) done.add(a);
        if (done.isEmpty()) return 0;
        global().auctions.removeAll(done);
        for (GlobalData.Auction a : done) {
            Player seller = Bukkit.getPlayer(a.seller);
            if (a.bidder == null) {
                plugin.module(MailModule.class).send(a.seller, a.item);
                if (seller != null) say(seller, TAG + "&7%item% &f경매가 입찰 없이 끝났습니다. 아이템은 우편함으로 돌아갔습니다. &7(/우편함)", a.item);
                continue;
            }
            PlayerData sd = plugin.store().get(a.seller);
            long fee = a.bid * feePercent(sd) / 100;
            sd.money += a.bid - fee;
            sd.moneyTotal += a.bid - fee;
            plugin.store().saveAuto(sd);
            boolean direct = giveOrMail(a.bidder, a.item);
            if (seller != null) say(seller, TAG + "&a%item% &f낙찰! &e" + Msg.num(a.bid - fee) + " 캐시&f를 받았습니다. &7(수수료 " + Msg.num(fee) + ")", a.item);
            Player winner = Bukkit.getPlayer(a.bidder);
            if (winner != null) {
                say(winner, TAG + "&a%item% &f낙찰! &7(" + Msg.num(a.bid) + " 캐시)" + (direct ? "" : " &e인벤토리가 가득 차 우편함으로 보냈습니다. &7(/우편함)"), a.item);
                Msg.sound(winner, "entity.player.levelup", 0.6f, 1.5f);
            }
            if (a.bid >= plugin.getConfig().getLong("auction.broadcast-min", 1_000_000))
                sayAll(TAG + "&e" + a.bidderName + "&f님이 &6%item%&f" + Msg.josa(Msg.plainOf(kr.wave.core.Items.describeShort(a.item)).replaceAll(" x\\d+$", ""), "을/를") + " &e" + Msg.num(a.bid) + " 캐시&f에 낙찰받았습니다!", a.item);
        }
        plugin.store().saveGlobal();
        return done.size();
    }

    /* ======================= GUI ======================= */

    private ItemStack display(GlobalData.Auction a, Player viewer) {
        ItemStack it = a.item.clone();
        ItemMeta meta = it.getItemMeta();
        List<Component> lore = meta.hasLore() && meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        boolean mine = a.seller.equals(viewer.getUniqueId());
        List<String> extra = new ArrayList<>(List.of("&8━━━━━━━━━━━━━━",
                a.bid > 0 ? "&e현재가 : &f" + Msg.num(a.bid) + " Cash &7(" + a.bidderName + ")" : "&e시작가 : &f" + Msg.num(a.start) + " Cash &7(입찰 없음)",
                "&7다음 최소 입찰 : &f" + Msg.num(minNext(a)) + " Cash",
                "&7남은 시간 : &f" + Dur.left(a.endsAt), "&7판매자 : &f" + a.sellerName, ""));
        extra.add(mine ? (a.bidder == null ? "&c우클릭 &7경매 취소" : "&8입찰이 있어 취소할 수 없습니다") : "&a좌클릭 &7최소 금액으로 입찰   &f/경매 입찰 " + a.id + " [금액]");
        meta.lore(Msg.append(lore, extra.toArray(new String[0])));
        it.setItemMeta(meta);
        return it;
    }

    public void open(Player p, int page) {
        List<GlobalData.Auction> all = new ArrayList<>(global().auctions);
        all.sort((x, y) -> Long.compare(x.endsAt, y.endsAt));
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.max(1, Math.min(page, pages));
        Gui g = new Gui(6, "&8&l경매 &7(" + pg + "/" + pages + ")");
        int start = (pg - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < all.size(); i++) {
            GlobalData.Auction a = all.get(start + i);
            g.set(9 + i, display(a, p), e -> click(p, a, e.getClick(), pg));
        }
        g.set(4, It.of(Material.GOLDEN_HELMET).name("&6&l경매 사용법").lore("&7아이템을 들고 &f/경매 등록 [시작가] [시간] &7으로 올립니다.",
                "&7가장 높게 부른 사람이 마감 때 가져갑니다.", "&7밀리면 입찰금은 바로 돌려받습니다.", "&7판매자 수수료 &f" + feePercent(data(p)) + "%" + " &8(랭크가 오를수록 낮아짐 · Ultimate " + RankPerks.exact("ultimate", "auction-fee-percent") + "%)", "",
                "&e좌클릭: 최소 금액으로 입찰  &c우클릭: 내 경매 취소").build());
        g.set(g.last() + 5, It.of(Material.SUNFLOWER).name("&6보유 캐시 : &e" + Msg.num(data(p).money) + "원").lore("&7진행 중인 경매: &f" + all.size() + "개").build());
        g.pages(p, pg, pages, n -> later(1, () -> open(p, n)))
                .nav(p, () -> plugin.module(MenuModule.class).menu(p)).fill().open(p);
    }

    private void click(Player p, GlobalData.Auction a, ClickType click, int page) {
        if (click == ClickType.RIGHT) cancel(p, a);
        else if (click == ClickType.LEFT) {
            if (a.seller.equals(p.getUniqueId())) Msg.send(p, TAG + "&c내가 올린 경매입니다. 우클릭으로 취소할 수 있습니다.");
            else bid(p, a.id, minNext(a));
        }
        later(1, () -> open(p, page));
    }
}
