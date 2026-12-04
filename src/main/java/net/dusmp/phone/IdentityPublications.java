package net.dusmp.phone;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Mirrors only the completed, published DuCard fields for world-local DuCard installations. */
final class IdentityPublications implements Runnable {
    private static final Map<String,Integer> LIMITS=Map.ofEntries(
            Map.entry("photo",23000),Map.entry("name",64),Map.entry("age",4),Map.entry("nationality",2),
            Map.entry("gender",32),Map.entry("pronouns",64),Map.entry("sexuality",64),Map.entry("nickname",32),
            Map.entry("personality",256),Map.entry("biography",1024),Map.entry("history",2048));
    private record Stamp(long modified,long size) {}
    private final Map<UUID,Stamp> sent=new HashMap<>();
    private final Map<UUID,Long> recorded=new HashMap<>();
    private final Path index;
    private final Path directory;
    private final HttpClient http;
    private final URI address;
    private final String token;
    private static Thread worker;
    private long nextWarning;
    private IdentityPublications(Path directory,HttpClient http,URI endpoint,String token){
        this.directory=directory;this.index=directory.resolveSibling("data").resolve("duos-id-publications");
        this.http=http;this.address=endpoint.resolve("/v1/phone/id-publication");this.token=token;
    }
    static void start(Path directory,HttpClient http,URI endpoint,String token){
        worker=Thread.ofPlatform().daemon().name("DuOS public ID sync").start(new IdentityPublications(directory,http,endpoint,token));
    }
    static void stop(){if(worker!=null){worker.interrupt();worker=null;}}
    static JsonObject publicFields(JsonObject profile){
        if(!profile.has("complete") || !profile.get("complete").getAsBoolean()
                || !profile.has("published") || !profile.get("published").isJsonObject()
                || !profile.has("publishedVisible") || !profile.get("publishedVisible").isJsonArray())return null;
        var fields=new JsonObject();var published=profile.getAsJsonObject("published");
        for(var allowed:profile.getAsJsonArray("publishedVisible")){
            if(!allowed.isJsonPrimitive() || !allowed.getAsJsonPrimitive().isString())continue;
            String name=allowed.getAsString();var value=published.get(name);
            if(value==null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())continue;
            String text=value.getAsString();
            if(text.codePointCount(0,text.length())<=LIMITS.getOrDefault(name,-1))fields.add(name,value);
        }
        return fields;
    }
    private void post(UUID id,long modified,JsonObject fields)throws IOException,InterruptedException{
        var data=new JsonObject();data.addProperty("updatedMs",modified);data.add("fields",fields==null?JsonNull.INSTANCE:fields);
        var request=HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(5)).header("Authorization","Bearer "+token)
                .header("Content-Type","application/json").header("X-Player-UUID",id.toString())
                .POST(HttpRequest.BodyPublishers.ofString(data.toString())).build();
        var response=http.send(request,HttpResponse.BodyHandlers.discarding());
        if(response.statusCode()!=200)throw new IOException("Public ID sync returned "+response.statusCode());
    }
    private void syncFile(Path file,UUID id)throws IOException,InterruptedException{
        var attr=Files.readAttributes(file,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        var stamp=new Stamp(attr.lastModifiedTime().toMillis(),attr.size());
        if(stamp.equals(sent.get(id)))return;
        JsonObject fields=null;
        if(attr.isRegularFile() && stamp.size()<512_000){
            try(var reader=Files.newBufferedReader(file)){
                var profile=JsonParser.parseReader(reader).getAsJsonObject();
                if(id.toString().equals(profile.get("uuid").getAsString()))fields=publicFields(profile);
            }catch(RuntimeException malformed){warn(malformed);}
        }
        // Persist the source version before sending, so deletion during an outage or server restart still revokes it.
        if(!Objects.equals(recorded.get(id),stamp.modified())){
            Files.createDirectories(index);
            var pending=index.resolve(id+".tmp");
            Files.writeString(pending,Long.toString(stamp.modified()));
            try{Files.move(pending,index.resolve(id.toString()),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException unavailable){Files.move(pending,index.resolve(id.toString()),StandardCopyOption.REPLACE_EXISTING);}
            recorded.put(id,stamp.modified());
        }
        post(id,stamp.modified(),fields);
        sent.put(id,stamp);
    }
    private void readIndex()throws IOException{
        if(!Files.isDirectory(index))return;
        try(var entries=Files.newDirectoryStream(index)){
            for(var entry:entries){
                if(!Files.isRegularFile(entry,LinkOption.NOFOLLOW_LINKS) || Files.size(entry)>24)continue;
                try{recorded.put(UUID.fromString(entry.getFileName().toString()),Long.parseLong(Files.readString(entry).strip()));}
                catch(IllegalArgumentException other){/* Ignore interrupted temp writes. */}
            }
        }
    }
    private void withdrawMissing(Set<UUID> present)throws IOException,InterruptedException{
        for(var it=recorded.entrySet().iterator();it.hasNext();){
            var entry=it.next();UUID id=entry.getKey();
            if(present.contains(id) || Files.exists(directory.resolve(id+".json")))continue;
            // Do not suppress a newer publication made on the other backend.
            post(id,entry.getValue()+1,null);
            Files.deleteIfExists(index.resolve(id.toString()));sent.remove(id);it.remove();
        }
    }
    private void scan()throws IOException,InterruptedException{
        var present=new HashSet<UUID>();
        try(var files=Files.newDirectoryStream(directory,"*.json")){
            for(var file:files){
                var name=file.getFileName().toString();
                UUID id;
                try{id=UUID.fromString(name.substring(0,name.length()-5));}catch(IllegalArgumentException other){continue;}
                present.add(id);
                syncFile(file,id);
            }
        }
        withdrawMissing(present);
    }
    private void warn(Exception ex){
        if(System.currentTimeMillis()>=nextWarning){
            LogUtils.getLogger().warn("Public ID sync: {}",ex.getClass().getSimpleName());nextWarning=System.currentTimeMillis()+60_000;
        }
    }
    @Override public void run(){
        try{
            readIndex();
            while(!Thread.currentThread().isInterrupted()){
                if(!Files.isDirectory(directory)){
                    try{withdrawMissing(Set.of());}catch(IOException unavailable){warn(unavailable);}
                    Thread.sleep(5000);continue;
                }
                try(var watch=FileSystems.getDefault().newWatchService()){
                    directory.register(watch,StandardWatchEventKinds.ENTRY_CREATE,StandardWatchEventKinds.ENTRY_DELETE,StandardWatchEventKinds.ENTRY_MODIFY);
                    while(!Thread.currentThread().isInterrupted()){
                        try{scan();}catch(IOException unavailable){warn(unavailable);Thread.sleep(3000);}
                        var key=watch.poll(15,TimeUnit.SECONDS);
                        if(key!=null){key.pollEvents();if(!key.reset())break;}
                    }
                }catch(IOException unavailable){warn(unavailable);Thread.sleep(3000);}
            }
        }catch(InterruptedException stopped){Thread.currentThread().interrupt();}
        catch(IOException unavailable){warn(unavailable);}
    }
}
