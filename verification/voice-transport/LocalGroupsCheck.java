package net.dusmp.phone;

import com.google.common.io.ByteStreams;
import java.lang.reflect.InvocationTargetException;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import su.plo.slib.api.entity.player.*;
import su.plo.voice.api.addon.AddonContainer;
import su.plo.voice.api.event.EventBus;
import su.plo.voice.api.server.PlasmoBaseVoiceServer;
import su.plo.voice.api.server.audio.capture.ServerActivation;
import su.plo.voice.api.server.audio.line.BaseServerSourceLine;
import su.plo.voice.api.server.connection.UdpConnectionManager;
import su.plo.voice.api.server.event.connection.*;
import su.plo.voice.api.server.player.VoicePlayer;
import su.plo.voice.api.server.socket.UdpConnection;
import su.plo.voice.groups.GroupsConfig;
import su.plo.voice.groups.api.Group;
import su.plo.voice.groups.api.result.*;
import su.plo.voice.groups.group.GroupsManager;
import su.plo.voice.groups.listener.*;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;
import su.plo.voice.proto.packets.PacketDirection;
import su.plo.voice.proto.packets.udp.PacketUdpCodec;
import su.plo.voice.proto.packets.udp.clientbound.SourceAudioPacket;
import su.plo.voice.proto.packets.udp.serverbound.PlayerAudioPacket;
import su.plo.voice.server.audio.capture.VoiceServerActivation;
import su.plo.voice.server.audio.line.VoiceServerPlayerSetManager;
import su.plo.voice.server.audio.source.VoiceServerBroadcastSource;
import static net.dusmp.phone.LocalVoiceIo.*;

/** Real Groups membership and fan-out. The only wire destinations are loopback sockets. */
public final class LocalGroupsCheck implements AutoCloseable {
    final UUID[] ids,secrets;
    final DatagramSocket[] listeners;
    final DatagramSocket router=bind();
    private final Map<UUID,UdpConnection> online=new HashMap<>();
    final VoicePlayer[] players;
    final GroupsManager groups;
    private final Group call;
    private final GroupsConnectionListener reconnect;
    final VoiceServerActivation activation;
    private final Object handset;
    private static final UUID GROUPS=VoiceActivation.generateId("groups");

    private final Map<String,java.lang.reflect.Method> operations=new HashMap<>();
    LocalGroupsCheck(ClassLoader client,int count)throws Exception {
        ids=new UUID[count];secrets=new UUID[count];players=new VoicePlayer[count];listeners=new DatagramSocket[count];
        int[] ports=new int[count];
        for(int i=0;i<count;i++){
            ids[i]=UUID.randomUUID();secrets[i]=UUID.randomUUID();listeners[i]=bind();ports[i]=listeners[i].getLocalPort();
            int p=i;var profile=new McGameProfile(ids[i],"Tone"+i,List.of());
            var user=host(McPlayer.class,(m,a)->switch(m.getName()){
                case "getUuid"->ids[p];case "getGameProfile"->profile;case "getName"->profile.getName();default->null;
            });
            players[i]=host(VoicePlayer.class,(m,a)->m.getName().equals("getInstance")?user:null);
            online.put(ids[i],connection(i));
        }
        var udp=host(UdpConnectionManager.class,(m,a)->switch(m.getName()){
            case "getConnectionByPlayerId"->Optional.ofNullable(online.get(a[0]));case "getConnections"->online.values();default->null;
        });
        var events=host(EventBus.class,(m,a)->m.getName().equals("fire")?true:null);
        var voice=host(PlasmoBaseVoiceServer.class,(m,a)->m.getName().equals("getEventBus")?events:null);
        var addon=host(AddonContainer.class,(m,a)->"pv-addon-groups");
        var line=new BaseServerSourceLine[1];var sets=new VoiceServerPlayerSetManager[1];
        line[0]=host(BaseServerSourceLine.class,(m,a)->switch(m.getName()){
            case "getId"->GROUPS;
            case "getPlayerSetManager"->sets[0];
            case "createBroadcastSource"->new VoiceServerBroadcastSource(voice,udp,addon,line[0],null,false);
            default->null;
        });
        sets[0]=new VoiceServerPlayerSetManager(line[0]);
        groups=new GroupsManager(new GroupsConfig(),voice,line[0]);
        activation=new VoiceServerActivation(addon,"groups","Groups","",new HashSet<>(),List.of(),0,false,true,false,null,1,null);
        new ActivationListener(groups,activation);
        reconnect=new GroupsConnectionListener(groups);
        var password=UUID.randomUUID().toString();
        call=count==3?((CreateResult.Success)groups.createGroup().name("Phone test").password(password).create()).getGroup():null;
        if(call!=null){
            check(groups.join(players[2],call,"incorrect") instanceof JoinResult.WrongPassword,"Bystander joined");
            for(int i=0;i<2;i++)check(groups.join(players[i],call,password) instanceof JoinResult.Success,"Could not join grouped participant");
        }
        handset=client.loadClass("net.dusmp.phone.SyntheticHandset")
                .getConstructor(UUID[].class,UUID[].class,int[].class,DatagramSocket.class).newInstance(ids,secrets,ports,router);
        for(var method:handset.getClass().getDeclaredMethods())operations.put(method.getName(),method);
    }

