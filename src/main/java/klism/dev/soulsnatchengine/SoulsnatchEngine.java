package klism.dev.soulsnatchengine;

import org.bukkit.plugin.java.JavaPlugin;

public final class SoulsnatchEngine extends JavaPlugin {

    @Override
    public void onEnable() {
        try {
            store = new SoulStore(getDataFolder());
        } catch (Exception error) {
            throw new IllegalStateException("Cannot open soul database", error);
        }
        Souls souls = new Souls(store);
        bodies = new LogoutBodies(this, souls);
        CombatTags tags = new CombatTags(souls, bodies);
        souls.start(tags);
        DeathBook book = new DeathBook(this, store);
        getServer().getPluginManager().registerEvents(book, this);
        getServer().getPluginManager().registerEvents(souls, this);
        getCommand("bookofdeath").setExecutor(book);
        for (String name : java.util.List.of("touls", "logtouls", "soulstats")) {
            getCommand(name).setExecutor(souls);
        }
        getServer().getScheduler().runTaskTimer(this, souls::regenerate, 20, 20);
        getServer().getPluginManager().registerEvents(tags, this);
        getServer().getPluginManager().registerEvents(bodies, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            tags.tick();
            bodies.tick();
        }, 1, 1);
    }

    @Override
    public void onDisable() {
        if (bodies != null) bodies.close();
        if (store != null) {
            try {
                store.close();
            } catch (java.sql.SQLException error) {
                getLogger().severe(error.toString());
            }
        }
    }

    private LogoutBodies bodies;
    private SoulStore store;
}
