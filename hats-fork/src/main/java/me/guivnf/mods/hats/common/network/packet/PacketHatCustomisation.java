// Hats Renewed, modified for DuSMP on 2 December 2026. See NOTICE and COPYING.LESSER.
package me.guivnf.mods.hats.common.network.packet;

import dev.architectury.networking.NetworkManager;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.world.HatsSavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import me.guivnf.mods.hats.common.hat.HatAppearance;
import me.guivnf.mods.hats.common.network.NetworkHelper;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;

public class PacketHatCustomisation
{
    public static RegistryFriendlyByteBuf encode(HatPart hat)
    {
        RegistryFriendlyByteBuf buf = new net.minecraft.network.RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), net.minecraft.core.RegistryAccess.EMPTY);
        buf.writeBoolean(hat != null);
        if (hat != null) {
            buf.writeNbt(hat.save());
        }
        return buf;
    }

    public static void handle(RegistryFriendlyByteBuf buf, NetworkManager.PacketContext context)
    {
        HatPart hat = null;
        if (buf.readBoolean()) {
            CompoundTag tag = buf.readNbt();
            hat = tag != null ? HatPart.load(tag) : null;
        }

        HatPart finalHat = hat;
        context.queue(() -> {
            ServerPlayer player = (ServerPlayer) context.getPlayer();
            HatsSavedData data = HatsSavedData.get(player.serverLevel());

            if (finalHat == null) {
                data.removeEquipped(player.getUUID());
                data.setEntityHat(player.getUUID(), null);
            } else {
                var profile = data.getPlayer(player.getUUID());
                HatPart accepted = HatAppearance.equip(finalHat, profile == null ? List.of() : profile.inventory,
                    player.getAbilities().instabuild);
                if (accepted == null) {
                    NetworkHelper.syncInventory(player, data);
                    NetworkManager.sendToPlayer(player, me.guivnf.mods.hats.common.network.HatsNetwork.SYNC_ENTITY_HAT,
                        PacketSyncEntityHat.encode(player.getUUID(), data.getEntityHat(player.getUUID())));
                    return;
                }
                data.equipHat(player.getUUID(), accepted);
                data.setEntityHat(player.getUUID(), accepted);
            }

            NetworkHelper.broadcastEntityHat(player);
        });
    }
}
