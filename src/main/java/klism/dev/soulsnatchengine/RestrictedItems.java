package klism.dev.soulsnatchengine;

import io.papermc.paper.event.player.PlayerInventorySlotChangeEvent;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.VillagerAcquireTradeEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.SmithingInventory;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import static org.bukkit.enchantments.Enchantment.LUNGE;
import static org.bukkit.enchantments.Enchantment.PROTECTION;
import static org.bukkit.enchantments.Enchantment.RIPTIDE;
import static org.bukkit.enchantments.Enchantment.PUNCH;

final class RestrictedItems implements Listener {
    private static boolean exceedsProtectionLimit(ItemStack item) {
        return item != null && !item.isEmpty() && (item.getEnchantmentLevel(PROTECTION) > 3
                || item.getType() == Material.ENCHANTED_BOOK
                && ((EnchantmentStorageMeta) item.getItemMeta()).getStoredEnchantLevel(PROTECTION) > 3);
    }

    static boolean capProtection(ItemStack item) {
        if (!exceedsProtectionLimit(item)) return false;
        if (item.getEnchantmentLevel(PROTECTION) > 3) item.addUnsafeEnchantment(PROTECTION, 3);
        if (item.getItemMeta() instanceof EnchantmentStorageMeta book && book.getStoredEnchantLevel(PROTECTION) > 3) {
            book.addStoredEnchant(PROTECTION, 3, false);
            item.setItemMeta(book);
        }
        return true;
    }

