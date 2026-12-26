package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 플레이어 거래. 모든 클릭을 취소하고 아이템은 코드로만 옮겨서 복사 버그를 막음.
 * 왼쪽 = 요청한 사람(0), 오른쪽 = 받은 사람(1)
 */
final class Trade implements Listener, CommandExecutor {
    private static final int[][] MONEY_BUTTONS = {{36, 37, 38, 39}, {41, 42, 43, 44}};
    private static final long[] MONEY_STEPS = {1, 10, 100, 1000};
    private static final int[] RESET = {45, 53};
    private static final int[] MONEY_INFO = {46, 52};
    private static final int[] ACCEPT = {48, 50};
    private static final int STATUS = 49;

    private final SmpPlugin plugin;
    private final Economy economy;
    private final CombatManager combat;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Map<UUID, Long>> requests = new HashMap<>(); // 받는 사람 -> (보낸 사람, 만료)

    Trade(SmpPlugin plugin, Economy economy, CombatManager combat) {
        this.plugin = plugin;
        this.economy = economy;
        this.combat = combat;
    }

    private static final class Session implements InventoryHolder {
        Inventory inventory;
        final Player[] players = new Player[2];
        final long[] money = new long[2];
        final boolean[] accepted = new boolean[2];
        BukkitTask countdown;
        boolean closed;

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        int side(Player p) {
            return p.getUniqueId().equals(players[0].getUniqueId()) ? 0 : 1;
        }
    }