    private UdpConnection connection(int p) {
        return host(UdpConnection.class,(m,a)->{
            if(m.getName().equals("getPlayer"))return players[p];
            if(m.getName().equals("sendPacket") && a[0] instanceof SourceAudioPacket packet)
                send(router,listeners[p].getLocalPort(),PacketUdpCodec.encodeThrowing(packet,secrets[p]));
            return null;
        });
    }
    Object client(String name,Object... args)throws Exception {
        var method=Objects.requireNonNull(operations.get(name),name);
        try{return method.invoke(handset,args);}
        catch(InvocationTargetException err){if(err.getCause() instanceof Exception e)throw e;throw err;}
    }
    private void runFrame(String name,int speaker,int tone,boolean privateMic,boolean ready,int[] expectedRaw,int[] expectedPlayed)throws Exception {
        for(boolean group:new boolean[]{true,false}){
            if(group && speaker==2)continue;
            var uplink=(byte[])client("uplink",speaker,tone,speaker!=2,privateMic,ready,group);
            if(uplink==null)continue;
            send(listeners[speaker],router.getLocalPort(),uplink);
            byte[] arrived=read(router,100);
            check(arrived!=null,"Missing uplink");
            if(!group){client("handleProximity",speaker,arrived);continue;}
            var envelope=PacketUdpCodec.decodeThrowing(ByteStreams.newDataInput(arrived),PacketDirection.SERVER);
            check(envelope.getSecret().equals(secrets[speaker]),"Group uplink secret mismatch");
            var packet=(PlayerAudioPacket)envelope.getPacketUntyped();
            check(packet.getActivationId().equals(GROUPS),"Wrong groups activation");
            var result=activation.getActivationListeners().iterator().next().onActivation(players[speaker],packet);
            check(result==ServerActivation.Result.HANDLED,"Groups discarded participant audio");
        }
        int[] raw=new int[3],played=new int[3];
        var source=groups.getSourceByPlayer().get(ids[speaker]);
        for(int i=0;i<3;i++){
            byte[] received;
            while((received=read(listeners[i],15))!=null){
                raw[i]++;
                if((boolean)client("listen",i,speaker,tone,i!=2,source==null?null:source.getId(),received))played[i]++;
            }
        }
        check(Arrays.equals(raw,expectedRaw) && Arrays.equals(played,expectedPlayed),
                name+" unexpected raw="+Arrays.toString(raw)+" played="+Arrays.toString(played));
        System.out.println(name+" UDP arrivals "+Arrays.toString(raw)+" decoded tones "+Arrays.toString(played));
    }
    private static int[] counts(int a,int b,int c){return new int[]{a,b,c};}
    private void exercise()throws Exception{
        runFrame("Private across backends",0,500,true,true,counts(0,1,0),counts(0,1,0));
        runFrame("Open across backends",0,700,false,true,counts(0,1,1),counts(0,1,1));
        runFrame("Remote caller Open before transfer",1,1000,false,true,counts(1,0,0),counts(1,0,0));
        var old=online.remove(ids[1]);reconnect.onPlayerLeave(new UdpClientDisconnectedEvent(old,UdpClientDisconnectedEvent.Reason.RECONNECT));
        check(groups.getPlayerGroup(ids[1])==call && call.getOnlinePlayerCount()==1,"Membership lost on transfer");
        runFrame("Caller reconnecting",1,600,false,false,counts(0,0,0),counts(0,0,0));
        client("move",1,0);
        var fresh=connection(1);online.put(ids[1],fresh);reconnect.onPlayerJoin(new UdpClientConnectedEvent(fresh));
        check(groups.getPlayerGroup(ids[1])==call && call.getOnlinePlayerCount()==2,"Group did not restore");
        runFrame("Same Open setting after transfer",1,800,false,true,counts(2,0,1),counts(1,0,1));
        runFrame("Private after transfer",1,900,true,true,counts(1,0,0),counts(1,0,0));
        runFrame("Open with nearby caller and bystander",0,1100,false,true,counts(0,2,1),counts(0,1,1));
        runFrame("Incoming bystander proximity",2,1300,true,true,counts(1,1,0),counts(1,1,0));
    }
    public void close(){router.close();for(var s:listeners)s.close();}
    public static void main(String[] args)throws Exception{
        var paths=Files.readAllLines(Path.of(args[0])).stream().map(Path::of).toList();
        var urls=new URL[paths.size()];for(int i=0;i<urls.length;i++)urls[i]=paths.get(i).toUri().toURL();
        if(args.length>1){
            try(var client=new URLClassLoader(urls,ClassLoader.getPlatformClassLoader());var check=new LocalGroupsCheck(client,60)){
                new VoiceLoadCheck(check).run(Integer.parseInt(args[1]));
            }
            return;
        }
        try(var client=new URLClassLoader(urls,ClassLoader.getPlatformClassLoader());var check=new LocalGroupsCheck(client,3)){check.exercise();}
        try(var notes=new NoteTestLoader(urls)){notes.loadClass("net.dusmp.phone.NoteBoundary").getMethod("exercise").invoke(null);}
    }
}
