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
    static void click(Minecraft m,AbstractWidget w){double x=w.getX()+w.getWidth()*.5,y=w.getY()+w.getHeight()*.5;if(!w.active || !m.screen.mouseClicked(x,y,0))throw new AssertionError(w.getMessage()+" inactive");if(m.screen!=null)m.screen.mouseReleased(x,y,0);}
    static void click(Minecraft m,String s){click(m,widgets(m).stream().filter(w->w.getMessage().getString().equals(s)).findFirst().orElseThrow(()->new AssertionError("Missing "+s+" in "+widgets(m).stream().map(w->w.getMessage().getString()).toList())));}
    static Object state(Minecraft m,String field)throws Exception{var f=m.screen.getClass().getDeclaredField(field);f.setAccessible(true);return f.get(m.screen);}
    static EditBox input(Minecraft m){return (EditBox)widgets(m).stream().filter(EditBox.class::isInstance).findFirst().orElseThrow();}
    static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    static void shot(Minecraft m,String s){Screenshot.grab(m.gameDirectory,"compact-gallery-"+s+".png",m.getMainRenderTarget(),c->{});}
    static boolean thumbnail(Minecraft m)throws Exception{
        return has(m,"Preview attachment") && texture(m,(String)state(m,"attached"))!=null;
    }
    static Object texture(Minecraft m,String id)throws Exception{
        Object thumbs=state(m,"thumbs");var get=thumbs.getClass().getDeclaredMethod("get",String.class);get.setAccessible(true);
        return get.invoke(thumbs,id);
    }
    static String asset(Minecraft m,String title)throws Exception{
        for(Object value:(List<?>)state(m,"entries")){
            var row=(com.google.gson.JsonObject)value;if(title.equals(row.get("title").getAsString()))return row.get("id").getAsString();
        }
        throw new AssertionError(title);
    }
    static void clearPicker(Minecraft m)throws Exception{
        Object thumbs=state(m,"thumbs");var clear=thumbs.getClass().getDeclaredMethod("clear");clear.setAccessible(true);clear.invoke(thumbs);
    }
    boolean tick(Minecraft m)throws Exception{
        if(++waited>520)throw new AssertionError("Gallery timed out step "+step+" "+(m.screen==null?"world":widgets(m).stream().map(w->w.getMessage().getString()).toList()));if(delay-->0)return false;
        switch(step){
            case 0->{var open=Class.forName("net.dusmp.phone.Handset").getDeclaredMethod("open",String.class);open.setAccessible(true);open.invoke(null,"Home");}
            case 1->{check(!has(m,"Stickers"),"Standalone Stickers tile");click(m,"Gallery");}
            case 2->{if(!has(m,"First landscape"))return false;check(has(m,"Photos")&&has(m,"Stickers")&&has(m,"Capture"),"Photo tab");shot(m,"photos");click(m,"Stickers");}
            case 3->{var stickers=widgets(m).stream().filter(w->w.getClass().getSimpleName().equals("DuOsEntry")).toList();if(stickers.isEmpty())return false;check(has(m,"Photos")&&!has(m,"Capture"),"Sticker tab");shot(m,"stickers");click(m,stickers.getFirst());}
            case 4->{check(!has(m,"Post")&&!has(m,"Print · 1 paper"),"Sticker offered photo actions");click(m,"Back");check(!has(m,"Capture"),"Back lost Stickers tab");click(m,"Home");click(m,"DuSocial");}
            case 5->{var thread=widgets(m).stream().filter(w->w.getMessage().getString().startsWith("River")).findFirst();if(thread.isEmpty())return false;click(m,thread.get());}
            case 6->{var row=widgets(m).stream().filter(w->w.getMessage().getString().contains("For your gallery")).findFirst();if(row.isEmpty())return false;click(m,row.get());click(m,"Open attachment");}
            case 7->{if(!state(m,"credit").equals("River")||(int)state(m,"pictureWidth")<=0)return false;source=(String)state(m,"asset");click(m,"Crop sticker");int x=(int)state(m,"pictureX"),y=(int)state(m,"pictureY"),w=(int)state(m,"pictureWidth"),h=(int)state(m,"pictureHeight");double a=x+w*.15,b=y+h*.15,c=x+w*.75,d=y+h*.8;m.screen.mouseClicked(a,b,0);m.screen.mouseDragged(c,d,0,c-a,d-b);m.screen.mouseReleased(c,d,0);input(m).setValue("River stamp");click(m,"Confirm");}
            case 8->{if(!has(m,"River stamp"))return false;check(!has(m,"Capture"),"Crop did not land under Stickers");click(m,"River stamp");}
            case 9->{click(m,"Back");click(m,"Back");check(has(m,"Open attachment")&&state(m,"asset").equals(source),"Crop return lost received message or original attachment");click(m,"Back");input(m).setValue("Saving the view");click(m,"Photo");check(has(m,"Capture"),"Photo composer opened Stickers");click(m,"Stickers");}
            case 10->{if(!has(m,"River stamp"))return false;String id=asset(m,"River stamp");Object warm=texture(m,id);if(warm==null)return false;click(m,"River stamp");check(texture(m,id)==warm,"Decoded sticker thumbnail was discarded");check(input(m).getValue().equals("Saving the view"),"Draft text lost in tab navigation");check(has(m,"Preview attachment"),"Missing unsent stamp preview");step=20;waited=0;delay=6;return false;}
            case 11->{if(widgets(m).stream().noneMatch(w->w.getMessage().getString().contains("Saving the view")))return false;click(m,"Home");click(m,"Quack");click(m,"New post");}
            case 12->{if(!has(m,"First landscape"))return false;check(!has(m,"Stickers"),"Quack offered stickers");click(m,"Back");check(has(m,"New post"),"Wrong story picker return");step=30;waited=0;delay=6;return false;}
            case 20->{if(!thumbnail(m))return false;shot(m,"private-draft");click(m,"Preview attachment");}
            case 21->{if(state(m,"picture")==null)return false;check(!has(m,"Crop sticker")&&!has(m,"Post"),"Draft full preview should only offer return");click(m,"Back");check(input(m).getValue().equals("Saving the view"),"Opening a sticker erased draft");click(m,"Send attachment");step=11;waited=0;delay=8;return false;}
            case 30->{m.setScreen(null);var chat=Class.forName("net.dusmp.phone.PhoneScreen").getDeclaredMethod("chat",String.class);chat.setAccessible(true);chat.invoke(null,"global");input(m).setValue("Local unsent draft");click(m,"Photo");}
            case 31->{if(!has(m,"First landscape"))return false;clearPicker(m);check(texture(m,asset(m,"First landscape"))==null,"Cold-picker setup");click(m,"First landscape");}
            case 32->{if(!thumbnail(m))return false;check(input(m).getValue().equals("Local unsent draft"),"Lost Global draft");shot(m,"global-draft");click(m,"Preview attachment");}
            case 33->{if(state(m,"picture")==null)return false;click(m,"<");click(m,"Remove");check(input(m).getValue().equals("Local unsent draft")&&!has(m,"Preview attachment"),"Could not remove without losing text");m.setScreen(null);var open=Class.forName("net.dusmp.phone.Handset").getDeclaredMethod("open",String.class);open.setAccessible(true);open.invoke(null,"Home");click(m,"Camera");}
            case 34->{check(m.screen.getTitle().getString().equals("Camera"),"Phone camera entry");check(m.options.hideGui && !has(m,"Print"),"Phone viewfinder HUD/print controls");shot(m,"phone-viewfinder");int initialZoom=(int)state(m,"zoomStep");m.screen.keyPressed(GLFW.GLFW_KEY_EQUAL,0,0);check((int)state(m,"zoomStep")==initialZoom+1,"No optical zoom");m.screen.keyPressed(GLFW.GLFW_KEY_DOWN,0,0);click(m,"Shutter");}
            case 35->{if(!state(m,"status").equals("Photo saved"))return false;click(m,"Gallery");}
            case 36->{if(!has(m,"Camera photo"))return false;check(!m.options.hideGui,"Camera leaked F1 after returning");click(m,"Camera photo");}
            case 37->{if(state(m,"picture")==null)return false;check(!has(m,"Print"),"Phone printing");shot(m,"shutter-result");m.setScreen(null);m.getConnection().sendCommand("item replace entity @s weapon.mainhand with camerapture:camera");m.getConnection().sendCommand("give @s minecraft:paper 3");}
            case 38->{if(m.player.getInventory().countItem(net.minecraft.world.item.Items.PAPER)!=3)return false;KeyMapping.click(m.options.keyUse.getKey());}
            case 39->{if(m.screen==null)return false;check(m.screen.getClass().getSimpleName().equals("CameraScreen") && m.screen.getTitle().getString().equals("Digital camera"),"Physical item opened wrong screen "+m.screen);shot(m,"physical-viewfinder");click(m,"Gallery");}
            case 40->{if(!has(m,"Camera photo"))return false;check(m.screen.getClass().getSimpleName().equals("CameraScreen"),"Album entered phone");shot(m,"physical-gallery");click(m,"Camera photo");}
            case 41->{if(state(m,"picture")==null)return false;check(state(m,"credit").equals(m.player.getGameProfile().getName()),"Missing original photographer");shot(m,"physical-review");click(m,"Print");}
            case 42->{if(m.player.getInventory().countItem(net.minecraft.world.item.Items.PAPER)!=2)return false;var item=m.player.getInventory().items.stream().filter(s->s.getItem() instanceof me.chrr.camerapture.item.PictureItem).findFirst().orElseThrow();check(me.chrr.camerapture.item.PictureItem.getPictureData(item).creator().equals(m.player.getGameProfile().getName()),"Printed item credit");click(m,"Back");click(m,"Stickers");}
            case 43->{if(!has(m,"River stamp"))return false;click(m,"River stamp");check(!has(m,"Print")&&!has(m,"Post"),"Physical stickers offered print/post");click(m,"Back");click(m,"Back");m.screen.keyPressed(GLFW.GLFW_KEY_UP,0,0);m.screen.keyPressed(GLFW.GLFW_KEY_SPACE,0,0);}
            case 44->{if(!state(m,"status").equals("Photo saved"))return false;check(m.player.getInventory().countItem(net.minecraft.world.item.Items.PAPER)==2,"Digital shutter used paper");m.screen.onFilesDrop(List.of(m.gameDirectory.toPath().resolve("camera-import.png")));}
            case 45->{if(!state(m,"status").equals("Photo saved"))return false;click(m,"Gallery");}
            case 46->{if(!has(m,"camera-import.png"))return false;check(widgets(m).stream().filter(w->w.getMessage().getString().equals("Camera photo")).count()==2,"Camera shutters did not both save");click(m,"Back");click(m,"Close");check(m.screen==null&&!m.options.hideGui,"Physical Close entered another menu or lost HUD");return true;}
        }
        System.out.println("COMPACT GALLERY step "+step);step++;waited=0;delay=11;return false;
    }
}
