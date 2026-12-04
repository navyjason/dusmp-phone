package net.dusmp.phone;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

final class Wire {
    static final int LIMIT = 4_000_000;
    static final int PART = 24_000;
    record Frame(UUID id, int offset, int size, byte[] bytes) implements CustomPacketPayload {
        static final Type<Frame> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"frame"));
        static final StreamCodec<RegistryFriendlyByteBuf,Frame> CODEC = StreamCodec.of((buf, frame) -> {
            buf.writeUUID(frame.id); buf.writeVarInt(frame.offset); buf.writeVarInt(frame.size); buf.writeByteArray(frame.bytes);
        }, buf -> new Frame(buf.readUUID(),buf.readVarInt(),buf.readVarInt(),buf.readByteArray(PART)));
        public Type<Frame> type() { return TYPE; }
    }
    static void register(RegisterPayloadHandlersEvent event) {
        ContactCards.register(event);
        IdentityBridge.register(event);
        HeldPhones.register(event);
        event.registrar("1").optional().executesOn(net.neoforged.neoforge.network.registration.HandlerThread.NETWORK).playBidirectional(Frame.TYPE, Frame.CODEC, (frame, context) -> {
            if (context.player() instanceof ServerPlayer player) Backend.receive(player,frame);
            else context.enqueueWork(() -> Handset.receive(frame));
        });
    }
    static void send(UUID id, String json, Consumer<Frame> consumer) {
        byte[] all=json.getBytes(StandardCharsets.UTF_8);
        if (all.length>LIMIT) throw new IllegalArgumentException("Attachment exceeds transfer limit");
        if (all.length == 0) return;
        if (all.length <= PART) {
            consumer.accept(new Frame(id, 0, all.length, all));
            return;
        }
        for (int i=0;i<all.length;i+=PART) {
            consumer.accept(new Frame(id,i,all.length,java.util.Arrays.copyOfRange(all,i,Math.min(all.length,i+PART))));
        }
    }
    static final class Assembly {
        private UUID id;
        private int size;
        private long started;
        private ByteArrayOutputStream bytes;
        String accept(Frame f) {
            if (f.offset==0) {
                if (f.size<1 || f.size>LIMIT) return null;
                if (f.size <= PART && f.bytes.length == f.size) {
                    bytes = null;
                    return new String(f.bytes, StandardCharsets.UTF_8);
                }
                id=f.id; size=f.size; bytes=new ByteArrayOutputStream(Math.min(size,PART));
                started=System.nanoTime();
            }
            if (bytes==null || !f.id.equals(id) || f.size!=size || f.offset!=bytes.size()
                    || f.bytes.length!=Math.min(size-f.offset,PART) || System.nanoTime()-started>15_000_000_000L) {
                bytes=null; return null;
            }
            bytes.writeBytes(f.bytes);
            if (bytes.size()!=size) return null;
            String value=bytes.toString(StandardCharsets.UTF_8);
            bytes=null;
            return value;
        }
    }
    static void reply(ServerPlayer player, UUID request, String json) {
        send(request,json,f -> PacketDistributor.sendToPlayer(player,f));
    }
}
