package klism.dev.soulsnatchengine;

import java.lang.reflect.Method;
import java.util.logging.Level;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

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

    static void broadcast(Component message) {
        Bukkit.broadcast(message);
        if (bridge == null || !bridge.plugin().isEnabled()) return;
        try {
            Object channel = bridge.mainChannel().invoke(bridge.plugin());
            if (channel == null) return;
            String text = PlainTextComponentSerializer.plainText().serialize(message)
                    .replace("@", "@\u200B").replace("<#", "<\u200B#");
            bridge.send().invoke(null, channel, text);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Bukkit.getLogger().log(Level.WARNING, "Soulsnatch could not relay a Discord announcement", error);
        }
    }
}
