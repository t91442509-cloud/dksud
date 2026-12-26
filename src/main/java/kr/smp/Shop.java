package kr.smp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** 상점(인챈트/음식/중요) 과 수선 부적 */
final class Shop implements Listener, CommandExecutor {
    private static final long CHARM_COOLDOWN_MS = 30 * 60 * 1000L;

    private final SmpPlugin plugin;
    private final Items items;
    private final Economy economy;
    private final CombatManager combat;
    private final TeleportManager teleport;
    private final Storage storage;
    private final Ability ability;
    private final NamespacedKey soldKey;    // 월드에 저장: 코인으로 팔린 서리불꽃 수
    private final NamespacedKey boughtKey;  // 플레이어: 코인으로 이미 샀는지
    private final NamespacedKey charmKey;
    private final NamespacedKey charmUsedKey;

    private record Sale(Material material, int amount, long price) { }

    private record Product(long price, Supplier<ItemStack> item) { }

    Shop(SmpPlugin plugin, Economy economy, CombatManager combat, TeleportManager teleport, Storage storage, Ability ability, Items items) {
        this.plugin = plugin;
        this.items = items;
        this.ability = ability;
        this.soldKey = new NamespacedKey(plugin, "frostflame_sold");
        this.boughtKey = new NamespacedKey(plugin, "frostflame_bought");
        this.teleport = teleport;
        this.storage = storage;
        this.economy = economy;
        this.combat = combat;
        this.charmKey = new NamespacedKey(plugin, "repair_charm");
        this.charmUsedKey = new NamespacedKey(plugin, "repair_charm_used");
    }

    // ---------- 상품 목록 ----------

    private static Product enchant(long price, Enchantment enchant, int level) {
        return new Product(price, () -> book(enchant, level));
    }

    private static Product stack(long price, Material material, int amount) {
        return new Product(price, () -> new ItemStack(material, amount));
    }

    private static final List<Product> BOOKS = List.of(
            // 공용
            enchant(500, Enchantment.MENDING, 1), enchant(150, Enchantment.UNBREAKING, 3),
            // 갑옷
            enchant(300, Enchantment.PROTECTION, 4), enchant(200, Enchantment.PROJECTILE_PROTECTION, 4),
            enchant(150, Enchantment.FIRE_PROTECTION, 4), enchant(150, Enchantment.FEATHER_FALLING, 4),
            enchant(150, Enchantment.RESPIRATION, 3), enchant(100, Enchantment.AQUA_AFFINITY, 1),
            enchant(150, Enchantment.DEPTH_STRIDER, 3),
            // 칼
            enchant(300, Enchantment.SHARPNESS, 5), enchant(150, Enchantment.SMITE, 5),
            enchant(300, Enchantment.LOOTING, 3), enchant(150, Enchantment.SWEEPING_EDGE, 3),
            enchant(250, Enchantment.FIRE_ASPECT, 2), enchant(100, Enchantment.KNOCKBACK, 2),
            // 도구
            enchant(200, Enchantment.EFFICIENCY, 5), enchant(400, Enchantment.FORTUNE, 3),
            enchant(200, Enchantment.SILK_TOUCH, 1),
            // 활, 석궁
            enchant(300, Enchantment.POWER, 5), enchant(100, Enchantment.PUNCH, 2),
            enchant(150, Enchantment.FLAME, 1), enchant(200, Enchantment.INFINITY, 1),
            enchant(100, Enchantment.QUICK_CHARGE, 3), enchant(150, Enchantment.MULTISHOT, 1),
            enchant(100, Enchantment.PIERCING, 4),
            // 삼지창, 낚싯대
            enchant(150, Enchantment.LOYALTY, 3), enchant(150, Enchantment.IMPALING, 5),
            enchant(50, Enchantment.LURE, 3), enchant(50, Enchantment.LUCK_OF_THE_SEA, 3));

    private static final List<Product> FOODS = List.of(
            stack(5, Material.BREAD, 32), stack(8, Material.BAKED_POTATO, 32),
            stack(10, Material.COOKED_BEEF, 32), stack(10, Material.COOKED_PORKCHOP, 32),
            stack(5, Material.CAKE, 1), stack(30, Material.GOLDEN_CARROT, 32),
            stack(40, Material.GOLDEN_APPLE, 8));

