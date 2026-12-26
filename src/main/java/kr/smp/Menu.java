package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 버튼만 있는 메뉴 화면. 아이템은 절대 꺼낼 수 없음 */
final class Menu implements InventoryHolder {
    private final Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();

    Menu(int size, String title) {
        this.inventory = Bukkit.createInventory(this, size, Component.text(title));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    void button(int slot, ItemStack icon, Consumer<ClickType> action) {
        inventory.setItem(slot, icon);
        actions.put(slot, action);
    }

    static Component plain(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    static ItemStack icon(Material material, String name, String... lines) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(plain(name, NamedTextColor.GOLD));
        meta.lore(Arrays.stream(lines).map(l -> plain(l, NamedTextColor.GRAY)).toList());
        item.setItemMeta(meta);
        return item;
    }

    /** 원래 아이템 모습은 두고 설명만 덧붙인 복사본 */
    static ItemStack labeled(ItemStack original, String... lines) {
        ItemStack item = original.clone();
        ItemMeta meta = item.getItemMeta();
        List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
        for (String line : lines) lore.add(plain(line, NamedTextColor.YELLOW));
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    static final class Events implements Listener {
        private final Plugin plugin;
        private final CombatManager combat;

        Events(Plugin plugin, CombatManager combat) {
            this.plugin = plugin;
            this.combat = combat;
        }

        @EventHandler
        public void onClick(InventoryClickEvent e) {
            if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
            e.setCancelled(true);
            if (!(e.getWhoClicked() instanceof Player p)) return;
            if (!e.isLeftClick() && !e.isRightClick()) return;
            Consumer<ClickType> action = menu.actions.get(e.getRawSlot());
            if (action == null) return;
            ClickType click = e.getClick();
            // 화면을 바꾸는 작업은 다음 틱에 안전하게 실행
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!p.isOnline() || p.getOpenInventory().getTopInventory().getHolder() != menu) return;
                if (combat.inCombat(p)) {
                    p.closeInventory();
                    return;
                }
                action.accept(click);
            });
        }

        @EventHandler
        public void onDrag(InventoryDragEvent e) {
            if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
        }
    }
}