    private static List<Integer> itemSlots(int side) {
        List<Integer> slots = new ArrayList<>();
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) slots.add(row * 9 + col + side * 5);
        }
        return slots;
    }

    // ---------- 요청 ----------

    void openPlayerList(Player p) {
        Menu menu = new Menu(54, "거래할 사람 선택");
        int slot = 0;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.equals(p) || slot >= 54) continue;
            ItemStack head = Menu.icon(Material.PLAYER_HEAD, other.getName(), "클릭하면 거래 요청");
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(other);
            head.setItemMeta(meta);
            menu.button(slot++, head, click -> {
                p.closeInventory();
                request(p, other);
            });
        }
        if (slot == 0) menu.button(22, Menu.icon(Material.BARRIER, "접속 중인 다른 사람이 없습니다"), c -> { });
        p.openInventory(menu.getInventory());
    }

    private boolean available(Player p, Player other) {
        if (!other.isOnline() || other.isDead() || sessions.containsKey(other.getUniqueId())
                || sessions.containsKey(p.getUniqueId())) {
            SmpPlugin.msg(p, "지금은 거래할 수 없습니다.", NamedTextColor.RED);
            return false;
        }
        if (combat.inCombat(p) || combat.inCombat(other)) {
            SmpPlugin.msg(p, "컴뱃 중에는 거래할 수 없습니다.", NamedTextColor.RED);
            return false;
        }
        return true;
    }

    private void request(Player from, Player to) {
        if (!available(from, to)) return;
        requests.computeIfAbsent(to.getUniqueId(), k -> new HashMap<>())
                .put(from.getUniqueId(), System.currentTimeMillis() + 30_000L);
        SmpPlugin.msg(from, to.getName() + "님에게 거래 요청을 보냈습니다.", NamedTextColor.GREEN);
        SmpPlugin.msg(to, from.getName() + "님의 거래 요청이 왔습니다! (30초)", NamedTextColor.YELLOW);
        to.sendMessage(Component.text("[수락]", NamedTextColor.GREEN)
                .clickEvent(ClickEvent.runCommand("/tradeaccept " + from.getName()))
                .append(Component.text("  "))
                .append(Component.text("[거절]", NamedTextColor.RED)
                        .clickEvent(ClickEvent.runCommand("/tradedeny " + from.getName()))));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (args.length != 1) return false;
        Player from = Bukkit.getPlayerExact(args[0]);
        Map<UUID, Long> mine = requests.getOrDefault(p.getUniqueId(), new HashMap<>());
        Long end = from == null ? null : mine.get(from.getUniqueId());
        if (end == null || end < System.currentTimeMillis()) {
            SmpPlugin.msg(p, "받은 거래 요청이 없거나 만료되었습니다.", NamedTextColor.RED);
            return true;
        }
        if (command.getName().equals("tradedeny")) {
            mine.remove(from.getUniqueId());
            SmpPlugin.msg(p, "거래를 거절했습니다.", NamedTextColor.YELLOW);
            SmpPlugin.msg(from, p.getName() + "님이 거래를 거절했습니다.", NamedTextColor.RED);
            return true;
        }
        if (!available(p, from)) return true;
        mine.remove(from.getUniqueId());
        start(from, p);
        return true;
    }

    // ---------- 거래 화면 ----------

    private void start(Player a, Player b) {
        // 열려 있던 화면과 커서 아이템을 먼저 정리
        a.closeInventory();
        b.closeInventory();
        Session s = new Session();
        s.players[0] = a;
        s.players[1] = b;
        s.inventory = Bukkit.createInventory(s, 54, Component.text(a.getName() + " ↔ " + b.getName()));
        for (int slot = 0; slot < 54; slot++) {
            if (slot >= 36 || slot % 9 == 4) {
                s.inventory.setItem(slot, Menu.icon(Material.GRAY_STAINED_GLASS_PANE, " "));
            }
        }
        for (int side = 0; side < 2; side++) {
            for (int i = 0; i < 4; i++) {
                s.inventory.setItem(MONEY_BUTTONS[side][i],
                        Menu.icon(Material.GOLD_NUGGET, "+" + MONEY_STEPS[i] + "코인"));
            }
            s.inventory.setItem(RESET[side], Menu.icon(Material.BARRIER, "돈 0으로"));
        }
        refresh(s);
        sessions.put(a.getUniqueId(), s);
        sessions.put(b.getUniqueId(), s);
        a.openInventory(s.inventory);
        b.openInventory(s.inventory);
    }

    private void refresh(Session s) {
        for (int side = 0; side < 2; side++) {
            String name = s.players[side].getName();
            s.inventory.setItem(MONEY_INFO[side], Menu.icon(Material.GOLD_INGOT, name + ": " + s.money[side] + "코인"));
            s.inventory.setItem(ACCEPT[side], s.accepted[side]
                    ? Menu.icon(Material.LIME_WOOL, name + " 수락함", "다시 누르면 취소")
                    : Menu.icon(Material.RED_WOOL, name + " 거래 수락", "눌러서 수락"));
        }
        s.inventory.setItem(STATUS, Menu.icon(Material.CLOCK, "둘 다 수락하면 5초 뒤 거래"));
    }

    /** 내용이 바뀌면 수락과 카운트다운을 모두 취소 */
    private void changed(Session s) {
        stopCountdown(s);
        s.accepted[0] = false;
        s.accepted[1] = false;
        refresh(s);
    }

    private void stopCountdown(Session s) {
        if (s.countdown != null) s.countdown.cancel();
        s.countdown = null;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Session s)) return;
        e.setCancelled(true);
        if (s.closed || !(e.getWhoClicked() instanceof Player p)) return;
        if (!e.isLeftClick() && !e.isRightClick()) return;
        int side = s.side(p);
        int slot = e.getRawSlot();
        if (slot < 0) return;

        if (slot >= s.inventory.getSize()) { // 내 인벤토리 -> 거래창
            ItemStack item = e.getCurrentItem();
            if (item == null || item.getType() == Material.AIR || e.getClickedInventory() == null) return;
            for (int free : itemSlots(side)) {
                if (s.inventory.getItem(free) == null) {
                    s.inventory.setItem(free, item.clone());
                    e.getClickedInventory().setItem(e.getSlot(), null);
                    changed(s);
                    return;
                }
            }
            return;
        }
        if (itemSlots(side).contains(slot)) { // 거래창 -> 내 인벤토리
            ItemStack item = s.inventory.getItem(slot);
            if (item == null || p.getInventory().firstEmpty() == -1) return;
            s.inventory.setItem(slot, null);
            p.getInventory().addItem(item);
            changed(s);
            return;
        }
        for (int i = 0; i < 4; i++) {
            if (slot == MONEY_BUTTONS[side][i]) {
                s.money[side] = Math.min(economy.get(p), s.money[side] + MONEY_STEPS[i]);
                changed(s);
                return;
            }
        }
        if (slot == RESET[side]) {
            s.money[side] = 0;
            changed(s);
        } else if (slot == ACCEPT[side]) {
            if (s.accepted[side]) {
                changed(s);
                return;
            }
            s.accepted[side] = true;
            refresh(s);
            if (s.accepted[0] && s.accepted[1]) startCountdown(s);
        }
    }

    private void startCountdown(Session s) {
        stopCountdown(s);
        int[] left = {5};
        s.countdown = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (left[0] <= 0) {
                complete(s);
                return;
            }
            ItemStack clock = Menu.icon(Material.CLOCK, left[0] + "초 뒤 거래 성사", "취소하려면 수락을 다시 누르거나 창 닫기");
            clock.setAmount(left[0]);
            s.inventory.setItem(STATUS, clock);
            left[0]--;
        }, 0L, 20L);
    }

    private void complete(Session s) {
        if (s.closed) return;
        for (int side = 0; side < 2; side++) {
            Player p = s.players[side];
            if (!p.isOnline() || p.isDead() || economy.get(p) < s.money[side]) {
                cancel(s, "거래 조건이 맞지 않아 취소되었습니다.");
                return;
            }
        }
        s.closed = true;
        stopCountdown(s);
        for (int side = 0; side < 2; side++) {
            Player receiver = s.players[1 - side];
            for (int slot : itemSlots(side)) {
                ItemStack item = s.inventory.getItem(slot);
                if (item == null) continue;
                s.inventory.setItem(slot, null);
                give(receiver, item);
            }
            economy.add(s.players[side], -s.money[side]);
            economy.add(receiver, s.money[side]);
        }
        end(s, "거래가 성사되었습니다!", NamedTextColor.GREEN);
    }

    /** 각자 올린 아이템을 돌려주고 종료 */
    private void cancel(Session s, String reason) {
        if (s.closed) return;
        s.closed = true;
        stopCountdown(s);
        for (int side = 0; side < 2; side++) {
            for (int slot : itemSlots(side)) {
                ItemStack item = s.inventory.getItem(slot);
                if (item == null) continue;
                s.inventory.setItem(slot, null);
                give(s.players[side], item);
            }
        }
        end(s, reason, NamedTextColor.RED);
    }

    private static void give(Player p, ItemStack item) {
        for (ItemStack rest : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItem(p.getLocation(), rest);
        }
    }

    private void end(Session s, String message, NamedTextColor color) {
        for (Player p : s.players) {
            sessions.remove(p.getUniqueId());
            p.saveData();
            SmpPlugin.msg(p, message, color);
        }
        if (!plugin.isEnabled()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Player p : s.players) {
                if (p.getOpenInventory().getTopInventory().getHolder() == s) p.closeInventory();
            }
        });
    }

    void cancelAll() {
        for (Session s : new ArrayList<>(sessions.values())) cancel(s, "서버가 종료되어 거래가 취소되었습니다.");
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Session) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) { // 창 닫기, 접속 종료 포함
        if (e.getInventory().getHolder() instanceof Session s) cancel(s, "거래가 취소되었습니다.");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Session s = sessions.get(p.getUniqueId());
        if (s != null) cancel(s, "피해를 입어 거래가 취소되었습니다.");
    }
}
