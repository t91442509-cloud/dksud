package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** /공지 와 우편함. mail.yml 에 저장 */
final class Mail implements Listener, CommandExecutor {
    private static final int PAGE = 45;

    private final SmpPlugin plugin;
    private final File file;
    private final YamlConfiguration data;

    Mail(SmpPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "mail.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    /** OP가 보낼 아이템을 넣는 화면. 닫으면 발송 */
    private static final class Compose implements InventoryHolder {
        private final UUID target;
        private Inventory inventory;

        private Compose(UUID target) {
            this.target = target;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean admin = sender.hasPermission("smp.admin");
        if (command.getName().equals("공지")) {
            if (!admin) {
                SmpPlugin.msg(sender, "OP만 사용할 수 있습니다.", NamedTextColor.RED);
            } else if (args.length == 0) {
                return false;
            } else {
                announce(String.join(" ", args));
            }
            return true;
        }
        if (!(sender instanceof Player p)) return true;
        if (args.length == 0) {
            open(p, 0);
        } else if (args.length == 1 && args[0].equals("설정")) {
            if (admin) openTargets(p, 0);
            else SmpPlugin.msg(p, "OP만 사용할 수 있습니다.", NamedTextColor.RED);
        } else {
            return false;
        }
        return true;
    }

    private void announce(String text) {
        // 긴 글은 작은 글씨(부제목)로 보여야 화면에 안 잘림
        boolean small = text.length() > 15;
        Title title = Title.title(
                Component.text(small ? "[공지]" : text, NamedTextColor.GOLD),
                Component.text(small ? text : "", NamedTextColor.WHITE),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofMillis(700)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(title);
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            SmpPlugin.msg(p, "[공지] " + text, NamedTextColor.GOLD);
        }
    }

    private List<ItemStack> mail(UUID id) {
        List<ItemStack> list = new ArrayList<>();
        for (Object o : data.getList(id.toString(), List.of())) {
            if (o instanceof ItemStack item) list.add(item);
        }
        return list;
    }

    private void store(UUID id, List<ItemStack> list) {
        data.set(id.toString(), list.isEmpty() ? null : list);
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("mail.yml 저장 실패: " + ex.getMessage());
        }
    }

    // ---------- 받기 ----------

    void open(Player p, int page) {
        List<ItemStack> list = mail(p.getUniqueId());
        int pages = Math.max(1, (list.size() + PAGE - 1) / PAGE);
        int current = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(54, "우편함 " + (current + 1) + "/" + pages);
        for (int i = current * PAGE; i < Math.min(list.size(), (current + 1) * PAGE); i++) {
            int index = i;
            menu.button(i - current * PAGE, Menu.labeled(list.get(i), "클릭해서 받기"), c -> {
                claim(p, index);
                open(p, current);
            });
        }
        if (list.isEmpty()) menu.button(22, Menu.icon(Material.BARRIER, "받은 우편이 없습니다"), c -> { });
        if (current > 0) menu.button(45, Menu.icon(Material.ARROW, "이전"), c -> open(p, current - 1));
        if (current < pages - 1) menu.button(53, Menu.icon(Material.ARROW, "다음"), c -> open(p, current + 1));
        p.openInventory(menu.getInventory());
    }

    private void claim(Player p, int index) {
        List<ItemStack> list = mail(p.getUniqueId());
        if (index >= list.size()) return;
        if (p.getInventory().firstEmpty() == -1) {
            SmpPlugin.msg(p, "인벤토리에 빈 칸이 필요합니다.", NamedTextColor.RED);
            return;
        }
        ItemStack item = list.remove(index);
        store(p.getUniqueId(), list);
        p.getInventory().addItem(item);
        p.saveData();
    }

    // ---------- 보내기 (OP) ----------

    private void openTargets(Player admin, int page) {
        List<OfflinePlayer> players = Arrays.stream(Bukkit.getOfflinePlayers())
                .filter(o -> o.getName() != null)
                .sorted(Comparator.comparing((OfflinePlayer o) -> o.getName().toLowerCase()))
                .toList();
        int pages = Math.max(1, (players.size() + PAGE - 1) / PAGE);
        int current = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(54, "우편 받을 사람 " + (current + 1) + "/" + pages);
        for (int i = current * PAGE; i < Math.min(players.size(), (current + 1) * PAGE); i++) {
            OfflinePlayer target = players.get(i);
            ItemStack head = Menu.icon(Material.PLAYER_HEAD, target.getName(), "클릭해서 보내기");
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(target);
            head.setItemMeta(meta);
            menu.button(i - current * PAGE, head, c -> compose(admin, target));
        }
        if (current > 0) menu.button(45, Menu.icon(Material.ARROW, "이전"), c -> openTargets(admin, current - 1));
        if (current < pages - 1) {
            menu.button(53, Menu.icon(Material.ARROW, "다음"), c -> openTargets(admin, current + 1));
        }
        admin.openInventory(menu.getInventory());
    }

    private void compose(Player admin, OfflinePlayer target) {
        Compose compose = new Compose(target.getUniqueId());
        compose.inventory = Bukkit.createInventory(compose, 54,
                Component.text(target.getName() + "에게 보내기 (닫으면 발송)"));
        admin.openInventory(compose.inventory);
    }

    private void send(Player admin, Compose compose) {
        List<ItemStack> added = new ArrayList<>();
        for (ItemStack item : compose.inventory.getContents()) {
            if (item != null && item.getType() != Material.AIR) added.add(item.clone());
        }
        if (added.isEmpty()) return;
        compose.inventory.clear();
        List<ItemStack> list = mail(compose.target);
        list.addAll(added);
        store(compose.target, list);
        admin.saveData();
        SmpPlugin.msg(admin, "우편 " + added.size() + "칸을 보냈습니다.", NamedTextColor.GREEN);
        Player online = Bukkit.getPlayer(compose.target);
        if (online != null) {
            SmpPlugin.msg(online, "우편이 도착했습니다! Shift+F → 우편함", NamedTextColor.GREEN);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Compose compose && e.getPlayer() instanceof Player admin) {
            send(admin, compose);
        }
    }

    /** 서버 종료 전에 작성 중인 우편 보내기 */
    void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Compose compose) {
                send(p, compose);
                p.closeInventory();
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!mail(e.getPlayer().getUniqueId()).isEmpty()) {
            SmpPlugin.msg(e.getPlayer(), "받지 않은 우편이 있습니다! Shift+F → 우편함", NamedTextColor.GREEN);
        }
    }
}
