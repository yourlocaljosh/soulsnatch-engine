package klism.dev.soulsnatchengine;

import org.bukkit.plugin.java.JavaPlugin;

public final class SoulsnatchEngine extends JavaPlugin {
    private final ExtendedPotions potions = new ExtendedPotions();
    private EnderChests enderChests;

    @Override
    public void onEnable() {
        Announcements.connect();
        try {
            store = new SoulStore(getDataFolder());
        } catch (Exception error) {
            throw new IllegalStateException("Cannot open soul database", error);
        }
        potions.register(this);
        RestrictedItems restrictions = new RestrictedItems();
        getServer().getPluginManager().registerEvents(restrictions, this);
        getServer().getPluginManager().registerEvents(new CropBonemeal(), this);
        enderChests = new EnderChests(this);
        getServer().getPluginManager().registerEvents(enderChests, this);
        getServer().getOnlinePlayers().forEach(restrictions::checkInventory);
        ToulAbility bells = new ToulAbility(this);
        getServer().getPluginManager().registerEvents(bells, this);
        getServer().getScheduler().runTaskTimer(this, bells::restoreMissingBells, 20, 20);
        Kits kits = new Kits(this, bells);
        getServer().getPluginManager().registerEvents(new NetheriteScrap(this, kits), this);
        BarrelLocks locks = new BarrelLocks(store);
        getCommand("locks").setExecutor(locks);
        getCommand("lockbypassmode").setExecutor(locks);
        getServer().getPluginManager().registerEvents(locks, this);
        Drill drills = new Drill(locks);
        getServer().getPluginManager().registerEvents(drills, this);
        DrillRecipe drillRecipe = new DrillRecipe(this);
        getCommand("drillrecipe").setExecutor(drillRecipe);
        getServer().getPluginManager().registerEvents(drillRecipe, this);
        Souls souls = new Souls(store, kits);
        ring = new RenionRing(this, souls);
        getCommand("team").setExecutor(souls.teams);
        souls.teams.onChange(() -> {
            getServer().getOnlinePlayers().forEach(souls::syncTeam);
            ring.refreshVisibility();
        });
        getServer().getPluginManager().registerEvents(ring, this);
        HillProtection hillProtection = new HillProtection();
        getServer().getPluginManager().registerEvents(hillProtection, this);
        staff = new StaffOfHeaven(hillProtection);
        bodies = new LogoutBodies(this, souls, staff);
        Blessings blessings = new Blessings(bodies);
        Artifacts artifacts = new Artifacts(store);
        shrines = new Shrines(artifacts);
        getServer().getPluginManager().registerEvents(new ShrineChest(this), this);
        ShrineSetup shrineSetup = new ShrineSetup(getDataFolder(), shrines);
        getCommand("shrine").setExecutor(shrineSetup);
        getServer().getPluginManager().registerEvents(shrines, this);
        getCommand("stock").setExecutor(artifacts);
        getCommand("soulgive").setExecutor(artifacts);
        getServer().getPluginManager().registerEvents(artifacts, this);
        getServer().getPluginManager().registerEvents(new MythicalStew(), this);
        getServer().getPluginManager().registerEvents(new AreaDrill(locks), this);
        getServer().getPluginManager().registerEvents(new LavaStrider(), this);
        getServer().getPluginManager().registerEvents(new ArrowDeflectCharm(), this);
        getServer().getPluginManager().registerEvents(new Shovelry(locks), this);
        getServer().getPluginManager().registerEvents(staff, this);
        Jane jane = new Jane(this);
        getServer().getPluginManager().registerEvents(jane, this);
        blade = new XvbfBlade();
        getServer().getPluginManager().registerEvents(blade, this);
        JuniperAxe axe = new JuniperAxe();
        getServer().getPluginManager().registerEvents(axe, this);
        ComboSword comboSword = new ComboSword(blade, axe);
        getServer().getPluginManager().registerEvents(comboSword, this);
        AttaxolotlShield shield = new AttaxolotlShield();
        getServer().getPluginManager().registerEvents(shield, this);
        getServer().getPluginManager().registerEvents(blessings, this);
        protection = new RespawnProtection(bodies, souls);
        getServer().getPluginManager().registerEvents(protection, this);
        urns = new SoulUrns(this, souls, artifacts);
        CombatTags tags = new CombatTags(souls, bodies, protection, urns, shrines, comboSword);
        souls.start(tags);
        hill = new RulerOfTheHill(this, souls, tags, hillProtection, bodies);
        getCommand("koth").setExecutor(hill);
        getServer().getPluginManager().registerEvents(hill, this);
        getCommand("urn").setExecutor(urns);
        getServer().getPluginManager().registerEvents(urns, this);
        getServer().getScheduler().runTaskTimer(this, urns::tick, 1, 1);
        DeathBook book = new DeathBook(this, store);
        getServer().getPluginManager().registerEvents(book, this);
        getServer().getPluginManager().registerEvents(souls, this);
        getCommand("bookofdeath").setExecutor(book);
        getCommand("kit").setExecutor(kits);
        for (String name : java.util.List.of("touls", "bouls", "logtouls", "gettouls", "dailytoul", "soulstats",
                "decaysouls", "soulfloor",
                "forfeitgrace", "modifysouls", "resetkitcooldown", "removepacified", "removeinvincibility")) {
            getCommand(name).setExecutor(souls);
        }
        getServer().getScheduler().runTaskTimer(this, souls::checkpointProtection, 600, 600);
        getServer().getPluginManager().registerEvents(tags, this);
        getServer().getPluginManager().registerEvents(tags.pearls, this);
        getServer().getPluginManager().registerEvents(bodies, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            staff.tick();
            enderChests.tick();
            jane.tick();
            blade.tick();
            axe.tick();
            ring.tick();
            drills.tick();
            shield.tick();
            shrineSetup.tick();
            tags.tick();
            hill.tick();
            bodies.tick();
        }, 1, 1);
    }

    @Override
    public void onDisable() {
        if (hill != null) hill.close();
        if (enderChests != null) enderChests.shutdown();
        if (shrines != null) shrines.close();
        if (staff != null) staff.close();
        potions.close();
        if (blade != null) blade.close();
        if (ring != null) ring.close();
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

    private StaffOfHeaven staff;
    void hillBodyDeath(java.util.UUID owner, org.bukkit.Location at) {
        hill.recordDeath(owner, at);
    }

    private RulerOfTheHill hill;
    private XvbfBlade blade;
    private RenionRing ring;
    private Shrines shrines;
    private SoulUrns urns;
    private LogoutBodies bodies;
    private SoulStore store;
    private RespawnProtection protection;
}
