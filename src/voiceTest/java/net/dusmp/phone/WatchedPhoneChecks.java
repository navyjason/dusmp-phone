package net.dusmp.phone;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

final class WatchedPhoneChecks {
    static void run()throws Exception{
        var q=new JsonObject();q.addProperty("action","pulse");q.addProperty("watch",true);
        if(!Backend.isWatch(q,2048)||Backend.isWatch(q,2049))throw new AssertionError("Wrong fast-path size");
        q.addProperty("watch","true");if(Backend.isWatch(q,20))throw new AssertionError("Invalid watch allowed");
        q.addProperty("watch",true);q.addProperty("action","send");if(Backend.isWatch(q,20)||Backend.isWatch(null,20))throw new AssertionError("Mutation selected");
        var actor=UUID.randomUUID();var pending=UUID.randomUUID();var privateMessages=new JsonObject();
        record PlayerWithReusedId(int id){}
        var oldEntity=new PlayerWithReusedId(41);var respawned=new PlayerWithReusedId(41);
        var locks=Backend.<PlayerWithReusedId,Boolean>perEntity();
        locks.put(oldEntity,true);locks.put(respawned,true);locks.remove(oldEntity);
        if(!locks.containsKey(respawned)||locks.containsKey(oldEntity))throw new AssertionError("Reused entity ID released another session");
        privateMessages.addProperty("team","Harbor-only");
        var oldReplies=new ArrayList<JsonObject>();var newReplies=new ArrayList<JsonObject>();
        var old=connection(actor,"Harbor",oldReplies);var newer=connection(actor,"Forest",newReplies);
        var unlocks=new AtomicInteger();
        long start=10L,expired=start+WatchedPhone.INTEREST_NANOS;
        old.warm("Harbor",start);newer.warm("Forest",start);
        if(old.active(expired)||old.begin(pending,expired))throw new AssertionError("Idle watchers must revalidate");
        old.warm("Harbor",expired);
        if(!old.begin(pending,expired)||old.begin(UUID.randomUUID(),expired)||!old.assertion().equals("Harbor"))throw new AssertionError("Request ownership");
        old.membership("Forest");old.finish(pending,privateMessages,unlocks::incrementAndGet);
        if(!oldReplies.getFirst().has("error")||oldReplies.getFirst().has("team"))throw new AssertionError("Revoked old team disclosure");
        if(!old.begin(pending,expired))throw new AssertionError("Lease not released");
        old.close(false);old.finish(pending,privateMessages,unlocks::incrementAndGet);
        if(oldReplies.size()!=1||!newReplies.isEmpty()||unlocks.get()!=1||old.begin(UUID.randomUUID(),expired))throw new AssertionError("Stale transfer delivery");
        if(!newer.begin(pending,start))throw new AssertionError("New connection cannot reuse request ID");
        newer.close(true);newer.finish(pending,privateMessages,unlocks::incrementAndGet);
        if(newReplies.size()!=1||!newReplies.getFirst().has("error")||newReplies.getFirst().has("team"))throw new AssertionError("Clone did not retire pending work");
        System.out.println("Verified watched pulse classification, lifetime and audience across transfer, changed Team membership, and respawn.");
    }
    static WatchedPhone connection(UUID same,String team,List<JsonObject> replies){
        return new WatchedPhone(URI.create("http://127.0.0.1:7777/v1/phone"),"test",same,"Harbor",team,null,
                frame->replies.add(JsonParser.parseString(new Wire.Assembly().accept(frame)).getAsJsonObject()));
    }
}
