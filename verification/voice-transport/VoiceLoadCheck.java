package net.dusmp.phone;

import com.google.common.io.ByteStreams;
import com.google.gson.Gson;
import java.net.Inet4Address;
import java.util.*;
import java.util.concurrent.locks.LockSupport;
import su.plo.voice.api.server.audio.capture.ServerActivation;
import su.plo.voice.groups.api.result.CreateResult;
import su.plo.voice.groups.api.result.JoinResult;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;
import su.plo.voice.proto.packets.PacketDirection;
import su.plo.voice.proto.packets.udp.PacketUdpCodec;
import su.plo.voice.proto.packets.udp.clientbound.SourceAudioPacket;
import su.plo.voice.proto.packets.udp.serverbound.PlayerAudioPacket;
import static net.dusmp.phone.LocalVoiceIo.*;

/** Ten separated neighborhoods, each with a four-person call and two independent bystanders. */
final class VoiceLoadCheck {
    private static final UUID GROUPS=VoiceActivation.generateId("groups");
    private static final long FRAME_NS=20_000_000L;
    private final LocalGroupsCheck rig;
    private final List<Set<UUID>> membership=new ArrayList<>();
    private final Set<Integer> talkers=new HashSet<>(),audibleListeners=new HashSet<>();
    private final List<Long> arrivalTimes=new ArrayList<>(),playTimes=new ArrayList<>(),workTimes=new ArrayList<>();
    private long expectedRaw,expectedPlay,raw,played,duplicatePlay,unexpected,missing,mutedOverlap,upBytes,downBytes,uplinks,groupUplinks,proximityUplinks;

    VoiceLoadCheck(LocalGroupsCheck rig)throws Exception {
        this.rig=rig;
        for(int room=0;room<10;room++){
            String password=UUID.randomUUID().toString();
            var group=((CreateResult.Success)rig.groups.createGroup().name("Call "+room).password(password).create()).getGroup();
            var members=new HashSet<UUID>();
            for(int seat=0;seat<4;seat++){
                int p=room*6+seat;
                check(rig.groups.join(rig.players[p],group,password) instanceof JoinResult.Success,"Call admission");members.add(rig.ids[p]);
            }
            for(int seat=0;seat<6;seat++){
                int p=room*6+seat;rig.client("place",p,backend(p),room*96+seat*2);
                membership.add(seat<4?Set.copyOf(members):Set.of());
            }
        }
    }
    private static int backend(int p){int seat=p%6;return seat<2||seat==4?0:1;}
    private static boolean member(int p){return p%6<4;}
    private static boolean inCall(int a,int b){return a/6==b/6 && member(a) && member(b);}
    private static boolean nearby(int a,int b){return a/6==b/6 && backend(a)==backend(b);}

    private void frame(int tick,boolean measured)throws Exception {
        var speakers=new ArrayList<Integer>();
        for(int room=0;room<10;room++){
            speakers.add(room*6+(tick/50+room)%4);
            int position=(room-tick/50%10+10)%10;
            if(position%3==0)speakers.add(room*6+4+tick/500%2);
        }
        long[] started=new long[60];int[] expected=new int[60];int incoming=0;
        boolean[][] allowed=new boolean[60][60],heard=new boolean[60][60];
        for(int s:speakers){
            if(measured)talkers.add(s);
            boolean open=(tick/25+s/6)%2==0;
            int seq=tick*64+s;
            var audio=(byte[])rig.client("toneFrame",s,350+s*50);
            started[s]=System.nanoTime();
            for(boolean group:new boolean[]{true,false}){
                if(group&&!member(s))continue;
                byte[] packet=(byte[])rig.client("uplinkPacket",s,(long)seq,audio,member(s),!open,true,group,(short)32);
                if(packet==null)continue;
                send(rig.listeners[s],rig.router.getLocalPort(),packet);incoming++;
                if(measured){upBytes+=packet.length;uplinks++;if(group)groupUplinks++;else proximityUplinks++;}
            }
            for(int d=0;d<60;d++)if(d!=s){
                int copies=(inCall(s,d)?1:0)+(nearby(s,d)&&(!member(s)||open)?1:0);
                expected[d]+=copies;allowed[s][d]=copies>0;
                if(measured){expectedRaw+=copies;if(copies>0)expectedPlay++;}
            }
        }
        for(int n=0;n<incoming;n++){
            byte[] arrived=read(rig.router,50);if(arrived==null)continue;
            var envelope=PacketUdpCodec.decodeThrowing(ByteStreams.newDataInput(arrived),PacketDirection.SERVER);
            var packet=(PlayerAudioPacket)envelope.getPacketUntyped();int s=(int)packet.getSequenceNumber()%64;
            check(s<60 && rig.secrets[s].equals(envelope.getSecret()),"Invalid uplink secret or sequence");
            if(packet.getActivationId().equals(GROUPS)){
                var accepted=rig.activation.getActivationListeners().iterator().next().onActivation(rig.players[s],packet);
                check(accepted==ServerActivation.Result.HANDLED,"Call activation rejected");
            }else rig.client("handleProximity",s,arrived);
        }
        for(int offset=0;offset<60;offset++){
            int d=(tick+offset)%60;
            for(int n=0;n<expected[d];n++){
                var bytes=read(rig.listeners[d],35);if(bytes==null)break;
                long arrival=System.nanoTime();
                var envelope=PacketUdpCodec.decodeThrowing(ByteStreams.newDataInput(bytes),PacketDirection.CLIENT);
                var packet=(SourceAudioPacket)envelope.getPacketUntyped();int s=(int)packet.getSequenceNumber()%64;
                boolean valid=packet.getSequenceNumber()/64==tick && s<60 && allowed[s][d];
                if(measured){raw++;downBytes+=bytes.length;if(!valid)unexpected++;}
                if(!valid)continue;
                var group=rig.groups.getSourceByPlayer().get(rig.ids[s]);
                boolean audible=(boolean)rig.client("playFrame",d,s,membership.get(d),group==null?null:group.getId(),bytes);
                if(measured)arrivalTimes.add(arrival-started[s]);
                if(audible){
                    if(measured){played++;audibleListeners.add(d);if(heard[s][d])duplicatePlay++;playTimes.add(System.nanoTime()-started[s]);}
                    heard[s][d]=true;
                }else if(measured)mutedOverlap++;
            }
        }
        if(measured)for(int s:speakers)for(int d=0;d<60;d++)if(allowed[s][d]&&!heard[s][d])missing++;
    }

