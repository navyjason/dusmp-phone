package net.dusmp.probe;

import java.nio.file.*;
import java.util.concurrent.CompletableFuture;
import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.hat.HatRegistry;
import me.guivnf.mods.hats.common.network.NetworkHelper;
import me.guivnf.mods.hats.common.world.HatsSavedData;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

@Mod(value="duos_compact_hats_fixture",dist=Dist.CLIENT)
public final class CompactHatsCheck {
    private int phase,ticks;
    private final CompactGalleryCheck gallery=new CompactGalleryCheck();
    private CompletableFuture<?> pending;
    private String accName;
    public CompactHatsCheck(){NeoForge.EVENT_BUS.addListener(this::tick);}
    private void next(){System.out.println("COMPACT HATS step "+phase);phase++;ticks=0;}
    private static void press(Minecraft m,String label){point(m,widget(m,label),.5);}
    private static AbstractWidget widget(Minecraft m,String label){
        return m.screen.children().stream().filter(c->c instanceof AbstractWidget w && w.getMessage().getString().equals(label)).map(c->(AbstractWidget)c).findFirst().orElseThrow(()->new AssertionError("Missing "+label+" in "+m.screen.children().stream().filter(c->c instanceof AbstractWidget).map(c->((AbstractWidget)c).getMessage().getString()).toList()));
    }
    private static void point(Minecraft m,AbstractWidget w,double fraction){
        double x=w.getX()+fraction*w.getWidth(),y=w.getY()+w.getHeight()*.5;
        if(!w.active || !w.visible || !m.screen.mouseClicked(x,y,0))throw new AssertionError(w.getMessage()+" inactive");
        m.screen.mouseReleased(x,y,0);
    }
    private static void shot(Minecraft m,String name){Screenshot.grab(m.gameDirectory,"compact-hats-"+name+".png",m.getMainRenderTarget(),c->{});}
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    private void tick(ClientTickEvent.Post event){
        var m=Minecraft.getInstance();if(phase<0 || m.getOverlay()!=null)return;
        try{
            if(phase==0){if(!(m.screen instanceof TitleScreen))return;
                m.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);GLFW.glfwHideWindow(m.getWindow().getWindow());GLFW.glfwSetWindowSize(m.getWindow().getWindow(),640,480);m.options.guiScale().set(2);m.resizeDisplay();
                String world="CompactHats"+System.currentTimeMillis();GameRules rules=new GameRules();rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(1,null);var ls=new LevelSettings(world,GameType.SURVIVAL,false,Difficulty.PEACEFUL,true,rules,WorldDataConfiguration.DEFAULT);
                m.createWorldOpenFlows().createFreshLevel(world,ls,new WorldOptions(47L,false,false),r->r.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).createWorldDimensions(),m.screen);next();return;}
            if(++ticks>1800)throw new AssertionError("Timed out " + phase);if(ticks<12 || m.player==null)return;
            switch(phase){
                case 1->{if(m.screen!=null)m.setScreen(null);if(HatRegistry.get("Top Hat")==null)return;var server=m.getSingleplayerServer();var uuid=m.player.getUUID();pending=server.submit(()->{
                    var sp=server.getPlayerList().getPlayer(uuid);var data=HatsSavedData.get(sp.serverLevel());var user=data.getOrCreatePlayer(uuid);var top=HatRegistry.get("Top Hat").asHatPart(2);check(!top.accessories.isEmpty(),"With supplied raw hats Top Hat should have accessories");accName=top.accessories.getFirst().name;user.inventory.clear();user.inventory.add(top);data.setDirty();NetworkHelper.syncInventory(sp,data);});next();}
                case 2->{if(!pending.isDone())return;pending.join();if(ClientHatCache.getLocalInventory().isEmpty())return;Class.forName("net.dusmp.phone.HatsAppScreen").getMethod("open").invoke(null);next();}
                case 3->{check(m.screen.width==320 && m.screen.height==240,"Compact 320x240 GUI: "+m.screen.width+"×"+m.screen.height);var field=widget(m,"Search hats");point(m,field,.2);m.screen.charTyped('T',0);m.screen.charTyped('o',0);m.screen.charTyped('p',0);check(((EditBox)field).getValue().equals("Top"),"Search typing");next();}
                case 4->{shot(m,"browse");press(m,"Top Hat");next();}
                case 5->{shot(m,"preview");double x=m.screen.width/2.,y=m.screen.height/3.;check(m.screen.mouseClicked(x,y,0),"Preview did not accept drag");check(m.screen.mouseDragged(x+47,y+12,0,47,12),"Drag not routed");m.screen.mouseReleased(x+47,y+12,0);check(m.screen.keyPressed(GLFW.GLFW_KEY_RIGHT,0,0),"Arrow key not consumed");check((float)CompactGalleryCheck.state(m,"rotation")>80 && (float)CompactGalleryCheck.state(m,"tilt")>0,"Rotation did not persist");phase=14;ticks=0;}
                case 14->{shot(m,"rotated");press(m,"Colour");phase=6;ticks=0;}
                case 6->{var sliders=m.screen.children().stream().filter(w->w instanceof AbstractSliderButton).map(w->(AbstractSliderButton)w).toList();check(sliders.size()==7,"Seven native colour channels");for(var w:sliders)check(w.visible && w.getY()>=25 && w.getBottom()<=m.screen.height-40,"compact slider bounds");point(m,sliders.getFirst(),.76);point(m,sliders.get(5),.82);next();}
                case 7->{shot(m,"colour");press(m,"Glint off");press(m,"Back");press(m,"Accessories");next();}
                case 8->{press(m,accName);next();}
                case 9->{shot(m,"accessories");press(m,"Done");press(m,"Equip");next();}
                case 10->{if(ClientHatCache.getEntityHat(m.player.getUUID())==null)return;widget(m,"Take off");var uuid=m.player.getUUID();var server=m.getSingleplayerServer();pending=server.submit(()->{
                    HatPart hat=HatsSavedData.get(server.getPlayerList().getPlayer(uuid).serverLevel()).getOrCreatePlayer(uuid).equippedHat;check(hat.name.equals("Top Hat") && hat.colour[0]>.7 && hat.hsb[1]>.6 && hat.enchanted && hat.accessories.stream().anyMatch(a->a.name.equals(accName)&&a.isShowing),"Authoritative server did not save edited colour, glint and selected accessory");});next();}
                case 11->{if(!pending.isDone())return;pending.join();press(m,"Take off");next();}
                case 12->{if(ClientHatCache.getEntityHat(m.player.getUUID())!=null)return;widget(m,"Equip");next();}
                case 13->{if(!gallery.tick(m))return;Files.writeString(m.gameDirectory.toPath().resolve("compact-result.txt"),"PASS compact 320x240 GUI, search, preview, seven sliders, red and saturation edits, glint, accessory "+accName+", authoritative survival equip + removal, drag and keyboard preview rotation, both viewfinders, both digital captures, physical camera file import and native print, warm/cold unsent previews");phase=-1;m.stop();}
            }
        }catch(Throwable failure){failure.printStackTrace();try{Files.writeString(m.gameDirectory.toPath().resolve("compact-result.txt"),"FAIL "+failure);}catch(Exception ignored){}phase=-1;m.stop();}
    }
}