    private List<Product> important() {
        return List.of(
                stack(10, Material.DIAMOND, 1), stack(640, Material.DIAMOND, 64),
                stack(50, Material.NETHERITE_INGOT, 1), stack(500, Material.NETHERITE_INGOT, 10),
                stack(400, Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, 1),
                new Product(2000, Shop::elytra), stack(1500, Material.TRIDENT, 1),
                stack(300, Material.TOTEM_OF_UNDYING, 1), stack(30, Material.ENDER_PEARL, 16),
                new Product(30, Shop::rockets), new Product(400, this::charm),
                stack(200, Material.SHULKER_SHELL, 2));
    }

    // (아이템, 묶음 갯수, 묶음 가격)
    private static final List<Sale> SALES = List.of(
            // 광물
            new Sale(Material.DIAMOND, 1, 5), new Sale(Material.DIAMOND_BLOCK, 1, 45),
            new Sale(Material.NETHERITE_INGOT, 1, 25), new Sale(Material.NETHERITE_BLOCK, 1, 225),
            new Sale(Material.ANCIENT_DEBRIS, 1, 5), new Sale(Material.IRON_INGOT, 8, 1),
            new Sale(Material.GOLD_INGOT, 4, 1), new Sale(Material.EMERALD, 16, 1),
            new Sale(Material.COAL, 32, 1),
            new Sale(Material.COPPER_INGOT, 64, 1), new Sale(Material.REDSTONE, 32, 1),
            new Sale(Material.LAPIS_LAZULI, 32, 1), new Sale(Material.QUARTZ, 32, 1),
            // 농작물, 나무
            new Sale(Material.WHEAT, 64, 1), new Sale(Material.CARROT, 64, 1),
            new Sale(Material.POTATO, 64, 1), new Sale(Material.SUGAR_CANE, 64, 1),
            new Sale(Material.PUMPKIN, 32, 1), new Sale(Material.MELON_SLICE, 64, 1),
            new Sale(Material.OAK_LOG, 64, 1), new Sale(Material.SPRUCE_LOG, 64, 1),
            // 몬스터, 희귀품
            new Sale(Material.ROTTEN_FLESH, 64, 1), new Sale(Material.BONE, 32, 1),
            new Sale(Material.STRING, 32, 1), new Sale(Material.GUNPOWDER, 16, 1),
            new Sale(Material.ENDER_PEARL, 16, 10), new Sale(Material.BLAZE_ROD, 4, 1),
            new Sale(Material.GHAST_TEAR, 1, 3), new Sale(Material.SHULKER_SHELL, 1, 40),
            new Sale(Material.NETHER_STAR, 1, 300));

    private static ItemStack book(Enchantment enchant, int level) {
        ItemStack item = new ItemStack(Material.ENCHANTED_BOOK);
        EnchantmentStorageMeta meta = (EnchantmentStorageMeta) item.getItemMeta();
        meta.addStoredEnchant(enchant, level, false);
        item.setItemMeta(meta);
        return item;
    }

    static ItemStack elytra() {
        ItemStack item = new ItemStack(Material.ELYTRA);
        item.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
        item.addUnsafeEnchantment(Enchantment.MENDING, 1);
        return item;
    }

    static ItemStack rockets() {
        ItemStack item = new ItemStack(Material.FIREWORK_ROCKET, 64);
        FireworkMeta meta = (FireworkMeta) item.getItemMeta();
        meta.setPower(1);
        item.setItemMeta(meta);
        return item;
    }

    ItemStack charm() {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Menu.plain("수선 부적", NamedTextColor.AQUA));
        meta.lore(List.of(Menu.plain("우클릭: 입은 갑옷 내구도 전부 회복", NamedTextColor.GRAY),
                Menu.plain("쿨타임 30분, 1회용", NamedTextColor.GRAY)));
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(charmKey, PersistentDataType.BOOLEAN, true);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isCharm(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(charmKey);
    }

