package net.dusmp.phone;

import com.google.common.io.ByteStreams;
import java.net.DatagramSocket;
import java.util.*;
import javax.crypto.KeyGenerator;
import su.plo.slib.api.server.entity.player.McServerPlayer;
import su.plo.slib.api.server.position.ServerPos3d;
import su.plo.slib.api.server.world.McServerWorld;
import su.plo.voice.api.addon.AddonContainer;
import su.plo.voice.api.client.audio.source.*;
import su.plo.voice.api.client.event.connection.*;
import su.plo.voice.api.client.socket.UdpClient;
import su.plo.voice.api.event.EventBus;
import su.plo.voice.api.server.PlasmoVoiceServer;
import su.plo.voice.api.server.audio.line.ServerSourceLine;
import su.plo.voice.api.server.config.ServerConfig;
import su.plo.voice.api.server.connection.UdpServerConnectionManager;
import su.plo.voice.api.server.player.VoiceServerPlayer;
import su.plo.voice.api.server.socket.UdpServerConnection;
import su.plo.voice.audio.codec.opus.*;
import su.plo.voice.encryption.aes.AesEncryption;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;
import su.plo.voice.proto.data.audio.codec.opus.OpusMode;
import su.plo.voice.proto.data.audio.line.VoiceSourceLine;
import su.plo.voice.proto.data.audio.source.*;
import su.plo.voice.proto.data.player.VoicePlayerInfo;
import su.plo.voice.proto.packets.PacketDirection;
import su.plo.voice.proto.packets.udp.PacketUdpCodec;
import su.plo.voice.proto.packets.udp.clientbound.SourceAudioPacket;
import su.plo.voice.proto.packets.udp.serverbound.PlayerAudioPacket;
import su.plo.voice.server.audio.source.VoiceServerPlayerSource;
import static net.dusmp.phone.LocalVoiceIo.*;

/** Loaded with the unmodified NeoForge Plasmo 2.1.17 and release-candidate phone. */
public final class SyntheticHandset {
    private static final UUID GROUPS=VoiceActivation.generateId("groups");
    private static final UdpClient udp=host(UdpClient.class,(m,a)->null);
    private final AesEncryption encrypt;
    private final UUID[] ids,secrets;
    private final McServerWorld[] worlds=new McServerWorld[2];
    private final int[] locations,positions;
    private final VoiceServerPlayer[] players;
    private final VoiceServerPlayerSource[] proximity;

