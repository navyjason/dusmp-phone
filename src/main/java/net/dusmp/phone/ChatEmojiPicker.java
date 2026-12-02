package net.dusmp.phone;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;

final class ChatEmojiPicker extends Screen implements PhoneWindow.Surface {
    PhoneScreen conversation(){return parent;}
    int top(){return y;}
    @Override public void tick(){parent.tick();}
    public boolean isHandsetWindow(){return PhoneWindow.handset(parent);}
    public void shiftPhone(int dx,int dy){
        x+=dx;y+=dy;
        parent.shiftPhone(dx,dy);
        for(var child:parent.children())if(child instanceof net.minecraft.client.gui.components.AbstractWidget widget)
            widget.setPosition(widget.getX()+dx,widget.getY()+dy);
    }
    private record Emoji(String glyph,String name){}
    private static final String[] COMMON={"heart","joy","wave","smile","fire","eyes","sparkles","thumbsup","thinking","sob","clap","party_popper"};
    private final PhoneScreen parent;
    private final String draft;
    private final int caret;
    private final Consumer<String> choose;
    private final List<Emoji> catalog;
    private final List<Button> choices=new ArrayList<>();
    private List<Emoji> matches=List.of();
    private EditBox search;
    private Button previous,next;
    private int x,y,w,h,rows,cols,offset,draftHeight,toolsHeight,keySpace;
    private boolean searching;
    ChatEmojiPicker(PhoneScreen parent,String draft,int caret,Consumer<String> choose){
        super(Component.literal("Emoji"));this.parent=parent;this.choose=choose;
        this.draft=draft;this.caret=Math.clamp(caret,0,draft.length());
        var codes=new LinkedHashSet<String>();
        if(ModList.get().isLoaded("emojiful")){
            try{
                Object registry=Class.forName("com.hrznstudio.emojiful.ClientEmojiHandler").getField("ALL_EMOJIS").get(null);
                if(registry instanceof List<?> all){
                    for(String common:COMMON)if(all.contains(":"+common+":"))codes.add(":"+common+":");
                    for(Object v:all)if(v instanceof String s && s.startsWith(":") && s.endsWith(":") && s.length()>2)codes.add(s);
                }
            }catch(ReflectiveOperationException | LinkageError unavailable){/* Minecraft glyphs are available during pack loading. */}
        }
        if(codes.isEmpty())catalog=List.of(new Emoji("♥","heart"),new Emoji("★","star"),new Emoji("☀","sun"),new Emoji("✓","check"),new Emoji("☺","smile"),new Emoji("♫","music"),new Emoji("✦","sparkle"),new Emoji("☂","umbrella"));
        else catalog=codes.stream().map(s->new Emoji(s,s.substring(1,s.length()-1))).toList();
    }
    @Override protected void init(){
        int available,bottom;
        boolean social=parent.socialConversation();
        if(isHandsetWindow()){
            int pw=CallBanner.phoneWidth(width,height),ph=CallBanner.contentHeight(height);
            w=pw-10;available=ph-22;x=PhoneWindow.x(width,pw)+5;bottom=CallBanner.contentY(height)+ph-17;
        }else{w=Math.min(175,width-8);available=height;x=4;bottom=height-33;}
        h=Math.max(1,Math.min(168,(available*60-1)/100));
        draftHeight=social?Math.min(19,h/4):0;
        toolsHeight=Math.min(19,Math.max(1,(h-draftHeight)/3));
        keySpace=Math.max(1,h-draftHeight-toolsHeight-2);
        cols=Math.clamp((w-4)/35,1,6);
        int contentRows=(catalog.size()+cols-1)/cols;
        rows=Math.max(1,Math.min(contentRows,Math.min(3,keySpace/26)));
        y=bottom-h;
        int bar=y+draftHeight+1;
        search=addRenderableWidget(new EditBox(font,x+20,bar+2,w-70,toolsHeight-2,Component.literal("Search emoji")));
        search.setBordered(false);search.setHint(Component.literal("Search"));search.visible=searching;
        icon("Search emoji","⌕",x+2,bar,16,toolsHeight,()->searchMode(!searching));
        previous=icon("Previous","‹",x+w-50,bar,16,toolsHeight,()->page(-1));
        next=icon("Next","›",x+w-34,bar,16,toolsHeight,()->page(1));
        icon("Back","×",x+w-18,bar,16,toolsHeight,this::onClose);
        search.setResponder(this::filter);filter(search.getValue());
        if(social || parent.width!=width || parent.height!=height)parent.init(minecraft,width,height);
    }
    private Button icon(String label,String glyph,int px,int py,int cw,int ch,Runnable action){
        return icon(label,glyph,px,py,cw,ch,false,action);
    }
    private Button icon(String label,String glyph,int px,int py,int cw,int ch,boolean large,Runnable action){
        Button button=new Button(px,py,cw,ch,Component.literal(label),b->action.run(),message->message.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
                if(isHoveredOrFocused())DuOsTheme.cut(g,getX(),getY(),getWidth(),getHeight(),2,isHandsetWindow()?DuOsTheme.RAISED:0xff48464e);
                int ink=active?(isHandsetWindow()?DuOsTheme.PAPER:ChatHudStyle.TEXT):ChatHudStyle.MUTED;
                if(glyph.equals("⌕")){
                    int left=getX()+(getWidth()-8)/2,top=getY()+(getHeight()-8)/2;
                    g.renderOutline(left,top,6,6,ink);g.fill(left+5,top+5,left+7,top+7,ink);g.fill(left+7,top+7,left+8,top+8,ink);
                }else if(large){
                    int bw=font.width(glyph);float scale=Math.min(2.6f,Math.min((getWidth()-6f)/Math.max(1,bw),(getHeight()-5f)/9f));
                    g.pose().pushPose();g.pose().translate(getX()+getWidth()/2f,getY()+(getHeight()-9*scale)/2f,0);g.pose().scale(scale,scale,1);
                    g.drawString(font,glyph,-bw/2,0,ink,false);g.pose().popPose();
                }else g.drawCenteredString(font,glyph,getX()+getWidth()/2,getY()+(getHeight()-9)/2,ink);
            }
        };
        button.setTooltip(Tooltip.create(Component.literal(label)));return addRenderableWidget(button);
    }
    private void searchMode(boolean enable){
        searching=enable;search.visible=enable;
        if(enable)setFocused(search);else{search.setValue("");setFocused(null);}
    }
    private void page(int direction){int n=rows*cols;offset=Math.clamp(offset+direction*n,0,Math.max(0,(matches.size()-1)/n*n));refresh();}
    private void filter(String query){
        String text=query.trim().toLowerCase(Locale.ROOT).replace(' ','_');
        matches=catalog.stream().filter(e->e.name.contains(text)).toList();offset=0;refresh();
    }
    private void refresh(){
        choices.forEach(this::removeWidget);choices.clear();
        for(int i=offset;i<Math.min(matches.size(),offset+cols*rows);i++){
            Emoji emoji=matches.get(i);int j=i-offset;
            int left=x+2+(j%cols)*(w-4)/cols,right=x+2+(j%cols+1)*(w-4)/cols;
            int row=j/cols,start=row*keySpace/rows,end=(row+1)*keySpace/rows;
            choices.add(icon(emoji.name,emoji.glyph,left,y+draftHeight+toolsHeight+1+start,
                right-left,end-start,true,()->finish(emoji.glyph)));
        }
        previous.active=offset>0;next.active=offset+cols*rows<matches.size();
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        parent.render(g,-1,-1,dt);
        if(isHandsetWindow()){
            g.fill(x,y,x+w,y+h,DuOsTheme.SURFACE);
            g.fill(x,y,x+w,y+1,DuOsTheme.accent());
            if(draftHeight>0)drawDraft(g);
            int rule=y+draftHeight+toolsHeight;
            g.fill(x+2,rule,x+w-2,rule+1,DuOsTheme.LINE);
        }else ChatHudStyle.panel(g,x,y,w,h);
        if(matches.isEmpty())g.drawString(font,"No matches",x+5,y+draftHeight+toolsHeight+3,ChatHudStyle.MUTED,false);
        super.render(g,mx,my,dt);
    }
    private void drawDraft(GuiGraphics g){
        int lineY=y+1+(draftHeight-9)/2,room=w-13;
        String text=draft.replace('\n',' ');
        String after=text.substring(caret);
        String before=font.plainSubstrByWidth(text.substring(0,caret),Math.max(room*2/3,room-font.width(after)),true);
        int mark=x+5+font.width(before);
        g.fill(x+2,y+2,x+w-2,y+draftHeight+1,DuOsTheme.INK);
        g.drawString(font,before,x+5,lineY,DuOsTheme.PAPER,false);
        g.fill(mark,lineY,mark+1,lineY+9,DuOsTheme.accent());
        if(text.isEmpty())g.drawString(font,"Message",mark+3,lineY,DuOsTheme.MUTED,false);
        else g.drawString(font,font.plainSubstrByWidth(after,room-font.width(before)),mark+2,lineY,DuOsTheme.PAPER,false);
    }
    @Override public boolean charTyped(char c,int mods){if(!searching)searchMode(true);return super.charTyped(c,mods);}
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(mx<x || mx>=x+w || my<y+draftHeight || my>=y+h){onClose();return true;}return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){if(dy!=0 && mx>=x && mx<x+w && my>=y && my<y+h)page(dy>0?-1:1);return true;}
    private void finish(String glyph){minecraft.setScreen(parent);choose.accept(glyph);}
    @Override public void onClose(){finish("");}
    @Override public boolean isPauseScreen(){return false;}
}
