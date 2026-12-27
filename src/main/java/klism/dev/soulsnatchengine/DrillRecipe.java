package klism.dev.soulsnatchengine;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.persistence.PersistentDataType;

final class DrillRecipe implements Listener, CommandExecutor {
    private final SoulsnatchEngine plugin;
    private final NamespacedKey key;
    private final File file;
    private final List<ItemStack> ingredients = new ArrayList<>(9);

    DrillRecipe(SoulsnatchEngine plugin) {
        this.plugin = plugin;
        key = new NamespacedKey(plugin, "drill");
        file = new File(plugin.getDataFolder(), "drill-recipe.yml");
        load();
        register();
    }

    private void load() {
        YamlConfiguration data = YamlConfiguration.loadConfiguration(file);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack item = data.getItemStack("slots." + slot);
            ingredients.add(item == null || item.getType().isAir() ? null : item.asOne());
        }
    }

    private void register() {
        Bukkit.removeRecipe(key);
        if (ingredients.size() != 9 || ingredients.stream().allMatch(item -> item == null)) return;
        String[] shape = new String[3];
        var recipe = new ShapedRecipe(key, Drill.create());
        char[] symbols = "abcdefghi".toCharArray();
        for (int slot = 0; slot < 9; slot++) {
            if (ingredients.get(slot) == null) {
                shape[slot / 3] = (shape[slot / 3] == null ? "" : shape[slot / 3]) + " ";
            } else {
                shape[slot / 3] = (shape[slot / 3] == null ? "" : shape[slot / 3]) + symbols[slot];
            }
        }
        recipe.shape(shape);
        for (int slot = 0; slot < 9; slot++) {
            ItemStack item = ingredients.get(slot);
            if (item == null) continue;
            recipe.setIngredient(symbols[slot], RecipeChoice.exactChoice(item));
        }
        Bukkit.addRecipe(recipe);
    }

    private static final class Editor implements InventoryHolder {
        private final Inventory inventory = Bukkit.createInventory(this, InventoryType.DISPENSER,
                net.kyori.adventure.text.Component.text("Drill Recipe"));

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Run /drillrecipe in game.");
            return true;
        }
        if (!player.hasPermission("soulsnatch.drillrecipe")) return true;
        var inventory = new Editor().getInventory();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack item = ingredients.get(slot);
            if (item != null) inventory.setItem(slot, item.clone());
        }
        player.openInventory(inventory);
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void close(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)
                || !(event.getInventory().getHolder() instanceof Editor)
                || !player.hasPermission("soulsnatch.drillrecipe")) return;
        var top = event.getView().getTopInventory();
        if (top.getSize() != 9) return;
        var data = new YamlConfiguration();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack item = top.getItem(slot);
            if (item == null || item.getType().isAir()) {
                continue;
            }
            ItemStack one = item.asOne();
            if (one.getItemMeta().getPersistentDataContainer().has(
                    new NamespacedKey(plugin, "soul_urn"), PersistentDataType.STRING)) {
                player.sendMessage("Urn items cannot be recipe ingredients.");
                return;
            }
            data.set("slots." + slot, one);
        }
        try {
            data.save(file);
            ingredients.clear();
            load();
            register();
            player.sendMessage(data.contains("slots") ? "Drill recipe saved." : "Drill recipe disabled.");
        } catch (IOException error) {
            plugin.getLogger().severe("Could not save Drill recipe: " + error);
            player.sendMessage("Could not save Drill recipe.");
        }
    }
}
