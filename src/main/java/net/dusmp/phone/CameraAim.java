package net.dusmp.phone;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.world.entity.ai.attributes.Attributes;
import org.lwjgl.glfw.GLFW;

/** Free-look inside a viewfinder. Minecraft keeps ownership of the current screen. */
final class CameraAim {
    private final Set<KeyMapping> held=new HashSet<>();
    private final double[] originalX={0},originalY={0};
    private boolean captured;
    private int originalMode;
    private double lastX,lastY;
    private KeyMapping[] movement={};
    boolean active(){return captured;}

    void start(Minecraft mc,double x,double y){
        if(captured)return;
        long window=mc.getWindow().getWindow();
        originalMode=GLFW.glfwGetInputMode(window,GLFW.GLFW_CURSOR);
        GLFW.glfwGetCursorPos(window,originalX,originalY);
        // MouseHandler.grabMouse() would close the active screen.
        GLFW.glfwSetInputMode(window,GLFW.GLFW_CURSOR,GLFW.GLFW_CURSOR_DISABLED);
        captured=GLFW.glfwGetInputMode(window,GLFW.GLFW_CURSOR)==GLFW.GLFW_CURSOR_DISABLED;
        if(!captured)return;
        lastX=x;lastY=y;
        var o=mc.options;
        movement=new KeyMapping[]{o.keyUp,o.keyDown,o.keyLeft,o.keyRight,o.keyJump,o.keyShift};
        for(var mapping:movement){
            var key=mapping.getKey();
            if(key.getType()==InputConstants.Type.KEYSYM && key.getValue()>=GLFW.GLFW_KEY_SPACE &&
                    key.getValue()<=GLFW.GLFW_KEY_LAST && InputConstants.isKeyDown(window,key.getValue()))held.add(mapping);
        }
    }

    void turn(Minecraft mc,double x,double y,double zoom){
        if(!captured || mc.player==null)return;
        var window=mc.getWindow();
        double sensitivity=Math.pow(mc.options.sensitivity().get()*.6+.2,3)*8/zoom;
        double dx=(x-lastX)*window.getScreenWidth()/HandsetScale.mouseWidth(window.getGuiScaledWidth());
        double dy=(y-lastY)*window.getScreenHeight()/HandsetScale.mouseHeight(window.getGuiScaledHeight());
        mc.player.turn(dx*sensitivity,dy*sensitivity*(mc.options.invertYMouse().get()?-1:1));
        lastX=x;lastY=y;
    }

    boolean key(int key,int scan,boolean down){
        boolean handled=false;
        for(var mapping:movement)if(mapping.matches(key,scan)){
            if(down)held.add(mapping);else held.remove(mapping);
            handled=true;
        }
        return handled;
    }

    void move(Minecraft mc,Input input){
        if(!captured || mc.player==null)return;
        var o=mc.options;
        input.up=held.contains(o.keyUp);input.down=held.contains(o.keyDown);
        input.left=held.contains(o.keyLeft);input.right=held.contains(o.keyRight);
        input.jumping=held.contains(o.keyJump);input.shiftKeyDown=held.contains(o.keyShift);
        float speed=input.shiftKeyDown || mc.player.isMovingSlowly()?(float)mc.player.getAttributeValue(Attributes.SNEAKING_SPEED):1f;
        input.forwardImpulse=((input.up?1:0)-(input.down?1:0))*speed;
        input.leftImpulse=((input.left?1:0)-(input.right?1:0))*speed;
    }

    void stop(Minecraft mc){
        if(!captured)return;
        captured=false;held.clear();
        long window=mc.getWindow().getWindow();
        GLFW.glfwSetInputMode(window,GLFW.GLFW_CURSOR,originalMode);
        GLFW.glfwSetCursorPos(window,originalX[0],originalY[0]);
        mc.mouseHandler.setIgnoreFirstMove();
    }
}
