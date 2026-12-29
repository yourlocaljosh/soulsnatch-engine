package klism.dev.soulsnatchengine;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

final class CombatTags implements Listener {
    private static final int SECONDS = 60;
    private final Map<UUID, Integer> remaining = new HashMap<>();
    private final Map<UUID, UUID> attackers = new HashMap<>();
    private final Map<UUID, Integer> exiting = new HashMap<>();
    private final Map<UUID, Integer> durations = new HashMap<>();
    private final RespawnProtection protection;
    private final Souls souls;
    private final LogoutBodies bodies;
    private final SoulUrns urns;
    private final Shrines shrines;
    private final ComboSword comboSword;
    final PearlLimit pearls;

    CombatTags(Souls souls, LogoutBodies bodies, RespawnProtection protection, SoulUrns urns, Shrines shrines,
               ComboSword comboSword) {
        this.shrines = shrines;
        this.comboSword = comboSword;
        this.urns = urns;
        this.protection = protection;
        this.souls = souls;
        this.bodies = bodies;
        pearls = new PearlLimit(this, bodies);
    }

    boolean tagged(UUID id) {
        return remaining.containsKey(id);
    }

    @SuppressWarnings("deprecation")
    static boolean dealtDamage(EntityDamageEvent event) {
        // Paper subtracts spent golden hearts before reporting final health damage.
        var absorption = EntityDamageEvent.DamageModifier.ABSORPTION;
        return event.getFinalDamage() > 0
                || (event.isApplicable(absorption) && event.getDamage(absorption) < 0);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hit(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim
                && event.getDamageSource().getCausingEntity() instanceof Player attacker
                && !victim.equals(attacker) && dealtDamage(event)) {
            protection.hit(victim, attacker);
            attackers.put(victim.getUniqueId(), attacker.getUniqueId());
            tag(victim, SECONDS);
            tag(attacker, SECONDS);
        }
    }

    void tag(Player player) {
        tag(player, SECONDS);
    }

    void tag(Player player, int seconds) {
        UUID id = player.getUniqueId();
        exiting.remove(id);
        if (seconds * 20 >= remaining.getOrDefault(id, 0)) durations.put(id, seconds * 20);
        if (remaining.put(id, Math.max(seconds * 20, remaining.getOrDefault(id, 0))) == null) {
            pearls.enterCombat(id);
            player.sendMessage(Component.text("You have entered combat - " + seconds + "s", NamedTextColor.RED));
        }
        show(player);
    }

    static String clock(int seconds) {
        return "%02d:%02d".formatted(seconds / 60, seconds % 60);
    }


    private static final NamespacedKey TOTEM_END = new NamespacedKey("soulsnatch-engine", "totem_end");

    private static int totemSeconds(Player player) {
        long end = player.getPersistentDataContainer().getOrDefault(TOTEM_END, PersistentDataType.LONG, 0L);
        return (int) Math.ceilDiv(Math.max(0L, end - System.currentTimeMillis()), 1000L);
    }

