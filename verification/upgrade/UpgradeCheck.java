import com.google.gson.*;
import io.netty.buffer.Unpooled;
import java.lang.reflect.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** Loads both released phone implementations in separate class loaders over one shared Minecraft runtime. */
public class UpgradeCheck {
    static final UUID OWNER=UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");
    static final UUID PEER=UUID.fromString("11111111-2222-4333-8444-555555555555");
    static final String TOKEN="isolated-upgrade-role";
    static final HttpClient HTTP=HttpClient.newHttpClient();
    static JsonObject props(String... fields){
        JsonObject result=new JsonObject();for(int i=0;i<fields.length;i+=2)result.addProperty(fields[i],fields[i+1]);return result;
    }
    static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    static String str(JsonObject data,String name){return data.get(name).getAsString();}
    static Method method(Class<?> type,String name,Class<?>... params)throws Exception{
        Method m=type.getDeclaredMethod(name,params);m.setAccessible(true);return m;
    }
    static Object construct(Class<?> type,Class<?>[] types,Object... args)throws Exception{
        var ctor=type.getDeclaredConstructor(types);ctor.setAccessible(true);return ctor.newInstance(args);
    }
    static final class Release extends URLClassLoader {
        final Class<?> wire,frame,assembly,poll,sender;
        final StreamCodec<RegistryFriendlyByteBuf,Object> codec;
        @SuppressWarnings("unchecked")
        Release(Path jar)throws Exception{
            super(new URL[]{jar.toUri().toURL()},UpgradeCheck.class.getClassLoader());
            wire=phone("Wire");frame=phone("Wire$Frame");assembly=phone("Wire$Assembly");poll=phone("PhonePoll");sender=phone("PhonePoll$Sender");
            require(Path.of(wire.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath().equals(jar.toRealPath()),"Wrong jar");
            Field f=frame.getDeclaredField("CODEC");f.setAccessible(true);codec=(StreamCodec<RegistryFriendlyByteBuf,Object>)f.get(null);
        }
        Class<?> phone(String simple)throws Exception{return Class.forName("net.dusmp.phone."+simple,true,this);}
        boolean modern(){return Arrays.stream(poll.getDeclaredMethods()).anyMatch(m->m.getName().equals("send") && m.getParameterCount()==6);}
        String transfer(Release target,UUID id,String body)throws Exception{
            ArrayList<Object> frames=new ArrayList<>();
            method(wire,"send",UUID.class,String.class,Consumer.class).invoke(null,id,body,(Consumer<Object>)frames::add);
            Object incoming=construct(target.assembly,new Class<?>[0]);
            String decoded=null;
            for(Object f:frames){
                var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),null);
                try{
                    codec.encode(buf,f);var peerFrame=target.codec.decode(buf);
                    require(!buf.isReadable(),"Unread wire bytes");
                    decoded=(String)method(target.assembly,"accept",target.frame).invoke(incoming,peerFrame);
                }finally{buf.release();}
            }
            require(body.equals(decoded),"Framing changed payload");return decoded;
        }
    }
    final Release client,server;
    final URI endpoint;
    final List<String> operations=new ArrayList<>();
    int handledBatches,standalone;
    final Object batch;
    UpgradeCheck(Release client,Release server,URI uri)throws Exception{
        this.client=client;this.server=server;endpoint=uri;
        batch=server.modern()?construct(server.phone("PhoneReadBatch"),new Class<?>[]{HttpClient.class},HTTP):null;
    }
    JsonObject direct(UUID who,String body)throws Exception{
        standalone++;
        var req=HttpRequest.newBuilder(endpoint).header("Authorization","Bearer "+TOKEN).header("Content-Type","application/json")
                .header("X-Player-UUID",who.toString()).header("X-Player-Name",who.equals(OWNER)?"Harbor":"Mira").header("X-Player-Team","")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var result=HTTP.send(req,HttpResponse.BodyHandlers.ofString());
        require(result.statusCode()==200,result.body());return JsonParser.parseString(result.body()).getAsJsonObject();
    }
    JsonObject call(UUID who,String action,JsonObject params)throws Exception{
        operations.add(action);
        UUID id=UUID.randomUUID();params.addProperty("action",action);params.addProperty("op",id.toString());
        String payload=client.transfer(server,id,params.toString());
        JsonObject query=JsonParser.parseString(payload).getAsJsonObject(),result;
        if(batch!=null && action.equals("pulse") && query.has("watch")){
            var data=new CompletableFuture<JsonObject>();var batchType=batch.getClass();
            Function<JsonObject,Runnable> deliver=r->()->data.complete(r);
            Runnable legacy=()->{try{data.complete(direct(who,payload));}catch(Exception e){data.completeExceptionally(e);}};
            var offer=method(batchType,"offer",URI.class,String.class,UUID.class,UUID.class,String.class,String.class,JsonObject.class,Executor.class,Function.class,Runnable.class);
            boolean accepted=(boolean)offer.invoke(batch,endpoint,TOKEN,id,who,"Harbor","",query,(Executor)Runnable::run,deliver,legacy);
            if(accepted)handledBatches++;else legacy.run();result=data.get(8,TimeUnit.SECONDS);
        }else result=direct(who,payload);
        return JsonParser.parseString(server.transfer(client,id,result.toString())).getAsJsonObject();
    }
    JsonObject[] watch(String thread)throws Exception{
        JsonObject[] seen=new JsonObject[3];boolean[] done={false};
        JsonObject q=new JsonObject();q.addProperty("watch",true);q.addProperty("globalSeq",0);q.addProperty("teamSeq",0);q.addProperty("team","");
        JsonObject selected=props("thread",thread);
        Object send=java.lang.reflect.Proxy.newProxyInstance(client,new Class<?>[]{client.sender},(p,m,a)->{
            ((Consumer<JsonObject>)a[2]).accept(call(OWNER,(String)a[0],(JsonObject)a[1]));return null;
        });
        Consumer<JsonObject> calls=r->seen[0]=r,events=r->seen[1]=r,history=r->seen[2]=r;
        Runnable finish=()->done[0]=true;
        if(client.modern()){
            Class<?> read=client.phone("PhonePoll$Read");
            var req=construct(read,new Class<?>[]{String.class,JsonObject.class,Consumer.class},"history",selected,history);
            method(client.poll,"send",JsonObject.class,read,client.sender,Consumer.class,Consumer.class,Runnable.class)
                    .invoke(null,q,req,send,calls,events,finish);
        }else{
            method(client.poll,"send",JsonObject.class,client.sender,Consumer.class,Consumer.class,Runnable.class)
                    .invoke(null,q,send,calls,events,finish);
            history.accept(call(OWNER,"history",selected));
        }
        require(done[0]&&seen[0].has("call")&&seen[1].has("events")&&seen[2].has("messages"),"Missing phone response");
        return seen;
    }
    static JsonObject find(JsonObject history,String id){
        for(var item:history.getAsJsonArray("messages")){var row=item.getAsJsonObject();if(str(row,"id").equals(id))return row;}
        throw new AssertionError("Missing selected message "+id);
    }
    void run(Path state,String phase)throws Exception{
        var current=call(OWNER,"home",props());var other=call(PEER,"home",props());
        String number=str(current,"number"),peerNumber=str(other,"number");
        require(number.matches("[0-9]{3}") && !number.equals(peerNumber),"Number allocation");
        String thread=str(call(OWNER,"dm",props("number",peerNumber)),"thread");
        JsonObject saved;
        if(Files.exists(state)){
            saved=JsonParser.parseString(Files.readString(state)).getAsJsonObject();
            require(str(saved,"number").equals(number) && str(saved,"peerNumber").equals(peerNumber) && str(saved,"thread").equals(thread),"Upgrade changed identity");
        }else{
            String original=str(call(PEER,"send",props("thread",thread,"text","Meet by the docks")),"id");
            saved=props("number",number,"peerNumber",peerNumber,"thread",thread,"original",original);
        }
        JsonObject history=watch(thread)[2];String original=str(saved,"original");
        require(str(find(history,original),"text").equals("Meet by the docks"),"Original text missing");
        if(saved.has("reply"))require(str(find(history,str(saved,"reply")),"reply").equals(original),"Pre-upgrade reply missing");
        String reply=str(call(OWNER,"send",props("thread",thread,"text",phase,"reply",original)),"id");
        var replyRow=find(call(PEER,"history",props("thread",thread)),reply);
        require(str(replyRow,"quoted").equals("Meet by the docks")&&str(replyRow,"reply").equals(original),"Wrong quote");
        saved.addProperty("reply",reply);Files.writeString(state,saved.toString());
        call(OWNER,"pulse",props());call(PEER,"pulse",props());
        String id=str(call(PEER,"dial",props("thread",thread)),"call");
        operations.clear();JsonObject[] observed=watch(thread);
        require(str(observed[0],"call").equals(id)&&str(observed[0],"state").equals("ringing"),"Ring was not delivered");
        require(str(find(observed[2],reply),"quoted").equals("Meet by the docks"),"Open thread did not update");
        List<String> ringOps=List.copyOf(operations);
        require(str(call(OWNER,"answer",props("call",id)),"state").equals("joined"),"Could not answer");
        require(call(PEER,"pulse",props()).getAsJsonArray("participants").asList().stream().allMatch(v->str(v.getAsJsonObject(),"state").equals("joined")),"Peer did not see acceptance");
        call(OWNER,"leave_call",props("call",id));require(call(PEER,"pulse",props()).get("call").isJsonNull(),"Call did not end");
        var receipt=props("phase",phase,"number",number,"peerNumber",peerNumber,"thread",thread,"original",original,"reply",reply,"visibleRingHistoryRequests",String.join(",",ringOps));
        receipt.addProperty("batchOffersAccepted",handledBatches);receipt.addProperty("singleHTTP",standalone);
        System.out.println("UPGRADE_RESULT "+receipt);
    }
    public static void main(String[] args)throws Exception{
        try(var client=new Release(Path.of(args[0]));var server=new Release(Path.of(args[1]))){
            // Exercise the one-frame limit and a UTF-8 character split across two frames.
            for (String body : List.of("a".repeat(23_999), "b".repeat(24_000),
                    "c".repeat(24_001), "d".repeat(23_999) + "\uD83C\uDF0D")) {
                client.transfer(server, UUID.randomUUID(), body);
                server.transfer(client, UUID.randomUUID(), body);
            }
            var check=new UpgradeCheck(client,server,URI.create(args[2]));
            try{check.run(Path.of(args[3]),args[4]);}finally{if(check.batch!=null)((AutoCloseable)check.batch).close();}
        }
    }
}
