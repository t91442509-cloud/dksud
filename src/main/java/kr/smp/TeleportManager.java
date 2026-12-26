package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

final class TeleportManager implements Listener, CommandExecutor, org.bukkit.command.TabCompleter {
    private final SmpPlugin plugin;
    private final CombatManager combat;
    private final NamespacedKey homesKey;
    private final NamespacedKey extraKey;
    private final YamlConfiguration oldHomes;

    private final Map<UUID, BukkitTask> warmups = new HashMap<>();
    private final Map<UUID, Long> tpaCooldown = new HashMap<>();
    // 받는 사람 -> (보낸 사람 -> 만료 시각), 보낸 순서 유지
    private final Map<UUID, LinkedHashMap<UUID, Long>> requests = new HashMap<>();

    TeleportManager(SmpPlugin plugin, CombatManager combat) {
        this.plugin = plugin;
        this.combat = combat;
        this.homesKey = new NamespacedKey(plugin, "homes");
        this.extraKey = new NamespacedKey(plugin, "extra_homes");
        this.oldHomes = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "homes.yml"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        switch (command.getName()) {
            case "home" -> home(p, args);
            case "sethome" -> {
                if (args.length != 1) return false;
                setHome(p, args[0]);
            }
            case "delhome" -> {
                if (args.length != 1) return false;
                delHome(p, args[0]);
            }
            case "tpa" -> {
                if (args.length != 1) return false;
                tpa(p, args[0]);
            }
            case "tpaccept" -> answer(p, args, true);
            case "tpdeny" -> answer(p, args, false);
            default -> { }
        }
        return true;
    }

    // ---------- 집 ----------

    int maxHomes(Player p) {
        return plugin.getConfig().getInt("home.max", 3)
                + p.getPersistentDataContainer().getOrDefault(extraKey, PersistentDataType.INTEGER, 0);
    }

    void addHomeSlot(Player p) {
        p.getPersistentDataContainer().set(extraKey, PersistentDataType.INTEGER,
                p.getPersistentDataContainer().getOrDefault(extraKey, PersistentDataType.INTEGER, 0) + 1);
    }

