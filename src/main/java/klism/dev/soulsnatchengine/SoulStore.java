package klism.dev.soulsnatchengine;

import java.io.File;
import java.sql.*;
import java.util.*;

final class SoulStore implements AutoCloseable {
    static final class Account {
        final UUID id;
        String name;
        int souls = 10, kills, deaths, daily;
        long gained, lost, restoreAt;
        boolean rewardDue;

        Account(UUID id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    record Kill(String victim, String killer, int loss, boolean snatch) {}

    final Map<UUID, Account> players = new HashMap<>();
    private final Connection db;

    SoulStore(File folder) throws Exception {
        folder.mkdirs();
        Class.forName("org.sqlite.JDBC");
        db = DriverManager.getConnection("jdbc:sqlite:" + new File(folder, "souls.db").getAbsolutePath());
        try (Statement sql = db.createStatement()) {
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS players (
                    id TEXT PRIMARY KEY, name TEXT, souls INTEGER, gained INTEGER, lost INTEGER,
                    kills INTEGER, deaths INTEGER, daily INTEGER, restoreAt INTEGER, rewardDue INTEGER)
                """);
            sql.executeUpdate("""
                CREATE TABLE IF NOT EXISTS history (
                    id INTEGER PRIMARY KEY, victim TEXT, killer TEXT, loss INTEGER, snatch INTEGER)
                """);
            try (ResultSet rows = sql.executeQuery("SELECT * FROM players")) {
                while (rows.next()) {
                    Account a = new Account(UUID.fromString(rows.getString("id")), rows.getString("name"));
                    a.souls = rows.getInt("souls");
                    a.gained = rows.getLong("gained");
                    a.lost = rows.getLong("lost");
                    a.kills = rows.getInt("kills");
                    a.deaths = rows.getInt("deaths");
                    a.daily = rows.getInt("daily");
                    a.restoreAt = rows.getLong("restoreAt");
                    a.rewardDue = rows.getBoolean("rewardDue");
                    players.put(a.id, a);
                }
            }
        }
    }

    void save(Collection<Account> accounts, Kill kill) {
        try {
            db.setAutoCommit(false);
            try (PreparedStatement update = db.prepareStatement(
                    "INSERT OR REPLACE INTO players VALUES (?,?,?,?,?,?,?,?,?,?)")) {
                for (Account a : accounts) {
                    update.setString(1, a.id.toString());
                    update.setString(2, a.name);
                    update.setInt(3, a.souls);
                    update.setLong(4, a.gained);
                    update.setLong(5, a.lost);
                    update.setInt(6, a.kills);
                    update.setInt(7, a.deaths);
                    update.setInt(8, a.daily);
                    update.setLong(9, a.restoreAt);
                    update.setBoolean(10, a.rewardDue);
                    update.addBatch();
                }
                update.executeBatch();
            }
            if (kill != null) {
                try (PreparedStatement insert = db.prepareStatement(
                        "INSERT INTO history(victim,killer,loss,snatch) VALUES (?,?,?,?)")) {
                    insert.setString(1, kill.victim());
                    insert.setString(2, kill.killer());
                    insert.setInt(3, kill.loss());
                    insert.setBoolean(4, kill.snatch());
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
                            rows.getInt("loss"), rows.getBoolean("snatch")));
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
