package klism.dev.soulsnatchengine;

import java.util.*;
import klism.dev.soulsnatchengine.SoulStore.Account;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.*;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.*;

import static net.kyori.adventure.text.Component.text;
import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Souls implements Listener, CommandExecutor {
    private static final int LEADERBOARD_SIZE = 10;
    private static final int TAG_DISTANCE = 64;
    private static final String LEADERBOARD_HEADING = "SOULS LEADERBOARD";
    private static final Component LEADERBOARD_TITLE = text(LEADERBOARD_HEADING, YELLOW, TextDecoration.BOLD);
    static final Component SNATCH = text("SOULSNATCH!", DARK_PURPLE, TextDecoration.BOLD);
    private final SoulStore store;
    private final Kits kits;
    private final Scoreboard board = Bukkit.getScoreboardManager().getNewScoreboard();
    private final Objective sidebar = board.registerNewObjective("touls", Criteria.DUMMY, LEADERBOARD_TITLE);
    private final Scoreboard hillBoard = Bukkit.getScoreboardManager().getNewScoreboard();
    private final List<Scoreboard> boards = List.of(board, hillBoard);
    private final Objective hillSidebar = hillBoard.registerNewObjective("koth", Criteria.DUMMY, HillCapture.TITLE);
    private final Map<UUID, HealthDisplay> displayedHealth = new HashMap<>();
    private List<Account> ranks = List.of();
    private CombatTags tags;
    final PlayerTeams teams;

    Souls(SoulStore store, Kits kits) {
        this.kits = kits;
        this.store = store;
        teams = new PlayerTeams(SoulsnatchEngine.getPlugin(SoulsnatchEngine.class).getDataFolder(), store);
        for (Scoreboard target : boards) {
            target.registerNewObjective("souls", Criteria.DUMMY, Component.empty()).setDisplaySlot(DisplaySlot.BELOW_NAME);
        }
        hillSidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        hillSidebar.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.blank());
        Score spacer = hillSidebar.getScore("space");
        spacer.customName(Component.empty());
        spacer.setScore(2);
        hillSidebar.getScore("capture").setScore(1);
        sidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        sidebar.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.blank());
    }

    void start(CombatTags tags) {
        this.tags = tags;
        refresh();
        Bukkit.getOnlinePlayers().forEach(this::connect);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void join(PlayerJoinEvent event) {
        connect(event.getPlayer());
    }

    private void connect(Player player) {
        Account a = store.players.computeIfAbsent(player.getUniqueId(), id -> {
            Account fresh = new Account(id, player.getName());
            if (!player.hasPlayedBefore()) fresh.graceTicks = GRACE;
            return fresh;
        });
        a.name = player.getName();
        if (a.resetKits == Account.RESET_ALL) kits.reset(player);
        else if (a.resetKits == Account.RESET_CHARGES) kits.resetCharges(player);
        a.resetKits = 0;
        store.save(List.of(a), null);
        player.setScoreboard(board);
        player.getAttribute(Attribute.BELOW_NAME_DISTANCE).setBaseValue(TAG_DISTANCE);
        refresh();
        kits.bells.sync(player);
        reward(a);
        for (SoulStore.Cooldown cooldown : store.activeCooldowns(a.id)) {
            long minutes = Math.ceilDiv(cooldown.until() - System.currentTimeMillis(), 60_000L);
            if (minutes > 0) player.sendMessage(notice(cooldown, minutes));
        }
    }

    @EventHandler
    public void respawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(SoulsnatchEngine.getPlugin(SoulsnatchEngine.class),
                () -> {
                    if (!player.isOnline()) return;
                    player.getAttribute(Attribute.BELOW_NAME_DISTANCE).setBaseValue(TAG_DISTANCE);
                    kits.bells.sync(player);
                    reward(store.players.get(player.getUniqueId()));
                });
    }

    int balance(UUID id) {
        Account a = store.players.get(id);
        return a == null ? 10 : a.souls;
    }

    private Component leaderboardRow(int index, boolean chat) {
        Account account = ranks.get(index);
        boolean top = index < 3;
        String prefix = chat && top ? "TOUL " : "";
        String line = (index + 1) + ". " + prefix + account.name + (chat ? " " : "  ") + account.souls;
        return text(line, top ? DARK_AQUA : GRAY).decoration(TextDecoration.BOLD, top);
    }

    private void refresh() {
        ranks = store.players.values().stream()
                .sorted(Comparator.comparingInt((Account a) -> a.souls).reversed()
                        .thenComparing(a -> a.name, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(a -> a.id)).toList();
        kits.bells.update(topThree());
        for (int i = 0; i < Math.min(LEADERBOARD_SIZE, ranks.size()); i++) {
            Score row = sidebar.getScore("rank" + i);
            row.setScore(LEADERBOARD_SIZE - i);
            row.customName(leaderboardRow(i, false));
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            syncTeam(player);
            tags.show(player);
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        displayedHealth.remove(event.getPlayer().getUniqueId());
        for (Scoreboard target : boards) removeEntry(target, event.getPlayer().getName());
    }

    void hillStatus(Component line) {
        hillSidebar.getScore("capture").customName(line);
    }

    void showHill(Player player, boolean nearby) {
        Scoreboard current = player.getScoreboard();
        if (nearby && current == board) player.setScoreboard(hillBoard);
        if (!nearby && current == hillBoard) player.setScoreboard(board);
    }

    private void removeEntry(Scoreboard board, String name) {
        Team previous = board.getEntryTeam(name);
        if (previous == null) return;
        previous.removeEntry(name);
        if (previous.getSize() == 0) previous.unregister();
    }

    void syncTeam(Player player) {
        String key = teams.scoreboardKey(player);
        for (Scoreboard target : boards) {
            Team current = target.getEntryTeam(player.getName());
            if (current != null && current.getName().equals(key)) continue;
            removeEntry(target, player.getName());
            Team team = target.getTeam(key);
            if (team == null) {
                team = target.registerNewTeam(key);
                team.setAllowFriendlyFire(false);
                team.setCanSeeFriendlyInvisibles(true);
            }
            team.addEntry(player.getName());
        }
        updateBelowName(player);
    }

    private record HealthDisplay(int total, boolean absorbing) {
        static HealthDisplay of(Player player) {
            double absorption = player.getAbsorptionAmount();
            return new HealthDisplay((int) Math.ceil(player.getHealth() + absorption), absorption > 0);
        }
    }

    private void updateBelowName(Player player) {
        updateBelowName(player, HealthDisplay.of(player));
    }

    private void updateBelowName(Player player, HealthDisplay health) {
        // The native below-name line shares the viewer-specific nametag visibility check.
        int count = balance(player.getUniqueId());
        displayedHealth.put(player.getUniqueId(), health);
        Component label = text(health.total(), health.absorbing() ? YELLOW : RED)
                .append(text(" | ", GRAY))
                .append(text(count, DARK_AQUA));
        if (invincibleTicks(player.getUniqueId()) > 0) {
            label = label.append(text(" (INVINCIBLE)", GRAY));
        }
        UUID id = player.getUniqueId();
        Component status = graceTicks(id) > 0 ? text(" NO-PVP", RED)
                : pacifiedTicks(id) > 0 ? text(" PACIFIED", GRAY) : Component.empty();
        boolean grouped = teams.grouped(id);
        if (grouped) label = label.append(status);
        var format = io.papermc.paper.scoreboard.numbers.NumberFormat.fixed(label);
        for (Scoreboard target : boards) {
            Team team = target.getEntryTeam(player.getName());
            if (!grouped && team != null && !team.suffix().equals(status)) team.suffix(status);
            Score score = target.getObjective("souls").getScore(player.getName());
            score.setScore(count);
            score.numberFormat(format);
        }
    }

    private static final int GRACE = 30 * 60 * 20;
    private static final int FORFEIT_AT = GRACE - 10 * 60 * 20;

    int graceTicks(UUID id) {
        Account a = store.players.get(id);
        return a == null ? 0 : a.graceTicks;
    }

    int pacifiedTicks(UUID id) {
        Account a = store.players.get(id);
        return a == null ? 0 : a.pacifiedTicks;
    }

    int invincibleTicks(UUID id) {
        Account a = store.players.get(id);
        return a == null ? 0 : a.invincibleTicks;
    }

    void pacify(Player player, int ticks) {
        Account a = store.players.get(player.getUniqueId());
        if (a == null || a.pacifiedTicks >= ticks) return;
        if (a.pacifiedTicks == 0) RespawnProtection.clearRetaliation(player);
        a.pacifiedTicks = ticks;
        store.save(List.of(a), null);
        updateBelowName(player);
        tags.show(player);
    }

    void startProtection(Player player, int ticks, int invincible) {
        UUID id = player.getUniqueId();
        Account a = store.players.get(id);
        if (a == null) return;
        RespawnProtection.clearRetaliation(player);
        a.pacifiedTicks = ticks;
        a.invincibleTicks = invincible;
        updateBelowName(player);
        store.save(List.of(a), null);
    }

    int regenSeconds(UUID id) {
        Account a = store.players.get(id);
        return a == null ? 0 : (a.regenTicks + 19) / 20;
    }

    void tickProtection(Player player) {
        UUID id = player.getUniqueId();
        Account a = store.players.get(id);
        if (a == null) return;
        boolean graceEnded = a.graceTicks > 0 && --a.graceTicks == 0;
        if (a.graceTicks == FORFEIT_AT) {
            store.save(List.of(a), null);
            player.sendMessage(text("You can now forfeit your grace period with /forfeitgrace", RED));
        }
        boolean invincibilityEnded = a.invincibleTicks > 0 && --a.invincibleTicks == 0;
        boolean protectionEnded = a.pacifiedTicks > 0 && --a.pacifiedTicks == 0;
        if (protectionEnded) RespawnProtection.clearRetaliation(player);
        HealthDisplay health = HealthDisplay.of(player);
        if (graceEnded || protectionEnded || invincibilityEnded || !health.equals(displayedHealth.get(id))) {
            updateBelowName(player, health);
        }
        boolean restored = a.regenTicks > 0 && --a.regenTicks == 0;
        if (restored) a.souls = store.soulFloor();
        if (graceEnded || restored || protectionEnded || invincibilityEnded) store.save(List.of(a), null);
        if (restored) refresh();
    }

    void saveProtection(UUID id) {
        Account a = store.players.get(id);
        if (a != null && (a.graceTicks > 0 || a.pacifiedTicks > 0 || a.invincibleTicks > 0 || a.regenTicks > 0)) store.save(List.of(a), null);
    }

    void checkpointProtection() {
        List<Account> active = Bukkit.getOnlinePlayers().stream()
                .map(player -> store.players.get(player.getUniqueId()))
                .filter(a -> a != null && (a.graceTicks > 0 || a.pacifiedTicks > 0 || a.invincibleTicks > 0 || a.regenTicks > 0)).toList();
        if (!active.isEmpty()) store.save(active, null);
    }

    static UUID killer(DamageSource source, LivingEntity victim, UUID last) {
        if (source.getCausingEntity() instanceof Player player && !player.equals(victim)) {
            return player.getUniqueId();
        }
        if (last != null) return last;
        Player credited = victim.getKiller();
        return credited == null ? null : credited.getUniqueId();
    }

    Component bodyDeath(UUID owner, UUID killer, DamageSource source, Location location) {
        Account victim = store.players.get(owner);
        Account winner = store.players.get(killer);
        if (victim == null || winner == null || victim == winner) return death(owner, killer, null, location);
        String key = source.getDamageType().getTranslationKey();
        if (!key.startsWith("death.attack.")) key = "death.attack." + key;
        if (!(source.getCausingEntity() instanceof Player)) key += ".player";
        Component message = Component.translatable(key, text(victim.name), text(winner.name))
                .fallback("%1$s died while fighting %2$s");
        return death(owner, killer, message, location);
    }

    Component death(UUID owner, UUID killer, Component original, Location location) {
        Account victim = store.players.get(owner);
        Account winner = store.players.get(killer);
        if (victim == null) return original;
        victim.deaths++;
        if (winner == null || winner == victim) {
            store.save(List.of(victim), null);
            return original;
        }
        long now = System.currentTimeMillis();
        boolean repeat = store.blockedUntil(winner.id, victim.id) > now;
        SoulStore.Cooldown cooldown = repeat ? null :
                new SoulStore.Cooldown(winner.id, victim.id, now + 1_800_000L);
        winner.kills++;
        tags.pearls.creditKill(winner.id);
        int loss = Math.ceilDiv(victim.souls, 2);
        boolean snatch = !repeat && loss > 0 && topThree().contains(victim);
        int gain = repeat ? 0 : loss;
        int bonus = snatch ? Math.ceilDiv(loss, 10) : 0;
        setBalance(victim, victim.souls - loss);
        victim.lost += loss;
        setBalance(winner, (int) Math.min(Integer.MAX_VALUE, (long) winner.souls + gain + bonus));
        winner.gained += gain + bonus;
        if (snatch) winner.rewardDue = true;
        store.save(List.of(victim, winner), new SoulStore.Kill(victim.name, winner.name, loss, snatch, now), cooldown);
        if (gain > 0) {
            location.getWorld().spawnParticle(Particle.SOUL, location.clone().add(0, 0.9, 0),
                    24, 0.3, 0.45, 0.3, 0.04);
        }
        if (cooldown != null) {
            Component message = notice(cooldown, 30);
            for (Account account : List.of(winner, victim)) {
                Player player = Bukkit.getPlayer(account.id);
                if (player != null) player.sendMessage(message);
            }
        }
        if (snatch) {
            for (Player listener : location.getWorld().getPlayers()) {
                if (listener.getLocation().distanceSquared(location) <= 16 * 16) {
                    listener.playSound(location, Sound.ENTITY_ALLAY_DEATH, 2f, 1f);
                }
            }
            reward(winner);
        }
        refresh();
        return announcement(original, victim, winner, loss, bonus, repeat);
    }

    private Component notice(SoulStore.Cooldown cooldown, long minutes) {
        return text(store.players.get(cooldown.killer()).name + " cannot gain souls from "
                + store.players.get(cooldown.victim()).name + " for " + minutes
                + (minutes == 1 ? " minute" : " minutes"), GRAY);
    }

    int deliverUrn(Player player, int value) {
        Account account = store.players.get(player.getUniqueId());
        int credited = Math.min(value, Integer.MAX_VALUE - account.souls);
        setBalance(account, account.souls + credited);
        account.gained += credited;
        store.save(List.of(account), null);
        refresh();
        return credited;
    }

    private void setBalance(Account account, int balance) {
        if (balance > 0) account.regenTicks = 0;
        else if (account.souls > 0) account.regenTicks = 15 * 60 * 20;
        account.souls = balance;
    }

    private List<Account> topThree() {
        return ranks.stream().limit(3).filter(a -> a.souls > 10).toList();
    }

    private Component announcement(Component original, Account victim, Account winner, int loss, int bonus, boolean repeat) {
        if (original == null || (loss == 0 && !repeat)) return original;
        Component minus = text(" (-" + loss + ")", DARK_AQUA);
        Component plus = text(" (+" + (repeat ? 0 : loss) + ")", DARK_AQUA);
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
        if (repeat) return Component.empty().append(text("REPEAT", GRAY, TextDecoration.BOLD)).appendSpace().append(result);
        return bonus == 0 ? result : Component.empty().append(SNATCH).appendSpace().append(result);
    }

    private void reward(Account a) {
        if (a == null || !a.rewardDue) return;
        Player player = Bukkit.getPlayer(a.id);
        if (player == null || player.isDead()) return;
        a.rewardDue = false;
        store.save(List.of(a), null);
        tags.tag(player, 180);
        player.setHealth(player.getAttribute(Attribute.MAX_HEALTH).getValue());
        topUp(player, PotionEffectType.GLOWING, 1200, 0);
        topUp(player, PotionEffectType.STRENGTH, ExtendedPotions.DURATION, 1);
        topUp(player, PotionEffectType.SPEED, ExtendedPotions.DURATION, 1);
        topUp(player, PotionEffectType.FIRE_RESISTANCE, ExtendedPotions.FIRE_RESISTANCE_DURATION, 0);
        player.sendMessage(Component.empty().append(text("SOULSNATCH:", DARK_PURPLE, TextDecoration.BOLD))
                .append(text("\n Glowing for 60s\n Healed to Full Health\n 180s Combat Tag"
                        + "\n Strength II (10:00)\n Speed II (10:00)\n Fire Resistance (20:00)", WHITE)));
    }

    private static void topUp(Player player, PotionEffectType type, int duration, int amplifier) {
        PotionEffect current = player.getPotionEffect(type);
        if (current == null) {
            player.addPotionEffect(new PotionEffect(type, duration, amplifier));
            return;
        }
        int targetDuration = current.isInfinite() ? current.getDuration() : Math.max(current.getDuration(), duration);
        int targetAmplifier = Math.max(current.getAmplifier(), amplifier);
        if (targetDuration != current.getDuration() || targetAmplifier != current.getAmplifier()) {
            player.addPotionEffect(current.withDuration(targetDuration).withAmplifier(targetAmplifier));
        }
    }

    private String leaderboardReport(String heading) {
        StringJoiner report = new StringJoiner("\n").add(heading);
        if (ranks.isEmpty()) report.add("No players recorded.");
        ranks.stream().limit(LEADERBOARD_SIZE).forEach(a -> report.add(a.name + " " + a.souls));
        return report.toString();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName()) {
            case "soulfloor" -> {
                if (args.length != 1) return false;
                int floor;
                try {
                    floor = Integer.parseInt(args[0]);
                    if (floor < 0) throw new NumberFormatException();
                } catch (NumberFormatException invalid) {
                    sender.sendMessage(text("Use a soul floor from 0 to 2147483647.", RED));
                    return true;
                }
                store.setSoulFloor(floor);
                sender.sendMessage(text("Soul floor set to " + floor + ".", GREEN));
            }
            case "decaysouls" -> {
                if (args.length != 0) {
                    if (args.length != 2 || !args[0].equalsIgnoreCase("setdecay")) return false;
                    int percent;
                    try {
                        percent = Integer.parseInt(args[1]);
                        if (percent < 0 || percent > 100) throw new NumberFormatException();
                    } catch (NumberFormatException invalid) {
                        sender.sendMessage(text("Use a whole percentage from 0 to 100.", RED));
                        return true;
                    }
                    store.setDecayPercent(percent);
                    sender.sendMessage(text("Soul decay set to " + percent + "%.", GREEN));
                    return true;
                }
                int floor = store.soulFloor();
                int percent = store.decayPercent();
                var affected = store.players.values().stream().filter(a -> percent > 0 && a.souls > floor).toList();
                for (Account account : affected) {
                    int decay = (int) Math.ceilDiv((long) (account.souls - floor) * percent, 100L);
                    setBalance(account, account.souls - decay);
                    account.decayed += decay;
                }
                if (!affected.isEmpty()) {
                    store.save(affected, null);
                    refresh();
                }
                Announcements.leaderboard("Souls have decayed!\n" + leaderboardReport("NEW SOULS LEADERBOARD"));
            }
            case "forfeitgrace" -> {
                if (args.length != 0 || !(sender instanceof Player player)) return false;
                Account a = store.players.get(player.getUniqueId());
                if (a == null || a.graceTicks == 0) {
                    sender.sendMessage(text("You have no active grace period.", RED));
                } else if (a.graceTicks > FORFEIT_AT && !player.isOp()) {
                    sender.sendMessage(text("You can forfeit grace after 10 minutes of play.", RED));
                } else {
                    a.graceTicks = 0;
                    updateBelowName(player);
                    store.save(List.of(a), null);
                    sender.sendMessage(text("Your grace period has ended.", RED));
                }
                return true;
            }
            case "removepacified", "removeinvincibility", "modifysouls", "resetkitcooldown", "resetkitcharges" -> {
                boolean charges = command.getName().equals("resetkitcharges");
                boolean clear = command.getName().startsWith("remove");
                if ((clear || charges) && args.length == 0 && sender instanceof Player self) args = new String[]{self.getName()};
                boolean modify = command.getName().equals("modifysouls");
                if (args.length != (modify ? 3 : 1)) return false;
                String name = args[modify ? 1 : 0];
                Player online = Bukkit.getPlayerExact(name);
                Account account = online != null ? store.players.get(online.getUniqueId())
                        : ranks.stream().filter(a -> a.name.equalsIgnoreCase(name)).findFirst().orElse(null);
                if (account == null) {
                    sender.sendMessage(text("Unknown player.", RED));
                    return true;
                }
                if (clear) {
                    boolean pacified = command.getName().equals("removepacified");
                    if (pacified) account.pacifiedTicks = 0;
                    else account.invincibleTicks = 0;
                    store.save(List.of(account), null);
                    if (online != null) {
                        if (pacified) RespawnProtection.clearRetaliation(online);
                        updateBelowName(online);
                        tags.show(online);
                    }
                    sender.sendMessage(text("Removed " + (pacified ? "PACIFIED" : "INVINCIBLE")
                            + " from " + account.name + ".", GREEN));
                    return true;
                }
                if (!modify) {
                    if (online != null) {
                        if (charges) kits.resetCharges(online);
                        else kits.reset(online);
                    } else if (account.resetKits != Account.RESET_ALL) {
                        account.resetKits = charges ? Account.RESET_CHARGES : Account.RESET_ALL;
                    }
                    store.save(List.of(account), null);
                    sender.sendMessage(text((charges ? "EOTW charges " : "Kit cooldowns ")
                            + (online == null ? "will reset on login for " : "reset for ")
                            + account.name + ".", GREEN));
                    return true;
                }
                boolean add = args[0].equalsIgnoreCase("add");
                if (!add && !args[0].equalsIgnoreCase("set")) return false;
                int balance;
                try {
                    int amount = Integer.parseInt(args[2]);
                    balance = add ? Math.addExact(account.souls, amount) : amount;
                    if (balance < 0) throw new IllegalArgumentException();
                } catch (IllegalArgumentException | ArithmeticException invalid) {
                    sender.sendMessage(text("Use a whole number that leaves a balance between 0 and 2147483647.", RED));
                    return true;
                }
                setBalance(account, balance);
                store.save(List.of(account), null);
                refresh();
                sender.sendMessage(text(account.name + " now has " + balance + " souls.", GREEN));
            }
            case "gettouls" -> {
                if (args.length != 0) return false;
                Announcements.leaderboard(leaderboardReport(LEADERBOARD_HEADING));
            }
            case "dailytoul" -> {
                if (args.length != 3) return false;
                boolean add = args[1].equalsIgnoreCase("add");
                if (!add && !args[1].equalsIgnoreCase("set")) return false;
                String name = args[0];
                Player online = Bukkit.getPlayerExact(name);
                Account account = online != null ? store.players.get(online.getUniqueId())
                        : ranks.stream().filter(a -> a.name.equalsIgnoreCase(name)).findFirst().orElse(null);
                if (account == null) {
                    sender.sendMessage(text("Unknown player.", RED));
                    return true;
                }
                int previous = account.daily;
                int total;
                try {
                    int amount = Integer.parseInt(args[2]);
                    total = add ? Math.addExact(previous, amount) : amount;
                    if (total < 0) throw new IllegalArgumentException();
                } catch (IllegalArgumentException | ArithmeticException invalid) {
                    sender.sendMessage(text("Use a whole number that leaves 0 to 2147483647 Daily Touls.", RED));
                    return true;
                }
                account.daily = total;
                store.save(List.of(account), null);
                sender.sendMessage(text(account.name + " Daily Touls: " + previous + " -> " + total, GREEN));
            }
            case "touls" -> {
                sender.sendMessage(LEADERBOARD_TITLE);
                for (int i = 0; i < Math.min(LEADERBOARD_SIZE, ranks.size()); i++) {
                    sender.sendMessage(leaderboardRow(i, true));
                }
            }
            case "bouls" -> {
                var brown = net.kyori.adventure.text.format.TextColor.color(0xA66A3F);
                sender.sendMessage(text("BOULS", brown, TextDecoration.BOLD));
                List<Account> bottom = ranks.stream()
                        .sorted(Comparator.comparingInt((Account a) -> a.souls))
                        .limit(3).toList();
                for (int i = 0; i < bottom.size(); i++) {
                    Account a = bottom.get(i);
                    sender.sendMessage(text((i + 1) + ". " + a.name + " - " + a.souls, brown));
                }
            }
            case "logtouls" -> {
                List<Account> leaders = topThree();
                if (leaders.isEmpty()) {
                    sender.sendMessage("No Touls to record.");
                    return true;
                }
                if (leaders.stream().anyMatch(a -> a.daily == Integer.MAX_VALUE)) {
                    sender.sendMessage(text("A Toul has reached the Daily Toul limit. No counts changed.", RED));
                    return true;
                }
                leaders.forEach(a -> a.daily++);
                store.save(leaders, null);
                sender.sendMessage("Daily Touls recorded for " + String.join(", ",
                        leaders.stream().map(a -> a.name).toList()));
            }
            case "soulstats" -> {
                if (args.length > 1 || (args.length == 0 && !(sender instanceof Player))) return false;
                String target = args.length == 0 ? sender.getName() : args[0];
                Account a = ranks.stream().filter(p -> p.name.equalsIgnoreCase(target)).findFirst().orElse(null);
                if (a == null) {
                    sender.sendMessage(text("Unknown player.", RED));
                    return true;
                }
                sender.sendMessage(Component.empty().append(text(a.name + " Soul Statistics", DARK_AQUA))
                        .append(text("\nLifetime Souls Gained: " + a.gained + "\nLifetime Souls Lost: " + a.lost
                                + "\nDecayed Souls: " + a.decayed
                                + "\nSouls: " + a.souls + "\nDaily Touls: " + a.daily
                                + "\nKills: " + a.kills + "\nDeaths: " + a.deaths)));
            }
            default -> { return false; }
        }
        return true;
    }
}
