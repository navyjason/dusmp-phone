package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.function.Consumer;

/** Older phone services return notification cursors from a separate home request. */
final class PhonePoll {
    interface Sender { void request(String action,JsonObject params,Consumer<JsonObject> response); }
    record Read(String action,JsonObject params,Consumer<JsonObject> response) {
        void send(Sender sender){sender.request(action,params,response);}
    }
    static void send(JsonObject cursors, Sender sender, Consumer<JsonObject> call,
                     Consumer<JsonObject> notifications,Runnable complete){
        send(cursors,null,sender,call,notifications,complete);
    }
    static void send(JsonObject cursors,Read history,Sender sender,Consumer<JsonObject> call,
                     Consumer<JsonObject> notifications,Runnable complete){
        if(history!=null)cursors.add("history",history.params);
        sender.request("pulse",cursors,reply->{
            call.accept(reply);
            if(history!=null){
                if(reply.has("history")&&reply.get("history").isJsonObject())history.response.accept(reply.getAsJsonObject("history"));
                else if(reply.has("call"))history.send(sender);
                else history.response.accept(reply);
            }
            if(reply.has("events")){notifications.accept(reply);complete.run();}
            else if(reply.has("call")){
                var fallback=cursors.deepCopy();fallback.remove("op");fallback.remove("history");
                sender.request("home",fallback,home->{notifications.accept(home);complete.run();});
            }else complete.run();
        });
    }
}
