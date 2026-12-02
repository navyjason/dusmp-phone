package net.dusmp.phone;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

/** Run by test_phone_prints against its live HTTP fixture and two initially empty worlds. */
public final class PrintedPictureCacheCheck {
    public static void main(String[] args) throws Exception {
        var client = HttpClient.newHttpClient();
        URI url = URI.create(args[0]);
        var islands = new PrintedPictureCache(client, url, args[1]);
        var adventure = new PrintedPictureCache(client, url, args[2]);
        var picture = UUID.fromString(args[3]);
        var expected = args[4];
        Path root = Path.of(args[5]);
        Path first = root.resolve("islands/world/camerapture");
        Path second = root.resolve("adventure/world/camerapture");
        var original = islands.read(first, picture, expected);
        var remote = adventure.read(second, picture, null);
        if (!Arrays.equals(original, remote)) throw new AssertionError("Transferred print changed");
        if (Files.exists(first) || Files.exists(second)) throw new AssertionError("Canonical media duplicated onto world disk");
        Files.createDirectories(second);
        var oldId = UUID.randomUUID();
        Files.write(second.resolve(oldId + ".webp"), original);
        var offline = new PrintedPictureCache(client, null, null);
        if (!Arrays.equals(original, offline.read(second, oldId, null))) throw new AssertionError("Lost native local print");
        try {
            adventure.read(second, picture, "different");
            throw new AssertionError("Mismatched hash accepted");
        } catch (IOException expectedMismatch) { }
        try {
            adventure.read(second, UUID.fromString(args[6]), null);
            throw new AssertionError("Private gallery ID resolved as physical photograph");
        } catch (IOException expectedMissing) {
            if (Files.exists(second.resolve(args[6] + ".webp"))) throw new AssertionError("Unknown ID cached");
        }
    }
}
