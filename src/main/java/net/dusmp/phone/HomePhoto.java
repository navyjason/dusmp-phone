package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.renderer.texture.DynamicTexture;

/** One private thumbnail per handset opening, retained when a child app returns to Home. */
final class HomePhoto {
    private static String lastShown = "";
    private static Opening opening = new Opening("");

    private static final class Opening {
        final String previous;
        String asset = "", thumbnail = "";
        boolean pending, resolved, unavailable;
        long retryAt;
        int retrySeconds;

        Opening(String previous) {
            this.previous = previous;
        }

        void request() {
            if (pending || resolved || System.nanoTime() < retryAt || !Handset.idle()) return;
            pending = true;
            var request = new JsonObject();
            request.addProperty("homePhoto", true);
            request.addProperty("thumb", true);
            if (!previous.isEmpty()) request.addProperty("previous", previous);
            Handset.request("open", request, response -> {
                if (opening != this) return;
                pending = false;
                if (response.has("error")) {
                    unavailable = true;
                    // A server running the older open API expects an explicit asset ID.
                    resolved = "Attachment unavailable".equals(PhoneScreen.str(response, "error"));
                    retrySeconds = retrySeconds == 0 ? 1 : Math.min(16, 2 * retrySeconds);
                    retryAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(retrySeconds);
                    return;
                }
                asset = PhoneScreen.str(response, "asset");
                thumbnail = PhoneScreen.str(response, "data");
                unavailable = !asset.isEmpty() && thumbnail.isEmpty();
                resolved = true;
            });
        }
    }

    private Opening view;
    private PhoneThumbs.Thumb image;
    private boolean decoding;
    private int generation, decodeAttempts;
    private long decodeAfter;

    static void beginOpening() {
        opening = new Opening(lastShown);
    }

    static void clearSession() {
        lastShown = "";
        opening = new Opening("");
    }

    static void galleryChanged(String action, JsonObject request, JsonObject response) {
        if (response.has("error")) return;
        if (action.equals("unsave")) {
            if (opening.pending || opening.asset.equals(PhoneScreen.str(request, "asset"))) beginOpening();
        } else if (opening.resolved && opening.asset.isEmpty()
                && (action.equals("save") || action.equals("upload") && "photo".equals(PhoneScreen.str(request, "type")))) {
            beginOpening();
        }
    }

    void tick() {
        var current = opening;
        if (view != current) {
            removed();
            view = current;
        }
        if (!current.resolved) {
            current.request();
            return;
        }
        if (current.thumbnail.isEmpty() || image != null || decoding || decodeAttempts >= 3
                || System.nanoTime() < decodeAfter) return;
        decoding = true;
        int expected = generation;
        PhotoTextures.decode(current.thumbnail, () -> generation == expected && opening == current, pixels -> {
            decoding = false;
            var texture = Handset.mc.getTextureManager().register("dusmp_home_photo", new DynamicTexture(pixels));
            image = new PhoneThumbs.Thumb(texture, pixels.getWidth(), pixels.getHeight(), "photo");
        }, () -> {
            decoding = false;
            decodeAttempts++;
            decodeAfter = System.nanoTime() + TimeUnit.SECONDS.toNanos(decodeAttempts);
        });
    }

    PhoneThumbs.Thumb image() {
        if (image == null || view != opening) return null;
        lastShown = view.asset;
        return image;
    }

    String hint() {
        if (opening.unavailable || view == opening && decodeAttempts >= 3) return "Photo unavailable";
        if (opening.resolved && opening.asset.isEmpty()) return "No photos yet";
        return view == opening && image != null ? "" : "Loading photo…";
    }

    void removed() {
        generation++;
        if (image != null) Handset.mc.getTextureManager().release(image.texture());
        image = null;
        view = null;
        decoding = false;
        decodeAttempts = 0;
        decodeAfter = 0L;
    }
}
