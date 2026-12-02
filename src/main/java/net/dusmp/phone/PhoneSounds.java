package net.dusmp.phone;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sound.sampled.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.fml.loading.FMLPaths;

final class PhoneSounds {
    record Tone(String id,String label) {}
    static final List<Tone> TONES=List.of(new Tone("streetline","Streetline"), new Tone("glass","Glass bells"),
        new Tone("orbit","Orbit"), new Tone("duck","Pocket honk"), new Tone("boing","Spring boing"), new Tone("trumpet","Game over trumpet"), new Tone("imported","My ringtone"));
    private static final long FILE_LIMIT=8L*1024*1024;
    private static final int TIME_LIMIT=20;
    private static SoundInstance playing;
    private static volatile byte[] imported;
    private static boolean importing;

    private static Path file(){return FMLPaths.CONFIGDIR.get().resolve("duos-ringtone.wav");}
    static boolean hasImport(){return Files.isRegularFile(file());}
    static Tone selected(){
        String id=PhonePreferences.RINGTONE.get();
        return TONES.stream().filter(t->t.id.equals(id) && (!id.equals("imported") || hasImport())).findFirst().orElse(TONES.getFirst());
    }
    static void select(Tone tone){PhonePreferences.RINGTONE.set(tone.id);PhonePreferences.SPEC.save();}
    static void effect(String id){
        if(!Handset.silent && PhonePreferences.EFFECTS.get())play(id,0.29f);
    }
    static void notifyMessage(){if(!Handset.silent)play("notify",0.48f);}
    static void ring(){
        if(!Handset.silent && (playing==null || !Minecraft.getInstance().getSoundManager().isActive(playing)))preview(selected());
    }
    static void stop(){
        if(playing!=null){Minecraft.getInstance().getSoundManager().stop(playing);playing=null;}
    }
    private static ResourceLocation id(String key){return ResourceLocation.fromNamespaceAndPath("dusmp_phone",key);}
    private static SoundInstance play(String key,float volume){
        var sound=SimpleSoundInstance.forUI(SoundEvent.createVariableRangeEvent(id(key)),1f,volume);
        Minecraft.getInstance().getSoundManager().play(sound);
        return sound;
    }
    static void preview(Tone tone){
        stop();
        if(!tone.id.equals("imported") || !hasImport()){
            playing=play(tone.id.equals("imported")?"streetline":tone.id,0.60f);return;
        }
        playing=new SimpleSoundInstance(id("streetline"),SoundSource.MASTER,0.60f,1f,SoundInstance.createUnseededRandom(),
                false,0,SoundInstance.Attenuation.NONE,0,0,0,true) {
            @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers,Sound sound,boolean repeat) {
                return CompletableFuture.supplyAsync(()->{
                    try {
                        byte[] bytes=imported;
                        if(bytes==null)bytes=readBounded(file());
                        return wavStream(bytes);
                    }catch(Exception e){throw new CompletionException(e);}
                });
            }
        };
        Minecraft.getInstance().getSoundManager().play(playing);
    }

    static void importTone(Path source,java.util.function.Consumer<String> done){
        if(importing){done.accept("Finishing your ringtone import");return;}
        importing=true;
        CompletableFuture.supplyAsync(()->{
            try {
                byte[] wav=normalize(readBounded(source));
                Path target=file(),temp=Files.createTempFile(target.getParent(),"duos-tone-",".tmp");
                try{
                    Files.write(temp,wav);
                    try{Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                    catch(AtomicMoveNotSupportedException unsupported){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING);}
                }finally{Files.deleteIfExists(temp);}
                imported=wav;return "Ringtone imported";
            }catch(Exception e){return "Use an OGG or WAV up to 20 seconds and 8 MiB";}
        }).thenAcceptAsync(result->{
            importing=false;
            if(result.equals("Ringtone imported"))select(TONES.getLast());
            done.accept(result);
        },Minecraft.getInstance());
    }
    private static byte[] readBounded(Path path) throws IOException {
        if(!Files.isRegularFile(path) || Files.size(path)>FILE_LIMIT)throw new IOException("File size");
        try(var in=Files.newInputStream(path)){
            byte[] data=in.readNBytes((int)FILE_LIMIT+1);
            if(data.length>FILE_LIMIT)throw new IOException("File size");
            return data;
        }
    }

    static byte[] normalize(byte[] file) throws Exception {
        if(file.length<4 || file.length>FILE_LIMIT)throw new IOException("File size");
        boolean ogg=file[0]=='O' && file[1]=='g' && file[2]=='g' && file[3]=='S';
        try(var stream=ogg?new JOrbisAudioStream(new ByteArrayInputStream(file)):wavStream(file)){
            AudioFormat fmt=stream.getFormat();
            if(fmt.getSampleRate()<8000 || fmt.getSampleRate()>96000 || fmt.getChannels()<1 || fmt.getChannels()>2)
                throw new IOException("Unsupported format");
            int limit=Math.round(fmt.getSampleRate())*fmt.getFrameSize()*TIME_LIMIT;
            var pcm=new ByteArrayOutputStream();
            while(true){
                ByteBuffer chunk=stream.read(16384);
                if(!chunk.hasRemaining())break;
                if(pcm.size()+chunk.remaining()>limit)throw new IOException("Ringtone too long");
                byte[] bytes=new byte[chunk.remaining()];chunk.get(bytes);pcm.write(bytes);
            }
            if(pcm.size()==0)throw new IOException("Empty audio");
            var out=new ByteArrayOutputStream();
            try(var audio=new AudioInputStream(new ByteArrayInputStream(pcm.toByteArray()),fmt,pcm.size()/fmt.getFrameSize())){
                AudioSystem.write(audio,AudioFileFormat.Type.WAVE,out);
            }
            return out.toByteArray();
        }
    }
    private static AudioStream wavStream(byte[] bytes) throws Exception{
        var original=AudioSystem.getAudioInputStream(new ByteArrayInputStream(bytes));
        var fmt=original.getFormat();
        if(fmt.getChannels()<1 || fmt.getChannels()>2 || fmt.getSampleRate()<8000 || fmt.getSampleRate()>96000){
            original.close();throw new IOException("Unsupported format");
        }
        var pcm=new AudioFormat(fmt.getSampleRate(),16,fmt.getChannels(),true,false);
        var input=AudioSystem.getAudioInputStream(pcm,original);
        return new AudioStream(){
            public AudioFormat getFormat(){return pcm;}
            public ByteBuffer read(int size)throws IOException{
                byte[] chunk=input.readNBytes(Math.max(pcm.getFrameSize(),size/pcm.getFrameSize()*pcm.getFrameSize()));
                return ByteBuffer.allocateDirect(chunk.length).put(chunk).flip();
            }
            public void close()throws IOException{input.close();}
        };
    }
}
