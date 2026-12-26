package kr.smp;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** 랜덤박스, 수표, 패키지, 이름 변경, 신성한 갑옷 */
final class Extras implements Listener, CommandExecutor {
    private static final int PACKAGE_SLOTS = 13;

    private final SmpPlugin plugin;
    private final Economy economy;
    private final Items items;
    private final Shop shop;
    private final File file;
    private final YamlConfiguration nicks;
    private final Set<UUID> renaming = ConcurrentHashMap.newKeySet();

    Extras(SmpPlugin plugin, Economy economy, Items items, Shop shop) {
        this.plugin = plugin;
        this.economy = economy;
        this.items = items;
        this.shop = shop;
        this.file = new File(plugin.getDataFolder(), "nicks.yml");
        this.nicks = YamlConfiguration.loadConfiguration(file);
    }

    private static long emptySlots(Player p) {
        long empty = 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            if (item == null || item.getType() == Material.AIR) empty++;
        }
        return empty;
    }

    private static void consume(Player p, EquipmentSlot hand, ItemStack held) {
        held.setAmount(held.getAmount() - 1);
        p.getInventory().setItem(hand, held.getAmount() <= 0 ? null : held);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack held = e.getItem();
        EquipmentSlot hand = e.getHand();
        String kind = items.kind(held);
        if (hand == null || kind == null) return;
        Player p = e.getPlayer();
        if (!kind.equals("box") && !kind.equals("check") && !kind.equals("package") && !kind.equals("rename")) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setUseInteractedBlock(Event.Result.DENY);

        switch (kind) {
            case "box" -> {
                if (emptySlots(p) == 0) {
                    SmpPlugin.msg(p, "인벤토리에 빈 칸이 필요합니다.", NamedTextColor.RED);
                    return;
                }
                Spawners.Type type = Spawners.Type.roll(ThreadLocalRandom.current().nextInt(100));
                consume(p, hand, held);
                p.getInventory().addItem(items.spawner(type));
                SmpPlugin.msg(p, type.label + " 스포너가 나왔습니다!", NamedTextColor.GOLD);
            }
            case "check" -> {
                long coins = Long.parseLong(items.value(held));
                consume(p, hand, held);
                economy.add(p, coins);
                SmpPlugin.msg(p, coins + "코인을 받았습니다.", NamedTextColor.GREEN);
            }
            case "package" -> {
                if (emptySlots(p) < PACKAGE_SLOTS) {
                    SmpPlugin.msg(p, "인벤토리를 " + PACKAGE_SLOTS + "칸 비워주세요.", NamedTextColor.RED);
                    return;
                }
                consume(p, hand, held);
                for (ItemStack item : packageContents()) p.getInventory().addItem(item);
                SmpPlugin.msg(p, "첫 패키지를 열었습니다!", NamedTextColor.AQUA);
            }
            default -> {
                renaming.add(p.getUniqueId());
                SmpPlugin.msg(p, "채팅에 새 이름을 입력하세요. (띄어쓰기 없이 16자까지, 취소하려면 '취소')",
                        NamedTextColor.GREEN);
            }
        }
        p.saveData();
    }

    private List<ItemStack> packageContents() {
        List<ItemStack> list = new ArrayList<>();
        list.add(items.potionBox(Material.BLUE_SHULKER_BOX, PotionType.STRONG_SWIFTNESS, "신속 II 포션 주머니"));
        list.add(items.potionBox(Material.RED_SHULKER_BOX, PotionType.STRONG_STRENGTH, "힘 II 포션 주머니"));
        list.add(shop.excalibur());
        list.addAll(items.holyArmor());
        list.add(items.spawnerBox(10));
        list.add(items.check(3000));
        list.add(items.renameTicket());
        list.add(Shop.elytra());
        list.add(Shop.elytra());
        ItemStack charm = shop.charm();
        charm.setAmount(15);
        list.add(charm);
        return list;
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        String kind = items.kind(e.getItemInHand());
        if (kind != null && !kind.equals("spawner")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onUseOnEntity(PlayerInteractEntityEvent e) { // 변경권(이름표)을 몹에게 쓰지 않게
        if (items.kind(e.getPlayer().getInventory().getItem(e.getHand())) != null) e.setCancelled(true);
    }

    // ---------- 신성한 갑옷 ----------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID
                || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        for (ItemStack piece : p.getInventory().getArmorContents()) {
            if (!"holy".equals(items.kind(piece))) return;
        }
        e.setDamage(e.getDamage() * 0.9);
    }

    // ---------- 이름 변경 ----------

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Player p = e.getPlayer();
        if (!renaming.remove(p.getUniqueId())) return;
        e.setCancelled(true);
        String name = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> rename(p, name));
    }

    private void rename(Player p, String name) {
        if (name.equals("취소")) {
            SmpPlugin.msg(p, "이름 변경을 취소했습니다.", NamedTextColor.YELLOW);
            return;
        }
        int length = name.codePointCount(0, name.length());
        if (length < 1 || length > 16 || name.contains("§") || name.codePoints().anyMatch(
                c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            SmpPlugin.msg(p, "띄어쓰기 없이 1~16자로 입력하세요. 변경권을 다시 우클릭하세요.", NamedTextColor.RED);
            return;
        }
        if (taken(p, name)) {
            SmpPlugin.msg(p, "이미 다른 사람이 쓰는 이름입니다.", NamedTextColor.RED);
            return;
        }
        ItemStack[] contents = p.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            if (!"rename".equals(items.kind(contents[i]))) continue;
            ItemStack ticket = contents[i];
            ticket.setAmount(ticket.getAmount() - 1);
            p.getInventory().setItem(i, ticket.getAmount() <= 0 ? null : ticket);
            nicks.set(p.getUniqueId().toString(), name);
            try {
                nicks.save(file);
            } catch (IOException ex) {
                plugin.getLogger().severe("nicks.yml 저장 실패: " + ex.getMessage());
            }
            apply(p);
            p.saveData();
            SmpPlugin.msg(p, "이름이 '" + name + "'(으)로 바뀌었습니다.", NamedTextColor.GREEN);
            return;
        }
        SmpPlugin.msg(p, "이름 변경권이 없습니다.", NamedTextColor.RED);
    }

    private boolean taken(Player p, String name) {
        for (OfflinePlayer other : Bukkit.getOfflinePlayers()) {
            if (!other.getUniqueId().equals(p.getUniqueId()) && name.equalsIgnoreCase(other.getName())) return true;
        }
        for (String id : nicks.getKeys(false)) {
            if (!id.equals(p.getUniqueId().toString()) && name.equalsIgnoreCase(nicks.getString(id))) return true;
        }
        return false;
    }

    private void apply(Player p) {
        String nick = nicks.getString(p.getUniqueId().toString());
        if (nick == null) return;
        p.displayName(Component.text(nick));
        p.playerListName(Component.text(nick));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        apply(e.getPlayer());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) return false;
        for (String id : nicks.getKeys(false)) {
            if (args[0].equalsIgnoreCase(nicks.getString(id))) {
                String real = Bukkit.getOfflinePlayer(UUID.fromString(id)).getName();
                SmpPlugin.msg(sender, args[0] + "의 마크 닉네임: " + real, NamedTextColor.YELLOW);
                return true;
            }
        }
        SmpPlugin.msg(sender, "그런 변경 닉네임이 없습니다.", NamedTextColor.RED);
        return true;
    }
}
