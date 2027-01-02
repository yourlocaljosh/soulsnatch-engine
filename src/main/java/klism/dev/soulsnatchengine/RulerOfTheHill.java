package klism.dev.soulsnatchengine;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

import static klism.dev.soulsnatchengine.HillCapture.TITLE;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.DARK_RED;
import static net.kyori.adventure.text.format.NamedTextColor.GRAY;

final class RulerOfTheHill implements TabExecutor, Listener {
    private static final String ADMIN = "soulsnatch.koth";
    private static final Component IDLE = text("No ongoing ", GRAY).append(HillCapture.NAME).append(text(" event!", GRAY));
    private static final Component UNCLAIMED = Component.empty().append(TITLE).append(text(" is currently unclaimed!", GRAY));
    private final Souls souls;
    private final CombatTags tags;
    private final File file;
    private final Location[] points = new Location[5];
    private final LinkedHashSet<UUID> entrants = new LinkedHashSet<>();
    private HillArea area;
    private boolean running;
    private HillCapture capture;
    private int displayed = -1;
    private int tagTicks;
    private final HillOutline outline = new HillOutline();
    private final HillProtection protection;

    RulerOfTheHill(SoulsnatchEngine plugin, Souls souls, CombatTags tags, HillProtection protection) {
        this.protection = protection;
        this.souls = souls;
        this.tags = tags;
        file = new File(plugin.getDataFolder(), "koth.yml");
        var config = YamlConfiguration.loadConfiguration(file);
        for (int i = 0; i < points.length; i++) points[i] = config.getLocation("points." + i);
        refreshArea();
        running = area != null && config.getBoolean("running");
        if (running) outline.show(area);
        Bukkit.getPluginManager().registerEvents(outline, plugin);
    }

    private boolean save(boolean active) {
        var config = new YamlConfiguration();
        for (int i = 0; i < points.length; i++) config.set("points." + i, points[i]);
        config.set("running", active);
        try {
            config.save(file);
            return true;
        } catch (IOException e) {
            Bukkit.getLogger().severe("Could not save hill state: " + e);
            return false;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(!running ? IDLE : capture == null ? UNCLAIMED : capture.info(System.nanoTime()));
            return true;
        }
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage("You do not have permission to manage this event.");
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("setup") && args[1].matches("[0-4]")) {
            if (running) sender.sendMessage("Stop the event before changing the hill.");
            else if (sender instanceof Player player) setup(player, Integer.parseInt(args[1]));
            else sender.sendMessage("Select a block in game.");
            return true;
        }
        if (args.length != 1) return false;
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "start" -> {
                if (running) sender.sendMessage("The event is already running.");
                else if (area == null) sender.sendMessage("Set center 0 and four distinct rectangular corners 1-4 in the same world with the center inside.");
                else if (!save(true)) sender.sendMessage("Could not save the event. Check the server log.");
                else {
                    running = true;
                    outline.show(area);
                    Announcements.broadcast(text("The ").append(TITLE).append(text(" event has begun!")));
                }
            }
            case "stop" -> {
                if (!running) sender.sendMessage(IDLE);
                else if (!save(false)) sender.sendMessage("Could not save the stop. Check the server log.");
                else {
                    close();
                    sender.sendMessage(Component.empty().append(TITLE).append(text(" stopped.")));
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private void refreshArea() {
        area = HillArea.from(points);
        protection.area = area;
    }

    private void setup(Player player, int index) {
        int reach = (int) Math.ceil(player.getAttribute(Attribute.BLOCK_INTERACTION_RANGE).getValue());
        var target = player.getTargetBlockExact(reach);
        if (target == null) {
            player.sendMessage("Look at a block within reach.");
            return;
        }
        Location old = points[index];
        points[index] = target.getLocation();
        if (!save(false)) {
            points[index] = old;
            player.sendMessage("Could not save the hill. Check the server log.");
            return;
        }
        refreshArea();
        player.sendMessage("Hill point " + index + " set at " + target.getX() + ", " + target.getY() + ", " + target.getZ()
                + (area == null ? ". Hill not ready. Set corners 1-4 around center 0 in the same world." : ". Hill ready."));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(ADMIN)) return List.of();
        List<String> options;
        if (args.length == 1) options = List.of("setup", "start", "stop");
        else if (args.length == 2 && args[0].equalsIgnoreCase("setup")) options = List.of("0", "1", "2", "3", "4");
        else return List.of();
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.startsWith(prefix)).toList();
    }

    private void leave(UUID id) {
        entrants.remove(id);
        if (capture != null && capture.owner().equals(id)) {
            capture = null;
            displayed = -1;
        }
    }

    private boolean eligible(Player player, Location at) {
        UUID id = player.getUniqueId();
        return area.contains(at) && player.getGameMode() == GameMode.SURVIVAL && !player.isDead()
                && souls.graceTicks(id) == 0 && souls.invincibleTicks(id) == 0;
    }

    private void moved(PlayerMoveEvent event) {
        if (!running || !event.hasChangedBlock() || !area.contains(event.getFrom()) || area.contains(event.getTo())) return;
        Player player = event.getPlayer();
        leave(player.getUniqueId());
        player.sendMessage(text("You have exited the RULER OF THE HILL cap.",
                DARK_RED));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void move(PlayerMoveEvent event) {
        moved(event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent event) {
        moved(event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        leave(player.getUniqueId());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        leave(event.getPlayer().getUniqueId());
    }

    void close() {
        outline.clear();
        running = false;
        capture = null;
        displayed = -1;
        entrants.clear();
        for (Player player : Bukkit.getOnlinePlayers()) souls.showHill(player, false);
    }

    void tick() {
        if (!running) return;
        var newcomers = new java.util.ArrayList<UUID>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Location at = player.getLocation();
            UUID id = player.getUniqueId();
            souls.showHill(player, area.within(at, 128));
            if (!eligible(player, at)) leave(id);
            else if (!entrants.contains(id)) newcomers.add(id);
        }
        // All arrivals observed on the same tick have equal seniority.
        java.util.Collections.shuffle(newcomers);
        entrants.addAll(newcomers);
        if (entrants.isEmpty()) {
            if (displayed != 0) souls.hillStatus(text("Unclaimed"));
            displayed = 0;
            return;
        }
        Player owner = Bukkit.getPlayer(entrants.getFirst());
        if (owner == null) {
            leave(entrants.getFirst());
            return;
        }
        long now = System.nanoTime();
        if (capture == null) {
            capture = new HillCapture(owner.getUniqueId(), owner.getName(), now);
            tagTicks = 0;
        }
        if (--tagTicks <= 0) {
            tags.tag(owner);
            tagTicks = 20;
        }
        int left = capture.remaining(now);
        if (left == displayed) return;
        if (capture.advance(left, Announcements::broadcast)) {
            save(false);
            close();
            return;
        }
        souls.hillStatus(capture.status(left));
        displayed = left;
    }
}
