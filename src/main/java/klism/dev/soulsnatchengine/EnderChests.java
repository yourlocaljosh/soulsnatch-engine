package klism.dev.soulsnatchengine;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.block.EnderChest;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

final class EnderChests implements Listener {
    private final SoulsnatchEngine plugin;
    private final NamespacedKey row;
    private final Map<Player, Session> sessions = new HashMap<>();

    EnderChests(SoulsnatchEngine plugin) {
        this.plugin = plugin;
        row = new NamespacedKey(plugin, "ender_chest_row");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void open(InventoryOpenEvent event) {
        if (event.getInventory().getType() != InventoryType.ENDER_CHEST
                || !(event.getPlayer() instanceof Player player)
                || !event.getInventory().equals(player.getEnderChest())) return;
        // Paper clears the active block when the vanilla opening is cancelled.
        Location location = event.getInventory().getLocation();
        event.setCancelled(true);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline() || player.isDead() || sessions.containsKey(player)) return;
            var type = player.getOpenInventory().getType();
            if (type != InventoryType.CRAFTING && type != InventoryType.CREATIVE) return;
            Session session = new Session(player);
            if (player.openInventory(session.view) == null) return;
            sessions.put(player, session);
            if (location != null && location.isChunkLoaded()
                    && location.getBlock().getState() instanceof EnderChest chest) {
                session.lid = location;
                chest.open();
            }
        });
    }

    @EventHandler
    public void close(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        Session session = sessions.get(player);
        if (session != null && session.view.equals(event.getInventory())) {
            sessions.remove(player);
            releaseLid(session.lid);
            session.sync();
        }
    }

    private void releaseLid(Location location) {
        if (location == null || sessions.values().stream().anyMatch(s -> location.equals(s.lid))) return;
        if (location.isChunkLoaded() && location.getBlock().getState() instanceof EnderChest chest) {
            chest.close();
        }
    }

    void tick() {
        sessions.values().forEach(Session::sync);
    }

    void shutdown() {
        tick();
        for (Player player : java.util.List.copyOf(sessions.keySet())) player.closeInventory();
        // Close events may no longer be registered during plugin disable.
        for (Player player : java.util.List.copyOf(sessions.keySet())) {
            releaseLid(sessions.remove(player).lid);
        }
    }

    private final class Session {
        final Player player;
        final Inventory original;
        final Inventory view;
        Location lid;
        ItemStack[] previous;

        Session(Player player) {
            this.player = player;
            original = player.getEnderChest();
            view = Bukkit.createInventory(null, original.getSize() + 9, Component.translatable("container.enderchest"));
            ItemStack[] contents = Arrays.copyOf(original.getContents(), view.getSize());
            byte[] data = player.getPersistentDataContainer().get(row, PersistentDataType.BYTE_ARRAY);
            if (data != null) {
                ItemStack[] extra = ItemStack.deserializeItemsFromBytes(data);
                if (extra.length != 9) throw new IllegalStateException("Invalid ender chest row");
                System.arraycopy(extra, 0, contents, original.getSize(), 9);
            }
            view.setContents(contents);
            previous = snapshot();
        }

        ItemStack[] snapshot() {
            ItemStack[] items = view.getContents();
            for (int i = 0; i < items.length; i++) {
                if (items[i] != null) items[i] = items[i].clone();
            }
            return items;
        }

        // Keep vanilla storage authoritative for the original slots, including during autosaves.
        void sync() {
            ItemStack[] current = view.getContents();
            if (Arrays.equals(current, previous)) return;
            boolean changedRow = false;
            for (int i = 0; i < current.length; i++) {
                if (Objects.equals(current[i], previous[i])) continue;
                if (i < original.getSize()) original.setItem(i, current[i]);
                else changedRow = true;
            }
            if (changedRow) {
                ItemStack[] extra = Arrays.copyOfRange(current, original.getSize(), current.length);
                player.getPersistentDataContainer().set(row, PersistentDataType.BYTE_ARRAY,
                        ItemStack.serializeItemsAsBytes(extra));
            }
            previous = snapshot();
        }
    }
}
