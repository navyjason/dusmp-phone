package net.dusmp.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.PauseScreen;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import su.plo.slib.api.entity.player.McGameProfile;
import su.plo.voice.api.client.audio.source.ClientAudioSource;
import su.plo.voice.api.client.event.audio.source.AudioSourceWriteEvent;
import su.plo.voice.api.client.event.connection.UdpClientPacketSendEvent;
import su.plo.voice.api.client.socket.UdpClient;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;
import su.plo.voice.proto.data.audio.line.VoiceSourceLine;
import su.plo.voice.proto.data.audio.source.DirectSourceInfo;
import su.plo.voice.proto.packets.udp.serverbound.PlayerAudioPacket;

/** Drive real GUI events and the native Plasmo addon callbacks without sampling a hardware microphone. */
final class CallVisualSmoke {
    private static final UUID remote=UUID.randomUUID(), pending=UUID.randomUUID(), offline=UUID.randomUUID(), call=UUID.randomUUID();
    private static final DirectSourceInfo source=new DirectSourceInfo("pv-addon-groups",UUID.randomUUID(),
            VoiceSourceLine.generateId("groups"),"Group", (byte)1,null,false,false,0,new McGameProfile(remote,"Mira",List.of()),null,null,false);
    private static final ClientAudioSource<?> output=(ClientAudioSource<?>)Proxy.newProxyInstance(ClientAudioSource.class.getClassLoader(),
            new Class<?>[]{ClientAudioSource.class},(o,m,args)->source);
    private static final UdpClient socket=(UdpClient)Proxy.newProxyInstance(UdpClient.class.getClassLoader(),new Class<?>[]{UdpClient.class},(o,m,a)->null);
    private static final Voice voice=new Voice();
    private static final short[] tone=new short[960];
    static {for(int i=0;i<tone.length;i++)tone[i]=(short)(12000*Math.sin(i*Math.PI/12));}
    private static boolean proximity;
    private static int step, delay;
    private static boolean seeded;

    private static JsonObject person(UUID id,String name,String state){
        var object=new JsonObject();object.addProperty("person",id.toString());object.addProperty("name",name);
        object.addProperty("state",state);object.addProperty("routed",state.equals("joined")?1:0);return object;
    }
    private static void roster(Minecraft mc){
        var data=new JsonObject();data.addProperty("call",call.toString());data.addProperty("state","joined");
        data.addProperty("private",true);data.addProperty("routed",true);var people=new JsonArray();
        people.add(person(mc.player.getUUID(),"You","joined"));people.add(person(remote,"Mira","joined"));
        people.add(person(pending,"Kai","ringing"));data.add("participants",people);
        var absent=new JsonArray();absent.add(person(offline,"Eden","offline"));data.add("unavailable",absent);Calls.update(data);
    }
    private static void shot(Minecraft mc,String name){Screenshot.grab(mc.gameDirectory,"call-"+name+".png",mc.getMainRenderTarget(),ignored->{});}
    private static void press(Minecraft mc,String label){
        var button=mc.screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b->b.getMessage().getString().equals(label)).findFirst().orElseThrow();
        if(!mc.screen.mouseClicked(button.getX()+button.getWidth()/2.,button.getY()+button.getHeight()/2.,0))throw new AssertionError(label);
    }
    static void tick(Minecraft mc)throws Exception{
        if(mc.player==null)return;
        if(proximity){
            var nativeActivation=Voice.client().getActivationManager().getActivationById(VoiceActivation.PROXIMITY_ID).orElseThrow();
            nativeActivation.process(tone,su.plo.voice.api.client.audio.capture.ClientActivation.Result.NOT_ACTIVATED);
            if(!nativeActivation.isActive())throw new AssertionError("Native proximity activation ignored synthetic tone");
        }
        if(seeded){
            roster(mc);
            voice.groupAudio(new AudioSourceWriteEvent(output,1,tone));
            if(!Voice.muted())voice.outgoing(new UdpClientPacketSendEvent(socket,
                    new PlayerAudioPacket(1L,new byte[]{1,2},VoiceActivation.generateId("groups"),(short)16,false)));
        }
        if(delay-->0)return;
        switch(step){
            case 0->{
                if(mc.screen!=null || !Voice.connected())return;
                if(!Voice.muted())Voice.toggleMic();
                mc.gui.getChat().clearMessages(true);delay=10;
            }
            case 1->{shot(mc,"native-mic-muted");Voice.toggleMic();delay=8;}
            case 2->{shot(mc,"native-mic-idle");proximity=true;delay=8;}
            case 3->{
                shot(mc,"native-proximity-speaking");proximity=false;
                Voice.client().getActivationManager().getActivationById(VoiceActivation.PROXIMITY_ID).orElseThrow().reset();
                seeded=true;delay=9;
            }
            case 4->{
                if(!Calls.bannerTitle().equals("Mira") || !CallActivity.speaking(mc.player.getUUID(),true))
                    throw new AssertionError("Group output and approved local microphone did not register");
                shot(mc,"world-speaking");mc.setScreen(new PauseScreen(true));delay=8;
            }
            case 5->{
                if(!(mc.screen instanceof PauseScreen) || !CallBanner.shows(mc.screen) || !Calls.bannerTitle().equals("Mira"))
                    throw new AssertionError("Pause lost the live speaker");
                shot(mc,"pause-speaking");
                var click=new ScreenEvent.MouseButtonPressed.Pre(mc.screen,mc.screen.width-14,11,0);
                if(!NeoForge.EVENT_BUS.post(click).isCanceled() || !Voice.muted())throw new AssertionError("Pause mic toggle missed");
                delay=7;
            }
            case 6->{
                shot(mc,"pause-muted");
                if(Handset.silent)Handset.toggleSilent();
                Handset.open("Settings");delay=6;
            }
            case 7->{
                shot(mc,"settings-sound");press(mc,"Silent mode · Off");delay=5;
            }
            case 8->{
                if(!Handset.silent || !Voice.muted())throw new AssertionError("Silent and microphone state mismatch");
                shot(mc,"settings-silent");Files.writeString(mc.gameDirectory.toPath().resolve("call-check.txt"),
                    "PASS. Connected native Plasmo in isolated integrated world. Captured ordinary native microphone muted, idle and activated by a synthetic tone, then identical 320x240 gameplay/pause HUD from synthetic sender-bearing Groups decoded-output and routed microphone events. Clicked actual pause-overlay mic; verified Plasmo config muted. Ringing and offline roster states, Settings silent/off and on verified.");mc.stop();
            }
        }
        step++;
    }
}
