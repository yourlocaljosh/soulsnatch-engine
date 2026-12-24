package klism.dev.soulsnatchengine;

import io.papermc.paper.datacomponent.item.BlocksAttacks;
import io.papermc.paper.datacomponent.item.blocksattacks.DamageReduction;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import static io.papermc.paper.datacomponent.DataComponentTypes.BLOCKS_ATTACKS;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class AttaxolotlShield implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "attaxolotl_shield");
    private final Map<UUID, Integer> cooldowns = new HashMap<>();
    private final BlocksAttacks wide = wideBlock();

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.SHIELD);
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.BOOLEAN, true);
            meta.itemName(Component.text("Attaxolotl's Shield", DARK_RED, TextDecoration.BOLD));
            meta.lore(List.of(line("You don't need to aim with this"),
                    line("shield! 1 second cooldown on 360"),
                    line("protect, otherwise a normal shield.")));
        });
        return Artifacts.mark(item);
    }

    private static Component line(String text) {
        return Component.text(text, GRAY).decoration(TextDecoration.ITALIC, false);
    }

    private static BlocksAttacks wideBlock() {
        var vanilla = ItemStack.of(Material.SHIELD).getData(BLOCKS_ATTACKS);
        var rules = vanilla.damageReductions().stream().map(rule -> {
            var builder = DamageReduction.damageReduction().horizontalBlockingAngle(180)
                    .base(rule.base()).factor(rule.factor());
            if (rule.type() != null) builder.type(rule.type());
            return builder.build();
        }).toList();
        return BlocksAttacks.blocksAttacks().blockDelaySeconds(vanilla.blockDelaySeconds())
                .disableCooldownScale(vanilla.disableCooldownScale()).itemDamage(vanilla.itemDamage())
                .blockSound(vanilla.blockSound()).disableSound(vanilla.disableSound())
                .bypassedBy(vanilla.bypassedBy()).damageReductions(rules).build();
    }

    private static boolean special(ItemStack item) {
        return item.getType() == Material.SHIELD && item.getPersistentDataContainer().has(KEY);
    }

    void tick() {
        cooldowns.values().removeIf(end -> Bukkit.getCurrentTick() - end >= 0);
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasActiveItem()) update(player);
        }
    }

    // The active stack is a live mirror. Keep vanilla in charge of durability and disables.
    void update(Player player) {
        ItemStack item = player.getActiveItem();
        if (!special(item)) return;
        if (cooldowns.containsKey(player.getUniqueId())) {
            if (item.isDataOverridden(BLOCKS_ATTACKS)) item.resetData(BLOCKS_ATTACKS);
        } else if (!item.isDataOverridden(BLOCKS_ATTACKS)) {
            item.setData(BLOCKS_ATTACKS, wide);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void block(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)
                || event.getDamage(EntityDamageEvent.DamageModifier.BLOCKING) >= 0
                || cooldowns.containsKey(player.getUniqueId())) return;
        ItemStack item = player.getActiveItem();
        if (!special(item) || !item.isDataOverridden(BLOCKS_ATTACKS)) return;

        var source = event.getDamageSource().getSourceLocation();
        var at = player.getLocation();
        if (source != null) {
            var incoming = source.toVector().subtract(at.toVector()).setY(0);
            if (incoming.lengthSquared() < 1e-8) return;
            incoming.normalize();
            at.setPitch(0);
            if (at.getDirection().dot(incoming) >= -1e-7) return;
            at.add(incoming.multiply(.55));
        }
        item.resetData(BLOCKS_ATTACKS);
        cooldowns.put(player.getUniqueId(), Bukkit.getCurrentTick() + 60);
        at.add(0, player.getHeight() * .65, 0);
        player.getWorld().playSound(at, Sound.BLOCK_ICE_CRYSTAL_BREAK, 1, 1);
        player.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, at, 2, .12, .12, .12, 0);
    }
}
