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
import org.bukkit.Tag;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class Artifacts implements TabExecutor, Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "artifact");
    private static final NamespacedKey ACTIVE = new NamespacedKey("soulsnatch-engine", "active");
    private static final Component LABEL = Component.text("ARTIFACT", NamedTextColor.DARK_RED, TextDecoration.BOLD)
            .decoration(TextDecoration.ITALIC, false);
    static final String SCYTHE = "klisms_scythe";
    private static final NamespacedKey SCYTHE_LEAVES = new NamespacedKey("soulsnatch-engine", "scythe_leaves");
    private static final Component SCYTHE_NAME =
            Component.text("Klism's Scythe", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD);
    private static final Map<String, Supplier<ItemStack>> ITEMS = Map.ofEntries(
            Map.entry("mythical_stew", MythicalStew::create),
            Map.entry(AreaDrill.ID, AreaDrill::create),
            Map.entry("lava_strider_boots", LavaStrider::create),
            Map.entry(SCYTHE, () -> scythe(ItemStack.of(Material.DIAMOND_HOE))),
            Map.entry("arrow_deflect_charm", ArrowDeflectCharm::create),
            Map.entry("selettolens_combo_sword", ComboSword::create),
            Map.entry("souris_shovel", Shovelry::create),
            Map.entry("junipers_axe", JuniperAxe::create),
            Map.entry("staff_of_heaven", StaffOfHeaven::create),
            Map.entry("jane", Jane::create),
            Map.entry("vincents_sword", XvbfBlade::create),
            Map.entry("renion_ring", RenionRing::create),
            Map.entry("certificate_of_blessing", Blessings::certificate),
            Map.entry("attaxolotl_shield", AttaxolotlShield::create));
    static final List<String> IDS = ITEMS.keySet().stream().sorted().toList();
    static final List<String> URN_IDS = IDS.stream().filter(id -> !SCYTHE.equals(id)).toList();

    static ItemStack scythe(ItemStack item) {
        var previousLore = item.lore();
        item.editMeta(meta -> {
            updateScytheEnchants(meta);
            meta.displayName(null);
            meta.itemName(SCYTHE_NAME);
            meta.lore(List.of(Component.text("Every 64th leaf mined by the player drops a golden apple", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
        });
        mark(item);
        if (previousLore != null) {
            var lore = new ArrayList<>(item.lore());
            lore.addAll(previousLore);
            item.lore(lore);
        }
        return item;
    }

    private static boolean updateScytheEnchants(ItemMeta meta) {
        boolean changed = meta.removeEnchant(Enchantment.SILK_TOUCH);
        for (var enchant : List.of(Enchantment.EFFICIENCY, Enchantment.FORTUNE)) {
            if (meta.getEnchantLevel(enchant) != 5) {
                meta.addEnchant(enchant, 5, true);
                changed = true;
            }
        }
        return changed;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void mineLeaf(BlockBreakEvent event) {
        var block = event.getBlock();
        if (event instanceof ArtifactBlocks.AbilityBreak || !event.isDropItems() || !Tag.LEAVES.isTagged(block.getType())) return;
        Player player = event.getPlayer();
        ItemStack tool = player.getInventory().getItemInMainHand();
        if (tool.getType() != Material.DIAMOND_HOE || !isArtifact(tool)
                || !SCYTHE_NAME.equals(tool.getItemMeta().itemName())) return;

        var data = player.getPersistentDataContainer();
        int count = (data.getOrDefault(SCYTHE_LEAVES, PersistentDataType.INTEGER, 0) + 1) % 64;
        data.set(SCYTHE_LEAVES, PersistentDataType.INTEGER, count);
        if (count == 0) {
            block.getWorld().dropItemNaturally(block.getLocation(), ItemStack.of(Material.GOLDEN_APPLE));
        }
    }

    static ItemStack create(Material type, Component name, String description, boolean active) {
        ItemStack item = ItemStack.of(type);
        item.editMeta(meta -> {
            meta.itemName(name);
            meta.lore(List.of(Component.text(description, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        });
        return active ? markActive(item) : mark(item);
    }

    static boolean matches(ItemStack item, Material type, Component name) {
        return item != null && item.getType() == type && isArtifact(item) && name.equals(item.getItemMeta().itemName());
    }

    static boolean isArtifact(ItemStack item) {
        return item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN);
    }
    private final SoulStore store;
    private final StockMenu menu = new StockMenu();

    private final Map<Component, String> idsByName = new HashMap<>();
    private final Map<Component, ItemStack> templates = new HashMap<>();

    Artifacts(SoulStore store) {
        this.store = store;
        for (String id : IDS) {
            ItemStack template = ITEMS.get(id).get();
            idsByName.put(template.getItemMeta().itemName(), id);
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
        return mark(item, true);
    }

    static ItemStack markConsumable(ItemStack item) {
        return mark(item, false);
    }

    private static ItemStack mark(ItemStack item, boolean unbreakable) {
        item.editMeta(meta -> {
            meta.setUnbreakable(unbreakable);
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
            var lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<Component>();
            lore.add(LABEL);
            meta.lore(lore);
        });
        return item;
    }

    Map<String, Integer> requiredStock(List<ItemStack> items) {
        Map<String, Integer> amounts = new HashMap<>();
        for (ItemStack item : items) {
            if (!item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN)) continue;
            ItemStack template = templates.get(item.getItemMeta().itemName());
            if (template == null || template.getType() != item.getType()) continue;
            String id = idsByName.get(template.getItemMeta().itemName());
            amounts.merge(id, item.getAmount(), Integer::sum);
        }
        return amounts;
    }

    boolean canReserve(Map<String, Integer> amounts) {
        return store.canReserve(amounts);
    }

    void reserve(Map<String, Integer> amounts) {
        store.reserve(amounts);
        amounts.keySet().forEach(menu::refresh);
    }

    void finishReservation(Map<String, Integer> amounts, boolean completed) {
        store.finishReservation(amounts, completed);
        amounts.keySet().forEach(menu::refresh);
    }

    record Reward(ItemStack item, int souls) {}

    void releaseUrn(String id) {
        store.finishReservation(Map.of(id, 1), false);
        menu.refresh(id);
    }

    Reward claimUrn(String reservedId) {
        if (reservedId != null) {
            ItemStack reward = ITEMS.get(reservedId).get();
            store.finishReservation(Map.of(reservedId, 1), true);
            menu.refresh(reservedId);
            return new Reward(reward, 0);
        }
        var available = URN_IDS.stream().filter(id -> store.stock(id).available() > 0).toList();
        if (available.isEmpty()) return null;
        boolean bonus = available.equals(List.of("certificate_of_blessing"));
        var random = ThreadLocalRandom.current();
        String id = available.get(random.nextInt(available.size()));
        ItemStack reward = ITEMS.get(id).get();
        reward.setAmount(store.claim(id, 1));
        menu.refresh(id);
        return new Reward(reward, bonus ? 50 : 0);
    }

    private final class StockMenu implements InventoryHolder {
        private final Inventory inventory = Bukkit.createInventory(this, ((IDS.size() + 8) / 9) * 9,
                Component.text("Artifact Stock"));

        @Override
        public Inventory getInventory() {
            return inventory;
        }

        void refresh(String id) {
            ItemStack item = ITEMS.get(id).get();
            var lore = new ArrayList<>(item.lore());
            lore.add(Component.text(store.stock(id).display(), NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            item.lore(lore);
            inventory.setItem(IDS.indexOf(id), item);
        }
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof StockMenu) event.setCancelled(true);
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof StockMenu) event.setCancelled(true);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean stock = command.getName().equals("stock");
        if (stock && args.length == 0) {
            if (sender instanceof Player player) {
                IDS.forEach(menu::refresh);
                player.openInventory(menu.getInventory());
            } else sender.sendMessage("Use /stock <artifact> [total] from console.");
            return true;
        }
        if (args.length != 1 && !(stock && args.length == 2)) return false;
        String id = switch (args[0].toLowerCase(Locale.ROOT)) {
            case "xvbfs_blade" -> "vincents_sword";
            case "for_shovelry" -> "souris_shovel";
            default -> args[0].toLowerCase(Locale.ROOT);
        };
        Supplier<ItemStack> factory = !stock && id.equals("drill") ? Drill::create : ITEMS.get(id);
        if (factory == null) return false;
        if (stock) {
            if (args.length == 2) {
                int total;
                try {
                    total = Integer.parseInt(args[1]);
                    if (total < 0) throw new NumberFormatException();
                } catch (NumberFormatException error) {
                    sender.sendMessage("Stock must be a whole number from 0 to 2147483647.");
                    return true;
                }
                store.setStock(id, total);
                menu.refresh(id);
            }
            sender.sendMessage(id + " " + store.stock(id).display());
            return true;
        }
        if (sender instanceof Player player) UrnRewards.give(player, factory.get());
        else sender.sendMessage("Only players can receive an item.");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        var ids = new ArrayList<>(IDS);
        if (command.getName().equals("soulgive")) ids.add("drill");
        return args.length == 1 ? ids.stream()
                .filter(id -> id.startsWith(args[0].toLowerCase(Locale.ROOT))).toList() : List.of();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        if (!event.getKeepInventory()) announceDrops(event.getDrops());
    }

    static void announceDrops(List<ItemStack> drops) {
        for (ItemStack item : drops) {
            if (item.isEmpty() || !item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN)
                    || Blessings.active(item) || Blessings.certificate(item) || Drill.depth(item) >= 0) continue;
            Component name = item.getItemMeta().itemName();
            if (name == null || SCYTHE_NAME.equals(name)) continue;
            Announcements.broadcast(Component.empty().append(name)
                    .append(Component.text(" was dropped by death!", NamedTextColor.DARK_GRAY)));
        }
    }

    private boolean upgrade(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        boolean marked = item.getPersistentDataContainer().has(KEY, PersistentDataType.BOOLEAN);
        if (marked && Drill.depth(item) >= 0) {
            item.editMeta(meta -> {
                meta.getPersistentDataContainer().remove(KEY);
                var lines = meta.lore();
                if (lines != null) {
                    var kept = lines.stream().filter(line -> !(line instanceof TextComponent text
                            && text.content().equals("ARTIFACT"))).toList();
                    meta.lore(kept.isEmpty() ? null : kept);
                }
            });
            return true;
        }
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
                    // Old scrap conversions placed the hoe's original lore before the label.
                    if (SCYTHE_NAME.equals(meta.itemName()) && i > 0 && !updated.getFirst().equals(lore.getFirst())) {
                        updated.addAll(lore.subList(0, i));
                    }
                    updated.addAll(lore.subList(i + 1, lore.size()));
                    break;
                }
            }
        }
        var templateMeta = template.getItemMeta();
        Component name = templateMeta.itemName();
        boolean needsUnbreakable = templateMeta.isUnbreakable() && !meta.isUnbreakable();
        boolean enchantsChanged = SCYTHE_NAME.equals(name) && updateScytheEnchants(meta);
        if (AreaDrill.NAME.equals(name)) enchantsChanged = AreaDrill.stripForbidden(meta);
        if (isActive(template) && !isActive(item)) {
            meta.getPersistentDataContainer().set(ACTIVE, PersistentDataType.BOOLEAN, true);
        } else if (!enchantsChanged && !needsUnbreakable && marked && updated.equals(lore) && name.equals(meta.itemName())) return false;
        if (needsUnbreakable) meta.setUnbreakable(true);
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
