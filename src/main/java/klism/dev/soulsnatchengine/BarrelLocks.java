package klism.dev.soulsnatchengine;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import klism.dev.soulsnatchengine.SoulStore.BarrelPos;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class BarrelLocks implements Listener, CommandExecutor {
    private static final Component LOCKED = text("This barrel is locked.", DARK_RED);
    private static final Component INVALID = text(
            "You can't lock this barrel. Barrels can't be next to each other and must be empty to lock.", DARK_RED);
    private static final Material SKULL = Material.WITHER_SKELETON_SKULL;
    private final SoulStore store;
    private final Set<UUID> bypass = new HashSet<>();

    BarrelLocks(SoulStore store) {
        this.store = store;
    }

    private boolean allowed(HumanEntity player, UUID owner) {
        return owner.equals(player.getUniqueId()) || (bypass.contains(player.getUniqueId()) && player.isOp());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        bypass.remove(event.getPlayer().getUniqueId());
    }

    private static BarrelPos position(Block block) {
        return new BarrelPos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    private boolean nearby(BarrelPos pos) {
        // Include the center to prevent double locking.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (store.locks.containsKey(new BarrelPos(pos.world(), pos.x() + dx,
                            pos.y() + dy, pos.z() + dz))) return true;
                }
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void interact(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || block.getType() != Material.BARREL) return;
        Player player = event.getPlayer();
        var inventory = player.getInventory();
        EquipmentSlot hand = inventory.getItemInMainHand().getType() == SKULL
                ? EquipmentSlot.HAND : EquipmentSlot.OFF_HAND;
        ItemStack skull = inventory.getItem(hand);
        BarrelPos pos = position(block);
        UUID owner = store.locks.get(pos);
        if (player.isSneaking() && skull.getType() == SKULL && player.getGameMode() != GameMode.SPECTATOR) {
            event.setCancelled(true);
            // Handle both hands on the main interaction to prevent offhand skull placement.
            if (event.getHand() != EquipmentSlot.HAND) return;
            Inventory contents = ((Barrel) block.getState(false)).getInventory();
            if (!contents.isEmpty() || nearby(pos)) {
                player.sendMessage(INVALID);
                return;
            }
            store.setLock(pos, player.getUniqueId());
            inventory.setItem(hand, skull.clone().subtract());
            for (var viewer : List.copyOf(contents.getViewers())) viewer.closeInventory();
            player.sendMessage(text("Locked barrel at " + pos.coordinates(), GREEN));
        } else if (owner != null && !allowed(player, owner) && !player.isSneaking()) {
            event.setCancelled(true);
            if (event.getHand() == EquipmentSlot.HAND) player.sendMessage(LOCKED);
        }
    }

    private UUID owner(Inventory inventory) {
        if (inventory.getType() != InventoryType.BARREL) return null;
        var location = inventory.getLocation();
        return location == null ? null : store.locks.get(position(location.getBlock()));
    }

    @EventHandler(ignoreCancelled = true)
    public void open(InventoryOpenEvent event) {
        UUID owner = owner(event.getInventory());
        if (owner != null && !allowed(event.getPlayer(), owner)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(LOCKED);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void transfer(InventoryMoveItemEvent event) {
        if (owner(event.getSource()) != null || owner(event.getDestination()) != null) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void mine(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (block.getType() != Material.BARREL) return;
        BarrelPos pos = position(block);
        UUID owner = store.locks.get(pos);
        if (owner == null) return;
        if (!allowed(event.getPlayer(), owner)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(LOCKED);
            return;
        }
        store.setLock(pos, null);
        block.getWorld().dropItemNaturally(block.getLocation(), ItemStack.of(SKULL));
    }

    boolean locked(Block block) {
        return block.getType() == Material.BARREL && store.locks.containsKey(position(block));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void explode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::locked);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void explode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::locked);
    }

    // Withers break the blocks around them directly, without an explosion.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void change(EntityChangeBlockEvent event) {
        if (locked(event.getBlock())) event.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 0) return false;
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players have barrel locks.");
            return true;
        }
        if (command.getName().equals("lockbypassmode")) {
            if (!player.isOp()) {
                player.sendMessage(text("Only operators can bypass barrel locks.", RED));
                return true;
            }
            if (bypass.add(player.getUniqueId())) {
                player.sendMessage(text("Lock bypass enabled.", GREEN));
            } else {
                bypass.remove(player.getUniqueId());
                UUID owner = owner(player.getOpenInventory().getTopInventory());
                if (owner != null && !allowed(player, owner)) player.closeInventory();
                player.sendMessage(text("Lock bypass disabled.", GRAY));
            }
            return true;
        }
        var positions = store.locks.entrySet().stream()
                .filter(entry -> entry.getValue().equals(player.getUniqueId()))
                .map(entry -> {
                    BarrelPos pos = entry.getKey();
                    var world = Bukkit.getWorld(pos.world());
                    return (world == null ? pos.world().toString() : world.getName()) + "  " + pos.coordinates();
                }).sorted().toList();
        if (positions.isEmpty()) player.sendMessage(text("You have no locked barrels.", GRAY));
        else positions.forEach(line -> player.sendMessage(text(line, GREEN)));
        return true;
    }
}
