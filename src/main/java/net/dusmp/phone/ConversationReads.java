package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/** Monotonic coverage of authorized, newest-first private histories for this connection. */
final class ConversationReads {
    private static final int PAGE_SIZE=25;
    private final LinkedHashMap<String,Room> rooms=new LinkedHashMap<>(16,.75f,true);
    private boolean hasWork;
    private static final class Room {
        long observed, revision, retryAt;
        int failures;
        JsonObject pending, inFlight;
    }

    void clear(){rooms.clear();hasWork=false;}

    void displayed(String thread,UUID player,List<JsonObject> page,long revision) {
        if(!thread.startsWith("dm:") && !thread.startsWith("group:"))return;
        Room room=rooms.computeIfAbsent(thread,unused->new Room());
        if(room.revision!=revision){
            // A deleted target must be replaced with a message the server still recognizes.
            rooms.put(thread,room=new Room());room.revision=revision;
        }
        if(!page.isEmpty()){
            JsonObject head=page.getFirst();
            long newest=head.get("seq").getAsLong();
            if(newest>room.observed){
                // A full page that misses the previous head can hide an incoming message below 25 own sends.
                boolean needsRead=page.size()>=PAGE_SIZE && page.getLast().get("seq").getAsLong()>room.observed+1;
                for(JsonObject row:page){
                    if(row.get("seq").getAsLong()<=room.observed)break;
                    if(!player.toString().equals(row.get("author").getAsString())){needsRead=true;break;}
                }
                if(needsRead){
                    var target=new JsonObject();target.addProperty("thread",thread);target.add("id",head.get("id"));
                    target.addProperty("op",UUID.randomUUID().toString());room.pending=target;hasWork=true;
                }
                room.observed=newest;
            }
        }
        // Retain every outstanding receipt; limit the memory used for rooms with no pending work.
        if(rooms.size()>64){
            var old=rooms.values().iterator();
            while(rooms.size()>64 && old.hasNext())if(old.next().pending==null)old.remove();
        }
    }

    void tick(long now,PhonePoll.Sender sender){
        if(!hasWork)return;
        boolean outstanding=false;
        for(var entry:rooms.entrySet()){
            Room room=entry.getValue();
            if(room.pending==null)continue;
            outstanding=true;
            if(room.inFlight!=null || (room.failures>0 && now-room.retryAt<0))continue;
            JsonObject target=room.pending;room.inFlight=target;
            String thread=entry.getKey();
            sender.request("read",target.deepCopy(),reply->{
                if(rooms.get(thread)!=room)return;
                room.inFlight=null;
                if(reply.has("read") && reply.get("read").getAsBoolean()){
                    if(room.pending==target)room.pending=null;
                    room.failures=0;room.retryAt=0;
                }else if(reply.has("error") && "Conversation unavailable".equals(reply.get("error").getAsString())){
                    rooms.remove(thread);
                }else{
                    room.failures=Math.min(6,room.failures+1);
                    room.retryAt=now+(1L<<(room.failures-1))*1_000_000_000L;
                }
            });
            return;
        }
        hasWork=outstanding;
    }
}
