package klism.dev.soulsnatchengine;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.*;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class DeathBook implements CommandExecutor, Listener {
    private static final DateTimeFormatter DATE = DateTimeFormatter
            .ofPattern("MMMM d HH:mm 'ET'", Locale.US).withZone(ZoneId.of("America/New_York"));
    private final SoulsnatchEngine plugin;
    private final SoulStore store;

    DeathBook(SoulsnatchEngine plugin, SoulStore store) {
        this.plugin = plugin;
        this.store = store;
    }

    private static final class Page implements InventoryHolder {
        final int number;
        final Inventory inventory;

        Page(int number) {
            this.number = number;
            inventory = Bukkit.createInventory(this, 54, text("Book of Death - " + (number + 1)));
        }

        public Inventory getInventory() {
            return inventory;
        }
    }

    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (sender instanceof Player player) open(player, 0);
        else sender.sendMessage("Only players can open the Book of Death.");
        return true;
    }

    private void open(Player player, int number) {
        List<SoulStore.Kill> entries = store.page(number);
        Inventory inventory = new Page(number).inventory;
        for (int i = 0; i < Math.min(45, entries.size()); i++) {
            SoulStore.Kill kill = entries.get(i);
            List<Component> lore = new ArrayList<>();
            lore.add(text("Killer: " + kill.killer(), WHITE));
            lore.add(text(kill.killedAt() == 0 ? "Date unknown" : DATE.format(Instant.ofEpochMilli(kill.killedAt())), GRAY));
            lore.add(text("Souls lost: " + kill.loss(), DARK_AQUA));
            if (kill.snatch()) lore.add(Souls.SNATCH);
            ItemStack skull = ItemStack.of(Material.SKELETON_SKULL);
            skull.editMeta(meta -> {
                meta.itemName(text(kill.victim(), RED));
                meta.lore(lore.stream().map(line -> line.decoration(TextDecoration.ITALIC, false)).toList());
            });
            inventory.setItem(i, skull);
        }
        if (number > 0) inventory.setItem(45, arrow("Previous page"));
        if (entries.size() > 45) inventory.setItem(53, arrow("Next page"));
        player.openInventory(inventory);
    }

    private ItemStack arrow(String name) {
        ItemStack item = ItemStack.of(Material.ARROW);
        item.editMeta(meta -> meta.itemName(text(name, DARK_AQUA)));
        return item;
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Page page)) return;
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if ((slot != 45 && slot != 53) || page.inventory.getItem(slot) == null) return;
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && player.getOpenInventory().getTopInventory().getHolder() == page) {
                open(player, page.number + (slot == 45 ? -1 : 1));
            }
        });
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Page) event.setCancelled(true);
    }
}
