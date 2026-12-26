package kr.smp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 유저상점. market.yml 에 저장 */
final class Market implements Listener, CommandExecutor {
    private static final int PER_PLAYER = 10;
    private static final int PAGE = 45;

    private final SmpPlugin plugin;
    private final Economy economy;
    private final CombatManager combat;
    private final File file;
    private final YamlConfiguration data;

    Market(SmpPlugin plugin, Economy economy, CombatManager combat) {
        this.plugin = plugin;
        this.economy = economy;
        this.combat = combat;
        this.file = new File(plugin.getDataFolder(), "market.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    private List<String> ids() {
        ConfigurationSection s = data.getConfigurationSection("listings");
        return s == null ? new ArrayList<>() : new ArrayList<>(s.getKeys(false));
    }

    private void save() {
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("market.yml 저장 실패: " + ex.getMessage());
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (combat.inCombat(p)) {
            SmpPlugin.msg(p, "컴뱃 중에는 유저상점을 쓸 수 없습니다!", NamedTextColor.RED);
            return true;
        }
        if (args.length == 0) {
            open(p, 0);
            return true;
        }
        if (args.length != 2) return false;
        int amount;
        long price;
        try {
            amount = Integer.parseInt(args[0]);
            price = Long.parseLong(args[1]);
        } catch (NumberFormatException ex) {
            return false;
        }
        list(p, amount, price);
        return true;
    }

    private void list(Player p, int amount, long price) {
        ItemStack held = p.getInventory().getItemInMainHand();
        if (held.getType() == Material.AIR) {
            SmpPlugin.msg(p, "팔 아이템을 손에 들어주세요.", NamedTextColor.RED);
            return;
        }
        if (amount < 1 || amount > held.getAmount() || price < 1 || price > 1_000_000_000L) {
            SmpPlugin.msg(p, "갯수는 손에 든 만큼까지, 가격은 1 이상이어야 합니다.", NamedTextColor.RED);
            return;
        }
        long mine = ids().stream()
                .filter(id -> p.getUniqueId().toString().equals(data.getString("listings." + id + ".seller")))
                .count();
        if (mine >= PER_PLAYER) {
            SmpPlugin.msg(p, "한 사람당 " + PER_PLAYER + "개까지 올릴 수 있습니다.", NamedTextColor.RED);
            return;
        }
        ItemStack item = held.clone();
        item.setAmount(amount);
        held.setAmount(held.getAmount() - amount);
        p.getInventory().setItemInMainHand(held.getAmount() <= 0 ? null : held);

        String path = "listings." + UUID.randomUUID();
        data.set(path + ".seller", p.getUniqueId().toString());
        data.set(path + ".price", price);
        data.set(path + ".item", item);
        save();
        p.saveData();
        SmpPlugin.msg(p, amount + "개를 " + price + "코인에 올렸습니다.", NamedTextColor.GREEN);
    }

    void open(Player p, int page) {
        List<String> ids = ids();
        int pages = Math.max(1, (ids.size() + PAGE - 1) / PAGE);
        int current = Math.max(0, Math.min(page, pages - 1));
        Menu menu = new Menu(54, "유저상점 " + (current + 1) + "/" + pages);
        for (int i = current * PAGE; i < Math.min(ids.size(), (current + 1) * PAGE); i++) {
            String id = ids.get(i);
            ItemStack item = data.getItemStack("listings." + id + ".item");
            String seller = data.getString("listings." + id + ".seller");
            if (item == null || seller == null) continue;
            boolean own = seller.equals(p.getUniqueId().toString());
            String name = Bukkit.getOfflinePlayer(UUID.fromString(seller)).getName();
            menu.button(i - current * PAGE, Menu.labeled(item,
                    "판매자: " + name, "가격: " + data.getLong("listings." + id + ".price") + "코인",
                    own ? "클릭하면 회수" : "클릭하면 구매"), click -> {
                take(p, id);
                open(p, current);
            });
        }
        if (current > 0) menu.button(45, Menu.icon(Material.ARROW, "이전"), c -> open(p, current - 1));
        menu.button(49, Menu.icon(Material.BOOK, "파는 방법", "아이템을 손에 들고", "/유저상점 갯수 가격"), c -> { });
        if (current < pages - 1) menu.button(53, Menu.icon(Material.ARROW, "다음"), c -> open(p, current + 1));
        p.openInventory(menu.getInventory());
    }

    /** 구매 또는 (내 물건이면) 회수 */
    private void take(Player p, String id) {
        String path = "listings." + id;
        ItemStack item = data.getItemStack(path + ".item");
        String seller = data.getString(path + ".seller");
        if (item == null || seller == null) {
            SmpPlugin.msg(p, "이미 팔린 물건입니다.", NamedTextColor.RED);
            return;
        }
        if (p.getInventory().firstEmpty() == -1) {
            SmpPlugin.msg(p, "인벤토리에 빈 칸이 필요합니다.", NamedTextColor.RED);
            return;
        }
        boolean own = seller.equals(p.getUniqueId().toString());
        long price = data.getLong(path + ".price");
        if (!own && economy.get(p) < price) {
            SmpPlugin.msg(p, "코인이 부족합니다.", NamedTextColor.RED);
            return;
        }
        data.set(path, null);
        if (!own) {
            economy.add(p, -price);
            Player online = Bukkit.getPlayer(UUID.fromString(seller));
            if (online != null) {
                economy.add(online, price);
                online.saveData();
                SmpPlugin.msg(online, p.getName() + "님이 내 물건을 샀습니다. +" + price + "코인", NamedTextColor.GREEN);
            } else { // 접속 중이 아니면 다음 접속 때 지급
                data.set("pending." + seller, data.getLong("pending." + seller) + price);
            }
        }
        save();
        p.getInventory().addItem(item);
        p.saveData();
        SmpPlugin.msg(p, own ? "물건을 회수했습니다." : "구매 완료!", NamedTextColor.GREEN);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        long money = data.getLong("pending." + p.getUniqueId());
        if (money <= 0) return;
        data.set("pending." + p.getUniqueId(), null);
        save();
        economy.add(p, money);
        p.saveData();
        SmpPlugin.msg(p, "유저상점 판매 대금 " + money + "코인을 받았습니다.", NamedTextColor.GREEN);
    }
}
