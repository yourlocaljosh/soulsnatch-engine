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
    static final int DURATION = 10 * 60 * 20;
    static final int FIRE_RESISTANCE_DURATION = 20 * 60 * 20;
    private final List<NamespacedKey> keys = new ArrayList<>();

    void register(Plugin plugin) {
        for (Material bottle : List.of(Material.POTION, Material.SPLASH_POTION)) {
            for (PotionType type : List.of(PotionType.STRONG_STRENGTH, PotionType.STRONG_SWIFTNESS,
                    PotionType.FIRE_RESISTANCE, PotionType.LONG_FIRE_RESISTANCE)) {
                var key = new NamespacedKey(plugin, ("extend_" + bottle + "_" + type).toLowerCase(Locale.ROOT));
                ItemStack input = ItemStack.of(bottle);
                input.editMeta(PotionMeta.class, meta -> meta.setBasePotionType(type));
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
                var recipe = new BrewingRecipe(key, result, RecipeChoice.exactChoice(input),
                        new RecipeChoice.MaterialChoice(Material.REDSTONE_BLOCK));
                if (!Bukkit.addRecipe(recipe)) throw new IllegalStateException("Cannot register " + key);
                keys.add(key);
            }
        }
    }

    void close() {
        keys.forEach(Bukkit::removeRecipe);
        keys.clear();
    }
}
