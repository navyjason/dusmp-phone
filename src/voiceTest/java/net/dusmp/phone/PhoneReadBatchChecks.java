package net.dusmp.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

final class PhoneReadBatchChecks {
    static void run() throws Exception {
        var web=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var batches=new CopyOnWriteArrayList<Integer>();
        web.createContext("/v1/phone/poll",exchange->{
            var input=JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8))
                    .getAsJsonObject().getAsJsonArray("items");
            String bearer=exchange.getRequestHeaders().getFirst("Authorization");
            if(bearer.equals("Bearer older")){
                exchange.sendResponseHeaders(404,-1);exchange.close();return;
            }
            batches.add(input.size());var output=new JsonArray();var seen=new HashSet<String>();
            for(int i=input.size()-1;i>=0;i--){
                var item=input.get(i).getAsJsonObject();
                if(!seen.add(item.get("id").getAsString()))throw new AssertionError("Duplicate group id");
                var res=new JsonObject();res.add("player",item.get("player"));res.addProperty("authorization",bearer);
                var encoded=new JsonObject();encoded.add("id",item.get("id"));encoded.add("result",res);output.add(encoded);
            }
            if(bearer.equals("Bearer corrupted"))output.get(0).getAsJsonObject().addProperty("id",UUID.randomUUID().toString());
            var envelope=new JsonObject();envelope.add("items",output);
            byte[] data=envelope.toString().getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(200,data.length);
            try(var out=exchange.getResponseBody()){out.write(data);}
        });
        web.start();
        URI endpoint=URI.create("http://127.0.0.1:"+web.getAddress().getPort()+"/v1/phone");
        try(var client=HttpClient.newHttpClient();var batch=new PhoneReadBatch(client)){
            var pending=new ArrayList<CompletableFuture<Void>>();
            var fallback=new AtomicInteger();var collision=UUID.randomUUID();
            for(int i=0;i<32;i++){
                UUID actor=UUID.randomUUID();String token=i%3==0?"remote":"local";
                UUID id=i==5||i==7?collision:UUID.randomUUID();
                var completed=new CompletableFuture<Void>();pending.add(completed);
                if(!batch.offer(endpoint,token,id,actor,"Player"+i,"",new JsonObject(),Runnable::run,result->()->{
                    if(result.has("player")&&result.get("player").getAsString().equals(actor.toString())
                            &&result.get("authorization").getAsString().equals("Bearer "+token))completed.complete(null);
                    else completed.completeExceptionally(new AssertionError("Crossed destinations or IDs"));
                },fallback::incrementAndGet))throw new AssertionError("Batch unexpectedly disabled");
            }
            CompletableFuture.allOf(pending.toArray(CompletableFuture[]::new)).get(5,TimeUnit.SECONDS);
            if(batches.stream().noneMatch(n->n>1)||batches.stream().anyMatch(n->n>12)||fallback.get()!=0)
                throw new AssertionError("Bounded coalescing failed");
            var denied=new CompletableFuture<Boolean>();
            batch.offer(endpoint,"corrupted",UUID.randomUUID(),UUID.randomUUID(),"Corrupt","",new JsonObject(),Runnable::run,
                    result->()->denied.complete(result.has("error")&&!result.has("player")),fallback::incrementAndGet);
            if(!denied.get(5,TimeUnit.SECONDS))throw new AssertionError("Corrupt IDs accepted");
            try(var tick=Executors.newSingleThreadExecutor(Thread.ofPlatform().name("test-tick").factory());
                var worker=Executors.newSingleThreadExecutor(Thread.ofPlatform().name("test-worker").factory())){
                var tickDone=new CompletableFuture<String>();var workerDone=new CompletableFuture<String>();
                batch.offer(endpoint,"routing",UUID.randomUUID(),UUID.randomUUID(),"Tick","",new JsonObject(),tick,
                        ignored->()->tickDone.complete(Thread.currentThread().getName()),fallback::incrementAndGet);
                batch.offer(endpoint,"routing",UUID.randomUUID(),UUID.randomUUID(),"Worker","",new JsonObject(),worker,
                        ignored->()->workerDone.complete(Thread.currentThread().getName()),fallback::incrementAndGet);
                if(!"test-tick".equals(tickDone.get(5,TimeUnit.SECONDS))||!"test-worker".equals(workerDone.get(5,TimeUnit.SECONDS)))
                    throw new AssertionError("A batch moved a callback onto the wrong executor");
            }
            var legacy=new CompletableFuture<Void>();
            batch.offer(endpoint,"older",UUID.randomUUID(),UUID.randomUUID(),"Legacy","",new JsonObject(),Runnable::run,
                    result->()->legacy.completeExceptionally(new AssertionError("Unexpected legacy reply")),()->legacy.complete(null));
            legacy.get(5,TimeUnit.SECONDS);
            if(batch.offer(endpoint,"older",UUID.randomUUID(),UUID.randomUUID(),"Older","",new JsonObject(),Runnable::run,
                    result->()->{},fallback::incrementAndGet))throw new AssertionError("Legacy endpoint not remembered");
        }finally{web.stop(0);}
    }
}
