package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/** An unsent attachment in either composer. The original is fetched only when explicitly opened. */
final class AttachmentPreview extends AbstractButton {
    private final String id,kind,name;
    private final PhoneThumbs thumbs;
    private final Runnable open;
    AttachmentPreview(int x,int y,int width,String id,String kind,String name,PhoneThumbs thumbs,Runnable open){
        super(x,y,width,34,Component.literal("Preview attachment"));
        this.id=id;this.kind=kind;this.name=name;this.thumbs=thumbs;this.open=open;
        setTooltip(Tooltip.create(Component.literal(name.isEmpty()?"Open attachment preview":name)));
    }
    @Override public void onPress(){open.run();}
    @Override protected void updateWidgetNarration(NarrationElementOutput out){defaultButtonNarrationText(out);}
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
        int x=getX(),y=getY(),w=getWidth();var font=Handset.mc.font;
        ChatHudStyle.panel(g,x,y,w,getHeight());
        var image=thumbs.get(id);
        g.fill(x+3,y+3,x+37,y+31,0xff121512);
        if(image==null){
            thumbs.loadVisible(id);
            ChatHudStyle.Icon.PHOTO.draw(g,x+14,y+11,ChatHudStyle.MUTED);
        }else image.draw(g,x+3,y+3,34,28);
        String type=image==null?kind:image.kind();
        String label=type.equals("sticker")?"Sticker":type.equals("photo")?"Photo":"Attachment";
        g.drawString(font,font.plainSubstrByWidth(name.isEmpty()?label:name,w-44),x+41,y+7,ChatHudStyle.TEXT,false);
        String detail=image==null?(thumbs.unavailable(id)?"Preview unavailable":"Loading preview…"):label+" preview";
        g.drawString(font,font.plainSubstrByWidth(detail,w-44),x+41,y+19,ChatHudStyle.MUTED,false);
        if(isHoveredOrFocused())g.renderOutline(x+1,y+1,w-2,getHeight()-2,ChatHudStyle.MUTED);
    }
}
