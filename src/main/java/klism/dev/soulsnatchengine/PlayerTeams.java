package klism.dev.soulsnatchengine;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class PlayerTeams implements TabExecutor {
    private static final String SIZE = "soulsnatch.team.size";
    private static final long COOLDOWN = 60_000L;
    private final File file;
    private final YamlConfiguration data;
    private final SoulStore store;
    private final Map<UUID, Group> membership = new HashMap<>();
    private Runnable changed;

    void onChange(Runnable changed) {
        this.changed = changed;
    }

    boolean grouped(UUID id) {
        return membership.containsKey(id);
    }

    private record Group(String key, String founder, Set<UUID> members) {}

    PlayerTeams(File folder, SoulStore store) {
        this.store = store;
        file = new File(folder, "teams.yml");
        data = YamlConfiguration.loadConfiguration(file);
        var groups = data.getConfigurationSection("groups");
        if (groups == null) return;
        for (String key : groups.getKeys(false)) {
            Group group = new Group(key, groups.getString(key + ".founder"), new LinkedHashSet<>());
            for (String value : groups.getStringList(key + ".members")) {
                UUID id = UUID.fromString(value);
                group.members.add(id);
                membership.put(id, group);
            }
        }
    }

    boolean allied(UUID first, UUID second) {
        Group group = membership.get(first);
        return group != null && group == membership.get(second);
    }

    String scoreboardKey(Player player) {
        Group group = membership.get(player.getUniqueId());
        return group == null ? player.getName() : "#" + group.key;
    }

    private void save(Group group) {
        if (group != null) {
            String path = "groups." + group.key;
            if (group.members.isEmpty()) data.set(path, null);
            else {
                data.set(path + ".founder", group.founder);
                data.set(path + ".members", group.members.stream().map(UUID::toString).toList());
            }
        }
        try {
            data.save(file);
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private UUID lookup(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        return store.players.values().stream().filter(a -> a.name.equalsIgnoreCase(name))
                .map(a -> a.id).findFirst().orElse(null);
    }

    private String name(UUID id) {
        Player online = Bukkit.getPlayer(id);
        if (online != null) return online.getName();
        var account = store.players.get(id);
        return account == null ? "Unknown" : account.name;
    }

    private void view(CommandSender sender, String target) {
        Group group = membership.get(lookup(target));
        if (group == null) {
            sender.sendMessage(text("Player is not in a team", DARK_RED));
            return;
        }
        var message = text(group.founder + "'s Team\n", YELLOW);
        boolean first = true;
        for (UUID member : group.members) {
            if (!first) message = message.append(text(", ", GRAY));
            message = message.append(text(name(member), Bukkit.getPlayer(member) == null ? RED : GREEN));
            first = false;
        }
        sender.sendMessage(message);
    }

    private boolean cooling(Player player, String key, long now) {
        long left = data.getLong(key + "." + player.getUniqueId()) - now;
        if (left <= 0) return false;
        player.sendMessage(text("Wait " + Math.ceilDiv(left, 1000L) + "s before "
                + (key.equals("inviteAfter") ? "inviting again." : "joining or creating a team."), DARK_RED));
        return true;
    }

    private void invite(Player player, String target) {
        UUID id = player.getUniqueId();
        Group group = membership.get(id);
        long now = System.currentTimeMillis();
        if (cooling(player, "inviteAfter", now) || group == null && cooling(player, "joinAfter", now)) return;
        Player other = Bukkit.getPlayerExact(target);
        if (other == null || !player.canSee(other)) {
            player.sendMessage(text("Player is offline.", DARK_RED));
            return;
        }
        UUID recipient = other.getUniqueId();
        if (id.equals(recipient) || allied(id, recipient)) {
            player.sendMessage(text("You cannot invite yourself or a teammate.", DARK_RED));
            return;
        }
        String path = "invites." + id + "." + recipient;
        if (data.contains(path)) {
            player.sendMessage(text("That invitation is already pending.", DARK_RED));
            return;
        }
        boolean created = group == null;
        if (created) {
            long next = data.getLong("sequence") + 1;
            data.set("sequence", next);
            group = new Group(Long.toString(next, 36), player.getName(), new LinkedHashSet<>());
            group.members.add(id);
            membership.put(id, group);
        }
        data.set(path, true);
        data.set("inviteAfter." + id, now + COOLDOWN);
        save(group);
        if (created) changed.run();
        other.sendMessage(text(player.getName() + " invited you to join their team. Use /team join "
                + player.getName() + " to join", YELLOW));
        player.sendMessage(text("Invited " + other.getName() + " to your team.", YELLOW));
    }

    private void join(Player player, String inviter) {
        UUID id = player.getUniqueId();
        if (membership.containsKey(id)) {
            player.sendMessage(text("Leave your current team first.", DARK_RED));
            return;
        }
        if (cooling(player, "joinAfter", System.currentTimeMillis())) return;
        UUID from = lookup(inviter);
        Group group = membership.get(from);
        if (group == null || !data.getBoolean("invites." + from + "." + id)) {
            player.sendMessage(text("You have no invitation from that player.", DARK_RED));
            return;
        }
        if (group.members.size() >= data.getInt("maximum", 3)) {
            player.sendMessage(text("That team is full.", DARK_RED));
            return;
        }
        for (UUID member : group.members) data.set("invites." + member + "." + id, null);
        group.members.add(id);
        membership.put(id, group);
        save(group);
        changed.run();
        Announcements.broadcast(text(player.getName() + " joined " + group.founder + "'s team", YELLOW));
    }

    private void leave(Player player) {
        UUID id = player.getUniqueId();
        Group group = membership.remove(id);
        if (group == null) {
            player.sendMessage(text("Player is not in a team", DARK_RED));
            return;
        }
        group.members.remove(id);
        data.set("invites." + id, null);
        data.set("joinAfter." + id, System.currentTimeMillis() + COOLDOWN);
        save(group);
        changed.run();
        Announcements.broadcast(text(player.getName() + " left " + group.founder + "'s team", RED));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("size")) {
            if (!sender.hasPermission(SIZE)) {
                sender.sendMessage(text("You cannot change team size.", DARK_RED));
                return true;
            }
            try {
                int maximum = Integer.parseInt(args[1]);
                if (maximum < 1) throw new NumberFormatException();
                data.set("maximum", maximum);
                save(null);
                sender.sendMessage(text("Maximum team size set to " + maximum + ".", GREEN));
            } catch (NumberFormatException invalid) {
                sender.sendMessage(text("Use a positive whole number.", DARK_RED));
            }
        } else if (args.length == 2 && args[0].equalsIgnoreCase("view")) {
            view(sender, args[1]);
        } else if (sender instanceof Player player) {
            if (args.length == 1 && args[0].equalsIgnoreCase("leave")) leave(player);
            else if (args.length == 2 && args[0].equalsIgnoreCase("invite")) invite(player, args[1]);
            else if (args.length == 2 && args[0].equalsIgnoreCase("join")) join(player, args[1]);
            else return false;
        } else return false;
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        List<String> choices = new ArrayList<>();
        if (args.length == 1) {
            choices.addAll(List.of("invite", "join", "view", "leave"));
            if (sender.hasPermission(SIZE)) choices.add("size");
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "invite" -> { return null; }
                case "view" -> store.players.values().forEach(a -> choices.add(a.name));
                case "join" -> {
                    if (sender instanceof Player p) for (UUID id : membership.keySet()) {
                        if (data.getBoolean("invites." + id + "." + p.getUniqueId())) choices.add(name(id));
                    }
                }
            }
        } else return List.of();
        String prefix = args[args.length - 1];
        return choices.stream().filter(s -> s.regionMatches(true, 0, prefix, 0, prefix.length())).sorted().toList();
    }
}
