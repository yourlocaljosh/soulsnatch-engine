package klism.dev.soulsnatchengine;

import org.bukkit.plugin.java.JavaPlugin;

public final class SoulsnatchEngine extends JavaPlugin {
    private final ExtendedPotions potions = new ExtendedPotions();

    @Override
    public void onEnable() {
        try {
            store = new SoulStore(getDataFolder());
        } catch (Exception error) {
            throw new IllegalStateException("Cannot open soul database", error);
        }
        potions.register(this);
        Kits kits = new Kits(this);
        BarrelLocks locks = new BarrelLocks(store);
        getCommand("locks").setExecutor(locks);
        getServer().getPluginManager().registerEvents(locks, this);
        Souls souls = new Souls(store, kits);
        bodies = new LogoutBodies(this, souls);
        Blessings blessings = new Blessings(bodies);
        Artifacts artifacts = new Artifacts();
        getCommand("soulgive").setExecutor(artifacts);
        getServer().getPluginManager().registerEvents(artifacts, this);
        AttaxolotlShield shield = new AttaxolotlShield();
        getServer().getPluginManager().registerEvents(shield, this);
        getServer().getPluginManager().registerEvents(blessings, this);
        protection = new RespawnProtection(bodies, souls);
        getServer().getPluginManager().registerEvents(protection, this);
        CombatTags tags = new CombatTags(souls, bodies, protection);
        souls.start(tags);
        urns = new SoulUrns(this, souls);
        getCommand("urn").setExecutor(urns);
        getServer().getPluginManager().registerEvents(urns, this);
        getServer().getScheduler().runTaskTimer(this, urns::tick, 1, 1);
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
            shield.tick();
            tags.tick();
            bodies.tick();
        }, 1, 1);
    }

    @Override
    public void onDisable() {
        potions.close();
        if (urns != null) urns.close();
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

    private SoulUrns urns;
    private LogoutBodies bodies;
    private SoulStore store;
    private RespawnProtection protection;
}