    /** /home, /sethome, /delhome 입력 중에 저장한 집 이름을 추천 */
    @Override
    public java.util.List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player p) || args.length != 1) return java.util.List.of();
        String typed = args[0].toLowerCase();
        if (command.getName().startsWith("tp")) {
            return Bukkit.getOnlinePlayers().stream()
                    .filter(o -> !o.equals(p) && p.canSee(o))
                    .map(Player::getName)
                    .filter(n -> n.toLowerCase().startsWith(typed))
                    .sorted().toList();
        }
        return homes(p).keySet().stream().filter(n -> n.toLowerCase().startsWith(typed)).sorted().toList();
    }

    /** 집 목록. 플러그인 폴더가 아니라 플레이어 데이터(월드 폴더)에 저장 */
    private LinkedHashMap<String, String> homes(Player p) {
        String raw = p.getPersistentDataContainer().get(homesKey, PersistentDataType.STRING);
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        if (raw == null) {
            importOld(p, map);
            return map;
        }
        for (String entry : raw.split(";")) {
            String[] part = entry.split("=", 2);
            if (part.length == 2) map.put(part[0], part[1]);
        }
        return map;
    }

    private void store(Player p, Map<String, String> map) {
        String raw = String.join(";", map.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList());
        p.getPersistentDataContainer().set(homesKey, PersistentDataType.STRING, raw);
        p.saveData();
    }

    private static String encode(Location l) {
        return l.getWorld().getKey() + "," + l.getX() + "," + l.getY() + "," + l.getZ()
                + "," + l.getYaw() + "," + l.getPitch();
    }

    private static Location decode(String value) {
        String[] v = value.split(",");
        NamespacedKey key = NamespacedKey.fromString(v[0]);
        World world = key == null ? null : Bukkit.getWorld(key);
        if (world == null) return null;
        return new Location(world, Double.parseDouble(v[1]), Double.parseDouble(v[2]),
                Double.parseDouble(v[3]), Float.parseFloat(v[4]), Float.parseFloat(v[5]));
    }

    /** 예전 homes.yml 에 남아 있는 집을 한 번만 옮겨옴 */
    private void importOld(Player p, Map<String, String> map) {
        ConfigurationSection old = oldHomes.getConfigurationSection(p.getUniqueId().toString());
        if (old == null) return;
        for (String name : old.getKeys(false)) {
            Location l = old.getLocation(name);
            if (l != null && l.getWorld() != null) map.put(name, encode(l));
        }
        if (!map.isEmpty()) store(p, map);
    }

    private void home(Player p, String[] args) {
        if (args.length == 0) {
            String list = homes(p).isEmpty() ? "없음" : String.join(", ", homes(p).keySet());
            SmpPlugin.msg(p, "내 집: " + list, NamedTextColor.YELLOW);
            SmpPlugin.msg(p, "/home 이름 = 없는 이름이면 저장, 있는 이름이면 이동 / /delhome 이름 = 삭제", NamedTextColor.GRAY);
            return;
        }
        String name = args[0];
        if (!homes(p).containsKey(name)) {
            setHome(p, name);
            return;
        }
        if (blocked(p)) return;
        Location target = decode(homes(p).get(name));
        if (target == null) {
            SmpPlugin.msg(p, "집이 있는 월드를 찾을 수 없습니다.", NamedTextColor.RED);
            return;
        }
        warmup(p, plugin.getConfig().getInt("home.warmup-seconds", 5), () -> target);
    }

    private void setHome(Player p, String name) {
        if (!name.matches("[가-힣a-zA-Z0-9_]{1,16}")) {
            SmpPlugin.msg(p, "집 이름은 한글, 영어, 숫자, _ 로 16자까지입니다.", NamedTextColor.RED);
            return;
        }
        int max = maxHomes(p);
        LinkedHashMap<String, String> map = homes(p);
        if (!map.containsKey(name) && map.size() >= max) {
            SmpPlugin.msg(p, "집은 " + max + "개까지입니다. /delhome 이름 으로 지워주세요.", NamedTextColor.RED);
            return;
        }
        map.put(name, encode(p.getLocation()));
        store(p, map);
        SmpPlugin.msg(p, "집 '" + name + "' 저장 완료!", NamedTextColor.GREEN);
        SmpPlugin.msg(p, "내 집: " + String.join(", ", map.keySet()), NamedTextColor.YELLOW);
    }

    private void delHome(Player p, String name) {
        LinkedHashMap<String, String> map = homes(p);
        if (map.remove(name) == null) {
            SmpPlugin.msg(p, "그런 집이 없습니다.", NamedTextColor.RED);
            return;
        }
        store(p, map); // 다 지워도 빈 값을 남겨 예전 파일에서 되살아나지 않게 함
        SmpPlugin.msg(p, "집 '" + name + "' 삭제 완료.", NamedTextColor.GREEN);
    }

    // ---------- 메뉴 ----------

    void openHomes(Player p) {
        Menu menu = new Menu(27, "내 집");
        int slot = 0;
        for (String name : homes(p).keySet()) {
            menu.button(slot++, Menu.icon(Material.RED_BED, name, "클릭하면 이동"), c -> {
                p.closeInventory();
                home(p, new String[]{name});
            });
        }
        menu.button(22, Menu.icon(Material.OAK_SIGN, "여기를 집으로 저장"), c -> {
            int number = 1;
            while (homes(p).containsKey("집" + number)) number++;
            setHome(p, "집" + number);
            openHomes(p);
        });
        p.openInventory(menu.getInventory());
    }

    void openTpa(Player p) {
        Menu menu = new Menu(54, "TPA 보낼 사람");
        int slot = 0;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(p) || !p.canSee(other) || slot >= 54) continue;
            ItemStack head = Menu.icon(Material.PLAYER_HEAD, other.getName(), "클릭하면 TPA 요청");
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(other);
            head.setItemMeta(meta);
            menu.button(slot++, head, c -> {
                p.closeInventory();
                tpa(p, other.getName());
            });
        }
        if (slot == 0) menu.button(22, Menu.icon(Material.BARRIER, "접속 중인 다른 사람이 없습니다"), c -> { });
        p.openInventory(menu.getInventory());
    }

    // ---------- 텔레포트 ----------

    private boolean blocked(Player p) {
        if (!combat.inCombat(p)) return false;
        SmpPlugin.msg(p, "컴뱃 중에는 텔레포트할 수 없습니다!", NamedTextColor.RED);
        return true;
    }

    /** 대기 후 이동. target이 null을 돌려주면 취소 (상대가 나간 경우 등). */
    private void warmup(Player p, int seconds, Supplier<Location> target) {
        stopWarmup(p, null);
        if (seconds <= 0) {
            Location to = target.get();
            if (to != null) p.teleportAsync(to);
            return;
        }
        Location start = p.getLocation().clone();
        BukkitTask task = new BukkitRunnable() {
            int ticks = seconds * 20;

            @Override
            public void run() {
                if (combat.inCombat(p)) {
                    stopWarmup(p, "컴뱃에 걸려 이동이 취소되었습니다.");
                } else if (!p.getWorld().equals(start.getWorld())
                        || p.getLocation().distanceSquared(start) > 0.09) {
                    stopWarmup(p, "움직여서 이동이 취소되었습니다.");
                } else if (ticks <= 0) {
                    stopWarmup(p, null);
                    Location to = target.get();
                    if (to != null) p.teleportAsync(to);
                    else SmpPlugin.msg(p, "이동할 수 없어 취소되었습니다.", NamedTextColor.RED);
                } else {
                    if (ticks % 20 == 0) {
                        p.sendActionBar(Component.text((ticks / 20) + "초 뒤 이동... 가만히 있으세요", NamedTextColor.AQUA));
                    }
                    ticks -= 2;
                }
            }
        }.runTaskTimer(plugin, 0L, 2L);
        warmups.put(p.getUniqueId(), task);
    }

    private void stopWarmup(Player p, String reason) {
        BukkitTask task = warmups.remove(p.getUniqueId());
        if (task == null) return;
        task.cancel();
        if (reason != null) SmpPlugin.msg(p, reason, NamedTextColor.RED);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && e.getFinalDamage() > 0) {
            stopWarmup(p, "피해를 입어 이동이 취소되었습니다.");
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stopWarmup(e.getPlayer(), null);
        requests.remove(e.getPlayer().getUniqueId());
        requests.values().forEach(m -> m.remove(e.getPlayer().getUniqueId()));
    }

    // ---------- TPA ----------

    private void tpa(Player p, String targetName) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null || target.equals(p)) {
            SmpPlugin.msg(p, "접속 중인 다른 플레이어 이름을 입력하세요.", NamedTextColor.RED);
            return;
        }
        if (blocked(p)) return;
        long now = System.currentTimeMillis();
        long wait = tpaCooldown.getOrDefault(p.getUniqueId(), 0L) - now;
        if (wait > 0) {
            SmpPlugin.msg(p, "쿨타임 " + ((wait + 999) / 1000) + "초 남았습니다.", NamedTextColor.RED);
            return;
        }
        int expire = plugin.getConfig().getInt("tpa.expire-seconds", 30);
        tpaCooldown.put(p.getUniqueId(), now + plugin.getConfig().getInt("tpa.cooldown-seconds", 30) * 1000L);
        var mine = requests.computeIfAbsent(target.getUniqueId(), k -> new LinkedHashMap<>());
        mine.remove(p.getUniqueId());
        mine.put(p.getUniqueId(), now + expire * 1000L);

        SmpPlugin.msg(p, target.getName() + "님에게 요청을 보냈습니다.", NamedTextColor.GREEN);
        SmpPlugin.msg(target, p.getName() + "님이 당신에게 이동하려고 합니다. (" + expire + "초)", NamedTextColor.YELLOW);
        target.sendMessage(Component.text("[수락]", NamedTextColor.GREEN)
                .clickEvent(ClickEvent.runCommand("/tpaccept " + p.getName()))
                .append(Component.text("  "))
                .append(Component.text("[거절]", NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand("/tpdeny " + p.getName()))));
    }

    private void answer(Player target, String[] args, boolean accept) {
        var mine = requests.getOrDefault(target.getUniqueId(), new LinkedHashMap<>());
        long now = System.currentTimeMillis();
        mine.values().removeIf(end -> end < now);

        UUID from = null;
        for (UUID id : mine.keySet()) {
            Player sender = Bukkit.getPlayer(id);
            if (sender != null && (args.length == 0 || sender.getName().equalsIgnoreCase(args[0]))) {
                from = id; // 이름이 없으면 가장 최근 요청
            }
        }
        if (from == null) {
            SmpPlugin.msg(target, "받은 요청이 없거나 만료되었습니다.", NamedTextColor.RED);
            return;
        }
        Player sender = Bukkit.getPlayer(from);
        if (!accept) {
            mine.remove(from);
            SmpPlugin.msg(target, "요청을 거절했습니다.", NamedTextColor.YELLOW);
            SmpPlugin.msg(sender, target.getName() + "님이 거절했습니다.", NamedTextColor.RED);
            return;
        }
        if (combat.inCombat(target) || combat.inCombat(sender)) {
            SmpPlugin.msg(target, "둘 중 한 명이 컴뱃 중이라 수락할 수 없습니다.", NamedTextColor.RED);
            return;
        }
        mine.remove(from);
        SmpPlugin.msg(target, "요청을 수락했습니다.", NamedTextColor.GREEN);
        SmpPlugin.msg(sender, target.getName() + "님이 수락했습니다.", NamedTextColor.GREEN);
        warmup(sender, plugin.getConfig().getInt("tpa.warmup-seconds", 0),
                () -> target.isOnline() && !target.isDead() && !combat.inCombat(target)
                        ? target.getLocation() : null);
    }
}
