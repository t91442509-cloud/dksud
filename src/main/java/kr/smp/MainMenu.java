package kr.smp;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;

/** Shift + F 메뉴 */
final class MainMenu implements Listener {
    private final CombatManager combat;
    private final Shop shop;
    private final Trade trade;
    private final Market market;
    private final Storage storage;
    private final TeleportManager teleport;
    private final Daily daily;
    private final Ranking ranking;
    private final Mail mail;

    MainMenu(CombatManager combat, Shop shop, Trade trade, Market market, Storage storage, TeleportManager teleport, Daily daily, Ranking ranking, Mail mail) {
        this.mail = mail;
        this.ranking = ranking;
        this.teleport = teleport;
        this.daily = daily;
        this.storage = storage;
        this.combat = combat;
        this.shop = shop;
        this.trade = trade;
        this.market = market;
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        // 컴뱃 중에는 평소처럼 손 바꾸기 (토템 교체)
        if (!p.isSneaking() || combat.inCombat(p)) return;
        e.setCancelled(true);
        Menu menu = new Menu(27, "메뉴");
        menu.button(10, Menu.icon(Material.EMERALD, "상점"), c -> shop.open(p));
        menu.button(11, Menu.icon(Material.PLAYER_HEAD, "트레이드"), c -> trade.openPlayerList(p));
        menu.button(12, Menu.icon(Material.GOLD_INGOT, "유저상점"), c -> market.open(p, 0));
        menu.button(13, Menu.icon(Material.CHEST, "창고"), c -> storage.openList(p));
        menu.button(14, Menu.icon(Material.RED_BED, "홈"), c -> teleport.openHomes(p));
        menu.button(15, Menu.icon(Material.ENDER_PEARL, "TPA"), c -> teleport.openTpa(p));
        menu.button(16, Menu.icon(Material.CHEST_MINECART, "일일 보상"), c -> daily.open(p));
        menu.button(21, Menu.icon(Material.NETHER_STAR, "랭킹보더"), c -> ranking.open(p));
        menu.button(23, Menu.icon(Material.WRITABLE_BOOK, "우편함"), c -> mail.open(p, 0));
        p.openInventory(menu.getInventory());
    }
}
