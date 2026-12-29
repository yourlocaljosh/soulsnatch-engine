package klism.dev.soulsnatchengine;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

final class ArtifactBlocks {
    // Protection checks for remote abilities must not trigger the held tool.
    static final class AbilityBreak extends org.bukkit.event.block.BlockBreakEvent {
        AbilityBreak(Block block, Player player) {
            super(block, player);
        }
    }

    static boolean protectedAt(Player player, Block block) {
        World world = block.getWorld();
        if (!world.getWorldBorder().isInside(block.getLocation())) return true;
        int radius = Bukkit.getSpawnRadius();
        if (radius <= 0 || player.isOp() || Bukkit.getOperators().isEmpty()
                || world != Bukkit.getWorlds().getFirst()) return false;
        Location spawn = world.getSpawnLocation();
        return Math.abs(block.getX() - spawn.getBlockX()) <= radius
                && Math.abs(block.getZ() - spawn.getBlockZ()) <= radius;
    }
}
