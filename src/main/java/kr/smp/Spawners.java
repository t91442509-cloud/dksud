package kr.smp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** 돈 버는 스포너. 주인만 부술 수 있고, 주인이 접속해 있으면 10분마다 지급 */
final class Spawners implements Listener {
    enum Type {
        GOLEM("철골렘", 1, 40), PHANTOM("팬텀", 2, 30), WARDEN("워든", 5, 18),
        WITHER("위더", 10, 9), DRAGON("엔더드래곤", 20, 3);

        final String label;
        final int income;
        private final int weight;

        Type(String label, int income, int weight) {
            this.label = label;
            this.income = income;
            this.weight = weight;
        }

        /** 0~99 숫자로 확률에 맞게 뽑기 */
        static Type roll(int number) {
            for (Type type : values()) {
                number -= type.weight;
                if (number < 0) return type;
            }
            return GOLEM;
        }
    }

    private static final int PAY_SECONDS = 600;

    private final SmpPlugin plugin;
    private final Economy economy;
    private final Items items;
    private final Ranking ranking;
    private final NamespacedKey secondsKey;
    private final File file;
    private final YamlConfiguration data;

    Spawners(SmpPlugin plugin, Economy economy, Items items, Ranking ranking) {
        this.plugin = plugin;
        this.economy = economy;
        this.items = items;
        this.ranking = ranking;
        this.secondsKey = new NamespacedKey(plugin, "spawner_seconds");
        this.file = new File(plugin.getDataFolder(), "spawners.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    private static String id(Block b) {
        return b.getWorld().getKey() + "," + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    private boolean tracked(Block b) {
        return b.getType() == Material.SPAWNER && data.contains(id(b));
    }

    private void save() {
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("spawners.yml 저장 실패: " + ex.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!"spawner".equals(items.kind(e.getItemInHand()))) {
            data.set(id(e.getBlock()), null); // 예전 기록이 남아 있으면 지움
            return;
        }
        String path = id(e.getBlock());
        data.set(path + ".type", items.value(e.getItemInHand()));
        data.set(path + ".owner", e.getPlayer().getUniqueId().toString());
        data.set(path + ".count", 1);
        save();
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEvent e) {
        Block block = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || !tracked(block)) return;
        Player p = e.getPlayer();
        ItemStack held = e.getItem();
        EquipmentSlot hand = e.getHand();
        if (held != null && held.getType().name().endsWith("_SPAWN_EGG")) {
            e.setCancelled(true); // 몬스터 알로 바꾸기 방지
            return;
        }
        String path = id(block);
        Type type = Type.valueOf(data.getString(path + ".type"));
        if (hand != null && p.isSneaking() && "spawner".equals(items.kind(held)) && type.name().equals(items.value(held))) {
            e.setCancelled(true);
            if (!p.getUniqueId().toString().equals(data.getString(path + ".owner"))) {
                SmpPlugin.msg(p, "내 스포너에만 겹칠 수 있습니다.", NamedTextColor.RED);
                return;
            }
            data.set(path + ".count", data.getInt(path + ".count") + 1);
            save();
            held.setAmount(held.getAmount() - 1);
            p.getInventory().setItem(hand, held.getAmount() <= 0 ? null : held);
            p.saveData();
        } else if (hand != EquipmentSlot.HAND) {
            return;
        }
        int count = data.getInt(path + ".count");
        SmpPlugin.msg(p, type.label + " 스포너 x" + count + " (10분당 " + (type.income * count) + "코인)",
                NamedTextColor.GOLD);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block block = e.getBlock();
        if (!tracked(block)) return;
        Player p = e.getPlayer();
        String path = id(block);
        if (!p.getUniqueId().toString().equals(data.getString(path + ".owner")) && !p.isOp()) {
            e.setCancelled(true);
            SmpPlugin.msg(p, "다른 사람의 스포너는 부술 수 없습니다.", NamedTextColor.RED);
            return;
        }
        e.setDropItems(false);
        e.setExpToDrop(0);
        ItemStack item = items.spawner(Type.valueOf(data.getString(path + ".type")));
        int left = data.getInt(path + ".count");
        while (left > 0) {
            ItemStack stack = item.clone();
            stack.setAmount(Math.min(64, left));
            left -= stack.getAmount();
            for (ItemStack rest : p.getInventory().addItem(stack).values()) {
                p.getWorld().dropItem(p.getLocation(), rest);
            }
        }
        data.set(path, null);
        save();
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(this::tracked);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(this::tracked);
    }

    @EventHandler(ignoreCancelled = true)
    public void onChange(EntityChangeBlockEvent e) {
        if (tracked(e.getBlock())) e.setCancelled(true);
    }

    /** 1초마다 */
    void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            int seconds = p.getPersistentDataContainer().getOrDefault(secondsKey, PersistentDataType.INTEGER, 0) + 1;
            if (seconds >= PAY_SECONDS) {
                seconds = 0;
                pay(p);
            }
            p.getPersistentDataContainer().set(secondsKey, PersistentDataType.INTEGER, seconds);
        }
    }

    private void pay(Player p) {
        long total = 0;
        List<String> gone = new ArrayList<>();
        for (String path : data.getKeys(false)) {
            ConfigurationSection s = data.getConfigurationSection(path);
            if (s == null || !p.getUniqueId().toString().equals(s.getString("owner"))) continue;
            String[] at = path.split(",");
            NamespacedKey key = NamespacedKey.fromString(at[0]);
            World world = key == null ? null : Bukkit.getWorld(key);
            if (world == null) continue;
            int x = Integer.parseInt(at[1]);
            int y = Integer.parseInt(at[2]);
            int z = Integer.parseInt(at[3]);
            // 불러온 청크에서 블록이 사라졌으면 기록 삭제
            if (world.isChunkLoaded(x >> 4, z >> 4) && world.getBlockAt(x, y, z).getType() != Material.SPAWNER) {
                gone.add(path);
                continue;
            }
            total += (long) Type.valueOf(s.getString("type")).income * s.getInt("count");
        }
        if (!gone.isEmpty()) {
            gone.forEach(path -> data.set(path, null));
            save();
        }
        if (total > 0) {
            economy.add(p, total);
            ranking.addSpawnerIncome(p, total);
            SmpPlugin.msg(p, "스포너 수익 +" + total + "코인", NamedTextColor.GOLD);
        }
    }
}
