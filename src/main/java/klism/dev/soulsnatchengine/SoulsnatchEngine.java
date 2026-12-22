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
        Kits kits = new Kits(this);
        Souls souls = new Souls(store, kits);
        bodies = new LogoutBodies(this, souls);
        protection = new RespawnProtection(bodies, souls);
        getServer().getPluginManager().registerEvents(protection, this);
        CombatTags tags = new CombatTags(souls, bodies, protection);
        souls.start(tags);
        DeathBook book = new DeathBook(this, store);
        getServer().getPluginManager().registerEvents(book, this);
        getServer().getPluginManager().registerEvents(souls, this);
        getCommand("bookofdeath").setExecutor(book);
        getCommand("kit").setExecutor(kits);
        for (String name : java.util.List.of("touls", "bouls", "logtouls", "soulstats",
                "modifysouls", "resetkitcooldown")) {
            getCommand(name).setExecutor(souls);
        }
        getServer().getScheduler().runTaskTimer(this, souls::checkpointProtection, 600, 600);
        getServer().getPluginManager().registerEvents(tags, this);
        getServer().getPluginManager().registerEvents(bodies, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            tags.tick();
            bodies.tick();
        }, 1, 1);
    }

    @Override
    public void onDisable() {
        if (protection != null) protection.close();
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
    private RespawnProtection protection;
}
