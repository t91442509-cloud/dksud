package kr.smp;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;

/** 코인, /pay, 오른쪽 코인 표시, 드래곤알 화염저항 */
final class Economy implements Listener, CommandExecutor {
    private final NamespacedKey key;
    private final NamespacedKey pointsKey;
    private final NamespacedKey infamyKey;
    private final NamespacedKey totalKey;

    Economy(SmpPlugin plugin) {
        this.key = new NamespacedKey(plugin, "coins");
        this.pointsKey = new NamespacedKey(plugin, "infamy_points");
        this.infamyKey = new NamespacedKey(plugin, "infamy_coins");
        this.totalKey = new NamespacedKey(plugin, "infamy_total");
    }

    long get(Player p) {
        return p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.LONG, 0L);
    }

    void add(Player p, long amount) {
        p.getPersistentDataContainer().set(key, PersistentDataType.LONG, get(p) + amount);
        show(p);
    }

    private long read(Player p, NamespacedKey k) {
        return p.getPersistentDataContainer().getOrDefault(k, PersistentDataType.LONG, 0L);
    }

    long infamy(Player p) {
        return read(p, infamyKey);
    }

    /** 지금까지 번 악명 코인 (써도 줄지 않음) */
    long infamyTotal(Player p) {
        Long total = p.getPersistentDataContainer().get(totalKey, PersistentDataType.LONG);
        return total == null ? infamy(p) : total;
    }

    void addInfamy(Player p, long amount) {
        p.getPersistentDataContainer().set(totalKey, PersistentDataType.LONG,
                infamyTotal(p) + Math.max(0, amount));
        p.getPersistentDataContainer().set(infamyKey, PersistentDataType.LONG, infamy(p) + amount);
        show(p);
    }

    /** 악명 점수 100점마다 악명 코인 1000개로 바뀜 */
    void addPoints(Player p, long amount) {
        long total = read(p, pointsKey) + amount;
        p.getPersistentDataContainer().set(pointsKey, PersistentDataType.LONG, total % 100);
        if (total >= 100) {
            addInfamy(p, total / 100 * 1000);
            SmpPlugin.msg(p, "악명 코인 " + (total / 100 * 1000) + "개를 얻었습니다!", NamedTextColor.LIGHT_PURPLE);
        }
        show(p);
    }

    private static void line(Objective objective, String id, int order, String text, NamedTextColor color) {
        Score line = objective.getScore(id);
        line.setScore(order);
        line.numberFormat(NumberFormat.blank());
        line.customName(Component.text(text, color));
    }

    private void show(Player p) {
        Scoreboard board = p.getScoreboard();
        if (board.equals(Bukkit.getScoreboardManager().getMainScoreboard())) {
            board = Bukkit.getScoreboardManager().getNewScoreboard();
            p.setScoreboard(board);
        }
        Objective objective = board.getObjective("coins");
        if (objective == null) {
            objective = board.registerNewObjective("coins", Criteria.DUMMY,
                    Component.text("내 지갑", NamedTextColor.GOLD));
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        }
        line(objective, "balance", 3, "코인: " + String.format("%,d", get(p)), NamedTextColor.YELLOW);
        line(objective, "points", 2, "악명 점수: " + read(p, pointsKey) + " / 100", NamedTextColor.LIGHT_PURPLE);
        line(objective, "infamy", 1, "악명 코인: " + String.format("%,d", infamy(p)), NamedTextColor.RED);
    }

    private static boolean hasEgg(Player p) {
        if (p.getItemOnCursor().getType() == Material.DRAGON_EGG) return true;
        for (ItemStack item : p.getInventory().getContents()) {
            if (item != null && item.getType() == Material.DRAGON_EGG) return true;
        }
        return false;
    }

    void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            show(p);
            // 짧게 계속 갱신: 알을 내려놓거나 상자에 넣으면 3초 안에 사라짐
            if (hasEgg(p)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 60, 0, true, false, true));
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        show(e.getPlayer());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (args.length != 2) return false;
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || target.equals(p)) {
            SmpPlugin.msg(p, "접속 중인 다른 플레이어 이름을 입력하세요.", NamedTextColor.RED);
            return true;
        }
        long amount;
        try {
            amount = Long.parseLong(args[1]);
        } catch (NumberFormatException ex) {
            amount = 0;
        }
        if (amount < 1) {
            SmpPlugin.msg(p, "금액은 1 이상의 숫자로 입력하세요.", NamedTextColor.RED);
            return true;
        }
        if (amount > get(p)) {
            SmpPlugin.msg(p, "코인이 부족합니다.", NamedTextColor.RED);
            return true;
        }
        add(p, -amount);
        add(target, amount);
        SmpPlugin.msg(p, target.getName() + "님에게 " + amount + "코인을 보냈습니다.", NamedTextColor.GREEN);
        SmpPlugin.msg(target, p.getName() + "님이 " + amount + "코인을 보냈습니다.", NamedTextColor.GREEN);
        return true;
    }
}
