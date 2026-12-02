package net.dusmp.phone;

import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import su.plo.config.entry.BooleanConfigEntry;
import su.plo.config.entry.DoubleConfigEntry;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.audio.capture.AudioCapture;
import su.plo.voice.api.client.audio.device.InputDevice;
import su.plo.voice.api.client.config.ClientConfig;
import su.plo.voice.api.client.event.audio.capture.AudioCaptureEvent;
import su.plo.voice.api.client.audio.source.ClientAudioSource;
import su.plo.voice.api.client.audio.source.ClientSourceManager;
import su.plo.voice.api.client.event.connection.UdpClientPacketReceivedEvent;
import su.plo.voice.api.client.event.connection.UdpClientPacketSendEvent;
import su.plo.voice.api.client.socket.UdpClient;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;
import su.plo.voice.proto.data.audio.line.VoiceSourceLine;
import su.plo.voice.proto.data.audio.source.PlayerSourceInfo;
import su.plo.voice.proto.data.player.VoicePlayerInfo;
import su.plo.voice.proto.packets.udp.clientbound.SourceAudioPacket;
import su.plo.voice.proto.packets.udp.serverbound.PlayerAudioPacket;

public class VoiceRouteChecks {
    static <T> T stub(Class<T> type,Function<String,Object> methods){
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(obj,method,args)->methods.apply(method.getName())));
    }
    static final UdpClient socket=stub(UdpClient.class,method->null);
    static final UUID GROUPS=VoiceActivation.generateId("groups");
    static final UUID PROXIMITY=VoiceActivation.PROXIMITY_ID;
    static final UUID speaker=UUID.randomUUID();
    static void send(Calls.Route route,UUID activation,boolean hear){
        var packet=new PlayerAudioPacket(1L,new byte[]{1,2},activation,(short)16,false);
        var event=new UdpClientPacketSendEvent(socket,packet);
        Voice.filterSent(route,event);
        assertAudible(hear,event.isCancelled(),"sent "+activation);
    }
    static void receive(Calls.Route route,UUID line,UUID player,boolean hear){
        UUID sourceID=UUID.randomUUID();
        var playerInfo=new VoicePlayerInfo(player,"Player",false,false,false);
        var sourceInfo=new PlayerSourceInfo("plasmovoice",sourceID,line,"player",(byte)1,null,false,false,0,playerInfo);
        var source=stub(ClientAudioSource.class,method->sourceInfo);
        var manager=stub(ClientSourceManager.class,method->Optional.of(source));
        var packet=new SourceAudioPacket(1L,(byte)1,new byte[]{1,2},sourceID,(short)16);
        var event=new UdpClientPacketReceivedEvent(socket,packet);
        Voice.filterReceived(route,manager,event);
        assertAudible(hear,event.isCancelled(),"received "+line);
    }
    static void assertAudible(boolean expected,boolean cancelled,String detail){
        if(expected==cancelled)throw new AssertionError(detail+" audible expected="+expected+", cancelled="+cancelled);
    }
    private static void microphone(double gain,int expected) throws Exception{
        var voice=new Voice();
        var micMuted=new BooleanConfigEntry(false);
        var normal=new BooleanConfigEntry(false);
        var volume=new DoubleConfigEntry(gain,0.0,2.0);
        var flags=stub(ClientConfig.Voice.class,method->switch(method){
            case "getMicrophoneVolume" -> volume;
            case "getMicrophoneDisabled" -> micMuted;
            default -> normal;
        });
        var config=stub(ClientConfig.class,method->flags);
        var client=Voice.class.getDeclaredField("client");client.setAccessible(true);
        client.set(voice,stub(PlasmoVoiceClient.class,method->config));
        var input=stub(InputDevice.class,method->new AudioFormat(48000,16,2,true,false));
        var capture=stub(AudioCapture.class,method->null);
        var pcm=new short[1920];
        for(int i=0;i<pcm.length;i+=2){pcm[i]=1500;pcm[i+1]=500;}
        var idle=new AudioCaptureEvent(capture,input,pcm);voice.capture(idle);
        if(idle.isFlushActivations())throw new AssertionError("Idle voice was suspended");
        var buffer=Voice.class.getDeclaredField("samples");buffer.setAccessible(true);buffer.set(null,new ByteArrayOutputStream());
        var recording=new AudioCaptureEvent(capture,input,pcm);voice.capture(recording);
        if(pcm[0]!=1500 || pcm[1]!=500)throw new AssertionError("Voice notes changed the raw mic event");
        if(!recording.isFlushActivations())throw new AssertionError("Live activations during a voice note");
        micMuted.set(true);
        var muted=new AudioCaptureEvent(capture,input,pcm);voice.capture(muted);
        if(!muted.isFlushActivations())throw new AssertionError("Muted note leaked live voice");
        var finish=Voice.class.getDeclaredMethod("finish");finish.setAccessible(true);
        byte[] wav=(byte[])finish.invoke(null);
        try(var stream=AudioSystem.getAudioInputStream(new ByteArrayInputStream(wav))){
            var f=stream.getFormat();
            if(f.getSampleRate()!=16000 || f.getChannels()!=1 || stream.getFrameLength()!=320)
                throw new AssertionError("Unexpected voice clip rate, channel count, or duration");
            byte[] data=stream.readAllBytes();
            if(data[0]!=(byte)expected || data[1]!=(byte)(expected>>8))
                throw new AssertionError("Incorrect microphone gain or stereo downmix at "+gain);
        }
    }
    private static void polling(){
        for(boolean legacy:new boolean[]{false,true}){
            var requests=new ArrayList<String>();
            var replies=new ArrayList<String>();
            PhonePoll.send(new com.google.gson.JsonObject(),(action,params,done)->{
                requests.add(action);
                var res=new com.google.gson.JsonObject();
                if(action.equals("pulse"))res.add("call",com.google.gson.JsonNull.INSTANCE);
                if(!legacy || action.equals("home"))res.add("events",new com.google.gson.JsonArray());
                done.accept(res);
            },r->{if(r.has("call"))replies.add("call");},r->{if(r.has("events"))replies.add("events");},
                    ()->replies.add("complete"));
            if(!requests.equals(legacy?java.util.List.of("pulse","home"):java.util.List.of("pulse"))
                    || !replies.equals(java.util.List.of("call","events","complete")))throw new AssertionError("Poll compatibility");
        }
        for(boolean combined:new boolean[]{false,true}){
            var requests=new ArrayList<String>();var replies=new ArrayList<String>();
            var params=new com.google.gson.JsonObject();params.addProperty("thread","dm:test");
            var read=new PhonePoll.Read("history",params,response->{
                if(response.has("error"))replies.add("history denied");
            });
            PhonePoll.send(new com.google.gson.JsonObject(),read,(action,q,done)->{
                requests.add(action);
                var res=new com.google.gson.JsonObject();var denied=new com.google.gson.JsonObject();denied.addProperty("error","Access denied");
                if(action.equals("pulse")){
                    if(!q.getAsJsonObject("history").equals(params))throw new AssertionError("Lost audience");
                    res.add("call",com.google.gson.JsonNull.INSTANCE);res.add("events",new com.google.gson.JsonArray());
                    if(combined)res.add("history",denied);
                }else res=denied;
                done.accept(res);
            },r->replies.add("call"),r->replies.add("notifications"),()->replies.add("complete"));
            if(!requests.equals(combined?List.of("pulse"):List.of("pulse","history")) ||
                    !replies.equals(List.of("call","history denied","notifications","complete")))throw new AssertionError("Independent history denial");
        }
    }
    public static void main(String[] args) throws Exception{
        ConversationReadsChecks.main(args);
        WatchedPhoneChecks.run();
        PhoneReadBatchChecks.run();
        System.out.println("Verified bounded poll grouping, per-actor reply IDs, credential separation and legacy fallback.");
        var privateCall=new Calls.Route(true,true,true,Set.of(speaker),Long.MAX_VALUE);
        var openCall=new Calls.Route(true,false,true,Set.of(speaker),Long.MAX_VALUE);
        var connecting=new Calls.Route(true,true,false,Set.of(),0);
        var expired=new Calls.Route(true,false,true,Set.of(speaker),0);
        var idle=new Calls.Route(false,true,false,Set.of(),0);
        var ending=new Calls.Route(false,true,false,Set.of(),0,true);
        for(var route:new Calls.Route[]{privateCall,openCall}){
            send(route,GROUPS,true);
            receive(route,VoiceSourceLine.PROXIMITY_ID,speaker,false);
            receive(route,VoiceSourceLine.PROXIMITY_ID,UUID.randomUUID(),true);
            receive(route,GROUPS,speaker,true);
        }
        send(privateCall,PROXIMITY,false);send(openCall,PROXIMITY,true);
        send(idle,PROXIMITY,true);send(idle,GROUPS,true);
        send(ending,PROXIMITY,true);send(ending,GROUPS,false);
        for(var route:new Calls.Route[]{connecting,expired}){
            send(route,GROUPS,false);send(route,PROXIMITY,false);
            receive(route,VoiceSourceLine.PROXIMITY_ID,speaker,true);
        }
        microphone(1.0,1000);
        microphone(2.0,2000);
        microphone(0.5,500);
        polling();
        VoiceDefaultsChecks.run();
        System.out.println("Verified packet routing, expiry and transfer mute, capture suspension and reviewed WAV samples.");
    }
}
