package net.dusmp.phone;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import su.plo.voice.proto.data.audio.line.VoiceSourceLine;
import su.plo.voice.proto.data.audio.source.DirectSourceInfo;
import su.plo.voice.proto.data.audio.source.SourceInfo;

/** Audio threads mark the approved group sender. The UI reads these clocks independently of world ticks. */
final class CallActivity {
    private static final UUID GROUP_LINE=VoiceSourceLine.generateId("groups");
    private static final long HOLD=350_000_000L;
    private static class Signal { volatile long until; }
    private static volatile Map<UUID,Signal> peers=Map.of();
    private static volatile long localUntil;

    static void roster(List<Calls.Person> people,boolean newCall){
        if(newCall)localUntil=0;
        var known=new HashMap<UUID,Signal>();
        for(var p:people)if(p.state().equals("joined")){
            Signal previous=newCall?null:peers.get(p.uuid());
            known.put(p.uuid(),previous!=null?previous:new Signal());
        }
        peers=Map.copyOf(known);
    }
    static void reset(){peers=Map.of();localUntil=0;}
    static void sent(){localUntil=System.nanoTime()+HOLD;}
    static void output(SourceInfo source){
        if(!(source instanceof DirectSourceInfo group) || !GROUP_LINE.equals(group.getLineId()) || group.getSender()==null)return;
        Signal signal=peers.get(group.getSender().getId());
        if(signal!=null)signal.until=System.nanoTime()+HOLD;
    }
    static boolean speaking(UUID person,boolean local){
        if(local)return System.nanoTime()<localUntil;
        Signal signal=peers.get(person);
        return signal!=null && System.nanoTime()<signal.until;
    }
}
