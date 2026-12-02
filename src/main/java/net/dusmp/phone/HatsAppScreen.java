package net.dusmp.phone;

import java.util.ArrayList;
import java.util.List;
import me.guivnf.mods.hats.client.DuOsHats;
import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.client.compat.EpicFightCompat;
import me.guivnf.mods.hats.client.gui.ClientFavourites;
import me.guivnf.mods.hats.client.gui.HatPreviewRenderer;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.hat.HatRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** DuOS collection, fitting room and launcher ammunition selection. */
public final class HatsAppScreen extends Screen implements PhoneWindow.Surface {
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;if(collection!=null)collection.shift(dx,dy);}

    private enum Page { COLLECTION, DETAIL, COLOUR, ACCESSORIES, TOOLS }
    private final Screen parent;
    private final boolean launcher;
    private Page page=Page.COLLECTION;
    private HatsCollection.Sort sort=HatsCollection.Sort.NAME;
    private List<HatPart> available=List.of(), filtered=List.of(), inventory=List.of();
    private final List<HatCard> cards=new ArrayList<>();
    private final PhoneScroll hatScroll=new PhoneScroll();
    private PhoneViewport<HatCard> collection;
    private HatPart draft, worn;
    private Boolean pendingWear;
    private long ackDeadline;
    private boolean wasCreative;
    private int knownModels=-1, ticks, partsPage, x,y,w,h, top, tileW,tileH;
    private String query="", status="";
    private float rotation,tilt=-8;
    private boolean turning;
    private EditBox search;
    private DuOsButton previous,next;

    private HatsAppScreen(Screen parent,boolean launcher){
        super(Component.literal(launcher?"Hats · Launcher":"Hats"));
        this.parent=parent;this.launcher=launcher;
    }
    public static void open(){open(null);}
    static void open(Screen parent){Minecraft.getInstance().setScreen(new HatsAppScreen(parent,false));}
    public static void openLauncher(){Minecraft.getInstance().setScreen(new HatsAppScreen(null,true));}

    @Override protected void init(){
        h=CallBanner.contentHeight(height);
        w=CallBanner.phoneWidth(width,height);
        x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        reloadCatalog();
        controls();
    }
    private void reloadCatalog(){
        inventory=List.copyOf(ClientHatCache.getLocalInventory());
        knownModels=HatRegistry.hatCount();wasCreative=HatsCollection.creative();
        available=HatsCollection.available(launcher);worn=HatsCollection.equipped();
        filtered=HatsCollection.filter(available,query,sort);
        if(draft!=null){
            var owned=available.stream().filter(p->p.getRegistryKey().equals(draft.getRegistryKey())).findFirst().orElse(null);
            if(owned==null){draft=null;pendingWear=null;page=Page.COLLECTION;}
            else{
                var allowed=HatsCollection.preview(owned).accessories;
                draft.accessories.removeIf(old->allowed.stream().noneMatch(p->p.name.equals(old.name)));
                for(var addition:allowed)if(!draft.hasAccessory(addition.name))draft.accessories.add(addition);
            }
        }
    }
    @Override public void tick(){
        if(++ticks%5!=0)return;
        if(knownModels!=HatRegistry.hatCount() || wasCreative!=HatsCollection.creative() ||
                !inventory.equals(ClientHatCache.getLocalInventory())){
            reloadCatalog();controls();
        }
        HatPart current=HatsCollection.equipped();
        boolean changed=current!=worn;
        worn=current;
        if(pendingWear!=null){
            boolean ok=pendingWear?HatsCollection.matches(draft,current):current==null;
            if(ok || System.nanoTime()>=ackDeadline){
                pendingWear=null;status=ok?"":"No update from server";changed=true;
            }
        }
        if(changed && page!=Page.COLLECTION)controls();
    }
    private void nav(Page destination){
        page=destination;status="";turning=false;controls();
    }
    private DuOsButton button(int left,int dy,int width,String label,DuOsButton.Style style,Runnable action){
        return addRenderableWidget(new DuOsButton(x+left,y+dy,width,17,label,style,action));
    }
    private void pair(int dy,String left,Runnable first,String right,Runnable second){
        int half=(w-23)/2;
        button(10,dy,half,left,DuOsButton.Style.NORMAL,first);
        button(13+half,dy,w-23-half,right,DuOsButton.Style.NORMAL,second);
    }
    private void controls(){
        boolean focused=search!=null && search.isFocused();
        int cursor=search==null?0:search.getCursorPosition();
        clearWidgets();cards.clear();collection=null;search=null;previous=null;next=null;
        addRenderableWidget(new DuOsButton(x+7,y+8,19,17,"Back",DuOsButton.Style.BACK,this::onClose));
        addRenderableWidget(new DuOsButton(x+w/2-12,y+h-16,24,12,"Home",DuOsButton.Style.HOME,()->Handset.open("Home")));
        switch(page){
            case COLLECTION -> {
                search=addRenderableWidget(new EditBox(font,x+11,y+34,w-81,16,Component.literal("Search hats")));
                search.setMaxLength(80);search.setValue(query);search.setHint(Component.literal("Search hats"));
                search.setResponder(value->{query=value;hatScroll.reset();filtered=HatsCollection.filter(available,query,sort);refreshCards();});
                if(focused){setFocused(search);search.setCursorPosition(Math.min(query.length(),cursor));}
                button(w-66,33,56,sort.label,DuOsButton.Style.QUIET,()->{
                    var orders=HatsCollection.Sort.values();sort=orders[(sort.ordinal()+1)%orders.length];
                    filtered=HatsCollection.filter(available,query,sort);hatScroll.reset();controls();
                }).setTooltip(Tooltip.create(Component.literal("Sort hats")));
                top=54;
                int room=h-top-68;
                int rows=Math.clamp(room/51,1,3);
                tileW=(w-23)/2;tileH=Math.max(22,(room-3*(rows-1))/rows);
                previous=button(10,h-64,28,"‹",DuOsButton.Style.QUIET,()->step(-1));
                next=button(w-38,h-64,28,"›",DuOsButton.Style.QUIET,()->step(1));
                previous.setTooltip(Tooltip.create(Component.literal("Previous page")));
                next.setTooltip(Tooltip.create(Component.literal("Next page")));
                if(launcher)button(10,h-42,w-20,"Random hat",DuOsButton.Style.PRIMARY,()->chooseAmmo(null));
                else pair(h-42,"Trade",()->HatTradeScreens.open(this),"Tools",()->nav(Page.TOOLS));
                refreshCards();
            }
            case DETAIL -> {
                if(launcher){
                    button(10,h-42,w-20,"Use in launcher",DuOsButton.Style.PRIMARY,()->chooseAmmo(draft.name));
                }else{
                    int half=(w-23)/2;
                    boolean equipped=HatsCollection.matches(draft,worn);
                    String equipLabel=pendingWear!=null?"Updating…":equipped?"Take off":"Equip";
                    button(10,h-64,half,equipLabel,DuOsButton.Style.PRIMARY,()->wear(!equipped)).active=pendingWear==null;
                    button(13+half,h-64,w-23-half,ClientFavourites.isFavourite(draft.name)?"Unfavourite":"Favourite",
                            DuOsButton.Style.NORMAL,()->{ClientFavourites.toggle(draft.name);filtered=HatsCollection.filter(available,query,sort);controls();});
                    button(10,h-42,half,"Colour",DuOsButton.Style.NORMAL,()->nav(Page.COLOUR));
                    button(13+half,h-42,w-23-half,"Accessories",DuOsButton.Style.NORMAL,()->{partsPage=0;nav(Page.ACCESSORIES);}).active=!draft.accessories.isEmpty();
                }
            }
            case COLOUR -> colourControls();
            case ACCESSORIES -> accessoryControls();
            case TOOLS -> {
                button(10,39,w-20,"Placement",DuOsButton.Style.NORMAL,()->HatPlacementEditor.open(this));
                button(10,62,w-20,"Launcher",DuOsButton.Style.NORMAL,()->minecraft.setScreen(new HatsAppScreen(this,true)));
                button(10,85,w-20,"Take off hat",DuOsButton.Style.NORMAL,()->wear(false)).active=worn!=null && pendingWear==null;
            }
        }
    }
    private void refreshCards(){
        for(var card:cards)removeWidget(card);
        cards.clear();
        var cells=new PhoneViewport.Cell[filtered.size()];
        for(int i=0;i<cells.length;i++)cells[i]=new PhoneViewport.Cell((i%2)*(tileW+3),i/2*(tileH+3),tileH);
        collection=new PhoneViewport<>(hatScroll,x+10,y+top,w-20,h-top-68,false,cells,
                i->new HatCard(0,0,tileW,tileH,filtered.get(i)),
                card->{cards.add(card);addWidget(card);},card->{cards.remove(card);removeWidget(card);});
        collection.position(System.nanoTime());
    }
    private void step(int direction){if(collection!=null)hatScroll.move(direction*(collection.height()+3));}
    private void chooseAmmo(String name){
        DuOsHats.selectLauncher(name);
        minecraft.setScreen(parent);
    }
    private void wear(boolean equip){
        pendingWear=equip;ackDeadline=System.nanoTime()+5_000_000_000L;status="";
        HatsCollection.wear(equip?draft:null);controls();
    }
    private void colourControls(){
        String[] channels={"Red","Green","Blue","Alpha","Hue","Saturation","Brightness"};
        int rowHeight=Math.clamp((h-87)/channels.length,12,21);
        int left=w/3+9;
        for(int i=0;i<channels.length;i++){
            addRenderableWidget(new ColourSlider(x+left,y+35+i*rowHeight,w-left-10,rowHeight-1,i,channels[i]));
        }
        pair(h-42,draft.enchanted?"Glint on":"Glint off",()->{draft.enchanted=!draft.enchanted;controls();},
                "Reset colour",()->{java.util.Arrays.fill(draft.colour,0);java.util.Arrays.fill(draft.hsb,0);controls();});
    }
    private void accessoryControls(){
        int count=Math.max(1,(h-100)/21);
        int pages=Math.max(1,(draft.accessories.size()+count-1)/count);
        partsPage=Math.clamp(partsPage,0,pages-1);
        for(int i=0;i<count && partsPage*count+i<draft.accessories.size();i++){
            var part=draft.accessories.get(partsPage*count+i);
            var control=button(w/3+9,36+i*21,w-w/3-19,(part.isShowing?"✓ ":"")+HatsCollection.name(part),part.isShowing?DuOsButton.Style.PRIMARY:DuOsButton.Style.NORMAL,
                    ()->{part.isShowing=!part.isShowing;controls();});
            String conflict=HatsCollection.conflicting(part,draft.accessories);
            control.active=conflict.isEmpty();
            control.setTooltip(Tooltip.create(Component.literal(control.active?HatsCollection.name(part):"Remove "+conflict+" first")));
        }
        if(pages>1){
            previous=button(10,h-62,28,"‹",DuOsButton.Style.QUIET,()->{partsPage--;controls();});
            next=button(w-38,h-62,28,"›",DuOsButton.Style.QUIET,()->{partsPage++;controls();});
            previous.active=partsPage>0;next.active=partsPage+1<pages;
        }
        button(10,h-42,w-20,"Done",DuOsButton.Style.PRIMARY,()->nav(Page.DETAIL));
    }
    @Override public void onClose(){
        switch(page){
            case COLLECTION -> minecraft.setScreen(parent);
            case DETAIL,TOOLS -> nav(Page.COLLECTION);
            case COLOUR,ACCESSORIES -> nav(Page.DETAIL);
        }
    }
    @Override public boolean isPauseScreen(){return false;}
    private boolean fittingRoom(){return page==Page.DETAIL || page==Page.COLOUR || page==Page.ACCESSORIES;}
    private int previewWidth(){return page==Page.DETAIL?w-20:w/3-4;}
    private int previewHeight(){return h-(page==Page.DETAIL?(launcher?83:105):104);}
    private boolean overPreview(double mx,double my){
        return fittingRoom() && mx>=x+10 && mx<x+10+previewWidth() && my>=y+34 && my<y+34+previewHeight();
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(button==0 && overPreview(mx,my)){turning=true;setFocused(null);return true;}
        return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseReleased(double mx,double my,int button){
        if(turning && button==0){turning=false;return true;}
        return super.mouseReleased(mx,my,button);
    }
    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy){
        if(turning && button==0){
            rotation=net.minecraft.util.Mth.wrapDegrees(rotation+(float)dx*1.6f);
            tilt=Math.clamp(tilt+(float)dy*.8f,-65f,65f);return true;
        }
        return super.mouseDragged(mx,my,button,dx,dy);
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(fittingRoom() && !(getFocused() instanceof AbstractSliderButton)){
            switch(key){
                case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT -> rotation-=15;
                case org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT -> rotation+=15;
                case org.lwjgl.glfw.GLFW.GLFW_KEY_UP -> tilt=Math.max(-65,tilt-10);
                case org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN -> tilt=Math.min(65,tilt+10);
                default -> {return super.keyPressed(key,scan,mods);}
            }
            rotation=net.minecraft.util.Mth.wrapDegrees(rotation);return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(collection!=null && collection.contains(mx,my) && dy!=0){
            hatScroll.move(-dy*21);return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        DuOsTheme.handset(g,x,y,w,h);
        String heading=switch(page){
            case COLLECTION -> launcher?"Hat launcher":"Hats";
            case DETAIL -> HatsCollection.name(draft);
            case COLOUR -> "Colour";case ACCESSORIES -> "Accessories";case TOOLS -> "Hat tools";
        };
        DuOsTheme.title(g,x,y,w,heading,AppTile.App.HATS,false);
        if(page==Page.COLLECTION){
            if(filtered.isEmpty()){
                String empty=query.isBlank()?(launcher?"No launchable hats":"No hats collected"):"No matching hats";
                g.drawCenteredString(font,empty,x+w/2,y+top+16,DuOsTheme.MUTED);
            }
            int offset=hatScroll.step(System.nanoTime()),stride=tileH+3;
            int first=Math.min(filtered.size(),(offset+3)/stride*2+1);
            int last=Math.min(filtered.size(),((offset+collection.height()+stride-1)/stride)*2);
            String range=filtered.isEmpty()?"0 hats":first+"–"+last+" / "+filtered.size();
            previous.active=!hatScroll.atStart();next.active=!hatScroll.atEnd();
            g.drawCenteredString(font,range,x+w/2,y+h-59,DuOsTheme.MUTED);
        }else if(page==Page.DETAIL || page==Page.COLOUR || page==Page.ACCESSORIES){
            int left=x+10,upper=y+34;
            int wid=previewWidth(),high=previewHeight();
            DuOsTheme.cut(g,left,upper,wid,high,2,DuOsTheme.SURFACE);
            int floor=upper+high*4/5;
            g.fill(left+2,floor,left+wid-2,upper+high-3,DuOsTheme.RAISED);
            g.fill(left+2,floor,left+wid-2,floor+1,DuOsTheme.LINE);
            for(int dotX=left+9;dotX<left+wid-4;dotX+=12)
                for(int dotY=upper+9;dotY<floor-2;dotY+=12)g.fill(dotX,dotY,dotX+1,dotY+1,DuOsTheme.LINE);
            g.fill(left+3,upper+3,left+wid-3,upper+4,DuOsTheme.LINE);
            g.fill(left+3,upper+high-5,left+wid-3,upper+high-4,DuOsTheme.LINE);
            preview(g,draft,left,upper,wid,page==Page.DETAIL?high-14:high,rotation,tilt);
            if(page==Page.DETAIL){
                String hint="Drag or use arrow keys";
                int hintWidth=font.width(hint)+7;
                g.fill(left+3,upper+high-13,left+3+hintWidth,upper+high-2,0xd0182733);
                g.drawString(font,hint,left+6,upper+high-12,0xffeeeae1,false);
            }
        }
        if(!status.isEmpty())g.drawString(font,font.plainSubstrByWidth(status,w/2-24),x+10,y+h-14,0xffffdc9e,false);
        else if(launcher && page==Page.COLLECTION){
            String current=DuOsHats.selectedLauncher();
            g.drawString(font,font.plainSubstrByWidth("Next hat  "+(current==null?"Random":current),w-61),x+10,y+h-14,DuOsTheme.MUTED,false);
        }
        super.render(g,mx,my,dt);
        if(collection!=null)collection.render(g,mx,my,dt);
    }
    @Override public void setFocused(net.minecraft.client.gui.components.events.GuiEventListener target){
        super.setFocused(target);
        if(collection!=null && target!=null)collection.reveal(target);
    }
    private void preview(GuiGraphics g,HatPart hat,int left,int upper,int wid,int high,float yaw,float pitch){
        var player=minecraft.player;
        if(player==null || high<8)return;
        int scale=Math.max(7,Math.min(wid,high)*3/4);
        int foot=upper+high/2+(int)(scale*1.72f);
        var cloth=EpicFightCompat.captureClothState(player);
        try{HatPreviewRenderer.render(g,player,hat,left+wid/2,foot,scale,left+1,upper+1,left+wid-1,upper+high-1,yaw,pitch);}
        finally{EpicFightCompat.restoreClothState(player,cloth);}
    }
    private final class HatCard extends AbstractButton implements PhoneViewport.Clipped{
        private final HatPart hat;
        private int clipTop,clipBottom;
        @Override public void clipRows(int top,int bottom){clipTop=top;clipBottom=bottom;}
        @Override public boolean isMouseOver(double x,double y){return y>=clipTop && y<clipBottom && super.isMouseOver(x,y);}
        @Override protected boolean clicked(double x,double y){return y>=clipTop && y<clipBottom && super.clicked(x,y);}
        HatCard(int left,int upper,int wid,int high,HatPart hat){
            super(left,upper,wid,high,Component.literal(HatsCollection.name(hat)));this.hat=hat;
            var def=HatRegistry.get(hat.getRegistryKey());
            String rarity=def.getRarity().name().toLowerCase(java.util.Locale.ROOT);
            setTooltip(Tooltip.create(Component.literal(HatsCollection.name(hat)+" · "+rarity+(hat.count>1?" ×"+hat.count:""))));
        }
        @Override public void onPress(){
            draft=HatsCollection.preview(hat);rotation=0;tilt=-8;pendingWear=null;nav(Page.DETAIL);
        }
        @Override protected void updateWidgetNarration(NarrationElementOutput out){defaultButtonNarrationText(out);}
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){
            int left=getX(),upper=getY(),wid=getWidth(),high=getHeight();
            DuOsTheme.cut(g,left,upper,wid,high,2,isHoveredOrFocused()?DuOsTheme.MINT:DuOsTheme.LINE);
            DuOsTheme.cut(g,left+1,upper+1,wid-2,high-2,1,DuOsTheme.SURFACE);
            preview(g,hat,left+2,upper+2,wid-4,high-16,0,-8);
            if(ClientFavourites.isFavourite(hat.name))g.drawString(font,"★",left+3,upper+3,DuOsTheme.AMBER,false);
            if(worn!=null && worn.getRegistryKey().equals(hat.getRegistryKey()))g.drawString(font,"✓",left+wid-10,upper+3,DuOsTheme.MINT,false);
            String text=font.plainSubstrByWidth(getMessage().getString(),wid-6);
            g.drawString(font,text,left+4,upper+high-11,DuOsTheme.PAPER,false);
        }
    }
    private final class ColourSlider extends AbstractSliderButton{
        private final int channel;
        private final String label;
        ColourSlider(int left,int upper,int wid,int high,int channel,String label){
            super(left,upper,wid,high,Component.empty(),channel<4?draft.colour[channel]:(draft.hsb[channel-4]+1)/2d);
            this.channel=channel;this.label=label;updateMessage();
        }
        @Override protected void updateMessage(){
            float amount=channel<4?draft.colour[channel]:draft.hsb[channel-4];
            setMessage(Component.literal(label+" "+Math.round(amount*100)+"%"));
        }
        @Override protected void applyValue(){
            if(channel<4)draft.colour[channel]=(float)value;
            else draft.hsb[channel-4]=(float)(value*2-1);
        }
        @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
            int left=getX(),upper=getY(),wid=getWidth(),high=getHeight();
            DuOsTheme.cut(g,left,upper,wid,high,1,isHoveredOrFocused()?DuOsTheme.MINT:DuOsTheme.LINE);
            g.fill(left+1,upper+1,left+wid-1,upper+high-1,DuOsTheme.SURFACE);
            g.fill(left+1,upper+1,left+1+(int)((wid-2)*value),upper+high-1,DuOsTheme.mix(DuOsTheme.INK,DuOsTheme.accent(),39));
            g.drawString(font,font.plainSubstrByWidth(getMessage().getString(),wid-5),left+3,upper+(high-font.lineHeight)/2+1,DuOsTheme.PAPER,false);
        }
    }
}