    private static double millis(long nanos){return Math.round(nanos/1000.0)/1000.0;}
    private static Map<String,Double> quantiles(List<Long> data){
        Collections.sort(data);var values=new LinkedHashMap<String,Double>();
        for(int p:new int[]{50,95,99,100})values.put("p"+p,millis(data.get(Math.min(data.size()-1,(data.size()*p+99)/100-1))));
        return values;
    }
    void run(int seconds)throws Exception {
        check(seconds>=1 && seconds<=60,"Use 1–60 measured seconds");
        for(int tick=0;tick<75;tick++)frame(tick,false);
        int rounds=seconds*50,late=0;long started=System.nanoTime();
        for(int i=0;i<rounds;i++){
            long target=started+FRAME_NS*i;long wait=target-System.nanoTime();if(wait>0)LockSupport.parkNanos(wait);
            long ts=System.nanoTime();if(ts-target>=FRAME_NS)late++;
            frame(i+75,true);workTimes.add(System.nanoTime()-ts);
        }
        long remaining=started+rounds*FRAME_NS-System.nanoTime();if(remaining>0)LockSupport.parkNanos(remaining);
        long elapsed=System.nanoTime()-started;
        for(var endpoint:rig.listeners)while(read(endpoint,2)!=null)unexpected++;
        rig.client("closeStreams");
        var out=new LinkedHashMap<String,Object>();out.put("endpoints",60);out.put("backends",2);out.put("groups",10);out.put("concurrentCallTalkers",10);out.put("concurrentBystanderTalkers",4);
        out.put("distinctTalkers",talkers.size());out.put("distinctRecipients",audibleListeners.size());out.put("targetSeconds",seconds);out.put("elapsedMs",millis(elapsed));out.put("speechFrames",rounds*14);out.put("roundsOverOneFrameBehind",late);
        out.put("groupUplinks",groupUplinks);out.put("proximityUplinks",proximityUplinks);out.put("expectedRaw",expectedRaw);out.put("received",raw);out.put("expectedPlayed",expectedPlay);out.put("played",played);
        out.put("missingPlayed",missing);out.put("unexpectedDeliveries",unexpected);out.put("duplicatePlayed",duplicatePlay);out.put("overlappingCopiesSuppressed",mutedOverlap);
        out.put("uplinkDatagramBytes",upBytes);out.put("downlinkDatagramBytes",downBytes);
        int header=rig.router.getLocalAddress() instanceof Inet4Address?28:48;out.put("ipAndUdpHeaderBytesPerPacket",header);out.put("bytesWithIpUdpHeaders",upBytes+downBytes+(uplinks+raw)*header);
        out.put("dispatchToReadMs",quantiles(arrivalTimes));out.put("dispatchToDecodedPcmMs",quantiles(playTimes));out.put("roundWorkMs",quantiles(workTimes));
        System.out.println(new Gson().toJson(out));
        check(played==expectedPlay && raw==expectedRaw && unexpected==0 && duplicatePlay==0 && missing==0,"Endpoint routing mismatch");
    }
}
