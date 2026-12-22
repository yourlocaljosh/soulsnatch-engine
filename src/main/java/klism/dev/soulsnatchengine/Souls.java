package klism.dev.soulsnatchengine;

import java.util.*;
import klism.dev.soulsnatchengine.SoulStore.Account;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.*;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Souls implements Listener, CommandExecutor {
    static final Component SNATCH = text("SOULSNATCH!", DARK_PURPLE, TextDecoration.BOLD);
    private final SoulStore store;
    private final Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
    private final Objective sidebar = board.registerNewObjective("touls", Criteria.DUMMY, text("TOULS", AQUA));
    private List<Account> ranks = List.of();
    private CombatTags tags;

    Souls(SoulStore store) {
        this.store = store;
        sidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        sidebar.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.blank());
    }

    void start(CombatTags tags) {
        this.tags = tags;
        regenerate();
        refresh();
        Bukkit.getOnlinePlayers().forEach(this::connect);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void join(PlayerJoinEvent event) {
        connect(event.getPlayer());
    }

    private void connect(Player player) {
        Account a = store.players.computeIfAbsent(player.getUniqueId(), id -> new Account(id, player.getName()));
        a.name = player.getName();
        store.save(List.of(a), null);
        player.setScoreboard(board);
        refresh();
        reward(a);
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(SoulsnatchEngine.getPlugin(SoulsnatchEngine.class),
                () -> reward(store.players.get(player.getUniqueId())));
    }

    int balance(UUID id) {
        Account a = store.players.get(id);
        return a == null ? 10 : a.souls;
    }

    private void refresh() {
        ranks = store.players.values().stream()
                .sorted(Comparator.comparingInt((Account a) -> a.souls).reversed()
                        .thenComparing(a -> a.name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(a -> a.id)).toList();
        for (int i = 0; i < Math.min(5, ranks.size()); i++) {
            Account a = ranks.get(i);
            Score row = sidebar.getScore("rank" + i);
            row.setScore(5 - i);
            row.customName(text((i + 1) + ". " + a.name + "  " + a.souls, i < 3 ? AQUA : GRAY));
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            String name = player.getName();
            Team team = board.getTeam(name);
            if (team == null) team = board.registerNewTeam(name);
            team.addEntry(name);
            team.suffix(text(" | " + balance(player.getUniqueId()) + " Souls", AQUA));
            tags.show(player);
        }
    }

    void regenerate() {
        long now = System.currentTimeMillis();
        List<Account> due = store.players.values().stream()
                .filter(a -> a.souls == 0 && a.restoreAt > 0 && a.restoreAt <= now).toList();
        if (due.isEmpty()) return;
        for (Account a : due) {
            a.souls = 10;
            a.restoreAt = 0;
        }
        store.save(due, null);
        refresh();
    }

    static UUID killer(DamageSource source, LivingEntity victim, UUID last) {
        if (source.getCausingEntity() instanceof Player player && !player.equals(victim)) {
            return player.getUniqueId();
        }
        if (last != null) return last;
        Player credited = victim.getKiller();
        return credited == null ? null : credited.getUniqueId();
    }

    Component bodyDeath(UUID owner, UUID killer, DamageSource source) {
        Account victim = store.players.get(owner);
        Account winner = store.players.get(killer);
        if (victim == null || winner == null || victim == winner) return death(owner, killer, null);
        String key = source.getDamageType().getTranslationKey();
        if (!key.startsWith("death.attack.")) key = "death.attack." + key;
        if (!(source.getCausingEntity() instanceof Player)) key += ".player";
        Component message = Component.translatable(key, text(victim.name), text(winner.name))
                .fallback("%1$s died while fighting %2$s");
        return death(owner, killer, message);
    }

    Component death(UUID owner, UUID killer, Component original) {
        regenerate();
        Account victim = store.players.get(owner);
        Account winner = store.players.get(killer);
        if (victim == null) return original;
        victim.deaths++;
        if (winner == null || winner == victim) {
            store.save(List.of(victim), null);
            return original;
        }
        winner.kills++;
        int loss = victim.souls < 5 ? 0 : Math.max(5, Math.ceilDiv(victim.souls, 2));
        boolean snatch = loss > 0 && topThree().contains(victim);
        int bonus = snatch ? Math.ceilDiv(loss, 10) : 0;
        victim.souls -= loss;
        victim.lost += loss;
        if (loss > 0 && victim.souls == 0) victim.restoreAt = System.currentTimeMillis() + 3_600_000L;
        winner.souls += loss + bonus;
        winner.gained += loss + bonus;
        if (winner.souls > 0) winner.restoreAt = 0;
        if (snatch) winner.rewardDue = true;
        store.save(List.of(victim, winner), new SoulStore.Kill(victim.name, winner.name, loss, snatch));
        if (snatch) reward(winner);
        refresh();
        return announcement(original, victim, winner, loss, bonus);
    }

    private List<Account> topThree() {
        return ranks.subList(0, Math.min(3, ranks.size()));
    }

    private Component announcement(Component original, Account victim, Account winner, int loss, int bonus) {
        if (original == null || loss == 0) return original;
        Component minus = text(" (-" + loss + ")", AQUA);
        Component plus = text(" (+" + loss + ")", AQUA);
        if (bonus > 0) plus = plus.append(text(" (+" + bonus + " Bonus)", GREEN));
        Component result;
        if (original instanceof TranslatableComponent translated && !translated.arguments().isEmpty()) {
            List<Component> args = new ArrayList<>();
            translated.arguments().forEach(arg -> args.add(arg.asComponent()));
            args.set(0, args.getFirst().append(minus));
            if (args.size() > 1 && net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                    .plainText().serialize(args.get(1)).contains(winner.name)) {
                args.set(1, args.get(1).append(plus));
                result = translated.arguments(args);
            } else {
                result = translated.arguments(args).append(text(" while fighting " + winner.name)).append(plus);
            }
        } else {
            result = original.replaceText(b -> b.matchLiteral(victim.name).once().replacement(text(victim.name).append(minus)));
            Component credit = text(winner.name).append(plus);
            Component replaced = result.replaceText(b -> b.matchLiteral(winner.name).once().replacement(credit));
            result = replaced.equals(result) ? result.append(text(" while fighting ")).append(credit) : replaced;
        }
        return bonus == 0 ? result : Component.empty().append(SNATCH).appendSpace().append(result);
    }

    private void reward(Account a) {
        if (a == null || !a.rewardDue) return;
        Player player = Bukkit.getPlayer(a.id);
        if (player == null || player.isDead()) return;
        a.rewardDue = false;
        store.save(List.of(a), null);
        tags.tag(player, 300);
        player.setHealth(player.getAttribute(Attribute.MAX_HEALTH).getValue());
        player.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 1200, 0));
        player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 36000, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 36000, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 36000, 0));
        player.sendMessage(Component.empty().append(text("SOULSNATCH:", DARK_PURPLE, TextDecoration.BOLD))
                .append(text("\n Glowing for 60s\n Healed to Full Health\n 300s Combat Tag"
                        + "\n Strength II (30:00)\n Speed II (30:00)\n Fire Resistance (30:00)", WHITE)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        regenerate();
        switch (command.getName()) {
            case "touls" -> {
                sender.sendMessage(text("TOULS", AQUA, TextDecoration.BOLD));
                for (int i = 0; i < Math.min(10, ranks.size()); i++) {
                    Account a = ranks.get(i);
                    String line = (i + 1) + ". " + a.name + " - " + a.souls;
                    sender.sendMessage(i < 3 ? text(line, RED, TextDecoration.BOLD) : text(line, WHITE));
                }
            }
            case "logtouls" -> {
                List<Account> leaders = topThree();
                if (leaders.isEmpty()) {
                    sender.sendMessage("No Touls to record.");
                    return true;
                }
                leaders.forEach(a -> a.daily++);
                store.save(leaders, null);
                sender.sendMessage("Daily Touls recorded for " + String.join(", ",
                        leaders.stream().map(a -> a.name).toList()));
            }
            case "soulstats" -> {
                if (args.length != 1) return false;
                Account a = ranks.stream().filter(p -> p.name.equalsIgnoreCase(args[0])).findFirst().orElse(null);
                if (a == null) {
                    sender.sendMessage(text("Unknown player.", RED));
                    return true;
                }
                sender.sendMessage(Component.empty().append(text(a.name + " Soul Statistics", AQUA))
                        .append(text("\nLifetime Souls Gained: " + a.gained + "\nLifetime Souls Lost: " + a.lost
                                + "\nSouls: " + a.souls + "\nDaily Touls: " + a.daily
                                + "\nKills: " + a.kills + "\nDeaths: " + a.deaths)));
            }
            default -> { return false; }
        }
        return true;
    }
}
