package klism.dev.soulsnatchengine;

import io.papermc.paper.event.packet.ClientTickEndEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

final class LavaStrider implements Listener {
    private static final Component NAME = Component.text("Lava Strider Boots", NamedTextColor.YELLOW, TextDecoration.BOLD);
    private final Map<UUID, Location> positions = new HashMap<>();

    static ItemStack create() {
        return Artifacts.create(Material.GOLDEN_BOOTS, NAME, "Lava Strider", false);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        positions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) {
        positions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void move(ClientTickEndEvent event) {
        var player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (!player.isInLava() || player.isFlying() || player.isGliding() || player.isInsideVehicle()
                || player.isDead() || player.getGameMode() == GameMode.SPECTATOR
                || !Artifacts.matches(player.getInventory().getBoots(), Material.GOLDEN_BOOTS, NAME)) {
            positions.remove(id);
            return;
        }
        Location now = player.getLocation();
        Location last = positions.put(id, now);
        if (last == null || last.getWorld() != now.getWorld()) return;
        Vector movement = now.toVector().subtract(last.toVector());
        if (movement.isZero() || movement.lengthSquared() > 1) return;
        var world = now.getWorld();
        boolean shallow = now.getBlock().getType() == Material.LAVA
                && world.getFluidData(now).computeHeight(now) + now.getBlockY() - now.getY() <= 0.4;
        double gravity = player.hasGravity() ? player.getAttribute(Attribute.GRAVITY).getValue() : 0;
        player.setVelocity(nextVelocity(movement, gravity, shallow));
    }

    static Vector nextVelocity(Vector movement, double gravity, boolean shallow) {
        // Steady speed = acceleration / (1 - drag). Reduce the lost fraction by 1/1.25
        // instead of multiplying the player's already boosted velocity every tick.
        double verticalDrag = shallow ? 0.8 : 0.5;
        double fall = gravity * (shallow ? 0.25 + 1.0 / 16 : 0.25);
        double y = movement.getY() * (1 - (1 - verticalDrag) / 1.25) - fall;
        return movement.multiply(0.6).setY(y);
    }
}
