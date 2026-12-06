package me.guivnf.mods.hats.common.world;

import me.guivnf.mods.hats.HatsMod;
import me.guivnf.mods.hats.common.config.HatsConfig;
import me.guivnf.mods.hats.common.hat.HatDefinition;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.hat.HatPool;
import me.guivnf.mods.hats.common.hat.HatRegistry;
import me.guivnf.mods.hats.common.hat.HatRarity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import org.jetbrains.annotations.Nullable;
import java.util.*;

public class HatsSavedData
        extends SavedData implements java.util.function.Supplier<CompoundTag>
{
    private static final String DATA_NAME = "hats_save";

    private final Map<UUID, PlayerHatData> playerData = new HashMap<>();
    private final Map<UUID, HatPart> entityHats = new HashMap<>();

    // Load-time rows are owned here and are never handed out through the public save API.
    private final Map<UUID, CompoundTag> untouchedEntityRows = new java.util.concurrent.ConcurrentHashMap<>();

    private static final Random RAND = new Random();

    private static final SavedData.Factory<HatsSavedData> FACTORY =
        new SavedData.Factory<>(HatsSavedData::new, HatsSavedData::load, null);

    public static HatsSavedData get(net.minecraft.world.level.Level level)
    {
        if (level instanceof ServerLevel serverLevel) {
            return serverLevel.getServer().overworld().getDataStorage()
                    .computeIfAbsent(FACTORY, DATA_NAME);
        }
        throw new IllegalStateException("HatsSavedData accessed on the wrong side");
    }

    public HatsConfig config()
    {
        return HatsMod.getConfig();
    }

    public PlayerHatData getOrCreatePlayer(UUID uuid)
    {
        boolean isNew = !playerData.containsKey(uuid);
        PlayerHatData data = playerData.computeIfAbsent(uuid, PlayerHatData::new);
        if (isNew) setDirty();
        return data;
    }

    @Nullable
    public PlayerHatData getPlayer(UUID uuid)
    {
        return playerData.get(uuid);
    }

    public boolean hasHat(UUID playerUuid, String hatName)
    {
        PlayerHatData data = playerData.get(playerUuid);
        return data != null && data.hasHat(hatName);
    }

    public void addHatToInventory(UUID playerUuid, HatPart hat)
    {
        getOrCreatePlayer(playerUuid).addHat(hat);
        setDirty();
    }

    public void equipHat(UUID playerUuid, HatPart hat)
    {
        getOrCreatePlayer(playerUuid).equipHat(hat);
        setDirty();
    }

    public void removeEquipped(UUID playerUuid)
    {
        PlayerHatData data = playerData.get(playerUuid);
        if (data != null) {
            data.equipHat(null);
            setDirty();
        }
    }

    public boolean removeOneFromInventory(UUID playerUuid, String hatName)
    {
        PlayerHatData data = playerData.get(playerUuid);
        if (data == null) return false;
        boolean removed = data.removeOne(hatName);
        if (removed) setDirty();
        return removed;
    }

    @Nullable
    public HatPart takeRandomHat(UUID playerUuid)
    {
        PlayerHatData data = playerData.get(playerUuid);
        if (data == null) return null;

        String seed = HatsMod.getConfig().randSeed;
        RAND.setSeed(Math.abs((seed + playerUuid).hashCode()) * 425480085L);
        HatPart taken = data.takeRandom(RAND);
        if (taken != null) setDirty();
        return taken;
    }

    @Nullable
    public HatPart takeRandomNonFavourite(UUID playerUuid)
    {
        PlayerHatData data = playerData.get(playerUuid);
        if (data == null) return null;

        String seed = HatsMod.getConfig().randSeed;
        RAND.setSeed(Math.abs((seed + playerUuid).hashCode()) * 425480085L);
        HatPart taken = data.takeRandomNonFavourite(RAND);
        if (taken != null) setDirty();
        return taken;
    }

    @Nullable
    public HatPart takeSpecificHat(UUID playerUuid, String hatName)
    {
        PlayerHatData data = playerData.get(playerUuid);
        if (data == null) return null;
        HatPart taken = data.takeSpecific(hatName);
        if (taken != null) setDirty();
        return taken;
    }

    public void setEntityHat(UUID entityUuid, @Nullable HatPart hat)
    {
        untouchedEntityRows.remove(entityUuid);
        if (hat == null) {
            entityHats.remove(entityUuid);
        } else {
            entityHats.put(entityUuid, hat);
        }
        setDirty();
    }

    @Nullable
    public HatPart getEntityHat(UUID entityUuid)
    {
        // Any caller holding this mutable value can change it without a setter.
        untouchedEntityRows.remove(entityUuid);
        return entityHats.get(entityUuid);
    }

    public Map<UUID, HatPart> getAllEntityHats()
    {
        // A retained view can expose any row, including after this call returns.
        untouchedEntityRows.clear();
        return Collections.unmodifiableMap(entityHats);
    }

    public Set<UUID> getEntityHatIds()
    {
        return Collections.unmodifiableSet(entityHats.keySet());
    }

    public int getEntityHatCount()
    {
        return entityHats.size();
    }

    public void assignMobHat(UUID entityUuid, String entityRegistryName)
    {
        if (entityHats.containsKey(entityUuid)) return;

        HatsConfig cfg = config();

        if (isEntityDisabled(cfg, entityRegistryName)) return;

        RAND.setSeed(Math.abs((cfg.randSeed + entityUuid).hashCode()) * 425480085L);

        HatRarity rarity = rollRarity(cfg, entityRegistryName);
        if (rarity == null) return;

        List<HatPool> pools = HatRegistry.getPoolsForRarity(rarity);
        if (pools.isEmpty()) return;

        List<HatDefinition> candidates = new ArrayList<>();
        for (HatPool pool : pools) {
            for (HatDefinition def : pool.hats) {
                if (cfg.hatBlacklist.contains(def.name)) continue;
                if (cfg.disableContributorHats && def.meta.contributorUuid != null) continue;
                candidates.add(def);
            }
        }
        if (candidates.isEmpty()) return;

        HatDefinition def = candidates.get(RAND.nextInt(candidates.size()));
        HatPart hat = new HatPart(def.name);
        hat.isShowing = true;
        hat.count = 1;
        def.attachAccessoriesToPart(hat, entityUuid, cfg);

        entityHats.put(entityUuid, hat);
        setDirty();
    }

    private static boolean isEntityDisabled(HatsConfig cfg, String entityRegistryName)
    {
        if (cfg.disabledEntities.isEmpty()) return false;

        int colon = entityRegistryName.indexOf(':');
        String namespace = colon >= 0 ? entityRegistryName.substring(0, colon) : entityRegistryName;

        for (String entry : cfg.disabledEntities) {
            if (entry.equals(entityRegistryName)) return true;
            if (entry.equals(namespace)) return true;
        }

        return false;
    }

    @org.jetbrains.annotations.Nullable
    private HatRarity rollRarity(HatsConfig cfg, String entityRegistryName)
    {
        double rateScale = cfg.entityHatChanceOverrides.containsKey(entityRegistryName)
            ? cfg.entityHatChanceOverrides.get(entityRegistryName) / Math.max(cfg.hatChance, 1e-9)
            : 1.0;

        double roll = RAND.nextDouble();
        double cumulative = 0.0;
        for (HatRarity rarity : HatRarity.values()) {
            cumulative += cfg.rarityChances.getOrDefault(rarity, 0.0) * rateScale;
            if (roll < cumulative) return rarity;
        }
        return null;
    }

    @Override
    public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider)
    {
        return saveRows(tag, false);
    }

    // Invoked only by our Fast Async World Save integration on the game thread.
    // The writer reads the snapshot but never mutates its children.
    @Override
    public CompoundTag get()
    {
        return saveRows(new CompoundTag(), true);
    }

    private CompoundTag saveRows(CompoundTag tag, boolean reuseUntouched)
    {
        ListTag players = new ListTag();
        for (PlayerHatData data : playerData.values()) {
            players.add(data.save());
        }
        tag.put("players", players);

        ListTag entityHatsList = new ListTag();
        for (Map.Entry<UUID, HatPart> entry : entityHats.entrySet()) {
            CompoundTag cached = reuseUntouched ? untouchedEntityRows.get(entry.getKey()) : null;
            entityHatsList.add(cached == null ? entityRow(entry.getKey(), entry.getValue()) : cached);
        }
        tag.put("entityHats", entityHatsList);

        return tag;
    }

    private static CompoundTag entityRow(UUID uuid, HatPart hat)
    {
        CompoundTag row = new CompoundTag();
        row.putUUID("uuid", uuid);
        row.put("hat", hat.save());
        return row;
    }

    public static HatsSavedData load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider provider)
    {
        HatsSavedData data = new HatsSavedData();

        if (tag.contains("players", Tag.TAG_LIST)) {
            ListTag players = tag.getList("players", Tag.TAG_COMPOUND);
            for (int i = 0; i < players.size(); i++) {
                PlayerHatData playerData = PlayerHatData.load(players.getCompound(i));
                data.playerData.put(playerData.owner, playerData);
            }
        }

        if (tag.contains("entityHats", Tag.TAG_LIST)) {
            ListTag entityHatsList = tag.getList("entityHats", Tag.TAG_COMPOUND);
            for (int i = 0; i < entityHatsList.size(); i++) {
                CompoundTag entry = entityHatsList.getCompound(i);
                UUID uuid = entry.getUUID("uuid");
                HatPart hat = HatPart.load(entry.getCompound("hat"));
                data.entityHats.put(uuid, hat);
                data.untouchedEntityRows.put(uuid, entityRow(uuid, hat));
            }
        }

        return data;
    }
}
