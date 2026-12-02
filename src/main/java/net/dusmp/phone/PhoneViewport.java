package net.dusmp.phone;

import java.util.LinkedHashMap;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;

/** Only intersecting rows participate in drawing, pointer events and keyboard navigation. */
final class PhoneViewport<T extends AbstractWidget & PhoneViewport.Clipped> implements Renderable {
    interface Clipped {void clipRows(int top,int bottom);}
    record Cell(int left,int start,int height){}
    record Anchor(int index,int pixelsFromStart){}
    private final PhoneScroll scroll;
    private final int width,height;
    private int x,y,displayed=Integer.MIN_VALUE;
    private final boolean bottomUp;
    private final Cell[] cells;
    private final IntFunction<T> factory;
    private final Consumer<T> add,remove;
    private final LinkedHashMap<Integer,T> rows=new LinkedHashMap<>();

    PhoneViewport(PhoneScroll scroll,int x,int y,int width,int height,boolean bottomUp,Cell[] cells,
                 IntFunction<T> factory,Consumer<T> add,Consumer<T> remove){
        this.scroll=scroll;this.x=x;this.y=y;this.width=width;this.height=Math.max(1,height);
        this.bottomUp=bottomUp;this.cells=cells;this.factory=factory;this.add=add;this.remove=remove;
        int content=cells.length==0?0:cells[cells.length-1].start+cells[cells.length-1].height;
        scroll.range(content,this.height);
    }
    void shift(int dx,int dy){x+=dx;y+=dy;displayed=Integer.MIN_VALUE;}
    boolean contains(double mx,double my){return mx>=x && mx<x+width && my>=y && my<y+height;}
    int height(){return height;}
    Anchor anchor(){
        if(rows.isEmpty())return null;
        int index=rows.keySet().stream().mapToInt(Integer::intValue).min().orElseThrow();
        return new Anchor(index,displayed-cells[index].start);
    }
    void reveal(GuiEventListener target){
        for(var entry:rows.entrySet())if(entry.getValue()==target){
            var cell=cells[entry.getKey()];scroll.reveal(cell.start,cell.start+cell.height,height);return;
        }
    }
    void position(long now){
        int offset=scroll.step(now);if(offset==displayed)return;displayed=offset;
        int lo=0,hi=cells.length;
        while(lo<hi){int mid=(lo+hi)>>>1;var c=cells[mid];if(c.start+c.height<=offset)lo=mid+1;else hi=mid;}
        int first=lo,last=first;
        while(last<cells.length && cells[last].start<offset+height)last++;
        var iter=rows.entrySet().iterator();
        while(iter.hasNext()){var entry=iter.next();if(entry.getKey()<first || entry.getKey()>=last){remove.accept(entry.getValue());iter.remove();}}
        for(int i=first;i<last;i++){
            var row=rows.get(i);if(row==null){row=factory.apply(i);rows.put(i,row);add.accept(row);}
            var c=cells[i];
            row.setPosition(x+c.left,bottomUp?y+height+offset-c.start-c.height:y+c.start-offset);
            row.clipRows(y,y+height);
        }
    }
    @Override public void render(GuiGraphics g,int mx,int my,float delta){
        position(System.nanoTime());g.enableScissor(x,y,x+width,y+height);
        int pointerY=contains(mx,my)?my:Integer.MIN_VALUE;
        for(var row:rows.values())row.render(g,mx,pointerY,delta);
        g.disableScissor();
    }
}
