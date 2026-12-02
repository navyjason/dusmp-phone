package net.dusmp.phone;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class MessageLinks extends Screen implements PhoneWindow.Surface {
    private int x,y,w,h;
    public boolean isHandsetWindow(){return PhoneWindow.handset(parent);}
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}
    private static final Pattern URL=Pattern.compile("https?://[^\\s<>]+",Pattern.CASE_INSENSITIVE);
    private final Screen parent;
    private final List<String> urls;
    private int first;
    private MessageLinks(Screen parent,List<String> urls){super(Component.literal("Open link"));this.parent=parent;this.urls=urls;}
    private record Span(int start,int end,String url){}
    private static List<Span> spans(String text){
        var matches=URL.matcher(text);var result=new ArrayList<Span>();
        while(matches.find()){
            String url=matches.group().replaceAll("[.,!?]+$","");
            while(url.endsWith(")") && url.chars().filter(c->c==')').count()>url.chars().filter(c->c=='(').count())url=url.substring(0,url.length()-1);
            try{
                if(URI.create(url).getHost()!=null)result.add(new Span(matches.start(),matches.start()+url.length(),url));
            }catch(IllegalArgumentException ignored){}
        }
        return result;
    }
    static List<String> find(String text){return spans(text).stream().map(Span::url).distinct().toList();}
    private static final java.util.regex.Pattern HASHTAG=java.util.regex.Pattern.compile("#[\\p{L}\\p{N}_]+");
    private static Component plain(String text,boolean hashtags){
        if(!hashtags)return Component.literal(text);
        var result=Component.empty();var parts=HASHTAG.matcher(text);int start=0;
        while(parts.find()){
            String tag=parts.group();result.append(text.substring(start,parts.start()));
            result.append(Component.literal(tag).withStyle(s->s.withColor(0x9dcdec).withUnderlined(true).withInsertion(tag)));
            start=parts.end();
        }
        return result.append(text.substring(start));
    }
    static Component styled(String text){return styled(text,false);}
    static Component styled(String text,boolean hashtags){
        var content=Component.empty();int offset=0;
        for(var link:spans(text)){
            content.append(plain(text.substring(offset,link.start()),hashtags));
            content.append(Component.literal(link.url()).withStyle(style->style.withColor(0x9dcdec).withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.OPEN_URL,link.url()))));
            offset=link.end();
        }
        return content.append(plain(text.substring(offset),hashtags));
    }
    static boolean click(Screen parent,net.minecraft.util.FormattedCharSequence line,int at){
        var font=Minecraft.getInstance().font;
        if(parent==null || at<0 || at>=font.width(line))return false;
        var style=font.getSplitter().componentStyleAtWidth(line,at);
        return style!=null && style.getClickEvent()!=null && parent.handleComponentClicked(style);
    }
    static void open(Screen parent,String message){
        var urls=find(message);
        if(urls.size()==1)ConfirmLinkScreen.confirmLinkNow(parent,urls.getFirst());
        else if(urls.size()>1)Minecraft.getInstance().setScreen(new MessageLinks(parent,urls));
    }
    protected void init(){
        boolean phone=isHandsetWindow();
        w=phone?CallBanner.phoneWidth(width,height):Math.min(340,width-20);
        h=phone?CallBanner.contentHeight(height):height;
        x=phone?PhoneWindow.x(width,w):(width-w)/2;y=phone?CallBanner.contentY(height):0;
        int left=x+(phone?8:0),wide=w-(phone?16:0),top=y+32,count=Math.max(1,(h-(phone?85:64))/22);
        for(int i=first;i<Math.min(urls.size(),first+count);i++){
            String url=urls.get(i);var text=Component.literal(url);
            var choice=control(left,top,wide,font.plainSubstrByWidth(url,wide-10),()->ConfirmLinkScreen.confirmLinkNow(this,url));
            choice.setTooltip(Tooltip.create(text));top+=22;
        }
        int bottom=y+h-(phone?42:25);
        int third=(wide-4)/3;
        control(left,bottom,third,"Back",this::onClose);
        if(first>0)control(left+third+2,bottom,third,"Previous",()->{first=Math.max(0,first-count);rebuildWidgets();});
        if(first+count<urls.size())control(left+2*(third+2),bottom,third,"Next",()->{first+=count;rebuildWidgets();});
    }
    private Button control(int left,int upper,int wide,String label,Runnable action){
        return addRenderableWidget(isHandsetWindow()?new DuOsButton(left,upper,wide,20,label,DuOsButton.Style.NORMAL,action):
                Button.builder(Component.literal(label),b->action.run()).bounds(left,upper,wide,20).build());
    }
    public void renderBackground(net.minecraft.client.gui.GuiGraphics g,int mx,int my,float dt){
        if(!isHandsetWindow())super.renderBackground(g,mx,my,dt);
    }
    public void render(net.minecraft.client.gui.GuiGraphics g,int mx,int my,float dt){
        if(isHandsetWindow()){
            DuOsTheme.handset(g,x,y,w,h);
            DuOsTheme.title(g,x,y,w,"Open link",AppTile.App.MESSAGES,false);
            super.render(g,mx,my,dt);
        }else{super.render(g,mx,my,dt);g.drawCenteredString(font,title,width/2,13,0xffffff);}
    }
    public void onClose(){minecraft.setScreen(parent);}
    public boolean isPauseScreen(){return false;}
}
