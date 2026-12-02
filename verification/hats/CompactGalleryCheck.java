package net.dusmp.probe;
import java.nio.file.*;
import java.util.List;
import net.minecraft.client.*;
import net.minecraft.client.gui.components.*;
import org.lwjgl.glfw.GLFW;

/** Exercises Gallery through real screen widgets with a private authenticated Network Service. */
public final class CompactGalleryCheck {
    private int step,waited,delay;
    private String source;
    static List<AbstractWidget> widgets(Minecraft m){return m.screen.children().stream().filter(AbstractWidget.class::isInstance).map(AbstractWidget.class::cast).toList();}
    static boolean has(Minecraft m,String s){return widgets(m).stream().anyMatch(w->w.getMessage().getString().equals(s));}
    static void click(Minecraft m,AbstractWidget w){double x=w.getX()+w.getWidth()*.5,y=w.getY()+w.getHeight()*.5;if(!w.active || !m.screen.mouseClicked(x,y,0))throw new AssertionError(w.getMessage()+" inactive");m.screen.mouseReleased(x,y,0);}
    static void click(Minecraft m,String s){click(m,widgets(m).stream().filter(w->w.getMessage().getString().equals(s)).findFirst().orElseThrow(()->new AssertionError("Missing "+s+" in "+widgets(m).stream().map(w->w.getMessage().getString()).toList())));}
    static Object state(Minecraft m,String field)throws Exception{var f=m.screen.getClass().getDeclaredField(field);f.setAccessible(true);return f.get(m.screen);}
    static EditBox input(Minecraft m){return (EditBox)widgets(m).stream().filter(EditBox.class::isInstance).findFirst().orElseThrow();}
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    static void shot(Minecraft m,String s){Screenshot.grab(m.gameDirectory,"compact-gallery-"+s+".png",m.getMainRenderTarget(),c->{});}
    boolean tick(Minecraft m)throws Exception{
        if(++waited>520)throw new AssertionError("Gallery timed out step "+step+" "+widgets(m).stream().map(w->w.getMessage().getString()).toList());if(delay-->0)return false;
        switch(step){
            case 0->{var open=Class.forName("net.dusmp.phone.Handset").getDeclaredMethod("open",String.class);open.setAccessible(true);open.invoke(null,"Home");}
            case 1->{check(!has(m,"Stickers"),"Standalone Stickers tile");click(m,"Gallery");}
            case 2->{if(!has(m,"First landscape"))return false;check(has(m,"Photos")&&has(m,"Stickers")&&has(m,"Capture"),"Photo tab");shot(m,"photos");click(m,"Stickers");}
            case 3->{var stickers=widgets(m).stream().filter(w->w.getClass().getSimpleName().equals("DuOsEntry")).toList();if(stickers.isEmpty())return false;check(has(m,"Photos")&&!has(m,"Capture"),"Sticker tab");shot(m,"stickers");click(m,stickers.getFirst());}
            case 4->{check(!has(m,"Post")&&!has(m,"Print · 1 paper"),"Sticker offered photo actions");click(m,"Back");check(!has(m,"Capture"),"Back lost Stickers tab");click(m,"Home");click(m,"Messages");}
            case 5->{var thread=widgets(m).stream().filter(w->w.getMessage().getString().startsWith("River")).findFirst();if(thread.isEmpty())return false;click(m,thread.get());}
            case 6->{var row=widgets(m).stream().filter(w->w.getMessage().getString().contains("For your gallery")).findFirst();if(row.isEmpty())return false;click(m,row.get());click(m,"Open attachment");}
            case 7->{if(!state(m,"credit").equals("River")||(int)state(m,"pictureWidth")<=0)return false;source=(String)state(m,"asset");click(m,"Crop sticker");int x=(int)state(m,"pictureX"),y=(int)state(m,"pictureY"),w=(int)state(m,"pictureWidth"),h=(int)state(m,"pictureHeight");double a=x+w*.15,b=y+h*.15,c=x+w*.75,d=y+h*.8;m.screen.mouseClicked(a,b,0);m.screen.mouseDragged(c,d,0,c-a,d-b);m.screen.mouseReleased(c,d,0);input(m).setValue("River stamp");click(m,"Confirm");}
            case 8->{if(!has(m,"River stamp"))return false;check(!has(m,"Capture"),"Crop did not land under Stickers");click(m,"River stamp");}
            case 9->{click(m,"Back");click(m,"Back");check(has(m,"Open attachment")&&state(m,"asset").equals(source),"Crop return lost received message or original attachment");click(m,"Back");input(m).setValue("Saving the view");click(m,"Photo");check(has(m,"Capture"),"Photo composer opened Stickers");click(m,"Stickers");}
            case 10->{if(!has(m,"River stamp"))return false;click(m,"River stamp");check(input(m).getValue().equals("Saving the view"),"Draft text lost in tab navigation");click(m,"Send attachment");}
            case 11->{if(widgets(m).stream().noneMatch(w->w.getMessage().getString().contains("Saving the view")))return false;click(m,"Home");click(m,"Quack");click(m,"New post");}
            case 12->{if(!has(m,"First landscape"))return false;check(!has(m,"Stickers"),"Quack offered stickers");click(m,"Back");check(has(m,"New post"),"Wrong story picker return");return true;}
        }
        System.out.println("COMPACT GALLERY step "+step);step++;waited=0;delay=11;return false;
    }
}
