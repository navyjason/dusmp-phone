package net.dusmp.phone;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Resolves the UUID written into physical photograph items, including old world-local pictures. */
final class PrintedPictureCache {
    static final int MAX_BYTES = 2_800_000;
    private static final int CACHE_BYTES = 8 * 1024 * 1024;
    private record Cached(byte[] bytes, String hash) { }
    private final LinkedHashMap<UUID, Cached> recent = new LinkedHashMap<>(16,0.75f,true);
    private int usedBytes;
    private final HttpClient http;
    private final URI service;
    private final String token;

    PrintedPictureCache(HttpClient http, URI service, String token) {
        this.http = http;
        this.service = service;
        this.token = token;
    }

    byte[] read(Path worldPictures, UUID picture, String expectedHash) throws IOException, InterruptedException {
        synchronized (recent) {
            Cached hit = recent.get(picture);
            if (hit != null && (expectedHash == null || expectedHash.equals(hit.hash()))) return hit.bytes();
        }
        Path file = worldPictures.resolve(picture + ".webp");
        if (Files.isRegularFile(file)) {
            try (var input = Files.newInputStream(file)) {
                byte[] local = input.readNBytes(MAX_BYTES + 1);
                if (webp(local)) {
                    String hash = sha256(local);
                    if (expectedHash == null || expectedHash.equals(hash)) return remember(picture,local,hash);
                }
            }
        }
        if (service == null) throw new IOException("Picture is missing from this world and the phone service is offline");
        URI url = service.resolve("/v1/phone/prints/" + picture);
        HttpRequest request = HttpRequest.newBuilder(url).timeout(Duration.ofSeconds(5))
                .header("Authorization", "Bearer " + token).GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        byte[] image;
        try (var input = response.body()) {
            if (response.statusCode() != 200) throw new IOException("Unknown printed photograph");
            image = input.readNBytes(MAX_BYTES + 1);
        }
        String hash = response.headers().firstValue("X-Content-SHA256").orElse("");
        if (!webp(image) || !sha256(image).equals(hash)
                || (expectedHash != null && !expectedHash.equals(hash))) throw new IOException("Invalid print bytes");
        return remember(picture,image,hash);
    }

    private byte[] remember(UUID picture, byte[] image, String hash) {
        synchronized (recent) {
            var old = recent.put(picture,new Cached(image,hash));
            if (old != null) usedBytes -= old.bytes().length;
            usedBytes += image.length;
            while (usedBytes > CACHE_BYTES || recent.size() > 128) {
                usedBytes -= recent.pollFirstEntry().getValue().bytes().length;
            }
        }
        return image;
    }

    private static boolean webp(byte[] b) {
        return b.length >= 12 && b.length <= MAX_BYTES && b[0]=='R' && b[1]=='I' && b[2]=='F' && b[3]=='F'
                && b[8]=='W' && b[9]=='E' && b[10]=='B' && b[11]=='P';
    }

    private static String sha256(byte[] input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input)); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
