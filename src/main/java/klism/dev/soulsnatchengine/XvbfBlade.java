package klism.dev.soulsnatchengine;

import java.time.Duration;
import java.util.*;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.persistence.PersistentDataType.*;

final class XvbfBlade implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "xvbfs_blade");
    private static final NamespacedKey COPY = new NamespacedKey("soulsnatch-engine", "blade_copy");
    private static final NamespacedKey SAVED = new NamespacedKey("soulsnatch-engine", "blade_offhand");
    static final AbilityCooldown COOLDOWN = new AbilityCooldown(KEY, "xVBF's Blade", Duration.ofMinutes(5));
    private final Map<Player, Buff> active = new HashMap<>();

    private static final class Buff {
        int ticks = 300;
        boolean nextCritical;
    }

    XvbfBlade() {
        Bukkit.getOnlinePlayers().forEach(this::recover);
    }

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.DIAMOND_SWORD);
        item.editMeta(meta -> {
            meta.itemName(text("xVBF's Blade", RED, BOLD));
            meta.lore(List.of(
                    text("Activate increased attack speed and", GRAY).decoration(ITALIC, false),
                    text(" crits on every 2nd hit, disables shielding", GRAY).decoration(ITALIC, false),
                    text(" for 15 seconds. 5 minute cooldown.", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, BOOLEAN, true);
        });
        return Artifacts.mark(item);
    }

    static boolean isBlade(ItemStack item) {
        return item != null && item.getType() == Material.DIAMOND_SWORD
                && item.getPersistentDataContainer().has(KEY, BOOLEAN);
    }

    static boolean isCopy(ItemStack item) {
        return isBlade(item) && item.getPersistentDataContainer().has(COPY, BOOLEAN);
    }

    boolean nextCritical(Player player) {
        Buff buff = active.get(player);
        return buff != null && buff.nextCritical;
    }

    void landed(Player player) {
        Buff buff = active.get(player);
        if (buff != null) buff.nextCritical = !buff.nextCritical;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void swap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (active.containsKey(player)) {
            event.setCancelled(true);
            return;
        }
        if (!player.isSneaking() || !isBlade(event.getOffHandItem())) return;
        event.setCancelled(true);
        if (!COOLDOWN.start(player)) return;
        var inventory = player.getInventory();
        var previous = inventory.getItemInOffHand();
        if (!previous.isEmpty()) player.getPersistentDataContainer().set(SAVED, BYTE_ARRAY, previous.serializeAsBytes());
        ItemStack copy = event.getOffHandItem().clone();
        copy.editPersistentDataContainer(data -> data.set(COPY, BOOLEAN, true));
        player.clearActiveItem();
        inventory.setItemInOffHand(copy);
        active.put(player, new Buff());
        player.getAttribute(Attribute.ATTACK_SPEED).addTransientModifier(
                new AttributeModifier(KEY, .15, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        Location at = player.getLocation();
        for (Player listener : player.getWorld().getPlayers()) {
            if (listener.getLocation().distanceSquared(at) <= 256) {
                listener.playSound(at, Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 1f);
            }
        }
        player.getWorld().spawnParticle(Particle.COPPER_FIRE_FLAME, at.add(0, 1, 0), 48, .45, .65, .45, .03);
    }

    @EventHandler
    public void use(PlayerInteractEvent event) {
        if (active.containsKey(event.getPlayer()) && event.getItem() != null
                && event.getItem().getType() == Material.SHIELD) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void click(InventoryClickEvent event) {
        if (isCopy(event.getCurrentItem()) || isCopy(event.getCursor())
                || (active.containsKey(event.getWhoClicked()) && event.getClick() == ClickType.SWAP_OFFHAND)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (!active.containsKey(event.getWhoClicked())) return;
        for (int slot : event.getRawSlots()) {
            if (isCopy(event.getView().getItem(slot))) event.setCancelled(true);
        }
    }

    @EventHandler
    public void drop(PlayerDropItemEvent event) {
        if (isCopy(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    void tick() {
        if (active.isEmpty()) return;
        for (Player player : List.copyOf(active.keySet())) {
            if (player.getActiveItem().getType() == Material.SHIELD) player.clearActiveItem();
            if (--active.get(player).ticks == 0) restore(player);
        }
    }

    // Keep the real offhand with the player's saved inventory across unexpected shutdowns.
    static boolean savedBell(Player player, boolean keep) {
        var data = player.getPersistentDataContainer();
        byte[] bytes = data.get(SAVED, BYTE_ARRAY);
        if (bytes == null || !ToulAbility.isBell(ItemStack.deserializeBytes(bytes))) return false;
        if (!keep) data.remove(SAVED);
        return keep;
    }

    private void recover(Player player) {
        if (isCopy(player.getInventory().getItemInOffHand()) || player.getPersistentDataContainer().has(SAVED)) {
            restore(player);
        }
    }

    private ItemStack restore(Player player) {
        active.remove(player);
        player.getAttribute(Attribute.ATTACK_SPEED).removeModifier(KEY);
        var data = player.getPersistentDataContainer();
        byte[] bytes = data.get(SAVED, BYTE_ARRAY);
        ItemStack saved = bytes == null ? null : ItemStack.deserializeBytes(bytes);
        var inventory = player.getInventory();
        var current = inventory.getItemInOffHand();
        if (isCopy(current) || current.isEmpty()) inventory.setItemInOffHand(saved);
        else if (saved != null) UrnRewards.give(player, saved);
        data.remove(SAVED);
        return saved;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void death(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        if (!active.containsKey(player)) return;
        ItemStack saved = restore(player);
        event.getDrops().removeIf(XvbfBlade::isCopy);
        event.getItemsToKeep().removeIf(XvbfBlade::isCopy);
        if (!event.getKeepInventory() && saved != null && !saved.getEnchantments().containsKey(
                org.bukkit.enchantments.Enchantment.VANISHING_CURSE)) event.getDrops().add(saved);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        recover(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent event) {
        if (active.containsKey(event.getPlayer())) restore(event.getPlayer());
    }

    void close() {
        List.copyOf(active.keySet()).forEach(this::restore);
    }
}
