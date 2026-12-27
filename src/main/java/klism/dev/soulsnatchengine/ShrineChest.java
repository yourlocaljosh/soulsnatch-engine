package klism.dev.soulsnatchengine;

import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import static org.bukkit.persistence.PersistentDataType.STRING;

final class ShrineChest implements Listener {
    private static final NamespacedKey REWARDS = new NamespacedKey("soulsnatch-engine", "shrine_rewards");
    private final Plugin plugin;

    ShrineChest(Plugin plugin) {
        this.plugin = plugin;
    }

    static void place(Block block, List<ItemStack> rewards) {
        block.setType(Material.CHEST, false);
        Chest chest = (Chest) block.getState();
        chest.customName(ShrineMessages.TITLE);
        fill(chest, rewards);
    }

    // The marker doubles as persistent overflow for recipes with more than 27 stacks.
    private static void fill(Chest chest, List<ItemStack> rewards) {
        Inventory slots = chest.getSnapshotInventory();
        int count = Math.min(slots.getSize(), rewards.size());
        for (int i = 0; i < count; i++) slots.setItem(i, rewards.get(i).clone());
        chest.getPersistentDataContainer().set(REWARDS, STRING,
                count == rewards.size() ? "" : ShrineSetup.encode(rewards.subList(count, rewards.size())));
        chest.update(false, false);
    }

    static boolean isReward(Block block) {
        return block.getType() == Material.CHEST && block.getState(false) instanceof Chest chest
                && chest.getPersistentDataContainer().has(REWARDS, STRING);
    }

    private static boolean rewardInventory(Inventory inventory) {
        return inventory.getType() == InventoryType.CHEST && inventory.getHolder(false) instanceof Chest chest
                && chest.getPersistentDataContainer().has(REWARDS, STRING);
    }

    private void checkAfterTransaction(Inventory inventory) {
        Block block = inventory.getLocation().getBlock();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!isReward(block)) return;
            Chest chest = (Chest) block.getState();
            if (!chest.getBlockInventory().isEmpty()) return;
            String extra = chest.getPersistentDataContainer().get(REWARDS, STRING);
            if (!extra.isEmpty()) {
                fill(chest, ShrineSetup.decode(extra));
                return;
            }
            for (var viewer : List.copyOf(chest.getBlockInventory().getViewers())) viewer.closeInventory();
            block.setType(Material.CRAFTING_TABLE);
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        Inventory top = event.getInventory();
        if (!rewardInventory(top)) return;
        if (event.getClickedInventory() == top) {
            switch (event.getAction()) {
                case PICKUP_ALL, PICKUP_HALF, PICKUP_ONE, PICKUP_SOME, MOVE_TO_OTHER_INVENTORY,
                        DROP_ONE_SLOT, DROP_ALL_SLOT, COLLECT_TO_CURSOR -> checkAfterTransaction(top);
                default -> event.setCancelled(true);
            }
        } else if (event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            event.setCancelled(true);
        } else if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            checkAfterTransaction(top);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void drag(InventoryDragEvent event) {
        Inventory top = event.getInventory();
        if (rewardInventory(top) && event.getRawSlots().stream().anyMatch(slot -> slot < top.getSize())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void close(InventoryCloseEvent event) {
        if (plugin.isEnabled() && rewardInventory(event.getInventory())) checkAfterTransaction(event.getInventory());
    }

    @EventHandler(ignoreCancelled = true)
    public void transfer(InventoryMoveItemEvent event) {
        if (rewardInventory(event.getSource()) || rewardInventory(event.getDestination())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void open(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND
                || !isReward(event.getClickedBlock()) || event.getPlayer().isSneaking()) return;
        // A block placed above the shrine must not lock everyone out of the reward.
        event.setCancelled(true);
        Chest chest = (Chest) event.getClickedBlock().getState(false);
        event.getPlayer().openInventory(chest.getBlockInventory());
    }

    @EventHandler(ignoreCancelled = true)
    public void placeAdjacent(BlockPlaceEvent event) {
        Block placed = event.getBlock();
        if (placed.getType() != Material.CHEST) return;
        var data = (org.bukkit.block.data.type.Chest) placed.getBlockData();
        if (data.getType() == org.bukkit.block.data.type.Chest.Type.SINGLE) return;
        // Check the intended partner before physics connects the two inventories.
        BlockFace right = switch (data.getFacing()) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            default -> BlockFace.NORTH;
        };
        boolean left = data.getType() == org.bukkit.block.data.type.Chest.Type.LEFT;
        if (isReward(placed.getRelative(left ? right : right.getOppositeFace()))) event.setCancelled(true);
    }
}
