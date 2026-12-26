package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 능력 아이템: 서리불꽃 */
final class Ability implements Listener {
    private static final double RADIUS = 19;
    private static final long STUN_MS = 2_000;
    private static final long COOLDOWN_MS = 120_000;

    private final CombatManager combat;
    private final NamespacedKey swordKey;
    private final NamespacedKey usedKey;
    private final NamespacedKey excaliburKey;
    private final NamespacedKey excaliburUsedKey;
    private final NamespacedKey weaknessKey; // 버프가 끝나면 나약함을 받아야 하는지
    private final Map<UUID, Long> stunned = new HashMap<>();

    Ability(SmpPlugin plugin, CombatManager combat) {
        this.combat = combat;
        this.swordKey = new NamespacedKey(plugin, "frostflame");
        this.usedKey = new NamespacedKey(plugin, "frostflame_used");
        this.excaliburKey = new NamespacedKey(plugin, "excalibur");
        this.excaliburUsedKey = new NamespacedKey(plugin, "excalibur_used");
        this.weaknessKey = new NamespacedKey(plugin, "excalibur_weakness");
    }

    ItemStack createSword() {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Menu.plain("서리불꽃", NamedTextColor.AQUA));
        meta.lore(List.of(
                Menu.plain("[F] 영역전개", NamedTextColor.AQUA),
                Menu.plain("반경 19블록 안의 상대를 2초간 경직", NamedTextColor.GRAY),
                Menu.plain("벽 뒤는 안 되고 물, 거미줄 너머는 가능", NamedTextColor.GRAY),
                Menu.plain("쿨타임 2분", NamedTextColor.GRAY),
                Menu.plain("[패시브] 대미지 8% 증가", NamedTextColor.GOLD)));
        meta.getPersistentDataContainer().set(swordKey, PersistentDataType.BOOLEAN, true);
        item.setItemMeta(meta);
        return Items.fullSword(item);
    }

    ItemStack createExcalibur() {
        ItemStack item = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Menu.plain("엑스칼리버", NamedTextColor.GOLD));
        meta.lore(List.of(
                Menu.plain("[F] 12초 동안 대미지 35% 증가", NamedTextColor.GOLD),
                Menu.plain("끝나면 15초 동안 나약함 I", NamedTextColor.GRAY),
                Menu.plain("쿨타임 90초", NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(excaliburKey, PersistentDataType.BOOLEAN, true);
        item.setItemMeta(meta);
        return Items.fullSword(item);
    }

    private boolean holdingExcalibur(Player p) {
        ItemStack item = p.getInventory().getItemInMainHand();
        return item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(excaliburKey);
    }

    private long excaliburUsed(Player p) {
        return p.getPersistentDataContainer().getOrDefault(excaliburUsedKey, PersistentDataType.LONG, 0L);
    }

    private boolean buffed(Player p) {
        return p.getPersistentDataContainer().has(weaknessKey)
                && System.currentTimeMillis() < excaliburUsed(p) + 12_000;
    }

    private void excalibur(Player p) {
        long now = System.currentTimeMillis();
        long wait = excaliburUsed(p) + 90_000 - now;
        if (wait > 0) {
            p.sendActionBar(Component.text("엑스칼리버 쿨타임 " + ((wait + 999) / 1000) + "초", NamedTextColor.RED));
            return;
        }
        p.getPersistentDataContainer().set(excaliburUsedKey, PersistentDataType.LONG, now);
        p.getPersistentDataContainer().set(weaknessKey, PersistentDataType.BOOLEAN, true);
        p.showTitle(Title.title(Component.text("엑스칼리버", NamedTextColor.GOLD),
                Component.text("12초 동안 대미지 35% 증가", NamedTextColor.WHITE)));
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
    }

    /** 1초마다: 버프가 끝난 사람에게 나약함 */
    void tick() {
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            if (p.getPersistentDataContainer().has(weaknessKey) && !buffed(p)) {
                p.getPersistentDataContainer().remove(weaknessKey);
                p.addPotionEffect(new org.bukkit.potion.PotionEffect(
                        org.bukkit.potion.PotionEffectType.WEAKNESS, 15 * 20, 0));
            }
        }
    }

    private boolean holding(Player p) {
        ItemStack item = p.getInventory().getItemInMainHand();
        return item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(swordKey);
    }

    private boolean isStunned(Player p) {
        Long end = stunned.get(p.getUniqueId());
        return end != null && end > System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        // Shift+F는 메뉴. 단, 컴뱃 중에는 메뉴가 없으니 능력 발동
        if (holdingExcalibur(p) && (!p.isSneaking() || combat.inCombat(p))) {
            e.setCancelled(true);
            if (!isStunned(p) && p.getGameMode() != GameMode.SPECTATOR) excalibur(p);
            return;
        }
        if (!holding(p) || (p.isSneaking() && !combat.inCombat(p))) return;
        e.setCancelled(true);
        if (isStunned(p) || p.getGameMode() == GameMode.SPECTATOR) return;

        long now = System.currentTimeMillis();
        long wait = p.getPersistentDataContainer().getOrDefault(usedKey, PersistentDataType.LONG, 0L)
                + COOLDOWN_MS - now;
        if (wait > 0) {
            p.sendActionBar(Component.text("영역전개 쿨타임 " + ((wait + 999) / 1000) + "초", NamedTextColor.RED));
            return;
        }
        p.getPersistentDataContainer().set(usedKey, PersistentDataType.LONG, now);
        show(p, "");
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 0.7f, 1.6f);
        p.getWorld().spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1, 0), 300, 4, 1, 4, 0.05);

        for (Player target : p.getWorld().getPlayers()) {
            if (target.equals(p) || target.isDead()) continue;
            if (target.getGameMode() != GameMode.SURVIVAL && target.getGameMode() != GameMode.ADVENTURE) continue;
            if (target.getLocation().distanceSquared(p.getLocation()) > RADIUS * RADIUS || !sees(p, target)) continue;
            stunned.put(target.getUniqueId(), now + STUN_MS);
            target.setGliding(false);
            target.leaveVehicle();
            target.setVelocity(new Vector(0, 0, 0));
            combat.tag(p);
            combat.tag(target);
            show(target, "2초간 경직!");
            target.getWorld().spawnParticle(Particle.FLAME, target.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.02);
        }
    }

    private static void show(Player p, String subtitle) {
        p.showTitle(Title.title(Component.text("영역전개", NamedTextColor.AQUA),
                Component.text(subtitle, NamedTextColor.WHITE),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(1500), Duration.ofMillis(400))));
    }

    /** 단단한 블록에 가리면 false. 물과 거미줄처럼 지나갈 수 있는 것은 무시 */
    private static boolean sees(Player from, Player to) {
        Location eye = from.getEyeLocation();
        for (Location point : new Location[]{to.getEyeLocation(), to.getLocation().add(0, 0.5, 0)}) {
            Vector direction = point.toVector().subtract(eye.toVector());
            double length = direction.length();
            if (length < 0.1 || eye.getWorld().rayTraceBlocks(eye, direction.normalize(), length,
                    FluidCollisionMode.NEVER, true) == null) {
                return true;
            }
        }
        return false;
    }

    // ---------- 경직 중 제한 (시선 돌리기와 떨어지는 것은 가능) ----------

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!isStunned(e.getPlayer())) return;
        Location from = e.getFrom();
        Location to = e.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) return;
        Location fixed = to.clone();
        fixed.setX(from.getX());
        fixed.setZ(from.getZ());
        fixed.setY(Math.min(from.getY(), to.getY()));
        e.setTo(fixed);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        if (isStunned(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (isStunned(e.getPlayer()) && e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        if (isStunned(p)) {
            e.setCancelled(true);
            return;
        }
        boolean melee = e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
        if (melee && holding(p)) e.setDamage(e.getDamage() * 1.08);
        if (melee && holdingExcalibur(p) && buffed(p)) e.setDamage(e.getDamage() * 1.35);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        stunned.remove(e.getEntity().getUniqueId());
        e.getEntity().getPersistentDataContainer().remove(weaknessKey);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stunned.remove(e.getPlayer().getUniqueId());
    }
}
