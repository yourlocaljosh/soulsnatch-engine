package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Effect;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Ageable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import static org.bukkit.block.BlockFace.DOWN;
import static org.bukkit.block.BlockFace.UP;

final class CropBonemeal implements Listener {
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void fertilize(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getMaterial() != Material.BONE_MEAL
                || event.useItemInHand() == Event.Result.DENY || event.getHand() == null) return;
        var player = event.getPlayer();
        if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.CREATIVE) return;
        Block crop = event.getClickedBlock();
        if (crop == null || (crop.getType() != Material.NETHER_WART && crop.getType() != Material.SUGAR_CANE)) return;
        event.setCancelled(true);
        BlockState growth = nextStage(crop);
        if (growth == null) return;
        var changes = new ArrayList<>(List.of(growth));
        if (!new BlockFertilizeEvent(crop, player, changes).callEvent() || changes.isEmpty()) return;

        var inventory = player.getInventory();
        var meal = inventory.getItem(event.getHand());
        if (meal.getType() != Material.BONE_MEAL) return;
        for (BlockState change : changes) change.update(true);
        if (player.getGameMode() == GameMode.SURVIVAL) {
            inventory.setItem(event.getHand(), meal.getAmount() == 1 ? null : meal.clone().subtract());
        }
        var location = growth.getLocation();
        crop.getWorld().playEffect(location, Effect.BONE_MEAL_USE, 0);
        crop.getWorld().playSound(location, Sound.ITEM_BONE_MEAL_USE, 1, 1);
        player.swingHand(event.getHand());
    }

    private static BlockState nextStage(Block crop) {
        if (crop.getType() == Material.NETHER_WART) {
            BlockState state = crop.getState();
            Ageable wart = (Ageable) state.getBlockData();
            if (wart.getAge() == wart.getMaximumAge()) return null;
            wart.setAge(wart.getAge() + 1);
            state.setBlockData(wart);
            return state;
        }

        // Count both directions so clicking the top cannot bypass the three-block limit.
        int height = 1;
        for (Block below = crop.getRelative(DOWN); below.getType() == Material.SUGAR_CANE; below = below.getRelative(DOWN)) {
            if (++height >= 3) return null;
        }
        Block above = crop.getRelative(UP);
        while (above.getType() == Material.SUGAR_CANE) {
            if (++height >= 3) return null;
            above = above.getRelative(UP);
        }
        if (above.getY() >= crop.getWorld().getMaxHeight() || !above.isEmpty()) return null;
        BlockState state = above.getState();
        state.setType(Material.SUGAR_CANE);
        return state;
    }
}
