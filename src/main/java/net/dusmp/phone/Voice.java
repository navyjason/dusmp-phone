package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.io.*;
import java.util.UUID;
import javax.sound.sampled.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.audio.filter.AudioFilterContext;
import su.plo.voice.api.client.event.audio.capture.AudioCaptureEvent;
import su.plo.voice.api.event.EventSubscribe;
import su.plo.voice.client.ModVoiceClient;
import su.plo.voice.client.audio.filter.GainFilter;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;
import su.plo.voice.proto.packets.udp.serverbound.PlayerAudioPacket;

@Addon(id="dusmp-phone",version="1.13.0",authors={"DuSMP"})
public final class Voice implements AddonInitializer {
    @InjectPlasmoVoice private PlasmoVoiceClient client;
    private static volatile Voice instance;
    private static ByteArrayOutputStream samples;
    private static GainFilter noteGain;
    private static final UUID GROUPS=VoiceActivation.generateId("groups");
    private static final int RATE=16000;
    private static su.plo.voice.client.config.capture.ConfigClientActivation activeConfig;
    private static su.plo.voice.api.client.audio.capture.ClientActivation.Type originalType;
    private static boolean originalToggle;
    public void onAddonInitialize(){instance=this;}
    public void onAddonShutdown(){instance=null;discard();restoreActivation();}
    static PlasmoVoiceClient client(){var addon=instance;return addon==null?null:addon.client;}
    static void install(IEventBus bus){
        PlasmoVoiceClient.getAddonsLoader().load(new Voice());
        bus.addListener(Calls::tick);
        bus.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Calls::banner);
        bus.addListener(net.neoforged.bus.api.EventPriority.LOWEST,Calls::screenBanner);
        bus.addListener(Calls::clickBanner);
        bus.addListener(Calls::screenKey);
        bus.addListener(PhoneVoiceSettings::opening);
        bus.addListener((net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e)->VoiceNotePlayback.stop());
        bus.addListener((ClientTickEvent.Pre e)->{
            VoiceDefaults.whenReady();
            VoiceNotePlayback.tick(client());
            syncActivation();
            if(Calls.supported() && Handset.mc.screen==null && ModVoiceClient.MENU_KEY.consumeClick())Handset.open("Settings");
        });
    }
    static boolean connected(){
        var addon=instance;
        return addon!=null && addon.client.getUdpClientManager().isConnected();
    }
    private static void syncActivation() {
        var client=ModVoiceClient.INSTANCE;
        if(client==null)return;
        if(!Calls.route().joined()) {
            restoreActivation();
            return;
        }
        client.getConfig().getActivations().getActivation(GROUPS).ifPresent(cfg->{
            if(activeConfig==cfg)return;
            restoreActivation();
            activeConfig=cfg;originalType=cfg.getConfigType().value();originalToggle=cfg.getConfigToggle().value();
            cfg.getConfigType().set(su.plo.voice.api.client.audio.capture.ClientActivation.Type.INHERIT);
            cfg.getConfigToggle().set(false);
        });
    }
    private static void restoreActivation(){
        if(activeConfig==null)return;
        activeConfig.getConfigType().set(originalType);
        activeConfig.getConfigToggle().set(originalToggle);
        activeConfig=null;
    }
    static synchronized void discard(){samples=null;noteGain=null;}
    @EventSubscribe public void outgoing(su.plo.voice.api.client.event.connection.UdpClientPacketSendEvent event) {
        var route=Calls.route();
        filterSent(route,event);
        if(!event.isCancelled() && route.joined() && route.confirmed() && event.getPacket() instanceof PlayerAudioPacket packet
                && GROUPS.equals(packet.getActivationId()))CallActivity.sent();
    }
    @EventSubscribe public void groupAudio(su.plo.voice.api.client.event.audio.source.AudioSourceWriteEvent event){
        var route=Calls.route();
        if(route.joined() && route.confirmed() && event.getSamples().length>0)
            CallActivity.output(event.getSource().getSourceInfo());
    }
    static void filterSent(Calls.Route route,su.plo.voice.api.client.event.connection.UdpClientPacketSendEvent event){
        if(!(event.getPacket() instanceof PlayerAudioPacket packet))return;
        if(route.releasing() && GROUPS.equals(packet.getActivationId()))event.setCancelled(true);
        if(route.joined() && (!route.confirmed() || route.privateMic() && !GROUPS.equals(packet.getActivationId())))
            event.setCancelled(true);
    }
    @EventSubscribe public void incoming(su.plo.voice.api.client.event.connection.UdpClientPacketReceivedEvent event) {
        filterReceived(Calls.route(),client.getSourceManager(),event);
    }
    static void filterReceived(Calls.Route route,su.plo.voice.api.client.audio.source.ClientSourceManager sources,
                               su.plo.voice.api.client.event.connection.UdpClientPacketReceivedEvent event){
        if(!route.joined() || !route.confirmed())return;
        if(event.getPacket() instanceof su.plo.voice.proto.packets.udp.clientbound.SourceAudioPacket packet)
            sources.getSourceById(packet.getSourceId(),false).ifPresent(source -> {
                if(source.getSourceInfo() instanceof su.plo.voice.proto.data.audio.source.PlayerSourceInfo person
                    && person.getLineId().equals(su.plo.voice.proto.data.audio.line.VoiceSourceLine.PROXIMITY_ID)
                    && route.connected().contains(person.getPlayerInfo().getPlayerId())) event.setCancelled(true);
            });
    }
    @EventSubscribe public void capture(AudioCaptureEvent e) {
        synchronized(Voice.class){
            if(samples==null)return;
            e.setFlushActivations(true);
            var format=e.getDevice().getFormat();
            var settings=client.getConfig().getVoice();
            if(settings.getMicrophoneDisabled().value() || settings.getDisabled().value())return;
            int channels=format.getChannels();
            // This event receives raw PCM before Plasmo applies microphone gain to live speech.
            if(noteGain==null)noteGain=new GainFilter(settings.getMicrophoneVolume());
            short[] in=noteGain.process(new AudioFilterContext(e.getDevice()),e.getSamples().clone());
            int frames=in.length/channels;
            int out=Math.round(frames*RATE/format.getSampleRate());
            for(int i=0;i<out && samples.size()<RATE*120;i++){
                int a=(int)((long)i*frames/out),b=Math.max(a+1,(int)((long)(i+1)*frames/out));
                int sum=0;
                for(int j=a*channels;j<b*channels;j++)sum+=in[j];
                int mono=sum/((b-a)*channels);samples.write(mono);samples.write(mono>>8);
            }
        }
    }
    static void record(PhoneScreen parent) {
        if(!connected()){
            parent.setStatus("Connect Plasmo Voice to record");return;
        }
        Handset.mc.setScreen(new Review(parent));
    }
    private static synchronized byte[] finish(){
        if(samples==null)return new byte[0];
        byte[] raw=samples.toByteArray();discard();
        if(raw.length==0)return raw;
        try(var stream=new AudioInputStream(new ByteArrayInputStream(raw),new AudioFormat(RATE,16,1,true,false),raw.length/2)){
            var out=new ByteArrayOutputStream();AudioSystem.write(stream,AudioFileFormat.Type.WAVE,out);return out.toByteArray();
        }catch(IOException e){return new byte[0];}
    }
    static boolean muted(){
        var api=client();
        return api!=null && api.getConfig().getVoice().getMicrophoneDisabled().value();
    }
    static boolean voiceDisabled(){
        var api=client();
        return api==null || api.getConfig().getVoice().getDisabled().value();
    }
    static void toggleMic(){
        var api=client();
        if(api!=null)api.getConfig().getVoice().getMicrophoneDisabled().invert();
    }
    static int settingsState(){
        return (muted()?1:0)|(voiceDisabled()?2:0)|(Handset.silent?4:0)|(PhonePreferences.EFFECTS.get()?8:0);
    }
    static void controls(PhoneScreen phone){
        boolean muted=muted();
        phone.setting(muted?"Unmute microphone":"Mute microphone",0,SettingTile.Icon.MIC,!muted && !voiceDisabled(),muted || voiceDisabled(),()->{
            toggleMic();phone.refreshVoice();
        });
        phone.setting("Voice settings",1,SettingTile.Icon.HEADSET,false,false,()->PhoneVoiceSettings.open(phone));
    }
    static int playerVolume(UUID id){
        return instance==null?100:(int)Math.round(instance.client.getConfig().getVoice().getVolumes().getPlayerVolume(id).value()*100);
    }
    static void changeVolume(UUID id,int delta){
        if(instance!=null){
            var volumes=instance.client.getConfig().getVoice().getVolumes();
            volumes.setPlayerVolume(id,Math.clamp(playerVolume(id)+delta,0,200)/100.0);
        }
    }
    static void call(PhoneScreen phone,String thread){Calls.start(phone,thread);}
    private static class Review extends Screen implements PhoneWindow.Surface {
        int left,upper,wide,high;
        public boolean isHandsetWindow(){return parent.handset();}
        public void shiftPhone(int dx,int dy){left+=dx;upper+=dy;}
        final PhoneScreen parent;
        final JsonObject destination;
        boolean sending;
        int durationMs;
        Button sendButton;
        String error="";
        byte[] clip; final long start=System.currentTimeMillis();
        Review(PhoneScreen parent){super(Component.literal("Voice message"));this.parent=parent;destination=parent.clipDestination();}
        protected void init(){
            if(parent.handset()){
                wide=CallBanner.phoneWidth(width,height);high=CallBanner.contentHeight(height);
                left=PhoneWindow.x(width,wide);upper=CallBanner.contentY(height);
            }else{wide=212;high=105;left=width/2-106;upper=height/2-55;}
            if(clip==null){synchronized(Voice.class){if(samples==null)samples=new ByteArrayOutputStream();}}
            else {
                int x=left+10,y=upper+77,cell=(wide-28)/3;
                control("Play",x,y,cell,DuOsButton.Style.NORMAL,()->Media.audio(clip)).active=clip.length>0;
                sendButton=control("Send clip",x+cell+4,y,cell,DuOsButton.Style.PRIMARY,this::send);
                sendButton.active=clip.length>0 && !changedTeam();
                control("Discard",x+2*cell+8,y,wide-28-2*cell,DuOsButton.Style.NORMAL,this::onClose);
            }
        }
        private Button control(String label,int x,int y,int w,DuOsButton.Style style,Runnable action){
            return addRenderableWidget(parent.handset()?new DuOsButton(x,y,w,18,label,style,action):
                    ChatHudStyle.control(label,x,y,w,18,null,false,false,action));
        }
        private boolean changedTeam(){return destination.has("teamContext") && !destination.get("teamContext").getAsString().equals(Handset.teamAudience());}
        private void send(){
            if(sending || clip==null || clip.length==0 || changedTeam())return;
            sending=true;error="";
            var request=destination.deepCopy();
            request.addProperty("data",java.util.Base64.getEncoder().encodeToString(clip));
            Handset.request("send_voice",request,result->{
                sending=false;
                if(minecraft.screen!=this)return;
                if(result.has("error")){error=result.get("error").getAsString();return;}
                minecraft.setScreen(parent);parent.clipAccepted(destination,result);
            });
        }
        private void end(){
            if(clip!=null)return;
            synchronized(Voice.class){
                durationMs=samples==null?0:(samples.size()*1000+RATE*2-1)/(RATE*2);
                clip=finish();
            }
            rebuildWidgets();
        }
        public void tick(){
            if(System.currentTimeMillis()-start>=60000)end();
            if(sendButton!=null)sendButton.active=clip.length>0 && !sending && !changedTeam();
        }
        public boolean mouseReleased(double x,double y,int button){if(clip==null){end();return true;}return super.mouseReleased(x,y,button);}
        public boolean keyReleased(int key,int scan,int mods){
            if(clip==null && (key==32 || key==257 || key==335)){end();return true;}
            return super.keyReleased(key,scan,mods);
        }
        public void removed(){discard();}
        public void onClose(){if(!sending)minecraft.setScreen(parent);}
        public boolean isPauseScreen(){return false;}
        public void renderBackground(GuiGraphics graphics,int mx,int my,float delta){}
        public void render(GuiGraphics g,int mx,int my,float dt){
            int x=left,y=upper;
            boolean handset=parent.handset();
            if(handset){
                DuOsTheme.handset(g,x,y,wide,high);
                g.fill(x+6,y+6,x+wide-6,y+28,DuOsTheme.SURFACE);
                DuOsTheme.icon(g,AppTile.App.VOICE,x+11,y+9,15);
            }else{
                ChatHudStyle.panel(g,x,y,212,105);
                ChatHudStyle.Icon.MIC.draw(g,x+14,y+13,ChatHudStyle.MUTED);
            }
            g.drawString(font,title,x+32,y+13,handset?DuOsTheme.PAPER:ChatHudStyle.TEXT,false);
            String audience="To  "+parent.destination();
            int color=changedTeam()?DuOsTheme.AMBER:handset?DuOsTheme.MINT:ChatHudStyle.TEXT;
            g.drawString(font,font.plainSubstrByWidth(audience,wide-20),x+10,y+35,color,false);
            String state=changedTeam()?"Team changed · discard to return":sending?"Sending voice clip…":clip==null?"Recording · release to review":clip.length==0?"No microphone audio":ClipLength.label("Voice message",durationMs);
            g.drawString(font,font.plainSubstrByWidth(state,wide-20),x+10,y+51,handset?DuOsTheme.PAPER:ChatHudStyle.TEXT,false);
            if(!error.isEmpty())g.drawString(font,font.plainSubstrByWidth(error,wide-20),x+10,y+65,DuOsTheme.AMBER,false);
            else if(clip==null){
                int elapsed=(int)Math.clamp((System.currentTimeMillis()-start)/1000,0,60);
                g.fill(x+10,y+66,x+wide-10,y+68,handset?DuOsTheme.LINE:0xff55514c);
                g.fill(x+10,y+66,x+10+(wide-20)*elapsed/60,y+68,handset?DuOsTheme.MINT:ChatHudStyle.accent());
                g.drawString(font,elapsed+" / 60 s",x+10,y+78,handset?DuOsTheme.MUTED:ChatHudStyle.MUTED,false);
            }
            super.render(g,mx,my,dt);
        }
    }
}
