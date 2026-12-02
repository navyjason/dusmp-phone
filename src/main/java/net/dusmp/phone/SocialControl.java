package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

final class SocialControl extends Button implements PhoneViewport.Clipped {
    private int clipTop=Integer.MIN_VALUE,clipBottom=Integer.MAX_VALUE;
    public void clipRows(int top,int bottom){clipTop=top;clipBottom=bottom;}
    @Override public boolean isMouseOver(double x,double y){return y>=clipTop && y<clipBottom && super.isMouseOver(x,y);}
    @Override protected boolean clicked(double x,double y){return y>=clipTop && y<clipBottom && super.clicked(x,y);}
    enum Icon {GROUP,EMOJI,PHOTO,STICKER,MIC,SEND,CALL,BELL,MUTED,CHATS,NEW_CHAT,NEW_GROUP,INVITE,CONTACTS,END,PRIVATE_MIC,OPEN_MIC}
    private String caption="";
    private int captionWidth;
    void setCaption(String text,int width){caption=text;captionWidth=width;}
    private final Icon icon;
    private final ItemStack block;
    private final boolean selected;
    SocialControl(int x,int y,int w,int h,String label,Icon icon,String block,boolean selected,Runnable action){
        super(x,y,w,h,Component.literal(label),button->action.run(),DEFAULT_NARRATION);
        this.icon=icon;this.block=stack(block);this.selected=selected;
        setTooltip(Tooltip.create(getMessage()));
    }
    static ItemStack stack(String id){
        if(id==null || id.isBlank())return ItemStack.EMPTY;
        var key=ResourceLocation.tryParse(id);if(key==null)return ItemStack.EMPTY;
        var item=BuiltInRegistries.ITEM.get(key);return item instanceof BlockItem?item.getDefaultInstance():ItemStack.EMPTY;
    }
    static void group(GuiGraphics g,String id,int x,int y,int size){
        var stack=stack(id);
        if(stack.isEmpty()){
            DuOsTheme.cut(g,x,y,size,size,3,DuOsTheme.RAISED);
            drawIcon(g,Icon.GROUP.ordinal(),x,y,size);
        }else g.renderItem(stack,x+(size-16)/2,y+(size-16)/2);
    }
    private static final ResourceLocation ART=ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"textures/gui/social_actions.png");
    static void drawIcon(GuiGraphics g,int cell,int x,int y,int size){
        g.blit(ART,x,y,size,size,cell*16f,0f,16,16,272,16);
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
        int x=getX(),y=getY(),w=getWidth(),h=getHeight(),cx=x+w/2,cy=y+h/2;
        boolean focus=isHoveredOrFocused();
        int bg=icon==Icon.SEND?DuOsTheme.mix(DuOsTheme.SURFACE,DuOsTheme.accent(),50):focus || selected?DuOsTheme.RAISED:DuOsTheme.SURFACE;
        DuOsTheme.cut(g,x,y,w,h,Math.min(5,h/3),focus?DuOsTheme.PAPER:DuOsTheme.LINE);
        DuOsTheme.cut(g,x+1,y+1,w-2,h-2,Math.min(4,h/3),bg);
        if(!caption.isEmpty()){
            var font=Handset.mc.font;
            float scale=Math.min(1f,(float)captionWidth/font.width(caption));
            g.pose().pushPose();g.pose().translate(cx,y+h+2,0);g.pose().scale(scale,scale,1);
            g.drawString(font,caption,-font.width(caption)/2,0,DuOsTheme.PAPER,false);g.pose().popPose();
        }
        if(selected)g.fill(x+3,y+h-3,x+w-3,y+h-1,DuOsTheme.MINT);
        if(!block.isEmpty()){g.renderItem(block,cx-8,cy-8);return;}
        int size=Math.min(16,h-3);
        drawIcon(g,icon.ordinal(),cx-size/2,cy-size/2,size);
    }
}
