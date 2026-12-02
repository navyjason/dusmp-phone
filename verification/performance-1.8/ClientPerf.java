package net.dusmp.probe;

import com.google.gson.Gson;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;

import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.core.registries.Registries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;

@Mod(value="dusmp_handshake_probe",dist=Dist.CLIENT)
public class ClientPerf {
    private static final String[] CASES={"idle","remote-notices-30-per-second","open-chat-notices-30-per-second"};
    private final Map<String,Object> report=new LinkedHashMap<>();
    private final Map<String,Object> stages=new LinkedHashMap<>();
    private final long[] frames=new long[100000];
    private int phase,ticks,stage,count,serial;
    private long start,last,gcStart,heapStart,renderCpuStart,processCpuStart;
    public ClientPerf(){
        NeoForge.EVENT_BUS.addListener(this::tick);
        NeoForge.EVENT_BUS.addListener(this::frame);
    }
    private long gc(){
        return ManagementFactory.getGarbageCollectorMXBeans().stream().mapToLong(b->Math.max(0,b.getCollectionTime())).sum();
    }
    private long renderCpu(){return ManagementFactory.getThreadMXBean().getCurrentThreadCpuTime();}
    private long processCpu(){return ((com.sun.management.OperatingSystemMXBean)ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();}
    private long heap(){return Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory();}
    private void save(Minecraft mc,String result)throws Exception{
        report.put("status",result);report.put("cases",stages);
        Files.writeString(mc.gameDirectory.toPath().resolve("perf.json"),new Gson().toJson(report));
    }
    private void frame(RenderFrameEvent.Post e){
        if(phase!=3)return;
        long now=System.nanoTime();
        if(last!=0 && count<frames.length)frames[count++]=now-last;
        last=now;
    }
    private static void press(Minecraft m,String label) {
        var b=m.screen.children().stream().filter(w->w instanceof AbstractButton a && a.getMessage().getString().equals(label))
            .map(w->(AbstractButton)w).findFirst().orElseThrow(()->new IllegalStateException(label+" missing on "+m.screen));
        if(!b.active)throw new IllegalStateException(label+" disabled");b.onPress();
    }
    private static Object field(Object owner,String name)throws Exception{
        var field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(owner);
    }
    private void tick(ClientTickEvent.Post e){
        var m=Minecraft.getInstance();if(phase==99 || m.getOverlay()!=null)return;
        try{
            if(phase==0 && m.screen instanceof TitleScreen){
                phase=1;m.options.pauseOnLostFocus=false;
                GLFW.glfwHideWindow(m.getWindow().getWindow());
                var rules=new GameRules();rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(1,null);
                rules.getRule(GameRules.RULE_DAYLIGHT).set(false,null);
                rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false,null);
                rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false,null);
                var settings=new LevelSettings("Profile performance",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,rules,WorldDataConfiguration.DEFAULT);
                m.createWorldOpenFlows().createFreshLevel("PrivatePerf"+System.currentTimeMillis(),settings,new WorldOptions(47L,false,false),
                    r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),m.screen);
                return;
            }
            if(m.player==null || phase==0)return;
            ticks++;
            if(phase==1){
                if(m.screen!=null){m.setScreen(null);ticks=0;return;}
                if(ticks<240)return;
                m.player.setYRot(90);m.player.setXRot(4);
                report.put("mods",ModList.get().getMods().size());report.put("phone",ModList.get().isLoaded("dusmp_phone"));
                report.put("renderer",GL11.glGetString(GL11.GL_RENDERER));report.put("width",m.getWindow().getWidth());report.put("height",m.getWindow().getHeight());
                report.put("selectedPacks",m.getResourcePackRepository().getSelectedIds());
                report.put("renderDistance",m.options.renderDistance().get());report.put("fpsLimit",m.options.framerateLimit().get());
                phase=2;ticks=0;return;
            }
            if((phase==2 || phase==3) && stage>=1){
                var server=m.getSingleplayerServer();var uuid=m.player.getUUID();
                int packets=ticks%2==0?2:1;
                for(int i=0;i<packets;i++){
                    var component=Component.literal("[Islands] ").withStyle(net.minecraft.ChatFormatting.GOLD)
                        .append(Component.literal("Ranger "+(serial%60)+" ").withColor(0x71b9dd))
                        .append(Component.literal("sent notice "+(++serial)).withStyle(net.minecraft.ChatFormatting.WHITE));
                    server.execute(()->server.getPlayerList().getPlayer(uuid).connection.send(new ClientboundSystemChatPacket(component,false)));
                }
            }
            if(phase==2 && ticks>=80){
                start=System.nanoTime();last=0;count=0;gcStart=gc();heapStart=heap();renderCpuStart=renderCpu();processCpuStart=processCpu();phase=3;return;
            }
            if(phase==3 && System.nanoTime()-start>=16_000_000_000L){
                if(count<10 || count==frames.length)throw new IllegalStateException("Frame sampling failed");
                long[] samples=Arrays.copyOf(frames,count);double sec=Arrays.stream(samples).sum()*1e-9;
                var data=new LinkedHashMap<String,Object>();
                data.put("frames",count);data.put("seconds",sec);data.put("fps",count/sec);
                data.put("renderThreadCpuMsPerFrame",(renderCpu()-renderCpuStart)/1e6/count);
                data.put("processCoreEquivalents",(processCpu()-processCpuStart)/1e9/sec);
                data.put("heapEndMiB",heap()/1048576.0);
                data.put("gcMs",gc()-gcStart);data.put("heapDeltaMiB",(heap()-heapStart)/1048576.0);
                Files.writeString(m.gameDirectory.toPath().resolve(CASES[stage]+".ns"),Arrays.toString(samples));
                Arrays.sort(samples);
                for(int percentile:new int[]{50,95,99})data.put("p"+percentile+"Ms",samples[(int)Math.ceil(count*percentile/100.0)-1]/1e6);
                data.put("over33ms",Arrays.stream(samples).filter(f->f>33_333_333).count());data.put("maxMs",samples[count-1]/1e6);
                if(stage>=1){
                    var field=net.minecraft.client.gui.components.ChatComponent.class.getDeclaredField("allMessages");
                    field.setAccessible(true);
                    var rows=(List<?>)field.get(m.gui.getChat());
                    long notices=rows.stream().filter(r->((GuiMessage)r).content().getString().contains("sent notice ")).count();
                    data.put("noticesInNativeHistory",notices);
                    if(notices<80)throw new IllegalStateException("Missing delivered notices: "+notices);
                }
                if(stage==2){
                    if(m.screen==null)throw new IllegalStateException("Open-chat exercise lost its screen");
                    data.put("chatScreen",m.screen.getClass().getName());
                    if(ModList.get().isLoaded("dusmp_phone")){
                        long rows=m.screen.children().stream().filter(w->w.getClass().getSimpleName().equals("NativeChatRow")).count();
                        if(rows==0)throw new IllegalStateException("Not rendering real native rows in DuOS Global");
                        data.put("visibleNativeRows",rows);
                    }
                }
                data.put("sentIncludingWarmup",serial);stages.put(CASES[stage],data);
                ticks=0;stage++;serial=0;phase=stage<CASES.length?2:4;
                if(stage==2)KeyMapping.click(m.options.keyChat.getKey());
                save(m,"running");return;
            }
            if(phase==4){
                if(!ModList.get().isLoaded("dusmp_phone")){save(m,"pass");phase=99;m.stop();return;}
                phase=5;ticks=0;return;
            }
            if(phase==5 && ticks>=10){
                press(m,"Emoji");
                Object screen=m.screen;
                if(!screen.getClass().getName().equals("net.dusmp.phone.ChatEmojiPicker"))throw new IllegalStateException("Unexpected picker "+screen.getClass());
                var f=screen.getClass().getDeclaredField("catalog");f.setAccessible(true);
                List<?> catalog=(List<?>)f.get(screen);
                Set<?> actual=new HashSet<>((List<?>)Class.forName("com.hrznstudio.emojiful.ClientEmojiHandler").getField("ALL_EMOJIS").get(null));
                Set<Object> glyphs=new HashSet<>();
                for(var item:catalog){var glyph=item.getClass().getDeclaredMethod("glyph");glyph.setAccessible(true);glyphs.add(glyph.invoke(item));}
                report.put("emojiPickerEntries",glyphs.size());report.put("emojiSourceEntries",actual.size());
                long matches=glyphs.stream().filter(actual::contains).count();report.put("emojiSourceMatches",matches);
                if(matches!=glyphs.size() || matches<=8)throw new IllegalStateException("Real Emojiful catalog unavailable");
                phase=6;ticks=0;
            }
            if(phase==6 && ticks>=60){
                Screenshot.grab(m.gameDirectory,"emoji-source.png",m.getMainRenderTarget(),ignored->{});
                var buttons=(List<?>)field(m.screen,"choices");
                if(buttons.isEmpty())throw new IllegalStateException("No visible emoji buttons");
                var first=(AbstractButton)buttons.getFirst();
                String selected=":"+first.getMessage().getString()+":";first.onPress();
                boolean inserted=m.screen.children().stream().anyMatch(w->w instanceof net.minecraft.client.gui.components.EditBox input && input.getValue().equals(selected));
                report.put("insertedEmoji",inserted?selected:"");
                if(!inserted)throw new IllegalStateException("Emoji button did not insert its registered shortcode");
                phase=99;save(m,"pass");m.stop();
            }
        }catch(Throwable failure){
            failure.printStackTrace();phase=99;try{save(m,"failed: "+failure);}catch(Exception ignored){}m.stop();
        }
    }
}
