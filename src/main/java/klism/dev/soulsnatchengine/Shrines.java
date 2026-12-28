package klism.dev.soulsnatchengine;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import static klism.dev.soulsnatchengine.ShrineMessages.*;
import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.DARK_RED;

final class Shrines implements Listener {
    final Map<String, Location> sites = new LinkedHashMap<>();
    private final SoulStore store;
    private final Artifacts artifacts;
    private Active active;

    private static final class Active {
        final Location at;
        final ShrineEffects effects;
        final ShrineSetup.Recipe recipe;
        final List<String> contributors;
        final Map<String, Integer> reservation;
        int remaining = 60 * 60 * 20;
        String initiator;
        Component timer;

        Active(Location at, ShrineSetup.Recipe recipe, Map<String, Integer> reservation) {
            this.at = at;
            this.effects = new ShrineEffects(at);
            this.recipe = recipe;
            this.reservation = reservation;
            contributors = new ArrayList<>(Collections.nCopies(recipe.ingredients().size(), ""));
        }

        void display() {
            if (at.isChunkLoaded()) effects.ingredients(recipe.ingredients(), contributors);
        }

        String snapshot() {
            var data = new YamlConfiguration();
            data.set("at", at);
            data.set("ingredients", ShrineSetup.encode(recipe.ingredients()));
            data.set("rewards", ShrineSetup.encode(recipe.rewards()));
            data.set("contributors", contributors);
            data.set("remaining", remaining);
            data.set("initiator", initiator);
            data.set("reservation", reservation);
            return data.saveToString();
        }

        static Active restore(String state) {
            var data = new YamlConfiguration();
            try {
                data.loadFromString(state);
            } catch (InvalidConfigurationException error) {
                throw new IllegalStateException("Invalid saved shrine", error);
            }
            var recipe = new ShrineSetup.Recipe(ShrineSetup.decode(data.getString("ingredients")),
                    ShrineSetup.decode(data.getString("rewards")));
            Map<String, Integer> reserved = new HashMap<>();
            var section = data.getConfigurationSection("reservation");
            if (section != null) {
                for (String id : section.getKeys(false)) reserved.put(id, section.getInt(id));
            }
            reserved.remove("drill"); // Legacy reservations predate craftable Drills.
            Active event = new Active(Objects.requireNonNull(data.getLocation("at")), recipe, reserved);
            event.contributors.clear();
            event.contributors.addAll(data.getStringList("contributors"));
            event.remaining = data.getInt("remaining");
            event.initiator = data.getString("initiator");
            return event;
        }
    }

    Shrines(SoulStore store, Artifacts artifacts) {
        this.store = store;
        this.artifacts = artifacts;
        String state = store.shrineState();
        if (state != null) {
            active = Active.restore(state);
            artifacts.reserve(active.reservation);
            active.display();
        }
    }

    private static <T> T choose(List<T> choices) {
        return choices.isEmpty() ? null : choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
    }

