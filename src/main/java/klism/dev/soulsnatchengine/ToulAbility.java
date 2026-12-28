package klism.dev.soulsnatchengine;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import klism.dev.soulsnatchengine.SoulStore.Account;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.persistence.PersistentDataType.*;

final class ToulAbility implements Listener {
    private static final NamespacedKey BELL = new NamespacedKey("soulsnatch-engine", "toul_bell");
    private static final NamespacedKey TERM = new NamespacedKey("soulsnatch-engine", "toul_term");
    private static final NamespacedKey KIT = new NamespacedKey("soulsnatch-engine", "kit_toul");
    private static final String TITLE = "For Whom the Bell Touls";
    static final AbilityCooldown COOLDOWN = new AbilityCooldown(BELL, TITLE, Duration.ofMinutes(5));
    private static final Component TOUL = text("TOUL", DARK_AQUA, BOLD);
    private static final Component NOTICE = text("YOU ARE NOW A", WHITE)
            .append(text(" a", DARK_AQUA, BOLD, OBFUSCATED)).append(TOUL)
            .append(text("a", DARK_AQUA, BOLD, OBFUSCATED))
            .append(text("\n- Grant ")).append(text("SOULSNATCH", DARK_PURPLE, BOLD))
            .append(text(" to killer upon death\n - ")).append(text(TITLE, YELLOW, BOLD))
            .append(text(" Ability"));
    private final SoulsnatchEngine plugin;
    private final File file;
    private final YamlConfiguration terms;
    private List<Account> leaders;

