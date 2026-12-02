// Hats Renewed, modified for DuSMP on 2 December 2026. See NOTICE and COPYING.LESSER.
package me.guivnf.mods.hats.common.network.packet;

import dev.architectury.networking.NetworkManager;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.network.HatsNetwork;
import me.guivnf.mods.hats.common.trade.TradeErrorType;
import me.guivnf.mods.hats.common.trade.TradeExchange;
import me.guivnf.mods.hats.common.trade.TradeOffer;
import me.guivnf.mods.hats.common.trade.TradeOfferStore;
import me.guivnf.mods.hats.common.world.HatsSavedData;
import me.guivnf.mods.hats.common.world.PlayerHatData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class PacketSendTradeOffer
{
    public static RegistryFriendlyByteBuf encode(UUID receiverUuid, List<HatPart> senderHats, List<HatPart> receiverHats)
    {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), RegistryAccess.EMPTY);
        buf.writeUUID(receiverUuid);
        buf.writeInt(senderHats.size());
        for (HatPart h : senderHats) buf.writeNbt(h.save());
        buf.writeInt(receiverHats.size());
        for (HatPart h : receiverHats) buf.writeNbt(h.save());
        return buf;
    }

    public static void handle(RegistryFriendlyByteBuf buf, NetworkManager.PacketContext context)
    {
        UUID receiverUuid = buf.readUUID();
        List<HatPart> senderHats = readUnits(buf);
        List<HatPart> receiverHats = readUnits(buf);

        context.queue(() -> {
            ServerPlayer sender = (ServerPlayer) context.getPlayer();
            ServerPlayer receiver = sender.getServer().getPlayerList().getPlayer(receiverUuid);

            if (receiver == null || receiver.level() != sender.level()) {
                NetworkManager.sendToPlayer(sender, HatsNetwork.TRADE_ERROR,
                    PacketTradeError.encode(TradeErrorType.RECEIVER_OFFLINE));
                return;
            }
            if (senderHats.isEmpty() && receiverHats.isEmpty()) {
                NetworkManager.sendToPlayer(sender, HatsNetwork.TRADE_ERROR,
                    PacketTradeError.encode(TradeErrorType.EMPTY_OFFER));
                return;
            }

            double range = TradeOfferStore.TRADE_RANGE_BLOCKS;
            if (receiver.distanceToSqr(sender) > range * range) {
                NetworkManager.sendToPlayer(sender, HatsNetwork.TRADE_ERROR,
                    PacketTradeError.encode(TradeErrorType.OUT_OF_RANGE));
                return;
            }

            HatsSavedData data = HatsSavedData.get(sender.serverLevel());
            PlayerHatData senderData   = data.getOrCreatePlayer(sender.getUUID());
            PlayerHatData receiverData = data.getOrCreatePlayer(receiverUuid);

            TradeExchange exchange;
            try {
                exchange = TradeExchange.prepare(senderData, senderHats, receiverData, receiverHats);
            } catch (TradeExchange.Unavailable failure) {
                NetworkManager.sendToPlayer(sender, HatsNetwork.TRADE_ERROR, PacketTradeError.encode(failure.type, failure.hat));
                return;
            }

            UUID offerId = UUID.randomUUID();
            TradeOffer offer = new TradeOffer(offerId,
                sender.getUUID(), sender.getGameProfile().getName(),
                receiverUuid, receiver.getGameProfile().getName(),
                exchange.offered(), exchange.requested(),
                System.currentTimeMillis());

            TradeOfferStore.CreateResult result = TradeOfferStore.get().addOffer(offer);
            if (result == TradeOfferStore.CreateResult.DUPLICATE) {
                NetworkManager.sendToPlayer(sender, HatsNetwork.TRADE_ERROR,
                    PacketTradeError.encode(TradeErrorType.DUPLICATE_OFFER));
                return;
            }

            TradeOfferStore.get().closeSession(sender.getUUID());

            NetworkManager.sendToPlayer(receiver, HatsNetwork.INCOMING_TRADE_OFFER,
                PacketIncomingTradeOffer.encode(offer));
        });
    }

    private static List<HatPart> readUnits(RegistryFriendlyByteBuf buf) {
        int count = buf.readInt();
        // Every encoded NBT value occupies at least one byte.
        if (count < 0 || count > buf.readableBytes()) throw new io.netty.handler.codec.DecoderException("Invalid hat trade quantity");
        List<HatPart> units = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            CompoundTag tag = buf.readNbt();
            if (tag != null) units.add(HatPart.load(tag));
        }
        return units;
    }
}
