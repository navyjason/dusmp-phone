package net.dusmp.phone;

/** Timed from the first rendered flash frame so even a slow client shows feedback before exposure. */
final class CameraShutter {
    private enum Phase { READY, ARMED, FLASHING, FADING }
    static final long EXPOSURE_DELAY=120_000_000L,FADE=145_000_000L;
    private Phase phase=Phase.READY;
    private long since;

    boolean press(){
        if(phase!=Phase.READY)return false;
        phase=Phase.ARMED;return true;
    }

    /** Returns true exactly once, before the screen paints anything on that world frame. */
    boolean frame(long now){
        if(phase==Phase.ARMED){phase=Phase.FLASHING;since=now;}
        else if(phase==Phase.FLASHING && now-since>=EXPOSURE_DELAY){
            phase=Phase.FADING;since=now;return true;
        }else if(phase==Phase.FADING && now-since>=FADE)phase=Phase.READY;
        return false;
    }

    int alpha(long now){
        return switch(phase){
            case FLASHING -> 150+(int)(70*Math.clamp(now-since,0L,EXPOSURE_DELAY)/EXPOSURE_DELAY);
            case FADING -> (int)(220*(FADE-Math.clamp(now-since,0L,FADE))/FADE);
            default -> 0;
        };
    }

    boolean cancel(){
        boolean pending=phase==Phase.ARMED || phase==Phase.FLASHING;
        phase=Phase.READY;return pending;
    }
}
