package klism.dev.soulsnatchengine;

import java.io.File;
import java.sql.*;
import java.util.*;

final class SoulStore implements AutoCloseable {
    static final class Account {
        final UUID id;
        String name;
        int souls = 10, kills, deaths, daily;
        long gained, lost, decayed;
        int pacifiedTicks, invincibleTicks, graceTicks, regenTicks;
        boolean rewardDue;
        // Preserve existing SQLite values 0 (none) and 1 (all kits).
        static final int RESET_ALL = 1, RESET_CHARGES = 2;
        int resetKits;

        Account(UUID id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    record Cooldown(UUID killer, UUID victim, long until) {}

    record Kill(String victim, String killer, int loss, boolean snatch, long killedAt) {}

    final Map<UUID, Account> players = new HashMap<>();
    private int soulFloor = 10;
    private int decayPercent = 10;

    int decayPercent() {
        return decayPercent;
    }

    void setDecayPercent(int percent) {
        if (percent < 0 || percent > 100) throw new IllegalArgumentException("Invalid decay percentage");
        saveSetting("decayPercent", percent);
        decayPercent = percent;
    }

    int soulFloor() {
        return soulFloor;
    }

    void setSoulFloor(int floor) {
        if (floor < 0) throw new IllegalArgumentException("Negative soul floor");
        saveSetting("soulFloor", floor);
        soulFloor = floor;
    }

    private void saveSetting(String key, int value) {
        try (var update = db.prepareStatement("INSERT OR REPLACE INTO settings (key, value) VALUES (?, ?)")) {
            update.setString(1, key);
            update.setInt(2, value);
            update.executeUpdate();
        } catch (SQLException error) {
            throw new IllegalStateException("Cannot save " + key, error);
        }
    }
    record BarrelPos(UUID world, int x, int y, int z) {
        String coordinates() {
            return x + " " + y + " " + z;
        }
    }
    final Map<BarrelPos, UUID> locks = new HashMap<>();
    private final Connection db;
    private final Map<String, Stock> stocks = new HashMap<>();

    record Stock(int total, int issued, int reserved) {
        Stock(int total, int issued) {
            this(total, issued, 0);
        }

        int available() {
            return Math.max(0, total - issued - reserved);
        }

        String display() {
            return available() + "/" + total;
        }
    }

    Stock stock(String id) {
        return stocks.computeIfAbsent(id, key -> new Stock(switch (key) {
            case "certificate_of_blessing" -> 999;
            case Artifacts.SCYTHE -> 9999;
            case AreaDrill.ID -> 3;
            default -> 1;
        }, 0));
    }

    void setStock(String id, int total) {
        if (total < 0) throw new IllegalArgumentException("Negative stock");
        saveStock(id, new Stock(total, stock(id).issued(), stock(id).reserved()));
    }

    int claim(String id, int requested) {
        Stock current = stock(id);
        int amount = Math.min(requested, current.available());
        if (amount <= 0) return 0;
        saveStock(id, new Stock(current.total(), current.issued() + amount, current.reserved()));
        return amount;
    }

    boolean canReserve(Map<String, Integer> amounts) {
        return amounts.entrySet().stream().allMatch(e -> stock(e.getKey()).available() >= e.getValue());
    }

    // Reservations belong to open events. Only completed payouts count as issued in SQLite.
    void reserve(Map<String, Integer> amounts) {
        amounts.forEach((id, count) -> {
            Stock old = stock(id);
            stocks.put(id, new Stock(old.total(), old.issued(), old.reserved() + count));
        });
    }

    void finishReservation(Map<String, Integer> amounts, boolean completed) {
        Map<String, Stock> updates = new HashMap<>();
        amounts.forEach((id, count) -> {
            Stock old = stock(id);
            if (old.reserved() < count) throw new IllegalStateException("Missing reservation for " + id);
            updates.put(id, new Stock(old.total(), Math.addExact(old.issued(), completed ? count : 0),
                    old.reserved() - count));
        });
        if (completed) saveStocks(updates);
        else stocks.putAll(updates);
    }

    private void saveStock(String id, Stock stock) {
        saveStocks(Map.of(id, stock));
    }

    private void saveStocks(Map<String, Stock> updates) {
        try (var sql = db.prepareStatement("INSERT OR REPLACE INTO artifact_stock (id, total, issued) VALUES (?, ?, ?)")) {
            db.setAutoCommit(false);
            for (var entry : updates.entrySet()) {
                sql.setString(1, entry.getKey());
                sql.setInt(2, entry.getValue().total());
                sql.setInt(3, entry.getValue().issued());
                sql.addBatch();
            }
            if (!updates.isEmpty()) sql.executeBatch();
            db.commit();
            db.setAutoCommit(true);
            stocks.putAll(updates);
        } catch (SQLException error) {
            try {
                db.rollback();
                db.setAutoCommit(true);
            } catch (SQLException secondary) {
                error.addSuppressed(secondary);
            }
            throw new IllegalStateException("Cannot save artifact stock", error);
        }
    }

    SoulStore(File folder) throws Exception {
        folder.mkdirs();
        Class.forName("org.sqlite.JDBC");
        db = DriverManager.getConnection("jdbc:sqlite:" + new File(folder, "souls.db").getAbsolutePath());
        try (Statement sql = db.createStatement()) {
            sql.executeUpdate("CREATE TABLE IF NOT EXISTS active_shrine (id INTEGER PRIMARY KEY, state TEXT NOT NULL)");
            sql.executeUpdate("DELETE FROM active_shrine"); // Discard pre-upgrade events.
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS players (
                    id TEXT PRIMARY KEY, name TEXT, souls INTEGER, gained INTEGER, lost INTEGER,
                    kills INTEGER, deaths INTEGER, daily INTEGER, restoreAt INTEGER, rewardDue INTEGER)
                """);
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS history (
                    id INTEGER PRIMARY KEY, victim TEXT, killer TEXT, loss INTEGER, snatch INTEGER)
                """);
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS barrel_locks (
                    world TEXT, x INTEGER, y INTEGER, z INTEGER, owner TEXT NOT NULL,
                    PRIMARY KEY(world, x, y, z))
                """);
            try (ResultSet rows = sql.executeQuery("SELECT world,x,y,z,owner FROM barrel_locks")) {
                while (rows.next()) {
                    locks.put(new BarrelPos(UUID.fromString(rows.getString(1)), rows.getInt(2),
                            rows.getInt(3), rows.getInt(4)), UUID.fromString(rows.getString(5)));
                }
            }
            int version;
            try (ResultSet schema = sql.executeQuery("PRAGMA user_version")) {
                version = schema.next() ? schema.getInt(1) : 0;
            }
            if (version < 2) {
                db.setAutoCommit(false);
                // Version 0 tracked an unrelated hour-long timer. Version 1 stored a deadline.
                if (version == 0) {
                    sql.executeUpdate("UPDATE players SET restoreAt = 0");
                } else {
                    try (PreparedStatement convert = db.prepareStatement("""
                            UPDATE players SET restoreAt = min(18000, max(1, (restoreAt - ? + 49) / 50))
                            WHERE restoreAt > 0
                            """)) {
                        convert.setLong(1, System.currentTimeMillis());
                        convert.executeUpdate();
                    }
                }
                sql.executeUpdate("ALTER TABLE players RENAME COLUMN restoreAt TO pacifiedTicks");
                sql.execute("PRAGMA user_version = 2");
                db.commit();
                db.setAutoCommit(true);
            }
            if (version < 3) {
                db.setAutoCommit(false);
                sql.executeUpdate("ALTER TABLE players ADD COLUMN regenTicks INTEGER NOT NULL DEFAULT 0");
                sql.executeUpdate("""
                        UPDATE players SET regenTicks = CASE WHEN pacifiedTicks > 0 THEN pacifiedTicks ELSE 18000 END
                        WHERE souls = 0
                        """);
                sql.executeUpdate("""
                        CREATE TABLE cooldowns (killer TEXT, victim TEXT, expires INTEGER NOT NULL,
                            PRIMARY KEY(killer, victim))
                        """);
                sql.execute("PRAGMA user_version = 3");
                db.commit();
                db.setAutoCommit(true);
            }
            if (version < 4) {
                db.setAutoCommit(false);
                sql.executeUpdate("ALTER TABLE history ADD COLUMN killedAt INTEGER");
                sql.executeUpdate("ALTER TABLE players ADD COLUMN resetKits INTEGER NOT NULL DEFAULT 0");
                sql.execute("PRAGMA user_version = 4");
                db.commit();
                db.setAutoCommit(true);
            }
            if (version < 5) {
                db.setAutoCommit(false);
                sql.executeUpdate("ALTER TABLE players ADD COLUMN invincibleTicks INTEGER NOT NULL DEFAULT 0");
                // Previously the first minute of a 15-minute pacification was invincible.
                sql.executeUpdate("UPDATE players SET invincibleTicks = MAX(0, pacifiedTicks - 16800)");
                sql.execute("PRAGMA user_version = 5");
                db.commit();
                db.setAutoCommit(true);
            }
            if (version < 6) {
                db.setAutoCommit(false);
                sql.executeUpdate("ALTER TABLE players ADD COLUMN graceTicks INTEGER NOT NULL DEFAULT 0");
                sql.execute("PRAGMA user_version = 6");
                db.commit();
                db.setAutoCommit(true);
            }
            if (version < 7) {
                db.setAutoCommit(false);
                sql.executeUpdate("ALTER TABLE players ADD COLUMN decayed INTEGER NOT NULL DEFAULT 0");
                sql.executeUpdate("CREATE TABLE settings (key TEXT PRIMARY KEY, value INTEGER NOT NULL)");
                sql.execute("PRAGMA user_version = 7");
                db.commit();
                db.setAutoCommit(true);
            }
            try (var rows = sql.executeQuery("SELECT key, value FROM settings")) {
                while (rows.next()) {
                    long value = rows.getLong(2);
                    switch (rows.getString(1)) {
                        case "soulFloor" -> soulFloor = rows.getInt(2);
                        case "decayPercent" -> {
                            if (value >= 0 && value <= 100) decayPercent = (int) value;
                        }
                    }
                }
            }
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS artifact_stock (
                    id TEXT PRIMARY KEY, total INTEGER NOT NULL, issued INTEGER NOT NULL)
                """);
            try (var rows = sql.executeQuery("SELECT id, total, issued FROM artifact_stock")) {
                while (rows.next()) stocks.put(rows.getString(1), new Stock(rows.getInt(2), rows.getInt(3)));
            }
            try (ResultSet rows = sql.executeQuery("SELECT * FROM players")) {
                while (rows.next()) {
                    Account a = new Account(UUID.fromString(rows.getString("id")), rows.getString("name"));
                    a.souls = rows.getInt("souls");
                    a.gained = rows.getLong("gained");
                    a.lost = rows.getLong("lost");
                    a.decayed = rows.getLong("decayed");
                    a.kills = rows.getInt("kills");
                    a.deaths = rows.getInt("deaths");
                    a.daily = rows.getInt("daily");
                    a.pacifiedTicks = rows.getInt("pacifiedTicks");
                    a.graceTicks = rows.getInt("graceTicks");
                    a.invincibleTicks = rows.getInt("invincibleTicks");
                    a.regenTicks = rows.getInt("regenTicks");
                    a.resetKits = rows.getInt("resetKits");
                    a.rewardDue = rows.getBoolean("rewardDue");
                    players.put(a.id, a);
                }
            }
        }
    }

