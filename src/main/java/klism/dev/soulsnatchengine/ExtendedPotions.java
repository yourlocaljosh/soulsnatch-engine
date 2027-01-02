package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.BrewingRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionType;

final class ExtendedPotions {
    static final int WEAKNESS_LIMIT = 2 * 20;
    static final int DURATION = 10 * 60 * 20;
    static final int FIRE_RESISTANCE_DURATION = 20 * 60 * 20;
    private final List<NamespacedKey> keys = new ArrayList<>();

    void register(Plugin plugin) {
        add(new NamespacedKey(plugin, "splash_weakness"), weakness(Material.POTION),
                Material.GUNPOWDER, weakness(Material.SPLASH_POTION));
        add(new NamespacedKey(plugin, "lingering_weakness"), weakness(Material.SPLASH_POTION),
                Material.DRAGON_BREATH, weakness(Material.LINGERING_POTION));
        for (Material bottle : List.of(Material.POTION, Material.SPLASH_POTION)) {
            for (PotionType type : List.of(PotionType.STRONG_STRENGTH, PotionType.STRONG_SWIFTNESS,
                    PotionType.WEAVING, PotionType.FIRE_RESISTANCE, PotionType.LONG_FIRE_RESISTANCE)) {
                var key = new NamespacedKey(plugin, ("extend_" + bottle + "_" + type).toLowerCase(Locale.ROOT));
                ItemStack input = ItemStack.of(bottle);
                input.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(type));
                ItemStack result = extended(bottle, type);
                add(key, input, Material.REDSTONE_BLOCK, result);
                // Both vanilla fire resistance lengths produce the same extended potion.
                if (bottle == Material.POTION && type != PotionType.LONG_FIRE_RESISTANCE) {
                    var splashKey = new NamespacedKey(plugin, "splash_extended_" + type.getKey().getKey());
                    add(splashKey, result, Material.GUNPOWDER, result.withType(Material.SPLASH_POTION));
                }
            }
        }
    }

    static ItemStack extended(Material bottle, PotionType type) {
        ItemStack result = ItemStack.of(bottle);
        var effect = type.getPotionEffects().getFirst();
        int duration = switch (type) {
            case FIRE_RESISTANCE, LONG_FIRE_RESISTANCE -> FIRE_RESISTANCE_DURATION;
            default -> DURATION;
        };
        result.editMeta(PotionMeta.class, meta -> {
            // Use just the custom effect to avoid a second, shorter vanilla effect.
            meta.setCustomPotionName(type.getKey().getKey().replace("strong_", "").replace("long_", ""));
            meta.addCustomEffect(effect.withDuration(duration), true);
        });
        return result;
    }

    static ItemStack weakness(Material bottle) {
        ItemStack result = ItemStack.of(bottle);
        result.editMeta(PotionMeta.class, meta -> {
            meta.setCustomPotionName("weakness");
            meta.addCustomEffect(PotionType.WEAKNESS.getPotionEffects().getFirst().withDuration(WEAKNESS_LIMIT), true);
        });
        return result;
    }

    private void add(NamespacedKey key, ItemStack input, Material ingredient, ItemStack result) {
        var recipe = new BrewingRecipe(key, result, RecipeChoice.exactChoice(input),
                new RecipeChoice.MaterialChoice(ingredient));
        if (!Bukkit.addRecipe(recipe)) throw new IllegalStateException("Cannot register " + key);
        keys.add(key);
    }

    void close() {
        keys.forEach(Bukkit::removeRecipe);
        keys.clear();
    }
}
