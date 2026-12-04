package net.dusmp.phone;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Native pixel coordinates and colors shared by the DuOS handset applications. */
final class DuOsTheme {
    static int PAPER,AMBER,INK,SURFACE,RAISED,LINE,MUTED,MINT;
    private static PhoneTint primary,accent;
    private static int accentColor;
    static {apply(PhoneTint.BANANA,PhoneTint.GOLD);}
    static int primary(){return primary.rgb;}
    static int accent(){return accentColor;}
    static boolean brightInkOn(int rgb){
        int r=(rgb>>>16)&255,g=(rgb>>>8)&255,b=rgb&255;
        return (299*r+587*g+114*b)<125_000;
    }
    static int accentSurface(int base,int percent){
        // Retain a readable text surface even when the chosen swatches are opposite in brightness.
        return mix(base,accent.rgb,primary.dark!=accent.dark?Math.min(percent/2,32):percent);
    }
    static int mix(int a,int b,int percent){
        int result=0xff000000;
        for(int shift=0;shift<=16;shift+=8){
            int av=(a>>shift)&255,bv=(b>>shift)&255;
            result|=((av*(100-percent)+bv*percent+50)/100)<<shift;
        }
        return result;
    }
    static void apply(PhoneTint nextPrimary,PhoneTint nextAccent){
        if(primary==nextPrimary && accent==nextAccent)return;
        primary=nextPrimary;accent=nextAccent;
        accentColor=primary.dark && accent.dark?mix(accent.rgb,0xfff1eff6,55):accent.rgb;
        if(primary.dark){
            PAPER=0xfff8f6f5;
            AMBER=0xffffbe80;
            INK=mix(0xff14161d,primary.rgb,66);
            SURFACE=mix(0xff191c22,primary.rgb,55);
            RAISED=mix(0xff292e37,primary.rgb,60);
            LINE=mix(0xffb3b4be,primary.rgb,48);
            MUTED=mix(0xffe6e5e9,primary.rgb,14);
            MINT=mix(0xfffcf9f6,accent.rgb,24);
            return;
        }
        PAPER=0xff28272b;
        AMBER=accent.dark?0xff723c14:0xff794117;
        INK=mix(0xfffffdfa,primary.rgb,62);
        SURFACE=mix(0xffffffff,primary.rgb,35);
        RAISED=mix(0xfffaf9f7,primary.rgb,79);
        LINE=mix(0xff868384,primary.rgb,30);
        MUTED=mix(0xff38393e,primary.rgb,17);
        MINT=mix(0xff161821,accent.rgb,40);
    }
    private static final ResourceLocation BEZEL=asset("phone_bezel.png");
    private static final ResourceLocation APPS=asset("duos_apps.png");
    private static final ResourceLocation NOTIFICATION=asset("phone_notification.png");
    static void notification(GuiGraphics g,int x,int y,int size){
        long ms=net.minecraft.Util.getMillis()%3750;
        int frame=(int)(2*(ms/250)+(ms%250<120?0:1));
        g.blit(NOTIFICATION,x,y,size,size,(frame%6)*32f,(frame/6)*32f,32,32,192,160);
    }
    private static final ResourceLocation HATS=asset("duos_hats.png");
    private static final ResourceLocation ID=asset("duos_id.png");
    private static final ResourceLocation ACTIONS=asset("duos_actions.png");
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);
    private static final DateTimeFormatter SHORT_DATE=DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT);
    private static long clockMinute=-1;
    private static String time="",date="",shortDate="";
    private static int worldMinute=-1;
    private static String gameTime="";
    private static ResourceLocation asset(String name){return ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"textures/gui/"+name);}
    static void cut(GuiGraphics g,int x,int y,int w,int h,int corner,int color){
        if(w<=0 || h<=0)return;
        g.fill(x+corner,y,x+w-corner,y+h,color);
        g.fill(x,y+corner,x+w,y+h-corner,color);
        if(corner>1)g.fill(x+1,y+1,x+w-1,y+h-1,color);
    }
    static void icon(GuiGraphics g,AppTile.App app,int x,int y,int size){
        if(app==AppTile.App.HATS || app==AppTile.App.ID){
            g.blit(app==AppTile.App.ID?ID:HATS,x,y,size,size,0F,0F,16,16,16,16);
            return;
        }
        g.blit(APPS,x,y,size,size,app.atlasCell*16F,0F,16,16,128,16);
    }
    static void badge(GuiGraphics g,int right,int y,int count){
        if(count<=0)return;
        var font=Handset.mc.font;
        String text=count>99?"99+":Integer.toString(count);
        int width=Math.max(9,(int)Math.ceil(font.width(text)*.75)+4),left=right-width;
        g.pose().pushPose();g.pose().translate(0,0,260);
        cut(g,left-1,y-1,width+2,11,3,0xff281c26);
        cut(g,left,y,width,9,2,0xffda4053);
        g.pose().translate(left+width/2f,y+2,0);g.pose().scale(.75f,.75f,1);
        g.drawString(font,text,-font.width(text)/2,0,0xffffffff,false);
        g.pose().popPose();
    }
    static void handset(GuiGraphics g,int x,int y,int w,int h){
        handset(g,x,y,w,h,false);
    }
    static void handset(GuiGraphics g,int x,int y,int w,int h,boolean home){
        if(CallBanner.docked(Handset.mc.screen)){int inset=CallBanner.inset();y-=inset;h+=inset;}
        g.fill(x+5,y+5,x+w-5,y+h-17,INK);
        handsetBezel(g,x,y,w,h);
        statusBar(g,x+5,y+5,w-10,home);
    }
    static void handsetBezel(GuiGraphics g,int x,int y,int w,int h){
        // The model's front occupies 24 x 42 texels. Its glass spans (4,8) to (20,34).
        int left=x+5,right=x+w-5,top=y+5,bottom=y+h-17;
        int rail=Math.clamp(w/15,8,15),cap=rail*2,mid=(left+right)/2;
        g.fill(left-rail-2,top+36,left-rail,top+47,0xff52536d);
        g.fill(right+rail,top+48,right+rail+2,top+63,0xff454755);
        for(int band=0;band<2;band++){
            int by=band==0?top-cap:bottom,uv=band==0?0:34;
            int bh=band==0?cap:17;
            bezel(g,left-rail,by,rail,bh,0,uv,4,8);
            bezel(g,left,by,mid-rail*2-left,bh,4,uv,1,8);
            bezel(g,mid-rail*2,by,rail*4,bh,5,uv,14,8);
            bezel(g,mid+rail*2,by,right-mid-rail*2,bh,19,uv,1,8);
            bezel(g,right,by,rail,bh,20,uv,4,8);
        }
        bezel(g,left-rail,top,rail,bottom-top,0,8,4,26);
        bezel(g,right,top,rail,bottom-top,20,8,4,26);
    }
    private static void bezel(GuiGraphics g,int x,int y,int w,int h,int u,int v,int uw,int vh){
        g.blit(BEZEL,x,y,w,h,(float)u,(float)v,uw,vh,24,42);
    }
    static boolean homeHit(double mx,double my,int x,int y,int w,int h){
        int left=x+w/2-12,top=y+h-16;
        return mx>=left && mx<left+24 && my>=top && my<top+12;
    }
    static void homeKey(GuiGraphics g,int left,int top,boolean focus){
        if(focus)g.renderOutline(left,top,24,12,accent());
    }
    static int actionIcon(String label){
        if(label.equals("Chats") || label.equals("• Chats") || label.equals("New chat"))return 30;
        if(label.equals("Calls") || label.equals("• Calls"))return 27;
        if(label.equals("New group"))return 21;
        if(label.equals("New post"))return 12;
        if(label.equals("View ID") || label.equals("My ID"))return 16;
        String verb=label.toLowerCase(java.util.Locale.ROOT).split(" ",2)[0];
        return switch(verb){
            case "message","messages","reply","threads" -> 0;
            case "call","calls","dial","answer","accept" -> 1;
            case "add","contacts","members","invite","people" -> 2;
            case "capture","shutter","camera" -> 3;
            case "import","import…","download" -> 4;
            case "save","confirm" -> 5;
            case "crop" -> 6;
            case "like" -> 20; case "unlike" -> 7;
            case "remove","discard","delete","decline" -> 8;
            case "edit","rename","write" -> 9;
            case "cards" -> 16; case "mentions","sound" -> 17; case "silent" -> 18;
            case "ringtone","ringtones","volume","preview" -> 10;
            case "microphone","voice","record","activation" -> 11;
            case "share","open","forward","post","publish" -> 12;
            case "send" -> 13;
            case "gallery","view","photo","photos","stickers" -> 14;
            case "print" -> 15;
            default -> label.equals("New post")?19:label.equals("New group")?2:-1;
        };
    }

    static void actionIcon(GuiGraphics g,int index,int x,int y,int size){
        if(index>=21){SocialControl.drawIcon(g,index-21,x,y,size);return;}
        g.blit(ACTIONS,x,y,size,size,index*12f,0f,12,12,252,12);
    }
    private static void localClock(){
        long millis=System.currentTimeMillis(),minute=millis/60000;
        if(minute==clockMinute)return;
        var local=Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        time=CLOCK.format(local);date=DATE.format(local);shortDate=SHORT_DATE.format(local);
        clockMinute=minute;
    }
    private static String minecraftClock(){
        var level=Handset.mc.level;
        int now=-1;
        if(level!=null){
            long ticks=level.dimensionType().fixedTime().orElse(level.getDayTime());
            now=(int)((Math.floorMod(ticks,24000L)+6000L)%24000L*1440L/24000L);
        }
        if(now!=worldMinute){
            worldMinute=now;
            gameTime=now<0?"":"MC "+LocalTime.of(now/60,now%60).format(CLOCK);
        }
        return gameTime;
    }
    static void statusBar(GuiGraphics g,int left,int top,int width){
        statusBar(g,left,top,width,false);
    }
    private static void statusBar(GuiGraphics g,int left,int top,int width,boolean home){
        localClock();
        int end=left+width,bottom=top+CallBanner.STATUS_HEIGHT;
        g.fill(left,top,end,bottom,SURFACE);
        g.fill(left,bottom-1,end,bottom,LINE);
        var font=Handset.mc.font;
        String first=home?"DuOS":time;
        g.drawString(font,first,left+3,top+2,PAPER,false);
        int textEnd=left+3+font.width(first);
        String game=home?"":minecraftClock();
        if(!game.isEmpty()){
            g.drawString(font,game,textEnd+5,top+2,MUTED,false);
            textEnd+=5+font.width(game);
        }
        if(Handset.hasNotification() && textEnd+3<=end-29)notification(g,end-29,top,12);
        int signal=Handset.signalBars();
        for(int i=0;i<3;i++)g.fill(end-14+i*4,bottom-5-i*2,end-11+i*4,bottom-3,i<signal?MINT:LINE);
    }
    static void launcher(GuiGraphics g,int x,int y,int w,String number,String error,int mx,int my){
        localClock();
        var font=Handset.mc.font;
        // Both clock faces share the first row. The second keeps the number beside the sound toggle.
        int left=x+10,right=x+w-31;
        String game=minecraftClock();
        int gap=game.isEmpty()?0:4;
        float localWidth=font.width(time)*1.3f,gameWidth=font.width(game)*.85f;
        float fit=Math.min(1f,(right-left-gap-1)/(localWidth+gameWidth));
        scaledLabel(g,time,left,y+7,1.3f*fit,PAPER);
        if(!game.isEmpty()){
            int gameX=left+(int)Math.ceil(localWidth*fit)+gap;
            scaledLabel(g,game,gameX,y+7,.85f*fit,MUTED);
        }
        int numberX=right-font.width("000"),iconX=numberX-11;
        int dateWidth=Math.max(1,iconX-left-3);
        String stamp=font.width(date)*.75f<=dateWidth?date:shortDate;
        scaledLabel(g,stamp,left,y+18,Math.min(.75f,(float)dateWidth/font.width(stamp)),MUTED);
        String label=number.isEmpty()?(error.isEmpty()?"…":"!") : number;
        actionIcon(g,1,iconX,y+16,9);
        g.drawString(font,label,right-font.width(label),y+17,error.isEmpty()?PAPER:AMBER,false);
        if(!error.isEmpty() && mx>=iconX && mx<right+2 && my>=y+16 && my<y+26 && Handset.mc.screen!=null)
            Handset.mc.screen.setTooltipForNextRenderPass(net.minecraft.network.chat.Component.literal(error));
        g.fill(x+9,y+27,x+w-9,y+28,LINE);
    }
    private static void scaledLabel(GuiGraphics g,String text,int x,int y,float scale,int color){
        g.pose().pushPose();g.pose().translate(x,y,0);g.pose().scale(scale,scale,1);
        g.drawString(Handset.mc.font,text,0,0,color,false);g.pose().popPose();
    }
    static AppTile.App appFor(String page,String origin){
        return switch(page){
            case "DuSocial","Calls","Messages","Conversation","Members","Message" -> AppTile.App.MESSAGES;
            case "Contacts","Contact","Cards","Add member" -> AppTile.App.CONTACTS;
            case "Gallery","Stickers","Photo" -> AppTile.App.GALLERY;
            case "Quack","Mentions","Story","Comments","Delete comment" -> AppTile.App.STORIES;
            case "Voice","Settings","Ringtones" -> AppTile.App.VOICE;
            case "Hats" -> AppTile.App.HATS;
            default -> switch(origin){
                case "Contacts"->AppTile.App.CONTACTS;
                case "Quack"->AppTile.App.STORIES;
                case "Gallery","Photo"->AppTile.App.GALLERY;
                default->AppTile.App.MESSAGES;
            };
        };
    }
    static void title(GuiGraphics g,int x,int y,int w,String text,AppTile.App app,boolean hasAction){
        title(g,x,y,w,text,app,hasAction?55:0);
    }
    static void title(GuiGraphics g,int x,int y,int w,String text,AppTile.App app,int toolsWidth){
        int accent=accent();
        int surface=SURFACE;
        g.fill(x+6,y+6,x+w-6,y+28,surface);
        g.fill(x+6,y+27,x+w-6,y+28,LINE);
        g.fill(x+32,y+26,x+48,y+28,accent);
        var font=Handset.mc.font;
        boolean compactStories=(app==AppTile.App.STORIES && text.equals(app.label) || text.equals("Add member")) && font.width(text)>w-57-toolsWidth;
        int titleLeft=compactStories?32:50;
        if(!compactStories)icon(g,app,x+33,y+10,13);
        g.drawString(font,font.plainSubstrByWidth(text,w-titleLeft-7-toolsWidth),x+titleLeft,y+13,PAPER,false);
    }
}
