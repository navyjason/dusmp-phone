package net.dusmp.phone;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import static net.dusmp.phone.CameraChrome.Box;
import static org.lwjgl.opengl.GL30.*;

/** The phone's optical center stays at the center of the player's perspective. */
final class LandscapeFinder implements AutoCloseable {
    private TextureTarget preview;

    static Box glass(int width,int height){
        int w=Math.max(32,Math.min(450,Math.min(width-55,(height-36)*26/16)));
        int h=Math.max(20,(w*16+13)/26);
        int cap=Math.clamp((h+10)/15,8,15)*2;
        // The rotated bezel has a 17 px home end, a wider earpiece end, and equal top/bottom rails.
        return new Box((width-w-cap-17)/2+17,(height-h)/2,w,h);
    }

    static Box fourByThree(Box room){
        int units=Math.min(room.w()/4,room.h()/3);
        if(units==0)return room;
        int w=units*4,h=units*3;
        return new Box(room.x()+(room.w()-w)/2,room.y()+(room.h()-h)/2,w,h);
    }

    static Box pixels(Box area,int guiWidth,int guiHeight,RenderTarget world){
        int left=Math.round(area.x()*world.width/(float)guiWidth),right=Math.round(area.right()*world.width/(float)guiWidth);
        int top=Math.round(area.y()*world.height/(float)guiHeight),bottom=Math.round(area.bottom()*world.height/(float)guiHeight);
        return new Box(left,top,Math.max(1,right-left),Math.max(1,bottom-top));
    }

    void draw(RenderTarget world,Box source,Box target){
        int w=target.w(),h=target.h();
        try{
            if(preview==null)preview=new TextureTarget(w,h,false,Minecraft.ON_OSX);
            else if(preview.width!=w || preview.height!=h)preview.resize(w,h,Minecraft.ON_OSX);
            GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER,world.frameBufferId);
            GlStateManager._glBindFramebuffer(GL_DRAW_FRAMEBUFFER,preview.frameBufferId);
            GlStateManager._glBlitFrameBuffer(source.x(),world.height-source.bottom(),source.right(),world.height-source.y(),
                    0,0,w,h,GL_COLOR_BUFFER_BIT,GL_LINEAR);
            GlStateManager._glBindFramebuffer(GL_READ_FRAMEBUFFER,preview.frameBufferId);
            GlStateManager._glBindFramebuffer(GL_DRAW_FRAMEBUFFER,world.frameBufferId);
            GlStateManager._glBlitFrameBuffer(0,0,w,h,target.x(),world.height-target.bottom(),
                    target.right(),world.height-target.y(),GL_COLOR_BUFFER_BIT,GL_NEAREST);
        }finally{world.bindWrite(true);}
    }
    @Override public void close(){
        if(preview!=null){
            preview.destroyBuffers();preview=null;
            Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
        }
    }
}
