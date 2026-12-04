package net.dusmp.phone;

import static net.dusmp.phone.PhoneI18n.tr;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** A personal digital document, using the same authoritative profile and portrait as DuCard. */
final class IdentityScreen extends Screen implements PhoneWindow.Surface {
    private static final int BG=0xfff4f6f8,INK=0xff182b38,MUTED=0xff647783,GREEN=0xff126953,WHITE=0xffffffff;
    private static final List<String> KEYS=List.of("name","age","nationality","gender","pronouns","sexuality","nickname","personality","biography","history");
    private final Screen parent;
    private JsonObject profile=new JsonObject(),fields=new JsonObject();
    private String status=tr("dusmp_phone.id_loading");
    private boolean details,loading;
    private int x,y,w,h,scroll,total;
    private float unit,uw,uh;
    private ResourceLocation photo;
    private IdentityScreen(Screen parent){super(Component.literal(tr("dusmp_phone.identity")));this.parent=parent;}
    static void open(Screen parent){var screen=new IdentityScreen(parent);Handset.mc.setScreen(screen);screen.refresh();}
    @Override protected void init(){
        w=CallBanner.phoneWidth(width,height);h=CallBanner.contentHeight(height);x=PhoneWindow.x(width,w);y=CallBanner.contentY(height);
        unit=Math.min(1f,Math.min((w-10)/105f,(h-22)/157f));uw=(w-10)/unit;uh=(h-22)/unit;
        action(uw-22,3,18,17,tr("dusmp_phone.close"),"×",()->minecraft.setScreen(parent));
        float half=(uw-16)/2;
        action(6,27,half,19,tr("dusmp_phone.document"),tr("dusmp_phone.document"),()->{details=false;scroll=0;});
        action(10+half,27,half,19,tr("dusmp_phone.details"),tr("dusmp_phone.details"),()->{details=true;scroll=0;});
        action(6,uh-24,half,18,tr("dusmp_phone.document_refresh"),tr("dusmp_phone.refresh"),this::refresh);
        action(10+half,uh-24,half,18,tr("dusmp_phone.registration_copy"),tr("dusmp_phone.id_copy"),()->{
            String id=PhoneScreen.str(profile,"uuid");if(!id.isEmpty()){minecraft.keyboardHandler.setClipboard(id);status=tr("dusmp_phone.registration_copied");}
        });
    }
    private void refresh(){
        if(loading)return;loading=true;status=tr("dusmp_phone.id_loading");
        Handset.request("id_document",new JsonObject(),r->{
            loading=false;
            if(r.has("error")){status=PhoneI18n.error(PhoneScreen.str(r,"error"));return;}
            profile=r.has("profile")?r.getAsJsonObject("profile"):new JsonObject();
            fields=profile.has("fields")?profile.getAsJsonObject("fields"):new JsonObject();
            status=!r.has("available") || !r.get("available").getAsBoolean()?tr("dusmp_phone.id_unavailable"):fields.isEmpty()?tr("dusmp_phone.id_incomplete"):"";
            scroll=0;loadPhoto(PhoneScreen.str(fields,"photo"));
        });
    }
    private void loadPhoto(String value){
        releasePhoto();if(value.isBlank())return;
        try{
            byte[] bytes=Base64.getDecoder().decode(value);if(bytes.length<24 || bytes.length>16384)return;
            var header=ByteBuffer.wrap(bytes);int width=header.getInt(16),height=header.getInt(20);
            if(width<1 || height<1 || width>192 || height>192)return;
            var image=NativeImage.read(bytes);
            photo=minecraft.getTextureManager().register("ducard-document",new DynamicTexture(image));
        }catch(Exception ignored){}
    }
    private void releasePhoto(){if(photo!=null && minecraft!=null)minecraft.getTextureManager().release(photo);photo=null;}
    @Override public void removed(){releasePhoto();}
    private int px(float value){return x+5+Math.round(value*unit);}
    private int py(float value){return y+5+Math.round(value*unit);}
    private int size(float value){return Math.max(1,Math.round(value*unit));}
    private void box(GuiGraphics g,float l,float t,float width,float height,int color){DuOsTheme.cut(g,px(l),py(t),size(width),size(height),size(3),color);}
    private void text(GuiGraphics g,String value,float l,float t,float width,float scale,int color){
        float fit=Math.min(scale,width/Math.max(1,font.width(value)));g.pose().pushPose();g.pose().translate(px(l),py(t),0);g.pose().scale(unit*fit,unit*fit,1);g.drawString(font,value,0,0,color,false);g.pose().popPose();
    }
    private int paragraph(GuiGraphics g,String value,float l,float t,float width,float scale,int color){
        var lines=font.split(Component.literal(value),Math.max(1,(int)(width/scale)));int line=0;
        for(var part:lines){g.pose().pushPose();g.pose().translate(px(l),py(t+line*8),0);g.pose().scale(unit*scale,unit*scale,1);g.drawString(font,part,0,0,color,false);g.pose().popPose();line++;}
        return line*8;
    }
    private String value(String key){
        String raw=PhoneScreen.str(fields,key);if(raw.isEmpty())return "—";
        if(key.equals("nationality"))return new Locale.Builder().setRegion(raw).build().getDisplayCountry(PhoneI18n.locale());
        if(key.equals("gender"))return switch(raw){case "male"->tr("dusmp_phone.male");case "female"->tr("dusmp_phone.female");case "private"->tr("dusmp_phone.private");default->raw;};
        if(key.equals("pronouns") && raw.equals("any"))return tr("dusmp_phone.any_pronouns");
        if(key.equals("sexuality") && raw.matches("[a-z_]+")){
            try{var api=Class.forName("com.arthou.ducard.client.UiText");String translated=(String)api.getMethod("get",String.class,String.class).invoke(null,minecraft.getLanguageManager().getSelected(),raw);if(!translated.equals(raw))return translated;}catch(ReflectiveOperationException ignored){}
        }
        return raw;
    }
    private String label(String key){return switch(key){case "name"->tr("dusmp_phone.name");case "age"->tr("dusmp_phone.age");case "nationality"->tr("dusmp_phone.nationality");case "gender"->tr("dusmp_phone.gender");case "pronouns"->tr("dusmp_phone.pronouns");case "sexuality"->tr("dusmp_phone.sexuality");case "nickname"->tr("dusmp_phone.nickname");case "personality"->tr("dusmp_phone.personality");case "biography"->tr("dusmp_phone.biography");case "history"->tr("dusmp_phone.history");default->key;};}
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        DuOsTheme.handset(g,x,y,w,h);g.enableScissor(px(0),py(0),px(uw),py(uh));
        try{
            box(g,0,0,uw,uh,BG);text(g,tr("dusmp_phone.digital_wallet"),6,8,uw-32,.92f,INK);
            g.enableScissor(px(5),py(50),px(uw-5),py(uh-30));
            if(fields.isEmpty())paragraph(g,status,9,62,uw-18,.8f,MUTED);
            else if(details)renderDetails(g);
            else renderCard(g);
            g.disableScissor();
            if(!fields.isEmpty() && !status.isBlank())text(g,status,6,uh-32,uw-12,.58f,MUTED);
            super.render(g,mx,my,dt);
        }finally{g.disableScissor();}
    }
    private void renderCard(GuiGraphics g){
        float top=51,width=uw-12,height=uh-84;
        box(g,6,top,width,height,WHITE);box(g,6,top,width,20,GREEN);
        text(g,"DUSMP",12,top+4,width-12,.88f,WHITE);text(g,tr("dusmp_phone.identity_document"),12,top+14,width-12,.46f,WHITE);
        text(g,Handset.myName,48,top+5,uw-60,.72f,WHITE);
        float photoY=top+25,portraitH=Math.min(44,height-46),countryY=photoY+portraitH+4;
        box(g,12,photoY,31,portraitH,0xffe4eee9);
        if(photo!=null)g.blit(photo,px(13),py(photoY+1),size(29),size(portraitH-2),0,0,1,1,1,1);
        else text(g,Character.toString(value("name").codePointAt(0)).toUpperCase(Locale.ROOT),21,photoY+8,15,1.4f,GREEN);
        text(g,tr("dusmp_phone.name_caps"),49,photoY,uw-61,.52f,MUTED);
        text(g,value("name"),49,photoY+9,uw-61,.75f,INK);
        text(g,tr("dusmp_phone.age_value",value("age")),49,photoY+21,uw-61,.58f,MUTED);
        text(g,tr("dusmp_phone.nationality_caps"),12,countryY,width-12,.5f,MUTED);text(g,value("nationality"),12,countryY+8,width-12,.72f,INK);
        String id=PhoneScreen.str(profile,"uuid");
        if(height>110){text(g,tr("dusmp_phone.registration_caps"),12,top+height-22,width-12,.5f,MUTED);text(g,id,12,top+height-13,width-12,.57f,INK);}
    }
    private void renderDetails(GuiGraphics g){
        float cursor=54-scroll;
        if(!Handset.myName.isBlank()){
            text(g,tr("dusmp_phone.network_name"),9,cursor,uw-23,.6f,MUTED);cursor+=10;
            cursor+=paragraph(g,Handset.myName,9,cursor,uw-23,.74f,INK)+9;
        }
        for(String key:KEYS){if(PhoneScreen.str(fields,key).isBlank())continue;text(g,label(key),9,cursor,uw-23,.6f,MUTED);cursor+=10;cursor+=paragraph(g,value(key),9,cursor,uw-23,.74f,INK)+9;}
        text(g,tr("dusmp_phone.registration"),9,cursor,uw-23,.6f,MUTED);cursor+=10;cursor+=paragraph(g,PhoneScreen.str(profile,"uuid"),9,cursor,uw-23,.68f,INK)+8;
        total=Math.max(0,(int)(cursor+scroll-54));int viewport=(int)(uh-84);scroll=Math.clamp(scroll,0,Math.max(0,total-viewport));
        if(total>viewport){int thumb=Math.max(9,viewport*viewport/total);box(g,uw-9,54+(viewport-thumb)*scroll/(float)(total-viewport),2,thumb,GREEN);}
    }
    private void action(float l,float t,float width,float height,String label,String caption,Runnable run){
        final float buttonWidth=width,buttonHeight=height;
        addRenderableWidget(new Button(px(l),py(t),size(width),size(height),Component.literal(label),button->run.run(),supplier->supplier.get()){
            @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt){
                boolean selected=label.equals(tr("dusmp_phone.document"))?!details:label.equals(tr("dusmp_phone.details")) && details;
                DuOsTheme.cut(g,getX(),getY(),getWidth(),getHeight(),size(3),selected?0xffd9eee5:isHoveredOrFocused()?0xffe2ede8:WHITE);
                if(selected)g.fill(getX()+size(3),getBottom()-size(2),getRight()-size(3),getBottom(),GREEN);
                float scale=Math.min(.7f,(buttonWidth-6)/Math.max(1,font.width(caption)));
                text(g,caption,l+(buttonWidth-font.width(caption)*scale)/2,t+(buttonHeight-7)/2,buttonWidth-6,scale,INK);
            }
        });
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){if(details){scroll=Math.clamp(scroll+(int)(-dy*18),0,Math.max(0,total-(int)(uh-84)));return true;}return super.mouseScrolled(mx,my,dx,dy);}
    @Override public void onClose(){minecraft.setScreen(parent);}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float dt){}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void shiftPhone(int dx,int dy){x+=dx;y+=dy;}
}
