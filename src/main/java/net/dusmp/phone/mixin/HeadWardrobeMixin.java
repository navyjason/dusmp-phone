package net.dusmp.phone.mixin;

import com.google.gson.JsonObject;
import java.util.UUID;
import net.dusmp.phone.PhoneHeads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Null skin on an authoritative appearance explicitly selects the account skin.
 * A missing texture during login, download or disconnect carries no such meaning. */
@Pseudo
@Mixin(targets="dev.arthou.skins.client.Textures",remap=false)
abstract class HeadWardrobeMixin {
    @Inject(method="appearance",at=@At(value="CONSTANT",args="stringValue=skin",ordinal=0),require=0,remap=false)
    private static void dusmpPhone$appearance(JsonObject data,CallbackInfo callback){
        if(data.has("minecraft_uuid") && data.has("revision"))
            PhoneHeads.wardrobe(UUID.fromString(data.get("minecraft_uuid").getAsString()),
                    data.get("revision").getAsLong(),data.has("skin") && !data.get("skin").isJsonNull());
    }
}
