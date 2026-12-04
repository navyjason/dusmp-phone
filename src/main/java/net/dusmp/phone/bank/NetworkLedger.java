package net.dusmp.phone.bank;

import java.sql.*;
import java.util.*;
import java.util.function.Supplier;
import javax.sql.DataSource;

/** The shared boundary for the synchronous DuCurrency API. Nested reads and writes see the same transaction. */
public final class NetworkLedger {
    public record Entry(UUID id, long timestamp, UUID sender, UUID recipient, long amount, String kind,
                        String description, long senderBalance, long recipientBalance) {}
    private static final String COLUMNS = "operation_id,created_ms,sender,recipient,amount,kind,description,sender_balance,recipient_balance";
    private final DataSource db;
    private final String backend;
    private final ThreadLocal<Connection> transaction = new ThreadLocal<>();
    private final ThreadLocal<List<Runnable>> notifications = new ThreadLocal<>();
    private volatile boolean ready;
    private volatile boolean imported;
    private volatile long retryAfter;
    public static final class Unavailable extends IllegalStateException {
        private Unavailable(String message, Throwable cause) { super(message,cause); }
    }

    public NetworkLedger(DataSource db, String backend) {
        this.db = Objects.requireNonNull(db);
        if (!Set.of("islands","adventure").contains(backend)) throw new IllegalArgumentException("Invalid Paybro backend");
        this.backend = backend;
    }
    public String backend() { return backend; }

    private interface Query<T> { T run(Connection c) throws SQLException; }
    private Unavailable unavailable(SQLException ex) {
        retryAfter = System.nanoTime() + 3_000_000_000L;
        return new Unavailable("Shared Paybro database unavailable", ex);
    }
    private void checkLocal() {
        if (!imported) throw new Unavailable("Local Paybro import is pending",null);
        if (retryAfter != 0 && retryAfter - System.nanoTime() > 0) throw new Unavailable("Shared Paybro database reconnecting",null);
    }
    private <T> T query(Query<T> work) {
        Connection active = transaction.get();
        try {
            if (active != null) return work.run(active);
            checkLocal();
            try (Connection c = db.getConnection()) {
                checkReady(c);
                return work.run(c);
            }
        } catch (SQLException ex) { throw unavailable(ex); }
    }

    public <T> T atomic(Supplier<T> operation) {
        if (transaction.get() != null) return operation.get();
        checkLocal();
        List<Runnable> committed = new ArrayList<>();
        T result = locked(c -> {
            checkReady(c);
            transaction.set(c);
            notifications.set(committed);
            try { return operation.get(); }
            finally { transaction.remove(); notifications.remove(); }
        });
        committed.forEach(Runnable::run);
        return result;
    }

    public void afterCommit(Runnable action) {
        List<Runnable> pending = notifications.get();
        if (pending == null) action.run();
        else pending.add(action);
    }

