package klism.dev.soulsnatchengine;

import io.papermc.paper.event.player.PlayerArmSwingEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventPriority;
import org.bukkit.inventory.EquipmentSlot;
import java.time.Duration;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.persistence.PersistentDataType.*;

final class RenionRing implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "renion_ring");
    private static final NamespacedKey LEFT = new NamespacedKey("soulsnatch-engine", "ring_ticks");
    private static final int SECONDS = 10;
    private static final int TICKS = SECONDS * 20;
    static final AbilityCooldown COOLDOWN = new AbilityCooldown(KEY, "Renion Ring", Duration.ofMinutes(2));
    private final Map<Player, Integer> hidden = new HashMap<>();
    private final SoulsnatchEngine plugin;
    private final Souls souls;
    private final Map<UUID, Integer> attacks = new HashMap<>();

    RenionRing(SoulsnatchEngine plugin, Souls souls) {
        this.plugin = plugin;
        this.souls = souls;
        Bukkit.getOnlinePlayers().forEach(this::resume);
    }

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.IRON_NUGGET);
        item.editMeta(meta -> {
            meta.itemName(text("Renion Ring", DARK_GREEN, BOLD));
            meta.lore(List.of(
                    text("Gain true invisibility and become PACIFIED for " + SECONDS + " seconds. 2 minute cooldown.", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, BOOLEAN, true);
        });
        return Artifacts.markActive(item);
    }

    static boolean isRing(ItemStack item) {
        return item != null && item.getType() == Material.IRON_NUGGET
                && item.getPersistentDataContainer().has(KEY, BOOLEAN);
    }

    @EventHandler(ignoreCancelled = true)
    public void swap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!player.isSneaking() || !isRing(event.getOffHandItem())) return;
        event.setCancelled(true);
        if (!COOLDOWN.start(player)) return;
        souls.pacify(player, TICKS);
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, TICKS, 0, false, false, false));
        hide(player, TICKS);
    }

    // Vanilla invisibility leaves armor, held items and glowing outlines visible.
    private void hide(Player player, int ticks) {
        hidden.put(player, ticks);
        for (Player viewer : Bukkit.getOnlinePlayers()) updateVisibility(viewer, player);
    }

    private void updateVisibility(Player viewer, Player player) {
        if (viewer.equals(player)) return;
        if (souls.teams.allied(viewer.getUniqueId(), player.getUniqueId())) viewer.showPlayer(plugin, player);
        else viewer.hidePlayer(plugin, player);
    }

    void refreshVisibility() {
        for (Player player : hidden.keySet()) {
            for (Player viewer : Bukkit.getOnlinePlayers()) updateVisibility(viewer, player);
        }
    }

    private void reveal(Player player) {
        if (hidden.remove(player) == null) return;
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) viewer.showPlayer(plugin, player);
        }
    }

    // A normal entity attack already accounts for the following swing packet.
    @EventHandler(priority = EventPriority.MONITOR)
    public void attack(PrePlayerAttackEntityEvent event) {
        if (!hidden.isEmpty()) attacks.put(event.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void swing(PlayerArmSwingEvent event) {
        if (hidden.isEmpty() || event.getHand() != EquipmentSlot.HAND) return;
        Player attacker = event.getPlayer();
        UUID id = attacker.getUniqueId();
        Integer last = attacks.remove(id);
        if (last != null && Bukkit.getCurrentTick() - last <= 1) return;
        if (attacker.isDead() || attacker.getGameMode() == GameMode.SPECTATOR) return;

        // Hidden players cannot be targeted by the client. Resolve the first hit server-side.
        var eye = attacker.getEyeLocation();
        double reach = attacker.getAttribute(Attribute.ENTITY_INTERACTION_RANGE).getValue();
        var hit = attacker.getWorld().rayTrace(eye, eye.getDirection(), reach,
                FluidCollisionMode.NEVER, true, 0, entity -> entity instanceof LivingEntity
                        && !entity.equals(attacker) && !entity.isDead()
                        && (!(entity instanceof Player p) || p.getGameMode() != GameMode.SPECTATOR));
        if (hit != null && hit.getHitEntity() instanceof Player target && hidden.containsKey(target)) {
            attacker.attack(target);
            attacks.remove(id);
        }
    }

    void tick() {
        if (hidden.isEmpty()) return;
        for (Player player : List.copyOf(hidden.keySet())) {
            if (hidden.merge(player, -1, Integer::sum) <= 0) reveal(player);
        }
    }

    private void resume(Player player) {
        var data = player.getPersistentDataContainer();
        int ticks = data.getOrDefault(LEFT, INTEGER, 0);
        data.remove(LEFT);
        if (ticks > 0 && !player.isDead()) hide(player, ticks);
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        Player viewer = event.getPlayer();
        for (Player player : hidden.keySet()) updateVisibility(viewer, player);
        resume(viewer);
    }

    @EventHandler
    public void death(PlayerDeathEvent event) {
        reveal(event.getEntity());
    }

    private void pause(Player player) {
        Integer ticks = hidden.get(player);
        if (ticks == null) return;
        player.getPersistentDataContainer().set(LEFT, INTEGER, ticks);
        reveal(player);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        attacks.remove(event.getPlayer().getUniqueId());
        pause(event.getPlayer());
    }

    void close() {
        List.copyOf(hidden.keySet()).forEach(this::pause);
    }
}
