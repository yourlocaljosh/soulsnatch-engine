package klism.dev.soulsnatchengine;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

import static net.kyori.adventure.text.Component.text;

final class HillCapture {
    static final Component TITLE = title("RULER OF THE HILL");
    static final Component NAME = title("Ruler of the Hill");
    private static final int DURATION = 10 * 60;
    private static final int[] WARNINGS = {DURATION, 300, 60, 30, 10, 5, 4, 3, 2, 1};
    private final UUID owner;
    private final String name;
    private final long started;
    private int nextWarning;

    HillCapture(UUID owner, String name, long now) {
        this.owner = owner;
        this.name = name;
        this.started = now;
    }

    private static Component title(String value) {
        return text(value, NamedTextColor.DARK_RED, TextDecoration.BOLD);
    }

    UUID owner() {
        return owner;
    }

    int remaining(long now) {
        return Math.max(0, DURATION - (int) TimeUnit.NANOSECONDS.toSeconds(now - started));
    }

    Component status(int seconds) {
        return text(name, NamedTextColor.RED)
                .append(text(" capping ", NamedTextColor.WHITE))
                .append(text(CombatTags.clock(seconds), NamedTextColor.GREEN));
    }

    Component info(long now) {
        return text(name + " is " + CombatTags.clock(remaining(now)) + " away from claiming ", NamedTextColor.GRAY)
                .append(TITLE);
    }

    boolean advance(int seconds, Consumer<Component> announce) {
        if (seconds == 0) {
            announce.accept(text(name + " has become the ").append(TITLE));
            return true;
        }
        while (nextWarning < WARNINGS.length && seconds <= WARNINGS[nextWarning]) {
            int threshold = WARNINGS[nextWarning++];
            int count = threshold >= 60 ? threshold / 60 : threshold;
            String unit = threshold >= 60 ? "minute" : "second";
            announce.accept(text(name + " is claiming ").append(TITLE)
                    .append(text(" with " + count + " " + unit + (count == 1 ? "" : "s") + " left!")));
        }
        return false;
    }
}
