package klism.dev.soulsnatchengine;

import org.bukkit.block.Block;
import org.bukkit.block.data.Directional;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.world.StructureGrowEvent;

final class HillProtection implements Listener {
    HillArea area;

    boolean inside(Block block) {
        return area != null && area.contains(block);
    }

    @EventHandler(ignoreCancelled = true)
    public void place(BlockPlaceEvent event) {
        if (area == null) return;
        if (inside(event.getBlockPlaced()) || event instanceof BlockMultiPlaceEvent multi
                && multi.getReplacedBlockStates().stream().anyMatch(state -> inside(state.getBlock()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void bucket(PlayerBucketEmptyEvent event) {
        if (inside(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void flow(BlockFromToEvent event) {
        if (inside(event.getToBlock())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void extend(BlockPistonExtendEvent event) {
        if (area == null) return;
        if (inside(event.getBlock().getRelative(event.getDirection()))
                || event.getBlocks().stream().anyMatch(b -> inside(b.getRelative(event.getDirection())))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void retract(BlockPistonRetractEvent event) {
        if (area != null && event.getBlocks().stream().anyMatch(b -> inside(b.getRelative(event.getDirection())))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void dispense(BlockDispenseEvent event) {
        if (area != null && event.getBlock().getBlockData() instanceof Directional facing
                && inside(event.getBlock().getRelative(facing.getFacing()))
                && (event.getItem().getType().isBlock() || event.getItem().getType().name().endsWith("_BUCKET"))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void land(EntityChangeBlockEvent event) {
        if (!event.getTo().isAir() && inside(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void fertilize(org.bukkit.event.block.BlockFertilizeEvent event) {
        if (area != null && event.getBlocks().stream().anyMatch(state -> inside(state.getBlock()))) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void grow(StructureGrowEvent event) {
        if (area != null && event.getBlocks().stream().anyMatch(state -> inside(state.getBlock()))) event.setCancelled(true);
    }
}
