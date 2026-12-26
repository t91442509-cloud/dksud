package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;

final class TotemManager implements Listener, CommandExecutor {
    private final SmpPlugin plugin;
    private final NamespacedKey key;
    private final NamespacedKey readyKey;

    TotemManager(SmpPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "totems_used");
        this.readyKey = new NamespacedKey(plugin, "totems_ready_at");
    }

    private long cooldownMs() {
        return plugin.getConfig().getInt("totem.cooldown-minutes", 120) * 60_000L;
    }

    private void reset(Player p) {
        p.getPersistentDataContainer().remove(key);
        p.getPersistentDataContainer().remove(readyKey);
    }

    /** 쿨타임이 끝났으면 초기화하고, 지금까지 쓴 횟수를 돌려줌 */
    private int used(Player p) {
        Long ready = p.getPersistentDataContainer().get(readyKey, PersistentDataType.LONG);
        if (ready != null && System.currentTimeMillis() >= ready) reset(p);
        return p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.INTEGER, 0);
    }

    private int max() {
        return plugin.getConfig().getInt("totem.max", 2);
    }

    // 토템이 없으면 이벤트가 이미 취소 상태라 여기로 오지 않음
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCheck(EntityResurrectEvent e) {
        if (e.getEntity() instanceof Player p && used(p) >= max()) {
            e.setCancelled(true);
            Long ready = p.getPersistentDataContainer().get(readyKey, PersistentDataType.LONG);
            if (ready == null) { // 업데이트 전에 이미 다 쓴 경우
                ready = System.currentTimeMillis() + cooldownMs();
                p.getPersistentDataContainer().set(readyKey, PersistentDataType.LONG, ready);
            }
            long minutes = (ready - System.currentTimeMillis() + 59_999) / 60_000;
            SmpPlugin.msg(p, "불사의 토템 쿨타임입니다. " + minutes + "분 남았습니다.", NamedTextColor.RED);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onUse(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        int now = used(p) + 1;
        p.getPersistentDataContainer().set(key, PersistentDataType.INTEGER, now);
        int left = Math.max(0, max() - now);
        if (left == 0) {
            p.getPersistentDataContainer().set(readyKey, PersistentDataType.LONG,
                    System.currentTimeMillis() + cooldownMs());
        }
        p.showTitle(Title.title(
                Component.text(max() + "/" + left + "!", NamedTextColor.GOLD),
                Component.text("불사의 토템이 사용되었습니다! 앞으로 " + left + "개 남았습니다!", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(3), Duration.ofMillis(500))));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) return false;
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            SmpPlugin.msg(sender, "접속 중인 플레이어가 아닙니다.", NamedTextColor.RED);
            return true;
        }
        reset(target);
        SmpPlugin.msg(sender, target.getName() + "님의 토템 횟수를 초기화했습니다.", NamedTextColor.GREEN);
        return true;
    }
}
