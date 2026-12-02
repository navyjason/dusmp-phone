package net.dusmp.phone.proxy;

import com.google.gson.JsonParser;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.proxy.ProxyServer;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import su.plo.voice.api.proxy.PlasmoVoiceProxy;
import su.plo.voice.groups.api.*;
import su.plo.voice.groups.api.result.CreateResult;

/** Velocity owns live Plasmo groups. Only accepted callers enter password-protected groups. */
public final class PhoneCallsProxy {
    private final ProxyServer proxy;
    private final Logger log;
    private final Map<String,Group> managed=new HashMap<>();
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("DuSMP phone voice").factory());
    private HttpRequest snapshot;
    private PlasmoVoiceProxy voice;
    private long healthy;
    private boolean warned;
    private Map<UUID,String> lastConfirmed=Map.of();
    private long nextHeartbeat;
    @Inject public PhoneCallsProxy(ProxyServer proxy,Logger log){this.proxy=proxy;this.log=log;}
    @Subscribe public void start(ProxyInitializeEvent event) throws Exception {
        var config=new Properties();
        try(var stream=Files.newInputStream(Path.of("plugins","dusmp-network-chat","network-service.properties"))){config.load(stream);}
        if(!Boolean.parseBoolean(config.getProperty("enabled"))) {log.warn("Phone calls require the network service");return;}
        snapshot=HttpRequest.newBuilder(URI.create(config.getProperty("endpoint")).resolve("/v1/phone/calls"))
                .timeout(Duration.ofSeconds(3)).header("Authorization","Bearer "+config.getProperty("token")).GET().build();
        voice=(PlasmoVoiceProxy)proxy.getPluginManager().getPlugin("plasmovoice").orElseThrow().getInstance().orElseThrow();
        worker.scheduleWithFixedDelay(this::poll,0,350,TimeUnit.MILLISECONDS);
    }
    private void poll(){
        try{
            var response=http.send(snapshot,HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()!=200 || response.body().length()>200000)throw new IllegalStateException();
            var calls=new HashMap<String,Set<UUID>>();
            for(var entry:JsonParser.parseString(response.body()).getAsJsonArray()){
                var row=entry.getAsJsonObject();
                UUID id=UUID.fromString(row.get("person").getAsString());
                boolean onNetwork=proxy.getPlayer(id).flatMap(p->p.getCurrentServer())
                        .map(s->s.getServerInfo().getName().toLowerCase(Locale.ROOT))
                        .map(s->s.equals("islands")||s.equals("island")||s.equals("adventure")).orElse(false);
                if(onNetwork)calls.computeIfAbsent(row.get("call").getAsString(),k->new HashSet<>()).add(id);
            }
            Map<UUID,String> confirmed=apply(calls);
            long now=System.nanoTime();
            if(!confirmed.equals(lastConfirmed) || (!confirmed.isEmpty() && now>=nextHeartbeat)){
                var routes=new JsonArray();
                confirmed.forEach((person,call)->{
                    var row=new JsonObject();row.addProperty("person",person.toString());row.addProperty("call",call);routes.add(row);
                });
                var body=new JsonObject();body.add("routes",routes);
                var ack=HttpRequest.newBuilder(snapshot.uri().resolve("/v1/phone/routes"))
                        .timeout(Duration.ofSeconds(2)).header("Authorization",snapshot.headers().firstValue("Authorization").orElseThrow())
                        .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
                if(http.send(ack,HttpResponse.BodyHandlers.discarding()).statusCode()!=200)
                    throw new IllegalStateException("Voice route acknowledgement failed");
                lastConfirmed=Map.copyOf(confirmed);
                nextHeartbeat=now+1_500_000_000L;
            }
            healthy=now;warned=false;
        }catch(InterruptedException stopped){Thread.currentThread().interrupt();}
        catch(Exception failure){
            if(!warned){log.warn("Phone call routing unavailable ({})",failure.getClass().getSimpleName());warned=true;}
            if(System.nanoTime()-healthy>5_000_000_000L)releaseGroups();
        }
    }
    private synchronized Map<UUID,String> apply(Map<String,Set<UUID>> wanted){
        var confirmed=new HashMap<UUID,String>();
        var api=GroupsApi.instance();
        var it=managed.entrySet().iterator();
        while(it.hasNext()){
            var pair=it.next();
            if(!wanted.containsKey(pair.getKey())||pair.getValue().isDeleted()){
                if(!pair.getValue().isDeleted())api.deleteGroup(pair.getValue());it.remove();
            }
        }
        wanted.forEach((key,people)->{
            var group=managed.get(key);
            if(group==null){
                if(people.stream().noneMatch(id->voice.getUdpConnectionManager().getConnectionByPlayerId(id).isPresent()))return;
                var result=api.createGroup().name("Phone "+key.substring(0,8)).password(UUID.randomUUID().toString()).create();
                if(!(result instanceof CreateResult.Success ok))return;
                group=ok.getGroup();managed.put(key,group);
            }
            for(var p:List.copyOf(group.getPlayers()))if(!people.contains(p.getId()))group.kick(p.getId());
            if(group.isDeleted()){managed.remove(key);return;}
            for(UUID id:people){
                var player=voice.getPlayerManager().getPlayerById(id);
                if(player.isEmpty() || voice.getUdpConnectionManager().getConnectionByPlayerId(id).isEmpty())continue;
                if(api.getPlayerGroup(id)!=group)api.join(player.get(),group,group.getPassword());
                if(api.getPlayerGroup(id)==group)confirmed.put(id,key);
            }
        });
        return confirmed;
    }
    private synchronized void releaseGroups(){
        if(managed.isEmpty())return;
        try {apply(Map.of());}catch(RuntimeException cleanupPending){/* May retry while the proxy is still running. */}
    }
    @Subscribe public void stop(ProxyShutdownEvent event){worker.shutdownNow();releaseGroups();}
}
