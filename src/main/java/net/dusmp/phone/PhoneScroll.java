package net.dusmp.phone;

/** GUI-pixel scroll position. Fractional trackpad impulses accumulate between frames. */
final class PhoneScroll {
    private double position,target;
    private int limit;
    private long lastFrame;
    void reset(){position=target=0;limit=0;lastFrame=0;}
    void range(int content,int height){
        limit=Math.max(0,content-height);
        position=Math.clamp(position,0,limit);target=Math.clamp(target,0,limit);
    }
    boolean move(double distance){
        if(!Double.isFinite(distance))return false;
        double next=Math.clamp(target+distance,0,limit);
        if(next==target)return false;
        target=next;return true;
    }
    void snap(int pixels){position=target=Math.clamp(pixels,0,limit);}
    void snapEnd(){snap(limit);}
    void stop(){target=position;}
    boolean atStart(){return target==0 && position<.5;}
    boolean atEnd(){return target==limit && limit-position<.5;}
    int step(long now){
        double seconds=lastFrame==0?1.0/60:Math.clamp((now-lastFrame)*1e-9,0,.2);
        lastFrame=now;position+=(target-position)*-Math.expm1(-20*seconds);
        if(Math.abs(target-position)<.2)position=target;
        return (int)Math.round(position);
    }
    void reveal(int start,int end,int viewport){
        if(start<target)target=Math.max(0,start);
        else if(end>target+viewport)target=Math.min(limit,end-viewport);
    }
}
