package net.dusmp.testing.phone;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/** Installed only for a staging measurement. Can drive read-only phone operations on provisioned dolls. */
@Mod("dusmp_phone_bench")
public final class PhoneBenchmark {
    private static final Logger LOG=LogUtils.getLogger();
    private static final Pattern NAMES=Pattern.compile("(?:dsae1c7c[ia](?:[1-9]|1[0-9]|20)r?|duphone[ia](?:2[1-9]|30))");
    private static final String FAKE="dev.anvilcraft.rg.sd.entity.FakePlayer";
    private static final Map<UUID,Started> pending=new HashMap<>();
    private static final Set<UUID> waiting=new HashSet<>();
    private static final Map<String,List<Long>> elapsed=new TreeMap<>();
    private static final String[] READS={"pulse","home","pulse","history","pulse","gallery","pulse","feed","pulse","stickers"};
    private record Started(long time,UUID actor,String action,String thread){}
    private static Constructor<?> frame;
    private static Method receive,id,offset,size,bytes;
    private static volatile long end;
    private static volatile List<ServerPlayer> roster=List.of();
    private static final ScheduledExecutorService client=Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("DuSMP synthetic clients").factory());
    private static final Map<UUID,ByteArrayOutputStream> fragments=new HashMap<>();
    private static final Map<UUID,JsonObject> notificationCursors=new HashMap<>(),historyCursors=new HashMap<>(),readReceipts=new HashMap<>();
    private static final Map<UUID,String> lastRead=new HashMap<>();
    private static final Map<UUID,Integer> positions=new HashMap<>();
    private static int clock,errors;
    private static int offThreadWatches,ordinaryWatches;
    private static volatile Thread syntheticThread;
    private static long tickEnd,tickStart;
    private static final List<Long> ticks=new ArrayList<>();
    private static final List<Long> vanillaTicks=new ArrayList<>(),threadCpu=new ArrayList<>();
    private static final java.lang.management.ThreadMXBean cpu=java.lang.management.ManagementFactory.getThreadMXBean();
    private static long lastCpu;
    private static JsonObject fixtures;
    private static final Set<UUID> dialed=new HashSet<>();
    private static final Map<UUID,String> incoming=new HashMap<>();
    private static final Set<String> seenMessages=new HashSet<>(),seenRings=new HashSet<>();
    private static long windowStart;
    public PhoneBenchmark(){
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e)->e.getDispatcher().register(
                Commands.literal("dusmp_phone_bench").requires(source->source.hasPermission(4) && source.getEntity()==null)
                        .then(Commands.argument("seconds",IntegerArgumentType.integer(0,240)).executes(ctx->{
                            int duration=IntegerArgumentType.getInteger(ctx,"seconds");
                            roster=List.copyOf(ctx.getSource().getServer().getPlayerList().getPlayers().stream().filter(PhoneBenchmark::eligible).toList());
                            client.execute(()->{
                                try {begin(duration);}
                                catch(ReflectiveOperationException | RuntimeException ex){LOG.error("Phone benchmark wiring unavailable",ex);}
                            });
                            ctx.getSource().sendSuccess(()->Component.literal("Phone benchmark armed"),true);return 1;
                        }))));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e)->{
            if(end==0 || e.getServer().getTickCount()%20!=0)return;
            var players=e.getServer().getPlayerList().getPlayers();
            if(Fixture.sink==null && players.stream().anyMatch(p->!eligible(p))){client.execute(PhoneBenchmark::finish);return;}
            roster=players.stream().filter(PhoneBenchmark::eligible).toList();
        });
        client.scheduleAtFixedRate(()->{
            try{simulate();}catch(RuntimeException ex){LOG.error("Synthetic client failed",ex);errors++;finish();}
        },0,50,TimeUnit.MILLISECONDS);
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent e)->e.getDispatcher().register(
                Commands.literal("dusmp_phone_bench_ticks").requires(s->s.hasPermission(4) && s.getEntity()==null)
                        .then(Commands.argument("seconds",IntegerArgumentType.integer(5,240)).executes(ctx->{
                            ticks.clear();vanillaTicks.clear();threadCpu.clear();lastCpu=0;
                            tickEnd=System.nanoTime()+IntegerArgumentType.getInteger(ctx,"seconds")*1_000_000_000L;
                            return 1;
                        }))));
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,(ServerTickEvent.Pre e)->tickStart=System.nanoTime());
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,(ServerTickEvent.Post e)->{
            if(tickEnd==0)return;
            ticks.add(System.nanoTime()-tickStart);
            long[] ring=e.getServer().getTickTimesNanos();
            vanillaTicks.add(ring[e.getServer().getTickCount()%ring.length]);
            if(cpu.isCurrentThreadCpuTimeSupported() && cpu.isThreadCpuTimeEnabled()){
                long sample=cpu.getCurrentThreadCpuTime();
                if(lastCpu>0)threadCpu.add(sample-lastCpu);
                lastCpu=sample;
            }
            if(System.nanoTime()>=tickEnd){
                tickEnd=0;ticks.sort(Long::compareTo);vanillaTicks.sort(Long::compareTo);threadCpu.sort(Long::compareTo);
                LOG.info("DUSMP_PHONE_TICKS players={} count={} p50us={} p95us={} maxus={}",
                        e.getServer().getPlayerCount(),ticks.size(),ticks.get(ticks.size()/2)/1000,
                        ticks.get((int)Math.ceil(ticks.size()*.95)-1)/1000,ticks.getLast()/1000);
                LOG.info("DUSMP_PHONE_CLOCKS vanilla_p95us={} main_thread_cpu_p95us={}",
                        vanillaTicks.get((int)Math.ceil(vanillaTicks.size()*.95)-1)/1000,
                        threadCpu.isEmpty()?-1:threadCpu.get((int)Math.ceil(threadCpu.size()*.95)-1)/1000);
            }
        });
    }
    private static void begin(int seconds) throws ReflectiveOperationException {
        if(end!=0)finish();
        if(seconds==0)return;
        var type=Class.forName("net.dusmp.phone.Wire$Frame");
        frame=type.getDeclaredConstructor(UUID.class,int.class,int.class,byte[].class);frame.setAccessible(true);
        var backend=Class.forName("net.dusmp.phone.Backend");
        String fixture=Fixture.sink!=null?Fixture.sink.script().toString():System.getProperty("dusmp.phone.benchmark.fixture");
        if(fixture!=null){
            var target=backend.getDeclaredField("endpoint");target.setAccessible(true);
            URI resolved=Fixture.sink!=null?Fixture.sink.endpoint():(URI)target.get(null);
            if(resolved==null || !"127.0.0.1".equals(resolved.getHost()))
                throw new IllegalStateException("Backend fixture requires a loopback service");
            try {fixtures=JsonParser.parseString(Files.readString(Path.of(fixture))).getAsJsonObject();}
            catch(java.io.IOException ex){throw new IllegalStateException("Could not read benchmark fixture",ex);}
        }
        receive=backend.getDeclaredMethod("receive",ServerPlayer.class,type);receive.setAccessible(true);
        id=field(type,"id");offset=field(type,"offset");size=field(type,"size");bytes=field(type,"bytes");
        pending.clear();waiting.clear();elapsed.clear();errors=0;clock=0;
        syntheticThread=Thread.currentThread();offThreadWatches=0;ordinaryWatches=0;
        notificationCursors.clear();historyCursors.clear();readReceipts.clear();lastRead.clear();positions.clear();fragments.clear();
        end=System.nanoTime()+seconds*1_000_000_000L;
        windowStart=System.currentTimeMillis();dialed.clear();incoming.clear();seenMessages.clear();seenRings.clear();
        LOG.info("DUSMP_PHONE_BENCH begin seconds={}",seconds);
    }
    private static Method field(Class<?> type,String name) throws ReflectiveOperationException {
        var getter=type.getDeclaredMethod(name);getter.setAccessible(true);return getter;
    }
    public static boolean eligible(ServerPlayer p){
        return p.getClass().getName().equals(FAKE) && NAMES.matcher(p.getGameProfile().getName()).matches();
    }
    public static void watchPath(JsonObject intent,boolean handled){
        if(Thread.currentThread()!=syntheticThread || end==0 || intent==null || !intent.has("watch")
                || !intent.has("action") || !"pulse".equals(intent.get("action").getAsString()))return;
        if(handled)offThreadWatches++;else ordinaryWatches++;
    }
    private static void simulate(){
        if(end==0)return;
        long now=System.nanoTime();
        if(now>=end){
            if(pending.isEmpty() || now-end>=5_000_000_000L)finish();
            return;
        }
        clock++;
        for(ServerPlayer player:roster){
            int interval=fixtures==null?8:4;
            int phase=Math.floorMod(player.getUUID().hashCode(),interval);
            if(Math.floorMod(clock+phase,interval)!=0 || !waiting.add(player.getUUID()))continue;
            String action=READS[Math.floorMod(clock/8+player.getUUID().hashCode(),READS.length)];
            var request=new JsonObject();request.addProperty("action",action);
            if(action.equals("history"))request.addProperty("thread","global");
            if(fixtures!=null){
                var sequence=fixtures.getAsJsonArray(player.getGameProfile().getName());
                if(sequence==null)throw new IllegalStateException("Missing local actor fixture");
                UUID actor=player.getUUID();int step=positions.getOrDefault(actor,actor.hashCode());
                request=sequence.get(Math.floorMod(step,sequence.size())).getAsJsonObject().deepCopy();
                if(incoming.containsKey(player.getUUID())){
                    request=new JsonObject();request.addProperty("action","answer");request.addProperty("call",incoming.remove(player.getUUID()));
                }else if(readReceipts.containsKey(actor)){
                    request=readReceipts.remove(actor);
                }else{
                    positions.put(actor,step+1);
                    if(request.has("benchDial") && System.currentTimeMillis()-windowStart>4500 && dialed.add(actor)){
                        if(request.has("history"))request.add("thread",request.remove("history").getAsJsonObject().get("thread"));
                        request.addProperty("action","dial");
                    }
                    request.remove("benchDial");
                }
                action=request.get("action").getAsString();
                if(action.equals("wait")){waiting.remove(actor);continue;}
                request.addProperty("op",UUID.randomUUID().toString());
                var cursor=action.equals("history")?historyCursors.get(actor):action.equals("pulse")?notificationCursors.get(actor):null;
                if(cursor!=null)for(var field:cursor.entrySet())request.add(field.getKey(),field.getValue());
                if(request.has("history") && historyCursors.containsKey(actor))
                    for(var field:historyCursors.get(actor).entrySet())request.getAsJsonObject("history").add(field.getKey(),field.getValue());
                if(action.equals("send") && request.has("text"))request.addProperty("text","DuBench "+System.currentTimeMillis()+" "+UUID.randomUUID());
            }
            byte[] data=request.toString().getBytes(StandardCharsets.UTF_8);
            var conversation=request.has("history")?request.getAsJsonObject("history"):request;
            UUID key=UUID.randomUUID();pending.put(key,new Started(System.nanoTime(),player.getUUID(),action,conversation.has("thread")?conversation.get("thread").getAsString():""));
            try {
                for(int offset=0;offset<data.length;offset+=24_000)
                    receive.invoke(null,player,frame.newInstance(key,offset,data.length,Arrays.copyOfRange(data,offset,Math.min(offset+24_000,data.length))));
            }
            catch(ReflectiveOperationException ex){errors++;LOG.warn("Phone benchmark request failed",ex);finish();return;}
        }
    }
    public static void reply(CustomPacketPayload payload){
        if(end==0 || !payload.type().id().toString().equals("dusmp_phone:frame"))return;
        client.execute(()->readReply(payload));
    }
    private static void readReply(CustomPacketPayload payload){
        try{
            UUID key=(UUID)id.invoke(payload);var stamp=pending.get(key);
            if(stamp==null)return;
            byte[] data=(byte[])bytes.invoke(payload);
            int total=(int)size.invoke(payload),start=(int)offset.invoke(payload);
            if(total!=data.length){
                var stream=fragments.computeIfAbsent(key,unused->new ByteArrayOutputStream());
                if(stream.size()!=start || start+data.length>total)throw new IllegalArgumentException("Invalid fixture reply");
                stream.writeBytes(data);
                if(stream.size()!=total)return;
                data=stream.toByteArray();fragments.remove(key);
            }
            {
                var result=JsonParser.parseString(new String(data,StandardCharsets.UTF_8)).getAsJsonObject();
                if(result.has("error")){
                    errors++;
                    if(fixtures!=null)LOG.warn("DUSMP_PHONE_ERROR action={} message={}",stamp.action(),result.get("error").getAsString());
                }
                if(fixtures!=null)observe(result,stamp);
            }
            elapsed.computeIfAbsent(stamp.action(),unused->new ArrayList<>()).add((System.nanoTime()-stamp.time())/1_000_000L);
            pending.remove(key);waiting.remove(stamp.actor());
        }catch(ReflectiveOperationException | RuntimeException error){errors++;}
    }
    private static void observe(JsonObject result,Started stamp){
        long now=System.currentTimeMillis();
        if(stamp.action().equals("pulse")&&!stamp.thread().isEmpty()){
            if(!result.has("history")||result.getAsJsonObject("history").has("error")){
                errors++;LOG.warn("DUSMP_PHONE_ERROR action=combined_history message=Missing or denied history");return;
            }
            elapsed.computeIfAbsent("combined_history",k->new ArrayList<>()).add((System.nanoTime()-stamp.time())/1_000_000L);
            observe(result.getAsJsonObject("history"),new Started(stamp.time(),stamp.actor(),"history",stamp.thread()));
        }
        if(stamp.action().equals("pulse") && result.has("events")){
            var cursor=new JsonObject();
            for(String field:List.of("globalSeq","teamSeq","team"))if(result.has(field))cursor.add(field,result.get(field));
            notificationCursors.put(stamp.actor(),cursor);
        }
        if(stamp.action().equals("history") && result.has("messages")){
            var rows=result.getAsJsonArray("messages");var cursor=new JsonObject();cursor.addProperty("latestSeq",rows.isEmpty()?0:rows.get(0).getAsJsonObject().get("seq").getAsLong());
            for(String field:List.of("teamContext","threadRevision","globalRevision"))if(result.has(field))cursor.add(field,result.get(field));
            historyCursors.put(stamp.actor(),cursor);
            if(!rows.isEmpty()){
                String key=rows.get(0).getAsJsonObject().get("id").getAsString();
                if(!key.equals(lastRead.put(stamp.actor(),key))){
                    var q=new JsonObject();q.addProperty("action","read");q.addProperty("thread",stamp.thread());q.addProperty("id",key);
                    readReceipts.put(stamp.actor(),q);
                }
            }
        }
        if(stamp.action().equals("history") && result.has("unchanged"))
            elapsed.computeIfAbsent("unchanged_history",k->new ArrayList<>()).add((System.nanoTime()-stamp.time())/1_000_000L);
        if(result.has("messages"))for(var json:result.getAsJsonArray("messages")){
            var message=json.getAsJsonObject();var text=message.get("text");
            if(text==null || text.isJsonNull() || !text.getAsString().startsWith("DuBench ") ||
                    message.get("author").getAsString().equals(stamp.actor().toString()))continue;
            long sent=Long.parseLong(text.getAsString().split(" ",3)[1]);
            if(sent>=windowStart && seenMessages.add(message.get("id").getAsString()))
                elapsed.computeIfAbsent("cross_backend_text",k->new ArrayList<>()).add(Math.max(0,now-sent));
        }
        if(!result.has("call") || result.get("call").isJsonNull())return;
        String call=result.get("call").getAsString();
        if(stamp.action().equals("pulse") && result.get("state").getAsString().equals("ringing") && seenRings.add(call)){
            incoming.put(stamp.actor(),call);LOG.info("DUSMP_PHONE_SIGNAL ring {} {}",call,now);
        }else if(stamp.action().equals("dial")){
            LOG.info("DUSMP_PHONE_SIGNAL dial {} {}",call,now-(System.nanoTime()-stamp.time())/1_000_000L);
            LOG.info("DUSMP_PHONE_SIGNAL dial_confirmed {} {}",call,now);
        }else if(stamp.action().equals("answer")){
            LOG.info("DUSMP_PHONE_SIGNAL accept_requested {} {}",call,now-(System.nanoTime()-stamp.time())/1_000_000L);
            LOG.info("DUSMP_PHONE_SIGNAL answer {} {}",call,now);
        }
    }
    private static void finish(){
        end=0;
        for(var entry:elapsed.entrySet()){
            var times=entry.getValue();Collections.sort(times);
            LOG.info("DUSMP_PHONE_BENCH result action={} count={} p95ms={} maxms={}",
                    entry.getKey(),times.size(),times.get((int)Math.ceil(times.size()*.95)-1),times.getLast());
        }
        LOG.info("DUSMP_PHONE_WATCH off_thread={} ordinary={}",offThreadWatches,ordinaryWatches);
        LOG.info("DUSMP_PHONE_BENCH done errors={} outstanding={}",errors,pending.size());
        pending.clear();waiting.clear();elapsed.clear();
    }
}