    void setLock(BarrelPos pos, UUID owner) {
        String sql = owner == null ? "DELETE FROM barrel_locks WHERE world=? AND x=? AND y=? AND z=?"
                : "INSERT INTO barrel_locks(world,x,y,z,owner) VALUES (?,?,?,?,?)";
        try (PreparedStatement change = db.prepareStatement(sql)) {
            change.setString(1, pos.world().toString());
            change.setInt(2, pos.x());
            change.setInt(3, pos.y());
            change.setInt(4, pos.z());
            if (owner != null) change.setString(5, owner.toString());
            change.executeUpdate();
            if (owner == null) locks.remove(pos);
            else locks.put(pos, owner);
        } catch (SQLException error) {
            throw new IllegalStateException("Cannot update barrel lock", error);
        }
    }

    long blockedUntil(UUID killer, UUID victim) {
        try (PreparedStatement query = db.prepareStatement(
                "SELECT expires FROM cooldowns WHERE killer = ? AND victim = ?")) {
            query.setString(1, killer.toString());
            query.setString(2, victim.toString());
            try (ResultSet row = query.executeQuery()) {
                return row.next() ? row.getLong(1) : 0;
            }
        } catch (SQLException error) {
            throw new IllegalStateException("Cannot read kill cooldown", error);
        }
    }

