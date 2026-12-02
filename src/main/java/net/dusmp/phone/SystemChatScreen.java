package net.dusmp.phone;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Style;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import org.lwjgl.glfw.GLFW;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.util.FormattedCharSequence;
import net.dusmp.phone.mixin.ChatHistoryView;
import net.minecraft.client.GuiMessage;

final class SystemChatScreen extends Screen {
    private List<GuiMessage> previous=List.of();
    private final String returnTab;
    private String command;
    private EditBox input;
    private SlateCommandBar commands;
    private int x,y,w,h,offset;
    private List<FormattedCharSequence> lines=List.of();
    private static List<GuiMessage> history(){return ((ChatHistoryView)Handset.mc.gui.getChat()).dusmpPhone$history();}
    static boolean contains(String text){return history().stream().map(GuiMessage::content).anyMatch(m->accepts(m,false) && m.getString().contains(text));}
    SystemChatScreen(String returnTab){this(returnTab,"");}
    SystemChatScreen(String returnTab,String initial){super(Component.literal("System"));this.returnTab=returnTab;command=initial;}
    static boolean accepts(Component message,boolean overlay){
        return !overlay && !PassiveChat.network(message) && !PassiveChat.control(message)
                && !(message.getContents() instanceof TranslatableContents t && (t.getKey().equals("chat.type.text") || t.getKey().equals("chat.type.emote")))
                && !message.getString().isBlank();
    }
    protected void init(){
        w=ChatHudStyle.width(width);h=ChatHudStyle.height(height);x=1;y=height-h-1;
        ChatHudStyle.tabs(this::addRenderableWidget,height,"system",()->PhoneScreen.chat("global"),()->{},
            ()->PhoneScreen.chat("team"),()->{input.setValue("/");setFocused(input);});
        input=addRenderableWidget(new EditBox(font,7,height-12,width-14,11,Component.literal("Command")));
        input.setBordered(false);input.setMaxLength(256);input.setValue(command);input.setHint(Component.literal("/  Commands"));
        commands=new SlateCommandBar(this,input);
        input.setResponder(s->{command=s;commands.changed();});commands.changed();setFocused(input);
        previous=List.of();
    }
    private void layout(){
        var nativeHistory=history();if(previous.equals(nativeHistory))return;
        var result=new ArrayList<FormattedCharSequence>();
        for(var entry:nativeHistory.reversed())if(entry.signature()==null && accepts(entry.content(),false))result.addAll(font.split(entry.content(),Math.max(1,w-9)));
        lines=result;previous=List.copyOf(nativeHistory);offset=Math.min(offset,Math.max(0,lines.size()-visible()));
    }
    private int visible(){return Math.max(1,(h-42)/font.lineHeight);}
    private int first(){return Math.max(0,lines.size()-visible()-offset);}
    public void renderBackground(GuiGraphics g,int mx,int my,float delta){}
    private int count(){return Math.min(visible(),lines.size()-first());}
    private int textTop(){return y+h-39-count()*font.lineHeight;}
    private Style styleAt(double mx,double my){
        if(mx<x+4 || mx>=x+w-3 || my<textTop() || my>=y+h-39)return null;
        int line=first()+(int)(my-textTop())/font.lineHeight;
        return line>=lines.size()?null:NativeChatRow.at(font,lines.get(line),(int)Math.floor(mx-x-4));
    }
    public void render(GuiGraphics g,int mx,int my,float delta){
        layout();int count=count(),top=textTop(),first=first();
        ChatHudStyle.hud(g,x,y+h-37,w,count==0?0:count*font.lineHeight+5,width,height);
        for(int i=0;i<count;i++)g.drawString(font,lines.get(i+first),x+4,top+i*font.lineHeight,ChatHudStyle.TEXT,false);
        super.render(g,mx,my,delta);
        var style=styleAt(mx,my);
        if(style!=null && style.getHoverEvent()!=null)g.renderComponentHoverEffect(font,style,mx,my);
        if(command.startsWith("/"))commands.suggestions.render(g,mx,my);
    }
    public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(command.startsWith("/") && commands.suggestions.mouseScrolled(dy))return true;
        layout();offset=Math.clamp(offset+(int)Math.signum(dy)*3,0,Math.max(0,lines.size()-visible()));return true;
    }
    public boolean mouseClicked(double mx,double my,int button){
        layout();
        if(command.startsWith("/") && commands.suggestions.mouseClicked(mx,my,button))return true;
        if(button==0 && handleComponentClicked(styleAt(mx,my)))return true;
        return super.mouseClicked(mx,my,button);
    }
    public boolean keyPressed(int key,int scan,int mods){
        if(commands.key(key,scan,mods))return true;
        if(key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER){
            if(command.startsWith("/")){commands.execute();input.setValue("");}return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override protected void insertText(String text,boolean overwrite){if(overwrite)input.setValue(text);else input.insertText(text);setFocused(input);}
    public void onClose(){PhoneScreen.chat(returnTab);}
    public boolean isPauseScreen(){return false;}
}
