package net.dusmp.phone;

import static net.dusmp.phone.PhoneI18n.tr;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.ByteBuffer;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/** The active handset frames a personal DuCard or another holder's published document. */
final class IdentityScreen extends Screen implements PhoneWindow.Surface {
    private static final ResourceLocation ACTIONS=ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"textures/gui/id_actions.png");
    private enum Page { CARD, DETAILS, COLOURS }
    private static final List<String> KEYS=List.of("name","nationality","age","gender","pronouns","sexuality","nickname","personality","biography","history");
    private record Offer(JsonObject card,long expires,net.minecraft.client.multiplayer.ClientPacketListener connection) {}
    private static final LinkedHashMap<String,Offer> offers=new LinkedHashMap<>();
    private final Screen parent;
    private final String target;
    private final boolean owner;
    private String holder,status="";
    private JsonObject profile=new JsonObject(),fields=new JsonObject();
    private PhoneTint primary=PhoneTint.BANANA,accent=PhoneTint.GOLD;
    private Page page=Page.CARD;
    private boolean pickAccent,loading,changing,ready;
    private int x,y,w,h,scroll,total;
    private float unit,uw,uh,top;
    private ResourceLocation photo;

    private IdentityScreen(Screen parent,String target,String holder,boolean owner){
        super(Component.literal(tr("dusmp_phone.identity")));
        this.parent=parent;this.target=target;this.holder=holder;this.owner=owner;
    }
    static void open(Screen parent){open(new IdentityScreen(parent,"",Handset.myName,true));}
    static void openContact(Screen parent,String target,String holder){open(new IdentityScreen(parent,target,holder,false));}
    private static void open(IdentityScreen screen){Handset.mc.setScreen(screen);screen.refresh();}
    static void offered(String data){
        if(Handset.mc.player==null)return;
        var card=JsonParser.parseString(data).getAsJsonObject();
        String key=UUID.randomUUID().toString();
        offers.entrySet().removeIf(e->!valid(e.getValue()));
        while(offers.size()>=8)offers.remove(offers.keySet().iterator().next());
        offers.put(key,new Offer(card,System.nanoTime()+120_000_000_000L,Handset.mc.getConnection()));
        var link=Component.translatable("dusmp_phone.id_view_offer").withStyle(style->style.withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND,"/duosviewid "+key)));
        Handset.mc.player.displayClientMessage(Component.translatable("dusmp_phone.id_offered",PhoneScreen.str(card,"name"),link),false);
    }
    private static boolean valid(Offer offer){return offer!=null && offer.connection==Handset.mc.getConnection() && System.nanoTime()<offer.expires;}
    static void registerCommands(RegisterClientCommandsEvent event){
        event.getDispatcher().register(Commands.literal("duosviewid").then(Commands.argument("offer",StringArgumentType.word()).executes(ctx->{
            var offer=offers.get(StringArgumentType.getString(ctx,"offer"));
            if(!valid(offer)){ctx.getSource().sendFailure(Component.translatable("dusmp_phone.id_expired"));return 0;}
            Handset.mc.execute(()->{
                var screen=new IdentityScreen(null,"",PhoneScreen.str(offer.card,"name"),false);
                Handset.mc.setScreen(screen);screen.accept(offer.card);
            });
            return 1;
        })));
    }
    @Override protected void init(){
        w=CallBanner.phoneWidth(width,height);h=CallBanner.contentHeight(height);x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        unit=Math.min(1f,Math.min((w-10)/105f,(h-22)/157f));uw=(w-10)/unit;uh=(h-22)/unit;
        top=CallBanner.STATUS_HEIGHT/unit+3;
        icon(uw-22,top,18,0,"close",false,this::onClose);
        if(owner && ready)icon(uw-44,top,18,1,"id_show_nearby",false,this::showNearby);
        if(!ready && !loading && (owner || !target.isEmpty()))icon((uw-20)/2,top+55,20,6,"retry",false,this::refresh);
        if(!ready)return;
        int n=owner?3:2;float center=uw/2-(n*22+(n-1)*7)/2f;
        icon(center,uh-26,22,2,"document",page==Page.CARD,()->page(Page.CARD));
        icon(center+29,uh-26,22,3,"details",page==Page.DETAILS,()->page(Page.DETAILS));
        if(owner)icon(center+58,uh-26,22,4,"id_colours",page==Page.COLOURS,()->page(Page.COLOURS));
        if(page==Page.DETAILS)icon(uw-22,top+23,15,5,"registration_copy",false,()->{
            minecraft.keyboardHandler.setClipboard(PhoneScreen.str(profile,"uuid"));status=tr("dusmp_phone.registration_copied");
        });
        if(page==Page.COLOURS)paletteControls();
    }
    private void page(Page next){page=next;scroll=0;status="";rebuildWidgets();}
    private void refresh(){
        loading=true;status=tr("dusmp_phone.id_loading");rebuildWidgets();
        var query=new JsonObject();if(!owner)query.addProperty("target",target);
        Handset.request(owner?"id_document":"contact_id",query,result->{
            if(Handset.mc.screen!=this)return;
            loading=false;accept(result);
            if(owner && ready)Handset.request("id_palette_get",new JsonObject(),r->{
                if(Handset.mc.screen==this && !changing){readColours(r);rebuildWidgets();}
            });
        });
    }
    private void readColours(JsonObject data){
        if(data.has("primary"))primary=PhoneTint.parse(PhoneScreen.str(data,"primary"),PhoneTint.BANANA);
        if(data.has("accent"))accent=PhoneTint.parse(PhoneScreen.str(data,"accent"),PhoneTint.GOLD);
    }
    private void accept(JsonObject data){
        profile=data.has("profile") && data.get("profile").isJsonObject()?data.getAsJsonObject("profile"):new JsonObject();
        fields=profile.has("fields")?profile.getAsJsonObject("fields"):new JsonObject();
        ready=data.has("complete") && data.get("complete").getAsBoolean() && !profile.isEmpty();
        if(!PhoneScreen.str(data,"name").isBlank())holder=PhoneScreen.str(data,"name");
        status=data.has("error")?PhoneI18n.error(PhoneScreen.str(data,"error")):ready?"":tr(owner?"dusmp_phone.id_incomplete":"dusmp_phone.id_public_unavailable");
        if(data.has("available") && !data.get("available").getAsBoolean())status=tr("dusmp_phone.id_unavailable");
        readColours(data);scroll=0;loadPhoto(PhoneScreen.str(fields,"photo"));rebuildWidgets();
    }
    private void showNearby(){
        if(!(minecraft.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof Player other)){
            status=tr("dusmp_phone.id_aim");return;
        }
        var q=new JsonObject();q.addProperty("target",other.getStringUUID());
        Handset.request("id_show",q,r->status=r.has("error")?PhoneI18n.error(PhoneScreen.str(r,"error")):tr("dusmp_phone.id_shown"));
    }
    private void paletteControls(){
        float mid=uw/2,ly=top+23;
        toggle(6,ly,mid-8,"id_base",!pickAccent,()->{pickAccent=false;rebuildWidgets();});
        toggle(mid+2,ly,mid-8,"id_trim",pickAccent,()->{pickAccent=true;rebuildWidgets();});
        int count=PhoneTint.values().length,cols=5,rows=(count+cols-1)/cols;
        float side=Math.min(18,Math.min((uw-16)/cols-2,(uh-33-(ly+18))/rows-2)),pitch=side+2;
        float left=(uw-(cols*pitch-2))/2;
        for(var tint:PhoneTint.values()){
            boolean chosen=(pickAccent?accent:primary)==tint;
            var button=button(left+tint.ordinal()%cols*pitch,ly+18+tint.ordinal()/cols*pitch,side,side,tint.label,()->saveColour(tint),
                    (g,b)->{
                        panel(g,b,chosen?DuOsTheme.PAPER:DuOsTheme.LINE);
                        DuOsTheme.cut(g,b.getX()+2,b.getY()+2,b.getWidth()-4,b.getHeight()-4,1,tint.rgb);
                        if(chosen)g.fill(b.getX()+b.getWidth()/2-2,b.getY()+b.getHeight()/2-1,b.getX()+b.getWidth()/2+2,b.getY()+b.getHeight()/2+1,contrast(tint.rgb));
                    });
            button.active=!changing;
        }
    }
    private void saveColour(PhoneTint colour){
        if(changing)return;
        var nextPrimary=pickAccent?primary:colour;var nextAccent=pickAccent?colour:accent;
        var q=new JsonObject();q.addProperty("primary",nextPrimary.name());q.addProperty("accent",nextAccent.name());
        changing=true;rebuildWidgets();
        Handset.request("id_palette",q,r->{
            changing=false;
            if(Handset.mc.screen!=this)return;
            if(r.has("error"))status=PhoneI18n.error(PhoneScreen.str(r,"error"));
            else{primary=nextPrimary;accent=nextAccent;readColours(r);status="";}
            rebuildWidgets();
        });
    }
    private void loadPhoto(String value){
        releasePhoto();if(value.isBlank() || value.length()>23000)return;
        try{
            byte[] bytes=Base64.getDecoder().decode(value);if(bytes.length<24 || bytes.length>16384)return;
            var header=ByteBuffer.wrap(bytes);int width=header.getInt(16),height=header.getInt(20);
            if(width<1 || height<1 || width>192 || height>192)return;
            photo=minecraft.getTextureManager().register("ducard-document",new DynamicTexture(NativeImage.read(bytes)));
        }catch(Exception invalid){}
    }
    private void releasePhoto(){if(photo!=null && minecraft!=null)minecraft.getTextureManager().release(photo);photo=null;}
    @Override public void removed(){releasePhoto();}
    private int px(float a){return x+5+Math.round(a*unit);}
    private int py(float a){return y+5+Math.round(a*unit);}
    private int sz(float a){return Math.max(1,Math.round(a*unit));}
    private static int contrast(int bg){return DuOsTheme.brightInkOn(bg)?0xfffbf8f2:0xff23242d;}
    private void box(GuiGraphics g,float l,float t,float width,float height,int color){
        DuOsTheme.cut(g,px(l),py(t),sz(width),sz(height),sz(2),color);
    }
    private void text(GuiGraphics g,String value,float l,float t,float width,float scale,int color){
        if(width<=0 || value.isEmpty())return;
        float fit=Math.min(scale,width/Math.max(1,font.width(value)));
        g.pose().pushPose();g.pose().translate(px(l),py(t),0);g.pose().scale(unit*fit,unit*fit,1);
        g.drawString(font,value,0,0,color,false);g.pose().popPose();
    }
    private int paragraph(GuiGraphics g,String value,float l,float t,float width,float scale,int color){
        var lines=font.split(Component.literal(value),Math.max(1,(int)(width/scale)));int line=0;
        for(var part:lines){g.pose().pushPose();g.pose().translate(px(l),py(t+line*8),0);g.pose().scale(unit*scale,unit*scale,1);g.drawString(font,part,0,0,color,false);g.pose().popPose();line++;}
        return line*8;
    }
    private String value(String key){
        String raw=PhoneScreen.str(fields,key);if(raw.isBlank())return "—";
        if(key.equals("nationality") && raw.matches("[A-Za-z]{2}"))return new Locale.Builder().setRegion(raw).build().getDisplayCountry(PhoneI18n.locale());
        if(key.equals("gender"))return switch(raw){case "male"->tr("dusmp_phone.male");case "female"->tr("dusmp_phone.female");case "private"->tr("dusmp_phone.private");default->raw;};
        if(key.equals("pronouns") && raw.equals("any"))return tr("dusmp_phone.any_pronouns");
        if(key.equals("sexuality") && raw.matches("[a-z_]+")){
            try{var api=Class.forName("com.arthou.ducard.client.UiText");return (String)api.getMethod("get",String.class,String.class).invoke(null,minecraft.getLanguageManager().getSelected(),raw);}catch(ReflectiveOperationException ignored){}
        }
        return raw;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        DuOsTheme.handset(g,x,y,w,h);
        DuOsTheme.icon(g,AppTile.App.ID,px(5),py(top+2),sz(15));
        text(g,tr("dusmp_phone.identity"),24,top+6,uw-(owner && ready?70:48),.82f,DuOsTheme.PAPER);
        g.fill(px(4),py(top+20),px(uw-4),py(top+20)+1,DuOsTheme.LINE);
        if(ready){
            if(page==Page.CARD)renderCard(g);
            else if(page==Page.DETAILS)renderDetails(g);
        }else paragraph(g,status,8,top+28,uw-16,.78f,DuOsTheme.MUTED);
        if(ready && page!=Page.COLOURS && !status.isBlank())text(g,status,7,uh-36,uw-14,.6f,DuOsTheme.MINT);
        if(page==Page.COLOURS && !status.isBlank())text(g,status,6,uh-34,uw-12,.52f,DuOsTheme.PAPER);
        super.render(g,mx,my,dt);
    }
    private void renderCard(GuiGraphics g){
        float cw=uw-12,ch=Math.min(cw*.67f,uh-top-56),t=top+24+Math.max(0,(uh-top-59-ch)/2);
        int stock=DuOsTheme.mix(primary.rgb,primary.dark?0xff171923:0xfffcf8ee,23),ink=contrast(stock);
        box(g,7,t+2,cw,ch,DuOsTheme.LINE);box(g,6,t,cw,ch,stock);
        box(g,6,t,cw,14,accent.rgb);g.fill(px(6),py(t+8),px(uw-6),py(t+14),accent.rgb);
        text(g,"DuSMP",11,t+3,cw*.37f,1f,contrast(accent.rgb));
        text(g,tr("dusmp_phone.app.id"),uw-30,t+3,18,.9f,contrast(accent.rgb));
        float pt=t+16,portrait=Math.min(38,Math.min(cw*.34f,ch-31));
        box(g,11,pt,portrait,portrait,DuOsTheme.mix(stock,ink,18));
        if(photo!=null)g.blit(photo,px(12),py(pt+1),sz(portrait-2),sz(portrait-2),0,0,1,1,1,1);
        else {
            int silhouette=DuOsTheme.mix(stock,ink,48);
            box(g,11+portrait*.34f,pt+portrait*.15f,portrait*.32f,portrait*.38f,silhouette);
            box(g,11+portrait*.18f,pt+portrait*.59f,portrait*.64f,portrait*.28f,silhouette);
        }
        float l=15+portrait,r=uw-10-l;
        text(g,tr("dusmp_phone.name_caps"),l,pt+1,r,.54f,ink);
        text(g,value("name"),l,pt+9,r,.88f,ink);
        if(portrait>=23){text(g,tr("dusmp_phone.nationality_caps"),l,pt+16,r,.5f,ink);text(g,value("nationality"),l,pt+22,r,.7f,ink);}
        float bottom=t+ch;
        g.fill(px(10),py(bottom-13),px(uw-10),py(bottom-13)+1,DuOsTheme.mix(stock,ink,30));
        String id=PhoneScreen.str(profile,"uuid");String serial=id.length()>=8?id.substring(id.length()-8).toUpperCase(Locale.ROOT):id;
        text(g,holder,11,bottom-9,cw*.49f,.65f,ink);
        text(g,"#"+serial,uw-10-cw*.4f,bottom-9,cw*.4f,.63f,ink);
    }
    private void renderDetails(GuiGraphics g){
        float start=top+44,end=uh-32,cy=start-scroll;
        text(g,tr("dusmp_phone.details"),8,top+27,uw-36,.82f,DuOsTheme.PAPER);
        g.enableScissor(px(5),py(start),px(uw-5),py(end));
        try{
            if(!holder.isBlank())cy=detail(g,"network_name",holder,cy);
            for(String key:KEYS)if(!PhoneScreen.str(fields,key).isBlank())cy=detail(g,key,value(key),cy);
            cy=detail(g,"registration",PhoneScreen.str(profile,"uuid"),cy);
        }finally{g.disableScissor();}
        int viewport=Math.max(1,(int)(end-start));total=Math.max(0,(int)(cy+scroll-start)-viewport);scroll=Math.clamp(scroll,0,total);
        if(total>0){float thumb=Math.max(8,viewport*(float)viewport/(viewport+total));box(g,uw-5,start+(viewport-thumb)*scroll/total,2,thumb,DuOsTheme.MINT);}
    }
    private float detail(GuiGraphics g,String key,String value,float y){
        text(g,tr("dusmp_phone."+key),8,y,uw-22,.61f,DuOsTheme.MUTED);
        return y+10+paragraph(g,value,8,y+10,uw-22,.78f,DuOsTheme.PAPER)+8;
    }
    private interface Painter {void render(GuiGraphics g,Button button);}
    private Button button(float l,float t,float bw,float bh,String label,Runnable run,Painter painter){
        var control=new Button(px(l),py(t),sz(bw),sz(bh),Component.literal(label),b->run.run(),s->s.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt){painter.render(g,this);}
        };
        control.setTooltip(Tooltip.create(Component.literal(label)));return addRenderableWidget(control);
    }
    private static void panel(GuiGraphics g,Button b,int color){DuOsTheme.cut(g,b.getX(),b.getY(),b.getWidth(),b.getHeight(),2,color);}
    private int controlFill(Button b,boolean selected){return selected||b.isHoveredOrFocused()?DuOsTheme.accentSurface(DuOsTheme.RAISED,50):DuOsTheme.SURFACE;}
    private void icon(float l,float t,float side,int glyph,String key,boolean selected,Runnable run){
        button(l,t,side,side,tr("dusmp_phone."+key),run,(g,b)->{
            panel(g,b,controlFill(b,selected));int n=Math.max(7,b.getWidth()*2/3);
            g.blit(ACTIONS,b.getX()+(b.getWidth()-n)/2,b.getY()+(b.getHeight()-n)/2,n,n,glyph*12f,0f,12,12,84,12);
            if(selected)g.fill(b.getX()+3,b.getBottom()-2,b.getRight()-3,b.getBottom()-1,DuOsTheme.MINT);
        });
    }
    private void toggle(float l,float t,float bw,String key,boolean selected,Runnable run){
        String label=tr("dusmp_phone."+key);
        button(l,t,bw,14,label,run,(g,b)->{panel(g,b,controlFill(b,selected));text(g,label,l+3,t+4,bw-6,.64f,DuOsTheme.PAPER);});
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(page==Page.DETAILS){scroll=Math.clamp(scroll+(int)(-dy*18),0,total);return true;}return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}
}
