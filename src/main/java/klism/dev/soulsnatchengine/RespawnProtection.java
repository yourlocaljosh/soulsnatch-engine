package klism.dev.soulsnatchengine;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.Collection;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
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
            souls.startProtection(event.getPlayer(), PACIFIED, INVINCIBLE);
        }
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
        if (ticks <= 0 || souls.invincibleTicks(victim.getUniqueId()) > 0 || souls.pacifiedTicks(attacker.getUniqueId()) > 0) return;
        String id = attacker.getUniqueId().toString();
        var allowed = new ArrayList<>(targets(victim));
        if (allowed.contains(id)) return;
        allowed.add(id);
        victim.getPersistentDataContainer().set(RETALIATION, PersistentDataType.LIST.strings(), allowed);
        victim.sendMessage(Component.text("You are now allowed to attack " + attacker.getName(), NamedTextColor.RED));
        attacker.sendMessage(Component.text(victim.getName() + " can now attack you while pacified", NamedTextColor.RED));
    }

    private boolean blocked(Player source, UUID target) {
        return target != null && !target.equals(source.getUniqueId())
                && (souls.graceTicks(target) > 0 || souls.graceTicks(source.getUniqueId()) > 0);
    }

    private boolean blocked(Player source, Entity entity) {
        return blocked(source, entity instanceof Player ? entity.getUniqueId() : bodies.ownerOf(entity));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void attack(PrePlayerAttackEntityEvent event) {
        if (blocked(event.getPlayer(), event.getAttacked())) event.setCancelled(true);
    }

    private static boolean harmful(Collection<PotionEffect> effects) {
        return effects.stream().anyMatch(effect ->
                effect.getType().getEffectCategory() == PotionEffectType.Category.HARMFUL);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void splash(PotionSplashEvent event) {
        if (event.getPotion().getShooter() instanceof Player source && harmful(event.getPotion().getEffects())) {
            for (var entity : event.getAffectedEntities()) {
                if (blocked(source, entity)) event.setIntensity(entity, 0);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void cloud(AreaEffectCloudApplyEvent event) {
        var cloud = event.getEntity();
        if (!(cloud.getSource() instanceof Player source)) return;
        var base = cloud.getBasePotionType();
        if (harmful(cloud.getCustomEffects()) || base != null && harmful(base.getPotionEffects())) {
            event.getAffectedEntities().removeIf(entity -> blocked(source, entity));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        UUID target;
        if (event.getEntity() instanceof Player victim) {
            if (souls.invincibleTicks(victim.getUniqueId()) > 0) {
                event.setCancelled(true);
                return;
            }
            target = victim.getUniqueId();
        } else {
            target = bodies.ownerOf(event.getEntity());
            if (target == null) return;
        }
        if (event.getDamageSource().getCausingEntity() instanceof Player source
                && blocked(source, target)) {
            event.setCancelled(true);
            return;
        }
        // A previous attacker may have respawned since retaliation was granted.
        if (event.getDamageSource().getCausingEntity() instanceof Player attacker
                && !attacker.equals(event.getEntity()) && souls.pacifiedTicks(attacker.getUniqueId()) > 0
                && (souls.pacifiedTicks(target) > 0 || !targets(attacker).contains(target.toString()))) {
            event.setCancelled(true);
        }
    }

    Component status(Player player, Component bar, Component divider) {
        int safe = (souls.invincibleTicks(player.getUniqueId()) + 19) / 20;
        int grace = (souls.graceTicks(player.getUniqueId()) + 19) / 20;
        if (grace > 0) bar = bar.append(divider).append(Component.text(
                "NO-PVP " + CombatTags.clock(grace), NamedTextColor.RED));
        int peaceful = (souls.pacifiedTicks(player.getUniqueId()) + 19) / 20;
        if (safe > 0) bar = bar.append(divider).append(Component.text("INVINCIBLE " + safe + "s", NamedTextColor.GRAY));
        if (peaceful > 0) bar = bar.append(divider).append(Component.text(
                "PACIFIED " + CombatTags.clock(peaceful), NamedTextColor.GRAY));
        Team team = player.getScoreboard().getEntryTeam(player.getName());
        if (team != null) {
            Component suffix = grace > 0 ? Component.text(" NO-PVP", NamedTextColor.RED)
                    : peaceful > 0 ? Component.text(" PACIFIED", NamedTextColor.GRAY) : Component.empty();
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
