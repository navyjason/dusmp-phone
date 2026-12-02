package net.dusmp.phone;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import me.chrr.camerapture.Camerapture;
import me.chrr.camerapture.net.clientbound.DownloadPartialPicturePacket;
import me.chrr.camerapture.net.clientbound.PictureErrorPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

public final class NetworkPictures {
    private record Download(UUID player, UUID picture) { }
    private static final Set<Download> pending = ConcurrentHashMap.newKeySet();
    private static ThreadPoolExecutor downloads;
    private static final int CHUNK = 65_536;

    static void start() {
        downloads = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(64),
                Thread.ofPlatform().daemon().name("DuSMP print download-", 0).factory());
    }

    static void stop() {
        if (downloads != null) downloads.shutdownNow();
        pending.clear();
    }

    public static void download(ServerPlayer player, UUID picture) {
        Download key = new Download(player.getUUID(), picture);
        if (!pending.add(key)) return;
        var repository = Backend.pictures;
        var world = player.server.getWorldPath(LevelResource.ROOT).resolve("camerapture");
        try {
            downloads.execute(() -> {
                try {
                    byte[] data = repository.read(world, picture, null);
                    for (int start = 0; start < data.length; start += CHUNK) {
                        if (player.hasDisconnected() || Thread.currentThread().isInterrupted()) return;
                        int end = Math.min(start + CHUNK, data.length);
                        var packet = new DownloadPartialPicturePacket(picture, Arrays.copyOfRange(data, start, end), data.length - end);
                        Camerapture.NETWORK.sendToClient(player, packet);
                        if (end < data.length) TimeUnit.MILLISECONDS.sleep(16);
                    }
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                } catch (Exception failed) {
                    if (!player.hasDisconnected()) Camerapture.NETWORK.sendToClient(player, new PictureErrorPacket(picture));
                } finally {
                    pending.remove(key);
                }
            });
        } catch (RejectedExecutionException full) {
            pending.remove(key);
            Camerapture.NETWORK.sendToClient(player, new PictureErrorPacket(picture));
        }
    }
}
