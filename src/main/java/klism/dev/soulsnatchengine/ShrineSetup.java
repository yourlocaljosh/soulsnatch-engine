package klism.dev.soulsnatchengine;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

final class ShrineSetup implements TabExecutor {
    record Recipe(List<ItemStack> ingredients, List<ItemStack> rewards) {
        boolean complete() {
            return !ingredients.isEmpty() && !rewards.isEmpty();
        }
    }

    private final Shrines shrines;
    private final Map<String, Location> sites;
    final Map<String, Recipe> recipes = new LinkedHashMap<>();
    private final File file;
    private static final long COOLDOWN = java.time.Duration.ofHours(4).toMillis();
    private long nextSpawn = -1; // Disabled until an admin starts the cycle.

    ShrineSetup(File folder, Shrines shrines) {
        this.shrines = shrines;
        sites = shrines.sites;
        file = new File(folder, "shrines.yml");
        var data = YamlConfiguration.loadConfiguration(file);
        if (data.getBoolean("cycleEnabled", data.getLong("nextSpawn", -1) >= 0)) {
            nextSpawn = System.currentTimeMillis() + COOLDOWN;
        }
        for (String id : data.getStringList("ids")) {
            Location site = data.getLocation("sites." + sites.size());
            sites.put(id, site);
        }
        for (String name : data.getStringList("names")) {
            String path = "recipes." + recipes.size();
            recipes.put(name, new Recipe(decode(data.getString(path + ".ingredients")),
                    decode(data.getString(path + ".rewards"))));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            if (shrines.running()) shrines.showStatus(sender);
            else if (nextSpawn < 0) sender.sendMessage("The shrine cycle has not started.");
            else {
                long seconds = Math.max(0, Math.ceilDiv(nextSpawn - System.currentTimeMillis(), 1000L));
                sender.sendMessage(ShrineMessages.countdown(seconds));
            }
            return true;
        }
        if (!sender.hasPermission("soulsnatch.shrine")) {
            sender.sendMessage("You do not have permission to manage shrines.");
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("cycle") && args[1].equalsIgnoreCase("begin")) {
            if (sites.isEmpty()) sender.sendMessage("Set a site with /shrine setup <id> first.");
            else if (nextSpawn >= 0) sender.sendMessage("The shrine cycle is already running.");
            else {
                enableCycle();
                sender.sendMessage("Shrine cycle started.");
                tryStart(sender);
            }
            return true;
        }
        if (args[0].equalsIgnoreCase("start") && args.length <= 3) {
            shrines.start(sender, args.length >= 2 ? args[1] : null, args.length == 3 ? args[2] : null, recipes);
            return true;
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("recipe")
                && (args[1].equalsIgnoreCase("create") || args[1].equalsIgnoreCase("reward"))) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Record a recipe from your inventory in game.");
                return true;
            }
            List<ItemStack> items = Arrays.stream(player.getInventory().getStorageContents())
                    .filter(item -> item != null && !item.isEmpty() && !ToulAbility.isBell(item))
                    .map(ItemStack::clone).toList();
            if (items.isEmpty()) {
                sender.sendMessage("No eligible items in your storage or hotbar.");
                return true;
            }
            String name = args[2];
            Recipe previous = recipes.get(name);
            Recipe old = previous == null ? new Recipe(List.of(), List.of()) : previous;
            boolean create = args[1].equalsIgnoreCase("create");
            recipes.put(name, create ? new Recipe(items, old.rewards()) : new Recipe(old.ingredients(), items));
            try {
                save();
                sender.sendMessage("Saved " + items.size() + (create ? " ingredient" : " reward") + " stacks for " + name + ".");
            } catch (IOException error) {
                if (previous == null) recipes.remove(name);
                else recipes.put(name, previous);
                sender.sendMessage("Could not save recipe. " + error.getMessage());
            }
            return true;
        }
        if (args.length != 2 || !args[0].equalsIgnoreCase("setup")) return false;
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Face a crafting table in game to set a shrine.");
            return true;
        }
        int reach = (int) Math.ceil(player.getAttribute(Attribute.BLOCK_INTERACTION_RANGE).getValue());
        var target = player.getTargetBlockExact(reach);
        if (target == null || target.getType() != Material.CRAFTING_TABLE) {
            player.sendMessage("Look at a crafting table within reach.");
            return true;
        }
        String id = args[1];
        Location at = target.getLocation();
        Location previous = sites.put(id, at);
        try {
            save();
            player.sendMessage(ShrineMessages.TITLE.append(net.kyori.adventure.text.Component.text(" " + id + " set at "))
                    .append(ShrineMessages.coordinates(at)));
        } catch (IOException error) {
            if (previous == null) sites.remove(id);
            else sites.put(id, previous);
            player.sendMessage("Could not save shrine settings. " + error.getMessage());
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || !sender.hasPermission("soulsnatch.shrine")) return List.of();
        java.util.Collection<String> choices = switch (args.length) {
            case 1 -> List.of("setup", "recipe", "start", "cycle");
            case 2 -> switch (args[0].toLowerCase(Locale.ROOT)) {
                case "recipe" -> List.of("create", "reward");
                case "cycle" -> List.of("begin");
                case "setup", "start" -> sites.keySet();
                default -> List.of();
            };
            case 3 -> args[0].equalsIgnoreCase("recipe") || args[0].equalsIgnoreCase("start")
                    ? recipes.keySet() : List.of();
            default -> List.of();
        };
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        return choices.stream().filter(s -> s.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
    }

    void tick() {
        boolean running = shrines.running();
        shrines.tick();
        if (nextSpawn < 0 || shrines.running()) return;
        if (running) nextSpawn = System.currentTimeMillis() + COOLDOWN;
        else if (System.currentTimeMillis() >= nextSpawn) tryStart(org.bukkit.Bukkit.getConsoleSender());
    }

    private void tryStart(CommandSender sender) {
        if (shrines.running()) return;
        shrines.start(sender, null, null, recipes);
        if (!shrines.running()) nextSpawn = System.currentTimeMillis() + 60_000L;
    }

    private void enableCycle() {
        nextSpawn = System.currentTimeMillis();
        try {
            save();
        } catch (IOException error) {
            org.bukkit.Bukkit.getLogger().log(java.util.logging.Level.SEVERE, "Cannot save shrine cycle", error);
        }
    }

    // Use numeric paths so dots in admin-supplied names don't create nested keys.
    void save() throws IOException {
        var data = new YamlConfiguration();
        data.set("cycleEnabled", nextSpawn >= 0);
        data.set("ids", List.copyOf(sites.keySet()));
        int index = 0;
        for (Location site : sites.values()) data.set("sites." + index++, site);
        data.set("names", List.copyOf(recipes.keySet()));
        index = 0;
        for (Recipe recipe : recipes.values()) {
            String path = "recipes." + index++;
            data.set(path + ".ingredients", encode(recipe.ingredients()));
            data.set(path + ".rewards", encode(recipe.rewards()));
        }
        data.save(file);
    }

    static String encode(List<ItemStack> items) {
        return Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(items));
    }

    static List<ItemStack> decode(String value) {
        return List.of(ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(value)));
    }
}
