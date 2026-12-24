package klism.dev.soulsnatchengine;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.event.player.PlayerRespawnEvent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

final class Blessings implements Listener {
    private final LogoutBodies bodies;

    Blessings(LogoutBodies bodies) {
        this.bodies = bodies;
    }

    private static final String ID = "certificate_of_blessing";
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "blessing");
    private static final String ACTIVE = "active";
    private static final Component LABEL = Component.text("BLESSED", NamedTextColor.WHITE, TextDecoration.BOLD)
            .decoration(TextDecoration.ITALIC, false);

    private static final NamespacedKey SAVED = new NamespacedKey("soulsnatch-engine", "saved_items");

    static ItemStack certificate() {
        ItemStack item = ItemStack.of(Material.LIGHT_GRAY_DYE);
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, ID);
            meta.itemName(Component.text("Certificate of Blessing", NamedTextColor.GOLD, TextDecoration.BOLD));
            meta.lore(List.of(
                    Component.text("Click on gear with this in your", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("inventory. Only works once!", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("\"In nomine Patris...\"", NamedTextColor.DARK_GRAY, TextDecoration.ITALIC)));
        });
        return Artifacts.mark(item);
    }

    static boolean certificate(ItemStack item) {
        return ID.equals(state(item));
    }

    private static String state(ItemStack item) {
        return item == null || item.isEmpty() ? null :
                item.getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
    }

    static boolean active(ItemStack item) {
        return ACTIVE.equals(state(item));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void apply(InventoryClickEvent event) {
        if (event.getClick() != ClickType.LEFT || !(event.getWhoClicked() instanceof Player player)
                || !(event.getClickedInventory() instanceof PlayerInventory)
                || !ID.equals(state(event.getCursor()))) return;
        ItemStack gear = event.getCurrentItem();
        if (gear == null || gear.getAmount() != 1 || gear.getType().getMaxDurability() <= 0) return;
        event.setCancelled(true);
        if (state(gear) != null) {
            player.sendMessage("Gear can only be protected once!");
            return;
        }
        gear.editMeta(meta -> {
            var lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<Component>();
            lore.add(LABEL);
            meta.lore(lore);
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, ACTIVE);
        });
        event.setCurrentItem(gear);
        ItemStack cursor = event.getCursor().clone();
        cursor.subtract();
        event.getView().setCursor(cursor);
        var at = player.getLocation().add(0, 1, 0);
        player.getWorld().playSound(at, Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1, 1);
        player.getWorld().spawnParticle(Particle.POOF, at, 16, .3, .4, .3, .03);
    }

    private static void spend(ItemStack gear) {
        gear.editMeta(meta -> {
            var lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<Component>();
            int index = lore.lastIndexOf(LABEL);
            Component spent = LABEL.color(NamedTextColor.GRAY).decorate(TextDecoration.STRIKETHROUGH);
            if (index < 0) lore.add(spent);
            else lore.set(index, spent);
            meta.lore(lore);
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, "spent");
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void death(PlayerDeathEvent event) {
        if (event.getKeepInventory() && !bodies.replayingDeath(event.getPlayer())) return;
        List<String> saved = new ArrayList<>();
        for (ItemStack item : event.getPlayer().getInventory().getContents()) {
            if (!active(item)) continue;
            event.getDrops().remove(item);
            spend(item);
            saved.add(GsonComponentSerializer.gson().serialize(item.effectiveName()));
            if (!event.getKeepInventory()) event.getItemsToKeep().add(item.clone());
        }
        if (!saved.isEmpty()) event.getPlayer().getPersistentDataContainer()
                .set(SAVED, PersistentDataType.LIST.strings(), saved);
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        var data = player.getPersistentDataContainer();
        var saved = data.get(SAVED, PersistentDataType.LIST.strings());
        if (saved == null) return;
        data.remove(SAVED);
        for (String name : saved) {
            player.sendMessage(Component.text("Your ", NamedTextColor.GRAY)
                    .append(GsonComponentSerializer.gson().deserialize(name).color(NamedTextColor.GRAY))
                    .append(Component.text(" was saved by blessing.")));
        }
    }
}
