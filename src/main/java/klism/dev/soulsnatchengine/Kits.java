package klism.dev.soulsnatchengine;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Kits implements TabExecutor {
    private record Kit(String name, NamespacedKey key, Duration cooldown,
                       Supplier<ItemStack[]> items, int xp) {
        long remaining(Player player, long now) {
            return player.getPersistentDataContainer().getOrDefault(key, PersistentDataType.LONG, 0L) - now;
        }
    }

    private final List<Kit> kits;
    private final NamespacedKey grindKey;
    private static final int EOTW_CHARGES = 3;
    private final NamespacedKey eotwCharges;
    private final Kit eotw;

    final ToulAbility bells;

    Kits(SoulsnatchEngine plugin, ToulAbility bells) {
        this.bells = bells;
        grindKey = new NamespacedKey(plugin, "kit_grind");
        eotwCharges = new NamespacedKey(plugin, "kit_eotw_charges");
        eotw = new Kit("EOTW", new NamespacedKey(plugin, "kit_eotw"), Duration.ofHours(999_999),
                Kits::eotwItems, 0);
        kits = List.of(
                new Kit("SOTW", new NamespacedKey(plugin, "kit_sotw"), Duration.ofHours(9_999),
                        Kits::sotw, 0),
                new Kit("Lock", new NamespacedKey(plugin, "kit_lock"), Duration.ofHours(120),
                        () -> new ItemStack[]{ItemStack.of(Material.BARREL),
                                ItemStack.of(Material.WITHER_SKELETON_SKULL),
                                ItemStack.of(Material.NETHERITE_SCRAP)}, 0),
                new Kit("Farm", new NamespacedKey(plugin, "kit_farm"), Duration.ofHours(24),
                        () -> new ItemStack[]{ItemStack.of(Material.SHEEP_SPAWN_EGG, 2),
                                ItemStack.of(Material.COW_SPAWN_EGG, 2),
                                ItemStack.of(Material.PIG_SPAWN_EGG, 2),
                                ItemStack.of(Material.SUGAR_CANE)}, 0),
                new Kit("Grind", grindKey, Duration.ofHours(1),
                        Kits::grind, 18_020),
                eotw);
    }

    void resetGrind(Player player) {
        player.getPersistentDataContainer().remove(grindKey);
    }

    void reset(Player player) {
        for (Kit kit : kits) {
            if (kit != eotw) player.getPersistentDataContainer().remove(kit.key());
        }
        resetCharges(player);
    }

    void resetCharges(Player player) {
        player.getPersistentDataContainer().remove(eotw.key());
        player.getPersistentDataContainer().remove(eotwCharges);
    }

    private int charges(Player player, long now) {
        if (eotw.remaining(player, now) > 0) return 0;
        return player.getPersistentDataContainer().getOrDefault(eotwCharges, PersistentDataType.INTEGER, EOTW_CHARGES);
    }

    private static ItemStack eotwItem(Material material, int amount, String name) {
        ItemStack item = ItemStack.of(material, amount);
        item.editMeta(meta -> meta.customName(text("EOTW " + name, GRAY, TextDecoration.BOLD)
                .decoration(TextDecoration.ITALIC, false)));
        return item;
    }

    private static ItemStack eotwArmor(Material material, String name) {
        ItemStack armor = eotwItem(material, 1, name);
        armor.addEnchantment(Enchantment.PROTECTION, 3);
        armor.addEnchantment(Enchantment.UNBREAKING, 3);
        if (material == Material.DIAMOND_HELMET) armor.addEnchantment(Enchantment.AQUA_AFFINITY, 1);
        if (material == Material.DIAMOND_BOOTS) armor.addEnchantment(Enchantment.DEPTH_STRIDER, 3);
        return armor;
    }

    private static ItemStack[] eotwItems() {
        ItemStack sword = eotwItem(Material.DIAMOND_SWORD, 1, "Sword");
        ItemStack axe = eotwItem(Material.DIAMOND_AXE, 1, "Axe");
        ItemStack shield = eotwItem(Material.SHIELD, 1, "Shield");
        sword.addEnchantment(Enchantment.SHARPNESS, 5);
        axe.addEnchantment(Enchantment.SHARPNESS, 5);
        shield.addEnchantment(Enchantment.UNBREAKING, 3);
        ItemStack pick = eotwItem(Material.DIAMOND_PICKAXE, 1, "Pickaxe");
        pick.addEnchantment(Enchantment.EFFICIENCY, 5);
        pick.addEnchantment(Enchantment.SILK_TOUCH, 1);
        pick.addEnchantment(Enchantment.UNBREAKING, 3);
        pick.addEnchantment(Enchantment.MENDING, 1);
        var items = new ArrayList<>(List.of(sword, axe,
                eotwArmor(Material.DIAMOND_HELMET, "Helmet"),
                eotwArmor(Material.DIAMOND_CHESTPLATE, "Chestplate"),
                eotwArmor(Material.DIAMOND_LEGGINGS, "Leggings"),
                eotwArmor(Material.DIAMOND_BOOTS, "Boots"), shield,
                ItemStack.of(Material.GOLDEN_APPLE, 32),
                eotwItem(Material.GOLDEN_CARROT, 32, "Carrots"),
                ItemStack.of(Material.ENDER_PEARL, 8),
                eotwItem(Material.WATER_BUCKET, 1, "Bucket"),
                ItemStack.of(Material.COBWEB, 16),
                eotwItem(Material.NETHERITE_SCRAP, 1, "Scrap"),
                pick, ItemStack.of(Material.ENDER_CHEST)));
        for (PotionType type : List.of(PotionType.FIRE_RESISTANCE, PotionType.STRONG_SWIFTNESS,
                PotionType.STRONG_STRENGTH)) {
            ItemStack potion = ExtendedPotions.extended(Material.SPLASH_POTION, type);
            for (int i = 0; i < 3; i++) items.add(potion.clone());
        }
        return items.toArray(ItemStack[]::new);
    }

    private static ItemStack[] sotw() {
        ItemStack boots = ItemStack.of(Material.LEATHER_BOOTS);
        boots.addEnchantment(Enchantment.FEATHER_FALLING, 4);
        ItemStack helmet = ItemStack.of(Material.GOLDEN_HELMET);
        helmet.addEnchantment(Enchantment.RESPIRATION, 3);
        helmet.addEnchantment(Enchantment.AQUA_AFFINITY, 1);
        return new ItemStack[]{boots, helmet, PlayerGuide.create()};
    }

    private static ItemStack[] grind() {
        ItemStack sword = ItemStack.of(Material.DIAMOND_SWORD);
        sword.addUnsafeEnchantment(Enchantment.LOOTING, 5);
        sword.addEnchantment(Enchantment.SWEEPING_EDGE, 3);
        ItemStack pick = ItemStack.of(Material.DIAMOND_PICKAXE);
        pick.addEnchantment(Enchantment.FORTUNE, 3);
        ItemStack axe = ItemStack.of(Material.GOLDEN_AXE);
        for (ItemStack tool : List.of(pick, axe)) {
            tool.addEnchantment(Enchantment.EFFICIENCY, 5);
            tool.addEnchantment(Enchantment.UNBREAKING, 3);
        }
        return new ItemStack[]{sword, pick, axe};
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use kits.");
            return true;
        }
        long now = System.currentTimeMillis();
        if (args.length == 0) {
            Component list = text("Kits: ");
            for (int i = 0; i < kits.size(); i++) {
                Kit kit = kits.get(i);
                if (i > 0) list = list.append(text(", "));
                String name = kit == eotw ? "EOTW (" + charges(player, now) + "/" + EOTW_CHARGES + ")" : kit.name();
                list = list.append(text(name).decoration(TextDecoration.STRIKETHROUGH,
                        kit.remaining(player, now) > 0));
            }
            if (bells.available(player)) list = list.append(text(", Toul"));
            player.sendMessage(list);
            return true;
        }
        if (args.length != 1) return false;
        if ("toul".equalsIgnoreCase(args[0])) {
            bells.claim(player);
            return true;
        }
        for (Kit kit : kits) {
            if (!kit.name().equalsIgnoreCase(args[0])) continue;
            long remaining = kit.remaining(player, now);
            if (remaining > 0) {
                long seconds = Math.ceilDiv(remaining, 1000L);
                player.sendMessage(text("%s will be ready in %dh %02dm %02ds.".formatted(
                        kit.name(), seconds / 3600, seconds / 60 % 60, seconds % 60), RED));
                return true;
            }
            ItemStack[] items = kit.items().get();
            var data = player.getPersistentDataContainer();
            int left = kit == eotw ? charges(player, now) - 1 : 0;
            if (left > 0) {
                data.set(eotwCharges, PersistentDataType.INTEGER, left);
            } else {
                if (kit == eotw) data.remove(eotwCharges);
                data.set(kit.key(), PersistentDataType.LONG, now + kit.cooldown().toMillis());
            }
            var overflow = player.getInventory().addItem(items);
            for (ItemStack item : overflow.values()) {
                player.getWorld().dropItem(player.getLocation(), item);
            }
            if (kit.xp() > 0) player.giveExp(kit.xp(), false);
            String status = kit == eotw ? " Charges left: " + left + "/" + EOTW_CHARGES + "." : "";
            player.sendMessage(text("Claimed " + kit.name() + " kit." + status, GREEN));
            if (!overflow.isEmpty()) player.sendMessage(text("Extra items dropped at your feet.", YELLOW));
            return true;
        }
        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) return List.of();
        String prefix = args[0].toLowerCase(Locale.ROOT);
        var names = kits.stream().map(kit -> kit.name().toLowerCase(Locale.ROOT));
        if (sender instanceof Player player && bells.available(player)) {
            names = java.util.stream.Stream.concat(names, java.util.stream.Stream.of("toul"));
        }
        return names
                .filter(name -> name.startsWith(prefix)).toList();
    }
}
