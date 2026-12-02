package net.dusmp.phone;

import java.nio.file.Files;
import java.util.List;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.HumanoidArm;

final class GripSettingsSmoke {
    private static int phase,wait;
    private static boolean allSquare(Screen screen){
        for(var child:screen.children())if(child instanceof AbstractButton w && !w.getMessage().getString().equals("Home"))
            if(w.getWidth()!=w.getHeight() || w.getTooltip()==null)return false;
        return true;
    }
    private static void press(Minecraft mc,String label){
        var b=mc.screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(w->w.getMessage().getString().startsWith(label)).findFirst().orElseThrow();
        var screen=mc.screen;double x=b.getX()+b.getWidth()/2.,y=b.getY()+b.getHeight()/2.;
        if(!screen.mouseClicked(x,y,0))throw new AssertionError("Inaccessible "+label);
        screen.mouseReleased(x,y,0);
    }
    private static void shot(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,"grip-"+name+".png",mc.getMainRenderTarget(),ignored->{});}
    private static void hand(Minecraft mc,HumanoidArm arm,CameraType camera){
        mc.options.mainHand().set(arm);mc.options.broadcastOptions();mc.player.setMainArm(arm);
        mc.options.setCameraType(camera);
        mc.options.fov().set(camera==CameraType.FIRST_PERSON?75:31);
        mc.player.setXRot(3);
    }
    static void tick(Minecraft mc)throws Exception{
        if(mc.player==null || wait-->0)return;
        switch(phase){
            case 0->{
                if(mc.screen!=null)return;
                var server=mc.getSingleplayerServer();var id=mc.player.getUUID();
                server.execute(()->{
                    var player=server.getPlayerList().getPlayer(id);var pos=player.position();
                    player.getAbilities().flying=true;player.onUpdateAbilities();player.teleportTo(pos.x,pos.y+6,pos.z);
                });
                mc.options.bobView().set(false);hand(mc,HumanoidArm.RIGHT,CameraType.FIRST_PERSON);
                KeyMapping.click(Handset.equip.getKey());wait=14;
            }
            case 1->{
                if(!Handset.showing(mc.player))throw new AssertionError("Not equipped");
                shot(mc,"first-right");hand(mc,HumanoidArm.LEFT,CameraType.FIRST_PERSON);wait=10;
            }
            case 2->{shot(mc,"first-left");hand(mc,HumanoidArm.LEFT,CameraType.THIRD_PERSON_FRONT);wait=16;}
            case 3->{shot(mc,"third-left");hand(mc,HumanoidArm.RIGHT,CameraType.THIRD_PERSON_FRONT);wait=16;}
            case 4->{shot(mc,"third-right");mc.options.setCameraType(CameraType.FIRST_PERSON);Handset.open("Settings");wait=7;}
            case 5->{
                if(!allSquare(mc.screen))throw new AssertionError("Settings nonsquare or missing tooltip");
                shot(mc,"settings");press(mc,"Phone appearance");wait=6;
            }
            case 6->{
                if(!allSquare(mc.screen))throw new AssertionError("Appearance nonsquare or missing tooltip");
                shot(mc,"appearance");press(mc,"Back");press(mc,"Ringtone · ");wait=6;
            }
            case 7->{
                if(!allSquare(mc.screen))throw new AssertionError("Ringtone nonsquare or missing tooltip");
                shot(mc,"ringtones");press(mc,"Preview Glass bells");press(mc,"Back");press(mc,"Voice settings");wait=7;
            }
            case 8->{
                if(!PhoneVoiceSettings.isOpen(mc.screen))throw new AssertionError("Native Plasmo unavailable");
                shot(mc,"native-voice");
                Files.writeString(mc.gameDirectory.toPath().resolve("grip-settings.txt"),
                        "PASS 1st/3rd person right/left handset captured. All Settings, Appearance and Ringtones app controls except hardware Home have square hitboxes and tooltips. Real ringtone preview and native Plasmo settings opened.");
                mc.stop();
            }
        }
        phase++;
    }
}
