package klism.dev.soulsnatchengine;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.GREEN;

final class NetheriteScrap implements Listener {
    private static final int XP_COST = 550;
    private static final int DISPLAY_LEVELS = 20;
    private final SoulsnatchEngine plugin;
    private final Kits kits;
    private final Map<UUID, Integer> confirmations = new HashMap<>();

    NetheriteScrap(SoulsnatchEngine plugin, Kits kits) {
        this.plugin = plugin;
        this.kits = kits;
    }

    @EventHandler
    public void click(PlayerInteractEvent event) {
        if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY) return;
        if (!event.getAction().isRightClick() || event.getMaterial() != Material.NETHERITE_SCRAP) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        var inventory = player.getInventory();
        EquipmentSlot hand = event.getHand();
        if (hand == null || (hand == EquipmentSlot.OFF_HAND
                && inventory.getItemInMainHand().getType() == Material.NETHERITE_SCRAP)) return;
        ItemStack scrap = inventory.getItem(hand);
        if (scrap.getType() != Material.NETHERITE_SCRAP) return;
        int now = Bukkit.getCurrentTick();
        Integer first = confirmations.get(player.getUniqueId());
        if (first == null || now - first > 100) {
            confirmations.put(player.getUniqueId(), now);
            player.sendMessage(text("Right-click again to reset /kit grind cooldown", GREEN));
        } else if (now != first) {
            confirmations.remove(player.getUniqueId());
            inventory.setItem(hand, scrap.getAmount() == 1 ? null : scrap.clone().subtract());
            kits.resetGrind(player);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        confirmations.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void prepare(PrepareAnvilEvent event) {
        var inventory = event.getInventory();
        ItemStack gear = inventory.getFirstItem();
        ItemStack scrap = inventory.getSecondItem();
        if (gear == null || gear.getAmount() != 1 || scrap == null || scrap.getType() != Material.NETHERITE_SCRAP) return;
        ItemStack result = UrnRewards.upgrade(gear);
        if (result == null) return;
        event.setResult(result);
        var view = event.getView();
        view.setRepairItemCountCost(1);
        view.setRepairCost(DISPLAY_LEVELS);
        // The vanilla invalid-combination branch overwrites the cost after this event.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (view.getPlayer().getOpenInventory() != view || !result.equals(inventory.getResult())) return;
            view.setRepairItemCountCost(1);
            view.setRepairCost(DISPLAY_LEVELS);
        });
    }

    // Vanilla deducts levels, whose point value depends on the starting level.
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGHEST, ignoreCancelled = true)
    public void take(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (event.getRawSlot() != 2 || !(event.getInventory() instanceof org.bukkit.inventory.AnvilInventory anvil)
                || !(event.getWhoClicked() instanceof Player player)) return;
        ItemStack scrap = anvil.getSecondItem();
        ItemStack gear = anvil.getFirstItem();
        if (scrap == null || scrap.getType() != Material.NETHERITE_SCRAP || gear == null || gear.getAmount() != 1) return;
        event.setCancelled(true);
        ItemStack result = UrnRewards.upgrade(gear);
        if (result == null || !result.equals(event.getCurrentItem())) return;
        boolean creative = player.getGameMode() == org.bukkit.GameMode.CREATIVE;
        int xp = player.calculateTotalExperiencePoints();
        if (!creative && xp < XP_COST) return;
        int slot = switch (event.getClick()) {
            case SHIFT_LEFT, SHIFT_RIGHT -> player.getInventory().firstEmpty();
            case NUMBER_KEY -> event.getHotbarButton();
            case SWAP_OFFHAND -> 40;
            case LEFT, RIGHT -> -2;
            default -> -1;
        };
        if (slot == -1 || (slot == -2 ? !event.getCursor().isEmpty() : player.getInventory().getItem(slot) != null)) return;
        anvil.setFirstItem(null);
        anvil.setSecondItem(scrap.getAmount() == 1 ? null : scrap.clone().subtract());
        anvil.setResult(null);
        if (!creative) player.setExperienceLevelAndProgress(xp - XP_COST);
        if (slot == -2) player.setItemOnCursor(result);
        else player.getInventory().setItem(slot, result);
        player.playSound(player.getLocation(), org.bukkit.Sound.BLOCK_ANVIL_USE, 1, 1);
    }
}
