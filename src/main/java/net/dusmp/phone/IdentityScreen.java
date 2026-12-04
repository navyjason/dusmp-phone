package net.dusmp.phone;

import static net.dusmp.phone.PhoneI18n.tr;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.ByteBuffer;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/** The active handset frames a personal DuCard or another holder's published document. */
final class IdentityScreen extends Screen implements PhoneWindow.Surface {
    private static final ResourceLocation ACTIONS=ResourceLocation.fromNamespaceAndPath(PhoneMod.ID,"textures/gui/id_actions.png");
    private enum Page { CARD, COLOURS, FIELDS, STICKERS, BACKDROP }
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
    private long editRequestedAt;
    private int x,y,w,h,scroll,total;
    private float unit,uw,uh,top;
    private ResourceLocation photo;
    private PhoneThumbs.Thumb backdrop;
    private static final long FLIP_NANOS=320_000_000L;
    private float flipStart;
    private long flipAt;
    private boolean back,designReady,libraryLoading,libraryEnded;
    private Page libraryPage=Page.STICKERS;
    private final Set<String> available=new LinkedHashSet<>(),visible=new LinkedHashSet<>();
    private final Map<String,PhoneThumbs.Thumb> art=new LinkedHashMap<>();
    private final List<String> decorations=new ArrayList<>();
    private final List<JsonObject> library=new ArrayList<>();
    private final PhoneThumbs thumbnails=new PhoneThumbs();
    private final Map<String,List<FormattedCharSequence>> wrappedDetails=new HashMap<>();
    private int pickerPage,libraryGeneration;
    private static final int PAGE_SIZE=9;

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
        wrappedDetails.clear();
        w=CallBanner.phoneWidth(width,height);h=CallBanner.contentHeight(height);x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        unit=Math.min(1f,Math.min((w-10)/105f,(h-22)/157f));uw=(w-10)/unit;uh=(h-22)/unit;
        top=24/unit;
        addRenderableWidget(new DuOsButton(x+8,y+8,19,17,"Back",DuOsButton.Style.BACK,this::onClose));
        if(owner && ready && page==Page.CARD)icon(uw-22,3/unit,17,1,"id_show_nearby",false,this::showNearby);
        if(owner && page==Page.CARD){
            float lane=back && !PhoneScreen.str(profile,"uuid").isBlank()?uw-36:uw-12;
            String label=tr("dusmp_phone.id_edit_information");
            var edit=button(6,top+2,lane,14,label,this::editInformation,(g,b)->{
                panel(g,b,controlFill(b,false));
                int n=Math.min(10,b.getHeight()-3);
                g.blit(ACTIONS,b.getX()+3,b.getY()+(b.getHeight()-n)/2,n,n,24f,0f,12,12,84,12);
                text(g,label,20,top+6,lane-16,.72f,DuOsTheme.PAPER);
            });
            edit.active=editRequestedAt==0 && !changing;
        }
        if(!ready && !loading && (owner || !target.isEmpty()))icon((uw-20)/2,top+55,20,6,"retry",false,this::refresh);
        if(!ready)return;
        switch(page){
            case CARD -> {
                button(6,cardTop(),uw-12,cardHeight(),tr("dusmp_phone."+flipKey()),this::flip,(g,b)->{
                    if(b.isFocused())g.renderOutline(b.getX(),b.getY(),b.getWidth(),b.getHeight(),DuOsTheme.MINT);
                }).setTooltip(null);
                if(owner){
                    float first=(uw-96)/2;
                    icon(first,uh-26,21,4,"id_colours",false,()->page(Page.COLOURS));
                    icon(first+25,uh-26,21,3,"id_fields",false,()->page(Page.FIELDS));
                    icon(first+50,uh-26,21,-1,"id_stickers",false,()->page(Page.STICKERS));
                    icon(first+75,uh-26,21,-2,"id_backdrop",false,()->page(Page.BACKDROP));
                }
                if(back && !PhoneScreen.str(profile,"uuid").isBlank())
                    icon(uw-22,top+2,15,5,"registration_copy",false,()->{
                        minecraft.keyboardHandler.setClipboard(PhoneScreen.str(profile,"uuid"));status=tr("dusmp_phone.registration_copied");
                    });
            }
            case COLOURS -> paletteControls();
            case FIELDS -> fieldControls();
            case STICKERS, BACKDROP -> pickerControls();
        }
    }
    private float cardHeight(){return Math.min((uw-12)*.69f,uh-top-54);}
    private float cardTop(){return top+19+Math.max(0,(uh-top-56-cardHeight())/2);}
    private String flipKey(){return back?"id_flip_front":"id_flip_back";}
    private float progress(long now){return (float)Math.clamp(flipStart+(back?1:-1)*((now-flipAt)/(double)FLIP_NANOS),0,1);}
    private void flip(){
        long now=System.nanoTime();flipStart=progress(now);flipAt=now;back=!back;scroll=0;rebuildWidgets();
    }
    private void page(Page next){
        page=next;scroll=0;status="";
        boolean picker=next==Page.STICKERS || next==Page.BACKDROP;
        if(picker && libraryPage!=next){
            libraryPage=next;libraryGeneration++;libraryLoading=false;libraryEnded=false;
            library.clear();thumbnails.clear();pickerPage=0;
        }
        rebuildWidgets();
        if(picker && library.isEmpty() && !libraryEnded)loadLibrary();
    }
    private void refresh(){
        loading=true;status=tr("dusmp_phone.id_loading");rebuildWidgets();
        if(owner){
            readDesign();
            return;
        }
        var query=new JsonObject();query.addProperty("target",target);
        Handset.request("contact_id",query,result->{
            if(Handset.mc.screen!=this)return;
            loading=false;accept(result);
        });
    }
    private void readDesign(){
        Handset.request("id_design_get",new JsonObject(),r->{if(Handset.mc.screen==this)acceptDesign(r);});
    }
    private void editInformation(){
        if(!owner || changing || editRequestedAt!=0)return;
        var connection=minecraft.getConnection();
        if(connection==null || !(connection.hasChannel(ResourceLocation.parse("ducard:request"))
                || connection.hasChannel(ResourceLocation.parse("ducard:lobby_v1")))){
            status=tr("dusmp_phone.id_edit_unavailable");return;
        }
        try{
            // DuCard authenticates the actor and owns draft, validation and publication.
            // This same public entry point chooses its NeoForge or Paper lobby transport.
            Class.forName("com.arthou.ducard.client.DuCardClient")
                    .getMethod("send",String.class,Object.class).invoke(null,"edit",Map.of());
            editRequestedAt=System.nanoTime();status=tr("dusmp_phone.id_edit_opening");rebuildWidgets();
        }catch(ReflectiveOperationException | LinkageError unavailable){
            status=tr("dusmp_phone.id_edit_unavailable");
        }
    }
    @Override public void tick(){
        if(editRequestedAt!=0 && System.nanoTime()-editRequestedAt>5_000_000_000L){
            editRequestedAt=0;status=tr("dusmp_phone.id_edit_failed");rebuildWidgets();
        }
    }
    private static List<String> strings(JsonObject data,String key){
        var items=new ArrayList<String>();
        if(data.has(key) && data.get(key).isJsonArray())for(var value:data.getAsJsonArray(key))items.add(value.getAsString());
        return items;
    }
    private void acceptDesign(JsonObject data){
        loading=false;
        if(!data.has("visible") || !data.has("fields")){
            status=data.has("error")?PhoneI18n.error(PhoneScreen.str(data,"error")):tr("dusmp_phone.id_public_unavailable");
        }else if(data.has("complete") && !data.get("complete").getAsBoolean()){
            ready=false;designReady=false;fields=new JsonObject();releasePhoto();releaseBackdrop();releaseArt();decorations.clear();
            status=tr("dusmp_phone.id_incomplete");
        }else{
            ready=true;
            if(minecraft.player!=null)profile.addProperty("uuid",minecraft.player.getStringUUID());
            available.clear();available.addAll(strings(data,"availableFields"));visible.clear();visible.addAll(strings(data,"visible"));
            fields=data.getAsJsonObject("fields");
            if(!PhoneScreen.str(data,"name").isBlank())holder=PhoneScreen.str(data,"name");
            designReady=true;status="";readColours(data);loadPhoto(PhoneScreen.str(fields,"photo"));loadArt(data);loadBackdrop(data);
        }
        rebuildWidgets();
    }
    private void saveDesign(Set<String> selected,List<String> stickers){
        if(changing || !designReady)return;
        var q=new JsonObject();var mask=new JsonArray();selected.forEach(mask::add);q.add("visible",mask);
        var ids=new JsonArray();stickers.forEach(ids::add);q.add("stickers",ids);
        changing=true;rebuildWidgets();
        Handset.request("id_design",q,r->{changing=false;if(Handset.mc.screen==this)acceptDesign(r);});
    }
    private void readColours(JsonObject data){
        if(data.has("primary"))primary=PhoneTint.parse(PhoneScreen.str(data,"primary"),PhoneTint.BANANA);
        if(data.has("accent"))accent=PhoneTint.parse(PhoneScreen.str(data,"accent"),PhoneTint.GOLD);
    }
    private void accept(JsonObject data){
        profile=data.has("profile") && data.get("profile").isJsonObject()?data.getAsJsonObject("profile"):new JsonObject();
        fields=!owner && profile.has("fields")?profile.getAsJsonObject("fields"):new JsonObject();
        ready=data.has("complete") && data.get("complete").getAsBoolean() && !profile.isEmpty();
        if(!PhoneScreen.str(data,"name").isBlank())holder=PhoneScreen.str(data,"name");
        status=data.has("error")?PhoneI18n.error(PhoneScreen.str(data,"error")):ready?"":tr(owner?"dusmp_phone.id_incomplete":"dusmp_phone.id_public_unavailable");
        if(data.has("available") && !data.get("available").getAsBoolean())status=tr("dusmp_phone.id_unavailable");
        readColours(data);scroll=0;loadPhoto(PhoneScreen.str(fields,"photo"));if(!owner){loadArt(data);loadBackdrop(data);}rebuildWidgets();
    }
    private void showNearby(){
        if(!(minecraft.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof Player other)){
            status=tr("dusmp_phone.id_aim");return;
        }
        var q=new JsonObject();q.addProperty("target",other.getStringUUID());
        Handset.request("id_show",q,r->status=r.has("error")?PhoneI18n.error(PhoneScreen.str(r,"error")):tr("dusmp_phone.id_shown"));
    }
    private void fieldControls(){
        if(!designReady){icon(uw/2-9,top+42,18,6,"retry",false,this::readDesign);return;}
        var keys=new ArrayList<>(List.of("name","photo"));
        for(String key:KEYS)if(!key.equals("name") && available.contains(key))keys.add(key);
        float lane=(uw-15)/2,step=Math.min(24,(uh-top-32)/Math.ceilDiv(keys.size(),2));
        for(int i=0;i<keys.size();i++){
            String key=keys.get(i),label=tr("dusmp_phone."+key);
            boolean required=key.equals("name") || key.equals("photo"),chosen=required || visible.contains(key);
            float l=6+(i%2)*(lane+3),t=top+17+(i/2)*step;
            String state=tr("dusmp_phone."+(required?"id_required":chosen?"id_visible":"id_hidden"));
            var b=button(l,t,lane,step-2,label+" · "+state,()->{
                var next=new LinkedHashSet<>(visible);if(chosen)next.remove(key);else next.add(key);
                saveDesign(next,decorations);
            },(g,btn)->{
                panel(g,btn,controlFill(btn,chosen));
                text(g,chosen?"✓":"–",l+3,t+(step-10)/2,8,.75f,chosen?DuOsTheme.MINT:DuOsTheme.MUTED);
                text(g,label,l+12,t+(step-10)/2,lane-14,.75f,DuOsTheme.PAPER);
            });b.active=!required && !changing;
        }
    }
    private void loadLibrary(){
        if(libraryLoading || libraryEnded)return;
        var q=new JsonObject();if(!library.isEmpty())q.addProperty("before",library.getLast().get("seq").getAsLong());
        libraryLoading=true;
        int generation=libraryGeneration;
        Handset.request(libraryPage==Page.BACKDROP?"gallery":"stickers",q,r->{
            if(Handset.mc.screen!=this || generation!=libraryGeneration)return;
            libraryLoading=false;
            if(r.has("assets")){
                var items=r.getAsJsonArray("assets");
                libraryEnded=items.size()<25;
                for(var item:items)library.add(item.getAsJsonObject());
                pickerPage=Math.min(pickerPage,Math.max(0,(library.size()-1)/PAGE_SIZE));status="";
            }else{
                pickerPage=Math.min(pickerPage,Math.max(0,(library.size()-1)/PAGE_SIZE));status=PhoneI18n.error(PhoneScreen.str(r,"error"));
            }
            rebuildWidgets();
        });
    }
    private void selectSticker(String id){
        var selected=new ArrayList<>(decorations);
        if(!selected.remove(id)){
            if(selected.size()>=3){status=tr("dusmp_phone.id_sticker_limit");return;}
            selected.add(id);
        }
        saveDesign(visible,selected);
    }
    private void setBackdrop(String id){
        if(changing || !designReady)return;
        changing=true;rebuildWidgets();
        var q=new JsonObject();q.addProperty("asset",id);
        Handset.request("id_backdrop",q,r->{
            changing=false;
            if(Handset.mc.screen!=this)return;
            acceptDesign(r);
            if(!r.has("error") && ready && page==Page.BACKDROP){
                back=false;flipStart=0;flipAt=System.nanoTime();page(Page.CARD);
            }
        });
    }
    private void pickerControls(){
        if(!designReady){icon(uw/2-9,top+42,18,6,"retry",false,this::readDesign);return;}
        float side=Math.min(26,Math.min((uw-20)/3,(uh-top-59)/3)),left=(uw-3*(side+3)+3)/2;
        boolean gallery=page==Page.BACKDROP;
        if(gallery && backdrop!=null){
            String label=tr("dusmp_phone.id_remove_backdrop");
            button(8,top+2,uw-16,16,label,()->setBackdrop(""),(g,b)->{
                panel(g,b,controlFill(b,false));backdrop.draw(g,b.getX()+2,b.getY()+2,b.getHeight()-4,b.getHeight()-4);
                text(g,label,27,top+7,uw-38,.68f,DuOsTheme.PAPER);
            }).active=!changing;
        }
        if(!gallery)for(int i=0;i<decorations.size();i++){
            String id=decorations.get(i);var sticker=art.get(id);
            button(uw/2-27+i*19,top+3,16,16,tr("dusmp_phone.id_remove_sticker"),()->selectSticker(id),(g,b)->{
                panel(g,b,controlFill(b,true));if(sticker!=null)sticker.draw(g,b.getX()+2,b.getY()+2,b.getWidth()-4,b.getHeight()-4);
            }).active=!changing;
        }
        for(int i=0;i<PAGE_SIZE && pickerPage*PAGE_SIZE+i<library.size();i++){
            var item=library.get(pickerPage*PAGE_SIZE+i);String id=PhoneScreen.str(item,"id"),name=PhoneScreen.str(item,"title");
            boolean selected=!gallery && decorations.contains(id);
            button(left+i%3*(side+3),top+23+i/3*(side+3),side,side,name,()->{
                if(gallery)setBackdrop(id);else selectSticker(id);
            },(g,b)->{
                panel(g,b,controlFill(b,selected));thumbnails.loadVisible(id);
                var thumb=thumbnails.get(id);
                if(thumb!=null)thumb.draw(g,b.getX()+2,b.getY()+2,b.getWidth()-4,b.getHeight()-4);
                else (gallery?ChatHudStyle.Icon.PHOTO:ChatHudStyle.Icon.STICKER).draw(g,b.getX()+(b.getWidth()-7)/2,b.getY()+(b.getHeight()-7)/2,DuOsTheme.MUTED);
                if(selected)g.fill(b.getX()+2,b.getBottom()-2,b.getRight()-2,b.getBottom()-1,DuOsTheme.MINT);
            }).active=!changing;
        }
        float mid=uw/2;
        if(pickerPage>0)toggle(6,uh-18,mid-8,"previous",false,()->{pickerPage--;rebuildWidgets();});
        if((pickerPage+1)*PAGE_SIZE<library.size() || (!libraryEnded && !libraryLoading)){
            toggle(mid+2,uh-18,mid-8,"next",false,()->{
                pickerPage++;
                if(!libraryEnded && (pickerPage+1)*PAGE_SIZE>library.size())loadLibrary();
                rebuildWidgets();
            });
        }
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
        releasePhoto();var texture=texture(value,192,16384,"ducard-document");if(texture!=null)photo=texture.texture();
    }
    private void releasePhoto(){if(photo!=null && minecraft!=null)minecraft.getTextureManager().release(photo);photo=null;}
    private void loadBackdrop(JsonObject data){
        releaseBackdrop();
        if(ready)backdrop=texture(PhoneScreen.str(data,"backdrop"),48,3072,"ducard-backdrop");
    }
    private void releaseBackdrop(){
        if(backdrop!=null && minecraft!=null)minecraft.getTextureManager().release(backdrop.texture());
        backdrop=null;
    }
    private void loadArt(JsonObject data){
        releaseArt();decorations.clear();
        if(!data.has("stickers"))return;
        int n=0;
        for(var item:data.getAsJsonArray("stickers")){
            if(n>=3)break;
            var sticker=item.getAsJsonObject();String id=owner?PhoneScreen.str(sticker,"id"):Integer.toString(n);
            if(id.isBlank() || decorations.contains(id))continue;
            n++;decorations.add(id);
            var texture=texture(PhoneScreen.str(sticker,"png"),32,8192,"ducard-sticker");
            if(texture!=null)art.put(id,texture);
        }
    }
    private PhoneThumbs.Thumb texture(String encoded,int maxSide,int maxBytes,String label){
        if(encoded.isEmpty() || encoded.length()>(maxBytes+2)/3*4)return null;
        try{
            byte[] bytes=Base64.getDecoder().decode(encoded);
            if(bytes.length<24 || bytes.length>maxBytes)return null;
            var header=ByteBuffer.wrap(bytes);
            if(header.getLong()!=0x89504E470D0A1A0AL || header.getInt(12)!=0x49484452)return null;
            int width=header.getInt(16),height=header.getInt(20);
            if(width<1 || height<1 || width>maxSide || height>maxSide)return null;
            var location=minecraft.getTextureManager().register(label,new DynamicTexture(NativeImage.read(bytes)));
            return new PhoneThumbs.Thumb(location,width,height,label);
        }catch(Exception invalid){return null;}
    }
    private void releaseArt(){if(minecraft!=null)for(var item:art.values())minecraft.getTextureManager().release(item.texture());art.clear();}
    @Override public void removed(){releasePhoto();releaseBackdrop();releaseArt();thumbnails.clear();}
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
        String raw=PhoneScreen.str(fields,key);if(raw.isBlank())return key.equals("name")?holder:"—";
        if(key.equals("nationality") && raw.matches("[A-Za-z]{2}"))return new Locale.Builder().setRegion(raw).build().getDisplayCountry(PhoneI18n.locale());
        if(key.equals("gender"))return switch(raw){case "male"->tr("dusmp_phone.male");case "female"->tr("dusmp_phone.female");case "non_binary"->tr("dusmp_phone.non_binary");case "private"->tr("dusmp_phone.private");default->raw;};
        if(key.equals("pronouns"))return String.join("; ",Arrays.stream(raw.split(";")).map(String::strip).map(v->v.equals("any")?tr("dusmp_phone.any_pronouns"):v).toList());
        if(key.equals("sexuality")){
            var names=new ArrayList<String>();
            for(String part:raw.split(";")){
                String item=part.strip();
                if(item.matches("[a-z_]+"))try{
                    var api=Class.forName("com.arthou.ducard.client.UiText");
                    item=(String)api.getMethod("get",String.class,String.class).invoke(null,minecraft.getLanguageManager().getSelected(),item);
                }catch(ReflectiveOperationException ignored){}
                if(!item.isBlank())names.add(item);
            }
            return String.join("; ",names);
        }
        return raw;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        DuOsTheme.handset(g,x,y,w,h);
        String title=switch(page){case CARD->"identity";case COLOURS->"id_colours";case FIELDS->"id_fields";case STICKERS->"id_stickers";case BACKDROP->"id_backdrop";};
        DuOsTheme.title(g,x,y,w,tr("dusmp_phone."+title),AppTile.App.ID,owner && ready && page==Page.CARD?20:0);
        if(ready){
            if(page==Page.CARD){
                renderCard(g);
                text(g,tr("dusmp_phone."+flipKey()),9,cardTop()+cardHeight()+3,uw-18,.59f,DuOsTheme.MUTED);
            }else if(page==Page.FIELDS){
                text(g,tr("dusmp_phone.id_field_hint"),6,top+3,uw-12,.68f,DuOsTheme.MUTED);
            }else if(page==Page.STICKERS || page==Page.BACKDROP){
                if(page==Page.BACKDROP && backdrop==null)text(g,tr("dusmp_phone.id_backdrop_hint"),7,top+6,uw-14,.68f,DuOsTheme.MUTED);
                if(library.isEmpty())text(g,tr("dusmp_phone."+(libraryLoading?"id_loading":page==Page.STICKERS?"id_empty_stickers":"id_empty_photos")),7,top+30,uw-14,.67f,DuOsTheme.MUTED);
            }
            if(!status.isBlank())text(g,status,7,page==Page.CARD?uh-35:uh-27,uw-14,.58f,DuOsTheme.MINT);
        }else paragraph(g,status,8,top+20,uw-16,.78f,DuOsTheme.MUTED);
        super.render(g,mx,my,dt);
    }
    private void renderCard(GuiGraphics g){
        float p=progress(System.nanoTime()),eased=p*p*(3-2*p);
        float squeeze=Math.max(.008f,(float)Math.abs(Math.cos(Math.PI*eased)));
        float center=px(uw/2),cw=uw-12,ch=cardHeight(),t=cardTop();
        int stock=DuOsTheme.mix(primary.rgb,primary.dark?0xff171923:0xfffcf8ee,23),ink=contrast(stock);
        g.pose().pushPose();g.pose().translate(center,0,0);g.pose().scale(squeeze,1,1);g.pose().translate(-center,0,0);
        box(g,7,t+2,cw,ch,DuOsTheme.LINE);box(g,6,t,cw,ch,stock);
        float size=Math.min(cw*.29f,ch*.48f);
        for(int i=0;i<decorations.size();i++){
            var image=art.get(decorations.get(i));if(image==null)continue;
            float left=switch(i){case 0->uw-11-size;case 1->11;default->(uw-size)/2;};
            float ty=i==1?t+ch-size-3:t+14+(ch-size-17)*(i==2?.85f:.25f);
            image.draw(g,px(left),py(ty),sz(size),sz(size));
        }
        // A wash across the illustrations leaves even high-contrast stickers underneath the text.
        if(!art.isEmpty())g.fill(px(8),py(t+14),px(uw-8),py(t+ch-1),0xad000000 | stock&0xffffff);
        box(g,6,t,cw,14,accent.rgb);g.fill(px(6),py(t+8),px(uw-6),py(t+14),accent.rgb);
        text(g,p<.5f?"DuSMP":tr("dusmp_phone.details"),11,t+3,cw*.61f,.94f,contrast(accent.rgb));
        text(g,tr("dusmp_phone.app.id"),uw-30,t+3,18,.9f,contrast(accent.rgb));
        if(p<.5f)renderFront(g,t,ch,cw,stock,ink);else renderBack(g,t,ch,stock,ink);
        g.pose().popPose();
    }
    private boolean shown(String key){return !PhoneScreen.str(fields,key).isBlank() && (!owner || visible.contains(key));}
    private void renderFront(GuiGraphics g,float t,float ch,float cw,int stock,int ink){
        float pt=t+16,portrait=Math.min(38,Math.min(cw*.34f,ch-31));
        box(g,11,pt,portrait,portrait,DuOsTheme.mix(stock,ink,18));
        int faceX=px(12),faceY=py(pt+1),faceSize=sz(portrait-2);
        if(backdrop!=null){
            backdrop.cover(g,faceX,faceY,faceSize,faceSize);
            int margin=Math.max(1,Math.round(faceSize*.14f));
            faceX+=margin;faceY+=margin;faceSize=Math.max(1,faceSize-2*margin);
        }
        if(photo!=null)g.blit(photo,faceX,faceY,faceSize,faceSize,0,0,1,1,1,1);
        else{
            String id=PhoneScreen.str(profile,"uuid");
            if(minecraft.getConnection()!=null)PhoneHeads.draw(g,id,holder,faceX,faceY,faceSize);
            else if(!id.isBlank())try{
                PlayerFaceRenderer.draw(g,DefaultPlayerSkin.get(UUID.fromString(id)).texture(),faceX,faceY,faceSize);
            }catch(IllegalArgumentException ignored){}
        }
        float l=15+portrait,r=uw-10-l;
        text(g,tr("dusmp_phone.name_caps"),l,pt+1,r,.54f,ink);
        text(g,value("name"),l,pt+9,r,.88f,ink);
        if(portrait>=23 && shown("nationality")){
            text(g,tr("dusmp_phone.nationality_caps"),l,pt+16,r,.5f,ink);
            text(g,value("nationality"),l,pt+22,r,.7f,ink);
        }
        float bottom=t+ch;
        g.fill(px(10),py(bottom-13),px(uw-10),py(bottom-13)+1,DuOsTheme.mix(stock,ink,30));
        String id=PhoneScreen.str(profile,"uuid");String serial=id.length()>=8?id.substring(id.length()-8).toUpperCase(Locale.ROOT):id;
        text(g,holder,11,bottom-9,cw*.49f,.65f,ink);
        text(g,"#"+serial,uw-10-cw*.4f,bottom-9,cw*.4f,.63f,ink);
    }
    private void renderBack(GuiGraphics g,float t,float ch,int stock,int ink){
        float start=t+17,end=t+ch-3,cy=start-scroll;
        int label=DuOsTheme.mix(stock,ink,77);
        g.enableScissor(px(9),py(start),px(uw-8),py(end));
        try{
            for(String key:KEYS)if(shown(key) && !key.equals("name"))cy=detail(g,key,value(key),cy,start,end,ink,label);
            if(!holder.isBlank())cy=detail(g,"network_name",holder,cy,start,end,ink,label);
            cy=detail(g,"registration",PhoneScreen.str(profile,"uuid"),cy,start,end,ink,label);
        }finally{g.disableScissor();}
        int viewport=Math.max(1,(int)(end-start));total=Math.max(0,(int)(cy+scroll-start)-viewport);scroll=Math.clamp(scroll,0,total);
        if(total>0){float thumb=Math.max(5,viewport*(float)viewport/(viewport+total));box(g,uw-10,start+(viewport-thumb)*scroll/total,1,thumb,label);}
    }
    private float detail(GuiGraphics g,String key,String value,float y,float start,float end,int ink,int label){
        if(y+7>start && y<end)text(g,tr("dusmp_phone."+key),12,y,uw-26,.6f,label);
        var lines=wrappedDetails.computeIfAbsent(key,k->font.split(Component.literal(value),Math.max(1,(int)((uw-26)/.73f))));
        float first=y+7;
        int from=Math.max(0,(int)Math.floor((start-first)/8));
        for(int i=from;i<lines.size() && first+i*8<end;i++){
            g.pose().pushPose();g.pose().translate(px(12),py(first+i*8),0);g.pose().scale(unit*.73f,unit*.73f,1);
            g.drawString(font,lines.get(i),0,0,ink,false);g.pose().popPose();
        }
        return first+lines.size()*8+3;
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
            if(glyph==-2)DuOsTheme.icon(g,AppTile.App.GALLERY,b.getX()+(b.getWidth()-n)/2,b.getY()+(b.getHeight()-n)/2,n);
            else if(glyph<0)ChatHudStyle.Icon.STICKER.draw(g,b.getX()+(b.getWidth()-7)/2,b.getY()+(b.getHeight()-7)/2,DuOsTheme.accent());
            else g.blit(ACTIONS,b.getX()+(b.getWidth()-n)/2,b.getY()+(b.getHeight()-n)/2,n,n,glyph*12f,0f,12,12,84,12);
            if(selected)g.fill(b.getX()+3,b.getBottom()-2,b.getRight()-3,b.getBottom()-1,DuOsTheme.MINT);
        });
    }
    private void toggle(float l,float t,float bw,String key,boolean selected,Runnable run){
        String label=tr("dusmp_phone."+key);
        button(l,t,bw,14,label,run,(g,b)->{panel(g,b,controlFill(b,selected));text(g,label,l+3,t+4,bw-6,.64f,DuOsTheme.PAPER);});
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(page==Page.CARD && back && mx>=px(6) && mx<px(uw-6) && my>=py(cardTop()) && my<py(cardTop()+cardHeight())){scroll=Math.clamp(scroll+(int)(-dy*18),0,total);return true;}return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public void onClose(){if(page!=Page.CARD)page(Page.CARD);else minecraft.setScreen(parent);}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}
}
