package klism.dev.soulsnatchengine;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Player;
import org.bukkit.entity.SpectralArrow;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerItemBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;

import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;

final class ArrowDeflectCharm implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "arrow_deflect_charm");
    private static final String BROKEN = "Your Arrow Deflect Charm ran out";

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.SHEARS);
        item.editMeta(meta -> {
            meta.itemName(Component.text("Arrow Deflect Charm", GREEN, BOLD));
            meta.addEnchant(Enchantment.UNBREAKING, 1, true);
            meta.lore(List.of(Component.text("80% chance to negate an arrow using 1 durability.", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
        });
        return Artifacts.markConsumable(item);
    }

    private static boolean isCharm(ItemStack item) {
        return item != null && item.getType() == Material.SHEARS
                && item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void hit(ProjectileHitEvent event) {
        if (!(event.getHitEntity() instanceof Player player)
                || !(event.getEntity() instanceof Arrow || event.getEntity() instanceof SpectralArrow)
                || ThreadLocalRandom.current().nextInt(5) == 0) return;
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (!isCharm(item)) continue;
            event.setCancelled(true);
            event.getEntity().remove();
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_LAND, 1, 1);

            // Absorption always costs exactly one point, regardless of Unbreaking.
            Damageable meta = (Damageable) item.getItemMeta();
            int damage = meta.getDamage() + 1;
            int limit = meta.hasMaxDamage() ? meta.getMaxDamage() : item.getType().getMaxDurability();
            if (damage >= limit) {
                inventory.setItem(slot, null);
                player.sendMessage(BROKEN);
            } else {
                meta.setDamage(damage);
                item.setItemMeta(meta);
                inventory.setItem(slot, item);
            }
            return;
        }
    }

    @EventHandler
    public void broken(PlayerItemBreakEvent event) {
        if (isCharm(event.getBrokenItem())) event.getPlayer().sendMessage(BROKEN);
    }
}
