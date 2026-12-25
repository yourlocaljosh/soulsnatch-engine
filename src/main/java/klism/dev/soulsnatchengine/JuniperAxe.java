package klism.dev.soulsnatchengine;

import java.util.HashMap;
import java.util.Map;
import java.util.List;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.persistence.PersistentDataType.INTEGER;

final class JuniperAxe implements Listener {
    private static final NamespacedKey CRITS = new NamespacedKey("soulsnatch-engine", "juniper_crits");
    private static final int DURATION = 20;
    private record Stun(float yaw, float pitch, int end) {}
    private final Map<Player, Stun> stunned = new HashMap<>();

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.DIAMOND_AXE);
        item.editMeta(meta -> {
            meta.itemName(text("Juniper's Axe", LIGHT_PURPLE, BOLD));
            meta.lore(List.of(text("Every 5th crit stuns for 1s", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(CRITS, INTEGER, 0);
        });
        return Artifacts.mark(item);
    }

    void critical(Player attacker, Player victim) {
        ItemStack axe = attacker.getInventory().getItemInMainHand();
        if (axe.getType() != Material.DIAMOND_AXE) return;
        Integer count = axe.getPersistentDataContainer().get(CRITS, INTEGER);
        if (count == null) return;
        int next = (count + 1) % 5;
        axe.editPersistentDataContainer(data -> data.set(CRITS, INTEGER, next));
        if (next != 0) return;
        Location at = victim.getLocation();
        stunned.put(victim, new Stun(at.getYaw(), at.getPitch(), Bukkit.getCurrentTick() + DURATION));
        victim.getWorld().playSound(at, Sound.ENTITY_GHAST_SCREAM, 1, 1);
        victim.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, DURATION, 9));
    }

    void tick() {
        if (stunned.isEmpty()) return;
        int now = Bukkit.getCurrentTick();
        stunned.entrySet().removeIf(entry -> {
            Stun stun = entry.getValue();
            if (now - stun.end() >= 0) return true;
            entry.getKey().setRotation(stun.yaw(), stun.pitch());
            return false;
        });
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        stunned.remove(event.getPlayer());
    }

    @EventHandler
    public void death(PlayerDeathEvent event) {
        stunned.remove(event.getEntity());
    }
}
