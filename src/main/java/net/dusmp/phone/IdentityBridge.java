package net.dusmp.phone;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;

/** No target UUID comes from the client: this route always returns the actor's own card. */
final class IdentityBridge {
    static JsonObject document(ServerPlayer player){
        var result=new JsonObject();
        try{
            var api=Class.forName("com.arthou.ducard.api.DuCardProfiles");
            Object value=api.getMethod("ownDocument",ServerPlayer.class).invoke(null,player);
            result.addProperty("available",true);
            if(value instanceof Optional<?> profile && profile.isPresent()){
                result.add("profile",new Gson().toJsonTree(profile.get()));result.addProperty("complete",true);
            }else result.addProperty("complete",false);
        }catch(ClassNotFoundException absent){result.addProperty("available",false);}
        catch(ReflectiveOperationException error){result.addProperty("error","dusmp_phone.error.update_id");}
        return result;
    }
}
