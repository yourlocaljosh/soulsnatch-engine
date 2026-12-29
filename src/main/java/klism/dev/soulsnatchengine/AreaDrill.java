package klism.dev.soulsnatchengine;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.ItemMeta;

final class AreaDrill implements Listener {
    static final String ID = "bl4z3dudes_drill";
    static final Component NAME = Component.text("Bl4z3Dude's Drill", NamedTextColor.GOLD, TextDecoration.BOLD);
    private final BarrelLocks locks;
    private boolean mining;

    AreaDrill(BarrelLocks locks) {
        this.locks = locks;
    }

    static ItemStack create() {
        return Artifacts.create(Material.GOLDEN_PICKAXE, NAME, "Mines a 3x3 area.", false);
    }

    static boolean matches(ItemStack item) {
        return Artifacts.matches(item, Material.GOLDEN_PICKAXE, NAME);
    }

    static boolean forbidden(Enchantment enchant) {
        return enchant.equals(Enchantment.FORTUNE) || enchant.equals(Enchantment.SILK_TOUCH);
    }

    static boolean stripForbidden(ItemMeta meta) {
        return meta.removeEnchant(Enchantment.FORTUNE) | meta.removeEnchant(Enchantment.SILK_TOUCH);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void anvil(PrepareAnvilEvent event) {
        var result = event.getResult();
        if (!matches(result)) return;
        var meta = result.getItemMeta();
        if (!stripForbidden(meta)) return;
        result.setItemMeta(meta);
        var first = event.getInventory().getFirstItem();
        event.setResult(first != null && first.getEnchantments().equals(result.getEnchantments())
                && java.util.Objects.equals(first.getItemMeta().displayName(), meta.displayName()) ? null : result);
    }

    @EventHandler(ignoreCancelled = true)
    public void offers(PrepareItemEnchantEvent event) {
        if (!matches(event.getItem())) return;
        var offers = event.getOffers();
        for (int i = 0; i < offers.length; i++) {
            if (offers[i] != null && forbidden(offers[i].getEnchantment())) offers[i] = null;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void enchant(EnchantItemEvent event) {
        if (!matches(event.getItem())) return;
        event.getEnchantsToAdd().keySet().removeIf(AreaDrill::forbidden);
        if (event.getEnchantsToAdd().isEmpty()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void mine(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (mining || event instanceof ArtifactBlocks.AbilityBreak
                || !matches(player.getInventory().getItemInMainHand())) return;
        Block center = event.getBlock();
        var eye = player.getEyeLocation();
        var hit = center.rayTrace(eye, eye.getDirection(), 10, FluidCollisionMode.NEVER);
        BlockFace face = hit != null ? hit.getHitBlockFace()
                : Math.abs(eye.getPitch()) > 45 ? BlockFace.UP : player.getFacing();
        mining = true;
        try {
            for (int u = -1; u <= 1; u++) {
                for (int v = -1; v <= 1; v++) {
                    if (u == 0 && v == 0) continue;
                    int y = face.getModY() == 0 ? v : 0;
                    if (center.getY() + y < center.getWorld().getMinHeight()
                            || center.getY() + y >= center.getWorld().getMaxHeight()) continue;
                    Block block = switch (face) {
                        case UP, DOWN -> center.getRelative(u, 0, v);
                        case EAST, WEST -> center.getRelative(0, v, u);
                        default -> center.getRelative(u, v, 0);
                    };
                    if (!eligible(player, block)) continue;
                    if (!matches(player.getInventory().getItemInMainHand())) return;
                    // Native player breaks check harvest tier, XP, game mode and protection events.
                    player.breakBlock(block);
                }
            }
        } finally {
            mining = false;
        }
    }

    private boolean eligible(Player player, Block block) {
        Material type = block.getType();
        return Tag.MINEABLE_PICKAXE.isTagged(type) && type.getHardness() >= 0 && type.getHardness() <= 5
                && !locks.locked(block) && !ArtifactBlocks.protectedAt(player, block)
                && !(block.getState(false) instanceof InventoryHolder);
    }
}
