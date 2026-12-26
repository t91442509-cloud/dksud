package kr.smp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** 플러그인 전용 아이템 만들기와 구분 */
final class Items {
    private final NamespacedKey kindKey;
    private final NamespacedKey valueKey;

    Items(SmpPlugin plugin) {
        this.kindKey = new NamespacedKey(plugin, "custom_item");
        this.valueKey = new NamespacedKey(plugin, "custom_value");
    }

    String kind(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(kindKey, PersistentDataType.STRING);
    }

    String value(ItemStack item) {
        return item.getItemMeta().getPersistentDataContainer().get(valueKey, PersistentDataType.STRING);
    }

    private ItemStack custom(Material material, String kind, String value, String name,
                             NamedTextColor color, String... lines) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Menu.plain(name, color));
        meta.lore(Arrays.stream(lines).map(l -> Menu.plain(l, NamedTextColor.GRAY)).toList());
        meta.getPersistentDataContainer().set(kindKey, PersistentDataType.STRING, kind);
        if (value != null) meta.getPersistentDataContainer().set(valueKey, PersistentDataType.STRING, value);
        item.setItemMeta(meta);
        return item;
    }

    ItemStack spawnerBox(int amount) {
        ItemStack item = custom(Material.NAUTILUS_SHELL, "box", null, "스포너 랜덤박스", NamedTextColor.LIGHT_PURPLE,
                "우클릭: 스포너 1개 획득", "철골렘 40% / 팬텀 30% / 워든 18%", "위더 9% / 엔더드래곤 3%");
        item.setAmount(amount);
        return item;
    }

    ItemStack spawner(Spawners.Type type) {
        return custom(Material.SPAWNER, "spawner", type.name(), type.label + " 스포너", NamedTextColor.GOLD,
                "접속 중 10분마다 " + type.income + "코인", "설치한 스포너에 Shift+우클릭: 중첩");
    }

    ItemStack renameTicket() {
        return custom(Material.NAME_TAG, "rename", null, "이름 변경권", NamedTextColor.GREEN,
                "우클릭 후 채팅에 새 이름 입력");
    }

    ItemStack check(long coins) {
        return custom(Material.PAPER, "check", Long.toString(coins), coins + "코인 수표", NamedTextColor.YELLOW,
                "우클릭: 코인으로 바꾸기");
    }

    ItemStack firstPackage() {
        return custom(Material.CHEST_MINECART, "package", null, "첫 패키지", NamedTextColor.AQUA,
                "우클릭: 내용물 받기 (빈 칸 13개 필요)");
    }

    private static ItemStack enchanted(ItemStack item, Map<Enchantment, Integer> enchants) {
        enchants.forEach(item::addUnsafeEnchantment);
        item.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
        item.addUnsafeEnchantment(Enchantment.MENDING, 1);
        return item;
    }

    static ItemStack fullSword(ItemStack sword) {
        return enchanted(sword, Map.of(Enchantment.SHARPNESS, 5, Enchantment.LOOTING, 3,
                Enchantment.SWEEPING_EDGE, 3, Enchantment.FIRE_ASPECT, 2));
    }

    private ItemStack holy(Material material, String name, Map<Enchantment, Integer> enchants) {
        return enchanted(custom(material, "holy", null, name, NamedTextColor.GOLD,
                "네 부위를 모두 입으면 받는 피해 10% 감소"), enchants);
    }

    List<ItemStack> holyArmor() {
        return List.of(
                holy(Material.NETHERITE_HELMET, "신성한 모자", Map.of(Enchantment.PROTECTION, 4,
                        Enchantment.RESPIRATION, 3, Enchantment.AQUA_AFFINITY, 1)),
                holy(Material.NETHERITE_CHESTPLATE, "신성한 흉갑", Map.of(Enchantment.PROTECTION, 4)),
                holy(Material.NETHERITE_LEGGINGS, "신성한 레깅스", Map.of(Enchantment.PROTECTION, 4)),
                holy(Material.NETHERITE_BOOTS, "신성한 부츠", Map.of(Enchantment.PROTECTION, 4,
                        Enchantment.FEATHER_FALLING, 4, Enchantment.DEPTH_STRIDER, 3)));
    }

    /** 같은 포션 27개가 꽉 찬 셜커상자 */
    ItemStack potionBox(Material shulker, PotionType type, String name) {
        ItemStack potion = new ItemStack(Material.POTION);
        PotionMeta potionMeta = (PotionMeta) potion.getItemMeta();
        potionMeta.setBasePotionType(type);
        potion.setItemMeta(potionMeta);

        ItemStack box = new ItemStack(shulker);
        BlockStateMeta meta = (BlockStateMeta) box.getItemMeta();
        ShulkerBox state = (ShulkerBox) meta.getBlockState();
        for (int slot = 0; slot < 27; slot++) state.getInventory().setItem(slot, potion.clone());
        meta.setBlockState(state);
        meta.displayName(Menu.plain(name, NamedTextColor.AQUA));
        box.setItemMeta(meta);
        return box;
    }
}
