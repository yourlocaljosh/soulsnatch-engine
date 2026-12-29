package klism.dev.soulsnatchengine;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.WindCharge;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityKnockbackByEntityEvent;
import org.bukkit.event.entity.EntityKnockbackEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

final class LogoutBodies implements Listener {
    private final SoulsnatchEngine plugin;
    private final Souls souls;
    private final StaffOfHeaven staff;
    private Player replaying;
    private final File file;
    private final YamlConfiguration results;
    private final Map<UUID, Body> active = new HashMap<>();

    boolean hasBody(UUID id) {
        return active.containsKey(id);
    }
    private final Map<Zombie, Body> byZombie = new HashMap<>();
    private final Map<Chunk, Integer> tickets = new HashMap<>();

    private static final class Body {
        final UUID owner;
        final Zombie zombie;
        final List<ItemStack> drops;
        Chunk chunk;
        int ticks;
        int fallImmunity;
        final int duration;
        UUID attacker;

        Body(Player player, Zombie zombie, int remaining, int duration) {
            this.ticks = remaining;
            this.duration = duration;
            owner = player.getUniqueId();
            this.zombie = zombie;
            drops = java.util.Arrays.stream(player.getInventory().getContents())
                    .filter(Objects::nonNull).map(ItemStack::clone).toList();
        }
    }