    List<Cooldown> activeCooldowns(UUID player) {
        try (PreparedStatement query = db.prepareStatement(
                "SELECT * FROM cooldowns WHERE (killer = ? OR victim = ?) AND expires > ?")) {
            query.setString(1, player.toString());
            query.setString(2, player.toString());
            query.setLong(3, System.currentTimeMillis());
            List<Cooldown> active = new ArrayList<>();
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    active.add(new Cooldown(UUID.fromString(rows.getString("killer")),
                            UUID.fromString(rows.getString("victim")), rows.getLong("expires")));
                }
            }
            return active;
        } catch (SQLException error) {
            throw new IllegalStateException("Cannot read active kill cooldowns", error);
        }
    }

    void save(Collection<Account> accounts, Kill kill) {
        save(accounts, kill, null);
    }

    void save(Collection<Account> accounts, Kill kill, Cooldown cooldown) {
        try {
            db.setAutoCommit(false);
            try (PreparedStatement update = db.prepareStatement(
                    "INSERT OR REPLACE INTO players VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                for (Account a : accounts) {
                    update.setString(1, a.id.toString());
                    update.setString(2, a.name);
                    update.setInt(3, a.souls);
                    update.setLong(4, a.gained);
                    update.setLong(5, a.lost);
                    update.setInt(6, a.kills);
                    update.setInt(7, a.deaths);
                    update.setInt(8, a.daily);
                    update.setInt(9, a.pacifiedTicks);
                    update.setBoolean(10, a.rewardDue);
                    update.setInt(11, a.regenTicks);
                    update.setInt(12, a.resetKits);
                    update.setInt(13, a.invincibleTicks);
                    update.setInt(14, a.graceTicks);
                    update.setLong(15, a.decayed);
                    update.addBatch();
                }
                update.executeBatch();
            }
            if (cooldown != null) {
                try (PreparedStatement prune = db.prepareStatement("DELETE FROM cooldowns WHERE expires <= ?");
                     PreparedStatement insert = db.prepareStatement(
                             "INSERT OR REPLACE INTO cooldowns(killer,victim,expires) VALUES (?,?,?)")) {
                    prune.setLong(1, System.currentTimeMillis());
                    prune.executeUpdate();
                    insert.setString(1, cooldown.killer().toString());
                    insert.setString(2, cooldown.victim().toString());
                    insert.setLong(3, cooldown.until());
                    insert.executeUpdate();
                }
            }
            if (kill != null) {
                try (PreparedStatement insert = db.prepareStatement(
                        "INSERT INTO history(victim,killer,loss,snatch,killedAt) VALUES (?,?,?,?,?)")) {
                    insert.setString(1, kill.victim());
                    insert.setString(2, kill.killer());
                    insert.setInt(3, kill.loss());
                    insert.setBoolean(4, kill.snatch());
                    insert.setLong(5, kill.killedAt());
                    insert.executeUpdate();
                }
            }
            db.commit();
            db.setAutoCommit(true);
        } catch (SQLException error) {
            try {
                db.rollback();
                db.setAutoCommit(true);
            } catch (SQLException secondary) {
                error.addSuppressed(secondary);
            }
            throw new IllegalStateException("Could not save soul statistics", error);
        }
    }

    List<Kill> page(int page) {
        // One extra row tells the GUI whether to offer a next page.
        try (PreparedStatement query = db.prepareStatement(
                "SELECT * FROM history ORDER BY id DESC LIMIT 46 OFFSET ?")) {
            query.setLong(1, 45L * page);
            List<Kill> entries = new ArrayList<>();
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    entries.add(new Kill(rows.getString("victim"), rows.getString("killer"),
                            rows.getInt("loss"), rows.getBoolean("snatch"), rows.getLong("killedAt")));
                }
            }
            return entries;
        } catch (SQLException error) {
            throw new IllegalStateException("Could not read kill history", error);
        }
    }

    public void close() throws SQLException {
        db.close();
    }
}
