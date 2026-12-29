package klism.dev.soulsnatchengine;

import java.time.Duration;
import java.util.List;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Campfire;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import static io.papermc.paper.datacomponent.DataComponentTypes.ATTRIBUTE_MODIFIERS;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.enchantments.Enchantment.*;

final class Shovelry implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "for_shovelry");
    static final AbilityCooldown COOLDOWN = new AbilityCooldown(KEY, "Souris Shovel", Duration.ofSeconds(50));
    private final BarrelLocks locks;

    Shovelry(BarrelLocks locks) {
        this.locks = locks;
    }

    static ItemStack create() {
        ItemStack shovel = ItemStack.of(Material.DIAMOND_SHOVEL);
        shovel.editMeta(meta -> {
            meta.itemName(text("Souris Shovel", BLUE, BOLD));
            meta.lore(List.of(
                    text("Shovel with identical stats as a sword! Activate to clear obstacles around you. 50 second cooldown", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
        });
        shovel.addUnsafeEnchantment(SHARPNESS, 5);
        shovel.addEnchantment(EFFICIENCY, 5);
        shovel.addEnchantment(UNBREAKING, 3);
        shovel.addEnchantment(MENDING, 1);
        shovel.setData(ATTRIBUTE_MODIFIERS, ItemStack.of(Material.DIAMOND_SWORD).getData(ATTRIBUTE_MODIFIERS));
        return Artifacts.markActive(shovel);
    }

    static boolean isShovel(ItemStack item) {
        return item != null && item.getType() == Material.DIAMOND_SHOVEL
                && item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN);
    }

    @EventHandler(ignoreCancelled = true)
    public void swap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!player.isSneaking() || !isShovel(event.getOffHandItem())) return;
        event.setCancelled(true);
        if (player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE
                || !COOLDOWN.start(player)) return;
        Location at = player.getLocation();
        World world = at.getWorld();
        world.playSound(at, Sound.ENTITY_ELDER_GUARDIAN_HURT, 1, 1);
        int feet = at.getBlockY();
        // Only round up for ordinary blocks, so partial floors survive.
        int solidStart = (int) Math.ceil(at.getY());
        int bottom = Math.max(world.getMinHeight(), feet - 2);
        int top = Math.min(world.getMaxHeight() - 1, solidStart + 3);
        for (int x = at.getBlockX() - 2; x <= at.getBlockX() + 2; x++) {
            for (int z = at.getBlockZ() - 2; z <= at.getBlockZ() + 2; z++) {
                for (int y = bottom; y <= top; y++) {
                    Block block = world.getBlockAt(x, y, z);
                    boolean webOrLiquid = block.getType() == Material.COBWEB || block.isLiquid();
                    if (webOrLiquid ? y > feet + 3 : y < solidStart) continue;
                    clear(player, block);
                }
            }
        }
    }

    private void clear(Player player, Block block) {
        Material type = block.getType();
        if (type.isAir() || type == Material.REINFORCED_DEEPSLATE || type == Material.END_STONE
                || type == Material.BEDROCK || type == Material.OBSIDIAN || type == Material.CRYING_OBSIDIAN
                || type == Material.BARRIER || type == Material.COMMAND_BLOCK
                || type == Material.CHAIN_COMMAND_BLOCK || type == Material.REPEATING_COMMAND_BLOCK
                || type == Material.ENDER_CHEST || storesItems(block)
                || locks.locked(block) || ArtifactBlocks.protectedAt(player, block)) return;
        var data = block.getBlockData();
        BlockBreakEvent event = new ArtifactBlocks.AbilityBreak(block, player);
        event.setDropItems(false);
        if (!event.callEvent() || !data.equals(block.getBlockData()) || locks.locked(block)) return;
        block.setType(Material.AIR);
        block.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME,
                block.getLocation().add(.5, .5, .5), 6, .25, .25, .25, .025);
    }

    private static boolean storesItems(Block block) {
        var state = block.getState(false);
        if (state instanceof InventoryHolder) return true;
        // Campfires store cooking items outside Bukkit's inventory API.
        if (state instanceof Campfire fire) {
            for (int slot = 0; slot < fire.getSize(); slot++) {
                ItemStack item = fire.getItem(slot);
                if (item != null && !item.isEmpty()) return true;
            }
        }
        return false;
    }
}
