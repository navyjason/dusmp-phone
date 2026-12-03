package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

class PhoneRow extends AbstractButton implements PhoneViewport.Clipped {
    private int clipTop=Integer.MIN_VALUE,clipBottom=Integer.MAX_VALUE;
    @Override public void clipRows(int top,int bottom){clipTop=top;clipBottom=bottom;}
    @Override public boolean isMouseOver(double x,double y){return y>=clipTop && y<clipBottom && super.isMouseOver(x,y);}
    @Override protected boolean clicked(double x,double y){return y>=clipTop && y<clipBottom && super.clicked(x,y);}
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    private final String sender,author,when,quote,asset,title,body;
    private final net.minecraft.util.FormattedCharSequence clippedHeading;
    private final int headingWidth;
    private final java.util.List<net.minecraft.util.FormattedCharSequence> bodyLines;
    private final boolean grouped,mention,message;
    private final Runnable click;
    private final Consumer<String> quick;
    private java.util.function.BiConsumer<Double,Double> context;
    void setContext(java.util.function.BiConsumer<Double,Double> handler){context=handler;}
    protected MessageReactions reactions;
    private Consumer<MessageReactions.Value> react;
    private Runnable moreReactions;
    void setReactionHandler(Consumer<MessageReactions.Value> handler,Runnable more){react=handler;moreReactions=more;}
    protected int reactionLeft(){return getX()+15;}
    protected int reactionTop(){return getY()+height-reactions.height();}
    MessageReactions.Value reactionAt(double mx,double my){
        return reactions==null || !isMouseOver(mx,my)?null:reactions.at(mx-reactionLeft(),my-reactionTop());
    }
    protected boolean clickReaction(double mx,double my){
        if(reactions!=null && moreReactions!=null && isMouseOver(mx,my) && reactions.overflowAt(mx-reactionLeft(),my-reactionTop())){
            moreReactions.run();return true;
        }
        var chip=reactionAt(mx,my);
        if(chip==null || react==null)return false;
        react.accept(chip);return true;
    }
    private final String[] actions;
    private final String hint;
    private String hoveredAction="";
    private final PhoneThumbs thumbs;
    PhoneRow(int x,int y,int width,int height,String page,String label,JsonObject row,boolean grouped,PhoneThumbs thumbs,Runnable click,Consumer<String> quick) {
        super(x,y,width,height,Component.literal(label));
        this.click=click;this.thumbs=thumbs;this.grouped=grouped;this.quick=quick;
        message=page.equals("Conversation");
        if(message)reactions=new MessageReactions(row,width-18);
        sender=PhoneScreen.str(row,"name");
        author=PhoneScreen.str(row,"author");
        if(message){
            var heading=ChatSender.heading(row);
            title=heading.getString();
            clippedHeading=net.minecraft.locale.Language.getInstance().getVisualOrder(Handset.mc.font.substrByWidth(heading,Math.max(1,width-51)));
            headingWidth=Handset.mc.font.width(clippedHeading);
        }else{title=label;clippedHeading=null;headingWidth=0;}
        when=row.has("created")?CLOCK.format(Instant.ofEpochMilli(row.get("created").getAsLong())):"";
        String typed=PhoneScreen.str(row,"type");
        body=page.equals("Quack")?PhoneScreen.str(row,"caption"):PhoneScreen.str(row,"text");
        actions=quick==null ? new String[0] : PhoneScreen.link(body).isEmpty()?new String[]{"Copy","Reply","React"}:new String[]{"Link","Copy","Reply","React"};
        quote=quote(row);
        String id=PhoneScreen.str(row,"asset");
        asset=typed.equals("voice")?"":id.isEmpty() && (page.equals("Gallery")||page.equals("Stickers"))?PhoneScreen.str(row,"id"):id;
        bodyLines=message?wrap(row,width):java.util.List.of();
        var player=Handset.mc.player;
        mention=message && player!=null && mentionsReader(body);
        String alias=PhoneScreen.str(row,"displayName");
        hint=(message?title:label)+(alias.isEmpty() || alias.equals(sender)?"":"\n"+alias)+(quote.isEmpty()?"":"\n↪ "+quote);
        setTooltip(Tooltip.create(Component.literal(hint)));
        setTooltipDelay(java.time.Duration.ofMillis(900));
    }
    static String quote(JsonObject row){
        String reply=PhoneScreen.str(row,"reply");
        String quoted=PhoneScreen.str(row,"quoted");
        String quoteAsset=PhoneScreen.str(row,"quotedTitle"),quoteBy=PhoneScreen.str(row,"quotedName");
        String quoteText=!quoted.isEmpty()?quoted:!quoteAsset.isEmpty()?quoteAsset:PhoneScreen.str(row,"quotedAsset").isEmpty()?"Earlier message unavailable":"Attachment";
        if(PhoneScreen.str(row,"quotedType").equals("voice"))quoteText=ClipLength.label("Voice clip",ClipLength.from(row,"quotedDurationMs"))+(quoted.isBlank()?"":" · "+quoted);
        return reply.isEmpty()?"":(quoteBy.isEmpty()?"":quoteBy+"  ")+quoteText;
    }
    static boolean mentionsReader(String text) {
        var player=Handset.mc.player;
        return player!=null && (mentions(text,Handset.myName) || mentions(text,player.getGameProfile().getName()));
    }
    static boolean mentions(String text,String name) {
        return !name.isEmpty() && Pattern.compile("(?i)(?<![a-z0-9_])@?"+Pattern.quote(name)+"(?![a-z0-9_])").matcher(text).find();
    }
    static boolean group(JsonObject earlier,JsonObject current) {
        return PhoneScreen.str(earlier,"author").equals(PhoneScreen.str(current,"author"))
            && PhoneScreen.str(earlier,"source").equalsIgnoreCase(PhoneScreen.str(current,"source"))
            && PhoneScreen.str(earlier,"senderTeam").equals(PhoneScreen.str(current,"senderTeam"))
            && PhoneScreen.str(earlier,"teamColor").equalsIgnoreCase(PhoneScreen.str(current,"teamColor"))
            && PhoneScreen.str(earlier,"name").equals(PhoneScreen.str(current,"name"))
            && PhoneScreen.str(earlier,"displayName").equals(PhoneScreen.str(current,"displayName"))
            && PhoneScreen.str(earlier,"discordUsername").equals(PhoneScreen.str(current,"discordUsername"))
            && Math.abs(earlier.get("created").getAsLong()-current.get("created").getAsLong())<=60_000;
    }
    static java.util.List<net.minecraft.util.FormattedCharSequence> wrap(JsonObject row,int width) {
        String text=PhoneScreen.str(row,"text"),kind=PhoneScreen.str(row,"type");
        boolean image=!kind.isEmpty()&&!kind.equals("voice");
        if(kind.equals("voice"))text=ClipLength.body(text,ClipLength.from(row,"durationMs"));
        else if(text.isBlank())text=kind.equals("sticker")?"Sticker":"Photo";
        return Handset.mc.font.split(PassiveChat.body(row,MessageLinks.styled(text)),Math.max(1,width-18-(image?34:0)));
    }
    @Override public void onPress(){if(context==null)click.run();else context.accept((double)getX()+8,(double)getY()+5);}
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(active && button==1 && context!=null && isMouseOver(mx,my)){context.accept(mx,my);return true;}
        if(active && button==0 && clickReaction(mx,my))return true;
        if(button==0 && isMouseOver(mx,my) && my<getY()+13 && quick!=null){
            int right=getX()+width;
            for(String action:actions){
                right-=13;
                if(mx>=right){quick.accept(action);return true;}
            }
        }
        if(button==0 && message && isMouseOver(mx,my)){
            var style=styleAt(mx,my);
            if(style!=null && Handset.mc.screen!=null && Handset.mc.screen.handleComponentClicked(style))return true;
            if(active && context!=null){click.run();return true;}
        }
        return super.mouseClicked(mx,my,button);
    }
    net.minecraft.network.chat.Style styleAt(double mx,double my){
        if(!message || !isMouseOver(mx,my))return null;
        if(quick!=null && my<getY()+13 && mx>=getX()+width-13*actions.length)return null;
        int left=getX()+15;
        if(!grouped && my>=getY()+3 && my<getY()+3+Handset.mc.font.lineHeight)
            return NativeChatRow.at(Handset.mc.font,clippedHeading,(int)Math.floor(mx-left));
        int bodyY=getY()+headerHeight();
        int line=(int)Math.floor((my-bodyY)/Handset.mc.font.lineHeight);
        if(line<0 || line>=visibleTextLines())return null;
        return NativeChatRow.at(Handset.mc.font,bodyLines.get(line),(int)Math.floor(mx-left-(asset.isEmpty()?0:34)));
    }
    private int headerHeight(){return (grouped?0:15)+(quote.isEmpty()?0:10);}
    private int availableLines(){return Math.max(1,(height-headerHeight()-reactions.height())/Handset.mc.font.lineHeight);}
    private int visibleTextLines(){return bodyLines.size()>availableLines()?availableLines()-1:bodyLines.size();}
    @Override protected void updateWidgetNarration(NarrationElementOutput out){defaultButtonNarrationText(out);}
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt) {
        var font=Handset.mc.font;
        int x=getX(),y=getY(),right=x+width, left=x+5;
        if (message) {
            if(mention || isHoveredOrFocused())g.fill(x,y,right,y+height,mention?0x704b2829:0x653f3c38);
            if(mention)g.fill(x,y,x+1,y+height,ChatHudStyle.accent());
            left=x+15;
            if(!grouped) {
                PhoneHeads.draw(g,author,sender,x+2,y+2,10);
                g.drawString(font,clippedHeading,left,y+3,0xffffffff,false);
                g.drawString(font,when,left+headingWidth+5,y+3,0xff8e8880,false);
            }
            int baseline=y+(grouped?0:15);
            if(!quote.isEmpty()){
                g.fill(left,baseline,left+2,baseline+8,0xff83a8b2);
                g.drawString(font,font.plainSubstrByWidth(quote.replace('\n',' '),width-33),left+5,baseline,0xffa8bac0,false);
                baseline+=10;
            }
            if(!asset.isEmpty()){
                drawThumb(g,left,baseline,30,22);
                left+=34;
            }
            for(int i=0;i<visibleTextLines();i++)
                g.drawString(font,bodyLines.get(i),left,baseline+i*font.lineHeight,ChatHudStyle.TEXT,false);
            if(bodyLines.size()>availableLines())
                g.drawString(font,hint.isEmpty()?"…":"… Open full message",left,baseline+visibleTextLines()*font.lineHeight,ChatHudStyle.MUTED,false);
            reactions.draw(g,reactionLeft(),reactionTop(),false,mx,my);
            var chip=reactionAt(mx,my);String hovered=chip!=null?chip.action():reactions.overflowAt(mx-reactionLeft(),my-reactionTop())?"All reactions":"";
            if(isHovered() && actions.length>0){
                ChatHudStyle.panel(g,right-13*actions.length,y,13*actions.length,12);
                int edge=right;
                for(String action:actions){
                    int start=edge-13;
                    boolean over=mx>=start && mx<edge && my<y+12;
                    if(over)hovered=action.equals("Link")?"Open link":action;
                    var icon=switch(action){case "Copy"->ChatHudStyle.Icon.COPY;case "Link"->ChatHudStyle.Icon.LINK;case "React"->ChatHudStyle.Icon.EMOJI;default->ChatHudStyle.Icon.REPLY;};
                    icon.draw(g,start+3,y+3,over?ChatHudStyle.TEXT:ChatHudStyle.MUTED);edge=start;
                }
            }
            var nativeStyle=quick==null?null:styleAt(mx,my);
            boolean nativeHover=nativeStyle!=null && nativeStyle.getHoverEvent()!=null;
            String tooltipKey=nativeHover?"native hover":hovered;
            if(!hoveredAction.equals(tooltipKey)){
                hoveredAction=tooltipKey;setTooltip(nativeHover?null:Tooltip.create(Component.literal(hovered.isEmpty()?hint:hovered)));
            }
        } else {
            g.fill(x,y,right,y+height,isHoveredOrFocused()?0xd14b4640:0xc52c2925);
            if(!asset.isEmpty()){drawThumb(g,x+3,y+2,height-4,height-4);left=x+height+6;}
            int middle=y+(height-font.lineHeight)/2;
            if(!body.isEmpty())middle=y+5;
            g.drawString(font,font.plainSubstrByWidth(title,right-left-3),left,middle,0xffe6f4eb,false);
            if(!body.isEmpty())g.drawString(font,font.plainSubstrByWidth(body,right-left-3),left,middle+12,0xffbdd5da,false);
        }
    }
    private void drawThumb(GuiGraphics g,int x,int y,int w,int h) {
        var thumb=thumbs.get(asset);
        g.fill(x,y,x+w,y+h,0xff172832);
        if(thumb!=null)thumb.draw(g,x,y,w,h);
        else thumbs.loadVisible(asset);
    }
}
