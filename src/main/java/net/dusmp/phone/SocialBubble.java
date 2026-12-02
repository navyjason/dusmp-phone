package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** A handset-only row; the public chat HUD keeps its original transcript renderer. */
final class SocialBubble extends PhoneRow {
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    private final JsonObject row;
    private final boolean mine,mention;
    private final String sender,time,quote,asset,type,voiceLabel;
    private final List<FormattedCharSequence> lines;
    private final PhoneThumbs thumbnails;
    private final Consumer<SocialBubble> menu;
    private final Runnable reply,open,detail,chooseReaction;
    private final int imageHeight,bodyTop,shown;

    SocialBubble(int left,int right,int bottom,int room,JsonObject row,PhoneThumbs thumbnails,
                 Consumer<SocialBubble> menu,Runnable reply,Runnable open,Runnable detail,Runnable chooseReaction){
        super(left,bottom,1,1,"Bubble",PhoneScreen.str(row,"name")+"  "+PhoneScreen.str(row,"text"),row,false,thumbnails,()->{},null);
        this.row=row;this.thumbnails=thumbnails;this.menu=menu;this.reply=reply;this.open=open;this.detail=detail;
        this.chooseReaction=chooseReaction;
        mine=PhoneScreen.str(row,"author").equals(Handset.mc.player.getStringUUID());
        sender=PhoneScreen.str(row,"name");quote=PhoneRow.quote(row);asset=PhoneScreen.str(row,"asset");type=PhoneScreen.str(row,"type");
        time=CLOCK.format(Instant.ofEpochMilli(row.get("created").getAsLong()));
        var font=Handset.mc.font;
        String text=PhoneScreen.str(row,"text");
        mention=!mine && PhoneRow.mentions(text,Handset.mc.player.getGameProfile().getName());
        int ms=ClipLength.from(row,"durationMs");
        voiceLabel=type.equals("voice")?(ms>0?"▶ "+ClipLength.time(ms):"▶ Play"):"";
        int max=right-left-Math.max(25,(right-left)/6);
        reactions=new MessageReactions(row,max-14);
        int natural=Math.max(font.width(time)+15,Math.min(max,font.width(quote)));
        natural=Math.max(natural,reactions.preferredWidth());
        natural=Math.max(natural,15+font.width(sender));
        if(!voiceLabel.isEmpty())natural=Math.max(natural,font.width(voiceLabel));
        if(!asset.isEmpty()&&!type.equals("voice"))natural=Math.max(natural,76);
        for(String paragraph:text.split("\n",-1))natural=Math.max(natural,font.width(paragraph));
        setWidth(Math.clamp(natural+15,42,max));
        lines=text.isEmpty()?List.of():font.split(MessageLinks.styled(text),getWidth()-13);
        imageHeight=asset.isEmpty()||type.equals("voice")?0:Math.min(47,Math.max(14,room/3));
        bodyTop=18+(quote.isEmpty()?0:11)+imageHeight+(voiceLabel.isEmpty()?0:11);
        shown=Math.min(lines.size(),Math.max(1,(room-bodyTop-14-reactions.height())/font.lineHeight));
        setHeight(bodyTop+shown*font.lineHeight+reactions.height()+12);
        setX(mine?right-getWidth():left);setY(bottom-getHeight());
        setTooltip(Tooltip.create(Component.literal("Message actions")));
        setTooltipDelay(java.time.Duration.ofMillis(1200));
    }
    JsonObject row(){return row;}
    boolean mine(){return mine;}
    private int quickX(){return mine?getX():getX()+getWidth()-16;}
    private int reactX(){return quickX()+(mine?16:-16);}
    @Override protected int reactionLeft(){return getX()+7;}
    @Override protected int reactionTop(){return getY()+getHeight()-12-reactions.height();}
    private boolean overQuick(double x,double y){return x>=quickX() && x<quickX()+16 && y>=getY() && y<getY()+14;}
    @Override public void onPress(){menu.accept(this);}
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(!active || !isMouseOver(mx,my) || (button!=0 && button!=1))return false;
        if(button==1){menu.accept(this);return true;}
        if(clickReaction(mx,my))return true;
        if(isHovered() && overQuick(mx,my)){reply.run();return true;}
        if(isHovered() && getWidth()>=53 && mx>=reactX() && mx<reactX()+16 && my<getY()+14){chooseReaction.run();return true;}
        int top=getY()+bodyTop,index=(int)((my-top)/Handset.mc.font.lineHeight);
        if(my>=top && index>=0 && index<shown && !(index==shown-1 && shown<lines.size())
                && MessageLinks.click(Handset.mc.screen,lines.get(index),(int)mx-getX()-7))return true;
        if(!asset.isEmpty())open.run();else detail.run();return true;
    }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
        var f=Handset.mc.font;int x=getX(),y=getY(),w=getWidth(),h=getHeight(),tx=x+7,ty=y+5;
        int color=mine?DuOsTheme.accentSurface(DuOsTheme.SURFACE,36):DuOsTheme.SURFACE;
        DuOsTheme.cut(g,x,y,w,h,4,isFocused()||mention?DuOsTheme.MINT:DuOsTheme.LINE);
        DuOsTheme.cut(g,x+1,y+1,w-2,h-2,3,color);
        if(mention)g.fill(x+2,y+4,x+4,y+h-4,DuOsTheme.MINT);
        int tail=mine?x+w-2:x-2;
        g.fill(tail,y+h-5,tail+4,y+h-3,color);
        PhoneHeads.draw(g,PhoneScreen.str(row,"author"),sender,tx,ty-1,10);
        g.drawString(f,f.plainSubstrByWidth(sender,w-28),tx+13,ty,DuOsTheme.MINT,false);ty+=13;
        if(!quote.isEmpty()){g.fill(tx,ty,tx+2,ty+8,DuOsTheme.MINT);g.drawString(f,f.plainSubstrByWidth(quote.replace('\n',' '),w-19),tx+5,ty,DuOsTheme.MUTED,false);ty+=11;}
        if(imageHeight>0){
            var thumb=thumbnails.get(asset);g.fill(tx,ty,tx+w-14,ty+imageHeight-2,DuOsTheme.INK);
            if(thumb!=null)thumb.draw(g,tx,ty,w-14,imageHeight-2);else thumbnails.loadVisible(asset);ty+=imageHeight;
        }
        if(!voiceLabel.isEmpty()){g.drawString(f,voiceLabel,tx,ty,DuOsTheme.PAPER,false);ty+=11;}
        for(int i=0;i<shown;i++,ty+=f.lineHeight){
            if(i==shown-1 && shown<lines.size())g.drawString(f,"…",tx,ty,DuOsTheme.MUTED,false);
            else g.drawString(f,lines.get(i),tx,ty,DuOsTheme.PAPER,false);
        }
        reactions.draw(g,reactionLeft(),reactionTop(),true,mx,my);
        g.pose().pushPose();g.pose().translate(x+w-6,y+h-9,0);g.pose().scale(.75f,.75f,1);
        g.drawString(f,time,-f.width(time),0,DuOsTheme.MUTED,false);g.pose().popPose();
        if((isHovered()||isFocused()) && active){
            int q=quickX();DuOsTheme.cut(g,q,y,16,14,2,DuOsTheme.SURFACE);
            ChatHudStyle.Icon.REPLY.draw(g,q+4,y+4,overQuick(mx,my)?DuOsTheme.MINT:DuOsTheme.PAPER);
            if(w>=53){
                int rx=reactX();DuOsTheme.cut(g,rx,y,16,14,2,DuOsTheme.SURFACE);
                ChatHudStyle.Icon.EMOJI.draw(g,rx+4,y+4,mx>=rx && mx<rx+16 && my<y+14?DuOsTheme.MINT:DuOsTheme.PAPER);
            }
        }
    }
}