    private <T> T locked(Query<T> work) {
        try (Connection c = db.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (Statement s = c.createStatement(); ResultSet row = s.executeQuery("SELECT id FROM pb_bank_lock WHERE id=1 FOR UPDATE")) {
                    if (!row.next()) throw new IllegalStateException("Missing Paybro bank lock");
                }
                T value = work.run(c);
                c.commit();
                return value;
            } catch (Throwable ex) {
                try { c.rollback(); } catch (SQLException rollback) { ex.addSuppressed(rollback); }
                throw ex;
            }
        } catch (SQLException ex) { throw unavailable(ex); }
    }

    private void checkReady(Connection c) throws SQLException {
        if (ready) return;
        try (Statement s = c.createStatement(); ResultSet row = s.executeQuery("SELECT COUNT(*) FROM pb_bank_import")) {
            row.next();
            if (row.getInt(1) != 2) throw new Unavailable("Waiting for both Paybro worlds to finish importing",null);
            ready = true;
        }
    }

    public UUID initialize() {
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS pb_bank_lock(id INT PRIMARY KEY) ENGINE=InnoDB");
            s.executeUpdate("INSERT INTO pb_bank_lock VALUES(1) ON DUPLICATE KEY UPDATE id=id");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS pb_bank_import(backend VARCHAR(16) PRIMARY KEY) ENGINE=InnoDB");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS pb_bank_identity(id INT PRIMARY KEY, token CHAR(36) NOT NULL) ENGINE=InnoDB");
            s.executeUpdate("INSERT INTO pb_bank_identity VALUES(1,UUID()) ON DUPLICATE KEY UPDATE id=id");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS pb_bank_accounts(player CHAR(36) CHARACTER SET ascii PRIMARY KEY, cents BIGINT NOT NULL CHECK(cents>=0 AND MOD(cents,100)=0)) ENGINE=InnoDB");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS pb_bank_resolution(player CHAR(36) CHARACTER SET ascii PRIMARY KEY,cents BIGINT NOT NULL CHECK(cents>=0 AND MOD(cents,100)=0)) ENGINE=InnoDB");
            s.executeUpdate("""
                CREATE TABLE IF NOT EXISTS pb_bank_ledger(
                  seq BIGINT AUTO_INCREMENT PRIMARY KEY, operation_id CHAR(36) CHARACTER SET ascii NOT NULL UNIQUE,
                  created_ms BIGINT NOT NULL, sender CHAR(36) CHARACTER SET ascii NOT NULL,
                  recipient CHAR(36) CHARACTER SET ascii NOT NULL, amount BIGINT NOT NULL, kind VARCHAR(32) NOT NULL,
                  description VARCHAR(256) NOT NULL, sender_balance BIGINT NOT NULL, recipient_balance BIGINT NOT NULL,
                  backend VARCHAR(16) NOT NULL, INDEX(sender,created_ms,seq), INDEX(recipient,created_ms,seq)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4""");
            try (ResultSet row = s.executeQuery("SELECT token FROM pb_bank_identity WHERE id=1")) {
                if (!row.next()) throw new IllegalStateException("Missing shared Paybro database identity");
                return UUID.fromString(row.getString(1));
            }
        } catch (SQLException ex) { throw unavailable(ex); }
    }

    /** Holds both worlds closed for transactions until both original snapshots have been accounted for. */
    public void importOnce(Map<UUID,Long> originalBalances, List<Entry> history) {
        locked(c -> {
            try (PreparedStatement p = c.prepareStatement("SELECT backend FROM pb_bank_import WHERE backend=?")) {
                p.setString(1,backend);
                try (ResultSet r = p.executeQuery()) { if (r.next()) return null; }
            }
            Map<UUID,Long> balances = new LinkedHashMap<>(originalBalances);
            for (Entry entry : history) {
                if (!validAmounts(entry)) throw new IllegalStateException("Invalid legacy Paybro transaction " + entry.id());
                balances.putIfAbsent(entry.sender(),0L);
                balances.putIfAbsent(entry.recipient(),0L);
                Entry existing = find(c,entry.id());
                if (existing == null) insert(c,entry);
                else if (!existing.equals(entry))
                    throw new IllegalStateException("Conflicting legacy transaction " + entry.id() + " on " + backend);
            }
            for (var account : balances.entrySet()) {
                long cents = account.getValue();
                if (readAmount(c,"pb_bank_accounts",account.getKey()) != null) {
                    Long resolved = readAmount(c,"pb_bank_resolution",account.getKey());
                    if (resolved == null) throw new IllegalStateException("Legacy balance on both worlds for " + account.getKey()
                        + ". Set its agreed cents in pb_bank_resolution and retry import.");
                    cents = resolved;
                }
                writeAmount(c,account.getKey(),cents);
            }
            try (PreparedStatement p = c.prepareStatement("INSERT INTO pb_bank_import(backend) VALUES(?)")) {
                p.setString(1,backend);
                p.executeUpdate();
            }
            return null;
        });
        imported = true;
    }

    private static Long readAmount(Connection c, String table, UUID id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT cents FROM " + table + " WHERE player=?")) {
            p.setString(1,id.toString());
            try (ResultSet r = p.executeQuery()) { return r.next() ? r.getLong(1) : null; }
        }
    }
    public long balance(UUID player) { return query(c -> Objects.requireNonNullElse(readAmount(c,"pb_bank_accounts",player),0L)); }
    public Set<UUID> knownPlayers() {
        return query(c -> {
            Set<UUID> result = new HashSet<>();
            try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("SELECT player FROM pb_bank_accounts WHERE cents>0")) {
                while (r.next()) result.add(UUID.fromString(r.getString(1)));
            }
            return Set.copyOf(result);
        });
    }

    public Map<UUID,Long> onlineBalances(List<UUID> players) {
        if (players.isEmpty()) return Map.of();
        return query(c -> {
            Map<UUID,Long> balances = new HashMap<>();
            String marks = String.join(",", Collections.nCopies(players.size(),"?"));
            try (PreparedStatement p = c.prepareStatement("SELECT player,cents FROM pb_bank_accounts WHERE player IN (" + marks + ")")) {
                for (int i=0; i<players.size(); i++) {
                    p.setString(i+1,players.get(i).toString());
                    balances.put(players.get(i),0L);
                }
                try (ResultSet r = p.executeQuery()) {
                    while (r.next()) balances.put(UUID.fromString(r.getString(1)),r.getLong(2));
                }
            }
            return balances;
        });
    }

    private static void writeAmount(Connection c, UUID player, long cents) throws SQLException {
        if (cents < 0 || cents % 100 != 0) throw new IllegalArgumentException("Expected a non-negative whole Du$ balance");
        try (PreparedStatement p = c.prepareStatement("INSERT INTO pb_bank_accounts(player,cents) VALUES(?,?) ON DUPLICATE KEY UPDATE cents=VALUES(cents)")) {
            p.setString(1,player.toString());
            p.setLong(2,cents);
            p.executeUpdate();
        }
    }
    public void setBalance(UUID player, long cents) {
        atomic(() -> query(c -> { writeAmount(c,player,cents); return null; }));
    }

    private static Entry entry(ResultSet r) throws SQLException {
        return new Entry(UUID.fromString(r.getString(1)),r.getLong(2),UUID.fromString(r.getString(3)),
            UUID.fromString(r.getString(4)),r.getLong(5),r.getString(6),r.getString(7),r.getLong(8),r.getLong(9));
    }
    private static Entry find(Connection c, UUID id) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("SELECT " + COLUMNS + " FROM pb_bank_ledger WHERE operation_id=?")) {
            p.setString(1,id.toString());
            try (ResultSet r = p.executeQuery()) { return r.next() ? entry(r) : null; }
        }
    }
    public Entry find(UUID id) { return id == null ? null : query(c -> find(c,id)); }
    public List<Entry> history(UUID player, int offset, int limit) {
        if (player == null || limit <= 0) return List.of();
        return query(c -> {
            try (PreparedStatement p = c.prepareStatement("SELECT " + COLUMNS + " FROM pb_bank_ledger WHERE sender=? OR recipient=? ORDER BY created_ms DESC,seq DESC LIMIT ? OFFSET ?")) {
                p.setString(1,player.toString()); p.setString(2,player.toString());
                p.setInt(3,Math.min(limit,100)); p.setInt(4,Math.max(0,offset));
                try (ResultSet r = p.executeQuery()) {
                    List<Entry> rows = new ArrayList<>();
                    while (r.next()) rows.add(entry(r));
                    return List.copyOf(rows);
                }
            }
        });
    }

    private void insert(Connection c, Entry e) throws SQLException {
        try (PreparedStatement p = c.prepareStatement("INSERT INTO pb_bank_ledger(" + COLUMNS + ",backend) VALUES(?,?,?,?,?,?,?,?,?,?)")) {
            p.setString(1,e.id().toString()); p.setLong(2,e.timestamp()); p.setString(3,e.sender().toString());
            p.setString(4,e.recipient().toString()); p.setLong(5,e.amount()); p.setString(6,e.kind());
            p.setString(7,e.description()); p.setLong(8,e.senderBalance()); p.setLong(9,e.recipientBalance());
            p.setString(10,backend); p.executeUpdate();
        }
    }

    public void record(Entry e) {
        atomic(() -> query(c -> {
            if (!validAmounts(e)
                    || Math.subtractExact(balance(e.sender()),e.amount()) != e.senderBalance()
                    || Math.addExact(balance(e.recipient()),e.amount()) != e.recipientBalance())
                throw new IllegalArgumentException("Invalid Paybro balance transition");
            insert(c,e);
            writeAmount(c,e.sender(),e.senderBalance());
            writeAmount(c,e.recipient(),e.recipientBalance());
            return null;
        }));
    }
    private static boolean validAmounts(Entry e) {
        return !e.sender().equals(e.recipient()) && e.amount() > 0 && e.amount() % 100 == 0
                && e.senderBalance() >= 0 && e.senderBalance() % 100 == 0
                && e.senderBalance() <= Long.MAX_VALUE - e.amount()
                && e.recipientBalance() >= e.amount() && e.recipientBalance() % 100 == 0
                && !e.kind().isBlank() && e.kind().length() <= 32 && e.description().length() <= 256;
    }
}
