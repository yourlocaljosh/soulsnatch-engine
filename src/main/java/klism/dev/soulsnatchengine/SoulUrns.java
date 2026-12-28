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
    private Kind nextRegular = Kind.SOUL;
    private final UrnScaling scaling = new UrnScaling();
    private long nextSpawn;
    private Urn scheduled;
    private int ticks;

    private static final class Urn {
        final UUID id = UUID.randomUUID();
        final Kind kind;
        final int value;
        final int gearPlayers;
        Location destination;
        final String artifact;
        long expiresAt = System.currentTimeMillis() + HOUR;
        boolean warningPending = true;
        int pickupTick;
        Location base;
        boolean dropRequested;
        ItemDisplay pot;
        TextDisplay label;
        Interaction hitbox;

        Urn(Location base, Kind kind, int value, int gearPlayers, Location destination, String artifact) {
            this.artifact = artifact;
            this.destination = destination;
            this.kind = kind;
            this.base = base;
            this.value = kind == Kind.SOUL ? value : 0;
            this.gearPlayers = gearPlayers;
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
                        case GEAR -> text("GEAR", DARK_GREEN);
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
        Location legacyShrine = data.getLocation("shrine");
        for (int i = 0; i < sites.length; i++) sites[i] = data.getLocation("sites." + i);
        if (data.contains("nextKind")) {
            nextKind = Kind.valueOf(data.getString("nextKind"));
            nextRegular = Kind.valueOf(data.getString("nextRegular", nextKind == Kind.GEAR ? "GEAR" : "SOUL"));
            nextSpawn = data.getLong("nextSpawn", System.currentTimeMillis() + 300_000L);
        }
        boolean migrated = false;
        var entries = data.getConfigurationSection("urns");
        if (entries != null) {
            for (String index : entries.getKeys(false)) {
                Location base = entries.getLocation(index + ".base");
                int value = entries.getInt(index + ".value");
                Kind kind = Kind.valueOf(entries.getString(index + ".kind", "SOUL"));
                if (base != null && (kind != Kind.SOUL || value > 0)) {
                    Location end = entries.getLocation(index + ".destination");
                    String artifact = entries.getString(index + ".artifact");
                    int players = entries.getInt(index + ".gearPlayers", 1);
                    if (kind == Kind.GEAR && !entries.contains(index + ".gearPlayers")) {
                        players = averagePlayers();
                        migrated = true;
                    }
                    Urn urn = new Urn(base, kind, value, players, end == null ? legacyShrine : end, artifact);
                    if (artifact != null) artifacts.reserve(Map.of(artifact, 1));
                    if (entries.getBoolean(index + ".scheduled", end != null || entries.contains(index + ".expiresAt"))) {
                        // Older versions could save several scheduled urns. Keep the last saved one.
                        if (scheduled != null) ground.remove(scheduled);
                        scheduled = urn;
                    }
                    if (!entries.contains(index + ".expiresAt")) migrated = true;
                    urn.expiresAt = entries.getLong(index + ".expiresAt", urn.expiresAt);
                    boolean pending = urn.expiresAt - System.currentTimeMillis() > HOUR / 2;
                    if (urn == scheduled) pending = data.getBoolean("warningPending", pending);
                    urn.warningPending = entries.getBoolean(index + ".warningPending", pending);
                    ground.add(urn);
                }
            }
        }
        if (nextKind != null && !data.contains("nextRegular")) {
            if (scheduled != null && scheduled.kind != Kind.ARTIFACT) {
                nextRegular = scheduled.kind == Kind.SOUL ? Kind.GEAR : Kind.SOUL;
                if (nextKind != Kind.ARTIFACT) nextKind = nextRegular;
            }
            migrated = true;
        }
        Bukkit.getOnlinePlayers().forEach(this::clean);
        if (repairDestinations() || migrated) save();
    }

    // Legacy manual urns could be saved before an admin ever set /urn end.
    private boolean repairDestinations() {
        if (!configured()) return false;
        boolean changed = false;
        for (Urn urn : ground) {
            if (urn.destination != null) continue;
            int nearest = -1;
            double best = Double.POSITIVE_INFINITY;
            for (int i = 0; i < sites.length; i++) {
                Location site = sites[i];
                if (site == null || !site.getWorld().equals(urn.base.getWorld())) continue;
                double distance = site.distanceSquared(urn.base);
                if (distance < best) {
                    nearest = i;
                    best = distance;
                }
            }
            urn.destination = nearest < 0 ? Arrays.stream(sites).filter(Objects::nonNull).findFirst().orElseThrow()
                    : destinationFor(nearest);
            changed = true;
        }
        return changed;
    }

    // A carried urn keeps its last ground location as a fallback on unexpected shutdown.
    private void save() {
        YamlConfiguration data = new YamlConfiguration();
        for (int i = 0; i < sites.length; i++) data.set("sites." + i, sites[i]);
        if (nextKind != null) {
            data.set("nextKind", nextKind.name());
            data.set("nextRegular", nextRegular.name());
            data.set("nextSpawn", nextSpawn);
        }
        List<Urn> all = new ArrayList<>(ground);
        all.addAll(carried.values());
        for (int i = 0; i < all.size(); i++) {
            Urn urn = all.get(i);
            data.set("urns." + i + ".base", urn.base);
            data.set("urns." + i + ".scheduled", urn == scheduled);
            data.set("urns." + i + ".artifact", urn.artifact);
            data.set("urns." + i + ".warningPending", urn.warningPending);
            data.set("urns." + i + ".expiresAt", urn.expiresAt);
            data.set("urns." + i + ".destination", urn.destination);
            data.set("urns." + i + ".kind", urn.kind.name());
            data.set("urns." + i + ".value", urn.value);
            if (urn.kind == Kind.GEAR) data.set("urns." + i + ".gearPlayers", urn.gearPlayers);
        }
        try {
            data.save(file);
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Cannot save soul urns", error);
        }
    }

    private boolean configured() {
        return Arrays.stream(sites).filter(Objects::nonNull).count() >= 2;
    }

    private Kind rollKind() {
        return ThreadLocalRandom.current().nextInt(10) == 0 ? Kind.ARTIFACT : nextRegular;
    }

    private int averagePlayers() {
        return scaling.average(System.currentTimeMillis(), Bukkit.getOnlinePlayers().size());
    }

    private Location destinationFor(int site) {
        if (sites[site ^ 1] != null) return sites[site ^ 1];
        List<Location> others = new ArrayList<>();
        for (int i = 0; i < sites.length; i++) {
            if (i != site && sites[i] != null) others.add(sites[i]);
        }
        return others.get(ThreadLocalRandom.current().nextInt(others.size()));
    }

    private void spawnScheduled() {
        if (scheduled != null || !configured()) return;
        var available = java.util.stream.IntStream.range(0, sites.length).filter(i -> sites[i] != null).toArray();
        int site = available[ThreadLocalRandom.current().nextInt(available.length)];
        int players = averagePlayers();
        scheduled = new Urn(sites[site], nextKind, UrnScaling.tier(players).souls(), players, destinationFor(site), null);
        ground.add(scheduled);
        if (nextKind != Kind.ARTIFACT) nextRegular = nextKind == Kind.SOUL ? Kind.GEAR : Kind.SOUL;
        nextKind = rollKind();
        nextSpawn = 0;
        save();
        announceSpawn(scheduled);
    }

    private void announceSpawn(Urn urn) {
        urn.animate(ticks);
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.playSound(player.getLocation(), Sound.EVENT_RAID_HORN, 1f, 1f);
        }
        Announcements.broadcast(text("The ", WHITE).append(urn.kind.title)
                .append(text(" has spawned at ")).append(text(coordinates(urn.base), GOLD))
                .append(text("! It must be delivered to ")).append(text(coordinates(urn.destination), GOLD)).append(text("!")));
    }

    private void finish(Urn urn) {
        if (urn != scheduled) return;
        scheduled = null;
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

    private Component status(Urn urn, Location at) {
        var message = text().color(WHITE).append(urn.kind.title).append(text(" is at "))
                .append(text(coordinates(at), GOLD));
        message.append(text(" and despawns in ")).append(duration(urn.expiresAt, false));
        return message.append(text("!")).build();
    }

    private void showStatus(CommandSender sender) {
        ground.forEach(urn -> sender.sendMessage(status(urn, urn.base)));
        carried.forEach((id, urn) -> {
            Player carrier = Bukkit.getPlayer(id);
            sender.sendMessage(status(urn, carrier == null ? urn.base : carrier.getLocation()));
        });
        if (scheduled != null || (nextKind == null && (!ground.isEmpty() || !carried.isEmpty()))) return;
        if (nextKind != null && !configured()) {
            sender.sendMessage("The urn cycle needs two configured sites.");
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
            if (!configured()) sender.sendMessage("Set at least two sites with /urn setup <0-3> first.");
            else if (nextKind != null) sender.sendMessage("The urn cycle is already running.");
            else {
                nextRegular = Kind.SOUL;
                nextKind = rollKind();
                spawnScheduled();
            }
            return true;
        }
        if (args.length == 1 && (args[0].equalsIgnoreCase("kill") || args[0].equalsIgnoreCase("reset"))) {
            boolean reset = args[0].equalsIgnoreCase("reset");
            ground.removeIf(urn -> {
                if (!reset && urn == scheduled) return false;
                discard(urn);
                return true;
            });
            carried.entrySet().removeIf(entry -> {
                if (!reset && entry.getValue() == scheduled) return false;
                discard(entry.getValue());
                Player carrier = Bukkit.getPlayer(entry.getKey());
                if (carrier != null) clean(carrier);
                return true;
            });
            if (reset) {
                Arrays.fill(sites, null);
                nextKind = null;
                scheduled = null;
                Bukkit.getOnlinePlayers().forEach(this::clean);
            }
            save();
            sender.sendMessage(reset ? "All urns and spawn sites have been cleared." : "All custom urns have been removed.");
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
            repairDestinations();
            sender.sendMessage("Urn site " + site + " set at " + coordinates(sites[site]) + ".");
            save();
            return true;
        }
        if ((args.length != 3 && args.length != 4) || !args[0].equalsIgnoreCase("spawn") || !args[1].matches("[0-3]")) return false;
        int site = Integer.parseInt(args[1]);
        if (sites[site] == null || !configured()) {
            sender.sendMessage("Set site " + site + " and a second site with /urn setup <0-3> first.");
            return true;
        }
        Kind kind;
        try {
            kind = Kind.valueOf(args[2].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
        int players = averagePlayers();
        int value = UrnScaling.tier(players).souls();
        String artifact = null;
        if (kind == Kind.ARTIFACT) {
            if (args.length != 4) return false;
            artifact = args[3].toLowerCase(Locale.ROOT);
            if (!Artifacts.IDS.contains(artifact)) {
                sender.sendMessage("Unknown artifact.");
                return true;
            }
            var reservation = Map.of(artifact, 1);
            if (!artifacts.canReserve(reservation)) {
                sender.sendMessage("Not enough stock");
                return true;
            }
            artifacts.reserve(reservation);
        } else if (args.length == 4) {
            if (kind != Kind.SOUL) return false;
            try {
                value = Integer.parseInt(args[3]);
                if (value <= 0) throw new NumberFormatException();
            } catch (NumberFormatException invalid) {
                sender.sendMessage(text("Use a positive whole soul value.", RED));
                return true;
            }
        }
        Urn urn = new Urn(sites[site], kind, value, players, destinationFor(site), artifact);
        ground.add(urn);
        save();
        announceSpawn(urn);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("soulsnatch.urn")) return List.of();
        List<String> choices = args.length == 1 ? List.of("spawn", "kill", "reset", "setup", "cycle")
                : args.length == 2 && args[0].equalsIgnoreCase("cycle") ? List.of("begin")
                : args.length == 2 && args[0].equalsIgnoreCase("setup") ? List.of("0", "1", "2", "3")
                : args.length == 2 && args[0].equalsIgnoreCase("spawn") ? java.util.stream.IntStream.range(0, sites.length)
                        .filter(i -> sites[i] != null).mapToObj(Integer::toString).toList()
                : args.length == 3 && args[0].equalsIgnoreCase("spawn") ? List.of("soul", "gear", "artifact")
                : args.length == 4 && args[0].equalsIgnoreCase("spawn") && args[2].equalsIgnoreCase("artifact")
                        ? Artifacts.IDS : List.of();
        return choices.stream().filter(s -> s.startsWith(args[args.length - 1].toLowerCase(Locale.ROOT))).toList();
    }

    private static String coordinates(Location shrine) {
        return shrine.getBlockX() + " " + shrine.getBlockY() + " " + shrine.getBlockZ();
    }

    private ItemStack lantern(Urn urn) {
        ItemStack item = ItemStack.of(Material.SOUL_LANTERN);
        item.editMeta(meta -> {
            meta.displayName(urn.kind.title);
            Location shrine = urn.destination;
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
            if (urn.destination == null) {
                player.sendMessage(text("Two urn sites must be configured before pickup.", RED));
                return;
            }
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
            Announcements.broadcast(text(player.getName() + " picked up the ").append(urn.kind.title).append(text("!")));
            Component message = text("Deliver the urn to ", WHITE).append(text(coordinates(urn.destination), GOLD));
            message = message.append(text(" in ")).append(duration(urn.expiresAt, true));
            player.sendMessage(message.append(text("!")));
            return;
        }
    }

    private boolean expired(Urn urn) {
        return System.currentTimeMillis() >= urn.expiresAt;
    }

    private void drop(Player player) {
        Urn urn = carried.remove(player.getUniqueId());
        if (urn == null) return;
        clean(player);
        if (expired(urn)) {
            discard(urn);
            player.sendMessage("Urn expired");
            save();
            return;
        }
        urn.dropRequested = false;
        urn.pickupTick = ticks + PICKUP_COOLDOWN;
        urn.base = player.getLocation();
        ground.add(urn);
        save();
        Announcements.broadcast(text("The ", WHITE).append(urn.kind.title)
                .append(text(" at ")).append(text(coordinates(urn.base), GOLD)).append(text(" was dropped!")));
    }

    Component expiryTimer(Player player) {
        Urn urn = carried.get(player.getUniqueId());
        if (urn == null || !matches(player, urn)) return null;
        return text("URN expires in " + CombatTags.clock(secondsLeft(urn.expiresAt)), urn.kind.title.color());
    }

    Component deliveryDistance(Player player) {
        Urn urn = carried.get(player.getUniqueId());
        if (urn == null || !matches(player, urn)) return null;
        Location shrine = urn.destination;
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

    private void discard(Urn urn) {
        urn.hide();
        if (urn.artifact != null) artifacts.releaseUrn(urn.artifact);
        finish(urn);
    }

    private boolean warnIfDue(Urn urn, long now) {
        if (!urn.warningPending || urn.expiresAt <= now || urn.expiresAt - now > HOUR / 2) return false;
        urn.warningPending = false;
        Announcements.broadcast(text("The ").append(urn.kind.title).append(text(" will expire in 30m!")));
        return true;
    }

    void tick() {
        ticks++;
        long now = System.currentTimeMillis();
        scaling.observe(now, Bukkit.getOnlinePlayers().size());
        boolean changed = false;
        for (Iterator<Urn> it = ground.iterator(); it.hasNext();) {
            Urn urn = it.next();
            if (now >= urn.expiresAt) {
                it.remove();
                discard(urn);
                changed = true;
            } else {
                changed |= warnIfDue(urn, now);
                if (ticks % 2 == 0) urn.animate(ticks);
            }
        }
        for (Urn urn : carried.values()) changed |= warnIfDue(urn, now);
        if (changed) save();
        if (!carried.isEmpty()) Bukkit.getOnlinePlayers().forEach(this::checkCarrier);
        if (nextKind != null && scheduled == null && now >= nextSpawn) spawnScheduled();
    }

    private void checkCarrier(Player player) {
        UUID id = player.getUniqueId();
        Urn urn = carried.get(id);
        if (urn == null) return;
        if (expired(urn) || urn.dropRequested || !matches(player, urn) || player.isDead()) {
            drop(player);
        } else if (atShrine(player.getLocation(), urn.destination)) {
            Artifacts.Reward reward = urn.kind == Kind.ARTIFACT ? artifacts.claimUrn(urn.artifact) : null;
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
                Announcements.broadcast(text(player.getName() + " returned the ").append(urn.kind.title).append(text("!")));
                return;
            }
            if (urn.kind == Kind.GEAR) {
                Announcements.broadcast(text(player.getName() + " successfully delivered the ").append(urn.kind.title).append(text("!")));
                UrnRewards.gear(player, urn.kind.title, UrnScaling.tier(urn.gearPlayers));
                return;
            }
            int credited = souls.deliverUrn(player, urn.value);
            Announcements.broadcast(text(player.getName() + " successfully delivered the ").append(urn.kind.title).append(text("!"))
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
