package net.dusmp.phone;

/** Java 21 check for frame timing, duplicate input, cancellation and a slow first render. */
public final class CameraShutterChecks {
    public static void main(String[] args){
        var shutter=new CameraShutter();
        require(shutter.press() && !shutter.press(),"duplicate input");
        long firstFrame=9_000_000_000L;
        require(!shutter.frame(firstFrame) && shutter.alpha(firstFrame)>0,"flash before exposure");
        long exposure=firstFrame+CameraShutter.EXPOSURE_DELAY;
        require(!shutter.frame(exposure-1) && shutter.frame(exposure),"one delayed exposure");
        require(shutter.alpha(exposure)>0 && !shutter.frame(exposure+1),"flash during exposure");
        require(!shutter.press(),"overlapping flashes");
        require(!shutter.frame(exposure+CameraShutter.FADE) && shutter.alpha(exposure+CameraShutter.FADE)==0,"flash fades");
        require(shutter.press() && shutter.cancel(),"cancel before exposure");
        require(!shutter.frame(exposure+CameraShutter.FADE+1),"no exposure after cancel");
    }

    private static void require(boolean passed,String scenario){
        if(!passed)throw new AssertionError(scenario);
    }
}
