package klism.dev.soulsnatchengine;

import java.time.Duration;
import java.util.List;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import static io.papermc.paper.datacomponent.DataComponentTypes.ATTRIBUTE_MODIFIERS;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.enchantments.Enchantment.*;

final class Shovelry implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "for_shovelry");
    static final AbilityCooldown COOLDOWN = new AbilityCooldown(KEY, "For Shovelry!", Duration.ofMinutes(3));

    static ItemStack create() {
        ItemStack shovel = ItemStack.of(Material.DIAMOND_SHOVEL);
        shovel.editMeta(meta -> {
            meta.itemName(text("For Shovelry!", BLUE, BOLD));
            meta.lore(List.of(
                    text("Shovel with identical stats as a sword!", GRAY).decoration(ITALIC, false),
                    text(" Right click to clear obstacles around you.", GRAY).decoration(ITALIC, false),
                    text(" 3 minute cooldown", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
        });
        shovel.addUnsafeEnchantment(SHARPNESS, 5);
        shovel.addEnchantment(EFFICIENCY, 5);
        shovel.addEnchantment(UNBREAKING, 3);
        shovel.addEnchantment(MENDING, 1);
        shovel.setData(ATTRIBUTE_MODIFIERS, ItemStack.of(Material.DIAMOND_SWORD).getData(ATTRIBUTE_MODIFIERS));
        return Artifacts.mark(shovel);
    }

    static boolean isShovel(ItemStack item) {
        return item != null && item.getType() == Material.DIAMOND_SHOVEL
                && item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN);
    }

    @EventHandler
    public void use(PlayerInteractEvent event) {
        if (!event.getAction().isRightClick() || !isShovel(event.getItem())) return;
        event.setCancelled(true);
        activate(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void interact(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (!isShovel(player.getInventory().getItem(event.getHand()))) return;
        event.setCancelled(true);
        activate(player);
    }

    private void activate(Player player) {
        if (player.getGameMode() == GameMode.SPECTATOR || player.getGameMode() == GameMode.ADVENTURE
                || !COOLDOWN.start(player)) return;
        Location at = player.getLocation();
        World world = at.getWorld();
        world.playSound(at, Sound.ENTITY_ELDER_GUARDIAN_HURT, 1, 1);
        int bottom = Math.max(world.getMinHeight(), at.getBlockY() - 2);
        int top = Math.min(world.getMaxHeight() - 1, at.getBlockY() + 2);
        for (int x = at.getBlockX() - 2; x <= at.getBlockX() + 2; x++) {
            for (int z = at.getBlockZ() - 2; z <= at.getBlockZ() + 2; z++) {
                for (int y = bottom; y <= top; y++) clear(player, world.getBlockAt(x, y, z));
            }
        }
    }

    private void clear(Player player, Block block) {
        Material type = block.getType();
        boolean remove = type == Material.WATER || type == Material.LAVA || type == Material.COBWEB;
        var data = block.getBlockData();
        if (!remove && !(data instanceof Waterlogged wet && wet.isWaterlogged())) return;
        if (ArtifactBlocks.protectedAt(player, block)) return;
        BlockBreakEvent event = new BlockBreakEvent(block, player);
        event.setDropItems(false);
        if (!event.callEvent() || !data.equals(block.getBlockData())) return;
        if (remove) {
            block.setType(Material.AIR);
        } else {
            ((Waterlogged) data).setWaterlogged(false);
            block.setBlockData(data);
        }
        block.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME,
                block.getLocation().add(.5, .5, .5), 6, .25, .25, .25, .025);
    }
}
