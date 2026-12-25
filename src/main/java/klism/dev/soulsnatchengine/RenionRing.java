package klism.dev.soulsnatchengine;

import java.time.Duration;
import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;
import static net.kyori.adventure.text.format.TextDecoration.*;
import static org.bukkit.persistence.PersistentDataType.*;

final class RenionRing implements Listener {
    private static final NamespacedKey KEY = new NamespacedKey("soulsnatch-engine", "renion_ring");
    private static final NamespacedKey LEFT = new NamespacedKey("soulsnatch-engine", "ring_ticks");
    private static final int TICKS = 100;
    static final AbilityCooldown COOLDOWN = new AbilityCooldown(KEY, "Renion Ring", Duration.ofMinutes(2));
    private final Map<Player, Integer> hidden = new HashMap<>();
    private final SoulsnatchEngine plugin;
    private final Souls souls;

    RenionRing(SoulsnatchEngine plugin, Souls souls) {
        this.plugin = plugin;
        this.souls = souls;
        Bukkit.getOnlinePlayers().forEach(this::resume);
    }

    static ItemStack create() {
        ItemStack item = ItemStack.of(Material.IRON_NUGGET);
        item.editMeta(meta -> {
            meta.itemName(text("Renion Ring", DARK_GREEN, BOLD));
            meta.lore(List.of(
                    text("Grants true invisibility for 5 seconds.", GRAY).decoration(ITALIC, false),
                    text(" Become PACIFIED for 5 seconds.", GRAY).decoration(ITALIC, false),
                    text(" 2 minute cooldown.", GRAY).decoration(ITALIC, false)));
            meta.getPersistentDataContainer().set(KEY, BOOLEAN, true);
        });
        return Artifacts.mark(item);
    }

    static boolean isRing(ItemStack item) {
        return item != null && item.getType() == Material.IRON_NUGGET
                && item.getPersistentDataContainer().has(KEY, BOOLEAN);
    }

    @EventHandler
    public void use(PlayerInteractEvent event) {
        if (!event.getAction().isRightClick() || !isRing(event.getItem())) return;
        event.setCancelled(true);
        activate(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void interact(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (!isRing(player.getInventory().getItem(event.getHand()))) return;
        event.setCancelled(true);
        activate(player);
    }

    private void activate(Player player) {
        if (!COOLDOWN.start(player)) return;
        souls.pacify(player, TICKS);
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, TICKS, 0, false, false, false));
        hide(player, TICKS);
    }

    // Vanilla invisibility leaves armor, held items and glowing outlines visible.
    private void hide(Player player, int ticks) {
        hidden.put(player, ticks);
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) viewer.hidePlayer(plugin, player);
        }
    }

    private void reveal(Player player) {
        if (hidden.remove(player) == null) return;
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (!viewer.equals(player)) viewer.showPlayer(plugin, player);
        }
    }

    void tick() {
        if (hidden.isEmpty()) return;
        for (Player player : List.copyOf(hidden.keySet())) {
            if (hidden.merge(player, -1, Integer::sum) <= 0) reveal(player);
        }
    }

    private void resume(Player player) {
        var data = player.getPersistentDataContainer();
        int ticks = data.getOrDefault(LEFT, INTEGER, 0);
        data.remove(LEFT);
        if (ticks > 0 && !player.isDead()) hide(player, ticks);
    }

    @EventHandler
    public void join(PlayerJoinEvent event) {
        Player viewer = event.getPlayer();
        for (Player player : hidden.keySet()) viewer.hidePlayer(plugin, player);
        resume(viewer);
    }

    @EventHandler
    public void death(PlayerDeathEvent event) {
        reveal(event.getEntity());
    }

    private void pause(Player player) {
        Integer ticks = hidden.get(player);
        if (ticks == null) return;
        player.getPersistentDataContainer().set(LEFT, INTEGER, ticks);
        reveal(player);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        pause(event.getPlayer());
    }

    void close() {
        List.copyOf(hidden.keySet()).forEach(this::pause);
    }
}
