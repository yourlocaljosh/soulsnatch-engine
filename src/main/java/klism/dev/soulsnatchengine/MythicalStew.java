package klism.dev.soulsnatchengine;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.time.Duration;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.ItemStack;

final class MythicalStew implements Listener {
    private static final Component NAME = Component.text("Mythical Stew", NamedTextColor.GRAY, TextDecoration.BOLD);
    static final AbilityCooldown COOLDOWN = new AbilityCooldown(
            new NamespacedKey("soulsnatch-engine", "mythical_stew"), "Mythical Stew", Duration.ofSeconds(180));

    static ItemStack create() {
        ItemStack item = Artifacts.create(Material.MUSHROOM_STEW, NAME, "Instantly heal 3 hearts. 180s cooldown.", true);
        item.unsetData(DataComponentTypes.CONSUMABLE);
        item.unsetData(DataComponentTypes.FOOD);
        return item;
    }

    static boolean matches(ItemStack item) {
        return Artifacts.matches(item, Material.MUSHROOM_STEW, NAME);
    }

    @EventHandler
    public void consume(PlayerItemConsumeEvent event) {
        if (matches(event.getItem())) event.setCancelled(true);
    }

    @EventHandler
    public void use(PlayerInteractEvent event) {
        if (!event.getAction().isRightClick() || !matches(event.getItem())) return;
        boolean denied = event.useItemInHand() == Event.Result.DENY;
        event.setCancelled(true);
        var player = event.getPlayer();
        if (denied || player.getGameMode() == GameMode.SPECTATOR || player.isDead()
                || player.getHealth() >= player.getAttribute(Attribute.MAX_HEALTH).getValue()) return;
        if (COOLDOWN.start(player)) player.heal(6);
    }
}
