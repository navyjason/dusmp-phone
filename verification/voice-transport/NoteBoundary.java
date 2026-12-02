package net.dusmp.phone;

import com.google.gson.JsonObject;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import javax.sound.sampled.*;
import net.minecraft.client.gui.components.Button;
import static net.dusmp.phone.LocalVoiceIo.check;

/** Replaces only the authenticated service round trip and the physical output device in the fixture. */
public final class NoteBoundary {
    private static int opens,plays;
    private static byte[] wav;
    public static void serve(String action,JsonObject q,Consumer<JsonObject> response) {
        check(action.equals("open") && q.get("asset").getAsString().equals("synthetic-wav"),"Unexpected media request");
        opens++;
        var result=new JsonObject();result.addProperty("data",Base64.getEncoder().encodeToString(wav));response.accept(result);
    }
    public static void audio(byte[] data){
        check(Arrays.equals(wav,data),"Changed note bytes");
        try(var stream=AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))){
            check(stream.getFrameLength()==1600 && stream.getFormat().getSampleRate()==16000,"Unexpected note duration");plays++;
        }catch(Exception e){throw new AssertionError(e);}
    }
    public static void exercise() throws Exception {
        var raw=new byte[3200];
        for(int i=0;i<1600;i++){
            short sample=(short)(9000*Math.sin(2*Math.PI*440*i/16000.0));
            raw[2*i]=(byte)sample;raw[2*i+1]=(byte)(sample>>8);
        }
        try(var rawStream=new AudioInputStream(new ByteArrayInputStream(raw),new AudioFormat(16000,16,1,true,false),1600)){
            var bytes=new ByteArrayOutputStream();AudioSystem.write(rawStream,AudioFileFormat.Type.WAVE,bytes);wav=bytes.toByteArray();
        }
        var screen=new PhoneScreen("Conversation");
        var row=new JsonObject();row.addProperty("id","test-note");row.addProperty("type","voice");row.addProperty("asset","synthetic-wav");
        var select=PhoneScreen.class.getDeclaredMethod("choose",JsonObject.class);select.setAccessible(true);select.invoke(screen,row);
        for(int i=0;i<50;i++)screen.tick();
        check(opens==0 && plays==0,"Selecting the note started playback");
        var play=screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b->b.getMessage().getString().equals("Play clip")).findFirst().orElseThrow();
        play.onPress();
        check(opens==1 && plays==1,"Play did not deliver exactly one WAV to output");
        System.out.println("Selected note: zero fetches/plays for 50 ticks. Pressed Play clip: one open and one synthetic WAV reached the output boundary.");
    }
}
