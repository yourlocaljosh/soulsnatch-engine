package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.WHITE;
import static org.bukkit.enchantments.Enchantment.*;

final class UrnRewards {

    private record Gear(Material material, String name, Map<Enchantment, Integer> enchants) {
        ItemStack create() {
            ItemStack item = ItemStack.of(material);
            item.addEnchantments(enchants);
            item.addEnchantment(UNBREAKING, 3);
            if (material != Material.BOW) item.addEnchantment(MENDING, 1);
            return item;
        }
    }

    private static final List<Gear> GEAR = List.of(
            new Gear(Material.DIAMOND_HELMET, "Diamond Helmet", Map.of(AQUA_AFFINITY, 1, RESPIRATION, 3, PROTECTION, 3)),
            new Gear(Material.DIAMOND_CHESTPLATE, "Diamond Chestplate", Map.of(PROTECTION, 3)),
            new Gear(Material.DIAMOND_LEGGINGS, "Diamond Leggings", Map.of(PROTECTION, 3, SWIFT_SNEAK, 3)),
            new Gear(Material.DIAMOND_BOOTS, "Diamond Boots", Map.of(PROTECTION, 3, DEPTH_STRIDER, 3,
                    FEATHER_FALLING, 4, SOUL_SPEED, 3)),
            new Gear(Material.DIAMOND_SWORD, "Diamond Sword", Map.of(SHARPNESS, 5, LOOTING, 3, SWEEPING_EDGE, 3)),
            new Gear(Material.DIAMOND_AXE, "Diamond Axe", Map.of(SHARPNESS, 5, EFFICIENCY, 5, SILK_TOUCH, 1)),
            new Gear(Material.BOW, "Bow", Map.of(POWER, 5, FLAME, 1, INFINITY, 1)),
            new Gear(Material.CROSSBOW, "Crossbow", Map.of(QUICK_CHARGE, 3, MULTISHOT, 1)),
            new Gear(Material.TRIDENT, "Trident", Map.of(IMPALING, 5, LOYALTY, 3, CHANNELING, 1)),
            new Gear(Material.DIAMOND_PICKAXE, "Diamond Pickaxe", Map.of(EFFICIENCY, 5, SILK_TOUCH, 1)),
            new Gear(Material.SHIELD, "Shield", Map.of()));

    private static final List<Gear> SCRAP_UPGRADES = Stream.concat(GEAR.stream(),
            Stream.of(new Gear(Material.DIAMOND_SHOVEL, "Diamond Shovel", Map.of(EFFICIENCY, 5)))).toList();

    private static Material equivalent(Material type) {
        if (Tag.ITEMS_PICKAXES.isTagged(type)) return Material.DIAMOND_PICKAXE;
        if (Tag.ITEMS_SWORDS.isTagged(type)) return Material.DIAMOND_SWORD;
        if (Tag.ITEMS_AXES.isTagged(type)) return Material.DIAMOND_AXE;
        if (Tag.ITEMS_HEAD_ARMOR.isTagged(type)) return Material.DIAMOND_HELMET;
        if (Tag.ITEMS_CHEST_ARMOR.isTagged(type)) return Material.DIAMOND_CHESTPLATE;
        if (Tag.ITEMS_LEG_ARMOR.isTagged(type)) return Material.DIAMOND_LEGGINGS;
        if (Tag.ITEMS_FOOT_ARMOR.isTagged(type)) return Material.DIAMOND_BOOTS;
        return type;
    }

    static ItemStack upgrade(ItemStack input) {
        Material type = equivalent(input.getType());
        if (type == Material.DIAMOND_HOE) return Artifacts.isArtifact(input) ? null : Artifacts.scythe(input.clone());
        for (Gear gear : SCRAP_UPGRADES) {
            if (gear.material() != type) continue;
            ItemStack result = input.clone();
            boolean drill = AreaDrill.matches(input);
            if (type == Material.DIAMOND_PICKAXE) result.removeEnchantment(FORTUNE);
            RestrictedItems.capProtection(result);
            gear.create().getEnchantments().forEach((enchant, level) -> {
                if (drill && AreaDrill.forbidden(enchant)) return;
                if (result.getEnchantmentLevel(enchant) >= level) return;
                boolean conflict = result.getEnchantments().keySet().stream()
                        .anyMatch(existing -> !existing.equals(enchant) && enchant.conflictsWith(existing));
                if (!conflict) result.addEnchantment(enchant, level);
            });
            return result.equals(input) ? null : result;
        }
        return null;
    }

    private static final List<Material> UTILITY = List.of(Material.SLIME_BALL, Material.APPLE,
            Material.HONEY_BOTTLE, Material.COBWEB, Material.WIND_CHARGE);

    static void gear(Player player, Component title, UrnScaling.Tier tier) {
        var choices = new ArrayList<>(GEAR);
        Collections.shuffle(choices);
        Component receipt = Component.empty().append(title).append(text(" gave you:", WHITE));
        for (Gear gear : choices.subList(0, tier.gear())) {
            give(player, gear.create());
            receipt = receipt.appendNewline().append(text("- Maxed " + gear.name(), WHITE));
        }
        var utilities = new ArrayList<>(UTILITY);
        Collections.shuffle(utilities);
        for (Material material : utilities.subList(0, tier.utilities())) {
            int amount = ThreadLocalRandom.current().nextInt(tier.min(), tier.max() + 1);
            receipt = giveUtility(player, receipt, material, amount);
        }
        receipt = giveUtility(player, receipt, Material.VILLAGER_SPAWN_EGG, tier.eggs());
        player.sendMessage(receipt);
    }

    private static Component giveUtility(Player player, Component receipt, Material material, int amount) {
        receipt = receipt.appendNewline().append(text("- " + amount + "x ", WHITE)).append(ItemStack.of(material).effectiveName());
        while (amount > 0) {
            int stack = Math.min(amount, material.getMaxStackSize());
            give(player, ItemStack.of(material, stack));
            amount -= stack;
        }
        return receipt;
    }

    static void give(Player player, ItemStack item) {
        player.getInventory().addItem(item).values().forEach(extra ->
                player.getWorld().dropItemNaturally(player.getLocation(), extra));
    }
}
