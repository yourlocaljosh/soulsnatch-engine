package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.entity.Player;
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
    private static final NamespacedKey RETALIATION = new NamespacedKey("soulsnatch-engine", "retaliation");
    private final LogoutBodies bodies;
    private final Souls souls;

    RespawnProtection(LogoutBodies bodies, Souls souls) {
        this.souls = souls;
        this.bodies = bodies;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void respawn(PlayerRespawnEvent event) {
        if (event.getRespawnReason() == PlayerRespawnEvent.RespawnReason.DEATH) {
            souls.startProtection(event.getPlayer(), PACIFIED);
        }
    }

    static boolean invincible(int pacifiedTicks) {
        return pacifiedTicks > PACIFIED - INVINCIBLE;
    }

    static void clearRetaliation(Player player) {
        player.getPersistentDataContainer().remove(RETALIATION);
    }

    private List<String> targets(Player player) {
        return player.getPersistentDataContainer().getOrDefault(RETALIATION,
                PersistentDataType.LIST.strings(), List.of());
    }

    void hit(Player victim, Player attacker) {
        int ticks = souls.pacifiedTicks(victim.getUniqueId());
        if (ticks <= 0 || invincible(ticks) || souls.pacifiedTicks(attacker.getUniqueId()) > 0) return;
        String id = attacker.getUniqueId().toString();
        var allowed = new ArrayList<>(targets(victim));
        if (allowed.contains(id)) return;
        allowed.add(id);
        victim.getPersistentDataContainer().set(RETALIATION, PersistentDataType.LIST.strings(), allowed);
        victim.sendMessage(Component.text("You are now allowed to attack " + attacker.getName(), NamedTextColor.RED));
        attacker.sendMessage(Component.text(victim.getName() + " can now attack you while pacified", NamedTextColor.RED));
    }

    private int seconds(Player player, int duration) {
        // Invincibility occupies the first minute of the same online countdown.
        int remaining = souls.pacifiedTicks(player.getUniqueId()) - (PACIFIED - duration);
        return (Math.max(0, remaining) + 19) / 20;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        UUID target;
        if (event.getEntity() instanceof Player victim) {
            if (seconds(victim, INVINCIBLE) > 0) {
                event.setCancelled(true);
                return;
            }
            target = victim.getUniqueId();
        } else {
            target = bodies.ownerOf(event.getEntity());
            if (target == null) return;
        }
        // A previous attacker may have respawned since retaliation was granted.
        if (event.getDamageSource().getCausingEntity() instanceof Player attacker
                && !attacker.equals(event.getEntity()) && seconds(attacker, PACIFIED) > 0
                && (souls.pacifiedTicks(target) > 0 || !targets(attacker).contains(target.toString()))) {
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

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        souls.saveProtection(event.getPlayer().getUniqueId());
    }

    void close() {
        souls.checkpointProtection();
    }
}
