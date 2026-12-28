package klism.dev.soulsnatchengine;

import java.util.ArrayDeque;

final class UrnScaling {
    private static final long WINDOW = 15 * 60_000L;
    record Tier(int souls, int gear, int utilities, int min, int max, int eggs) {}

    static Tier tier(int players) {
        return switch (players) {
            case 2 -> new Tier(5, 2, 2, 12, 24, 1);
            case 3 -> new Tier(5, 3, 3, 12, 24, 1);
            case 4 -> new Tier(7, 3, 3, 12, 24, 1);
            case 5, 6 -> new Tier(10, 4, 3, 12, 24, 2);
            case 7 -> new Tier(13, 4, 4, 12, 24, 2);
            case 8 -> new Tier(16, 4, 4, 12, 24, 2);
            default -> players >= 9 ? new Tier(18, 5, 4, 24, 32, 2) : new Tier(3, 2, 2, 8, 16, 1);
        };
    }

    private record Sample(long time, int players) {}
    private final ArrayDeque<Sample> changes = new ArrayDeque<>();

    // Keep the count in effect at the start of the window and each change since.
    void observe(long now, int players) {
        if (changes.isEmpty() || changes.getLast().players != players) changes.addLast(new Sample(now, players));
        long cutoff = now - WINDOW;
        while (changes.size() > 1 && changes.getFirst().time < cutoff) {
            Sample first = changes.removeFirst();
            if (changes.getFirst().time > cutoff) {
                changes.addFirst(first);
                break;
            }
        }
    }

    int average(long now, int online) {
        observe(now, online);
        long start = Math.max(changes.getFirst().time, now - WINDOW);
        if (now <= start) return Math.max(1, online);
        long total = 0;
        long end = now;
        for (var it = changes.descendingIterator(); it.hasNext();) {
            Sample sample = it.next();
            total += (end - Math.max(start, sample.time)) * sample.players;
            end = sample.time;
        }
        return Math.max(1, (int) Math.round((double) total / (now - start)));
    }
}
