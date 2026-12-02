package net.dusmp.testing.phone.mixin;

import com.google.gson.JsonObject;
import java.net.URI;
import java.util.UUID;
import net.dusmp.testing.phone.Fixture;
import net.dusmp.testing.phone.PhoneBenchmark;
import net.minecraft.server.level.ServerPlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets="net.dusmp.phone.Backend",remap=false)
public abstract class IsolatedPhone {
    @Shadow private static URI endpoint;
    @Shadow private static String token;
    @Redirect(method="dispatch",at=@At(value="FIELD",target="Lnet/dusmp/phone/Backend;endpoint:Ljava/net/URI;",opcode=Opcodes.GETSTATIC),require=2)
    private static URI fixtureEndpoint(ServerPlayer player,UUID id,String body,JsonObject smallIntent){
        return Fixture.actor(player)?Fixture.sink.endpoint():endpoint;
    }
    @Redirect(method="dispatch",at=@At(value="FIELD",target="Lnet/dusmp/phone/Backend;token:Ljava/lang/String;",opcode=Opcodes.GETSTATIC),require=1)
    private static String fixtureToken(ServerPlayer player,UUID id,String body,JsonObject smallIntent){
        return Fixture.actor(player)?Fixture.sink.token():token;
    }

    @Inject(method="fastWatch(Lnet/minecraft/server/level/ServerPlayer;Ljava/util/UUID;Ljava/lang/String;Lcom/google/gson/JsonObject;)Z",
            at=@At("RETURN"),require=0)
    private static void watchPath(ServerPlayer player,UUID id,String body,JsonObject intent,CallbackInfoReturnable<Boolean> result){
        PhoneBenchmark.watchPath(intent,result.getReturnValueZ());
    }
}
