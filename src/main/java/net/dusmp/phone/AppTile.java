package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

final class AppTile extends AbstractButton {
    enum App {
        MESSAGES("DuSocial",0), CONTACTS("Contacts",1), CAMERA("Camera",2), GALLERY("Gallery",3),
        STORIES("Quack",4), VOICE("Settings",5), PAYBRO("Paybro",7), HATS("Hats",-1), ID("ID",6);
        final String label;
        final int atlasCell;
        App(String label,int atlasCell){this.label=label;this.atlasCell=atlasCell;}
        String title(){return PhoneI18n.tr("dusmp_phone.app."+name().toLowerCase(java.util.Locale.ROOT));}
    }
    private final App app;
    private final Runnable open;
    private final int unread;
    AppTile(int x,int y,int width,int height,App app,int unread,Runnable open) {
        super(x,y,width,height,Component.literal(app.title()));
        this.app=app;this.open=open;this.unread=unread;active=true;
    }
    float labelScale(net.minecraft.client.gui.Font font){
        return Math.min(1f,(getWidth()-3f)/Math.max(1,font.width(app.title())));
    }
    @Override public void onPress(){if(active)open.run();}
    @Override protected void updateWidgetNarration(NarrationElementOutput out){defaultButtonNarrationText(out);}
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta){
        int x=getX(),y=getY(),w=getWidth(),h=getHeight(),cx=x+w/2;
        if(active && isHoveredOrFocused()){
            DuOsTheme.cut(g,x+1,y+1,w-2,h-2,2,DuOsTheme.MINT);
            DuOsTheme.cut(g,x+2,y+2,w-4,h-4,2,DuOsTheme.mix(DuOsTheme.RAISED,DuOsTheme.accent(),18));
        }
        var font=Handset.mc.font;
        boolean caption=!active && h>=39 && font.width("Coming later")<=w-2;
        int side=Math.clamp(h-(caption?25:13),9,32);
        int iy=y+Math.max(2,(h-side-(caption?22:12))/2);
        DuOsTheme.icon(g,app,cx-side/2,iy,side);
        if(app==App.MESSAGES || app==App.STORIES)DuOsTheme.badge(g,cx+side/2+4,iy-2,unread);
        float labelScale=labelScale(font);
        g.pose().pushPose();g.pose().translate(cx,iy+side+3,0);g.pose().scale(labelScale,labelScale,1);
        g.drawString(font,app.title(),-font.width(app.title())/2,0,active?DuOsTheme.PAPER:DuOsTheme.MUTED,false);
        g.pose().popPose();
        if(caption)g.drawString(font,"Coming later",cx-font.width("Coming later")/2,iy+side+13,DuOsTheme.MUTED,false);
    }
}
