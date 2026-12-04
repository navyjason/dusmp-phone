package net.dusmp.phone;

import com.google.gson.JsonObject;
import net.minecraft.client.gui.GuiGraphics;

final class DuOsEntry extends PhoneRow {
    private final String page,asset,title,detail;
    private final int unread;
    private final String person,name,groupIcon;
    private final Calls.Person caller;
    private final PhoneThumbs thumbnails;
    private final GalleryTool.Surface surface;
    static String recipientStatus(JsonObject row){
        boolean online=row.get("online").getAsInt()!=0;
        String number=PhoneScreen.str(row,"number");
        return number.isEmpty()?"Online":(online?"Online":"Saved")+" · #"+number;
    }
    DuOsEntry(int x,int y,int w,int h,String page,String label,JsonObject row,PhoneThumbs thumbs,Runnable click,GalleryTool.Surface surface){
        super(x,y,w,h,page,label,row,false,thumbs,click,null);
        this.page=page;thumbnails=thumbs;this.surface=surface;
        if(page.equals("Gallery"))setTooltip(null);
        name=PhoneScreen.str(row,"name");groupIcon=PhoneScreen.str(row,"groupIcon");
        String id=PhoneScreen.str(row,"id");
        if(page.equals("Messages") && id.startsWith("dm:") && Handset.mc.player!=null){
            var pair=id.split(":");
            person=pair.length==3?(pair[1].equals(Handset.mc.player.getStringUUID())?pair[2]:pair[1]):"";
        }else person=page.equals("Quack")?PhoneScreen.str(row,"person"):id;
        caller=page.equals("Participants")?Calls.members().stream().filter(p->p.uuid().toString().equals(person)).findFirst().orElse(null):null;
        asset=PhoneScreen.str(row,page.equals("Quack")?"asset":"id");
        title=switch(page){
            case "Contacts"->PhoneScreen.str(row,"nickname");
            case "Members","Quack","Mentions"->PhoneScreen.str(row,"name");
            default->PhoneScreen.str(row,"title");
        };
        unread=row.has("unread")?row.get("unread").getAsInt():row.has("likes")?row.get("likes").getAsInt():0;
        detail=switch(page){
            case "Participants"->PhoneScreen.str(row,"state");
            case "New chat"->recipientStatus(row);
            case "Contacts","Members"->"# "+PhoneScreen.str(row,"number");
            case "Messages"->(asset.startsWith("group:")?"Group chat":"Direct message")+
                    (row.has("muted") && row.get("muted").getAsInt()!=0?" · Muted":"");
            case "Quack"->PhoneScreen.str(row,"caption");
            case "Mentions"->PhoneScreen.str(row,"text");
            default->"";
        };
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
        int x=getX(),y=getY(),w=getWidth(),h=getHeight();
        var font=Handset.mc.font;
        int edge=switch(surface){case CAMERA->CameraChrome.EDGE;case CHAT->0xff4a4541;case PHONE->DuOsTheme.LINE;};
        int face=switch(surface){case CAMERA->CameraChrome.GRIP;case CHAT->0xff262422;case PHONE->DuOsTheme.SURFACE;};
        DuOsTheme.cut(g,x,y,w,h,2,isHoveredOrFocused()?DuOsTheme.MINT:edge);
        DuOsTheme.cut(g,x+1,y+1,w-2,h-2,1,isHoveredOrFocused() && surface==GalleryTool.Surface.PHONE?DuOsTheme.RAISED:face);
        if(page.equals("Gallery") || page.equals("Stickers")){
            boolean sticker=page.equals("Stickers");
            preview(g,x+2,y+2,w-4,h-(sticker?16:4),sticker);
            if(sticker)g.drawString(font,font.plainSubstrByWidth(title,w-7),x+4,y+h-11,surface==GalleryTool.Surface.PHONE?DuOsTheme.PAPER:CameraChrome.TEXT,false);
        }else if(page.equals("Quack")){
            preview(g,x+3,y+3,w-6,h-29,false);
            String likes="♥ "+unread;
            PhoneHeads.draw(g,person,name,x+5,y+h-24,11);
            g.drawString(font,font.plainSubstrByWidth(title,w-font.width(likes)-31),x+20,y+h-23,DuOsTheme.PAPER,false);
            g.drawString(font,likes,x+w-font.width(likes)-6,y+h-23,0xffa44753,false);
            g.drawString(font,font.plainSubstrByWidth(detail,w-12),x+6,y+h-12,DuOsTheme.MUTED,false);
        }else{
            AppTile.App app=page.equals("Messages")?AppTile.App.MESSAGES:AppTile.App.CONTACTS;
            if(page.equals("Messages") && asset.startsWith("group:"))SocialControl.group(g,groupIcon,x+5,y+(h-16)/2,16);
            else if(page.equals("Mentions"))DuOsTheme.icon(g,AppTile.App.STORIES,x+5,y+(h-16)/2,16);
            else if(caller!=null)CallBanner.head(g,caller,x+5,y+(h-16)/2,16);
            else PhoneHeads.draw(g,person,name.isEmpty()?title:name,x+5,y+(h-16)/2,16);
            boolean badge=page.equals("Messages") && unread>0;
            int markWidth=badge?Math.max(9,(int)Math.ceil(font.width(unread>99?"99+":Integer.toString(unread))*.75)+4):font.width("›");
            g.drawString(font,font.plainSubstrByWidth(title,w-38-markWidth),x+26,y+4,DuOsTheme.PAPER,false);
            g.drawString(font,font.plainSubstrByWidth(caller==null?detail:caller.label(),w-31),x+26,y+15,DuOsTheme.MUTED,false);
            if(badge)DuOsTheme.badge(g,x+w-5,y+(h-9)/2,unread);
            else g.drawString(font,"›",x+w-markWidth-6,y+(h-7)/2,DuOsTheme.MINT,false);
        }
    }
    private void preview(GuiGraphics g,int x,int y,int width,int height,boolean contain){
        int base=switch(surface){case PHONE->DuOsTheme.INK;case CAMERA->CameraChrome.LCD;case CHAT->0xff1a1818;};
        g.fill(x,y,x+width,y+height,base);
        if(contain){
            for(int row=0;row<height;row+=6)
                for(int col=(row/6%2)*6;col<width;col+=12)
                    g.fill(x+col,y+row,x+Math.min(width,col+6),y+Math.min(height,row+6),0xff283a43);
        }
        var thumb=thumbnails.get(asset);
        if(thumb==null){thumbnails.loadVisible(asset);return;}
        if(contain)thumb.draw(g,x,y,width,height);else thumb.cover(g,x,y,width,height);
    }
}
