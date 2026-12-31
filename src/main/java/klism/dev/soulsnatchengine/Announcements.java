package klism.dev.soulsnatchengine;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

final class Announcements {
    private Announcements() {}

    // Keep DiscordSRV and its bundled JDA classes optional. Resolve the API once per enable.
    private record Bridge(Plugin plugin, Method mainChannel, Method send) {}
    private static Bridge bridge;

    static void connect() {
        bridge = null;
        Plugin discord = Bukkit.getPluginManager().getPlugin("DiscordSRV");
        if (discord == null || !discord.isEnabled()) return;
        try {
            Method channel = discord.getClass().getMethod("getMainTextChannel");
            Class<?> util = discord.getClass().getClassLoader().loadClass("github.scarsz.discordsrv.util.DiscordUtil");
            bridge = new Bridge(discord, channel, util.getMethod("sendMessage", channel.getReturnType(), String.class));
        } catch (ReflectiveOperationException | LinkageError error) {
            Bukkit.getLogger().log(Level.WARNING, "Soulsnatch could not connect to DiscordSRV", error);
        }
    }

    static void leaderboard(String report) {
        Bukkit.broadcast(Component.text(report));
        sendLeaderboard(escapeMentions(report), 6);
    }

    // Resolve the current channel on demand. Only retry before a send has been submitted.
    private static void sendLeaderboard(String report, int retries) {
        var owner = JavaPlugin.getProvidingPlugin(Announcements.class);
        var log = owner.getLogger();
        Plugin discord = Bukkit.getPluginManager().getPlugin("DiscordSRV");
        if (discord == null) {
            log.info("DiscordSRV is absent. Leaderboard published in Minecraft only.");
            return;
        }
        try {
            Method main = discord.getClass().getMethod("getMainTextChannel");
            Object channel = discord.isEnabled() ? main.invoke(discord) : null;
            if (channel == null) {
                if (retries > 0) {
                    Bukkit.getScheduler().runTaskLater(owner, () -> sendLeaderboard(report, retries - 1), 100L);
                } else {
                    log.warning("Leaderboard unsent after 30s. Check DiscordSRV connectivity and main channel mapping.");
                }
                return;
            }
            // Use DiscordSRV's JDA channel directly so asynchronous failures are visible.
            Method send = main.getReturnType().getMethod("sendMessage", CharSequence.class);
            Method queue = send.getReturnType().getMethod("queue", Consumer.class, Consumer.class);
            Object action = send.invoke(channel, report);
            Consumer<Object> success = ignored -> log.info("Discord accepted the soul leaderboard.");
            Consumer<Throwable> failure = error -> log.log(Level.WARNING, "Discord rejected the soul leaderboard", error);
            queue.invoke(action, success, failure);
        } catch (NoSuchMethodException incompatible) {
            log.warning("Discord delivery callbacks unavailable. Using DiscordSRV's standard relay for the leaderboard.");
            connect();
            relay(Component.text(report));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            log.log(Level.WARNING, "Could not submit leaderboard through DiscordSRV", error);
        }
    }

    private static String escapeMentions(String text) {
        return text.replace("@", "@\u200B").replace("<#", "<\u200B#");
    }

    static void broadcast(Component message) {
        Bukkit.broadcast(message);
        relay(message);
    }

    private static void relay(Component message) {
        if (bridge == null || !bridge.plugin().isEnabled()) return;
        try {
            Object channel = bridge.mainChannel().invoke(bridge.plugin());
            if (channel == null) return;
            String text = escapeMentions(PlainTextComponentSerializer.plainText().serialize(message));
            bridge.send().invoke(null, channel, text);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Bukkit.getLogger().log(Level.WARNING, "Soulsnatch could not relay a Discord announcement", error);
        }
    }
}
