package klism.dev.soulsnatchengine;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

final class CombatTags implements Listener {
    private static final int SECONDS = 30;
    private final Map<UUID, Integer> remaining = new HashMap<>();
    private final Map<UUID, UUID> attackers = new HashMap<>();
    private final Map<UUID, Integer> exiting = new HashMap<>();
    private final Souls souls;
    private final LogoutBodies bodies;

    CombatTags(Souls souls, LogoutBodies bodies) {
        this.souls = souls;
        this.bodies = bodies;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hit(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim
                && event.getDamageSource().getCausingEntity() instanceof Player attacker
                && !victim.equals(attacker) && event.getFinalDamage() > 0) {
            attackers.put(victim.getUniqueId(), attacker.getUniqueId());
            tag(victim, SECONDS);
            tag(attacker, SECONDS);
        }
    }

    void tag(Player player, int seconds) {
        UUID id = player.getUniqueId();
        exiting.remove(id);
        if (remaining.put(id, Math.max(seconds * 20, remaining.getOrDefault(id, 0))) == null) {
            player.sendMessage(Component.text("You have entered combat - " + seconds + "s", NamedTextColor.RED));
        }
        show(player);
    }

    void show(Player player) {
        UUID id = player.getUniqueId();
        int ticks = remaining.getOrDefault(id, 0);
        Component bar = Component.text("Souls: " + souls.balance(id), NamedTextColor.AQUA);
        if (ticks > 0 || exiting.containsKey(id)) {
            bar = bar.append(Component.text(" | ", NamedTextColor.WHITE)).append(ticks > 0
                    ? Component.text("IN COMBAT - " + ((ticks + 19) / 20) + "s", NamedTextColor.RED)
                    : Component.text("OUT OF COMBAT", NamedTextColor.GREEN));
        }
        player.sendActionBar(bar);
    }

    private int pulse;

    void tick() {
        pulse++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            boolean refresh = pulse % 10 == 0;
            if (exiting.containsKey(id) && exiting.merge(id, -1, Integer::sum) == 0) {
                exiting.remove(id);
                refresh = true;
            }
            if (remaining.containsKey(id)) {
                int ticks = remaining.merge(id, -1, Integer::sum);
                refresh |= ticks % 20 == 0;
                if (ticks == 0) {
                    clear(id);
                    exiting.put(id, 20);
                    player.sendMessage(Component.text("You have exited combat", NamedTextColor.GREEN));
                }
            }
            if (refresh) show(player);
        }
    }

    private UUID clear(UUID id) {
        remaining.remove(id);
        exiting.remove(id);
        return attackers.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        Player player = event.getEntity();
        UUID fallback = clear(player.getUniqueId());
        if (bodies.replayingDeath(player)) {
            event.deathMessage(null);
            return;
        }
        UUID killer = Souls.killer(event.getDamageSource(), player, fallback);
        event.deathMessage(souls.death(player.getUniqueId(), killer, event.deathMessage()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        boolean tagged = remaining.containsKey(player.getUniqueId());
        UUID last = clear(player.getUniqueId());
        if (tagged && !player.isDead() && !Bukkit.isStopping()) {
            bodies.spawn(player, last);
        }
    }
}