    public SyntheticHandset(UUID[] ids,UUID[] secrets,int[] ports,DatagramSocket wire)throws Exception {
        this.ids=ids;this.secrets=secrets;
        locations=new int[ids.length];positions=new int[ids.length];
        players=new VoiceServerPlayer[ids.length];proximity=new VoiceServerPlayerSource[ids.length];
        for(int p=0;p<ids.length;p++)positions[p]=p*2;
        if(ids.length>1)locations[1]=1;
        encrypt=new AesEncryption(KeyGenerator.getInstance("AES").generateKey().getEncoded());
        var connections=new ArrayList<UdpServerConnection>();
        var manager=host(UdpServerConnectionManager.class,(m,a)->m.getName().equals("getConnections")?connections:null);
        var bus=host(EventBus.class,(m,a)->m.getName().equals("fire")?true:null);
        var cfg=host(ServerConfig.Voice.class,(m,a)->0);
        var conf=host(ServerConfig.class,(m,a)->cfg);
        var server=host(PlasmoVoiceServer.class,(m,a)->switch(m.getName()){
            case "getUdpConnectionManager"->manager;case "getEventBus"->bus;case "getConfig"->conf;default->null;});
        var line=host(ServerSourceLine.class,(m,a)->VoiceSourceLine.PROXIMITY_ID);
        var addon=host(AddonContainer.class,(m,a)->"plasmovoice");
        for(int i=0;i<worlds.length;i++)worlds[i]=host(McServerWorld.class,(m,a)->null);
        for(int i=0;i<ids.length;i++) {
            final int p=i;
            var profile=new VoicePlayerInfo(ids[i],"Tone"+i,false,false,false);
            var entity=host(McServerPlayer.class,(m,a)->switch(m.getName()){
                case "getUuid" -> ids[p];case "getGameProfile"->profile.toGameProfile();case "canSee"->true;
                case "getServerPosition"->{
                    var pos=a==null || a.length==0?new ServerPos3d():(ServerPos3d)a[0];
                    pos.setWorld(worlds[locations[p]]);pos.setX(positions[p]);pos.setY(70);pos.setZ(0);yield pos;
                }
                default->null;
            });
            players[i]=host(VoiceServerPlayer.class,(m,a)->switch(m.getName()){
                case "getInstance"->entity;case "createPlayerInfo"->profile;default->null;
            });
            var connection=host(UdpServerConnection.class,(m,a)->{
                if(m.getName().equals("getPlayer"))return players[p];
                if(m.getName().equals("sendPacket") && a[0] instanceof SourceAudioPacket packet)
                    send(wire,ports[p],PacketUdpCodec.encode(packet,secrets[p]));
                return null;
            });
            connections.add(connection);
            proximity[i]=new VoiceServerPlayerSource(server,addon,line,null,false,players[i]);
        }
    }
    public void move(int player,int backend){locations[player]=backend;}
    public void place(int player,int backend,int x){locations[player]=backend;positions[player]=x;}
    public byte[] uplink(int speaker,int frequency,boolean inCall,boolean privateMic,boolean ready,boolean group)throws Exception {
        var encoder=new JavaOpusEncoder(48000,false,OpusMode.AUDIO,1024);
        encoder.open();short[] sine=new short[960];
        for(int i=0;i<sine.length;i++)sine[i]=(short)(12000*Math.sin(i*2*Math.PI*frequency/48000.0));
        byte[] audio=encrypt.encrypt(encoder.encode(sine));encoder.close();
        return uplinkPacket(speaker,1,audio,inCall,privateMic,ready,group,(short)16);
    }
    public byte[] uplinkPacket(int speaker,long sequence,byte[] audio,boolean inCall,boolean privateMic,boolean ready,boolean group,short distance)throws Exception {
        var packet=new PlayerAudioPacket(sequence,audio,group?GROUPS:VoiceActivation.PROXIMITY_ID,distance,false);
        var gate=new UdpClientPacketSendEvent(udp,packet);
        Voice.filterSent(new Calls.Route(inCall,privateMic,ready,Set.of(),Long.MAX_VALUE),gate);
        return gate.isCancelled()?null:PacketUdpCodec.encode(packet,secrets[speaker]);
    }
    public void handleProximity(int speaker,byte[] datagram)throws Exception {
        var envelope=PacketUdpCodec.decode(ByteStreams.newDataInput(datagram),PacketDirection.SERVER).orElseThrow();
        check(envelope.getSecret().equals(secrets[speaker]),"Proximity secret mismatch");
        var in=(PlayerAudioPacket)envelope.getPacketUntyped();
        check(in.getActivationId().equals(VoiceActivation.PROXIMITY_ID),"Wrong proximity activation");
        var source=proximity[speaker];
        var out=new SourceAudioPacket(in.getSequenceNumber(),(byte)1,in.getData(),source.getId(),in.getDistance());
        check(source.sendAudioPacket(out,in.getDistance(),null),"Proximity source rejected the packet");
    }
    private SourceAudioPacket admitted(int listener,int speaker,Set<UUID> members,UUID groupSource,byte[] datagram)throws Exception {
        var envelope=PacketUdpCodec.decode(ByteStreams.newDataInput(datagram),PacketDirection.CLIENT).orElseThrow();
        check(envelope.getSecret().equals(secrets[listener]),"Wrong downlink secret");
        var packet=(SourceAudioPacket)envelope.getPacketUntyped();
        boolean local=packet.getSourceId().equals(proximity[speaker].getId());
        check(local || packet.getSourceId().equals(groupSource),"Unrecognized source");
        SourceInfo info=local?proximity[speaker].getSourceInfo():new DirectSourceInfo("pv-addon-groups",groupSource,GROUPS,null,(byte)1,null,false,false,0,null,null,null,true);
        var source=host(ClientAudioSource.class,(m,a)->info);
        var manager=host(ClientSourceManager.class,(m,a)->Optional.of(source));
        var event=new UdpClientPacketReceivedEvent(udp,packet);
        Voice.filterReceived(new Calls.Route(!members.isEmpty(),true,!members.isEmpty(),members,Long.MAX_VALUE),manager,event);
        return event.isCancelled()?null:packet;
    }
    public boolean listen(int listener,int speaker,int tone,boolean joined,UUID groupSource,byte[] datagram)throws Exception {
        var packet=admitted(listener,speaker,joined?Set.of(ids[0],ids[1]):Set.of(),groupSource,datagram);
        if(packet==null)return false;
        var decoder=new JavaOpusDecoder(48000,false,960);decoder.open();
        short[] pcm=decoder.decode(encrypt.decrypt(packet.getData()));decoder.close();
        double iSum=0,qSum=0,power=0;
        for(int i=480;i<pcm.length;i++){
            double a=2*Math.PI*tone*i/48000.0;
            iSum+=pcm[i]*Math.cos(a);qSum+=pcm[i]*Math.sin(a);power+=(double)pcm[i]*pcm[i];
        }
        double fraction=2*(iSum*iSum+qSum*qSum)/(480*power);
        check(pcm.length==960 && fraction>0.70,"Decoded signal lost its synthetic tone");
        return true;
    }

    private final Map<Integer,JavaOpusEncoder> encoders=new HashMap<>();
    private record Stream(int listener,UUID source) {}
    private final Map<Stream,JavaOpusDecoder> decoders=new HashMap<>();

    public byte[] toneFrame(int speaker,int frequency)throws Exception {
        var encoder=encoders.get(speaker);
        if(encoder==null){encoder=new JavaOpusEncoder(48000,false,OpusMode.AUDIO,1024);encoder.open();encoders.put(speaker,encoder);}
        short[] pcm=new short[960];
        for(int i=0;i<pcm.length;i++)pcm[i]=(short)(12000*Math.sin(i*2*Math.PI*frequency/48000.0));
        return encrypt.encrypt(encoder.encode(pcm));
    }

    public boolean playFrame(int listener,int speaker,Set<UUID> members,UUID groupSource,byte[] datagram)throws Exception {
        var packet=admitted(listener,speaker,members,groupSource,datagram);
        if(packet==null)return false;
        var stream=new Stream(listener,packet.getSourceId());var decoder=decoders.get(stream);
        if(decoder==null){decoder=new JavaOpusDecoder(48000,false,960);decoder.open();decoders.put(stream,decoder);}
        short[] pcm=decoder.decode(encrypt.decrypt(packet.getData()));
        check(pcm.length==960,"Wrong decoded frame duration");
        int peak=0;for(short sample:pcm)peak=Math.max(peak,Math.abs((int)sample));
        check(peak>300,"Silent decoded tone");return true;
    }

    public void closeStreams(){encoders.values().forEach(JavaOpusEncoder::close);decoders.values().forEach(JavaOpusDecoder::close);}
}
