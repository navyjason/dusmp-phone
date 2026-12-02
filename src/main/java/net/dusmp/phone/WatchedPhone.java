package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.net.URI;
import java.util.UUID;
import java.util.function.Consumer;

/** One checked play connection. The sink is captured with the player and never looked up by UUID. */
final class WatchedPhone {
    static final long INTEREST_NANOS=2_000_000_000L;
    final URI address;
    final String token,name;
    final UUID actor;
    final PhoneReadBatch polls;
    private final Consumer<Wire.Frame> send;
    private String team;
    private boolean open=true;
    private volatile long activeUntil;
    private UUID pending;
    private String pendingTeam;

    WatchedPhone(URI address,String token,UUID actor,String name,String team,PhoneReadBatch polls,Consumer<Wire.Frame> send){
        this.address=address;this.token=token;this.actor=actor;this.name=name;this.team=team;this.polls=polls;this.send=send;
    }
    synchronized void warm(String current,long now){team=current;activeUntil=now+INTEREST_NANOS;}
    boolean active(long now){return activeUntil!=0 && now-activeUntil<0;}
    synchronized void membership(String value){team=value;}
    synchronized boolean begin(UUID id,long now){
        if(!open || pending!=null || !active(now))return false;
        pending=id;pendingTeam=team;activeUntil=now+INTEREST_NANOS;return true;
    }
    synchronized String assertion(){return pendingTeam;}
    synchronized boolean release(UUID id){
        if(!open || !id.equals(pending))return false;
        pending=null;pendingTeam=null;return true;
    }
    synchronized void finish(UUID id,JsonObject result,Runnable unlock){
        if(!open || !id.equals(pending))return;
        if(!team.equals(pendingTeam))result=Backend.failure("Team changed; refresh the phone");
        pending=null;pendingTeam=null;
        // Clear ownership before the other end can respond to the acknowledgement.
        unlock.run();
        try{Wire.send(id,result.toString(),send);}
        catch(IllegalArgumentException tooLarge){Wire.send(id,Backend.failure("Response exceeds phone transfer limit").toString(),send);}
    }
    synchronized void reject(UUID id,JsonObject error){if(open)Wire.send(id,error.toString(),send);}
    synchronized void close(boolean respawn){
        open=false;activeUntil=0;
        if(respawn && pending!=null)Wire.send(pending,Backend.failure("Player respawned. Try the phone action again.").toString(),send);
        pending=null;pendingTeam=null;
    }
}
