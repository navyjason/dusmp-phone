package net.dusmp.phone;

import com.google.gson.*;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;

final class Backend {
    // Entity.equals uses the numeric entity ID, which Minecraft preserves on respawn.
    // WeakKeys compares the actual authenticated player instances by identity.
    static <K,V> ConcurrentMap<K,V> perEntity(){return new com.google.common.collect.MapMaker().weakKeys().makeMap();}
    private static final Map<ServerPlayer, Wire.Assembly> inbound = perEntity();
    private static final Set<ServerPlayer> busy = Collections.newSetFromMap(perEntity());
    private static final Map<ServerPlayer,WatchedPhone> watched = perEntity();
    private static final Executor POLL_WORKER=Runnable::run;
    private static final Set<String> mediaActions = Set.of("upload", "open", "crop", "print", "send_voice");
    private static final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private static ThreadPoolExecutor io;
    private static ThreadPoolExecutor transfers;
    private static PhoneReadBatch polls;
    private static final Set<ServerPlayer> banking = Collections.newSetFromMap(perEntity());
    private static boolean importReady, importing;
    private static long nextImport;
    private static URI endpoint;
    private static String token;
    static PrintedPictureCache pictures;
    static void start() {
        stop();
        io = new ThreadPoolExecutor(6, 6, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64),
                Thread.ofPlatform().daemon().name("DuSMP phone service-", 0).factory());
        transfers = new ThreadPoolExecutor(3, 3, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(24),
                Thread.ofPlatform().daemon().name("DuSMP phone media-", 0).factory());
        polls=new PhoneReadBatch(http);
        var props=new Properties();
        try (var reader=Files.newBufferedReader(FMLPaths.CONFIGDIR.get().resolve("dusmp-network-service.properties"))) {
            props.load(reader);
            if (Boolean.parseBoolean(props.getProperty("enabled"))) {
                endpoint=URI.create(props.getProperty("endpoint")).resolve("/v1/phone");
                token=props.getProperty("token");
            }
        } catch (Exception missing) { endpoint=null; }
        pictures = new PrintedPictureCache(http,endpoint,token);
        NetworkPictures.start();
    }
    static void stop() {
        PaybroBridge.clear();
        banking.clear(); importReady=false; importing=false; nextImport=0;
        NetworkPictures.stop();
        ContactCards.clear();
        if (io!=null) io.shutdownNow();
        if (transfers!=null) transfers.shutdownNow();
        if (polls!=null) polls.close();
        watched.values().forEach(session->session.close(false));watched.clear();
        endpoint=null; token=null; inbound.clear(); busy.clear();
    }
    static void forget(ServerPlayer player,boolean respawn) {
        PaybroBridge.forget(player);
        banking.remove(player);
        var session=watched.remove(player);
        if(session!=null)session.close(respawn);
        inbound.remove(player); busy.remove(player); ContactCards.forget(player.getUUID());
    }
    static void updateTeam(ServerPlayer player){
        // Do not call Slate from a network or HTTP thread. Spread existing players over eight ticks.
        if(((player.tickCount+player.getId())&7)!=0)return;
        WatchedPhone session=watched.get(player);
        if(session!=null && session.active(System.nanoTime()))session.membership(team(session.actor));
    }
    static boolean hasCamera(ServerPlayer player) {
        return !HeldPhones.equipped(player) && BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).toString().equals("camerapture:camera");
    }
    private record SlateApi(Method running, Method teamOf, Field solo, Field id) {
        static SlateApi find() {
            try {
                var api = Class.forName("dev.fallingcloud.slate.teams.api.TeamsApi", false, Backend.class.getClassLoader());
                var teamOf = api.getMethod("teamOf", UUID.class);
                var data = teamOf.getReturnType();
                return new SlateApi(api.getMethod("running"), teamOf, data.getField("solo"), data.getField("id"));
            } catch (ReflectiveOperationException absent) { return null; }
        }
    }
    private static final SlateApi slate = SlateApi.find();
    private static String team(UUID player) {
        try {
            if (slate == null || !Boolean.TRUE.equals(slate.running.invoke(null))) return "";
            Object team = slate.teamOf.invoke(null, player);
            if (team != null && !slate.solo.getBoolean(team)) return slate.id.get(team).toString();
        } catch (ReflectiveOperationException ignored) { }
        return "";
    }
    static void receive(ServerPlayer player, Wire.Frame frame) {
        String body = inbound.computeIfAbsent(player, ignored -> new Wire.Assembly()).accept(frame);
        if (body == null) return;
        // Classify small requests cheaply here. Large request bodies always use a media worker.
        JsonObject parsed = null;
        if (body.length() <= 8192) {
            try {
                parsed = JsonParser.parseString(body).getAsJsonObject();
                if (!parsed.has("action") || !parsed.get("action").isJsonPrimitive()) throw new IllegalArgumentException();
            }
            catch (RuntimeException invalid) { player.server.execute(() -> error(player, frame.id(), "Invalid phone request")); return; }
        }
        JsonObject intent = parsed;
        if(isWatch(intent,body.length()) && fastWatch(player,frame.id(),body,intent))return;
        player.server.execute(() -> dispatch(player, frame.id(), body, intent));
    }
    static boolean isWatch(JsonObject intent,int length){
        return intent!=null && length<=2048 && intent.has("action") && intent.get("action").isJsonPrimitive()
                && "pulse".equals(intent.get("action").getAsString())
                && intent.has("watch") && intent.get("watch").isJsonPrimitive()
                && intent.get("watch").getAsJsonPrimitive().isBoolean() && intent.get("watch").getAsBoolean();
    }
    private static boolean fastWatch(ServerPlayer player,UUID id,String body,JsonObject intent){
        WatchedPhone session=watched.get(player);
        if(session==null || !session.active(System.nanoTime()))return false;
        if(!busy.add(player)){session.reject(id,failure("Phone is busy; try again"));return true;}
        if(!session.begin(id,System.nanoTime())){busy.remove(player);return false;}
        // An older service has no batch endpoint. Hand ownership back to ordinary tick dispatch.
        Runnable legacy=()->player.server.execute(()->{
            if(!session.release(id))return;
            busy.remove(player);dispatch(player,id,body,intent);
        });
        try{
            if(!session.polls.offer(session.address,session.token,id,session.actor,session.name,session.assertion(),intent,POLL_WORKER,
                    result->()->session.finish(id,result,()->busy.remove(player)),legacy))legacy.run();
        }catch(RejectedExecutionException full){
            session.finish(id,failure("Phone transfers are busy; retry shortly"),()->busy.remove(player));
        }
        return true;
    }

    private static void dispatch(ServerPlayer player, UUID requestId, String body, JsonObject smallIntent) {
        var server = player.server;
        UUID actor = player.getUUID();
        var current = server.getPlayerList().getPlayer(actor);
        if (current != player) {
            if (current != null && current.connection == player.connection)
                error(current, requestId, "Player respawned. Try the phone action again.");
            return;
        }
        JsonObject localIntent = smallIntent;
        if (localIntent == null) {
            try { localIntent = JsonParser.parseString(body).getAsJsonObject(); }
            catch (RuntimeException invalid) { error(player, requestId, "Invalid phone request"); return; }
        }
        String requestedAction = localIntent.has("action") ? localIntent.get("action").getAsString() : "";
        if (requestedAction.equals("id_document")) {
            server.execute(delivery(player, requestId, IdentityBridge.document(player), null, null, null));
            return;
        }
        if (requestedAction.startsWith("paybro_")) {
            dispatchPaybro(player, requestId, localIntent);
            return;
        }
        if (endpoint == null || !busy.add(player)) {
            error(player, requestId, endpoint == null ? "Phone network is offline" : "Phone is busy; try again");
            return;
        }
        // Capture Minecraft-owned state on the tick thread before handing the transfer to a worker.
        String membership = team(actor);
        String name = player.getGameProfile().getName();
        String smallAction = smallIntent == null ? "" : smallIntent.get("action").getAsString();
        boolean media = smallIntent == null || mediaActions.contains(smallAction);
        boolean couldPrint = smallIntent == null || smallAction.equals("print");
        boolean canPrint = couldPrint && hasCamera(player) && player.getInventory().contains(new ItemStack(Items.PAPER));
        var world = canPrint ? server.getWorldPath(LevelResource.ROOT).resolve("camerapture") : null;
        var cache = pictures;
        var address = endpoint;
        var bearer = token;
        if(isWatch(smallIntent,body.length())){
            var listener=player.connection;
            watched.computeIfAbsent(player,k->new WatchedPhone(address,bearer,actor,name,membership,polls,
                    frame->listener.send(new net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(frame)))).warm(membership,System.nanoTime());
        }
        try {
            Runnable sendDirect=() -> {
                String action = "";
                JsonObject result;
                UUID printed = null;
                try {
                    var intent = smallIntent != null ? smallIntent : JsonParser.parseString(body).getAsJsonObject();
                    action = intent.get("action").getAsString();
                    boolean print = action.equals("print");
                    String payload = body;
                    if (print) {
                        if (!canPrint) throw new IllegalArgumentException("Hold a camera and carry one paper");
                        var preparation = new JsonObject();
                        preparation.addProperty("asset", UUID.fromString(intent.get("asset").getAsString()).toString());
                        payload = preparation.toString();
                    }
                    var request = HttpRequest.newBuilder(print ? address.resolve("/v1/phone/prints") : address)
                            .timeout(Duration.ofSeconds(20)).header("Content-Type","application/json")
                            .header("Authorization","Bearer " + bearer).header("X-Player-UUID",actor.toString())
                            .header("X-Player-Name",name).header("X-Player-Team",membership)
                            .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
                    var response = http.send(request,HttpResponse.BodyHandlers.ofString());
                    result = JsonParser.parseString(response.body()).getAsJsonObject();
                    if (print && response.statusCode() == 200) {
                        UUID picture = UUID.fromString(result.get("picture").getAsString());
                        cache.read(world,picture,result.get("sha256").getAsString());
                        printed = picture;
                    }
                } catch (IllegalArgumentException invalid) {
                    result = failure("print".equals(action) && !canPrint ? "Hold a camera and carry one paper" : "Invalid phone request");
                } catch (Exception unavailable) {
                    result = failure("Phone network request failed");
                }
                String phoneNumber = action.equals("home") && result.has("number") ? result.get("number").getAsString() : null;
                String author = printed == null ? null : result.get("creator").getAsString();
                server.execute(delivery(player,requestId,result,phoneNumber,printed,author));
            };
            if(isWatch(smallIntent,body.length())){
                var direct=io;
                Runnable legacy=()->{
                    try{direct.execute(sendDirect);}
                    catch(RejectedExecutionException full){
                        server.execute(delivery(player,requestId,failure("Phone transfers are busy; retry shortly"),null,null,null));
                    }
                };
                if(polls.offer(address,bearer,requestId,actor,name,membership,smallIntent,server,
                        result->delivery(player,requestId,result,null,null,null),legacy))return;
            }
            (media ? transfers : io).execute(sendDirect);
        } catch (RejectedExecutionException full) {
            busy.remove(player);
            error(player, requestId, "Phone transfers are busy; retry shortly");
        }
    }

    static void syncPaybro(net.minecraft.server.MinecraftServer server) {
        long now = System.currentTimeMillis();
        if (endpoint == null || importing || importReady || now < nextImport) return;
        nextImport = now + 15_000;
        var worker = io;
        var address = endpoint.resolve("/v1/phone/paybro/import");
        var bearer = token;
        var path = server.getWorldPath(LevelResource.ROOT).resolve("data/dusmp_paybro_accounts.dat");
        importing = true;
        try {
            worker.execute(() -> {
                boolean ready = false;
                try {
                    var snapshot = new JsonObject();
                    snapshot.add("accounts",PaybroAccounts.snapshot(path));
                    var result = postPaybro(address,bearer,snapshot,null,null);
                    ready = result.has("imported") && result.get("imported").getAsBoolean();
                } catch (Exception unavailable) {
                    com.mojang.logging.LogUtils.getLogger().warn("Paybro account import pending ({})",
                            unavailable.getClass().getSimpleName());
                }
                boolean accepted = ready;
                server.execute(() -> {
                    if (worker == io) { importing = false; importReady = accepted; }
                });
            });
        } catch (RejectedExecutionException full) { importing = false; }
    }

    private static JsonObject postPaybro(URI address,String bearer,JsonObject payload,UUID actor,String name)
            throws java.io.IOException,InterruptedException {
        var request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(8))
                .header("Content-Type","application/json").header("Authorization","Bearer " + bearer);
        if (actor != null) request.header("X-Player-UUID",actor.toString()).header("X-Player-Name",name);
        var response = http.send(request.POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new java.io.IOException("Paybro service unavailable");
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    private static void dispatchPaybro(ServerPlayer player, UUID requestId, JsonObject request) {
        if (!banking.add(player)) { error(player,requestId,"Phone is busy; try again"); return; }
        try {
            var prepared = PaybroBridge.prepare(player, request);
            if (!prepared.body().has("operation")) {
                banking.remove(player);
                Wire.reply(player,requestId,prepared.body().toString());
                return;
            }
            if (endpoint == null || !importReady) {
                banking.remove(player);
                error(player,requestId,endpoint == null ? "dusmp_phone.error.bank_unavailable" : "dusmp_phone.error.bank_starting");
                return;
            }
            var server = player.server;
            UUID actor = player.getUUID();
            String name = player.getGameProfile().getName();
            var address = endpoint.resolve("/v1/phone/paybro");
            var bearer = token;
            io.execute(() -> {
                JsonObject reply;
                try {
                    reply = postPaybro(address,bearer,prepared.body(),actor,name);
                } catch (Exception unavailable) {
                    reply = failure("dusmp_phone.error.bank_unavailable");
                }
                var remote = reply;
                server.execute(() -> {
                    banking.remove(player);
                    if (server.getPlayerList().getPlayer(actor) != player) return;
                    var result = PaybroBridge.complete(player,request,prepared,remote);
                    Wire.reply(player,requestId,result.toString());
                });
            });
        } catch (RuntimeException invalid) {
            banking.remove(player);
            error(player,requestId,"dusmp_phone.error.bank_unavailable");
        }
    }

    private static Runnable delivery(ServerPlayer player,UUID requestId,JsonObject result,String number,UUID picture,String author){
        List<Wire.Frame> frames=new ArrayList<>();
        try{Wire.send(requestId,result.toString(),frames::add);}
        catch(IllegalArgumentException large){
            frames.clear();Wire.send(requestId,failure("Response exceeds phone transfer limit").toString(),frames::add);
        }
        return ()->{
            busy.remove(player);
            UUID actor=player.getUUID();
            var recipient=player.server.getPlayerList().getPlayer(actor);
            if(recipient==null || recipient.connection!=player.connection)return;
            if(number!=null)ContactCards.cache(actor,number);
            if(picture!=null){
                try{givePrint(recipient,picture,author);}
                catch(IllegalStateException changed){error(recipient,requestId,"Print failed. Check camera and paper.");return;}
            }
            for(var frame:frames)recipient.connection.send(new net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(frame));
        };
    }

    static void givePrint(ServerPlayer player,UUID id,String creator) {
        if (!hasCamera(player)) throw new IllegalStateException();
        int slot=player.getInventory().findSlotMatchingItem(new ItemStack(Items.PAPER));
        if (slot<0) throw new IllegalStateException();
        var picture=me.chrr.camerapture.item.PictureItem.create(creator,id);
        player.getInventory().removeItem(slot,1);
        if (!player.getInventory().add(picture)) player.drop(picture,false);
    }
    static JsonObject failure(String text) {
        var result=new JsonObject(); result.addProperty("error",text); return result;
    }
    private static void error(ServerPlayer player,UUID id,String text) { Wire.reply(player,id,failure(text).toString()); }
}
