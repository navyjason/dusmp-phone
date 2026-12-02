package net.dusmp.phone;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** A Minecraft file chooser. It does not initialize GTK, AWT or a native file dialog. */
final class StillImagePicker extends Screen {
    private final Screen parent;
    private final Media.Target target;
    private final Path home=Path.of(System.getProperty("user.home",".")).toAbsolutePath().normalize();
    private Path directory=home;
    private record Entry(Path path,boolean folder){}
    private record Listing(List<Entry> entries,boolean truncated){}
    private List<Entry> entries=List.of();
    private EditBox pathBox;
    private String input="",status="";
    private int first,visible,left,wide,version;
    private boolean started,busy;
    private boolean fromPhone(){return parent instanceof PhoneScreen || parent instanceof CameraScreen camera && !camera.physical();}

    StillImagePicker(Screen parent,Media.Target target){
        super(Component.literal("Import a still image"));this.parent=parent;this.target=target;
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public void removed(){version++;}
    private Button button(int x,int y,int w,String text,Runnable action){
        return addRenderableWidget(Button.builder(Component.literal(text),button->action.run()).bounds(x,y,w,18).build());
    }
    @Override protected void init(){
        int inset=fromPhone()?CallBanner.STATUS_HEIGHT+1:0;
        wide=Math.min(370,width-20);left=(width-wide)/2;visible=Math.max(1,(height-125-inset)/19);
        first=Math.clamp(first,0,Math.max(0,entries.size()-visible));
        pathBox=new EditBox(font,left,25+inset,wide,18,Component.literal("Image or folder path"));
        pathBox.setMaxLength(4096);pathBox.setHint(Component.literal("Image or folder path"));
        pathBox.setValue(input);pathBox.setResponder(value->input=value);addRenderableWidget(pathBox);
        int third=(wide-4)/3;
        button(left,47+inset,third,"Up",()->{if(directory.getParent()!=null)choose(directory.getParent());});
        button(left+third+2,47+inset,third,"Home",()->choose(home));
        button(left+2*(third+2),47+inset,wide-2*(third+2),"Pictures",()->choose(home.resolve("Pictures")));
        for(int i=first;i<Math.min(entries.size(),first+visible);i++){
            Entry item=entries.get(i);String full=item.path().getFileName().toString();
            String label=(item.folder()?"▸ ":"")+font.plainSubstrByWidth(full,wide-20);
            button(left,69+inset+(i-first)*19,wide,label,()->choose(item.path()))
                .setTooltip(Tooltip.create(Component.literal(full)));
        }
        int bottom=height-24;
        button(left,bottom,(wide-2)/2,"Cancel",this::onClose);
        button(left+(wide+2)/2,bottom,wide-(wide+2)/2,"Open",this::openInput);
        if(!started){started=true;choose(home);}
    }
    private void openInput(){
        try{
            String value=input.strip();
            if(value.equals("~"))choose(home);
            else if(value.startsWith("~/") || value.startsWith("~\\"))choose(home.resolve(value.substring(2)));
            else choose(directory.resolve(value));
        }catch(InvalidPathException ex){status="Invalid file path";}
    }
    private void choose(Path candidate){
        if(busy)return;
        var path=candidate.toAbsolutePath().normalize();busy=true;status="Opening…";int selection=++version;
        CompletableFuture.supplyAsync(()->{
            if(!Files.isDirectory(path)){
                if(!Files.isRegularFile(path))throw new java.io.UncheckedIOException(new IOException("Choose an existing file or folder"));
                return null;
            }
            var choices=new ArrayList<Entry>();boolean capped=false;
            try(var files=Files.newDirectoryStream(path)){
                int scanned=0;
                for(Path item:files){
                    if(++scanned>4096 || choices.size()>=512){capped=true;break;}
                    if(item.getFileName().toString().startsWith("."))continue;
                    boolean dir=Files.isDirectory(item);
                    if(dir || StillImages.supportedName(item))choices.add(new Entry(item,dir));
                }
            }catch(IOException ex){throw new java.io.UncheckedIOException(ex);}
            choices.sort(Comparator.comparing(Entry::folder).reversed().thenComparing(e->e.path().getFileName().toString(),String.CASE_INSENSITIVE_ORDER));
            return new Listing(choices,capped);
        }).whenComplete((list,error)->minecraft.execute(()->{
            if(selection!=version || minecraft.screen!=this)return;
            busy=false;
            if(error!=null){status="Cannot open this file or folder";return;}
            if(list==null){minecraft.setScreen(parent);Media.importFile(target,path);return;}
            directory=path;input=path.toString();entries=list.entries();first=0;
            status=list.truncated()?"More files available · type a path":entries.isEmpty()?"No images or folders":"Scroll to browse · drop an image or enter its path";
            rebuildWidgets();
        }));
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        if(dy!=0 && y>=66 && y<height-40){first=Math.clamp(first+(dy>0?-3:3),0,Math.max(0,entries.size()-visible));rebuildWidgets();return true;}
        return super.mouseScrolled(x,y,dx,dy);
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if((key==GLFW.GLFW_KEY_ENTER || key==GLFW.GLFW_KEY_KP_ENTER) && pathBox.isFocused()){openInput();return true;}
        return super.keyPressed(key,scan,mods);
    }
    @Override public void onFilesDrop(List<Path> paths){if(paths.size()==1)choose(paths.getFirst());}
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        super.render(g,mx,my,dt);
        if(fromPhone())DuOsTheme.statusBar(g,left,2,wide);
        g.drawCenteredString(font,title,width/2,9+(fromPhone()?CallBanner.STATUS_HEIGHT+1:0),0xffffff);
        g.drawCenteredString(font,font.plainSubstrByWidth(status,wide),width/2,height-38,0xc3cdd2);
    }
}
