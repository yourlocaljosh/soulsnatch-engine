package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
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
            new Gear(Material.DIAMOND_HELMET, "Diamond Helmet", Map.of(AQUA_AFFINITY, 1, RESPIRATION, 3, PROTECTION, 4)),
            new Gear(Material.DIAMOND_CHESTPLATE, "Diamond Chestplate", Map.of(PROTECTION, 4)),
            new Gear(Material.DIAMOND_LEGGINGS, "Diamond Leggings", Map.of(PROTECTION, 4, SWIFT_SNEAK, 3)),
            new Gear(Material.DIAMOND_BOOTS, "Diamond Boots", Map.of(PROTECTION, 3, DEPTH_STRIDER, 3,
                    FEATHER_FALLING, 4, SOUL_SPEED, 3)),
            new Gear(Material.DIAMOND_SWORD, "Diamond Sword", Map.of(SHARPNESS, 5, LOOTING, 3, SWEEPING_EDGE, 3)),
            new Gear(Material.DIAMOND_AXE, "Diamond Axe", Map.of(SHARPNESS, 5, EFFICIENCY, 5, SILK_TOUCH, 1)),
            new Gear(Material.BOW, "Bow", Map.of(POWER, 5, FLAME, 1, INFINITY, 1)),
            new Gear(Material.CROSSBOW, "Crossbow", Map.of(QUICK_CHARGE, 3, MULTISHOT, 1)),
            new Gear(Material.TRIDENT, "Trident", Map.of(IMPALING, 5, LOYALTY, 3, CHANNELING, 1)),
            new Gear(Material.SHIELD, "Shield", Map.of()));

    private static Material equivalent(Material type) {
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
        for (Gear gear : GEAR) {
            if (gear.material() != type) continue;
            ItemStack result = input.clone();
            gear.create().getEnchantments().forEach((enchant, level) -> {
                if (result.getEnchantmentLevel(enchant) >= level) return;
                boolean conflict = result.getEnchantments().keySet().stream()
                        .anyMatch(existing -> !existing.equals(enchant) && enchant.conflictsWith(existing));
                if (!conflict) result.addEnchantment(enchant, level);
            });
            return result.equals(input) ? null : result;
        }
        return null;
    }

    static void artifact(Player player) {
        give(player, Artifacts.random());
    }

    static void gear(Player player, Component title) {
        var choices = new ArrayList<>(GEAR);
        Collections.shuffle(choices);
        int count = ThreadLocalRandom.current().nextInt(4, 7);
        Component receipt = Component.empty().append(title).append(text(" gave you:", WHITE));
        for (Gear gear : choices.subList(0, count)) {
            give(player, gear.create());
            receipt = receipt.appendNewline().append(text("- Maxed " + gear.name(), WHITE));
        }
        player.sendMessage(receipt);
    }

    static void give(Player player, ItemStack item) {
        player.getInventory().addItem(item).values().forEach(extra ->
                player.getWorld().dropItemNaturally(player.getLocation(), extra));
    }
}
