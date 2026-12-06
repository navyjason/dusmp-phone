package me.guivnf.mods.hats.common.world;

import java.util.UUID;
import java.util.function.Supplier;
import me.guivnf.mods.hats.common.hat.HatPart;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

public final class HatsSnapshotCheck {
    public static void main(String[] args) {
        UUID entity = new UUID(0, 1);
        UUID player = new UUID(0, 2);
        HatsSavedData seed = new HatsSavedData();
        HatPart cap = new HatPart("cap");
        cap.accessories.add(new HatPart("feather"));
        seed.setEntityHat(entity, cap);
        seed.addHatToInventory(player, new HatPart("crown"));
        CompoundTag legacy = seed.save(new CompoundTag(), null);
        row(legacy).getCompound("hat").remove("favourite");
        HatsSavedData hats = HatsSavedData.load(legacy, null);
        Supplier<CompoundTag> writer = hats;

        CompoundTag expected = hats.save(new CompoundTag(), null);
        CompoundTag queued = writer.get();
        require(queued.equals(expected), "Legacy rows must match native save normalization");
        require(hats.getEntityHatIds().contains(entity), "An entity ID was lost");
        require(row(queued) == row(writer.get()), "Looking up IDs discarded the cached row");
        row(hats.save(new CompoundTag(), null)).getCompound("hat").putString("name", "edited");
        require(writer.get().equals(expected), "An ordinary save exposed a cached row");

        hats.getEntityHat(entity).accessories.getFirst().name = "ribbon";
        hats.getPlayer(player).tokens = 12;
        CompoundTag edited = writer.get();
        require(edited.equals(hats.save(new CompoundTag(), null)) && !edited.equals(expected),
                "A live entity or player edit was missed");
        require(queued.equals(expected), "Editing live data changed an earlier snapshot");

        HatsSavedData reloaded = HatsSavedData.load(edited, null);
        var retained = reloaded.getAllEntityHats();
        CompoundTag beforeEdit = reloaded.get();
        retained.get(entity).count++;
        require(!reloaded.get().equals(beforeEdit), "The retained map returned a stale hat");
        HatPart replacement = new HatPart("top hat");
        reloaded.setEntityHat(entity, replacement);
        replacement.isFavourite = true;
        require(row(reloaded.get()).getCompound("hat").getBoolean("favourite"), "Missed a setter alias");
        reloaded.setEntityHat(entity, null);
        require(reloaded.get().getList("entityHats", Tag.TAG_COMPOUND).isEmpty(), "Removed hat was saved");
    }

    private static CompoundTag row(CompoundTag snapshot) {
        ListTag rows = snapshot.getList("entityHats", Tag.TAG_COMPOUND);
        require(rows.size() == 1, "Expected one entity hat");
        return rows.getCompound(0);
    }

    private static void require(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
