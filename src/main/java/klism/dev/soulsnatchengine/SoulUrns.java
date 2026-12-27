package klism.dev.soulsnatchengine;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class SoulUrns implements Listener, TabExecutor {
    private enum Kind {
        SOUL(DARK_AQUA), GEAR(DARK_GREEN), ARTIFACT(RED);

        final Component title;
        Kind(net.kyori.adventure.text.format.NamedTextColor color) {
            title = text(name() + " URN", color, TextDecoration.BOLD).decoration(TextDecoration.ITALIC, false);
        }
    }

    private final SoulsnatchEngine plugin;
    private final Souls souls;
    private final Artifacts artifacts;
    private final NamespacedKey key;
    private final File file;
    private final List<Urn> ground = new ArrayList<>();
    private final Map<UUID, Urn> carried = new HashMap<>();
    private static final int PICKUP_COOLDOWN = 60;
    private static final long HOUR = 3_600_000L;
    private final Location[] sites = new Location[4];
    private Kind nextKind;
    private long nextSpawn;
    private Urn scheduled;
    private boolean warningPending;
    private Location shrine;
    private int ticks;

    private static final class Urn {
        final UUID id = UUID.randomUUID();
        final Kind kind;
        final int value;
        final Location destination; // Manual urns follow the shared shrine.
        long expiresAt;
        int pickupTick;
        Location base;
        boolean dropRequested;
        ItemDisplay pot;
        TextDisplay label;
        Interaction hitbox;

        Urn(Location base, Kind kind, int value, Location destination) {
            this.destination = destination;
            this.kind = kind;
            this.base = base;
            this.value = value;
        }

        void hide() {
            if (pot != null) pot.remove();
            if (label != null) label.remove();
            if (hitbox != null) hitbox.remove();
            pot = null;
            label = null;
            hitbox = null;
        }

        void animate(int tick) {
            World world = base.getWorld();
            if (!world.isChunkLoaded(base.getBlockX() >> 4, base.getBlockZ() >> 4)) return;
            Location center = base.clone().add(0, 0.95 + 0.09 * Math.sin(tick * Math.PI / 40), 0);
            center.setRotation(tick % 240 * 1.5f, 0);
            if (pot == null || !pot.isValid() || !label.isValid() || !hitbox.isValid()) {
                hide();
                pot = world.spawn(center, ItemDisplay.class, display -> {
                    display.setPersistent(false);
                    display.setItemStack(ItemStack.of(Material.DECORATED_POT));
                    display.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                    display.setTeleportDuration(2);
                });
                label = world.spawn(base.clone().add(0, 1.65, 0), TextDisplay.class, display -> {
                    display.setPersistent(false);
                    display.setBillboard(Display.Billboard.CENTER);
                    display.text(switch (kind) {
                        case SOUL -> text(value, DARK_AQUA);
                        case GEAR -> text("GEAR + " + value, DARK_GREEN);
                        case ARTIFACT -> text("ARTIFACT", RED);
                    });
                });
                hitbox = world.spawn(base.clone().add(0, 0.35, 0), Interaction.class, target -> {
                    target.setPersistent(false);
                    target.setInteractionWidth(1.0f);
                    target.setInteractionHeight(1.2f);
                    target.setResponsive(true);
                });
            } else {
                pot.teleport(center);
            }
            if (tick % 6 == 0) world.spawnParticle(Particle.SOUL, center, 2, 0.3, 0.25, 0.3, 0.02);
        }
    }

    SoulUrns(SoulsnatchEngine plugin, Souls souls, Artifacts artifacts) {
        this.artifacts = artifacts;
        this.plugin = plugin;
        this.souls = souls;
        key = new NamespacedKey(plugin, "soul_urn");
        file = new File(plugin.getDataFolder(), "urns.yml");
        YamlConfiguration data = YamlConfiguration.loadConfiguration(file);
        shrine = data.getLocation("shrine");
        for (int i = 0; i < sites.length; i++) sites[i] = data.getLocation("sites." + i);
        if (configured() && data.contains("nextKind")) {
            String savedKind = data.getString("nextKind");
            nextKind = savedKind == null ? rollKind() : Kind.valueOf(savedKind);
            nextSpawn = data.getLong("nextSpawn", System.currentTimeMillis() + 300_000L);
        }
        var entries = data.getConfigurationSection("urns");
        if (entries != null) {
            for (String index : entries.getKeys(false)) {
                Location base = entries.getLocation(index + ".base");
                int value = entries.getInt(index + ".value");
                Kind kind = Kind.valueOf(entries.getString(index + ".kind", "SOUL"));
                if (base != null && (kind == Kind.ARTIFACT || value > 0)) {
                    Urn urn = new Urn(base, kind, value, entries.getLocation(index + ".destination"));
                    if (urn.destination != null || entries.contains(index + ".expiresAt")) {
                        urn.expiresAt = entries.getLong(index + ".expiresAt", System.currentTimeMillis() + HOUR);
                        // Older versions could save several scheduled urns. Keep the last saved one.
                        if (scheduled != null) ground.remove(scheduled);
                        scheduled = urn;
                        warningPending = data.getBoolean("warningPending", urn.expiresAt - System.currentTimeMillis() > HOUR / 2);
                    }
                    ground.add(urn);
                }
            }
        }
        Bukkit.getOnlinePlayers().forEach(this::clean);
    }

    // A carried urn keeps its last ground location as a fallback on unexpected shutdown.
    private void save() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("shrine", shrine);
        for (int i = 0; i < sites.length; i++) data.set("sites." + i, sites[i]);
        if (nextKind != null) {
            data.set("nextKind", nextKind.name());
            data.set("nextSpawn", nextSpawn);
            data.set("warningPending", warningPending);
        }
        List<Urn> all = new ArrayList<>(ground);
        all.addAll(carried.values());
        for (int i = 0; i < all.size(); i++) {
            Urn urn = all.get(i);
            data.set("urns." + i + ".base", urn.base);
            if (urn == scheduled) data.set("urns." + i + ".expiresAt", urn.expiresAt);
            data.set("urns." + i + ".destination", urn.destination);
            data.set("urns." + i + ".kind", urn.kind.name());
            data.set("urns." + i + ".value", urn.value);
        }
        try {
            data.save(file);
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Cannot save soul urns", error);
        }
    }

    private boolean configured() {
        return Arrays.stream(sites).anyMatch(Objects::nonNull);
    }

    private static Kind rollKind() {
        int roll = ThreadLocalRandom.current().nextInt(100);
        return roll < 65 ? Kind.SOUL : roll < 90 ? Kind.GEAR : Kind.ARTIFACT;
    }

    private void spawnScheduled() {
        if (scheduled != null) return;
        var available = java.util.stream.IntStream.range(0, sites.length).filter(i -> sites[i] != null).toArray();
        var random = ThreadLocalRandom.current();
        int site = available[random.nextInt(available.length)];
        Location end = sites[site ^ 1];
        if (end == null && available.length > 1) {
            int other = available[random.nextInt(available.length - 1)];
            end = sites[other == site ? available[available.length - 1] : other];
        }
        scheduled = new Urn(sites[site], nextKind, nextKind == Kind.ARTIFACT ? 0 : 50, end);
        scheduled.expiresAt = System.currentTimeMillis() + HOUR;
        ground.add(scheduled);
        warningPending = true;
        nextKind = rollKind();
        nextSpawn = 0;
        save();
        announceSpawn(scheduled);
    }

    private void announceSpawn(Urn urn) {
        urn.animate(ticks);
        Bukkit.broadcast(text("The ", WHITE).append(urn.kind.title)
                .append(text(" has spawned at ")).append(text(coordinates(urn.base), GOLD)).append(text("!")));
    }

    private void finish(Urn urn) {
        if (urn != scheduled) return;
        scheduled = null;
        warningPending = false;
        nextSpawn = System.currentTimeMillis() + HOUR;
    }

    private static int secondsLeft(long deadline) {
        return (int) Math.max(0, Math.ceilDiv(deadline - System.currentTimeMillis(), 1000L));
    }

    private static Component duration(long deadline, boolean and) {
        int seconds = secondsLeft(deadline);
        return text().append(text(seconds / 60, GOLD)).append(text(and ? " minutes and " : " minutes "))
                .append(text(seconds % 60, GOLD)).append(text(" seconds")).build();
    }

    private static Component status(Urn urn, Location at) {
        return text().color(WHITE).append(urn.kind.title).append(text(" is at "))
                .append(text(coordinates(at), GOLD)).append(text(" and despawns in "))
                .append(duration(urn.expiresAt, false)).append(text("!")).build();
    }

    private void showStatus(CommandSender sender) {
        if (scheduled != null) {
            Location at = scheduled.base;
            for (var entry : carried.entrySet()) {
                if (entry.getValue() != scheduled) continue;
                Player carrier = Bukkit.getPlayer(entry.getKey());
                if (carrier != null) at = carrier.getLocation();
                break;
            }
            sender.sendMessage(status(scheduled, at));
            return;
        }
        sender.sendMessage(nextKind == null ? text("The urn cycle has not started.", DARK_GRAY)
                : text().color(DARK_GRAY).append(nextKind.title).append(text(" spawns in "))
                        .append(duration(nextSpawn, false)).build());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            showStatus(sender);
            return true;
        }
        if (!sender.hasPermission("soulsnatch.urn")) {
            sender.sendMessage(text("You do not have permission to manage urns.", RED));
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("cycle") && args[1].equalsIgnoreCase("begin")) {
            if (!configured()) sender.sendMessage("Set a site with /urn setup <0-3> first.");
            else if (nextKind != null) sender.sendMessage("The urn cycle is already running.");
            else {
                nextKind = rollKind();
                spawnScheduled();
                if (destination(scheduled) == null) sender.sendMessage("Set a delivery point with /urn end <x> <y> <z>.");
            }
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reset")) {
            ground.forEach(Urn::hide);
            ground.clear();
            carried.clear();
            shrine = null;
            Arrays.fill(sites, null);
            nextKind = null;
            scheduled = null;
            warningPending = false;
            Bukkit.getOnlinePlayers().forEach(this::clean);
            save();
            sender.sendMessage("All urns, spawn sites and the shrine have been cleared.");
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Run this command in the objective's world as a player.");
            return true;
        }
        if (args[0].equalsIgnoreCase("setup")) {
            if (args.length != 2 || !args[1].matches("[0-3]")) {
                sender.sendMessage(text("Use /urn setup <0-3>.", RED));
                return true;
            }
            int site = Integer.parseInt(args[1]);
            sites[site] = player.getLocation();
            sender.sendMessage("Urn site " + site + " set at " + coordinates(sites[site]) + ".");
            save();
            return true;
        }
        try {
            if (args.length == 4 && args[0].equalsIgnoreCase("end")) {
                int x = Integer.parseInt(args[1]);
                int y = Integer.parseInt(args[2]);
                int z = Integer.parseInt(args[3]);
                shrine = new Location(player.getWorld(), x, y, z);
                for (Player online : Bukkit.getOnlinePlayers()) {
                    Urn urn = carried.get(online.getUniqueId());
                    if (urn != null && matches(online, urn)) {
                        online.getInventory().setItemInOffHand(lantern(urn));
                    }
                }
                save();
                sender.sendMessage("Soul shrine set in " + player.getWorld().getName() + " at " + coordinates(shrine));
                return true;
            }
            if (args.length >= 1 && args.length <= 3 && args[0].equalsIgnoreCase("spawn")) {
                Kind kind = args.length == 1 ? Kind.SOUL : Kind.valueOf(args[1].toUpperCase(Locale.ROOT));
                int value = 0;
                if (kind == Kind.ARTIFACT) {
                    if (args.length == 3) return false;
                } else {
                    value = args.length == 3 ? Integer.parseInt(args[2]) : 50;
                    if (value <= 0) return false;
                }
                Urn urn = new Urn(player.getLocation(), kind, value, null);
                ground.add(urn);
                save();
                announceSpawn(urn);
                sender.sendMessage("Spawned " + kind + " URN" + (value == 0 ? "." : " worth " + value + " souls.")
                        + (shrine == null ? " Set a shrine with /urn end <x> <y> <z>." : ""));
                return true;
            }
        } catch (NumberFormatException invalid) {
            sender.sendMessage(text("Use integer coordinates and a positive whole soul value.", RED));
            return true;
        } catch (IllegalArgumentException unknownKind) {
            return false;
        }
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("soulsnatch.urn")) return List.of();
        List<String> choices = args.length == 1 ? List.of("spawn", "end", "reset", "setup", "cycle")
                : args.length == 2 && args[0].equalsIgnoreCase("cycle") ? List.of("begin")
                : args.length == 2 && args[0].equalsIgnoreCase("setup") ? List.of("0", "1", "2", "3")
                : args.length == 2 && args[0].equalsIgnoreCase("spawn") ? List.of("soul", "gear", "artifact") : List.of();
        return choices.stream().filter(s -> s.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
    }

    private Location destination(Urn urn) {
        return urn.destination == null ? shrine : urn.destination;
    }

    private static String coordinates(Location shrine) {
        return shrine.getBlockX() + " " + shrine.getBlockY() + " " + shrine.getBlockZ();
    }

    private ItemStack lantern(Urn urn) {
        ItemStack item = ItemStack.of(Material.SOUL_LANTERN);
        item.editMeta(meta -> {
            meta.displayName(urn.kind.title);
            Location shrine = destination(urn);
            String lore = shrine == null ? "No shrine has been set." : "Deliver this to shrine at " + coordinates(shrine) + "!";
            meta.lore(List.of(text(lore, GRAY).decoration(TextDecoration.ITALIC, false)));
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, urn.id.toString());
        });
        return item;
    }

    private String marker(ItemStack item) {
        if (item == null || item.getType() != Material.SOUL_LANTERN) return null;
        return item.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private boolean matches(Player player, Urn urn) {
        return urn.id.toString().equals(marker(player.getInventory().getItemInOffHand()));
    }

    private void clean(Player player) {
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getSize(); i++) {
            if (marker(inventory.getItem(i)) != null) inventory.clear(i);
        }
        if (marker(player.getItemOnCursor()) != null) player.setItemOnCursor(null);
    }

    @EventHandler(ignoreCancelled = true)
    public void interact(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (event.getHand() == EquipmentSlot.OFF_HAND && marker(player.getInventory().getItemInOffHand()) != null) {
            event.setCancelled(true);
            return;
        }
        if (!(event.getRightClicked() instanceof Interaction target)) return;
        for (Iterator<Urn> it = ground.iterator(); it.hasNext();) {
            Urn urn = it.next();
            if (!target.equals(urn.hitbox)) continue;
            event.setCancelled(true);
            if (ticks < urn.pickupTick || expired(urn)) return;
            if (player.getGameMode() == GameMode.SPECTATOR || carried.containsKey(player.getUniqueId())) return;
            if (XvbfBlade.isCopy(player.getInventory().getItemInOffHand())) return;
            if (ToulAbility.isBell(player.getInventory().getItemInOffHand())
                    && player.getInventory().firstEmpty() < 0) {
                player.sendMessage("Make room for your TOUL ability first.");
                return;
            }
            it.remove();
            urn.hide();
            carried.put(player.getUniqueId(), urn);
            var inventory = player.getInventory();
            ItemStack previous = inventory.getItemInOffHand().clone();
            inventory.setItemInOffHand(lantern(urn));
            if (!previous.getType().isAir()) {
                for (ItemStack extra : inventory.addItem(previous).values()) {
                    player.getWorld().dropItem(player.getLocation(), extra);
                }
            }
            Bukkit.broadcast(text(player.getName() + " picked up the ").append(urn.kind.title).append(text("!")));
            Location targetSite = destination(urn);
            if (targetSite == null) {
                player.sendMessage(text("No shrine has been set.", GRAY));
            } else {
                Component message = text("Deliver the urn to ", WHITE).append(text(coordinates(targetSite), GOLD));
                if (urn == scheduled) message = message.append(text(" in ")).append(duration(urn.expiresAt, true));
                player.sendMessage(message.append(text("!")));
            }
            return;
        }
    }

    private boolean expired(Urn urn) {
        return urn == scheduled && System.currentTimeMillis() >= urn.expiresAt;
    }

    private void drop(Player player) {
        Urn urn = carried.remove(player.getUniqueId());
        if (urn == null) return;
        clean(player);
        if (expired(urn)) {
            finish(urn);
            player.sendMessage("Urn expired");
            save();
            return;
        }
        urn.dropRequested = false;
        urn.pickupTick = ticks + PICKUP_COOLDOWN;
        urn.base = player.getLocation();
        ground.add(urn);
        save();
    }

    Component expiryTimer(Player player) {
        if (scheduled == null || carried.get(player.getUniqueId()) != scheduled || !matches(player, scheduled)) return null;
        return text("URN expires in " + CombatTags.clock(secondsLeft(scheduled.expiresAt)), scheduled.kind.title.color());
    }

    Component deliveryDistance(Player player) {
        Urn urn = carried.get(player.getUniqueId());
        if (urn == null || !matches(player, urn)) return null;
        Location shrine = destination(urn);
        if (shrine == null || !player.getWorld().equals(shrine.getWorld())) return text("-1m", YELLOW);
        Location here = player.getLocation();
        long meters = atShrine(here, shrine) ? 0
                : Math.round(here.toBlockLocation().distance(shrine.toBlockLocation()));
        return text(meters + "m", YELLOW);
    }

    private boolean atShrine(Location here, Location shrine) {
        if (shrine == null || !shrine.getWorld().equals(here.getWorld())
                || here.getBlockX() != shrine.getBlockX() || here.getBlockZ() != shrine.getBlockZ()) return false;
        // The destination can identify either the carrier's feet or the block supporting them.
        int height = here.getBlockY() - shrine.getBlockY();
        return height == 0 || (height == 1 && !shrine.getBlock().isPassable());
    }

    void tick() {
        ticks++;
        long now = System.currentTimeMillis();
        if (scheduled != null && now >= scheduled.expiresAt && ground.remove(scheduled)) {
            scheduled.hide();
            finish(scheduled);
            save();
        }
        if (ticks % 2 == 0) ground.forEach(urn -> urn.animate(ticks));
        if (!carried.isEmpty()) Bukkit.getOnlinePlayers().forEach(this::checkCarrier);
        if (nextKind == null) return;
        if (scheduled == null) {
            if (now >= nextSpawn) spawnScheduled();
        } else if (warningPending && scheduled.expiresAt - now <= HOUR / 2) {
            warningPending = false;
            save();
            Bukkit.broadcast(text("The ").append(scheduled.kind.title).append(text(" will expire in 30m!")));
        }
    }

    private void checkCarrier(Player player) {
        UUID id = player.getUniqueId();
        Urn urn = carried.get(id);
        if (urn == null) return;
        if (expired(urn) || urn.dropRequested || !matches(player, urn) || player.isDead()) {
            drop(player);
        } else if (atShrine(player.getLocation(), destination(urn))) {
            Artifacts.Reward reward = urn.kind == Kind.ARTIFACT ? artifacts.claimRandom() : null;
            if (urn.kind == Kind.ARTIFACT && reward == null) {
                player.sendMessage("All artifacts are out of stock. The urn has been dropped.");
                drop(player);
                return;
            }
            carried.remove(id);
            finish(urn);
            clean(player);
            save();
            if (reward != null) {
                UrnRewards.give(player, reward.item());
                if (reward.souls() > 0) {
                    int credited = souls.deliverUrn(player, reward.souls());
                    player.sendMessage(text("You received " + credited + " bonus souls.", DARK_AQUA));
                }
                Bukkit.broadcast(text(player.getName() + " returned the ").append(urn.kind.title).append(text("!")));
                return;
            }
            int credited = souls.deliverUrn(player, urn.value);
            if (urn.kind == Kind.GEAR) {
                Bukkit.broadcast(text(player.getName() + " received ").append(text("gear", DARK_GREEN))
                        .append(text(" and " + credited + " souls from the ")).append(urn.kind.title).append(text("!")));
                UrnRewards.gear(player, urn.kind.title);
                return;
            }
            Bukkit.broadcast(text(player.getName() + " successfully delivered the ").append(urn.kind.title).append(text("!"))
                    .appendNewline().append(text(player.getName() + " received " + credited + " from the "))
                    .append(urn.kind.title).append(text("!")));
        }
    }

    @EventHandler
    public void use(PlayerInteractEvent event) {
        if (marker(event.getItem()) != null) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void swap(PlayerSwapHandItemsEvent event) {
        if (!carried.containsKey(event.getPlayer().getUniqueId())) return;
        event.setCancelled(true);
        drop(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (marker(event.getCurrentItem()) == null && marker(event.getCursor()) == null
                && !(event.getClick() == ClickType.SWAP_OFFHAND && carried.containsKey(player.getUniqueId()))) return;
        event.setCancelled(true);
        // Let the cancelled inventory transaction finish before clearing the slot.
        Urn urn = carried.get(player.getUniqueId());
        if (urn != null) urn.dropRequested = true;
    }

    @EventHandler(ignoreCancelled = true)
    public void toss(PlayerDropItemEvent event) {
        if (marker(event.getItemDrop().getItemStack()) == null) return;
        event.getItemDrop().remove();
        drop(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        event.getDrops().removeIf(item -> marker(item) != null);
        event.getItemsToKeep().removeIf(item -> marker(item) != null);
        drop(event.getEntity());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void quit(PlayerQuitEvent event) {
        // Remove the marker before CombatTags snapshots the inventory for a logout body.
        drop(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void join(PlayerJoinEvent event) {
        clean(event.getPlayer());
    }

    @EventHandler
    public void unload(ChunkUnloadEvent event) {
        for (Urn urn : ground) {
            if (urn.pot != null && urn.pot.getChunk().equals(event.getChunk())) urn.hide();
        }
    }

    void close() {
        for (Player player : Bukkit.getOnlinePlayers()) drop(player);
        ground.forEach(Urn::hide);
    }
}
