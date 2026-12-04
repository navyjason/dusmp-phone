package net.dusmp.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Base64;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/** Read the previous world save once for the shared service. Leave its contents untouched. */
final class PaybroAccounts {
    private PaybroAccounts() {}

    static JsonArray snapshot(Path path) throws IOException {
        var accounts = new JsonArray();
        try (var input = Files.newInputStream(path)) {
            var root = NbtIo.readCompressed(input, NbtAccounter.create(4L * 1024 * 1024));
            var data = root.getCompound("data");
            if (!data.contains("accounts", Tag.TAG_LIST))
                throw new IOException("Unrecognized Paybro account save");
            var list = data.getList("accounts", Tag.TAG_COMPOUND);
            if (data.get("accounts") instanceof net.minecraft.nbt.ListTag original && original.size() != list.size())
                throw new IOException("Invalid Paybro account list");
            for (int i = 0; i < list.size(); i++) {
                var old = list.getCompound(i);
                byte[] salt = old.getByteArray("salt"), hash = old.getByteArray("hash");
                if (hash.length == 0 && salt.length == 0) continue;
                if (!old.hasUUID("id") || salt.length != 16 || hash.length != 32)
                    throw new IOException("Invalid legacy Paybro account");
                var row = new JsonObject();
                row.addProperty("id", old.getUUID("id").toString());
                row.addProperty("salt", Base64.getEncoder().encodeToString(salt));
                row.addProperty("hash", Base64.getEncoder().encodeToString(hash));
                accounts.add(row);
            }
        } catch (NoSuchFileException freshWorld) {
            return accounts;
        }
        return accounts;
    }
}
