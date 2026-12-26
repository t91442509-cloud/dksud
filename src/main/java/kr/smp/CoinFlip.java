package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 코인플립. 건 돈은 올릴 때 빼서 플레이어 데이터에 보관하고,
 * 취소/퇴장/서버 종료 때 돌려줌
 */
final class CoinFlip implements Listener, CommandExecutor {
    private static final long MIN = 100;
    private static final long LIMIT = 1_000_000_000_000L; // 숫자 넘침 방지용

    private final Economy economy;
    private final CombatManager combat;
    private final Ranking ranking;
    private final NamespacedKey betKey;

    CoinFlip(SmpPlugin plugin, Economy economy, CombatManager combat, Ranking ranking) {
        this.economy = economy;
        this.combat = combat;
        this.ranking = ranking;
        this.betKey = new NamespacedKey(plugin, "flip_bet");
    }

    private long bet(Player p) {
        return p.getPersistentDataContainer().getOrDefault(betKey, PersistentDataType.LONG, 0L);
    }

    private void refund(Player p) {
        long amount = bet(p);
        if (amount <= 0) return;
        p.getPersistentDataContainer().remove(betKey);
        economy.add(p, amount);
    }

    void refundAll() {
        Bukkit.getOnlinePlayers().forEach(this::refund);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        refund(e.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { // 서버가 갑자기 꺼진 경우
        refund(e.getPlayer());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (combat.inCombat(p)) {
            SmpPlugin.msg(p, "컴뱃 중에는 코인플립을 할 수 없습니다!", NamedTextColor.RED);
            return true;
        }
        if (args.length == 0) {
            open(p);
            return true;
        }
        long amount;
        try {
            amount = Long.parseLong(args[0]);
        } catch (NumberFormatException ex) {
            return false;
        }
        if (amount < MIN || amount > LIMIT || amount > economy.get(p)) {
            SmpPlugin.msg(p, "최소 " + MIN + "코인, 가진 코인까지 걸 수 있습니다.", NamedTextColor.RED);
            return true;
        }
        if (bet(p) > 0) {
            SmpPlugin.msg(p, "이미 올린 코인플립이 있습니다. /코인플립 에서 내 머리를 눌러 취소하세요.", NamedTextColor.RED);
            return true;
        }
        economy.add(p, -amount);
        p.getPersistentDataContainer().set(betKey, PersistentDataType.LONG, amount);
        p.saveData();
        Bukkit.getOnlinePlayers().forEach(o -> SmpPlugin.msg(o,
                p.getName() + "님이 " + amount + "코인 코인플립을 올렸습니다! /코인플립", NamedTextColor.GOLD));
        return true;
    }

    private static ItemStack head(Player owner, String... lines) {
        ItemStack head = Menu.icon(Material.PLAYER_HEAD, owner.getName(), lines);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(owner);
        head.setItemMeta(meta);
        return head;
    }

    private void open(Player p) {
        Menu menu = new Menu(54, "코인플립");
        int slot = 0;
        for (Player other : Bukkit.getOnlinePlayers()) {
            long amount = bet(other);
            if (amount <= 0 || slot >= 54) continue;
            boolean own = other.equals(p);
            menu.button(slot++, head(other, amount + "코인", own ? "클릭하면 취소" : "클릭하면 참여"), c -> {
                if (own) {
                    refund(p);
                    open(p);
                } else {
                    confirm(p, other, amount);
                }
            });
        }
        if (slot == 0) {
            menu.button(22, Menu.icon(Material.BARRIER, "열린 코인플립이 없습니다", "/코인플립 금액"), c -> { });
        }
        p.openInventory(menu.getInventory());
    }

    private void confirm(Player p, Player other, long amount) {
        Menu menu = new Menu(27, "정말 참여할까요?");
        menu.button(11, Menu.icon(Material.LIME_WOOL, amount + "코인 걸기", "50% 확률, 수수료 5%"),
                c -> play(p, other, amount));
        menu.button(15, Menu.icon(Material.RED_WOOL, "취소"), c -> open(p));
        p.openInventory(menu.getInventory());
    }

    private void play(Player p, Player other, long amount) {
        p.closeInventory();
        if (!other.isOnline() || bet(other) != amount) {
            SmpPlugin.msg(p, "이미 끝났거나 바뀐 코인플립입니다.", NamedTextColor.RED);
            return;
        }
        if (economy.get(p) < amount) {
            SmpPlugin.msg(p, "코인이 부족합니다.", NamedTextColor.RED);
            return;
        }
        economy.add(p, -amount);
        other.getPersistentDataContainer().remove(betKey);
        boolean challengerWins = ThreadLocalRandom.current().nextBoolean();
        Player winner = challengerWins ? p : other;
        Player loser = challengerWins ? other : p;
        long payout = amount * 2 - amount * 2 * 5 / 100;
        economy.add(winner, payout);
        ranking.addWon(winner, payout - amount);
        ranking.addLost(loser, amount);
        winner.saveData();
        loser.saveData();
        result(winner, "승리!", "+" + (payout - amount) + "코인", NamedTextColor.GREEN);
        result(loser, "패배", "-" + amount + "코인", NamedTextColor.RED);
    }

    private static void result(Player p, String title, String text, NamedTextColor color) {
        p.showTitle(Title.title(Component.text(title, color), Component.text(text, NamedTextColor.WHITE)));
        SmpPlugin.msg(p, "코인플립 " + title + " " + text, color);
    }
}
