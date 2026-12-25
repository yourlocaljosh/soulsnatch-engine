package klism.dev.soulsnatchengine;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;

final class StaffOfHeaven implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "staff_of_heaven");
    private static final int DURATION = 20 * 20;
    private static final int LIFETIME = 5 * 20;
    private final Map<Player, Long> active = new HashMap<>();
    private final Map<Block, Cloud> clouds = new HashMap<>();
    private long now;

    private static final class Cloud {
        final BlockData original;
        long expires;

        Cloud(Block block) {
            original = block.getBlockData();
        }

        void restore(Block block) {
            if (block.getType() == Material.SNOW_BLOCK) block.setBlockData(original, false);
        }
    }

    static ItemStack create() {
        ItemStack staff = ItemStack.of(Material.BLAZE_ROD);
        staff.editMeta(meta -> {
            meta.itemName(text("Staff of Heaven", WHITE, BOLD));
            meta.lore(List.of(text("Activate to become immune to fall damage, Speed 1, and generate clouds beneath your feet. Clouds are not generate if you're sneaking.", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
        });
        return Artifacts.markActive(staff);
    }

    @EventHandler(ignoreCancelled = true)
    public void swap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        ItemStack staff = event.getOffHandItem();
        if (!player.isSneaking() || staff == null || staff.getType() != Material.BLAZE_ROD
                || !staff.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN)) return;
        event.setCancelled(true);
        if (restricted(player) || active.putIfAbsent(player, now + DURATION) != null) return;
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, DURATION, 0));
    }

    private boolean restricted(Player player) {
        return player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE;
    }

    void tick() {
        now++;
        active.entrySet().removeIf(entry -> entry.getValue() <= now);
        for (Player player : active.keySet()) {
            if (player.isSneaking() || restricted(player)) continue;
            Location feet = player.getLocation();
            World world = feet.getWorld();
            int y = feet.getBlockY() - 1;
            if (y < world.getMinHeight() || y >= world.getMaxHeight()) continue;
            for (int x = feet.getBlockX() - 1; x <= feet.getBlockX() + 1; x++) {
                for (int z = feet.getBlockZ() - 1; z <= feet.getBlockZ() + 1; z++) {
                    cover(player, world.getBlockAt(x, y, z));
                }
            }
        }
        clouds.entrySet().removeIf(entry -> {
            if (entry.getValue().expires > now) return false;
            entry.getValue().restore(entry.getKey());
            return true;
        });
    }

    private void cover(Player player, Block block) {
        Cloud cloud = clouds.get(block);
        if (cloud != null && block.getType() == Material.SNOW_BLOCK) {
            // Overlapping platforms share the first snapshot until the last one expires.
            cloud.expires = now + LIFETIME;
            return;
        }
        clouds.remove(block);
        if ((!block.isReplaceable() && !block.isLiquid()) || ArtifactBlocks.protectedAt(player, block)) return;
        cloud = new Cloud(block);
        cloud.expires = now + LIFETIME;
        clouds.put(block, cloud);
        block.setType(Material.SNOW_BLOCK, false);
    }

    @EventHandler
    public void damage(EntityDamageEvent event) {
        if (event.getCause() == EntityDamageEvent.DamageCause.FALL
                && event.getEntity() instanceof Player player && active.containsKey(player)) event.setCancelled(true);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        active.remove(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        active.remove(event.getEntity());
    }

    @EventHandler
    public void mine(BlockBreakEvent event) {
        if (clouds.containsKey(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler
    public void extend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(clouds::containsKey)) event.setCancelled(true);
    }

    @EventHandler
    public void retract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(clouds::containsKey)) event.setCancelled(true);
    }

    @EventHandler
    public void explode(BlockExplodeEvent event) {
        event.blockList().removeIf(clouds::containsKey);
    }

    @EventHandler
    public void explode(EntityExplodeEvent event) {
        event.blockList().removeIf(clouds::containsKey);
    }

    @EventHandler
    public void unload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        clouds.entrySet().removeIf(entry -> {
            Block block = entry.getKey();
            if (block.getWorld() != chunk.getWorld() || block.getX() >> 4 != chunk.getX()
                    || block.getZ() >> 4 != chunk.getZ()) return false;
            entry.getValue().restore(block);
            return true;
        });
    }

    void close() {
        clouds.forEach((block, cloud) -> cloud.restore(block));
        clouds.clear();
        active.clear();
    }
}
