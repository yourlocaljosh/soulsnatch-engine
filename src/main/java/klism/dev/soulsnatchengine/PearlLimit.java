package klism.dev.soulsnatchengine;

import io.papermc.paper.event.player.PlayerItemCooldownEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

final class PearlLimit implements Listener {
    static final int LIMIT = 8;
    private static final int COOLDOWN = 4 * 20;
    private static final int RECOVERY = 60 * 20;
    private final Map<UUID, Usage> players = new HashMap<>();
    private final CombatTags tags;
    private final LogoutBodies bodies;

    PearlLimit(CombatTags tags, LogoutBodies bodies) {
        this.tags = tags;
        this.bodies = bodies;
    }

    static final class Usage {
        int used;
        int cooldown;
        int recovery;

        boolean blocked(boolean tagged) {
            return cooldown > 0 || (tagged && used >= LIMIT);
        }

        void launched(boolean tagged) {
            cooldown = COOLDOWN;
            if (tagged) {
                used++;
                recovery = RECOVERY;
            }
        }

        boolean tick(boolean tagged) {
            if (cooldown > 0) cooldown--;
            if (used > 0) {
                if (!tagged && --recovery == 0) used = 0;
            }
            return used == 0 && cooldown == 0;
        }
    }

    void creditKill(UUID id) {
        Usage usage = players.get(id);
        if (usage == null || usage.used == 0) return;
        usage.used = Math.max(0, usage.used - 4);
        Player player = Bukkit.getPlayer(id);
        if (player != null) tags.show(player);
    }

    void enterCombat(UUID id) {
        Usage usage = players.get(id);
        if (usage != null) usage.recovery = RECOVERY;
    }

    @EventHandler
    public void death(PlayerDeathEvent event) {
        players.remove(event.getEntity().getUniqueId());
        event.getEntity().setCooldown(Material.ENDER_PEARL, 0);
    }

    void tick() {
        players.entrySet().removeIf(entry -> {
            UUID id = entry.getKey();
            Usage usage = entry.getValue();
            boolean wasUsed = usage.used > 0;
            boolean finished = usage.tick(tags.tagged(id) || bodies.hasBody(id));
            if (wasUsed && usage.used == 0) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) tags.show(player);
            }
            return finished;
        });
    }

    int used(UUID id) {
        Usage usage = players.get(id);
        return usage == null ? 0 : usage.used;
    }

    int recoveryTicks(UUID id) {
        Usage usage = players.get(id);
        return usage == null || usage.used == 0 ? 0 : usage.recovery;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void check(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof EnderPearl pearl)
                || !(pearl.getShooter() instanceof Player player)) return;
        UUID id = player.getUniqueId();
        Usage usage = players.get(id);
        if (usage != null && usage.blocked(tags.tagged(id))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void launched(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof EnderPearl pearl)
                || !(pearl.getShooter() instanceof Player player)) return;
        UUID id = player.getUniqueId();
        players.computeIfAbsent(id, ignored -> new Usage()).launched(tags.tagged(id));
        player.setCooldown(Material.ENDER_PEARL, COOLDOWN);
        if (tags.tagged(id)) tags.show(player);
    }

    // Vanilla applies its own shorter item cooldown after projectile launch.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void cooldown(PlayerItemCooldownEvent event) {
        if (event.getType() != Material.ENDER_PEARL) return;
        Usage usage = players.get(event.getPlayer().getUniqueId());
        if (usage != null && event.getCooldown() < usage.cooldown) event.setCooldown(usage.cooldown);
    }

    private void restore(Player player) {
        Usage usage = players.get(player.getUniqueId());
        if (usage != null && usage.cooldown > 0) player.setCooldown(Material.ENDER_PEARL, usage.cooldown);
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        restore(event.getPlayer());
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent event) {
        restore(event.getPlayer());
    }
}
