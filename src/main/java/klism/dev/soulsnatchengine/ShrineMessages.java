package klism.dev.soulsnatchengine;

import java.util.Locale;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;

final class ShrineMessages {
    static final Component TITLE = text("SHRINE", YELLOW, BOLD);
    static final Component EXPIRED = text("The SHRINE expired...", DARK_GRAY, ITALIC);
    static final Component EXPIRING = text("Initiate the ", WHITE).append(TITLE)
            .append(text("'s craft within ")).append(text("5 minutes", GOLD))
            .append(text(" or lose your invested ingredients!"));

    static Component coordinates(Location at) {
        return text(at.getBlockX() + " " + at.getBlockY() + " " + at.getBlockZ(), GOLD);
    }

    static Component countdown(long seconds) {
        return text("The ", WHITE).append(TITLE).append(text(" will become available in "))
                .append(text(seconds / 3600 + " hours " + seconds / 60 % 60 + " minutes "
                        + seconds % 60 + " seconds", GOLD)).append(text("."));
    }

    static Component opened(Location at) {
        return text("The ", WHITE).append(TITLE).append(text(" at ")).append(coordinates(at))
                .append(text(" has opened. Complete it in ")).append(text("60 minutes", GOLD))
                .append(text(" to receive the reward."));
    }

    static Component initiating(String player, Location at) {
        return text(player + " is initiating the ", WHITE).append(TITLE)
                .append(text(" at ")).append(coordinates(at)).append(text(". Stop them within "))
                .append(text("120s", GOLD)).append(text("!"));
    }

    static Component warning(int seconds) {
        return text("The ", WHITE).append(TITLE).append(text(" reward chest will appear in "))
                .append(text(seconds + "s", GOLD)).append(text("!"));
    }

    static Component timer(int ticks) {
        return Component.empty().append(TITLE).append(text(String.format(Locale.ROOT, " %.2fs", ticks / 20.0), GOLD));
    }

    static Component available(ItemStack item, Location at) {
        return Component.empty().color(WHITE).append(item.effectiveName()).append(text(" is in the "))
                .append(TITLE).append(text(" chest at ")).append(coordinates(at));
    }
}
