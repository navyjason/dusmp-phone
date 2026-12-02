package net.dusmp.phone;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import java.util.function.Consumer;

/** Chat is anchored to the viewport. The same compact controls also fit in a handset conversation. */
final class ChatHudStyle {
    static final int TEXT=0xffefede7, MUTED=0xffaaa9ae;
    private static long refreshed;
    private static int accent=0xff9b86e0,radius=3,opacity=0xbc;
    private static boolean slate=net.neoforged.fml.ModList.get().isLoaded("slate");
    static int accent(){
        long now=System.nanoTime();
        if(slate && now-refreshed>600_000_000L){
            refreshed=now;
            try{
                Class<?> theme=Class.forName("dev.fallingcloud.slate.core.theme.Theme");Object current=theme.getMethod("current").invoke(null);
                accent=0xff000000|((Integer)theme.getMethod("accent").invoke(current)&0xffffff);
                radius=Math.clamp((Integer)theme.getMethod("radius").invoke(current),0,6);
                opacity=(Boolean)theme.getMethod("translucentPanels").invoke(current)?0xbc:0xef;
            }catch(ReflectiveOperationException | LinkageError unavailable){slate=false;}
        }
        return accent;
    }
    static int width(int screen){return Math.min(328,screen-4);}
    static int height(int screen){return Math.min(218,screen-6);}

    static void panel(GuiGraphics g,int x,int y,int w,int h){
        if(w<=2 || h<=2)return;
        accent();int r=Math.min(radius,Math.min(w/2,h/2)),glass=opacity<<24|0x222128;
        g.fill(x,y+r,x+w,y+h-r,glass);
        for(int i=0;i<r;i++){
            int cut=r-(int)Math.sqrt(r*r-(r-i-.5)*(r-i-.5));
            g.fill(x+cut,y+i,x+w-cut,y+i+1,i==0?0xaa757180:glass);
            g.fill(x+cut,y+h-i-1,x+w-cut,y+h-i,i==0?0xa64a4750:glass);
        }
        g.fill(x,y+r,x+1,y+h-r,0x99565360);g.fill(x+w-1,y+r,x+w,y+h-r,0x99474550);
    }
    static void hud(GuiGraphics g,int x,int bottom,int w,int transcriptHeight,int screenW,int screenH){
        if(transcriptHeight>0)panel(g,x,bottom-transcriptHeight,w,transcriptHeight);
        panel(g,2,screenH-16,screenW-4,15);
    }
    enum Icon {
        GLOBAL(".###.","#.#.#","#####","#.#.#",".###."),
        SYSTEM("#######","#.....#","#.#...#","#..#..#","#.#.#.#","#######"),
        TEAM("#####.","######","#####.","#.....","#.....","#....."),
        BUBBLE(".#####.","#.....#","#.....#","#.....#",".#####.",".##...."),
        PHOTO("..##...","#######","#.....#","#..##.#","#.....#","#######"),
        STICKER(".#####.","#.....#","#.#.#.#","#.....#","#.#.#.#","#..#.#.",".###..."),
        MIC("..##..","..##..","#.##.#","#....#",".####.","..##..",".####."),
        SEND("#......","###....","#####..",".######","#####..","###....","#......"),
        REPLY("..#....",".##....","#######",".##...#","..#...#","......#"),
        COPY("#####..","#...#..","#.#####","..#...#","..#...#","..#####"),
        LINK("...###.","..#...#","...#..#",".##.##.","#..#...","#...#..",".###..."),
        CALL("##.....","###....",".##....","..#....","..##.##","...####","....###"),
        GROUP(".##.##.",".##.##.",".......",".##.##.","#######","###.###"),
        COMMAND(".....#.","....#..","...#...","..#....",".#.....","#......"),
        EMOJI(".#####.","#.....#","#.#.#.#","#.....#","#.#.#.#","#..#..#",".#####.");
        final String[] pixels;
        Icon(String... pixels){this.pixels=pixels;}
        void draw(GuiGraphics g,int x,int y,int tint){
            for(int row=0;row<pixels.length;row++){
                String line=pixels[row];
                for(int col=0;col<line.length();col++)if(line.charAt(col)=='#')g.fill(x+col,y+row,x+col+1,y+row+1,tint);
            }
        }
    }
    static Button control(String label,int x,int y,int width,int height,Icon icon,boolean selected,boolean iconOnly,Runnable action){
        return new Control(label,x,y,width,height,icon,selected,iconOnly,action);
    }
    static int tabWidth(Font font,String name){return font.width(name)+18;}
    static void tabs(Consumer<Button> add,int height,String active,Runnable global,Runnable system,Runnable team,Runnable commands){
        int left=4,bar=height-31;
        int globalWidth=tabWidth(Handset.mc.font,"Global"),systemWidth=tabWidth(Handset.mc.font,"System"),teamWidth=tabWidth(Handset.mc.font,"Team");
        add.accept(control("Global",left,bar,globalWidth,13,Icon.GLOBAL,active.equals("global"),false,global));left+=globalWidth+3;
        add.accept(control("System",left,bar,systemWidth,13,Icon.SYSTEM,active.equals("system"),false,system));left+=systemWidth+3;
        add.accept(control("Team",left,bar,teamWidth,13,Icon.TEAM,active.equals("team"),false,team));left+=teamWidth+3;
        add.accept(control("Commands /",left,bar,15,13,Icon.COMMAND,false,true,commands));
    }
    private static final class Control extends Button {
        private final Icon icon;
        private final boolean selected,iconOnly;
        Control(String label,int x,int y,int w,int h,Icon icon,boolean selected,boolean iconOnly,Runnable action){
            super(x,y,w,h,Component.literal(label),button->action.run(),DEFAULT_NARRATION);
            this.icon=icon;this.selected=selected;this.iconOnly=iconOnly;
            if(iconOnly)setTooltip(Tooltip.create(getMessage()));
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float delta){
            Font font=Handset.mc.font;
            int x=getX(),y=getY(),w=getWidth(),h=getHeight();
            boolean phone=PhoneWindow.handset(Handset.mc.screen);
            if(!iconOnly || isHoveredOrFocused()){
                int background=phone?(isHoveredOrFocused()?DuOsTheme.RAISED:DuOsTheme.SURFACE):(isHoveredOrFocused()?0xe0413e39:0xe3292825);
                int edge=phone?DuOsTheme.LINE:0xc347443e;
                g.fill(x+1,y,x+w-1,y+h,background);
                g.fill(x,y+1,x+1,y+h-1,edge);g.fill(x+w-1,y+1,x+w,y+h-1,edge);
            }
            int tint=phone?(isHoveredOrFocused() || selected?DuOsTheme.accent():DuOsTheme.MUTED):
                    isHoveredOrFocused() || selected ? TEXT : iconOnly?0xffb5afa7:MUTED;
            int start=iconOnly?x+(w-7)/2:x+4;
            if(icon!=null)icon.draw(g,start,y+(h-icon.pixels.length)/2,tint);
            if(!iconOnly)g.drawString(font,getMessage(),icon==null?x+(w-font.width(getMessage()))/2:start+10,y+(h-8)/2,tint,false);
            if(selected)g.fill(x+2,y+h-1,x+w-2,y+h,phone?DuOsTheme.accent():accent());
        }
    }
}
