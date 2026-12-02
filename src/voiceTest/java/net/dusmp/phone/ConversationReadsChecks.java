package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class ConversationReadsChecks {
    private static final UUID ME=UUID.randomUUID(),PEER=UUID.randomUUID();
    private static JsonObject row(long seq,UUID who){
        JsonObject row=new JsonObject();row.addProperty("seq",seq);row.addProperty("id","message-"+seq);
        row.addProperty("author",who.toString());return row;
    }
    private static JsonObject reply(boolean success){
        var r=new JsonObject();if(success)r.addProperty("read",true);else r.addProperty("error","Offline");return r;
    }
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static final class Sender implements PhonePoll.Sender {
        final List<JsonObject> requests=new ArrayList<>();Consumer<JsonObject> callback;
        public void request(String action,JsonObject params,Consumer<JsonObject> callback){
            check(action.equals("read"));requests.add(params);this.callback=callback;
        }
    }
    public static void main(String[] args){
        var receipts=new ConversationReads();var io=new Sender();
        var dm="dm:one";var group="group:two";
        receipts.displayed(dm,ME,List.of(row(1,ME)),0);receipts.tick(0,io);check(io.requests.isEmpty());
        receipts.displayed(dm,ME,List.of(row(3,ME),row(2,PEER),row(1,ME)),0);
        receipts.tick(0,io);check(io.requests.size()==1 && io.requests.getFirst().get("id").getAsString().equals("message-3"));
        var first=io.requests.getFirst();io.callback.accept(reply(false));
        receipts.displayed(group,ME,List.of(row(4,ME)),0);
        receipts.tick(500_000_000L,io);check(io.requests.size()==1);
        // No subsequent history is required, including after switching away from the first thread.
        receipts.tick(1_000_000_000L,io);check(first.equals(io.requests.getLast()));
        receipts.displayed(dm,ME,List.of(row(5,PEER),row(3,ME)),0);io.callback.accept(reply(true));
        receipts.tick(1_000_000_001L,io);check(io.requests.getLast().get("id").getAsString().equals("message-5"));
        io.callback.accept(reply(true));
        receipts.displayed(dm,ME,List.of(row(6,ME),row(5,PEER),row(3,ME)),0);
        receipts.displayed(dm,ME,List.of(row(6,ME),row(5,PEER)),0);
        receipts.tick(2_000_000_000L,io);check(io.requests.size()==3);
        // The entire page is own messages, but a peer message may be hidden below the oldest visible entry.
        List<JsonObject> gap=new ArrayList<>();for(int i=38;i>=14;i--)gap.add(row(i,ME));
        receipts.displayed(dm,ME,gap,0);receipts.tick(2_000_000_000L,io);check(io.requests.size()==4);
        var oldCallback=io.callback;
        receipts.displayed(dm,ME,List.of(row(7,PEER)),1);
        oldCallback.accept(reply(true));receipts.tick(2_000_000_001L,io);
        check(io.requests.size()==5 && io.requests.getLast().get("id").getAsString().equals("message-7"));
        var denied=new JsonObject();denied.addProperty("error","Conversation unavailable");io.callback.accept(denied);
        receipts.tick(60_000_000_000L,io);check(io.requests.size()==5);
        receipts.displayed(dm,ME,List.of(row(75,PEER)),1);
        receipts.clear();receipts.tick(60_000_000_001L,io);check(io.requests.size()==5);
        System.out.println("PASS: own heads, hidden incoming, coalescing, retries, switch/reopen, deletion, denial and logout.");
    }
}
