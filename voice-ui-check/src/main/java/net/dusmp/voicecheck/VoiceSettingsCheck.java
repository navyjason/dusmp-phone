package net.dusmp.voicecheck;

import java.nio.file.*;
import java.util.*;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;
import su.plo.lib.mod.client.gui.screen.*;
import su.plo.lib.mod.client.gui.widget.GuiAbstractWidget;
import su.plo.lib.mod.client.render.RenderUtil;
import su.plo.slib.api.chat.component.McTextComponent;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.client.ModVoiceClient;
import su.plo.voice.client.gui.settings.*;
import su.plo.voice.client.gui.settings.widget.*;
import su.plo.voice.api.client.audio.capture.ClientActivation.Type;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;

/** Drive the real native controls through the active Minecraft screen, on the pinned jar or the candidate. */
@Mod(value="dusmp_voice_ui_check",dist=Dist.CLIENT)
@Addon(id="dusmp-voice-ui-check",name="Settings check",version="1",authors={"DuSMP"})
public final class VoiceSettingsCheck implements AddonInitializer {
    private final boolean baseline="baseline".equals(System.getenv("DUSMP_VOICE_CHECK"));
    private final String runMode=System.getenv("DUSMP_VOICE_CHECK");
    private final boolean defaults="defaults".equals(runMode) || "recheck".equals(runMode);
    private final boolean recheck="recheck".equals(runMode);
    private int step,delay,size;
    private long started=System.nanoTime();
    private final int[][] sizes={{1188,1032,3},{1920,1080,3},{854,480,2},{1600,900,1}};
    private final List<String> report=new ArrayList<>();
    private final String[] tabs={"Volume","Activation","Overlay","Advanced","Hotkeys","Devices"};
    private int tab;
    private double level;
    private DropDownWidget input,output;
    private ActivationThresholdWidget threshold;
    private su.plo.config.entry.BooleanConfigEntry addonToggle;
    public VoiceSettingsCheck(){NeoForge.EVENT_BUS.addListener(this::tick);PlasmoVoiceClient.getAddonsLoader().load(this);}
    public void onAddonInitialize(){}
    private static void require(boolean good,String message){if(!good)throw new IllegalStateException(message);}
    private static void click(Screen screen,double x,double y){
        screen.mouseClicked(x,y,0);screen.mouseReleased(x,y,0);
    }
    private static void click(Minecraft mc,GuiAbstractWidget w){click(mc.screen,w.getX()+w.getWidth()/2.0,w.getY()+w.getHeight()/2.0);}
    private static String label(GuiAbstractWidget widget){
        return RenderUtil.getTextConverter().convert(widget.getText()).getString();
    }
    private static void collect(Object node,Set<Object> seen,List<GuiAbstractWidget> result)throws Exception{
        if(!seen.add(node))return;
        if(node instanceof GuiAbstractWidget w)result.add(w);
        if(node instanceof GuiScreenListener listener)
            for(var child:listener.widgets())collect(child,seen,result);
        if(node instanceof CompositeRowWidget){
            var f=CompositeRowWidget.class.getDeclaredField("widgets");f.setAccessible(true);
            for(var child:(List<?>)f.get(node))collect(child,seen,result);
        }
    }
    private static List<GuiAbstractWidget> controls(VoiceSettingsScreen gui)throws Exception{
        var result=new ArrayList<GuiAbstractWidget>();Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        collect(gui,seen,result);collect(gui.getNavigation().getActiveTab().orElseThrow(),seen,result);
        return result;
    }
    private static GuiAbstractWidget named(VoiceSettingsScreen gui,String text)throws Exception{
        return controls(gui).stream().filter(w->label(w).equals(text)).findFirst().orElseThrow(()->new IllegalStateException("Missing native control "+text));
    }
    private static VoiceSettingsScreen gui(Minecraft mc){return (VoiceSettingsScreen)((ScreenWrapper)mc.screen).getScreen();}
    private static void phoneButton(Minecraft mc,String label){
        var b=mc.screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(w->w.getMessage().getString().equals(label)).findFirst().orElseThrow();
        click(mc.screen,b.getX()+b.getWidth()/2.0,b.getY()+b.getHeight()/2.0);
    }
    private void shot(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,(baseline?"baseline":"candidate")+"-"+sizes[size][0]+"x"+sizes[size][1]+"-scale"+sizes[size][2]+"-"+name+".png",mc.getMainRenderTarget(),c->{});}
    private void resize(Minecraft mc){
        var dims=sizes[size];GLFW.glfwSetWindowSize(mc.getWindow().getWindow(),dims[0],dims[1]);GLFW.glfwPollEvents();
        mc.options.guiScale().set(dims[2]);mc.resizeDisplay();
    }
    private static boolean dropdownOpen(DropDownWidget w)throws Exception{var f=DropDownWidget.class.getDeclaredField("open");f.setAccessible(true);return f.getBoolean(w);}
    private void tick(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        if(step<0 || delay-->0 || mc.getOverlay()!=null)return;
        try {
            if(System.nanoTime()-started>120_000_000_000L)throw new IllegalStateException("Timed out at "+step);
            switch(step){
                case 0 -> {
                    if(mc.screen==null || mc.level!=null)return;
                    if(defaults){
                        var dir=mc.gameDirectory.toPath();var marker=dir.resolve("config/plasmovoice/dusmp-voice-defaults-v1.applied");
                        require(Files.exists(marker)==recheck,"Unexpected marker at title screen");
                        var voice=ModVoiceClient.INSTANCE.getConfig().getVoice();
                        require(voice.getMicrophoneVolume().value()==1.0 && voice.getActivationThreshold().value()==-30.0,"Title screen changed the stock microphone settings");
                        if(recheck)require(Files.getLastModifiedTime(marker).toMillis()==Long.parseLong(Files.readString(dir.resolve("first-marker-time.txt"))),"Migration marker was rewritten");
                    }
                    mc.options.pauseOnLostFocus=false;GLFW.glfwHideWindow(mc.getWindow().getWindow());resize(mc);
                    var rules=new GameRules();rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(1,null);
                    var settings=new LevelSettings("Voice settings",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,rules,WorldDataConfiguration.DEFAULT);
                    mc.createWorldOpenFlows().createFreshLevel("DuVoice-"+System.currentTimeMillis(),settings,new WorldOptions(47L,false,false),WorldPresets::createNormalWorldDimensions,mc.screen);
                }
                case 1 -> {
                    if(mc.player==null || !ModVoiceClient.INSTANCE.getUdpClientManager().isConnected())return;
                    if(defaults){
                        var cfg=ModVoiceClient.INSTANCE.getConfig();var voice=cfg.getVoice();
                        var type=ModVoiceClient.INSTANCE.getActivationManager().getParentActivation().orElseThrow().getType();
                        require(type==(recheck?Type.PUSH_TO_TALK:Type.VOICE) && voice.getMicrophoneVolume().value()==(recheck?1.0:2.0)
                                && voice.getActivationThreshold().value()==(recheck?-30.0:-36.0),"Unexpected live preferences "+type+" "+voice.getMicrophoneVolume().value()+" "+voice.getActivationThreshold().value());
                        var marker=cfg.getConfigFile().toPath().resolveSibling("dusmp-voice-defaults-v1.applied");
                        var prior=mc.gameDirectory.toPath().resolve("first-marker-time.txt");
                        if(recheck)require(Files.getLastModifiedTime(marker).toMillis()==Long.parseLong(Files.readString(prior)),"Second join rewrote the migration");
                        else Files.writeString(prior,Long.toString(Files.getLastModifiedTime(marker).toMillis()));
                        report.add("Real phone connection with Plasmo UDP. Activation "+type+", mic "+voice.getMicrophoneVolume().value()+", threshold "+voice.getActivationThreshold().value()+" dB.");
                        if(recheck){report.add("Manual stock values persisted after quitting and relaunching the same profile. Migration marker timestamp stayed unchanged.");finish(mc);return;}
                    }
                    if(!baseline && size==sizes.length-1){
                        addonToggle=ModVoiceClient.INSTANCE.getAddonConfig(this).addToggle("verify",McTextComponent.literal("Check option"),McTextComponent.literal("Settings test"),false);
                    }
                    mc.setScreen(null);KeyMapping.click(ModVoiceClient.MENU_KEY.getKey());
                }
                case 2 -> {if(mc.screen==null)return;phoneButton(mc,"Voice settings");}
                case 3 -> {
                    if(mc.screen==null)return;
                    shot(mc,"devices");
                    if(baseline){
                        require(!(mc.screen instanceof ScreenWrapper),"baseline should be nested");
                        report.add(Arrays.toString(sizes[size])+" pinned 1fd12df6 nested the native screen. Saved the rendered layout.");
                        if(++size==sizes.length){finish(mc);return;}
                        resize(mc);delay=10;return;
                    }
                    var gui=gui(mc);
                    require(gui.getMinecraftScreen()==mc.screen && gui.getWidth()==mc.screen.width && gui.getHeight()==mc.screen.height,"native GUI did not own the viewport");
                    if(defaults){
                        require(controls(gui).stream().anyMatch(VolumeSliderWidget.class::isInstance),"Missing microphone level slider");
                        require(controls(gui).stream().anyMatch(ActivationThresholdWidget.class::isInstance),"Missing activation threshold");
                        click(mc,named(gui,"Activation"));break;
                    }
                    var group=controls(gui);
                    input=group.stream().filter(DropDownWidget.class::isInstance).map(DropDownWidget.class::cast).findFirst().orElseThrow();
                    click(mc,input);require(dropdownOpen(input),"microphone picker did not open");
                }
                case 4 -> {
                    if(defaults){
                        require(gui(mc).getNavigation().getActiveTab().orElseThrow().getClass().getSimpleName().contains("Activation"),"Could not open Activation");
                        shot(mc,"activation");click(mc,named(gui(mc),"Devices"));break;
                    }
                    shot(mc,"input-picker");
                    var gui=gui(mc);click(mc,input);require(!dropdownOpen(input),"microphone picker did not close");
                    var slider=controls(gui).stream().filter(VolumeSliderWidget.class::isInstance).findFirst().orElseThrow();
                    level=ModVoiceClient.INSTANCE.getConfig().getVoice().getMicrophoneVolume().value();
                    double x=slider.getX()+slider.getWidth()/2.0,y=slider.getY()+slider.getHeight()/2.0;
                    mc.screen.mouseClicked(x,y,0);mc.screen.mouseDragged(x+slider.getWidth()/4.0,y,0,slider.getWidth()/4.0,0);mc.screen.mouseReleased(x,y,0);
                    require(ModVoiceClient.INSTANCE.getConfig().getVoice().getMicrophoneVolume().value()!=level,"microphone volume did not change");
                    ModVoiceClient.INSTANCE.getConfig().getVoice().getMicrophoneVolume().set(level);
                    threshold=controls(gui).stream().filter(ActivationThresholdWidget.class::isInstance).map(ActivationThresholdWidget.class::cast).findFirst().orElseThrow();
                    click(mc,threshold.getButtons().getFirst());require(gui.getTestController().isActive(),"listening test did not start");
                }
                case 5 -> {
                    var gui=gui(mc);
                    if(defaults){
                        shot(mc,"defaults-devices");var cfg=ModVoiceClient.INSTANCE.getConfig();
                        var slider=controls(gui).stream().filter(VolumeSliderWidget.class::isInstance).findFirst().orElseThrow();
                        double x=slider.getX()+slider.getWidth()/2.0,y=slider.getY()+slider.getHeight()/2.0;
                        mc.screen.mouseClicked(x,y,0);mc.screen.mouseDragged(x-slider.getWidth()/6.0,y,0,-slider.getWidth()/6.0,0);mc.screen.mouseReleased(x,y,0);
                        require(cfg.getVoice().getMicrophoneVolume().value()!=2.0,"Native slider could not be changed");
                        cfg.getVoice().getMicrophoneVolume().set(1.0);cfg.getVoice().getActivationThreshold().set(-30.0);
                        cfg.getActivations().getActivation(VoiceActivation.PROXIMITY_ID).orElseThrow().getConfigType().set(Type.PUSH_TO_TALK);
                        cfg.save(false);
                        report.add("1188x1032 at GUI scale 3 used the full native viewport and accepted slider and tab input. Changed back to PTT / 100% / -30 dB for the next launch.");
                        finish(mc);return;
                    }
                    require(gui.getTestController().isActive(),"listening test lost its loopback source");
                    shot(mc,"mic-test");
                    click(mc,threshold.getButtons().getFirst());require(!gui.getTestController().isActive(),"listening test did not stop");
                    mc.screen.mouseScrolled(mc.screen.width/2.0,mc.screen.height-20,0,-12);
                }
                case 6 -> {
                    var gui=gui(mc);var dropdowns=controls(gui).stream().filter(DropDownWidget.class::isInstance).map(DropDownWidget.class::cast).toList();
                    output=dropdowns.stream().filter(w->w!=input).findFirst().orElseThrow();
                    click(mc,output);require(dropdownOpen(output),"output picker did not open after scroll");tab=0;
                }
                case 7 -> {
                    if(tab==0){shot(mc,"output-picker");click(mc,output);}
                    var gui=gui(mc);click(mc,named(gui,tabs[tab]));
                    require(gui.getNavigation().getActiveTab().orElseThrow().getClass().getSimpleName().toLowerCase().contains(tabs[tab].equals("Hotkeys")?"hotkey":tabs[tab].toLowerCase()),"tab did not change to "+tabs[tab]);
                    if(++tab<tabs.length){delay=3;return;}
                    if(addonToggle!=null){
                        String name=RenderUtil.getTextConverter().convert(McTextComponent.translatable("gui.plasmovoice.addons")).getString();
                        click(mc,named(gui,name));
                        require(gui.getNavigation().getActiveTab().orElseThrow().getClass().getSimpleName().equals("AddonsTabWidget"),"add-on tab did not open");
                        delay=3;step++;return;
                    }
                }
                case 8 -> {
                    var gui=gui(mc);
                    if(addonToggle!=null){
                        var toggle=controls(gui).stream().filter(ToggleButton.class::isInstance).findFirst().orElseThrow();
                        boolean before=addonToggle.value();click(mc,toggle);
                        require(before!=addonToggle.value(),"native add-on setting did not change");
                        click(mc,toggle);report.add("Client add-on registered a native toggle. Its tab, toggle and config write passed.");
                    }
                    if(size==0)click(mc,named(gui,"‹ Phone"));else mc.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0);
                }
                case 9 -> {
                    if(mc.screen==null || mc.screen instanceof ScreenWrapper)return;
                    require(mc.screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast).anyMatch(b->b.getMessage().getString().equals("Voice settings")),"did not return to Voice");
                    report.add(Arrays.toString(sizes[size])+" input/output picker, slider drag, listening test start/stop, scroll, tabs and return passed");
                    if(++size==sizes.length){finish(mc);return;}
                    resize(mc);step=1;delay=12;return;
                }
            }
            System.out.println("Voice settings test reached "+step);step++;delay=10;started=System.nanoTime();
        }catch(Throwable failure){
            failure.printStackTrace();if(size<sizes.length)shot(mc,"failure");report.add("FAIL at stage "+step+": "+failure);finish(mc);
        }
    }
    private void finish(Minecraft mc){
        try{Files.write(mc.gameDirectory.toPath().resolve(defaults?runMode+"-report.txt":baseline?"baseline-report.txt":"candidate-report.txt"),report);}catch(Exception failed){failed.printStackTrace();}
        step=-1;mc.stop();
    }
}
