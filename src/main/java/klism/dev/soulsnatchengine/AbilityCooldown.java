package klism.dev.soulsnatchengine;

import java.time.Duration;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.BOLD;
import static org.bukkit.persistence.PersistentDataType.LONG;

record AbilityCooldown(NamespacedKey key, String title, Duration duration) {
    boolean start(Player player) {
        var data = player.getPersistentDataContainer();
        long now = System.currentTimeMillis();
        if (data.getOrDefault(key, LONG, 0L) > now) return false;
        data.set(key, LONG, now + duration.toMillis());
        player.sendActionBar(timer(player));
        return true;
    }

    Component timer(Player player) {
        long remaining = player.getPersistentDataContainer().getOrDefault(key, LONG, 0L)
                - System.currentTimeMillis();
        return text(title + " - ", YELLOW, BOLD).append(remaining <= 0
                ? text("READY", GREEN)
                : text(CombatTags.clock((int) Math.ceilDiv(remaining, 1000L)), WHITE));
    }
}
