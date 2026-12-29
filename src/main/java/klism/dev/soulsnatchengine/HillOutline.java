package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.joml.Matrix4f;

final class HillOutline implements Listener {
    private final Map<Long, List<BlockDisplay>> segments = new HashMap<>();
    private HillArea area;

    void show(HillArea area) {
        this.area = area;
        for (Chunk chunk : area.center().getWorld().getLoadedChunks()) draw(chunk);
    }

    void clear() {
        area = null;
        segments.values().forEach(list -> list.forEach(BlockDisplay::remove));
        segments.clear();
    }

    @EventHandler
    public void load(ChunkLoadEvent event) {
        if (area != null) draw(event.getChunk());
    }

    @EventHandler
    public void unload(ChunkUnloadEvent event) {
        if (area == null || event.getWorld() != area.center().getWorld()) return;
        var list = segments.remove(event.getChunk().getChunkKey());
        if (list != null) list.forEach(BlockDisplay::remove);
    }

    // Split each edge at chunk boundaries so the outline never needs a chunk ticket.
    private void draw(Chunk chunk) {
        if (chunk.getWorld() != area.center().getWorld() || segments.containsKey(chunk.getChunkKey())) return;
        int x = chunk.getX() << 4;
        int z = chunk.getZ() << 4;
        int left = Math.max(x, area.minX()), right = Math.min(x + 15, area.maxX());
        int near = Math.max(z, area.minZ()), far = Math.min(z + 15, area.maxZ());
        if (left > right || near > far) return;
        if (near == area.minZ()) strip(chunk, left, near, right - left + 1, 0.08f);
        if (far == area.maxZ()) strip(chunk, left, far + 0.92, right - left + 1, 0.08f);
        if (left == area.minX()) strip(chunk, left, near, 0.08f, far - near + 1);
        if (right == area.maxX()) strip(chunk, right + 0.92, near, 0.08f, far - near + 1);
    }

    private void strip(Chunk chunk, double x, double z, float width, float depth) {
        var at = new Location(chunk.getWorld(), x, area.center().getBlockY() + 1.01, z);
        var display = chunk.getWorld().spawn(at, BlockDisplay.class, entity -> {
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setBlock(Material.RED_CONCRETE.createBlockData());
            entity.setTransformationMatrix(new Matrix4f().scaling(width, 0.04f, depth));
            entity.setGlowColorOverride(Color.fromRGB(0xAA0000));
            entity.setGlowing(true);
            entity.setViewRange(2.25f);
        });
        segments.computeIfAbsent(chunk.getChunkKey(), key -> new ArrayList<>()).add(display);
    }
}
