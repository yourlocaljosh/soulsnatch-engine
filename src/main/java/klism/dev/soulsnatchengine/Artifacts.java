package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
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
    private static final NamespacedKey ACTIVE = new NamespacedKey("soulsnatch-engine", "active");
    private static final Component LABEL = Component.text("ARTIFACT", NamedTextColor.DARK_RED, TextDecoration.BOLD)
            .decoration(TextDecoration.ITALIC, false);
    private static final Map<String, Supplier<ItemStack>> ITEMS = Map.ofEntries(
            Map.entry("arrow_deflect_charm", ArrowDeflectCharm::create),
            Map.entry("selettolens_combo_sword", ComboSword::create),
            Map.entry("souris_shovel", Shovelry::create),
            Map.entry("junipers_axe", JuniperAxe::create),
            Map.entry("staff_of_heaven", StaffOfHeaven::create),
            Map.entry("jane", Jane::create),
            Map.entry("vincents_sword", XvbfBlade::create),
            Map.entry("renion_ring", RenionRing::create),
            Map.entry("drill", Drill::create),
            Map.entry("certificate_of_blessing", Blessings::certificate),
            Map.entry("attaxolotl_shield", AttaxolotlShield::create));
    private static final List<Supplier<ItemStack>> POOL = List.copyOf(ITEMS.values());

    private final Map<Component, ItemStack> templates = new HashMap<>();

    Artifacts() {
        for (var factory : POOL) {
            ItemStack template = factory.get();
            templates.put(template.getItemMeta().itemName(), template);
            if (Shovelry.isShovel(template)) {
                templates.put(Component.text("For Shovelry!", NamedTextColor.BLUE, TextDecoration.BOLD), template);
            } else if (XvbfBlade.isBlade(template)) {
                templates.put(Component.text("xVBF's Blade", NamedTextColor.RED, TextDecoration.BOLD), template);
            }
        }
        Bukkit.getOnlinePlayers().forEach(player -> upgrade(player.getInventory()));
    }

    static boolean isActive(ItemStack item) {
        return item.getPersistentDataContainer().has(ACTIVE, PersistentDataType.BOOLEAN);
    }

    static ItemStack markActive(ItemStack item) {
        item.editMeta(meta -> meta.getPersistentDataContainer().set(ACTIVE, PersistentDataType.BOOLEAN, true));
        return mark(item);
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
        var random = ThreadLocalRandom.current();
        ItemStack reward = POOL.get(random.nextInt(POOL.size())).get();
        if (Drill.depth(reward) >= 0) reward.setAmount(random.nextInt(3, 6));
        return reward;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length != 1) return false;
        String id = args[0].toLowerCase(Locale.ROOT);
        var factory = ITEMS.get(switch (id) {
            case "xvbfs_blade" -> "vincents_sword";
            case "for_shovelry" -> "souris_shovel";
            default -> id;
        });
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

    private boolean upgrade(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        boolean marked = item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN);
        if (!marked && !(item.getType() == Material.LIGHT_GRAY_DYE && Blessings.certificate(item))) return false;
        var meta = item.getItemMeta();
        var template = templates.get(meta.itemName());
        if (template == null || template.getType() != item.getType()) return false;

        // Replace the stock description through ARTIFACT, preserving BLESSED and other suffixes.
        var lore = meta.lore();
        var updated = new ArrayList<>(template.lore());
        if (lore != null) {
            for (int i = 0; i < lore.size(); i++) {
                if (lore.get(i) instanceof TextComponent line && line.content().equals("ARTIFACT")) {
                    updated.addAll(lore.subList(i + 1, lore.size()));
                    break;
                }
            }
        }
        Component name = template.getItemMeta().itemName();
        if (isActive(template) && !isActive(item)) {
            meta.getPersistentDataContainer().set(ACTIVE, PersistentDataType.BOOLEAN, true);
        } else if (marked && updated.equals(lore) && name.equals(meta.itemName())) return false;
        meta.itemName(name);
        meta.lore(updated);
        meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
        item.setItemMeta(meta);
        return true;
    }

    private void upgrade(Inventory inventory) {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (upgrade(item)) inventory.setItem(slot, item);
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
        if (upgrade(item)) event.getItem().setItemStack(item);
    }
}
