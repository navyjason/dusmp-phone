package net.dusmp.phone.bank;

import com.arthou.ducurrency.data.CurrencySavedData;
import com.arthou.ducurrency.data.CurrencySavedData.LedgerEntry;
import com.arthou.ducurrency.network.BalanceSyncPayload;
import com.mojang.logging.LogUtils;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.mariadb.jdbc.MariaDbPoolDataSource;

public final class BankRuntime {
    private static BankRuntime active;
    private final NetworkLedger ledger;
    private final CurrencySavedData world;
    private final MinecraftServer server;
    private final MariaDbPoolDataSource pool;
    private final Map<UUID,Long> delivered = new HashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> Thread.ofPlatform().daemon().name("Paybro balance refresh").unstarted(r));
    private boolean polling;
    private long nextWarning;
    private boolean imported;
    private boolean importing;
    private long nextImport;
    private final Path marker;

    private BankRuntime(MinecraftServer server, MariaDbPoolDataSource pool, NetworkLedger ledger, Path marker) {
        this.server = server;
        this.pool = pool;
        this.ledger = ledger;
        this.world = CurrencySavedData.get(server);
        this.marker = marker;
    }

    static void start(MinecraftServer server, Path config, Path marker) throws Exception {
        Properties p = new Properties();
        try (var in = Files.newInputStream(config)) { p.load(in); }
        String backend = Objects.requireNonNull(p.getProperty("backend"),"backend").strip().toLowerCase(Locale.ROOT);
        if (Files.exists(marker) && !Files.readString(marker).lines().findFirst().orElse("").equals(backend))
            throw new IllegalStateException("Shared Paybro backend changed for this world");
        String url = Objects.requireNonNull(p.getProperty("jdbcUrl"),"jdbcUrl").strip();
        if (!url.startsWith("jdbc:mariadb://")) throw new IllegalStateException("Paybro needs a MariaDB JDBC URL");
        var pool = new MariaDbPoolDataSource();
        try {
            pool.setUser(Objects.requireNonNull(p.getProperty("user"),"user"));
            pool.setPassword(Objects.requireNonNull(p.getProperty("password"),"password"));
            pool.setUrl(url + (url.contains("?") ? "&" : "?") + "connectTimeout=2000&socketTimeout=4000&maxPoolSize=4&minPoolSize=0");
            var ledger = new NetworkLedger(pool,backend);
            Files.createDirectories(marker.getParent());
            if (!Files.exists(marker)) Files.writeString(marker,backend,StandardOpenOption.CREATE_NEW);
            active = new BankRuntime(server,pool,ledger,marker);
            active.beginImport();
        } catch (Exception ex) {
            if (pool.getPoolName() != null) pool.close();
            throw ex;
        }
    }

    private void beginImport() {
        importing = true;
        CompletableFuture.runAsync(() -> {
            UUID database = ledger.initialize();
            try {
                String binding = ledger.backend() + "\n" + database;
                String existing = Files.readString(marker).strip();
                if (existing.equals(ledger.backend())) {
                    Path temp = Files.createTempFile(marker.getParent(),"paybro-bank-", ".tmp");
                    try {
                        Files.writeString(temp,binding);
                        Files.move(temp,marker,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    } finally { Files.deleteIfExists(temp); }
                } else if (!existing.equals(binding)) {
                    throw new IllegalStateException("This world belongs to another Paybro database. Restore its original bank.");
                }
            } catch (java.io.IOException ex) { throw new IllegalStateException("Cannot check Paybro world binding",ex); }
            Path legacy = marker.resolveSibling("ducurrency_balances.dat");
            if (Files.exists(legacy)) {
                try {
                    CompoundTag root = NbtIo.readCompressed(legacy,NbtAccounter.unlimitedHeap());
                    if (!root.contains("data",Tag.TAG_COMPOUND)) throw new IllegalStateException("Missing DuCurrency SavedData in " + legacy);
                    importLegacy(ledger,root.getCompound("data"));
                } catch (java.io.IOException ex) { throw new IllegalStateException("Cannot read legacy DuCurrency balances",ex); }
            } else {
                ledger.importOnce(Map.of(),List.of());
            }
        },worker).whenComplete((unused,error) -> server.execute(() -> {
            if (active != this) return;
            importing = false;
            if (error == null) {
                imported = true;
                LogUtils.getLogger().info("Paybro registered this world's shared ledger");
            } else {
                nextImport = System.currentTimeMillis() + 15_000;
                warn(error);
            }
        }));
    }

    private static void importLegacy(NetworkLedger ledger, CompoundTag data) {
        Map<UUID,Long> accounts = new HashMap<>();
        List<NetworkLedger.Entry> history = new ArrayList<>();
        for (Tag row : legacyRows(data,"balances")) {
            CompoundTag b = (CompoundTag)row;
            if (!b.hasUUID("player") || !b.contains("cents",Tag.TAG_LONG)
                    || accounts.putIfAbsent(b.getUUID("player"),b.getLong("cents")) != null)
                throw new IllegalStateException("Invalid legacy Paybro account");
        }
        for (Tag row : data.contains("ledger") ? legacyRows(data,"ledger") : new ListTag()) {
            CompoundTag e = (CompoundTag)row;
            if (!e.hasUUID("id") || !e.hasUUID("sender") || !e.hasUUID("recipient")
                    || !e.contains("timestamp",Tag.TAG_LONG) || !e.contains("amountCents",Tag.TAG_LONG)
                    || !e.contains("senderBalanceCents",Tag.TAG_LONG) || !e.contains("recipientBalanceCents",Tag.TAG_LONG)
                    || !e.contains("kind",Tag.TAG_STRING) || !e.contains("description",Tag.TAG_STRING))
                throw new IllegalStateException("Invalid legacy Paybro ledger entry");
            history.add(new NetworkLedger.Entry(e.getUUID("id"),e.getLong("timestamp"),e.getUUID("sender"),
                e.getUUID("recipient"),e.getLong("amountCents"),e.getString("kind"),e.getString("description"),
                e.getLong("senderBalanceCents"),e.getLong("recipientBalanceCents")));
        }
        ledger.importOnce(accounts,history);
    }
    private static ListTag legacyRows(CompoundTag data, String key) {
        if (!(data.get(key) instanceof ListTag rows) || (!rows.isEmpty() && rows.getElementType() != Tag.TAG_COMPOUND))
            throw new IllegalStateException("Invalid legacy Paybro list: " + key);
        return rows;
    }

    public static NetworkLedger forData(Object data) { return active != null && active.world == data ? active.ledger : null; }
    public static NetworkLedger forServer(MinecraftServer server) { return active != null && active.server == server ? active.ledger : null; }
    public static <T> T atomic(MinecraftServer server, Supplier<T> work) {
        NetworkLedger ledger = forServer(server);
        return ledger == null ? work.get() : ledger.atomic(work);
    }
    public static NetworkLedger.Entry fromMod(LedgerEntry e) {
        return new NetworkLedger.Entry(e.id(),e.timestamp(),e.sender(),e.recipient(),e.amountCents(),e.kind(),e.description(),e.senderBalanceCents(),e.recipientBalanceCents());
    }
    public static LedgerEntry toMod(NetworkLedger.Entry e) {
        return e == null ? null : new LedgerEntry(e.id(),e.timestamp(),e.sender(),e.recipient(),e.amount(),e.kind(),e.description(),e.senderBalance(),e.recipientBalance());
    }

    public static boolean sync(ServerPlayer player) {
        BankRuntime bank = active;
        if (bank == null || bank.server != player.server) return false;
        if (!bank.imported) return true;
        bank.ledger.afterCommit(() -> {
            try { bank.push(player,bank.ledger.balance(player.getUUID())); }
            catch (RuntimeException unavailable) { bank.warn(unavailable); }
        });
        return true;
    }
    private void push(ServerPlayer player, long cents) {
        PacketDistributor.sendToPlayer(player,new BalanceSyncPayload(cents));
        delivered.put(player.getUUID(),cents);
    }
    private void warn(Throwable error) {
        long now = System.currentTimeMillis();
        if (now > nextWarning) {
            nextWarning = now + 60_000;
            LogUtils.getLogger().warn("Paybro balance refresh deferred",error);
        }
    }
    static void tick(MinecraftServer server) {
        BankRuntime bank = active;
        if (bank == null) return;
        if (!bank.imported) {
            if (!bank.importing && System.currentTimeMillis() >= bank.nextImport) bank.beginImport();
            return;
        }
        if (bank.polling || server.getTickCount() % 40 != 0) return;
        var online = server.getPlayerList().getPlayers().stream().map(ServerPlayer::getUUID).toList();
        bank.delivered.keySet().retainAll(online);
        if (online.isEmpty()) return;
        var before = Map.copyOf(bank.delivered);
        bank.polling = true;
        CompletableFuture.supplyAsync(() -> bank.ledger.onlineBalances(online),bank.worker).whenComplete((rows,error) ->
            server.execute(() -> {
                if (active != bank) return;
                bank.polling = false;
                if (error != null) { bank.warn(error); return; }
                rows.forEach((id,cents) -> {
                    ServerPlayer player = server.getPlayerList().getPlayer(id);
                    if (player != null && Objects.equals(bank.delivered.get(id),before.get(id)) && !Objects.equals(cents,before.get(id)))
                        bank.push(player,cents);
                });
            }));
    }
    static void stop() {
        var bank = active;
        active = null;
        if (bank != null) { bank.worker.shutdownNow(); bank.pool.close(); }
    }
}
