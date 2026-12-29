package klism.dev.soulsnatchengine;

import java.util.HashSet;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.block.Block;

record HillArea(Location center, int minX, int maxX, int minZ, int maxZ) {
    static HillArea from(Location[] points) {
        Location origin = points[0];
        if (origin == null) return null;
        Set<Integer> xs = new HashSet<>();
        Set<Integer> zs = new HashSet<>();
        Set<Long> corners = new HashSet<>();
        for (int i = 1; i <= 4; i++) {
            Location p = points[i];
            if (p == null || p.getWorld() != origin.getWorld()) return null;
            xs.add(p.getBlockX());
            zs.add(p.getBlockZ());
            corners.add(((long) p.getBlockX() << 32) | (p.getBlockZ() & 0xffffffffL));
        }
        if (xs.size() != 2 || zs.size() != 2 || corners.size() != 4) return null;
        var area = new HillArea(origin.toCenterLocation(), java.util.Collections.min(xs), java.util.Collections.max(xs),
                java.util.Collections.min(zs), java.util.Collections.max(zs));
        return area.inRectangle(origin.getBlockX(), origin.getBlockZ()) ? area : null;
    }

    private boolean inRectangle(int x, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
    }

    private boolean inHeight(int y) {
        return y > center.getBlockY() && y <= center.getBlockY() + 20;
    }

    boolean contains(Location at) {
        return at.getWorld() == center.getWorld() && inHeight(at.getBlockY())
                && inRectangle(at.getBlockX(), at.getBlockZ());
    }

    boolean contains(Block block) {
        return block.getWorld() == center.getWorld() && inHeight(block.getY())
                && inRectangle(block.getX(), block.getZ());
    }

    boolean within(Location at, int radius) {
        return at.getWorld() == center.getWorld() && center.distanceSquared(at) <= radius * radius;
    }
}
