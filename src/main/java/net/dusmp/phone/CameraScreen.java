package net.dusmp.phone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.lwjgl.glfw.GLFW;
import static net.dusmp.phone.CameraChrome.Box;

/** Photos from both devices use the same service. The physical camera owns its complete review menu. */
final class CameraScreen extends Screen implements Media.Target, PhoneWindow.Surface {
    public boolean isHandsetWindow(){return !physical;}
    public boolean movable(){return false;}
    public void shiftPhone(int dx,int dy){body=body.shift(dx,dy);lcd=lcd.shift(dx,dy);if(imageArea!=null)imageArea=imageArea.shift(dx,dy);}

    private enum Page { LIVE, ALBUM, PHOTO, CROP, NAME, CAPTION }
    private final PhoneScreen phone;
    private final boolean physical;
    private final LandscapeFinder finder=new LandscapeFinder();
    private static java.lang.ref.WeakReference<net.minecraft.client.multiplayer.ClientLevel> lastLevel=new java.lang.ref.WeakReference<>(null);
    private static double lastPlayerFov=Double.NaN;
    private static net.minecraft.client.CameraType lastPerspective;
    private double playerFov;
    private boolean storyCamera;
    private Page page=Page.LIVE;
    private Box body,lcd,imageArea;
    private final PhoneThumbs thumbs=new PhoneThumbs();
    private record AlbumPage(int number,List<JsonObject> items){}
    private static final int SERVICE_PAGE=25;
    private final ArrayDeque<AlbumPage> albumPages=new ArrayDeque<>();
    private final List<Long> cursors=new ArrayList<>();
    private final PhoneScroll albumScroll=new PhoneScroll();
    private PhoneViewport<PhoneRow> albumViewport;
    private GalleryTool previous,next;
    private List<JsonObject> assets=List.of();
    private int columns,stride,terminalPage,generation,sourceW,sourceH,picW,picH,zoomStep=2;
    private int cropX,cropY,cropEndX,cropEndY;
    private boolean stickers,busy,capturing,priorHud,aiming,dragCrop;
    private final CameraShutter shutter=new CameraShutter();
    private final CameraAim freeLook=new CameraAim();
    private String status="",asset="",kind="",credit="",title="";
    private EditBox field;
    private ResourceLocation picture;
    private static final double[] ZOOMS={.5,.75,1,1.25,1.5,2,3,4};
    private CameraScreen(PhoneScreen phone){
        super(Component.literal(phone==null?"Digital camera":"Camera"));this.phone=phone;physical=phone==null;
        var mc=Minecraft.getInstance();
        playerFov=lastLevel.get()==mc.level && lastPerspective==mc.options.getCameraType()?lastPlayerFov:Double.NaN;
    }
    static void openPhone(PhoneScreen parent){Minecraft.getInstance().setScreen(new CameraScreen(parent));}
    static void openStories(PhoneScreen parent){
        var camera=new CameraScreen(parent);camera.storyCamera=true;Minecraft.getInstance().setScreen(camera);
    }
    static void openPhysical(){Minecraft.getInstance().setScreen(new CameraScreen(null));}
    boolean physical(){return physical;}
    Box landscapeGlass(){return body==null?LandscapeFinder.glass(width,height):body;}
    boolean live(){return page==Page.LIVE;}
    boolean capturesPointer(){return freeLook.active();}
    static void movement(net.neoforged.neoforge.client.event.MovementInputUpdateEvent event){
        var mc=Minecraft.getInstance();
        if(event.getEntity()==mc.player && mc.screen instanceof CameraScreen camera)camera.freeLook.move(mc,event.getInput());
    }
    static void adjustFov(ViewportEvent.ComputeFov event){
        if(!event.usedConfiguredFov())return;
        var mc=Minecraft.getInstance();double effective=event.getFOV();
        if(mc.screen instanceof CameraScreen screen){
            if(!screen.live())return;
            if(!Double.isFinite(screen.playerFov))screen.playerFov=effective;
            double base=screen.physical?effective:screen.playerFov;
            double zoom=ZOOMS[screen.zoomStep];
            event.setFOV(zoom==1?base:Math.toDegrees(2*Math.atan(Math.tan(Math.toRadians(base)/2)/zoom)));
        }else if(mc.level!=null){
            if(lastLevel.get()!=mc.level)lastLevel=new java.lang.ref.WeakReference<>(mc.level);
            lastPerspective=mc.options.getCameraType();lastPlayerFov=effective;
        }
    }
    @Override public void added(){
        var options=Minecraft.getInstance().options;priorHud=options.hideGui;options.hideGui=true;
    }
    @Override public void removed(){
        if(shutter.cancel())capturing=false;
        freeLook.stop(minecraft);finder.close();minecraft.options.hideGui=priorHud;generation++;thumbs.clear();release();aiming=false;busy=false;
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override protected void init(){
        if(!physical){
            body=LandscapeFinder.glass(width,height);
            int top=CallBanner.inset()+16;
            lcd=LandscapeFinder.fourByThree(new Box(body.x()+6,body.y()+top,
                Math.max(1,body.w()-phoneToolSize()*2-22),Math.max(1,body.h()-top-16)));
            controls();return;
        }
        int w=Math.min(width-14,406),h=Math.min(height-16,Math.min(258,w*7/10));
        body=new Box((width-w)/2,(height-h)/2,w,h);
        int roomW=w-Math.clamp(w/4,65,84)-26,roomH=h-51;
        lcd=LandscapeFinder.fourByThree(new Box(body.x()+12,body.y()+24,roomW,roomH));controls();
    }
    private void release(){
        if(picture!=null){minecraft.getTextureManager().release(picture);picture=null;}imageArea=null;
    }
    private void go(Page next){
        if(shutter.cancel())capturing=false;
        freeLook.stop(minecraft);generation++;busy=false;page=next;status="";aiming=false;dragCrop=false;field=null;
        if(next==Page.LIVE || next==Page.ALBUM)release();
        controls();
    }
    private static JsonObject params(String... pairs){
        var q=new JsonObject();for(int i=0;i<pairs.length;i+=2)q.addProperty(pairs[i],pairs[i+1]);return q;
    }
    private void call(String action,JsonObject q,Consumer<JsonObject> done){
        if(busy)return;
        busy=true;int version=generation;
        Handset.request(action,q,r->{
            if(minecraft.screen!=this || generation!=version)return;
            busy=false;if(r.has("error")){setStatus(PhoneScreen.str(r,"error"));return;}
            done.accept(r);
        });
    }
    @Override public void setStatus(String message){status=message;capturing=false;}
    void finishCapture(byte[] bytes){
        Handset.request("upload",params("type","photo","title","Camera photo","data",Base64.getEncoder().encodeToString(bytes)),r->{
            capturing=false;
            if(Minecraft.getInstance().screen!=this)return;
            if(r.has("error"))setStatus(PhoneScreen.str(r,"error"));
            else if(storyCamera){minecraft.setScreen(phone);phone.capturedStory(PhoneScreen.str(r,"asset"));}
            else if(page==Page.ALBUM)album(false);
            else setStatus("Photo saved");
        });
    }
    @Override public void upload(byte[] bytes,String type,String name){
        if(busy){setStatus("Camera busy");return;}
        capturing=false;status="Saving…";
        call("upload",params("type",type,"title",name,"data",Base64.getEncoder().encodeToString(bytes)),r->{
            if(page==Page.ALBUM)album(false);else setStatus("Photo saved");
        });
    }
    private void side(String text,int slot,boolean primary,Runnable action){
        int left=lcd.right()+11,right=body.right()-12;
        int interval=Math.min(24,(body.h()-40)/6);
        addRenderableWidget(CameraChrome.control(left,body.y()+24+slot*interval,Math.max(36,right-left),Math.min(18,interval-2),text,primary,action));
    }
    private GalleryTool albumTool(String label,int slot,boolean selected,Runnable action){
        return addRenderableWidget(new GalleryTool(lcd.x()+2+slot*20,lcd.y()+2,18,label,GalleryTool.Surface.CAMERA,selected,false,action));
    }
    private int phoneToolSize(){return Math.clamp((body.h()-CallBanner.inset()-16)/4,13,22);}
    private void cameraTool(String label,int left,int top,int size,Runnable action){
        var tool=new GalleryTool(left,top,size,label,GalleryTool.Surface.PHONE,false,false,action);
        tool.setHeight(size);addRenderableWidget(tool);
    }
    private void controls(){
        String oldText=field==null?"":field.getValue();clearWidgets();field=null;albumViewport=null;previous=null;next=null;
        int x=body.x(),y=body.y(),w=body.w();
        if(!physical){
            int s=phoneToolSize(),gap=s+3,left=body.right()-2*s-8,right=left+gap;
            int row=y+CallBanner.inset()+(body.h()-CallBanner.inset()-3*s-6)/2;
            addRenderableWidget(new DuOsButton(left,row,s,s,"Back",DuOsButton.Style.BACK,this::onClose));
            addRenderableWidget(CameraChrome.home(body,()->Handset.open("Home")));
            cameraTool("Gallery",right,row,s,this::phoneGallery);
            cameraTool("Shutter",left,row+gap,s,this::shoot);
            cameraTool("Player view",right,row+gap,s,()->zoomStep=2);
            cameraTool("Zoom out",left,row+2*gap,s,()->zoom(-1));cameraTool("Zoom in",right,row+2*gap,s,()->zoom(1));return;
        }
        switch(page){
            case LIVE -> {
                side("Shutter",0,true,this::shoot);side("Gallery",1,false,()->album(false));
                side("Zoom +",2,false,()->zoom(1));side("Zoom −",3,false,()->zoom(-1));
                side("Import",4,false,()->Media.pick(this));side("Close",5,false,this::onClose);
            }
            case ALBUM -> {
                tiles();
                albumTool("Photos",0,!stickers,()->album(false));albumTool("Stickers",1,stickers,()->album(true));
                previous=albumTool("Previous",2,false,()->moveAlbum(-albumViewport.height()));
                next=albumTool("Next",3,false,()->moveAlbum(albumViewport.height()));
                updateAlbumButtons();
                if(!stickers){
                    albumTool("Capture",4,false,()->go(Page.LIVE));
                    albumTool("Import",5,false,()->Media.pick(this));
                }
                side("Back",5,false,this::onClose);
            }
            case PHOTO -> {
                if(kind.equals("photo")){
                    albumTool("Print",0,true,()->call("print",params("asset",asset),r->setStatus("Printed · 1 paper")));
                    albumTool("Crop sticker",1,false,()->{if(picture!=null)go(Page.CROP);});
                    albumTool("Post",2,false,()->go(Page.CAPTION));
                }
                albumTool("Remove",kind.equals("photo")?3:0,false,()->call("unsave",params("asset",asset),r->album(stickers)));
                side("Back",5,false,this::onClose);
            }
            case CROP -> {side("Back",5,false,this::onClose);}
            case NAME,CAPTION -> {
                String hint=page==Page.NAME?"Sticker name":"Caption";
                field=new EditBox(font,lcd.x()+7,lcd.y()+lcd.h()/2,lcd.w()-14,16,Component.literal(hint));
                field.setMaxLength(page==Page.NAME?100:512);field.setValue(oldText);field.setHint(Component.literal(hint));
                addRenderableWidget(field);setInitialFocus(field);side("Confirm",0,true,this::submit);side("Back",5,false,this::onClose);
            }
        }
    }
    private void shoot(){if(!busy && !capturing && shutter.press()){capturing=true;status="Saving photo…";}}
    private void zoom(int dir){zoomStep=Math.clamp(zoomStep+dir,0,ZOOMS.length-1);}
    private void phoneGallery(){if(!capturing){minecraft.setScreen(phone);if(storyCamera)phone.storyGallery();else phone.cameraGallery();}}
    private void album(boolean useStickers){
        stickers=useStickers;assets=List.of();albumScroll.reset();albumPages.clear();cursors.clear();cursors.add(0L);
        terminalPage=Integer.MAX_VALUE;thumbs.clear();go(Page.ALBUM);loadPage(0,0);
    }
    private int firstAsset(){return albumPages.isEmpty()?0:albumPages.getFirst().number()*SERVICE_PAGE;}
    private void loadPage(int number,double distance){
        var q=new JsonObject();long before=cursors.get(number);if(before>0)q.addProperty("before",before);
        call(stickers?"stickers":"gallery",q,r->{
            var result=new ArrayList<JsonObject>();
            for(var item:r.getAsJsonArray("assets"))result.add(item.getAsJsonObject());
            if(result.size()<SERVICE_PAGE)terminalPage=result.isEmpty()?number-1:number;
            if(result.isEmpty()){updateAlbumButtons();return;}
            if(result.size()==SERVICE_PAGE && number+1==cursors.size())cursors.add(result.getLast().get("seq").getAsLong());
            int firstRow=firstAsset()/columns,offset=albumScroll.step(System.nanoTime());
            var chunk=new AlbumPage(number,result);
            if(!albumPages.isEmpty() && number<albumPages.getFirst().number()){
                albumPages.addFirst(chunk);if(albumPages.size()>3)albumPages.removeLast();
            }else{
                albumPages.addLast(chunk);if(albumPages.size()>3)albumPages.removeFirst();
            }
            assets=albumPages.stream().flatMap(part->part.items().stream()).toList();
            controls();
            // A 25-item service page can split a two- or three-column row. Anchor in absolute rows
            // so prepending/evicting a page keeps the same photographs under the pointer.
            albumScroll.snap(offset+(firstRow-firstAsset()/columns)*stride);
            albumScroll.move(distance);albumViewport.position(System.nanoTime());updateAlbumButtons();
        });
    }
    private boolean hasOlder(){return !albumPages.isEmpty() && albumPages.getLast().number()<terminalPage;}
    private void updateAlbumButtons(){
        if(previous==null || next==null)return;
        previous.active=!albumScroll.atStart() || firstAsset()>0;
        next.active=!albumScroll.atEnd() || hasOlder();
    }
    private void moveAlbum(double distance){
        if(busy || albumPages.isEmpty())return;
        if(distance>0 && albumScroll.atEnd() && hasOlder())loadPage(albumPages.getLast().number()+1,distance);
        else if(distance<0 && albumScroll.atStart() && firstAsset()>0)loadPage(albumPages.getFirst().number()-1,distance);
        else albumScroll.move(distance);
    }
    private void tiles(){
        columns=lcd.w()>=160?3:2;int rows=lcd.h()>=104?2:1;
        int wid=(lcd.w()-6-(columns-1)*3)/columns,high=(lcd.h()-25-(rows-1)*3)/rows;
        stride=high+3;int leading=firstAsset()%columns;
        var cells=new PhoneViewport.Cell[assets.size()];
        for(int i=0;i<cells.length;i++){
            int slot=leading+i;cells[i]=new PhoneViewport.Cell(slot%columns*(wid+3),slot/columns*stride,high);
        }
        albumViewport=addRenderableOnly(new PhoneViewport<PhoneRow>(albumScroll,lcd.x()+3,lcd.y()+22,lcd.w()-6,lcd.h()-25,false,cells,i->{
            var item=assets.get(i);
            return new DuOsEntry(0,0,wid,high,stickers?"Stickers":"Gallery",PhoneScreen.str(item,"title"),item,thumbs,()->review(item),GalleryTool.Surface.CAMERA);
        },this::addWidget,this::removeWidget));
        albumViewport.position(System.nanoTime());
    }
    private void review(JsonObject item){
        asset=PhoneScreen.str(item,"id");kind=PhoneScreen.str(item,"type");title=PhoneScreen.str(item,"title");credit=PhoneScreen.str(item,"creator");
        go(Page.PHOTO);var q=params("asset",asset);q.addProperty("display",true);
        int version=generation;
        call("open",q,r->PhotoTextures.decode(PhoneScreen.str(r,"data"),()->minecraft.screen==this && generation==version,image->{
            picW=image.getWidth();picH=image.getHeight();sourceW=r.get("width").getAsInt();sourceH=r.get("height").getAsInt();
            picture=minecraft.getTextureManager().register("camera_review",new DynamicTexture(image));credit=PhoneScreen.str(r,"creator");
        },()->setStatus("Could not display photo")));
    }
    private void submit(){
        if(field==null || busy)return;
        if(page==Page.CAPTION){
            call("post",params("asset",asset,"caption",field.getValue()),r->{go(Page.PHOTO);setStatus("Posted to Quack");});
        }else{
            if(field.getValue().isBlank()){setStatus("Give your sticker a name");return;}
            var q=params("asset",asset,"title",field.getValue().strip());
            var box=new JsonArray();box.add(Math.min(cropX,cropEndX));box.add(Math.min(cropY,cropEndY));
            box.add(Math.max(cropX,cropEndX));box.add(Math.max(cropY,cropEndY));q.add("box",box);
            call("crop",q,r->album(true));
        }
    }
    @Override public void tick(){
        if(freeLook.active() && (!minecraft.isWindowActive() ||
                GLFW.glfwGetMouseButton(minecraft.getWindow().getWindow(),GLFW.GLFW_MOUSE_BUTTON_RIGHT)!=GLFW.GLFW_PRESS))freeLook.stop(minecraft);
        if(minecraft.player==null || physical && !Handset.camera())minecraft.setScreen(null);
    }
    @Override public void onClose(){
        switch(page){
            case LIVE -> minecraft.setScreen(phone);
            case ALBUM -> go(Page.LIVE);
            case PHOTO -> go(Page.ALBUM);
            case CROP,NAME,CAPTION -> go(Page.PHOTO);
        }
    }
    @Override public void onFilesDrop(List<Path> paths){if(paths.size()==1 && (live() || page==Page.ALBUM))Media.importFile(this,paths.getFirst());}
    private void look(double dx,double dy){
        if(minecraft.player!=null)minecraft.player.turn(dx/ZOOMS[zoomStep],dy/ZOOMS[zoomStep]);
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        if(button==GLFW.GLFW_MOUSE_BUTTON_RIGHT && live() && lcd.contains(mx,my)){
            freeLook.start(minecraft,mx,my);return true;
        }
        if(button==GLFW.GLFW_MOUSE_BUTTON_LEFT && freeLook.active()){shoot();return true;}
        if(button==0 && live() && lcd.contains(mx,my)){aiming=true;return true;}
        if(button==0 && page==Page.CROP && imageArea!=null && imageArea.contains(mx,my)){
            cropX=cropEndX=coord(mx,imageArea.x(),imageArea.w(),sourceW);cropY=cropEndY=coord(my,imageArea.y(),imageArea.h(),sourceH);
            dragCrop=true;return true;
        }
        return super.mouseClicked(mx,my,button);
    }
    @Override public void mouseMoved(double mx,double my){
        if(freeLook.active())freeLook.turn(minecraft,mx,my,ZOOMS[zoomStep]);else super.mouseMoved(mx,my);
    }
    private static int coord(double val,int start,int pixels,int original){return (int)Math.round(Math.clamp((val-start)/pixels,0,1)*original);}
    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy){
        if(button==0 && aiming){look(dx*4,dy*4);return true;}
        if(button==0 && dragCrop){cropEndX=coord(mx,imageArea.x(),imageArea.w(),sourceW);cropEndY=coord(my,imageArea.y(),imageArea.h(),sourceH);return true;}
        return super.mouseDragged(mx,my,button,dx,dy);
    }
    @Override public boolean mouseReleased(double mx,double my,int button){
        if(button==GLFW.GLFW_MOUSE_BUTTON_RIGHT && freeLook.active()){freeLook.stop(minecraft);return true;}
        if(button==0 && aiming){aiming=false;return true;}
        if(button==0 && dragCrop){
            dragCrop=false;if(Math.abs(cropX-cropEndX)>1 && Math.abs(cropY-cropEndY)>1)go(Page.NAME);return true;
        }
        return super.mouseReleased(mx,my,button);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(dy!=0 && live() && (freeLook.active() || lcd.contains(mx,my))){zoom(dy>0?1:-1);return true;}
        if(dy!=0 && albumViewport!=null && albumViewport.contains(mx,my)){moveAlbum(-dy*21);return true;}
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(live()){
            if(freeLook.active() && freeLook.key(key,scan,true))return true;
            switch(key){
                case GLFW.GLFW_KEY_SPACE -> shoot();
                case GLFW.GLFW_KEY_LEFT -> look(-35,0);case GLFW.GLFW_KEY_RIGHT -> look(35,0);
                case GLFW.GLFW_KEY_UP -> look(0,-25);case GLFW.GLFW_KEY_DOWN -> look(0,25);
                case GLFW.GLFW_KEY_EQUAL,GLFW.GLFW_KEY_KP_ADD->zoom(1);case GLFW.GLFW_KEY_MINUS,GLFW.GLFW_KEY_KP_SUBTRACT->zoom(-1);
                default -> {return super.keyPressed(key,scan,mods);}
            }
            return true;
        }
        if(field!=null && (key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER)){submit();return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean keyReleased(int key,int scan,int mods){
        return freeLook.active() && freeLook.key(key,scan,false) || super.keyReleased(key,scan,mods);
    }
    @Override public void setFocused(net.minecraft.client.gui.components.events.GuiEventListener target){
        super.setFocused(target);
        if(albumViewport!=null && target!=null)albumViewport.reveal(target);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        long now=System.nanoTime();
        if(live()){
            var world=minecraft.getMainRenderTarget();
            Box target=LandscapeFinder.fourByThree(LandscapeFinder.pixels(lcd,width,height,world));
            Box source=physical?target:LandscapeFinder.fourByThree(new Box(0,0,world.width,world.height));
            if(shutter.frame(now)){g.flush();Media.shutter(this,source);}
            if(!physical){g.flush();finder.draw(world,source,target);}
        }
        if(physical)CameraChrome.surround(g,new Box(0,0,width,height),lcd,0x9c131b20);
        CameraChrome.frame(g,body,lcd,physical);
        if(physical){
            g.drawString(font,"CAMERA",body.x()+32,body.y()+6,CameraChrome.TEXT,false);
        }else{
            DuOsTheme.icon(g,AppTile.App.CAMERA,body.x()+6,body.y()+CallBanner.inset()+2,11);
            g.drawString(font,"Camera",body.x()+21,body.y()+CallBanner.inset()+4,DuOsTheme.PAPER,false);
        }
        if(live()){
            viewfinder(g);int flash=shutter.alpha(now);
            if(flash>0)g.fill(lcd.x(),lcd.y(),lcd.right(),lcd.bottom(),flash<<24|0x00ffffff);
        }
        else{
            g.fill(lcd.x(),lcd.y(),lcd.right(),lcd.bottom(),CameraChrome.LCD);
            if(page==Page.PHOTO || page==Page.CROP)picture(g);
            else if(page==Page.NAME || page==Page.CAPTION)g.drawString(font,page==Page.NAME?"Sticker name":"Quack caption",lcd.x()+7,lcd.y()+lcd.h()/2-15,CameraChrome.TEXT,false);
            else if(!busy && assets.isEmpty())g.drawCenteredString(font,stickers?"No saved stickers":"No photos yet",lcd.x()+lcd.w()/2,lcd.y()+lcd.h()/2,CameraChrome.DIM);
        }
        int labelX=body.x()+12,labelY=body.bottom()-(physical?15:32);
        String label=!status.isEmpty()?status:physical?(live()?"Paper  "+minecraft.player.getInventory().countItem(Items.PAPER):
                page==Page.PHOTO?credit.isBlank()?(stickers?title:""):"By "+credit:page==Page.CROP?"Drag over the photo":page==Page.ALBUM?(stickers?"Stickers":"Photos"):""):
                zoomStep==2?"1× · Player view":ZOOMS[zoomStep]+"×";
        int max=physical?body.w()-24:body.w()-16;
        label=font.plainSubstrByWidth(label,max);if(!physical){labelX=body.x()+7;labelY=body.bottom()-12;}
        g.drawString(font,label,labelX,labelY,physical?CameraChrome.LIT:DuOsTheme.MINT,false);
        if(albumViewport!=null)updateAlbumButtons();
        super.render(g,freeLook.active()?-1:mx,freeLook.active()?-1:my,dt);
    }
    private void viewfinder(GuiGraphics g){
        CameraChrome.brackets(g,new Box(lcd.x()+4,lcd.y()+4,lcd.w()-8,lcd.h()-8),Math.min(12,lcd.h()/7),0xffeef5ed);
        CameraChrome.brackets(g,new Box(lcd.x()+lcd.w()/2-12,lcd.y()+lcd.h()/2-9,24,18),4,0xffeff8e8);
        int zx=lcd.right()-7,zy=lcd.y()+lcd.h()/3;
        for(int i=0;i<ZOOMS.length;i++)g.fill(zx-3,zy+i*4,zx,zy+i*4+1,0xafffffff);
        int current=zy+(ZOOMS.length-1-zoomStep)*4;g.fill(zx-6,current,zx+1,current+2,0xffe6f4ce);
        if(physical){
            String date=LocalDate.now().toString().replace('-','/');g.drawString(font,date,lcd.x()+7,lcd.bottom()-13,0xfff0f3e7,true);
            String zoom=ZOOMS[zoomStep]+"×";g.drawString(font,zoom,lcd.right()-font.width(zoom)-7,lcd.bottom()-13,0xfff0f3e7,true);
        }
        if(freeLook.active() || lcd.contains(minecraft.mouseHandler.xpos()*width/minecraft.getWindow().getScreenWidth(),
                minecraft.mouseHandler.ypos()*height/minecraft.getWindow().getScreenHeight())){
            String hint=freeLook.active()?"Left-click to take photo":"Hold right mouse to aim";
            if(font.width(hint)<lcd.w()-12)g.drawString(font,hint,lcd.x()+7,lcd.y()+7,0xffe6f4ce,true);
        }
    }
    private void picture(GuiGraphics g){
        if(picture==null)return;
        int toolbarHeight=page==Page.PHOTO?21:0;
        double scale=Math.min(lcd.w()/(double)picW,(lcd.h()-toolbarHeight)/(double)picH);
        int wid=Math.max(1,(int)(picW*scale)),high=Math.max(1,(int)(picH*scale));
        imageArea=new Box(lcd.x()+(lcd.w()-wid)/2,lcd.y()+toolbarHeight+(lcd.h()-toolbarHeight-high)/2,wid,high);
        g.blit(picture,imageArea.x(),imageArea.y(),wid,high,0,0,picW,picH,picW,picH);
        if(dragCrop){
            int left=imageArea.x()+Math.min(cropX,cropEndX)*wid/sourceW,top=imageArea.y()+Math.min(cropY,cropEndY)*high/sourceH;
            g.renderOutline(left,top,Math.abs(cropEndX-cropX)*wid/sourceW,Math.abs(cropEndY-cropY)*high/sourceH,0xffffce80);
        }
    }
}
