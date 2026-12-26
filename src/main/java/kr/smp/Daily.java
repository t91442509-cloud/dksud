package kr.smp;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.time.LocalDate;
import java.time.ZoneId;

/** 일일 보상: 하루 합쳐서 1시간 접속 (한국 시간 자정 초기화) */
final class Daily {
    private static final int NEEDED_SECONDS = 3600;

    private final Economy economy;
    private final Shop shop;
    private final NamespacedKey dayKey;
    private final NamespacedKey secondsKey;
    private final NamespacedKey claimedKey;
    private final NamespacedKey streakKey;

    Daily(SmpPlugin plugin, Economy economy, Shop shop) {
        this.economy = economy;
        this.shop = shop;
        this.dayKey = new NamespacedKey(plugin, "daily_day");
        this.secondsKey = new NamespacedKey(plugin, "daily_seconds");
        this.claimedKey = new NamespacedKey(plugin, "daily_claimed");
        this.streakKey = new NamespacedKey(plugin, "daily_streak");
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Seoul"));
    }

    private int seconds(Player p) {
        PersistentDataContainer data = p.getPersistentDataContainer();
        if (!today().toString().equals(data.get(dayKey, PersistentDataType.STRING))) {
            data.set(dayKey, PersistentDataType.STRING, today().toString());
            data.set(secondsKey, PersistentDataType.INTEGER, 0);
        }
        return data.getOrDefault(secondsKey, PersistentDataType.INTEGER, 0);
    }

    void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            int now = seconds(p) + 1;
            p.getPersistentDataContainer().set(secondsKey, PersistentDataType.INTEGER, now);
            if (now == NEEDED_SECONDS) {
                SmpPlugin.msg(p, "일일 보상을 받을 수 있습니다! Shift+F → 일일 보상", NamedTextColor.GREEN);
            }
        }
    }

    void open(Player p) {
        String claimed = p.getPersistentDataContainer().get(claimedKey, PersistentDataType.STRING);
        int left = Math.max(0, NEEDED_SECONDS - seconds(p));
        String state = today().toString().equals(claimed) ? "오늘은 이미 받았습니다"
                : left > 0 ? (left + 59) / 60 + "분 더 접속하면 받을 수 있어요" : "클릭해서 받기";
        Menu menu = new Menu(27, "일일 보상");
        menu.button(13, Menu.icon(Material.CHEST_MINECART, "오늘의 보상", state,
                "250코인, 악명 점수 30", "황금사과 4, 폭죽 32, 진주 8",
                "7일 연속: 토템 1 + 수선 부적 1"), c -> claim(p));
        p.openInventory(menu.getInventory());
    }

    private void claim(Player p) {
        PersistentDataContainer data = p.getPersistentDataContainer();
        String claimed = data.get(claimedKey, PersistentDataType.STRING);
        if (today().toString().equals(claimed) || seconds(p) < NEEDED_SECONDS) return;
        long free = java.util.Arrays.stream(p.getInventory().getStorageContents())
                .filter(i -> i == null || i.getType() == Material.AIR).count();
        if (free < 5) {
            SmpPlugin.msg(p, "인벤토리를 5칸 비워주세요.", NamedTextColor.RED);
            return;
        }
        int streak = today().minusDays(1).toString().equals(claimed)
                ? data.getOrDefault(streakKey, PersistentDataType.INTEGER, 0) + 1 : 1;
        data.set(claimedKey, PersistentDataType.STRING, today().toString());
        data.set(streakKey, PersistentDataType.INTEGER, streak);

        economy.add(p, 250);
        economy.addPoints(p, 30);
        ItemStack rockets = Shop.rockets();
        rockets.setAmount(32);
        p.getInventory().addItem(new ItemStack(Material.GOLDEN_APPLE, 4), rockets,
                new ItemStack(Material.ENDER_PEARL, 8));
        if (streak % 7 == 0) {
            p.getInventory().addItem(new ItemStack(Material.TOTEM_OF_UNDYING), shop.charm());
            SmpPlugin.msg(p, "7일 연속 출석 보너스!", NamedTextColor.GOLD);
        }
        p.saveData();
        p.closeInventory();
        SmpPlugin.msg(p, "일일 보상을 받았습니다! (연속 " + streak + "일)", NamedTextColor.GREEN);
    }
}
