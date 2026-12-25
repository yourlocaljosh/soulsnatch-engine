package klism.dev.soulsnatchengine;

import java.util.*;
import org.bukkit.*;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.*;
import static org.bukkit.persistence.PersistentDataType.*;

final class Jane implements Listener {
    private static final NamespacedKey SHOTS = new NamespacedKey("soulsnatch-engine", "jane_shots");
    private static final NamespacedKey SHOOTER = new NamespacedKey("soulsnatch-engine", "jane_shooter");
    private final SoulsnatchEngine plugin;
    private final Set<AbstractArrow> trails = new HashSet<>();
    private final Map<UUID, Boolean> volleys = new HashMap<>();
    private final Set<Echo> pending = new HashSet<>();
    private Echo repeating;

    private record Echo(LivingEntity victim, DamageSource source, String name, double raw, double amount) {}

    Jane(SoulsnatchEngine plugin) {
        this.plugin = plugin;
    }

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.CROSSBOW);
        item.editMeta(meta -> {
            meta.itemName(text("Jane!", DARK_RED, BOLD));
            meta.lore(List.of(
                    text("Every 3rd shot inflicts a second", GRAY).decoration(ITALIC, false),
                    text(" tick of damage 1 second later.", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(SHOTS, INTEGER, 0);
        });
        return Artifacts.mark(item);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void shoot(EntityShootBowEvent event) {
        ItemStack bow = event.getBow();
        if (!(event.getEntity() instanceof Player player) || bow == null || bow.getType() != Material.CROSSBOW) return;
        Integer count = bow.getPersistentDataContainer().get(SHOTS, INTEGER);
        if (count == null) return;
        // Multishot emits a shoot event per projectile in the same tick.
        boolean third = volleys.computeIfAbsent(player.getUniqueId(), id -> {
            int next = (count + 1) % 3;
            bow.editPersistentDataContainer(data -> data.set(SHOTS, INTEGER, next));
            return next == 0;
        });
        if (third && event.getProjectile() instanceof AbstractArrow arrow) {
            arrow.getPersistentDataContainer().set(SHOOTER, STRING, player.getName());
            trails.add(arrow);
        }
    }

    void tick() {
        volleys.clear();
        trails.removeIf(arrow -> !arrow.isValid() || arrow.isInBlock());
        for (AbstractArrow arrow : trails) {
            arrow.getWorld().spawnParticle(Particle.DRIPPING_LAVA, arrow.getLocation(), 3, .06, .06, .06, 0);
        }
    }

    private static double amount(EntityDamageByEntityEvent event) {
        return event.getFinalDamage() - event.getDamage(ABSORPTION);
    }

    // Match the original post-mitigation hit without applying armor twice.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void match(EntityDamageByEntityEvent event) {
        if (repeating == null || event.getEntity() != repeating.victim()
                || !event.getDamager().equals(repeating.source().getDirectEntity())) return;
        event.setDamage(BASE, event.getDamage() + repeating.amount() - amount(event));
        if (event.isApplicable(ABSORPTION)) {
            event.setDamage(ABSORPTION, -Math.min(repeating.amount(), repeating.victim().getAbsorptionAmount()));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof AbstractArrow arrow)
                || !(event.getEntity() instanceof LivingEntity victim) || amount(event) <= 0) return;
        if (repeating != null && victim.equals(repeating.victim())
                && arrow.equals(repeating.source().getDirectEntity())) {
            victim.getWorld().spawnParticle(Particle.DRIPPING_LAVA,
                    victim.getLocation().add(0, victim.getHeight() * .75, 0), 24, .3, .35, .3, 0);
            if (victim instanceof Player player) player.sendMessage("Hit by " + repeating.name() + "'s Jane!");
            return;
        }
        String name = arrow.getPersistentDataContainer().get(SHOOTER, STRING);
        if (name == null || event.getDamage(BLOCKING) < 0) return;
        Echo echo = new Echo(victim, event.getDamageSource(), name, event.getDamage(), amount(event));
        pending.add(echo);
        Bukkit.getScheduler().runTaskLater(plugin, () -> repeat(echo), 20);
    }

    private void repeat(Echo echo) {
        LivingEntity victim = echo.victim();
        if (!pending.remove(echo) || !victim.isValid() || victim.isDead()) return;
        int immunity = victim.getNoDamageTicks();
        repeating = echo;
        try {
            victim.setNoDamageTicks(0);
            victim.damage(echo.raw(), echo.source());
        } finally {
            repeating = null;
            if (victim.getNoDamageTicks() < immunity) victim.setNoDamageTicks(immunity);
        }
    }

    @EventHandler
    public void death(EntityDeathEvent event) {
        pending.removeIf(echo -> echo.victim().equals(event.getEntity()));
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        pending.removeIf(echo -> echo.victim().equals(event.getPlayer()));
    }
}
