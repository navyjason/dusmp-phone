package net.dusmp.phone;

import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class TonePicker extends Screen implements PhoneWindow.Surface {
    public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}

    private final PhoneScreen parent;
    private int x,y,w,h,top,step;
    private String status="";
    TonePicker(PhoneScreen parent){super(Component.literal("Ringtones"));this.parent=parent;}
    @Override protected void init(){
        h=CallBanner.contentHeight(height);w=CallBanner.phoneWidth(width,height);x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        top=34;step=Math.clamp((h-73)/4,18,40);
        addRenderableWidget(new DuOsButton(x+7,y+8,17,17,"Back",DuOsButton.Style.BACK,this::onClose));
        addRenderableWidget(new DuOsButton(x+w/2-12,y+h-16,24,12,"Home",DuOsButton.Style.HOME,()->Handset.open("Home")));
        var current=PhoneSounds.selected();
        boolean imported=PhoneSounds.hasImport();
        int column=(w-14)/2,side=Math.min(step-3,column-20),tiny=Math.min(16,side-3);
        int start=x+(w-2*column)/2;
        for(int i=0;i<PhoneSounds.TONES.size();i++){
            var tone=PhoneSounds.TONES.get(i);boolean selected=tone.equals(current);
            int left=start+(i%2)*column+(column-side-tiny-3)/2,row=y+top+(i/2)*step;
            if(tone.id().equals("imported") && !imported){
                importTile(x+(w-side)/2,row,side);
                continue;
            }
            addRenderableWidget(new SettingTile(left,row,side,(selected?"✓ ":"")+tone.label(),SettingTile.tone(tone.id()),selected,false,()->{
                PhoneSounds.select(tone);PhoneSounds.preview(tone);status="";rebuildWidgets();
            }));
            addRenderableWidget(new SettingTile(left+side+2,row+(side-tiny)/2,tiny,"Preview "+tone.label(),SettingTile.Icon.PLAY,false,false,()->PhoneSounds.preview(tone)));
            if(tone.id().equals("imported"))importTile(left+column,row,side);
        }
    }
    private void importTile(int left,int upper,int side){
        var button=new SettingTile(left,upper,side,"Import ringtone",SettingTile.Icon.IMPORT,false,false,this::chooseFile);
        button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Import or drop an OGG or WAV file (up to 20 seconds, 8 MiB)")));
        addRenderableWidget(button);
    }
    private void chooseFile(){
        try(var stack=org.lwjgl.system.MemoryStack.stackPush()){
            var patterns=stack.mallocPointer(2).put(stack.UTF8("*.ogg")).put(stack.UTF8("*.wav")).flip();
            String file=org.lwjgl.util.tinyfd.TinyFileDialogs.tinyfd_openFileDialog("Choose a ringtone","",patterns,"OGG / WAV",false);
            if(file!=null)onFilesDrop(List.of(Path.of(file)));
        }
    }
    @Override public void onFilesDrop(List<Path> files){
        if(files.size()!=1){status="Drop one ringtone file";return;}
        status="Importing…";
        PhoneSounds.importTone(files.getFirst(),result->{
            status=result;
            if(minecraft!=null && minecraft.screen==this)rebuildWidgets();
        });
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        DuOsTheme.handset(g,x,y,w,h);
        DuOsTheme.title(g,x,y,w,"Ringtones",AppTile.App.VOICE,false);
        String hint=status.isEmpty()?PhoneSounds.selected().label():status;
        g.drawString(font,font.plainSubstrByWidth(hint,w-18),x+9,y+h-24,DuOsTheme.MUTED,false);
        super.render(g,mx,my,dt);
    }
    @Override public void removed(){PhoneSounds.stop();}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public boolean isPauseScreen(){return false;}
}