    // ---------- 상점 화면 ----------

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (combat.inCombat(p)) {
            SmpPlugin.msg(p, "컴뱃 중에는 상점을 열 수 없습니다!", NamedTextColor.RED);
            return true;
        }
        open(p);
        return true;
    }

    ItemStack excalibur() {
        return ability.createExcalibur();
    }

    /** 크리스마스 이벤트: 정해진 시각까지 팔 때 받는 돈 2배 */
    private long sellMultiplier() {
        String until = plugin.getConfig().getString("event.double-sell-until", "");
        try {
            return java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul"))
                    .isBefore(java.time.LocalDateTime.parse(until)) ? 2 : 1;
        } catch (java.time.format.DateTimeParseException ex) {
            return 1;
        }
    }

    private void openSpecial(Player p) {
        Menu menu = new Menu(27, "특별 상점");
        menu.button(10, Menu.labeled(items.spawnerBox(10), "10개: 1000코인"),
                c -> purchase(p, 1000, 0, items.spawnerBox(10)));
        menu.button(12, Menu.labeled(items.spawnerBox(10), "10개: 악명 코인 1000개"),
                c -> purchase(p, 0, 1000, items.spawnerBox(10)));
        menu.button(16, Menu.labeled(items.renameTicket(), "가격: 300코인"),
                c -> purchase(p, 300, 0, items.renameTicket()));
        menu.button(22, Menu.icon(Material.ARROW, "뒤로"), c -> open(p));
        p.openInventory(menu.getInventory());
    }

    private void openPackages(Player p) {
        Menu menu = new Menu(27, "패키지 상점");
        menu.button(13, Menu.labeled(items.firstPackage(), "코인 30000 + 악명 코인 5000",
                        "신속 II / 힘 II 포션 셜커 각 1", "엑스칼리버, 신성한 갑옷 세트",
                        "스포너 랜덤박스 10, 3000코인 수표", "이름 변경권, 겉날개 2, 수선 부적 15"),
                c -> purchase(p, 30_000, 5_000, items.firstPackage()));
        menu.button(22, Menu.icon(Material.ARROW, "뒤로"), c -> open(p));
        p.openInventory(menu.getInventory());
    }

    private void purchase(Player p, long coins, long infamy, ItemStack item) {
        if (economy.get(p) < coins || economy.infamy(p) < infamy) {
            SmpPlugin.msg(p, "재화가 부족합니다.", NamedTextColor.RED);
            return;
        }
        if (p.getInventory().firstEmpty() == -1) {
            SmpPlugin.msg(p, "인벤토리에 빈 칸이 필요합니다.", NamedTextColor.RED);
            return;
        }
        if (coins > 0) economy.add(p, -coins);
        if (infamy > 0) economy.addInfamy(p, -infamy);
        p.getInventory().addItem(item);
        p.saveData();
        SmpPlugin.msg(p, "구매 완료!", NamedTextColor.GREEN);
    }

    void open(Player p) {
        Menu menu = new Menu(27, "상점");
        menu.button(10, Menu.icon(Material.ENCHANTED_BOOK, "인챈트 상점"),
                c -> openGoods(p, "인챈트 상점", BOOKS));
        menu.button(12, Menu.icon(Material.COOKED_BEEF, "음식 상점"),
                c -> openGoods(p, "음식 상점", FOODS));
        menu.button(14, Menu.icon(Material.DIAMOND, "중요 상점"),
                c -> openImportant(p));
        menu.button(16, Menu.icon(Material.EMERALD, "판매 상점", "내 아이템 팔기"),
                c -> openSales(p));
        menu.button(22, Menu.icon(Material.NETHERITE_SWORD, "능력 상점"), c -> openAbility(p));
        menu.button(20, Menu.icon(Material.SPAWNER, "특별 상점", "스포너 랜덤박스, 이름 변경권"), c -> openSpecial(p));
        menu.button(24, Menu.icon(Material.BUNDLE, "패키지 상점"), c -> openPackages(p));
        p.openInventory(menu.getInventory());
    }

    private void openGoods(Player p, String title, List<Product> goods) {
        Menu menu = new Menu(54, title);
        int slot = 0;
        for (Product product : new ArrayList<>(goods)) {
            menu.button(slot++, Menu.labeled(product.item().get(), "가격: " + product.price() + "코인"),
                    click -> buy(p, product));
        }
        menu.button(49, Menu.icon(Material.ARROW, "뒤로"), c -> open(p));
        p.openInventory(menu.getInventory());
    }

    private static final long HOME_PRICE = 500;
    private static final long STORAGE_PRICE = 1500;
    private static final int MAX_HOMES = 10;

    private void openImportant(Player p) {
        openGoods(p, "중요 상점", important());
        if (!(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu menu)) return;
        menu.button(27, Menu.icon(Material.RED_BED, "집 추가권", "가격: " + HOME_PRICE + "코인",
                        "현재 " + teleport.maxHomes(p) + " / " + MAX_HOMES + "개"),
                c -> upgrade(p, HOME_PRICE, teleport.maxHomes(p) < MAX_HOMES, () -> teleport.addHomeSlot(p)));
        menu.button(28, Menu.icon(Material.BARREL, "창고 추가권", "가격: " + STORAGE_PRICE + "코인",
                        "현재 " + storage.count(p) + " / " + Storage.MAX + "개"),
                c -> upgrade(p, STORAGE_PRICE, storage.count(p) < Storage.MAX, () -> storage.addOne(p)));
    }

    /** 추가권은 아이템 없이 사는 즉시 적용 */
    private void upgrade(Player p, long price, boolean allowed, Runnable apply) {
        if (!allowed) {
            SmpPlugin.msg(p, "이미 최대입니다.", NamedTextColor.RED);
            return;
        }
        if (economy.get(p) < price) {
            SmpPlugin.msg(p, "코인이 부족합니다.", NamedTextColor.RED);
            return;
        }
        economy.add(p, -price);
        apply.run();
        p.saveData();
        SmpPlugin.msg(p, "추가 완료!", NamedTextColor.GREEN);
        openImportant(p);
    }

    private static final int COIN_STOCK = 4;
    private static final long SWORD_COINS = 5000;
    private static final long SWORD_INFAMY = 3000;

    private int swordsSold() {
        return Bukkit.getWorlds().get(0).getPersistentDataContainer()
                .getOrDefault(soldKey, PersistentDataType.INTEGER, 0);
    }

    private void openAbility(Player p) {
        Menu menu = new Menu(27, "능력 상점");
        menu.button(11, Menu.labeled(ability.createSword(), "코인 " + SWORD_COINS + "개로 구매",
                "남은 재고: " + Math.max(0, COIN_STOCK - swordsSold()) + " / " + COIN_STOCK, "1인당 1개, 재입고 없음"),
                c -> buySword(p, true));
        menu.button(15, Menu.labeled(ability.createSword(), "악명 코인 " + SWORD_INFAMY + "개로 구매", "수량 제한 없음"),
                c -> buySword(p, false));
        menu.button(22, Menu.icon(Material.ARROW, "뒤로"), c -> open(p));
        p.openInventory(menu.getInventory());
    }

    private void buySword(Player p, boolean withCoins) {
        if (withCoins && swordsSold() >= COIN_STOCK) {
            SmpPlugin.msg(p, "재고가 모두 팔렸습니다.", NamedTextColor.RED);
            return;
        }
        if (withCoins && p.getPersistentDataContainer().has(boughtKey)) {
            SmpPlugin.msg(p, "코인으로는 1인당 1개만 살 수 있습니다.", NamedTextColor.RED);
            return;
        }
        if (withCoins ? economy.get(p) < SWORD_COINS : economy.infamy(p) < SWORD_INFAMY) {
            SmpPlugin.msg(p, "재화가 부족합니다.", NamedTextColor.RED);
            return;
        }
        if (p.getInventory().firstEmpty() == -1) {
            SmpPlugin.msg(p, "인벤토리에 빈 칸이 필요합니다.", NamedTextColor.RED);
            return;
        }
        if (withCoins) {
            economy.add(p, -SWORD_COINS);
            Bukkit.getWorlds().get(0).getPersistentDataContainer()
                    .set(soldKey, PersistentDataType.INTEGER, swordsSold() + 1);
            p.getPersistentDataContainer().set(boughtKey, PersistentDataType.BOOLEAN, true);
        } else {
            economy.addInfamy(p, -SWORD_INFAMY);
        }
        p.getInventory().addItem(ability.createSword());
        p.saveData();
        SmpPlugin.msg(p, "서리불꽃을 구매했습니다!", NamedTextColor.AQUA);
        openAbility(p);
    }

    private void openSales(Player p) {
        Menu menu = new Menu(54, "판매 상점");
        int slot = 0;
        for (Sale sale : SALES) {
            menu.button(slot++, Menu.labeled(new ItemStack(sale.material()),
                    "팔기: " + sale.amount() + "개 = " + (sale.price() * sellMultiplier()) + "코인"
                            + (sellMultiplier() > 1 ? " (이벤트 2배!)" : ""), "클릭 한 묶음 / 쉬프트+클릭 전부"),
                    click -> sell(p, sale, click.isShiftClick()));
        }
        menu.button(49, Menu.icon(Material.ARROW, "뒤로"), c -> open(p));
        p.openInventory(menu.getInventory());
    }

    private void sell(Player p, Sale sale, boolean all) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] items = inv.getStorageContents();
        int total = 0;
        for (ItemStack item : items) {
            // 이름을 붙이는 등 특수한 아이템은 팔지 않음
            if (item != null && item.getType() == sale.material() && !item.hasItemMeta()) total += item.getAmount();
        }
        int bundles = all ? total / sale.amount() : Math.min(1, total / sale.amount());
        if (bundles == 0) {
            SmpPlugin.msg(p, "최소 " + sale.amount() + "개가 필요합니다.", NamedTextColor.RED);
            return;
        }
        int left = bundles * sale.amount();
        for (int i = 0; i < items.length && left > 0; i++) {
            ItemStack item = items[i];
            if (item == null || item.getType() != sale.material() || item.hasItemMeta()) continue;
            int take = Math.min(left, item.getAmount());
            left -= take;
            item.setAmount(item.getAmount() - take);
            inv.setItem(i, item.getAmount() <= 0 ? null : item);
        }
        long money = bundles * sale.price() * sellMultiplier();
        economy.add(p, money);
        SmpPlugin.msg(p, (bundles * sale.amount()) + "개를 팔아 " + money + "코인을 받았습니다.", NamedTextColor.GREEN);
    }

    private void buy(Player p, Product product) {
        if (economy.get(p) < product.price()) {
            SmpPlugin.msg(p, "코인이 부족합니다.", NamedTextColor.RED);
            return;
        }
        if (p.getInventory().firstEmpty() == -1) {
            SmpPlugin.msg(p, "인벤토리에 빈 칸이 필요합니다.", NamedTextColor.RED);
            return;
        }
        economy.add(p, -product.price());
        p.getInventory().addItem(product.item().get());
        SmpPlugin.msg(p, "구매 완료!", NamedTextColor.GREEN);
    }

    // ---------- 수선 부적 (컴뱃 중에도 사용 가능) ----------

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        Action action = e.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack held = e.getItem();
        EquipmentSlot hand = e.getHand();
        if (hand == null || !isCharm(held)) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setUseInteractedBlock(Event.Result.DENY);

        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        long last = p.getPersistentDataContainer().getOrDefault(charmUsedKey, PersistentDataType.LONG, 0L);
        long wait = last + CHARM_COOLDOWN_MS - now;
        if (wait > 0) {
            SmpPlugin.msg(p, "수선 부적 쿨타임: " + (wait / 60000) + "분 " + (wait / 1000 % 60) + "초", NamedTextColor.RED);
            return;
        }
        ItemStack[] armor = p.getInventory().getArmorContents();
        boolean repaired = false;
        for (ItemStack piece : armor) {
            if (piece == null || !(piece.getItemMeta() instanceof Damageable meta) || meta.getDamage() == 0) continue;
            meta.setDamage(0);
            piece.setItemMeta(meta);
            repaired = true;
        }
        if (!repaired) {
            SmpPlugin.msg(p, "수리할 갑옷이 없습니다.", NamedTextColor.RED);
            return;
        }
        p.getInventory().setArmorContents(armor);
        held.setAmount(held.getAmount() - 1);
        p.getInventory().setItem(hand, held.getAmount() <= 0 ? null : held);
        p.getPersistentDataContainer().set(charmUsedKey, PersistentDataType.LONG, now);
        SmpPlugin.msg(p, "갑옷 내구도가 모두 회복되었습니다!", NamedTextColor.AQUA);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isCharm(e.getItemInHand())) e.setCancelled(true);
    }
}
