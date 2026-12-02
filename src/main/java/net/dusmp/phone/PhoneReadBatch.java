package net.dusmp.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Function;

/** Shares HTTP and tick-thread wakeups for concurrent read-only polls on one authenticated backend route. */
final class PhoneReadBatch implements AutoCloseable {
    private record Route(URI address,String bearer) {}
    private record Read(UUID id,UUID actor,String name,String team,JsonObject poll,
                        Function<JsonObject,Runnable> delivery,Runnable fallback) {}
    private record Group(Executor tick,List<Read> reads) {}
    private final Map<Route,Group> waiting=new HashMap<>();
    private final Map<Route,Long> unsupportedUntil=new HashMap<>();
    private final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("DuSMP phone poll timer").factory());
    private final ExecutorService workers=new ThreadPoolExecutor(3,3,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(64),
            Thread.ofPlatform().daemon().name("DuSMP phone polls-",0).factory());
    private final HttpClient http;
    private int outstanding;
    private boolean closed;

    PhoneReadBatch(HttpClient http){this.http=http;}

    synchronized boolean offer(URI address,String bearer,UUID id,UUID actor,String name,String team,
                               JsonObject poll,Executor tick,Function<JsonObject,Runnable> delivery,Runnable fallback){
        Route route=new Route(address,bearer);
        if(closed || System.nanoTime()<unsupportedUntil.getOrDefault(route,Long.MIN_VALUE))return false;
        if(outstanding>=64)throw new RejectedExecutionException();
        Group group=waiting.get(route);
        // Frame IDs originate at clients. A collision, or a reconnect with an old read in flight,
        // must never associate a reply with the other connection.
        if(group!=null && (group.tick!=tick || group.reads.stream().anyMatch(read->read.id.equals(id)||read.actor.equals(actor)))){
            flush(route,group);group=null;
        }
        if(group==null){
            group=new Group(tick,new ArrayList<>());waiting.put(route,group);
            Group created=group;clock.schedule(()->flush(route,created),15,TimeUnit.MILLISECONDS);
        }
        ++outstanding;
        group.reads.add(new Read(id,actor,name,team,poll,delivery,fallback));
        if(group.reads.size()==12)flush(route,group);
        return true;
    }

    private synchronized void flush(Route route,Group group){
        if(closed || !waiting.remove(route,group))return;
        workers.execute(()->publish(route,group));
    }

    private void publish(Route route,Group group){
        List<Runnable> deliveries=new ArrayList<>(group.reads.size());
        try{
            var items=new JsonArray();
            for(Read read:group.reads){
                var item=new JsonObject();item.addProperty("id",read.id.toString());
                item.addProperty("player",read.actor.toString());item.addProperty("name",read.name);
                item.addProperty("team",read.team);item.add("poll",read.poll);items.add(item);
            }
            var envelope=new JsonObject();envelope.add("items",items);
            var request=HttpRequest.newBuilder(route.address.resolve("/v1/phone/poll")).timeout(Duration.ofSeconds(20))
                    .header("Content-Type","application/json").header("Authorization","Bearer "+route.bearer)
                    .POST(HttpRequest.BodyPublishers.ofString(envelope.toString())).build();
            var response=http.send(request,HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()==404 || response.statusCode()==405){
                synchronized(this){unsupportedUntil.put(route,System.nanoTime()+TimeUnit.MINUTES.toNanos(1));}
                for(Read read:group.reads)read.fallback.run();
                return;
            }
            if(response.statusCode()!=200)throw new IllegalStateException("Poll request failed");
            Map<UUID,JsonObject> results=new HashMap<>();
            for(var entry:JsonParser.parseString(response.body()).getAsJsonObject().getAsJsonArray("items")){
                var item=entry.getAsJsonObject();
                UUID id=UUID.fromString(item.get("id").getAsString());
                if(results.put(id,item.get("result").getAsJsonObject())!=null)throw new IllegalStateException("Repeated poll ID");
            }
            if(results.size()!=group.reads.size() || group.reads.stream().anyMatch(read->!results.containsKey(read.id)))
                throw new IllegalStateException("Unexpected poll IDs");
            for(Read read:group.reads)deliveries.add(read.delivery.apply(results.get(read.id)));
        }catch(Exception unavailable){
            deliveries.clear();
            for(Read read:group.reads)deliveries.add(read.delivery.apply(Backend.failure("Phone network request failed")));
        }finally{
            synchronized(this){outstanding-=group.reads.size();}
        }
        group.tick.execute(()->deliveries.forEach(Runnable::run));
    }

    @Override public synchronized void close(){
        closed=true;waiting.clear();clock.shutdownNow();workers.shutdownNow();
    }
}