    LogoutBodies(SoulsnatchEngine plugin, Souls souls, StaffOfHeaven staff) {
        this.staff = staff;
        this.souls = souls;
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "logout-health.yml");
        results = YamlConfiguration.loadConfiguration(file);
    }

    UUID ownerOf(org.bukkit.entity.Entity entity) {
        Body body = byZombie.get(entity);
        return body == null ? null : body.owner;
    }

    void spawn(Player player, UUID last, int remaining, int duration) {
        // Skip natural spawn bonuses. NoAI freezes travel too, so disable only goal processing.
        Zombie zombie = player.getWorld().spawn(player.getLocation(), Zombie.class, false, mob -> {
            mob.setAdult();
            mob.setAware(false);
            mob.setGravity(true);
            mob.setDespawnInPeacefulOverride(net.kyori.adventure.util.TriState.FALSE);
            mob.setCanPickupItems(false);
            mob.setShouldBurnInDay(false);
            mob.setRemoveWhenFarAway(false);
            mob.setPersistent(false);
            mob.customName(Component.text(player.getName()));
            mob.setCustomNameVisible(true);
            mob.getEquipment().clear();
            mob.getEquipment().setArmorContents(player.getInventory().getArmorContents());
            // Equipment and effects add their modifiers on top of the player's base values.
            for (Attribute attribute : List.of(Attribute.ARMOR, Attribute.ARMOR_TOUGHNESS,
                    Attribute.KNOCKBACK_RESISTANCE, Attribute.EXPLOSION_KNOCKBACK_RESISTANCE,
                    Attribute.SAFE_FALL_DISTANCE, Attribute.FALL_DAMAGE_MULTIPLIER, Attribute.GRAVITY)) {
                mob.getAttribute(attribute).setBaseValue(player.getAttribute(attribute).getBaseValue());
            }
            mob.addPotionEffects(player.getActivePotionEffects());
            var max = mob.getAttribute(Attribute.MAX_HEALTH);
            max.setBaseValue(player.getAttribute(Attribute.MAX_HEALTH).getBaseValue());
            if (max.getValue() < player.getHealth()) max.setBaseValue(player.getHealth());
            mob.setHealth(player.getHealth());
            mob.setAbsorptionAmount(player.getAbsorptionAmount());
            mob.setVelocity(player.getVelocity());
            mob.setFallDistance(player.getFallDistance());
            FallImpulse.copy(player, mob);
        });
        if (!zombie.isValid()) {
            plugin.getLogger().warning("Could not spawn logout zombie for " + player.getName());
            return;
        }
        Body body = new Body(player, zombie, remaining, duration);
        body.fallImmunity = staff.takeFallImmunity(player);
        body.attacker = last;
        active.put(body.owner, body);
        byZombie.put(zombie, body);
        trackChunk(body);
    }

    private void trackChunk(Body body) {
        Chunk next = body.zombie.getChunk();
        if (next.equals(body.chunk)) return;
        if (tickets.merge(next, 1, Integer::sum) == 1) next.addPluginChunkTicket(plugin);
        if (body.chunk != null) release(body.chunk);
        body.chunk = next;
    }

    private void release(Chunk chunk) {
        if (tickets.merge(chunk, -1, Integer::sum) == 0) {
            tickets.remove(chunk);
            chunk.removePluginChunkTicket(plugin);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void daylight(EntityCombustEvent event) {
        // Paper 26.4 also ignites undead by entity tag despite setShouldBurnInDay(false).
        // Block and entity ignitions have their own subclasses.
        if (event.getClass() == EntityCombustEvent.class && event.getDuration() == 8
                && byZombie.containsKey(event.getEntity())) event.setCancelled(true);
    }

    // The Bukkit event retains the direct projectile. Paper's replacement reports its shooter.
    @SuppressWarnings("removal")
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void explosion(EntityKnockbackByEntityEvent event) {
        if (event.getCause() != EntityKnockbackEvent.KnockbackCause.EXPLOSION) return;
        Body body = byZombie.get(event.getEntity());
        if (body != null && event.getSourceEntity() instanceof WindCharge) FallImpulse.launch(body.zombie);
    }

    @EventHandler(ignoreCancelled = true)
    public void fall(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        Body body = byZombie.get(event.getEntity());
        if (body != null && body.fallImmunity > 0) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void damage(EntityDamageEvent event) {
        Body body = byZombie.get(event.getEntity());
        if (body != null && CombatTags.dealtDamage(event)) {
            body.ticks = body.duration;
            if (event.getDamageSource().getCausingEntity() instanceof Player attacker) {
                body.attacker = attacker.getUniqueId();
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void transform(EntityTransformEvent event) {
        if (byZombie.containsKey(event.getEntity())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void death(EntityDeathEvent event) {
        Body body = byZombie.get(event.getEntity());
        if (body == null) return;
        event.getDrops().clear();
        for (ItemStack item : body.drops) {
            if (!ToulAbility.isBell(item) && !Blessings.active(item)) event.getDrops().add(item);
        }
        event.setDroppedExp(0);
        UUID killer = Souls.killer(event.getDamageSource(), body.zombie, body.attacker);
        Component announcement = souls.bodyDeath(body.owner, killer, event.getDamageSource(), body.zombie.getLocation());
        if (announcement == null) announcement = Component.translatable("death.attack.generic",
                body.zombie.customName());
        results.set("messages." + body.owner,
                net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(announcement));
        plugin.hillBodyDeath(body.owner, body.zombie.getLocation());
        finish(body, 0);
        Announcements.broadcast(announcement);
        Artifacts.announceDrops(event.getDrops());
    }

    void tick() {
        if (active.isEmpty()) return;
        for (Body body : List.copyOf(active.values())) {
            if (body.fallImmunity > 0) body.fallImmunity--;
            if (--body.ticks == 0 || !body.zombie.isValid()) {
                finish(body, body.zombie.getHealth());
            } else {
                trackChunk(body);
            }
        }
    }

    private void finish(Body body, double health) {
        active.remove(body.owner);
        byZombie.remove(body.zombie);
        results.set(body.owner.toString(), health);
        if (health > 0 && body.zombie.isValid()) {
            String path = "movement." + body.owner;
            results.set(path + ".at", body.zombie.getLocation());
            results.set(path + ".distance", body.zombie.getFallDistance());
            results.set(path + ".velocity", body.zombie.getVelocity());
            FallImpulse.save(body.zombie, results, path);
        }
        save();
        if (health > 0) body.zombie.remove();
        release(body.chunk);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Body body = active.get(player.getUniqueId());
        if (body != null) finish(body, body.zombie.getHealth());
        String key = player.getUniqueId().toString();
        if (!results.contains(key)) return;
        double health = results.getDouble(key);
        String path = "movement." + key;
        Location at = results.getLocation(path + ".at");
        if (health > 0 && at != null && player.teleport(at)) {
            player.setFallDistance((float) results.getDouble(path + ".distance"));
            player.setVelocity(results.getVector(path + ".velocity"));
            FallImpulse.restore(player, results, path);
        }
        results.set(path, null);
        // Leave only protected gear for the replayed death to consume and retain.
        if (health == 0) {
            var inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getSize(); slot++) {
                if (!Blessings.active(inventory.getItem(slot))) inventory.clear(slot);
            }
        }
        if (health == 0) replaying = player;
        try {
            player.setHealth(Math.min(health, player.getAttribute(Attribute.MAX_HEALTH).getValue()));
        } finally {
            replaying = null;
        }
        String message = results.getString("messages." + key);
        if (message != null) {
            player.sendMessage(net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson()
                    .deserialize(message));
            results.set("messages." + key, null);
        }
        player.saveData();
        results.set(key, null);
        save();
    }

    boolean replayingDeath(Player player) {
        return replaying == player;
    }

    private void save() {
        try {
            results.save(file);
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Failed to save logout health", error);
        }
    }

    void close() {
        for (Body body : List.copyOf(active.values())) finish(body, body.zombie.getHealth());
    }
}
