package net.dusmp.phone;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;

/** Opt-in fixture: real DuCard packets and autosave with synthetic data.
 * Put the current DuCard JAR in build/identity-edit-check/mods before running. */
final class IdentityEditSmoke {
    private static int phase,delay;
    private static final long started=System.nanoTime();
    private static final List<String> checks=new ArrayList<>();
    private static Object get(Object object,String name)throws Exception{
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
    }
    private static void set(Object object,String name,Object value)throws Exception{
        var f=object.getClass().getDeclaredField(name);f.setAccessible(true);f.set(object,value);
    }
    private static void expect(boolean result,String message){if(!result)throw new AssertionError(message);checks.add(message);}
    private static boolean hasEdit(Minecraft mc){return mc.screen.children().stream().anyMatch(w->w instanceof Button b && b.getMessage().getString().equals(PhoneI18n.tr("dusmp_phone.id_edit_information")));}
    private static void pressEdit(Minecraft mc){
        var b=mc.screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast).filter(w->w.getMessage().getString().equals(PhoneI18n.tr("dusmp_phone.id_edit_information"))).findFirst().orElseThrow();
        expect(b.active,"Edit control is active");
        double x=b.getX()+b.getWidth()/2.0,y=b.getY()+b.getHeight()/2.0;
        expect(mc.screen.mouseClicked(x,y,0),"Edit control accepts pointer input");mc.screen.mouseReleased(x,y,0);
    }
    private static IdentityScreen card(Minecraft mc,boolean owner,boolean ready)throws Exception{
        var ctor=IdentityScreen.class.getDeclaredConstructor(Screen.class,String.class,String.class,boolean.class);ctor.setAccessible(true);
        var screen=ctor.newInstance(null,owner?"":"00000000-0000-0000-0000-000000000777","Alex Vale",owner);
        mc.setScreen(screen);
        if(ready){
            var data=JsonParser.parseString("""
                {"complete":true,"name":"Alex Vale","availableFields":["name","nationality"],
                 "visible":["name","photo","nationality"],"fields":{"name":"Alex Vale","nationality":"BR"},
                 "profile":{"uuid":"00000000-0000-0000-0000-000000000777","fields":{"name":"Alex Vale","nationality":"BR"}}}
                """).getAsJsonObject();
            var accept=IdentityScreen.class.getDeclaredMethod(owner?"acceptDesign":"accept",JsonObject.class);accept.setAccessible(true);accept.invoke(screen,data);
            if(owner)((JsonObject)get(screen,"profile")).addProperty("uuid","00000000-0000-0000-0000-000000000777");
        }
        return screen;
    }
    private static Object nativeProfile(Minecraft mc)throws Exception{
        return mc.screen!=null && mc.screen.getClass().getName().equals("com.arthou.ducard.client.SetupScreen")?get(mc.screen,"profile"):null;
    }
    private static Path stored(Minecraft mc){return mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).resolve("ducard").resolve(mc.player.getUUID()+".json");}
    private static JsonObject storedFields(Minecraft mc)throws Exception{
        var file=stored(mc);return Files.exists(file)?JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonObject("fields"):null;
    }
    static void tick(Minecraft mc)throws Exception{
        if(delay-->0)return;
        if(System.nanoTime()-started>180_000_000_000L)throw new AssertionError("ID edit test timed out at phase "+phase);
        switch(phase){
            case 0->{
                var screen=card(mc,true,true);expect(hasEdit(mc),"Own ID exposes edit");PhoneUiSmoke.verifyLayout(mc);phase++;delay=20;
            }
            case 1->{
                Screenshot.grab(mc.gameDirectory,"id-edit-information.png",mc.getMainRenderTarget(),ignored->{});
                pressEdit(mc);expect(get(mc.screen,"status").equals(PhoneI18n.tr("dusmp_phone.id_edit_unavailable")),"Missing transport reports an actionable error");
                var flip=IdentityScreen.class.getDeclaredMethod("flip");flip.setAccessible(true);flip.invoke(mc.screen);PhoneUiSmoke.verifyLayout(mc);
                expect(hasEdit(mc),"Own ID details retain edit without overlapping Copy");
                var other=card(mc,false,true);expect(!hasEdit(mc),"Another holder's ID has no edit control");
                var edit=IdentityScreen.class.getDeclaredMethod("editInformation");edit.setAccessible(true);edit.invoke(other);
                expect((long)get(other,"editRequestedAt")==0,"Another holder's ID cannot dispatch edits");
                var incomplete=card(mc,true,false);expect(hasEdit(mc),"Incomplete own ID can open the editor");PhoneUiSmoke.verifyLayout(mc);
                set(incomplete,"editRequestedAt",System.nanoTime()-6_000_000_000L);incomplete.tick();
                expect((long)get(incomplete,"editRequestedAt")==0,"Timeout releases the edit control for retry");
                mc.options.pauseOnLostFocus=false;mc.options.renderDistance().set(3);mc.options.simulationDistance().set(3);
                var rules=new GameRules();rules.getRule(GameRules.RULE_SPAWN_CHUNK_RADIUS).set(0,null);
                var settings=new LevelSettings("ID edit test",GameType.CREATIVE,false,Difficulty.PEACEFUL,true,rules,WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel("IdentityEdit-"+System.currentTimeMillis(),settings,new WorldOptions(47L,false,false),WorldPresets::createNormalWorldDimensions,mc.screen);
                phase++;delay=10;
            }
            case 2->{
                if(mc.player==null || mc.getSingleplayerServer()==null)return;
                Object p=nativeProfile(mc);if(p==null)return;
                @SuppressWarnings("unchecked") var fields=(Map<String,String>)p.getClass().getField("fields").get(p);
                fields.put("name","Before ID edit");fields.put("pronouns","He/Him; They/Them");fields.put("sexuality","bisexual; demisexual");fields.put("gender","non_binary");
                int stage=p.getClass().getField("stage").getInt(p);
                Class.forName("com.arthou.ducard.client.DuCardClient").getMethod("send",String.class,Object.class).invoke(null,"draft",Map.of("stage",stage,"fields",fields));
                phase++;delay=20;
            }
            case 3->{
                var saved=storedFields(mc);if(saved==null || !saved.has("name") || !saved.get("name").getAsString().equals("Before ID edit"))return;
                IdentityScreen.open(null);pressEdit(mc);phase++;delay=5;
            }
            case 4->{
                Object p=nativeProfile(mc);if(p==null)return;
                expect(p.getClass().getField("stage").getInt(p)==3,"Phone edit opens the actual DuCard character editor");
                expect(p.getClass().getField("uuid").get(p).equals(mc.player.getStringUUID()),"Only the authenticated player's profile is edited");
                @SuppressWarnings("unchecked") var fields=(Map<String,String>)p.getClass().getField("fields").get(p);
                expect(fields.get("name").equals("Before ID edit"),"Opening the editor preserves stored information");
                var name=mc.screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow();
                name.setValue("Edited from ID");phase++;delay=20;
            }
            case 5->{
                var saved=storedFields(mc);if(saved==null || !saved.get("name").getAsString().equals("Edited from ID"))return;
                expect(saved.get("pronouns").getAsString().equals("He/Him; They/Them"),"Pronouns survive editing from the phone");
                expect(saved.get("sexuality").getAsString().equals("bisexual; demisexual"),"Multiple sexualities survive editing from the phone");
                expect(saved.get("gender").getAsString().equals("non_binary"),"Non-binary gender survives editing from the phone");
                Screenshot.grab(mc.gameDirectory,"id-native-editor.png",mc.getMainRenderTarget(),ignored->{});
                Files.writeString(mc.gameDirectory.toPath().resolve("id-edit-check.txt"),"PASS\n"+String.join("\n",checks)+"\nNative editor autosave persisted Edited from ID.\n");
                phase=6;delay=10;
            }
            case 6->mc.stop();
        }
    }
}
