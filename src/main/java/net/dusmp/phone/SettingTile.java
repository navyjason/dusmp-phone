package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Palette-aware pixel icons. The full action and current setting remain available to narration and hover. */
final class SettingTile extends Button {
    enum Icon {
        MIC("...###...","..#####..","..#####..","..#####..","#..###..#","#.......#",".##...##.","...###...","....#....","..#####.."),
        HEADSET("...####...","..#....#..",".#......#.","##......##","##......##","##......##",".#......#.",".......#..","....###..."),
        RING("....#....","...###...","..#...#..","..#...#..","..#...#..",".#.....#.","#########","...###..."),
        SPEAKER(".....#...", "...###..#",".#####.#.",".#####..#",".#####..#","...###.#.",".....#..#"),
        PALETTE("...####..",".##....#.","#..#.#..#","#.#.....#","#....###.","#..#.#...",".#...#...","..###...."),
        POSE("...###...","...###..#","....#..#.","..#####..",".#..#....","#...#....","...#.#...","..#...#..","..#...#.."),
        SUN("....#....",".#.....#.","...###...","..#####..","#.#####.#","..#####..","...###...",".#.....#.","....#...."),
        MOON(".....##..","...###...","..###....",".####....",".####....",".#####...","..#####.#","...#####.",".....##.."),
        CENTER("###...###","#.......#","#...#...#","....#....","..#####..","....#....","#...#...#","#.......#","###...###"),
        PLAY("..#....","..##...","..###..","..####.","..###..","..##...","..#...."),
        IMPORT("....#....","....#....","....#....","..#.#.#..","...###...","....#....","#.......#","#########"),
        PHONE("..#####..",".#.....#.",".#.###.#.",".#.....#.",".#.....#.",".#.....#.",".#..#..#.","..#####.."),
        BELLS("..#...#..",".###.###.",".#.#.#.#.","##.###.##",".........","..#...#.."),
        ORBIT("....####.","..##...##",".##...#.#",".#...#..#",".#..#..#.","..##..#..",".#.###...","##......."),
        DUCK(".....##..","....#.##.","....####.","..#..##..",".##..#...","#######..",".#####..."),
        SPRING("...####..","..#...#..","...###...","..#...#..","...###...","..#...#..","...###...","..#####.."),
        TRUMPET(".......#.","......##.","..#..###.","#######..","..#.#.##.","..#.#..#.","...#....."),
        NOTE("...####..","...#..#..","...#..#..","...#..#..",".###.##..",".##..##..");
        final String[] rows;
        Icon(String... rows){this.rows=rows;}
    }
    private final Icon glyph;
    private final boolean checked,muted;
    SettingTile(int x,int y,int side,String label,Icon glyph,boolean checked,boolean muted,Runnable action){
        super(x,y,side,side,Component.literal(label),button->action.run(),DEFAULT_NARRATION);
        this.glyph=glyph;this.checked=checked;this.muted=muted;
        setTooltip(Tooltip.create(getMessage()));
    }
    @Override public void renderWidget(GuiGraphics g,int mx,int my,float delta){
        int x=getX(),y=getY(),s=getWidth();
        int paint=switch(glyph){
            case MIC,PLAY,DUCK,POSE->0xff88d8ac;
            case HEADSET,ORBIT,CENTER,MOON->0xff97c6ee;
            case RING,TRUMPET,PHONE,SUN->0xffebbd83;
            case SPEAKER,IMPORT,SPRING->0xff93d4d7;
            case PALETTE,BELLS,NOTE->0xffd5a5db;
        };
        int plate=DuOsTheme.mix(muted?0xffdcc4cc:paint,DuOsTheme.primary(),18);
        int color=DuOsTheme.mix(0xff28272b,paint,17);
        DuOsTheme.cut(g,x,y,s,s,3,isHoveredOrFocused()?DuOsTheme.PAPER:DuOsTheme.mix(color,plate,48));
        DuOsTheme.cut(g,x+1,y+1,s-2,s-2,2,isHoveredOrFocused()?DuOsTheme.mix(plate,0xffffffff,28):plate);
        g.fill(x+4,y+2,x+s-4,y+3,DuOsTheme.mix(plate,0xffffffff,55));
        boolean toggle=glyph==Icon.RING || glyph==Icon.SPEAKER || glyph==Icon.MIC;
        int n=Math.min(23,s-(toggle?9:6)),rows=glyph.rows.length,cols=glyph.rows[0].length(),unit=Math.max(rows,cols);
        int px=x+(s-n*cols/unit)/2,py=y+(s-n*rows/unit)/2-(toggle?2:0);
        for(int r=0;r<rows;r++)for(int c=0;c<glyph.rows[r].length();c++)if(glyph.rows[r].charAt(c)=='#')
            g.fill(px+c*n/unit,py+r*n/unit,px+(c+1)*n/unit,py+(r+1)*n/unit,muted?0xff695964:color);
        if(muted)for(int i=1;i<n-1;i++)g.fill(px+i,py+i,px+i+2,py+i+1,0xff983d4a);
        if(toggle){
            int sx=x+(s-12)/2,sy=y+s-7;
            DuOsTheme.cut(g,sx,sy,12,5,1,checked?0xff26684b:0xff66616a);
            int knob=sx+(checked?8:1);
            g.fill(knob,sy+1,knob+3,sy+4,0xfffcfbf5);
        }else if(checked)g.fill(x+4,y+s-4,x+s-4,y+s-2,DuOsTheme.mix(color,DuOsTheme.accent(),28));
    }
    static Icon tone(String key){
        return switch(key){
            case "streetline"->Icon.PHONE;case "glass"->Icon.BELLS;case "orbit"->Icon.ORBIT;
            case "duck"->Icon.DUCK;case "boing"->Icon.SPRING;case "trumpet"->Icon.TRUMPET;default->Icon.NOTE;
        };
    }
}
