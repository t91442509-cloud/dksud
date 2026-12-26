package kr.smp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** /랭킹보더 와 악명 1등 신속 II. ranking.yml 에 저장 */
final class Ranking implements Listener, CommandExecutor {
    private final SmpPlugin plugin;
    private final Economy economy;
    private final CombatManager combat;
    private final File file;
    private final YamlConfiguration data;
    private final NamespacedKey wonKey;
    private final NamespacedKey lostKey;
    private final NamespacedKey spawnerKey;
    private String champion;
    private int seconds;

    Ranking(SmpPlugin plugin, Economy economy, CombatManager combat) {
        this.plugin = plugin;
        this.economy = economy;
        this.combat = combat;
        this.file = new File(plugin.getDataFolder(), "ranking.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
        this.wonKey = new NamespacedKey(plugin, "flip_won");
        this.lostKey = new NamespacedKey(plugin, "flip_lost");
        this.spawnerKey = new NamespacedKey(plugin, "spawner_income");
    }

    private long read(Player p, NamespacedKey key) {
        return p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.LONG, 0L);
    }

    private void addTo(Player p, NamespacedKey key, long amount) {
        p.getPersistentDataContainer().set(key, PersistentDataType.LONG, read(p, key) + amount);
        update(p);
    }

    void addWon(Player p, long amount) {
        addTo(p, wonKey, amount);
    }

    void addLost(Player p, long amount) {
        addTo(p, lostKey, amount);
    }

    void addSpawnerIncome(Player p, long amount) {
        addTo(p, spawnerKey, amount);
    }

    private void update(Player p) {
        String path = p.getUniqueId() + ".";
        data.set(path + "name", p.getName());
        data.set(path + "coins", economy.get(p));
        data.set(path + "infamy", economy.infamy(p));
        data.set(path + "infamyTotal", economy.infamyTotal(p));
        data.set(path + "kills", (long) p.getStatistic(Statistic.PLAYER_KILLS));
        data.set(path + "deaths", (long) p.getStatistic(Statistic.DEATHS));
        data.set(path + "won", read(p, wonKey));
        data.set(path + "lost", read(p, lostKey));
        data.set(path + "profit", read(p, wonKey) - read(p, lostKey));
        data.set(path + "spawner", read(p, spawnerKey));
    }

    void save() {
        Bukkit.getOnlinePlayers().forEach(this::update);
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("ranking.yml 저장 실패: " + ex.getMessage());
        }
    }

    /** 1초마다: 1분마다 저장, 1시간마다 1등 갱신, 1등에게 신속 II */
    void tick() {
        if (seconds % 3600 == 0) chooseChampion();
        if (seconds % 60 == 59) save();
        seconds++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            // 짧게 갱신하므로 1등이 바뀌거나 컴뱃에 걸리면 3초 안에 사라짐
            if (p.getUniqueId().toString().equals(champion) && !combat.inCombat(p)) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 1, true, false, true));
            }
        }
    }

    private void chooseChampion() {
        Bukkit.getOnlinePlayers().forEach(this::update);
        champion = data.getKeys(false).stream()
                .filter(id -> data.getLong(id + ".infamyTotal") > 0)
                .max(Comparator.comparingLong((String id) -> data.getLong(id + ".infamyTotal")))
                .orElse(null);
        if (champion != null) {
            SmpPlugin.msg(Bukkit.getConsoleSender(), "악명 1등: " + data.getString(champion + ".name"), NamedTextColor.RED);
            Bukkit.getOnlinePlayers().forEach(p -> SmpPlugin.msg(p,
                    "이번 시간 악명 1등: " + data.getString(champion + ".name") + " (신속 II)", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        update(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        update(e.getPlayer());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player p) open(p);
        return true;
    }

    private String[] top(String field) {
        List<String> ids = new ArrayList<>(data.getKeys(false));
        ids.sort(Comparator.comparingLong((String id) -> data.getLong(id + "." + field)).reversed());
        List<String> lines = new ArrayList<>();
        for (String id : ids) {
            long value = data.getLong(id + "." + field);
            if (value == 0 || lines.size() >= 5) continue;
            String extra = field.equals("profit") || field.equals("lost")
                    ? " (딴 돈 " + data.getLong(id + ".won") + " / 잃은 돈 " + data.getLong(id + ".lost") + ")" : "";
            lines.add((lines.size() + 1) + "등 " + data.getString(id + ".name") + " : " + value + extra);
        }
        if (lines.isEmpty()) lines.add("아직 기록이 없습니다");
        return lines.toArray(new String[0]);
    }

    void open(Player p) {
        Bukkit.getOnlinePlayers().forEach(this::update);
        Menu menu = new Menu(27, "랭킹보더");
        String[][] boards = {
                {"코인", "coins"}, {"보유 악명 코인", "infamy"}, {"누적 악명 코인", "infamyTotal"},
                {"킬", "kills"}, {"데스", "deaths"}, {"코인플립 수익", "profit"},
                {"코인플립 손실", "lost"}, {"스포너 수익", "spawner"}};
        Material[] icons = {Material.GOLD_INGOT, Material.REDSTONE, Material.NETHER_STAR, Material.IRON_SWORD,
                Material.SKELETON_SKULL, Material.EMERALD, Material.COAL, Material.SPAWNER};
        for (int i = 0; i < boards.length; i++) {
            menu.button(9 + i, Menu.icon(icons[i], boards[i][0] + " 순위", top(boards[i][1])), c -> { });
        }
        menu.button(22, Menu.icon(Material.BOOK, "내 코인플립 기록",
                "딴 돈: " + read(p, wonKey), "잃은 돈: " + read(p, lostKey),
                "순수익: " + (read(p, wonKey) - read(p, lostKey))), c -> { });
        p.openInventory(menu.getInventory());
    }
}
