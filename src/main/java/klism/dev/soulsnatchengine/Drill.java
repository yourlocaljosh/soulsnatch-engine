package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import static org.bukkit.persistence.PersistentDataType.INTEGER;

final class Drill implements Listener {
    private static final NamespacedKey DEPTH = new NamespacedKey("soulsnatch-engine", "drill_depth");
    private final BarrelLocks locks;
    private final Map<Item, Player> falling = new HashMap<>();
    private final ArrayList<Bore> drilling = new ArrayList<>();
    private static final int BLOCK_INTERVAL = 2;

    private static final class Bore {
        final Player player;
        final Location cursor;
        final ItemStack pick = ItemStack.of(Material.DIAMOND_PICKAXE);
        int remaining;
        int delay = BLOCK_INTERVAL;

        Bore(Player player, Item item) {
            this.player = player;
            cursor = item.getLocation().subtract(0, 0.01, 0);
            remaining = depth(item.getItemStack());
        }
    }

    Drill(BarrelLocks locks) {
        this.locks = locks;
    }

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.FLINT);
        item.editMeta(meta -> {
            meta.itemName(Component.text("Drill", NamedTextColor.DARK_GRAY, TextDecoration.BOLD));
            meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            meta.getPersistentDataContainer().set(DEPTH, INTEGER, 0);
        });
        return Artifacts.markConsumable(item);
    }

    static int depth(ItemStack item) {
        if (item == null || item.getType() != Material.FLINT) return -1;
        return Math.min(64, item.getPersistentDataContainer().getOrDefault(DEPTH, INTEGER, -1));
    }

    static Component status(int depth) {
        return Component.text("Drilling " + depth + " blocks");
    }

    @EventHandler
    public void adjust(PlayerInteractEvent event) {
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY) return;
        int current = depth(event.getItem());
        if (current < 0 || !event.getAction().isRightClick()) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        var inventory = player.getInventory();
        if (event.getHand() == EquipmentSlot.OFF_HAND && depth(inventory.getItemInMainHand()) >= 0) return;
        int next = (current + 1) % 65;
        ItemStack stack = event.getItem().clone();
        stack.editMeta(meta -> meta.getPersistentDataContainer().set(DEPTH, INTEGER, next));
        inventory.setItem(event.getHand(), stack);
        player.sendActionBar(status(next));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void drop(PlayerDropItemEvent event) {
        Item item = event.getItemDrop();
        if (depth(item.getItemStack()) > 0) falling.put(item, event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void merge(ItemMergeEvent event) {
        if (falling.containsKey(event.getEntity()) || falling.containsKey(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    void tick() {
        drilling.removeIf(bore -> {
            if (--bore.delay > 0) return false;
            bore.delay = BLOCK_INTERVAL;
            return !mineNext(bore) || bore.remaining == 0;
        });
        if (falling.isEmpty()) return;
        for (var item : java.util.List.copyOf(falling.keySet())) {
            Player player = falling.get(item);
            if (!item.isValid() || !player.isOnline() || player.getWorld() != item.getWorld()
                    || item.getTicksLived() > 600) {
                falling.remove(item);
            } else if (item.isOnGround()) {
                falling.remove(item);
                land(item, player);
            }
        }
    }

    private void land(Item item, Player player) {
        Bore bore = new Bore(player, item);
        if (!mineNext(bore)) return;
        ItemStack stack = item.getItemStack();
        if (stack.getAmount() == 1) item.remove();
        else item.setItemStack(stack.subtract());
        if (bore.remaining > 0) drilling.add(bore);
    }

    private boolean mineNext(Bore bore) {
        Player player = bore.player;
        Location cursor = bore.cursor;
        if (!player.isOnline() || !cursor.isWorldLoaded() || player.getWorld() != cursor.getWorld()
                || !cursor.isChunkLoaded()) return false;
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.CREATIVE) return false;
        while (bore.remaining > 0 && cursor.getBlockY() >= cursor.getWorld().getMinHeight()) {
            Block block = cursor.getBlock();
            cursor.subtract(0, 1, 0);
            bore.remaining--;
            Material type = block.getType();
            if (type.isAir() || block.isLiquid()) continue;
            if (type.getHardness() < 0 || locks.locked(block) || ArtifactBlocks.protectedAt(player, block)) break;
            BlockBreakEvent event = new BlockBreakEvent(block, player);
            if (!event.callEvent() || type != block.getType() || locks.locked(block)) break;
            if (event.isDropItems()) {
                if (!block.breakNaturally(bore.pick, true, false)) break;
            } else {
                block.setType(Material.AIR);
            }
            return true;
        }
        return false;
    }
}