    ToulAbility(SoulsnatchEngine plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "toul-terms.yml");
        terms = YamlConfiguration.loadConfiguration(file);
    }

    // Keep a promotion ID even for offline leaders who lose and regain a spot between logins.
    void update(List<Account> next) {
        if (leaders != null && leaders.equals(next)) return;
        var previous = leaders;
        leaders = next;
        var removed = previous == null ? List.<Account>of()
                : previous.stream().filter(a -> !next.contains(a)).toList();
        for (String key : terms.getKeys(false)) {
            if (next.stream().noneMatch(a -> key.equals(a.id.toString()))) terms.set(key, null);
        }
        for (Account a : removed) {
            Player player = Bukkit.getPlayer(a.id);
            if (player != null) sync(player);
        }
        var displaced = removed.iterator();
        for (Account a : next) {
            if (terms.contains(a.id.toString())) continue;
            terms.set(a.id.toString(), UUID.randomUUID().toString());
            if (previous == null) continue;
            Component name = text(a.name, DARK_RED);
            Announcements.broadcast(displaced.hasNext()
                    ? name.append(text(" has taken ", WHITE)).append(text(displaced.next().name, DARK_RED))
                        .append(text("'s ", WHITE)).append(TOUL).append(text(" spot", WHITE))
                    : name.append(text(" has become a ", WHITE)).append(TOUL));
            Player player = Bukkit.getPlayer(a.id);
            if (player != null) sync(player);
        }
        try {
            terms.save(file);
        } catch (IOException error) {
            plugin.getLogger().severe("Cannot save TOUL promotions: " + error);
        }
    }

    static boolean isBell(ItemStack item) {
        return item != null && item.getType() == Material.STRUCTURE_VOID
                && item.getPersistentDataContainer().has(BELL, BOOLEAN);
    }

    private static void give(Player player, int slot) {
        ItemStack item = ItemStack.of(Material.STRUCTURE_VOID);
        item.editMeta(meta -> {
            meta.itemName(text(TITLE, YELLOW, BOLD));
            meta.lore(List.of(text("Would you win? 5 min cooldown", GRAY).decoration(ITALIC, false)));
            meta.setMaxStackSize(1);
            meta.getPersistentDataContainer().set(BELL, BOOLEAN, true);
        });
        player.getInventory().setItem(slot, Artifacts.markActive(item));
    }

    private String term(Player player) {
        return terms.getString(player.getUniqueId().toString());
    }

    void restoreMissingBells() {
        if (leaders == null) return;
        for (Account leader : leaders) {
            Player player = Bukkit.getPlayer(leader.id);
            if (player != null && !player.isDead()) sync(player);
        }
    }

    void sync(Player player) {
        String current = term(player);
        var data = player.getPersistentDataContainer();
        var inventory = player.getInventory();
        boolean fresh = !Objects.equals(current, data.get(TERM, STRING));
        boolean keep = current != null && !fresh;
        boolean found = isBell(player.getItemOnCursor());
        if (XvbfBlade.savedBell(player, keep)) found = true;
        if (found && !keep) player.setItemOnCursor(null);
        for (int i = 0; i < inventory.getSize(); i++) {
            ItemStack item = inventory.getItem(i);
            if (!isBell(item)) continue;
            if (!keep || found) inventory.setItem(i, null);
            else if (!Artifacts.isActive(item)) inventory.setItem(i, Artifacts.markActive(item));
            else {
                // Bells are outside the regular artifact template refresh.
                var lore = item.lore();
                var updated = lore == null ? new ArrayList<Component>() : new ArrayList<>(lore);
                boolean changed = updated.removeIf(line -> line instanceof TextComponent text && text.content().equals("ACTIVE"));
                if (changed || !item.getItemMeta().isUnbreakable()) {
                    item.editMeta(meta -> meta.setUnbreakable(true));
                    item.lore(updated);
                    inventory.setItem(i, item);
                }
            }
            found = true;
        }
        if (!keep) {
            data.remove(KIT);
            data.remove(TERM);
        }
        if (current == null || player.isDead()) return;
        if (fresh) {
            data.set(TERM, STRING, current);
            player.sendMessage(NOTICE);
        } else if (found || available(player)) return;
        int slot = inventory.firstEmpty();
        if (slot >= 0) give(player, slot);
        else if (fresh) {
            data.set(KIT, LONG, 0L);
            player.sendMessage(text("Use \"/kit toul\" to claim your TOUL ability!", WHITE));
        }
    }

    boolean available(Player player) {
        var data = player.getPersistentDataContainer();
        String current = term(player);
        return current != null && current.equals(data.get(TERM, STRING))
                && data.getOrDefault(KIT, LONG, Long.MAX_VALUE) <= System.currentTimeMillis();
    }

    void claim(Player player) {
        if (!available(player) || player.isDead()) {
            player.sendMessage(text("The Toul kit is unavailable.", RED));
            return;
        }
        int slot = player.getInventory().firstEmpty();
        if (slot < 0) {
            player.sendMessage(text("Free an inventory slot before claiming your TOUL ability.", RED));
            return;
        }
        give(player, slot);
        player.getPersistentDataContainer().set(KIT, LONG,
                System.currentTimeMillis() + Duration.ofHours(99_999_999).toMillis());
        player.sendMessage(text("Claimed Toul kit.", GREEN));
    }

    @EventHandler
    public void place(BlockPlaceEvent event) {
        if (isBell(event.getItemInHand())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void swap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (!player.isSneaking() || !isBell(event.getOffHandItem())) return;
        event.setCancelled(true);
        if (term(player) == null || !COOLDOWN.start(player)) return;
        player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 3600, 3));
        player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 100, 0));
        Location origin = player.getLocation();
        ring(player, origin);
        for (Player nearby : player.getWorld().getPlayers()) {
            if (!nearby.equals(player)) ring(nearby, origin);
        }
    }

    private static void ring(Player target, Location origin) {
        if (target.getLocation().distanceSquared(origin) > 32 * 32) return;
        target.playSound(origin, Sound.BLOCK_BELL_USE, 2f, 1f);
        target.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0));
    }

    @EventHandler
    public void death(PlayerDeathEvent event) {
        event.getDrops().removeIf(ToulAbility::isBell);
    }

    @EventHandler
    public void drop(PlayerDropItemEvent event) {
        if (isBell(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler
    public void click(InventoryClickEvent event) {
        var inventory = event.getWhoClicked().getInventory();
        boolean swap = event.getClick() == ClickType.SWAP_OFFHAND
                ? isBell(inventory.getItemInOffHand())
                : event.getHotbarButton() >= 0 && isBell(inventory.getItem(event.getHotbarButton()));
        if (!swap && !isBell(event.getCursor()) && !isBell(event.getCurrentItem())) return;
        boolean ownShift = event.getView().getTopInventory().getType() == InventoryType.CRAFTING;
        if (!(event.getClickedInventory() instanceof PlayerInventory)
                || (event.isShiftClick() && !ownShift) || event.getAction().name().contains("BUNDLE")
                || event.getClick() == ClickType.MIDDLE || event.getClick() == ClickType.DROP
                || event.getClick() == ClickType.CONTROL_DROP) event.setCancelled(true);
    }

    @EventHandler
    public void drag(InventoryDragEvent event) {
        if (!isBell(event.getOldCursor())) return;
        for (int slot : event.getRawSlots()) {
            if (!(event.getView().getInventory(slot) instanceof PlayerInventory)) event.setCancelled(true);
        }
    }
}