    void start(CommandSender sender, String id, String name, Map<String, ShrineSetup.Recipe> recipes) {
        if (active != null) {
            sender.sendMessage(text("Another shrine is running!", DARK_RED));
            return;
        }
        Location at = id == null ? choose(sites.values().stream().filter(Objects::nonNull)
                .filter(site -> site.getBlock().getType() == Material.CRAFTING_TABLE).toList()) : sites.get(id);
        if (at == null || at.getBlock().getType() != Material.CRAFTING_TABLE) {
            sender.sendMessage(text("No matching shrine table. Use /shrine setup <id>.", DARK_RED));
            return;
        }
        ShrineSetup.Recipe recipe = name == null ? choose(recipes.values().stream()
                .filter(ShrineSetup.Recipe::complete)
                .filter(r -> artifacts.canReserve(artifacts.requiredStock(r.rewards()))).toList()) : recipes.get(name);
        if (recipe == null || !recipe.complete()) {
            sender.sendMessage(text("No eligible recipe with both ingredients and rewards.", DARK_RED));
            return;
        }
        Map<String, Integer> reserved = name == null ? artifacts.requiredStock(recipe.rewards()) : Map.of();
        Active event = new Active(at, recipe, reserved);
        store.saveShrine(event.snapshot());
        active = event;
        artifacts.reserve(reserved);
        event.display();
        Announcements.broadcast(opened(at));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void contribute(PlayerInteractEvent interaction) {
        Active event = active;
        if (event == null || interaction.getAction() != Action.RIGHT_CLICK_BLOCK
                || !event.at.equals(interaction.getClickedBlock().getLocation())) return;
        interaction.setCancelled(true);
        Player player = interaction.getPlayer();
        if (event.initiator != null || interaction.getHand() != EquipmentSlot.HAND
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;

        ItemStack offered = player.getInventory().getItemInMainHand();
        boolean insufficient = false;
        List<ItemStack> ingredients = event.recipe.ingredients();
        for (int i = 0; i < ingredients.size(); i++) {
            ItemStack required = ingredients.get(i);
            if (!event.contributors.get(i).isEmpty() || required.getType() != offered.getType()) continue;
            if (offered.getAmount() < required.getAmount()) {
                insufficient = true;
                continue;
            }
            event.contributors.set(i, player.getName());
            boolean ready = !event.contributors.contains("");
            int previous = event.remaining;
            if (ready) {
                event.initiator = player.getName();
                event.remaining = 120 * 20;
            }
            try {
                store.saveShrine(event.snapshot());
            } catch (IllegalStateException error) {
                event.contributors.set(i, "");
                event.initiator = null;
                event.remaining = previous;
                throw error;
            }
            int left = offered.getAmount() - required.getAmount();
            player.getInventory().setItemInMainHand(left == 0 ? ItemStack.empty() : offered.asQuantity(left));
            event.display();
            if (ready) {
                event.effects.sound();
                event.at.getWorld().setStorm(true);
                event.at.getWorld().setThundering(true);
                Announcements.broadcast(initiating(event.initiator, event.at));
            }
            return;
        }
        player.sendMessage(text(insufficient ? "You don't have enough of this" : "Invalid ingredient", DARK_RED));
    }

    boolean nearRitual(Player player) {
        return active != null && active.initiator != null && active.effects.nearby(player);
    }

    Component distance(Player player) {
        if (active == null || !player.getWorld().equals(active.at.getWorld())) return null;
        long meters = Math.round(player.getLocation().toBlockLocation().distance(active.at.toBlockLocation()));
        return text("SHRINE " + meters + "m", net.kyori.adventure.text.format.NamedTextColor.YELLOW);
    }

    Component timer(Player player) {
        if (!nearRitual(player)) return null;
        if (active.timer == null) active.timer = ShrineMessages.timer(active.remaining);
        return active.timer;
    }

    void showStatus(CommandSender sender) {
        sender.sendMessage(text("The ").append(TITLE).append(text(" is available at "))
                .append(coordinates(active.at)).append(text("!")));
        if (active.initiator != null) {
            sender.sendMessage(text("The ").append(TITLE).append(text(" will drop the reward in "
                    + Math.ceilDiv(active.remaining, 20) + "s!")));
        }
    }

    boolean running() {
        return active != null;
    }

    void tick() {
        Active event = active;
        if (event == null) return;
        if (event.remaining > 0) event.remaining--;
        if (event.remaining == 0) {
            boolean crafted = event.initiator != null;
            if (crafted) event.at.getChunk().load();
            artifacts.finishReservation(event.reservation, crafted);
            active = null;
            event.effects.remove();
            if (!crafted) {
                Announcements.broadcast(EXPIRED);
                return;
            }
            ShrineChest.place(event.at.getBlock(), event.recipe.rewards());
            Set<ItemStack> announced = new HashSet<>();
            for (ItemStack reward : event.recipe.rewards()) {
                if (announced.add(reward.asOne())) Announcements.broadcast(available(reward, event.at));
            }
            return;
        }
        if (event.remaining % 200 == 0) store.saveShrine(event.snapshot());
        if (event.remaining % 10 == 0 && !event.effects.visible()) event.display();
        if (event.initiator == null) {
            if (event.remaining == 5 * 60 * 20) Announcements.broadcast(EXPIRING);
            return;
        }
        event.timer = null;
        switch (event.remaining) {
            case 60 * 20, 30 * 20, 15 * 20, 5 * 20 -> Announcements.broadcast(warning(event.remaining / 20));
        }
        if (event.remaining % 4 == 0 && event.at.isChunkLoaded()) event.effects.ash();
    }

    void close() {
        if (active == null) return;
        store.saveShrine(active.snapshot());
        active.effects.remove();
    }

    @EventHandler(ignoreCancelled = true)
    public void unload(ChunkUnloadEvent event) {
        if (active != null && active.at.isChunkLoaded() && active.at.getChunk().equals(event.getChunk())) {
            active.effects.remove();
        }
    }

    private boolean protectedShrine(Block block) {
        if (ShrineChest.isReward(block)) return true;
        if (block.getType() != Material.CRAFTING_TABLE) return false;
        Location at = block.getLocation();
        return sites.containsValue(at) || active != null && active.at.equals(at);
    }

    @EventHandler
    public void damage(BlockDamageEvent event) {
        if (!protectedShrine(event.getBlock())) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage(text("This is a shrine", DARK_RED));
    }

    @EventHandler
    public void mine(BlockBreakEvent event) {
        if (!protectedShrine(event.getBlock())) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage(text("This is a shrine", DARK_RED));
    }

    @EventHandler(ignoreCancelled = true)
    public void explode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::protectedShrine);
    }

    @EventHandler(ignoreCancelled = true)
    public void explode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::protectedShrine);
    }

    @EventHandler(ignoreCancelled = true)
    public void burn(BlockBurnEvent event) {
        if (protectedShrine(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void change(EntityChangeBlockEvent event) {
        if (protectedShrine(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void extend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::protectedShrine)) event.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void retract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::protectedShrine)) event.setCancelled(true);
    }
}
