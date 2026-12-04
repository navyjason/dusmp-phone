package net.dusmp.phone;

import java.nio.file.Files;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import org.lwjgl.glfw.GLFW;

/** Exercises the retail mouse coordinate conversion as well as the handset layout at three GUI scales. */
final class HandsetScaleSmoke {
    static void run(Minecraft mc,int step) throws Exception {
        var win=mc.getWindow();
        if(step==0) {
            GLFW.glfwHideWindow(win.getWindow());
            GLFW.glfwSetWindowSize(win.getWindow(),1200,900);
            mc.options.guiScale().set(3);
            mc.resizeDisplay();
            mc.setScreen(new PhoneColors(null));
            return;
        }
        int expected=4-step;
        if(expected<1)return;
        if(win.getGuiScale()!=expected || mc.screen.width!=400 || mc.screen.height!=300)
            throw new AssertionError("Viewport mismatch at "+expected+": "+mc.screen.width+"x"+mc.screen.height+" base="+win.getGuiScale());
        String label = step==2 ? "Light colors" : "Dark colors";
        var button=mc.screen.children().stream().filter(AbstractWidget.class::isInstance)
            .map(AbstractWidget.class::cast).filter(w->w.getMessage().getString().equals(label)).findFirst().orElseThrow();
        var move=MouseHandler.class.getDeclaredMethod("onMove",long.class,double.class,double.class);
        var press=MouseHandler.class.getDeclaredMethod("onPress",long.class,int.class,int.class,int.class);
        move.setAccessible(true);press.setAccessible(true);
        move.invoke(mc.mouseHandler,win.getWindow(),(button.getX()+button.getWidth()/2.0)*3,(button.getY()+button.getHeight()/2.0)*3);
        press.invoke(mc.mouseHandler,win.getWindow(),0,GLFW.GLFW_PRESS,0);
        press.invoke(mc.mouseHandler,win.getWindow(),0,GLFW.GLFW_RELEASE,0);
        String expectedSwatch = step==2 ? "Primary · Banana" : "Primary · Graphite";
        if(mc.screen.children().stream().noneMatch(w->w instanceof AbstractWidget a && a.getMessage().getString().equals(expectedSwatch)))
            throw new AssertionError("Physical mouse missed "+label+" at "+expected+"x");
        Screenshot.grab(mc.gameDirectory,"handset-scale-"+expected+".png",mc.getMainRenderTarget(),ignored->{});
        if(expected==1) {
            Files.writeString(mc.gameDirectory.toPath().resolve("scale-check.txt"),"PASS: 3x, 2x and 1x share the 400 x 300 handset viewport at 1200 x 900 and physical clicks activate the same palette controls.");
            mc.stop();
        } else {
            mc.options.guiScale().set(expected-1);
            mc.resizeDisplay();
        }
    }
}
