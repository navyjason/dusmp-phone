package net.dusmp.phone;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Search all standard emoji or just the counts on this message. Only a visible page owns widgets. */
final class MessageReactionPicker extends Screen implements PhoneWindow.Surface {
    private final PhoneScreen parent;
    private final String id;
    private final List<Button> tiles=new ArrayList<>();
    private Map<String,MessageReactions.Value> counts;
    private JsonElement observed;
    private List<StandardEmoji.Glyph> matches=List.of();
    private Button previous,next,all,used;
    private EditBox search;
    private int x,y,w,h,cols,rows,offset,ticks;
    private boolean onMessage;
    private String query="";

    MessageReactionPicker(PhoneScreen parent,JsonObject row,boolean onMessage){
        super(Component.literal("Message reactions"));this.parent=parent;this.onMessage=onMessage;
        id=PhoneScreen.str(row,"id");counts=MessageReactions.values(row);observed=row.get("reactions");
    }
    PhoneScreen conversation(){return parent;}
    public boolean isHandsetWindow(){return parent.handset();}
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}

    @Override protected void init(){
        if(isHandsetWindow()){
            int pw=CallBanner.phoneWidth(width,height);
            x=PhoneWindow.x(width,pw)+5;y=CallBanner.contentY(height)+5;w=pw-10;h=CallBanner.contentHeight(height)-22;
        }else{
            w=Math.min(306,width-8);h=Math.min(214,height-38);x=4;y=height-h-33;
        }
        cols=Math.max(1,(w-8)/24);rows=Math.max(1,(h-75)/20);
        control("Back","‹",x+3,y+1,19,15,this::onClose);
        search=addRenderableWidget(new EditBox(font,x+4,y+18,w-8,16,Component.literal("Search emoji")));
        search.setMaxLength(100);search.setHint(Component.literal("Search emoji"));search.setValue(query);
        search.setResponder(s->{query=s;offset=0;update();});setInitialFocus(search);
        int half=(w-9)/2;
        all=control("All emoji","All",x+4,y+37,half,15,()->scope(false));
        used=control("On this message","On message",x+5+half,y+37,w-9-half,15,()->scope(true));
        previous=control("Previous page","‹",x+4,y+h-18,23,16,()->page(-1));
        next=control("Next page","›",x+w-27,y+h-18,23,16,()->page(1));
        update();
    }
    private Button control(String label,String glyph,int bx,int by,int bw,int bh,Runnable action){
        var b=new Button(bx,by,bw,bh,Component.literal(label),button->action.run(),msg->msg.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
                boolean selected=this==all&&!onMessage || this==used&&onMessage,phone=isHandsetWindow();
                int bg=phone?DuOsTheme.SURFACE:0xff343230,ink=phone?DuOsTheme.PAPER:ChatHudStyle.TEXT;
                DuOsTheme.cut(g,getX(),getY(),getWidth(),getHeight(),2,isHoveredOrFocused()?(phone?DuOsTheme.RAISED:0xff4a4643):bg);
                if(selected)g.fill(getX()+2,getBottom()-2,getRight()-2,getBottom(),phone?DuOsTheme.accent():ChatHudStyle.accent());
                g.drawCenteredString(font,font.plainSubstrByWidth(glyph,getWidth()-3),getX()+getWidth()/2,getY()+(getHeight()-8)/2,
                    active?ink:phone?DuOsTheme.MUTED:ChatHudStyle.MUTED);
            }
        };b.setTooltip(Tooltip.create(b.getMessage()));return addRenderableWidget(b);
    }
    private void scope(boolean selected){onMessage=selected;offset=0;update();setFocused(search);}
    private void update(){
        String term=query.strip().toLowerCase(Locale.ROOT);
        matches=StandardEmoji.all().stream().filter(g->(!onMessage || counts.containsKey(g.unicode())) && g.matches(term)).toList();
        offset=Math.clamp(offset,0,lastOffset());populate();
    }
    private int lastOffset(){return Math.max(0,(matches.size()-1)/(cols*rows)*(cols*rows));}
    private void page(int direction){offset=Math.clamp(offset+direction*cols*rows,0,lastOffset());populate();}
    private void populate(){
        if(tiles.contains(getFocused()))setFocused(search);
        tiles.forEach(this::removeWidget);tiles.clear();
        for(int i=offset;i<Math.min(matches.size(),offset+cols*rows);i++){
            var value=MessageReactions.value(counts,matches.get(i));int slot=i-offset;
            int left=x+4+slot%cols*(w-8)/cols,right=x+4+(slot%cols+1)*(w-8)/cols;
            tiles.add(addRenderableWidget(MessageReactions.choice(value,left,y+55+slot/cols*20,right-left-1,19,isHandsetWindow(),()->{
                var row=parent.reactionRow(id);minecraft.setScreen(parent);if(row!=null)parent.react(row,value);
            })));
        }
        previous.active=offset>0;next.active=offset<lastOffset();
    }
    @Override public void tick(){
        parent.tick();
        if(++ticks%5!=0)return;
        var row=parent.reactionRow(id);
        if(row==null){onClose();return;}
        var state=row.get("reactions");
        if(!Objects.equals(state,observed)){observed=state;counts=MessageReactions.values(row);update();}
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        boolean phone=isHandsetWindow();
        if(phone)DuOsTheme.handset(g,x-5,y-5,w+10,h+22);
        else{parent.render(g,-1,-1,dt);g.fill(x,y,x+w,y+h,0xff292724);}
        g.drawCenteredString(font,"Reactions",x+w/2,y+5,phone?DuOsTheme.PAPER:ChatHudStyle.TEXT);
        if(matches.isEmpty())g.drawCenteredString(font,font.plainSubstrByWidth(onMessage&&query.isBlank()?"No reactions yet":"No matches",w-8),x+w/2,y+60,phone?DuOsTheme.MUTED:ChatHudStyle.MUTED);
        int pages=1+lastOffset()/(rows*cols);
        g.drawCenteredString(font,(offset/(cols*rows)+1)+" / "+pages,x+w/2,y+h-13,phone?DuOsTheme.MUTED:ChatHudStyle.MUTED);
        super.render(g,mx,my,dt);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(mx>=x && mx<x+w && my>=y && my<y+h && dy!=0){page(dy>0?-1:1);return true;}
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==GLFW.GLFW_KEY_ESCAPE){onClose();return true;}
        if(key==GLFW.GLFW_KEY_PAGE_DOWN || key==GLFW.GLFW_KEY_PAGE_UP){page(key==GLFW.GLFW_KEY_PAGE_UP?-1:1);return true;}
        if((key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER) && getFocused()==search && !tiles.isEmpty()){tiles.getFirst().onPress();return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
