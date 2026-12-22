package klism.dev.soulsnatchengine;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.scoreboard.Team;

final class RespawnProtection implements Listener {
    private static final int INVINCIBLE = 60 * 20;
    private static final int PACIFIED = 15 * 60 * 20;
    private final LogoutBodies bodies;
    private final Souls souls;
    private final Map<UUID, TextDisplay> labels = new HashMap<>();

    RespawnProtection(LogoutBodies bodies, Souls souls) {
        this.souls = souls;
        this.bodies = bodies;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void respawn(PlayerRespawnEvent event) {
        if (event.getRespawnReason() == PlayerRespawnEvent.RespawnReason.DEATH) {
            souls.startProtection(event.getPlayer().getUniqueId(), PACIFIED);
        }
    }

    private int seconds(Player player, int duration) {
        // Invincibility occupies the first minute of the same online countdown.
        int remaining = souls.pacifiedTicks(player.getUniqueId()) - (PACIFIED - duration);
        return (Math.max(0, remaining) + 19) / 20;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player victim) {
            if (seconds(victim, INVINCIBLE) > 0) {
                event.setCancelled(true);
                return;
            }
        } else if (!bodies.represents(event.getEntity())) {
            return;
        }
        if (event.getDamageSource().getCausingEntity() instanceof Player attacker
                && !attacker.equals(event.getEntity()) && seconds(attacker, PACIFIED) > 0) {
            event.setCancelled(true);
        }
    }

    Component status(Player player, Component bar, Component divider) {
        int safe = seconds(player, INVINCIBLE);
        int peaceful = seconds(player, PACIFIED);
        if (safe > 0) bar = bar.append(divider).append(Component.text("INVINCIBLE " + safe + "s", NamedTextColor.GRAY));
        if (peaceful > 0) bar = bar.append(divider).append(Component.text(
                "PACIFIED " + CombatTags.clock(peaceful), NamedTextColor.GRAY));
        Team team = player.getScoreboard().getEntryTeam(player.getName());
        if (team != null) {
            Component suffix = peaceful > 0 ? Component.text(" PACIFIED", NamedTextColor.GRAY) : Component.empty();
            if (!team.suffix().equals(suffix)) team.suffix(suffix);
        }
        return bar;
    }

    void follow(Player player) {
        UUID id = player.getUniqueId();
        if (player.isDead() || seconds(player, INVINCIBLE) == 0) {
            remove(id);
            return;
        }
        Location above = player.getLocation().add(0, player.getHeight() + 1.00, 0);
        TextDisplay label = labels.get(id);
        if (label == null || !label.isValid() || label.getWorld() != player.getWorld()) {
            remove(id);
            labels.put(id, player.getWorld().spawn(above, TextDisplay.class, display -> {
                display.text(Component.text("INVINCIBLE", NamedTextColor.GRAY));
                display.setBillboard(Display.Billboard.CENTER);
                display.setPersistent(false);
                display.setTeleportDuration(2);
            }));
        } else if (label.getLocation().distanceSquared(above) > 0.0001) {
            label.teleport(above);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        remove(event.getPlayer().getUniqueId());
        souls.saveProtection(event.getPlayer().getUniqueId());
    }

    private void remove(UUID id) {
        TextDisplay label = labels.remove(id);
        if (label != null) label.remove();
    }

    void close() {
        labels.values().forEach(TextDisplay::remove);
        labels.clear();
        souls.checkpointProtection();
    }
}
