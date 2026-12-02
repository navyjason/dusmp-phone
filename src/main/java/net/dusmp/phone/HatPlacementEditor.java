package net.dusmp.phone;

import java.util.Comparator;
import java.util.Locale;
import me.guivnf.mods.hats.client.cache.ClientHatCache;
import me.guivnf.mods.hats.client.render.LayerHat;
import me.guivnf.mods.hats.client.compat.EpicFightCompat;
import me.guivnf.mods.hats.common.hat.HatPart;
import me.guivnf.mods.hats.common.hat.HatRegistry;
import me.guivnf.mods.hats.common.hat.placement.HatPlacementInfo;
import me.guivnf.mods.hats.common.hat.placement.HatPlacementJsonLoader;
import me.guivnf.mods.hats.common.hat.placement.HatPlacementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class HatPlacementEditor extends HatsToolScreen {
    private enum Page { EDIT, ENTITIES, HATS, FILES }
    private static final String[] AXES={"X","Y","Z"};
    private final float[] values={0,0,0,0,0,0,1};
    private Page page=Page.EDIT;
    private String query="";
    private EditBox field;
    private LivingEntity preview;
    private ResourceLocation kind;
    private HatPart hat;
    private int group,axis;
    private float yaw=18,pitch=8,zoom=1,panX,panY;
    private boolean dirty,boss,dragging;
    private HatPlacementEditor(Screen parent){super(parent,"Hat placement");}
    static void open(Screen parent){Minecraft.getInstance().setScreen(new HatPlacementEditor(parent));}
    @Override String heading(){return switch(page){
        case EDIT->"Hat placement";case FILES->"Placement files";case ENTITIES->"Choose an entity";case HATS->"Preview hat";
    };}
    @Override void back(){
        if(page!=Page.EDIT){show(Page.EDIT);return;}
        if(!commitNumber())return;
        save();super.back();
    }
    @Override void home(){if(commitNumber()){save();super.home();}}
    private void show(Page next){page=next;field=null;query="";reset();}
    private void chooseEntity(ResourceLocation id){
        if(minecraft.level==null)return;
        LivingEntity living;
        try{
            if(!(BuiltInRegistries.ENTITY_TYPE.get(id).create(minecraft.level) instanceof LivingEntity entity)){
                status="Choose a living entity";return;
            }
            living=entity;
        }catch(RuntimeException unavailable){status="Entity preview unavailable";return;}
        save();kind=id;preview=living;
        preview.yBodyRot=preview.yBodyRotO=180;
        preview.yHeadRot=preview.yHeadRotO=180;preview.setYRot(180);
        loadValues();
        if(page!=Page.EDIT)show(Page.EDIT);
    }
    private void loadValues(){
        if(preview==null)return;
        var info=HatPlacementRegistry.get(preview);
        values[0]=info.offsetX;values[1]=info.offsetY;values[2]=info.offsetZ;
        values[3]=info.rotX;values[4]=info.rotY;values[5]=info.rotZ;values[6]=info.scale;
        boss=info.isBoss;dirty=false;
    }
    private HatPlacementInfo info(){return new HatPlacementInfo(values[0],values[1],values[2],values[3],values[4],values[5],values[6],boss);}
    private int index(){return group==2?6:group*3+axis;}
    private String number(){return java.math.BigDecimal.valueOf(Double.parseDouble(Float.toString(values[index()]))).stripTrailingZeros().toPlainString();}
    private boolean commitNumber(){
        if(page!=Page.EDIT || field==null)return true;
        try{
            int i=index();float value=Float.parseFloat(field.getValue().strip());
            if(!Float.isFinite(value) || group==0 && Math.abs(value)>64 || group==2 && value<0.01f)throw new NumberFormatException();
            if(value!=values[i]){
                values[i]=value;dirty=true;
                if(preview!=null)HatPlacementRegistry.registerOverride(preview.getType(),info());
            }
            status="";return true;
        }catch(NumberFormatException e){status=group==0?"Use a number from −64 to 64":group==2?"Scale must be at least 0.01":"Enter a finite angle";return false;}
    }
    private void save(){
        if(dirty && preview!=null){HatPlacementJsonLoader.saveOne(kind,info());dirty=false;}
    }
    private void edit(Runnable action){if(commitNumber())action.run();}
    private void step(float direction){
        edit(()->{float step=group==0?0.25f:group==1?5f:0.05f;float v=values[index()]+direction*step;
            if(group==0)v=Mth.clamp(v,-64,64);if(group==2)v=Math.max(0.01f,v);
            field.setValue(Float.toString(v));commitNumber();rebuildWidgets();
        });
    }
    @Override void controls(){
        navigation();field=null;
        if(page==Page.EDIT){
            if(preview==null && minecraft.level!=null){
                chooseEntity(ResourceLocation.withDefaultNamespace("zombie"));
                if(hat==null){
                    var equipped=ClientHatCache.getLocalEquipped();
                    if(equipped!=null)hat=equipped.copy();
                    else{
                        var model=HatRegistry.get("Top Hat");
                        if(model==null)model=HatRegistry.getAll().stream().filter(d->!d.isAccessory()).min(Comparator.comparing(d->d.name)).orElse(null);
                        if(model!=null)hat=model.asHatPart(1);
                    }
                    if(hat!=null)hat.isShowing=true;
                }
            }
            pair(32,kind==null?"Entity":kind.getPath(),()->edit(()->show(Page.ENTITIES)),hat==null?"Choose hat":hat.name,()->edit(()->show(Page.HATS)));
            int third=(w-24)/3;
            String[] groups={"Position","Rotation","Scale"};
            for(int i=0;i<groups.length;i++){
                int next=i;button(10+i*(third+2),h-115,third,17,groups[i],i==group?DuOsButton.Style.PRIMARY:DuOsButton.Style.NORMAL,
                        ()->edit(()->{group=next;rebuildWidgets();}));
            }
            if(group!=2)for(int i=0;i<3;i++){
                int next=i;button(10+i*(third+2),h-95,third,17,AXES[i],i==axis?DuOsButton.Style.PRIMARY:DuOsButton.Style.NORMAL,
                        ()->edit(()->{axis=next;rebuildWidgets();}));
            }
            action(10,h-74,26,"−",()->step(-1));action(w-36,h-74,26,"+",()->step(1));
            String hint=groups[group]+(group==2?"":" "+AXES[axis]);
            field=input(39,h-74,w-78,hint,number());
            pair(h-48,"Files",()->edit(()->show(Page.FILES)),"Save",()->edit(()->{save();status="Placement saved";}));
        }else if(page==Page.FILES){
            action(10,42,w-20,"Import placement files",()->{HatPlacementJsonLoader.load();loadValues();show(Page.EDIT);status="Placements imported";});
            action(10,63,w-20,"Export placement files",()->{save();HatPlacementJsonLoader.exportAll();status="Placements exported";});
        }else selector();
    }
    private void selector(){
        field=input(10,32,w-67,"Search",query);
        action(w-52,32,42,"Find",()->{query=field.getValue();first=0;rebuildWidgets();});
        String filter=query.strip().toLowerCase(Locale.ROOT);
        if(page==Page.ENTITIES){
            var ids=BuiltInRegistries.ENTITY_TYPE.keySet().stream()
                    .filter(id->id.toString().contains(filter))
                    .filter(id->BuiltInRegistries.ENTITY_TYPE.get(id).getCategory()!=MobCategory.MISC || BuiltInRegistries.ENTITY_TYPE.get(id)==EntityType.ARMOR_STAND
                            || !filter.isEmpty() && (id.toString().equals(filter) || id.getPath().equals(filter)))
                    .sorted(Comparator.comparing(ResourceLocation::toString)).toList();
            list(ids,55,h-31,ResourceLocation::toString,this::chooseEntity);
            if(ids.isEmpty())status="No matching entities";
        }else{
            var options=HatRegistry.getAll().stream().filter(d->!d.isAccessory() && d.name.toLowerCase(Locale.ROOT).contains(filter))
                    .sorted(Comparator.comparing(d->d.name)).toList();
            list(options,55,h-31,d->d.name,d->{hat=new HatPart(d.name);hat.registryKey=d.getFullName();hat.isShowing=true;show(Page.EDIT);});
            if(options.isEmpty())status="No matching hats";
        }
    }
    private boolean inPreview(double mx,double my){return page==Page.EDIT && mx>=x+10 && mx<x+w-10 && my>=y+53 && my<y+h-119;}
    @Override void contents(GuiGraphics g,int mx,int my){
        if(page!=Page.EDIT)return;
        int top=y+53,bottom=y+h-119;
        g.fill(x+10,top,x+w-10,bottom,DuOsTheme.SURFACE);
        if(preview==null)return;
        int viewHeight=bottom-top;
        float size=zoom*Math.min((w-43f)/Math.max(1,preview.getBbWidth()),(viewHeight-7f)/(preview.getBbHeight()+.6f));
        g.enableScissor(x+10,top,x+w-10,bottom);
        var previous=ClientHatCache.getEntityHat(preview.getUUID());
        boolean previousPreview=LayerHat.RENDERING_HAT_GUI_PREVIEW.get(),previousCombatPreview=EpicFightCompat.GUI_PREVIEW_ACTIVE;
        try{
            ClientHatCache.setEntityHat(preview.getUUID(),hat);
            LayerHat.RENDERING_HAT_GUI_PREVIEW.set(true);EpicFightCompat.GUI_PREVIEW_ACTIVE=true;
            var tilt=new Quaternionf().rotateX((float)Math.toRadians(pitch));
            var camera=new Quaternionf().rotateZ((float)Math.PI).mul(tilt).rotateY((float)Math.toRadians(yaw));
            InventoryScreen.renderEntityInInventory(g,x+w/2f+panX,top+viewHeight/2f+panY,size,new Vector3f(0,preview.getBbHeight()/2f,0),camera,tilt,preview);
        }finally{
            LayerHat.RENDERING_HAT_GUI_PREVIEW.set(previousPreview);EpicFightCompat.GUI_PREVIEW_ACTIVE=previousCombatPreview;
            ClientHatCache.setEntityHat(preview.getUUID(),previous);g.disableScissor();
        }
    }
    @Override public boolean mouseClicked(double mx,double my,int key){
        if(key==0 && inPreview(mx,my)){dragging=true;return true;}return super.mouseClicked(mx,my,key);
    }
    @Override public boolean mouseDragged(double mx,double my,int key,double dx,double dy){
        if(dragging && key==0){
            if(hasShiftDown()){panX=Mth.clamp(panX+(float)dx,-w/2f,w/2f);panY=Mth.clamp(panY+(float)dy,-h/4f,h/4f);}
            else{yaw=(yaw+(float)dx*2)%360;pitch=Mth.clamp(pitch+(float)dy,-85,85);}
            return true;
        }
        return super.mouseDragged(mx,my,key,dx,dy);
    }
    @Override public boolean mouseReleased(double mx,double my,int key){dragging=false;return super.mouseReleased(mx,my,key);}
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(inPreview(mx,my)){zoom=Mth.clamp(zoom+(float)dy*.1f,.3f,4f);return true;}return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==257 && field!=null && field.isFocused()){
            if(page==Page.EDIT){if(commitNumber())rebuildWidgets();}
            else{query=field.getValue();first=0;rebuildWidgets();}return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public void removed(){save();}
}

