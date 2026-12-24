package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class Artifacts implements TabExecutor, Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "artifact");
    private static final Component LABEL = Component.text("ARTIFACT", NamedTextColor.DARK_RED)
            .decoration(TextDecoration.ITALIC, false);
    private static final Map<String, Supplier<ItemStack>> ITEMS = Map.of(
            "certificate_of_blessing", Blessings::certificate,
            "attaxolotl_shield", AttaxolotlShield::create);
    private static final List<Supplier<ItemStack>> POOL = List.copyOf(ITEMS.values());

    Artifacts() {
        Bukkit.getOnlinePlayers().forEach(player -> upgrade(player.getInventory()));
    }

    static ItemStack mark(ItemStack item) {
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
            var lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<Component>();
            lore.add(LABEL);
            meta.lore(lore);
        });
        return item;
    }

    static ItemStack random() {
        return POOL.get(ThreadLocalRandom.current().nextInt(POOL.size())).get();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) return false;
        var factory = ITEMS.get(args[0].toLowerCase(Locale.ROOT));
        if (factory == null) return false;
        if (sender instanceof Player player) UrnRewards.give(player, factory.get());
        else sender.sendMessage("Only players can receive an artifact.");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        return args.length == 1 ? ITEMS.keySet().stream()
                .filter(id -> id.startsWith(args[0].toLowerCase(Locale.ROOT))).sorted().toList() : List.of();
    }

    // Upgrade existing certificates lazily, including ones left in storage.
    private static boolean legacy(ItemStack item) {
        if (item == null || item.getType() != Material.LIGHT_GRAY_DYE || !Blessings.certificate(item)) return false;
        var lore = item.lore();
        return lore == null || !lore.contains(LABEL);
    }

    private static void upgrade(Inventory inventory) {
        for (int slot : inventory.all(Material.LIGHT_GRAY_DYE).keySet()) {
            ItemStack item = inventory.getItem(slot);
            if (legacy(item)) inventory.setItem(slot, mark(item));
        }
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        upgrade(event.getPlayer().getInventory());
    }

    @EventHandler(ignoreCancelled = true)
    public void open(InventoryOpenEvent event) {
        upgrade(event.getInventory());
    }

    @EventHandler(ignoreCancelled = true)
    public void pickup(EntityPickupItemEvent event) {
        ItemStack item = event.getItem().getItemStack();
        if (legacy(item)) event.getItem().setItemStack(mark(item));
    }
}
