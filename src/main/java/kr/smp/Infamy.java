package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.concurrent.ThreadLocalRandom;

/** 킬 악명 점수, 연속 킬, 현상금 */
final class Infamy implements Listener {
    private static final long SAME_TARGET_MS = 30 * 60 * 1000L;

    private final SmpPlugin plugin;
    private final Economy economy;
    private final NamespacedKey streakKey;

    Infamy(SmpPlugin plugin, Economy economy) {
        this.plugin = plugin;
        this.economy = economy;
        this.streakKey = new NamespacedKey(plugin, "kill_streak");
    }

    private int streak(Player p) {
        return p.getPersistentDataContainer().getOrDefault(streakKey, PersistentDataType.INTEGER, 0);
    }

    private static int multiplier(int streak) {
        return streak >= 10 ? 4 : streak >= 8 ? 3 : streak >= 6 ? 2 : 1;
    }

    private static long bounty(int streak) {
        return streak >= 10 ? 2000 : streak >= 8 ? 1000 : streak >= 6 ? 500 : 0;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        int victimStreak = streak(victim);
        victim.getPersistentDataContainer().remove(streakKey);

        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;

        NamespacedKey lastKey = new NamespacedKey(plugin, "last_kill_" + victim.getUniqueId());
        long now = System.currentTimeMillis();
        long last = killer.getPersistentDataContainer().getOrDefault(lastKey, PersistentDataType.LONG, 0L);
        if (now - last < SAME_TARGET_MS) {
            SmpPlugin.msg(killer, "같은 상대는 30분에 한 번만 악명을 얻습니다.", NamedTextColor.GRAY);
            return;
        }
        killer.getPersistentDataContainer().set(lastKey, PersistentDataType.LONG, now);

        int mine = streak(killer) + 1;
        killer.getPersistentDataContainer().set(streakKey, PersistentDataType.INTEGER, mine);

        int points = ThreadLocalRandom.current().nextInt(10, 28) * multiplier(victimStreak);
        economy.addPoints(killer, points);
        SmpPlugin.msg(killer, "악명 점수 +" + points + " (연속 " + mine + "킬)", NamedTextColor.LIGHT_PURPLE);

        long reward = bounty(victimStreak);
        if (reward > 0) {
            economy.add(killer, reward);
            Bukkit.broadcast(Component.text(SmpPlugin.name(killer) + "님이 " + SmpPlugin.name(victim)
                    + "님의 현상금 " + reward + "코인을 가져갔습니다!", NamedTextColor.GOLD));
        }
        if (mine == 6 || mine == 8 || mine == 10) {
            Bukkit.broadcast(Component.text("[현상금] " + SmpPlugin.name(killer) + "님 연속 " + mine + "킬! 잡으면 "
                    + bounty(mine) + "코인 + 악명 " + multiplier(mine) + "배", NamedTextColor.RED));
        }
    }
}