    @EventHandler(ignoreCancelled = true)
    public void open(InventoryOpenEvent event) {
        Inventory inventory = event.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = inventory.getItem(slot);
            if (capProtection(item)) inventory.setItem(slot, item);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void spawn(ItemSpawnEvent event) {
        var item = event.getEntity().getItemStack();
        if (capProtection(item)) event.getEntity().setItemStack(item);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void anvil(PrepareAnvilEvent event) {
        var result = event.getResult();
        if (exceedsProtectionLimit(result) || (!event.getView().getPlayer().isOp() && restricted(result))) {
            event.setResult(null);
        }
    }

    private static boolean banned(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        return switch (item.getType()) {
            case MACE, ENCHANTED_GOLDEN_APPLE, END_CRYSTAL,
                    RESPAWN_ANCHOR, TNT_MINECART, TIPPED_ARROW -> true;
            case POTION, SPLASH_POTION, LINGERING_POTION ->
                    ((PotionMeta) item.getItemMeta()).getAllEffects().stream()
                            .anyMatch(effect -> {
                                var type = effect.getType();
                                if (type.equals(PotionEffectType.SLOW_FALLING)) return item.getType() == Material.POTION;
                                if (type.equals(PotionEffectType.WEAKNESS)) {
                                    return effect.isInfinite() || effect.getDuration() > ExtendedPotions.WEAKNESS_LIMIT;
                                }
                                if (type.equals(PotionEffectType.WEAVING)) return item.getType() == Material.LINGERING_POTION;
                                return type.getEffectCategory() == PotionEffectType.Category.HARMFUL;
                            });
            default -> false;
        };
    }

    private static boolean restricted(ItemStack item) {
        if (item == null || item.isEmpty()) return false;
        if (banned(item) || item.containsEnchantment(LUNGE) || item.containsEnchantment(RIPTIDE)) return true;
        if (item.getType() == Material.BOW && item.getEnchantmentLevel(PUNCH) >= 2) return true;
        if (item.getType() != Material.ENCHANTED_BOOK) return false;
        var book = (EnchantmentStorageMeta) item.getItemMeta();
        return book.hasStoredEnchant(LUNGE) || book.hasStoredEnchant(RIPTIDE)
                || book.getStoredEnchantLevel(PUNCH) >= 2;
    }

    private static boolean netheriteArmor(ItemStack item) {
        if (item == null) return false;
        return switch (item.getType()) {
            case NETHERITE_HELMET, NETHERITE_CHESTPLATE, NETHERITE_LEGGINGS, NETHERITE_BOOTS,
                    NETHERITE_HORSE_ARMOR, NETHERITE_NAUTILUS_ARMOR -> true;
            default -> false;
        };
    }

    private static boolean createsNetheriteArmor(SmithingInventory inventory, ItemStack result) {
        // Trimming an existing piece doesn't create new netherite armor.
        ItemStack equipment = inventory.getInputEquipment();
        return netheriteArmor(result) && (equipment == null || equipment.getType() != result.getType());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void prepareSmithing(PrepareSmithingEvent event) {
        if (createsNetheriteArmor(event.getInventory(), event.getResult())) event.setResult(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void smith(SmithItemEvent event) {
        if (createsNetheriteArmor(event.getInventory(), event.getCurrentItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void craft(PrepareItemCraftEvent event) {
        var inventory = event.getInventory();
        var result = inventory.getResult();
        if ((!event.isRepair() && netheriteArmor(result)) || (!event.getView().getPlayer().isOp() && restricted(result))) {
            inventory.setResult(null);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void automate(CrafterCraftEvent event) {
        if (netheriteArmor(event.getResult()) || restricted(event.getResult())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void brew(BrewEvent event) {
        // Replace the vanilla base effect, since adding a shorter effect would leave both.
        var results = event.getResults();
        for (int i = 0; i < results.size(); i++) {
            ItemStack result = results.get(i);
            if (result == null || !(result.getItemMeta() instanceof PotionMeta meta)) continue;
            PotionType base = meta.getBasePotionType();
            if (base == PotionType.WEAKNESS || base == PotionType.LONG_WEAKNESS) {
                results.set(i, ExtendedPotions.weakness(result.getType()));
            }
        }
        if (event.getResults().stream().anyMatch(RestrictedItems::banned)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void offers(PrepareItemEnchantEvent event) {
        var offers = event.getOffers();
        for (int i = 0; i < offers.length; i++) {
            var offer = offers[i];
            if (offer == null) continue;
            if (!event.getEnchanter().isOp()
                    && (LUNGE.equals(offer.getEnchantment()) || RIPTIDE.equals(offer.getEnchantment()))) offers[i] = null;
            if (PUNCH.equals(offer.getEnchantment()) && offer.getEnchantmentLevel() >= 2) {
                offer.setEnchantmentLevel(1);
            }
            if (PROTECTION.equals(offer.getEnchantment()) && offer.getEnchantmentLevel() > 3) {
                offer.setEnchantmentLevel(3);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void enchant(EnchantItemEvent event) {
        var enchants = event.getEnchantsToAdd();
        if (enchants.getOrDefault(PROTECTION, 0) > 3) enchants.put(PROTECTION, 3);
        if (!event.getEnchanter().isOp()) {
            enchants.remove(LUNGE);
            enchants.remove(RIPTIDE);
        }
        if (enchants.getOrDefault(PUNCH, 0) >= 2) enchants.put(PUNCH, 1);
        if (enchants.isEmpty()) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void trade(VillagerAcquireTradeEvent event) {
        var result = event.getRecipe().getResult();
        if (restricted(result) || exceedsProtectionLimit(result)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void click(InventoryClickEvent event) {
        if (!event.getWhoClicked().isOp() && (restricted(event.getCurrentItem()) || restricted(event.getCursor()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void dispense(BlockDispenseEvent event) {
        if (restricted(event.getItem())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void interact(PlayerInteractEvent event) {
        if (!event.getPlayer().isOp() && restricted(event.getItem())) event.setCancelled(true);
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        checkInventory(event.getPlayer());
    }

    void checkInventory(Player player) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            clean(player, slot);
        }
    }

    @EventHandler
    public void changed(PlayerInventorySlotChangeEvent event) {
        if (exceedsProtectionLimit(event.getNewItemStack())
                || (!event.getPlayer().isOp() && restricted(event.getNewItemStack()))) {
            event.setShouldTriggerAdvancements(false);
            clean(event.getPlayer(), event.getSlot());
        }
    }

    private void clean(Player player, int slot) {
        var inventory = player.getInventory();
        if (slot < 0 || slot >= inventory.getSize()) return;
        ItemStack item = inventory.getItem(slot);
        if (item == null || item.isEmpty()) return;
        boolean restrict = !player.isOp() && restricted(item);
        if (restrict && banned(item)) {
            Component name = item.effectiveName();
            int count = item.getAmount();
            Material type = item.getType();
            inventory.setItem(slot, null);
            if (type == Material.ENCHANTED_GOLDEN_APPLE) {
                compensate(player, Material.GOLDEN_APPLE, count * 8);
            } else if (type == Material.POTION) {
                compensate(player, Material.NETHER_WART, count);
            }
            removed(player, name);
            return;
        }
        if (!restrict && !exceedsProtectionLimit(item)) return;

        // Write once so a slot change never sees a partially cleaned item.
        item = item.clone();
        capProtection(item);
        if (restrict) {
            var book = item.getType() == Material.ENCHANTED_BOOK
                    ? (EnchantmentStorageMeta) item.getItemMeta() : null;
            for (var enchant : java.util.List.of(LUNGE, RIPTIDE, PUNCH)) {
                int level = book == null ? 0 : book.getStoredEnchantLevel(enchant);
                if (enchant != PUNCH || item.getType() == Material.BOW) {
                    level = Math.max(level, item.getEnchantmentLevel(enchant));
                }
                if (level < (enchant == PUNCH ? 2 : 1)) continue;
                if (book == null) {
                    item.removeEnchantment(enchant);
                } else {
                    book.removeEnchant(enchant);
                    book.removeStoredEnchant(enchant);
                }
                removed(player, enchant.displayName(level));
            }
            if (book != null) {
                item.setItemMeta(book);
                if (!book.hasStoredEnchants()) item = item.withType(Material.BOOK);
            }
        }
        inventory.setItem(slot, item);
    }

    private static void compensate(Player player, Material material, int count) {
        while (count > 0) {
            int amount = Math.min(count, material.getMaxStackSize());
            UrnRewards.give(player, ItemStack.of(material, amount));
            count -= amount;
        }
    }

    private static void removed(Player player, Component name) {
        player.sendMessage(Component.empty().append(name)
                .append(Component.text(" has been removed from your inventory or item (Banned)")));
    }
}
