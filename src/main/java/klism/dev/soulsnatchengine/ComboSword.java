package klism.dev.soulsnatchengine;

import io.papermc.paper.event.player.PlayerArmSwingEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK;
import static org.bukkit.event.entity.EntityDamageEvent.DamageModifier.*;

final class ComboSword implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "combo_sword");
    private final Map<UUID, Combo> combos = new HashMap<>();

    private final XvbfBlade blade;

    private final JuniperAxe axe;

    ComboSword(XvbfBlade blade, JuniperAxe axe) {
        this.axe = axe;
        this.blade = blade;
    }

    private static final class Combo {
        final UUID target;
        int hits;
        boolean awaitingSwing;

        Combo(UUID target) {
            this.target = target;
        }
    }

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.DIAMOND_SWORD);
        item.editMeta(meta -> {
            meta.itemName(text("Selettolen's Combo Sword", GREEN, BOLD));
            meta.lore(List.of(
                    text("Every 3rd combo hit begins auto crit", GRAY).decoration(ITALIC, false),
                    text(" until the combo is broken.", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
        });
        return Artifacts.mark(item);
    }

    private static boolean equipped(Player player) {
        ItemStack sword = player.getInventory().getItemInMainHand();
        return sword.getType() == Material.DIAMOND_SWORD
                && sword.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN);
    }

    // The attack packet precedes the punch packet. Only a landed hit earns
    // one matching swing, including when both packets arrive in different ticks.
    @EventHandler(priority = EventPriority.MONITOR)
    public void attempt(PrePlayerAttackEntityEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        Combo combo = combos.get(id);
        if (combo == null) return;
        if (event.isCancelled() || !event.willAttack() || !combo.target.equals(event.getAttacked().getUniqueId())
                || !equipped(event.getPlayer())) {
            combos.remove(id);
        } else {
            combo.awaitingSwing = false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void swing(PlayerArmSwingEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        UUID id = event.getPlayer().getUniqueId();
        Combo combo = combos.get(id);
        if (combo == null) return;
        if (combo.awaitingSwing) combo.awaitingSwing = false;
        else combos.remove(id);
    }

    private static boolean landed(EntityDamageByEntityEvent event) {
        return !event.isCancelled() && event.getDamage(BLOCKING) >= 0
                && (event.getFinalDamage() > 0 || event.getDamage(ABSORPTION) < 0);
    }

    // Combine both artifacts before applying the multiplier so crits never stack.
    private boolean autoCrit(Player attacker, LivingEntity victim) {
        Combo combo = combos.get(attacker.getUniqueId());
        return blade.nextCritical(attacker) || (combo != null && combo.hits >= 2
                && combo.target.equals(victim.getUniqueId()) && equipped(attacker));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void critical(EntityDamageByEntityEvent event) {
        if (event.getCause() == ENTITY_ATTACK && !event.isCritical()
                && event.getDamager() instanceof Player attacker
                && event.getEntity() instanceof LivingEntity victim
                && landed(event) && autoCrit(attacker, victim)) {
            event.setDamage(event.getDamage() * 1.5);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void hit(EntityDamageByEntityEvent event) {
        boolean landed = landed(event);
        if (landed && event.getEntity() instanceof Player victim) combos.remove(victim.getUniqueId());
        if (event.getCause() != ENTITY_ATTACK || !(event.getDamager() instanceof Player attacker)) return;
        UUID id = attacker.getUniqueId();
        if (!landed || !(event.getEntity() instanceof LivingEntity victim)) {
            combos.remove(id);
            return;
        }
        boolean critical = event.isCritical() || autoCrit(attacker, victim);
        if (critical && victim instanceof Player player) axe.critical(attacker, player);
        if (!event.isCritical() && critical) {
            var at = victim.getLocation().add(0, victim.getHeight() / 2, 0);
            victim.getWorld().spawnParticle(Particle.CRIT, at, 16, .3, .5, .3, .15);
            victim.getWorld().playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1, 1);
        }
        blade.landed(attacker);
        if (!(victim instanceof Player) || !equipped(attacker)) {
            combos.remove(id);
            return;
        }
        UUID target = victim.getUniqueId();
        Combo combo = combos.get(id);
        if (combo == null || !combo.target.equals(target)) {
            combo = new Combo(target);
            combos.put(id, combo);
        }
        combo.awaitingSwing = true;
        combo.hits = Math.min(3, combo.hits + 1);
    }

    private void clear(UUID id) {
        combos.remove(id);
        combos.values().removeIf(combo -> combo.target.equals(id));
    }

    @EventHandler
    public void death(PlayerDeathEvent event) {
        clear(event.getEntity().getUniqueId());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        clear(event.getPlayer().getUniqueId());
    }
}
