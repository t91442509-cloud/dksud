package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * 개인 창고 (54칸). 내용은 플레이어 데이터에 저장해서
 * 인벤토리와 창고가 항상 같은 파일에 함께 저장되게 함
 */
final class Storage implements Listener {
    static final int MAX = 5;

    private final SmpPlugin plugin;
    private final CombatManager combat;
    private final NamespacedKey countKey;

    Storage(SmpPlugin plugin, CombatManager combat) {
        this.plugin = plugin;
        this.combat = combat;
        this.countKey = new NamespacedKey(plugin, "storage_count");
    }

    static final class Box implements InventoryHolder {
        private final int number;
        private Inventory inventory;

        private Box(int number) {
            this.number = number;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    int count(Player p) {
        return p.getPersistentDataContainer().getOrDefault(countKey, PersistentDataType.INTEGER, 1);
    }

    void addOne(Player p) {
        p.getPersistentDataContainer().set(countKey, PersistentDataType.INTEGER, count(p) + 1);
    }

    private NamespacedKey itemsKey(int number) {
        return new NamespacedKey(plugin, "storage_" + number);
    }

    /** 창고가 하나면 바로 열고, 여러 개면 고르는 화면 */
    void openList(Player p) {
        if (count(p) == 1) {
            open(p, 1);
            return;
        }
        Menu menu = new Menu(27, "창고 선택");
        for (int i = 1; i <= count(p); i++) {
            int number = i;
            menu.button(10 + i, Menu.icon(Material.CHEST, "창고 " + number), c -> open(p, number));
        }
        p.openInventory(menu.getInventory());
    }

    private void open(Player p, int number) {
        if (combat.inCombat(p)) {
            SmpPlugin.msg(p, "컴뱃 중에는 창고를 쓸 수 없습니다!", NamedTextColor.RED);
            return;
        }
        Box box = new Box(number);
        box.inventory = Bukkit.createInventory(box, 54, Component.text("창고 " + number));
        byte[] saved = p.getPersistentDataContainer().get(itemsKey(number), PersistentDataType.BYTE_ARRAY);
        if (saved != null) box.inventory.setContents(ItemStack.deserializeItemsFromBytes(saved));
        p.openInventory(box.inventory);
    }

    private void store(Player p, Box box) {
        p.getPersistentDataContainer().set(itemsKey(box.number), PersistentDataType.BYTE_ARRAY,
                ItemStack.serializeItemsAsBytes(box.inventory.getContents()));
    }

    private void storeLater(Player p, Box box) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() == box) store(p, box);
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Box box && e.getWhoClicked() instanceof Player p) {
            if (combat.inCombat(p)) e.setCancelled(true);
            else storeLater(p, box);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Box box && e.getWhoClicked() instanceof Player p) {
            storeLater(p, box);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) { // 창 닫기, 접속 종료, 컴뱃 걸림
        if (e.getInventory().getHolder() instanceof Box box && e.getPlayer() instanceof Player p) {
            store(p, box);
        }
    }

    /** 서버 종료 전에 열려 있는 창고 저장 */
    void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Box box) {
                store(p, box);
                p.closeInventory();
            }
        }
    }
}
