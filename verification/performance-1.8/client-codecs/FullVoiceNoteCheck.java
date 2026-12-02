package net.dusmp.phone;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sound.sampled.AudioFormat;
import su.plo.config.entry.BooleanConfigEntry;
import su.plo.config.entry.DoubleConfigEntry;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.audio.capture.AudioCapture;
import su.plo.voice.api.client.audio.device.InputDevice;
import su.plo.voice.api.client.config.ClientConfig;
import su.plo.voice.api.client.event.audio.capture.AudioCaptureEvent;
import static net.dusmp.phone.VoiceRouteChecks.stub;

public final class FullVoiceNoteCheck {
    private static void require(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    public static void main(String[] args)throws Exception{
        var microphoneMuted=new BooleanConfigEntry(false);
        var flags=stub(ClientConfig.Voice.class,name->switch(name){
            case "getMicrophoneVolume"->new DoubleConfigEntry(1.,0.,2.);
            case "getMicrophoneDisabled"->microphoneMuted;
            default->new BooleanConfigEntry(false);
        });
        var config=stub(ClientConfig.class,name->flags);
        var voice=new Voice();
        var client=Voice.class.getDeclaredField("client");client.setAccessible(true);
        client.set(voice,stub(PlasmoVoiceClient.class,name->config));
        var input=stub(InputDevice.class,name->new AudioFormat(48000,16,2,true,false));
        var mic=stub(AudioCapture.class,name->null);
        var field=Voice.class.getDeclaredField("samples");field.setAccessible(true);field.set(null,new ByteArrayOutputStream());
        var stereo=new short[1920];var mono=new short[320];
        for(int i=0;i<960;i++){
            stereo[2*i]=(short)(12000*Math.sin(i*Math.PI/24));stereo[2*i+1]=(short)(stereo[2*i]/2);
        }
        for(int i=0;i<320;i++){int sum=0;for(int j=0;j<6;j++)sum+=stereo[i*6+j];mono[i]=(short)(sum/6);}
        var original=stereo.clone();var frameTimes=new long[3050];
        for(int i=0;i<frameTimes.length;i++){
            var event=new AudioCaptureEvent(mic,input,stereo);
            long start=System.nanoTime();voice.capture(event);frameTimes[i]=System.nanoTime()-start;
            require(event.isFlushActivations(),"Live activation was not suspended");
        }
        require(Arrays.equals(original,stereo),"Capture changed original mic");
        var finish=Voice.class.getDeclaredMethod("finish");finish.setAccessible(true);
        long start=System.nanoTime();byte[] wav=(byte[])finish.invoke(null);double wrapMs=(System.nanoTime()-start)/1e6;
        var note=VoiceNotePlayback.decode(wav);
        require(note.rate()==16000 && note.samples().length==960000,"Recording did not stop at sixty seconds");
        for(int i=0;i<note.samples().length;i++)require(note.samples()[i]==mono[i%320],"Bad recorded PCM at "+i);
        var assembly=new Wire.Assembly();var count=new AtomicInteger();String[] restored={null};
        String encoded=Base64.getEncoder().encodeToString(wav);
        Wire.send(UUID.randomUUID(),encoded,part->{count.incrementAndGet();var value=assembly.accept(part);if(value!=null)restored[0]=value;});
        require(encoded.equals(restored[0]),"Wire reassembly failed");
        long[] decodes=new long[32];
        for(int i=0;i<decodes.length;i++){
            start=System.nanoTime();var decoded=VoiceNotePlayback.decode(Base64.getDecoder().decode(restored[0]));
            decodes[i]=System.nanoTime()-start;require(Arrays.equals(decoded.samples(),note.samples()),"WAV data lost");
        }
        byte[] ring=VoiceNoteOutputCheck.note(16000);
        var imported=VoiceNotePlayback.decode(PhoneSounds.normalize(ring));
        require(Arrays.equals(imported.samples(),VoiceNotePlayback.decode(ring).samples()),"Imported ringtone replaced or changed");
        boolean rejected=false;
        try{PhoneSounds.normalize(wav);}catch(java.io.IOException tooLong){rejected=true;}
        require(rejected,"60-second ringtone passed the 20-second import limit");
        System.out.println("Imported WAV ringtone kept all 16,000 source samples; 60-second ringtone was rejected.");
        Arrays.sort(frameTimes);Arrays.sort(decodes);
        System.out.printf(Locale.ROOT,"Capture events=3050 (61 s source); suspended=3050; samplesVerified=960000; wavBytes=%d wireFrames=%d captureP95Ms=%.4f wavEncodeMs=%.3f replicatedDecodes=%d base64AndWavDecodeP95Ms=%.3f%n",wav.length,count.get(),frameTimes[(frameTimes.length*95+99)/100-1]/1e6,wrapMs,decodes.length,decodes[30]/1e6);
    }
}
