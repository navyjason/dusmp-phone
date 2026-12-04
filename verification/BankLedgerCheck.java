import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import net.dusmp.phone.bank.NetworkLedger;
import org.mariadb.jdbc.MariaDbPoolDataSource;

/** Run only against an empty disposable MariaDB database. Each ledger gets its own backend identity. */
public class BankLedgerCheck {
    static void expect(boolean expected) { if (!expected) throw new AssertionError(); }
    static void denied(Runnable work, String message) {
        try { work.run(); throw new AssertionError("Expected failure"); }
        catch (IllegalStateException ex) { expect(ex.getMessage().contains(message)); }
    }
    static boolean spend(NetworkLedger ledger, UUID id, UUID a, UUID b, long cents) {
        return ledger.atomic(() -> {
            var prior = ledger.find(id);
            if (prior != null) return prior.amount() == cents && prior.sender().equals(a) && prior.recipient().equals(b);
            long from = ledger.balance(a), to = ledger.balance(b);
            if (from < cents) return false;
            ledger.record(new NetworkLedger.Entry(id,System.currentTimeMillis(),a,b,cents,"transfer","test",from-cents,to+cents));
            return true;
        });
    }
    public static void main(String[] args) throws Exception {
        Properties p = new Properties();
        try (var in = Files.newInputStream(Path.of(args[0]))) { p.load(in); }
        try (var pool = new MariaDbPoolDataSource()) {
            pool.setUser(p.getProperty("user")); pool.setPassword(p.getProperty("password")); pool.setUrl(p.getProperty("jdbcUrl"));
            var a = new NetworkLedger(pool,"islands");
            var b = new NetworkLedger(pool,"adventure");
            a.initialize(); b.initialize();
            UUID wallet = UUID.randomUUID(), offline = UUID.randomUUID(), third = UUID.randomUUID(), overlap = UUID.randomUUID();
            a.importOnce(Map.of(wallet,1000L,overlap,300L),List.of());
            denied(() -> a.balance(wallet),"both Paybro worlds");
            denied(() -> b.importOnce(Map.of(overlap,500L),List.of()),"both worlds");
            try (var c = pool.getConnection(); var s = c.prepareStatement("INSERT INTO pb_bank_resolution(player,cents) VALUES(?,600)")) {
                s.setString(1,overlap.toString()); s.executeUpdate();
            }
            b.importOnce(Map.of(overlap,500L),List.of());
            expect(a.balance(overlap) == 600 && b.balance(wallet) == 1000);
            b.importOnce(Map.of(overlap,50000L),List.of());
            expect(a.balance(overlap) == 600);
            UUID id1 = UUID.randomUUID(), id2 = UUID.randomUUID();
            try (var work = Executors.newFixedThreadPool(2)) {
                var start = new CountDownLatch(1);
                var first = work.submit(() -> { start.await(); return spend(a,id1,wallet,offline,700); });
                var second = work.submit(() -> { start.await(); return spend(b,id2,wallet,third,700); });
                start.countDown();
                boolean win = first.get(60,TimeUnit.SECONDS);
                expect(win != second.get(60,TimeUnit.SECONDS));
                UUID paid = win ? offline : third;
                UUID id = win ? id1 : id2;
                expect(b.balance(wallet)==300 && a.balance(paid)==700 && b.history(wallet,0,10).size()==1);
                expect(spend(b,id,wallet,paid,700));
                expect(!spend(a,id,wallet,paid,100));
                expect(b.history(paid,0,10).size()==1 && b.history(wallet,1,1).isEmpty());
                expect(a.onlineBalances(List.of(wallet,paid)).equals(Map.of(wallet,300L,paid,700L)));
                expect(a.knownPlayers().contains(paid));
                denied(() -> b.atomic(() -> { b.setBalance(wallet,0); throw new IllegalStateException("rollback"); }),"rollback");
                expect(a.balance(wallet)==300);
            }
            System.out.println("PASS: two-backend cutover, explicit conflict, import replay, offline credit, concurrent spend, replay, history, HUD snapshot, rollback");
        }
    }
}