    private static boolean usingTotem(EntityResurrectEvent event, Player player) {
        return event.getHand() != null
                && player.getInventory().getItem(event.getHand()).getType() == Material.TOTEM_OF_UNDYING;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void checkTotem(EntityResurrectEvent event) {
        if (event.getEntity() instanceof Player player && usingTotem(event, player)
                && totemSeconds(player) > 0) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void startTotemTimer(EntityResurrectEvent event) {
        if (event.getEntity() instanceof Player player && usingTotem(event, player)) {
            player.getPersistentDataContainer().set(TOTEM_END, PersistentDataType.LONG,
                    System.currentTimeMillis() + 300_000L);
            show(player);
        }
    }

    void show(Player player) {
        UUID id = player.getUniqueId();
        int ticks = remaining.getOrDefault(id, 0);
        Component divider = Component.text(" | ", NamedTextColor.WHITE);
        Component bar = comboSword.display(player);
        if (bar != null) bar = bar.append(divider);
        else bar = Component.empty();
        int regen = souls.regenSeconds(id);
        if (regen > 0) {
            bar = bar.append(Component.text("Regenerating " + clock(regen), NamedTextColor.DARK_AQUA))
                    .append(divider);
        }
        Component balance = Component.text(souls.balance(id), NamedTextColor.DARK_AQUA);
        bar = bar.append(balance);
        if (ticks > 0 || exiting.containsKey(id)) {
            bar = bar.append(divider).append(ticks > 0
                    ? Component.text("IN COMBAT - " + ((ticks + 19) / 20) + "s", NamedTextColor.RED)
                    : Component.text("OUT OF COMBAT", NamedTextColor.GREEN));
        }
        bar = protection.status(player, bar, divider);
        var inventory = player.getInventory();
        Component held = heldStatus(player, inventory.getItemInMainHand());
        if (held == null) held = heldStatus(player, inventory.getItemInOffHand());
        if (held != null) bar = balance.append(divider).append(held);
        int cooldown = totemSeconds(player);
        if (cooldown > 0) bar = bar.append(divider).append(
                Component.text("TOTEM CD " + clock(cooldown), NamedTextColor.YELLOW, TextDecoration.BOLD));
        if (ticks > 0) {
            bar = bar.append(divider).append(
                    Component.text(pearls.used(id) + "/" + PearlLimit.LIMIT, NamedTextColor.LIGHT_PURPLE));
        } else if (pearls.recoveryTicks(id) > 0) {
            String cap = String.format(java.util.Locale.ROOT, "PEARL CAP %.2fs", pearls.recoveryTicks(id) / 20.0);
            bar = bar.append(divider).append(Component.text(cap, NamedTextColor.LIGHT_PURPLE));
        }
        Component distance = urns.deliveryDistance(player);
        if (distance != null) bar = bar.append(divider).append(distance);
        Component expiry = urns.expiryTimer(player);
        if (expiry != null) bar = bar.append(divider).append(expiry);
        Component shrineDistance = held == null ? null : shrines.distance(player);
        if (shrineDistance != null) bar = bar.append(divider).append(shrineDistance);
        Component timer = shrines.timer(player);
        if (timer != null) bar = bar.append(divider).append(timer);
        player.sendActionBar(bar);
    }

    private Component heldStatus(Player player, org.bukkit.inventory.ItemStack item) {
        if (MythicalStew.matches(item)) return MythicalStew.COOLDOWN.timer(player);
        if (StaffOfHeaven.isStaff(item)) return StaffOfHeaven.COOLDOWN.timer(player);
        if (Shovelry.isShovel(item)) return Shovelry.COOLDOWN.timer(player);
        if (XvbfBlade.isBlade(item)) return XvbfBlade.COOLDOWN.timer(player);
        if (RenionRing.isRing(item)) return RenionRing.COOLDOWN.timer(player);
        if (ToulAbility.isBell(item)) return ToulAbility.COOLDOWN.timer(player);
        int depth = Drill.depth(item);
        return depth >= 0 ? Drill.status(depth) : null;
    }

    private int pulse;

    void tick() {
        pearls.tick();
        pulse++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            souls.tickProtection(player);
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
            if (refresh || (!tagged(id) && pearls.recoveryTicks(id) > 0) || shrines.nearRitual(player)) show(player);
        }
    }

    private UUID clear(UUID id) {
        remaining.remove(id);
        durations.remove(id);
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
        event.deathMessage(souls.death(player.getUniqueId(), killer, event.deathMessage(), player.getLocation()));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        int ticks = remaining.getOrDefault(player.getUniqueId(), 0);
        int duration = durations.getOrDefault(player.getUniqueId(), SECONDS * 20);
        UUID last = clear(player.getUniqueId());
        if (ticks > 0 && !player.isDead() && !Bukkit.isStopping()) {
            bodies.spawn(player, last, ticks, duration);
        }
    }
}
