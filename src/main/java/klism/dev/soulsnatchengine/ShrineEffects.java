package klism.dev.soulsnatchengine;

import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class ShrineEffects {
    private final Location center;
    private TextDisplay display;

    ShrineEffects(Location block) {
        center = block.toCenterLocation();
    }

    boolean nearby(Player player) {
        return player.getWorld().equals(center.getWorld()) && player.getLocation().distanceSquared(center) <= 32 * 32;
    }

    void sound() {
        for (Player player : center.getWorld().getPlayers()) {
            if (nearby(player)) player.playSound(player.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 1, 1);
        }
    }

    void ash() {
        center.getWorld().spawnParticle(Particle.ASH, center.clone().add(0, 1, 0), 8, 1, 0.65, 1, 0);
    }

    void ingredients(List<ItemStack> items, List<String> contributors) {
        var lines = Component.text();
        for (int i = 0; i < items.size(); i++) {
            ItemStack item = items.get(i);
            if (i > 0) lines.appendNewline();
            String name = contributors.get(i);
            var color = name.isEmpty() ? GRAY : GREEN;
            lines.append(text(item.getAmount() + "x ", color))
                    .append(ItemStack.of(item.getType()).effectiveName().color(color));
            if (!name.isEmpty()) lines.append(text(" (" + name + ")", GREEN));
        }
        if (display == null || !display.isValid()) {
            display = center.getWorld().spawn(center.clone().add(0, 0.85, 0), TextDisplay.class, entity -> {
                entity.setPersistent(false);
                entity.setBillboard(Display.Billboard.CENTER);
                entity.setLineWidth(400);
            });
        }
        display.text(lines.build());
    }

    boolean visible() {
        return display != null && display.isValid();
    }

    void remove() {
        if (display != null) display.remove();
        display = null;
    }

    void drop(ItemStack reward) {
        center.getWorld().dropItem(center.clone().add(0, 0.6, 0), reward.clone(), item -> item.setVelocity(new Vector()));
    }
}
