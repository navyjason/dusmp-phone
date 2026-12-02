package net.dusmp.phone;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.sound.sampled.*;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC;
import su.plo.config.entry.BooleanConfigEntry;
import su.plo.config.entry.DoubleConfigEntry;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.audio.device.AlContextOutputDevice;
import su.plo.voice.api.client.audio.device.DeviceManager;
import su.plo.voice.api.client.config.ClientConfig;
import static net.dusmp.phone.VoiceRouteChecks.stub;
import static org.lwjgl.openal.ALC10.*;
import static org.lwjgl.openal.SOFTLoopback.*;

/** Renders through the production playback path into two silent OpenAL Soft loopback devices. */
public class VoiceNoteOutputCheck {
    static final LinkedBlockingQueue<Runnable> main = new LinkedBlockingQueue<>();
    static final int RATE = 48000;

    static class Output implements AutoCloseable {
        final long device;
        final long context;
        final AlContextOutputDevice plasmo;
        Output() {
            device = alcLoopbackOpenDeviceSOFT((CharSequence)null);
            require(device != 0, "Loopback output unavailable");
            context = alcCreateContext(device, new int[]{ALC_FORMAT_CHANNELS_SOFT, ALC_MONO_SOFT,
                    ALC_FORMAT_TYPE_SOFT, ALC_FLOAT_SOFT, ALC_FREQUENCY, RATE, 0});
            select();
            plasmo = (AlContextOutputDevice) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{AlContextOutputDevice.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getContextPointer" -> context;
                case "isOpen" -> true;
                case "runInContextAsync" -> CompletableFuture.runAsync(() -> {
                    select();
                    ((Runnable)args[0]).run();
                }, main::add);
                default -> throw new AssertionError(method.getName());
            });
        }
        void select() {
            require(context != 0 && alcMakeContextCurrent(context), "Output context unavailable");
            AL.createCapabilities(ALC.createCapabilities(device));
        }
        float peak() {
            select();
            float[] values = new float[4096];
            alcRenderSamplesSOFT(device, values, values.length);
            float peak = 0;
            for (float sample : values) peak = Math.max(peak, Math.abs(sample));
            return peak;
        }
        public void close() {
            alcMakeContextCurrent(0);
            alcDestroyContext(context);
            alcCloseDevice(device);
        }
    }

    static void require(boolean passed, String message) { if (!passed) throw new AssertionError(message); }
    static void drain() { for (Runnable r; (r = main.poll()) != null;) r.run(); }
    static byte[] note(int rate) throws Exception {
        byte[] pcm = new byte[rate * 2];
        for (int i = 0; i < rate; i++) {
            short sample = (short)(12000 * Math.sin(2 * Math.PI * 440 * i / rate));
            pcm[2*i] = (byte)sample;
            pcm[2*i+1] = (byte)(sample >> 8);
        }
        var wav = new ByteArrayOutputStream();
        try (var stream = new AudioInputStream(new ByteArrayInputStream(pcm), new AudioFormat(rate, 16, 1, true, false), rate)) {
            AudioSystem.write(stream, AudioFileFormat.Type.WAVE, wav);
        }
        return wav.toByteArray();
    }
    static void awaitDecode() throws InterruptedException {
        Runnable task = main.poll(5, TimeUnit.SECONDS);
        require(task != null, "No playback callback");
        task.run();
        drain();
    }
    public static void main(String[] args) throws Exception {
        var muted = new BooleanConfigEntry(false);
        var volume = new DoubleConfigEntry(1.0, 0.0, 2.0);
        var prefs = stub(ClientConfig.Voice.class, name -> name.equals("getDisabled") ? muted : volume);
        var config = stub(ClientConfig.class, name -> prefs);
        var errors = new ArrayList<String>();
        try (var headphones = new Output(); var speakers = new Output()) {
            var selected = new AlContextOutputDevice[]{headphones.plasmo};
            var manager = stub(DeviceManager.class, name -> Optional.ofNullable(selected[0]));
            var client = stub(PlasmoVoiceClient.class, name -> name.equals("getConfig") ? config : manager);
            require(speakers.peak() == 0 && headphones.peak() == 0, "Output before pressing Play");
            for (int rate : new int[]{16000, 22050}) {
                var data = note(rate);
                VoiceNotePlayback.play(data, client, main::add, errors::add);
                awaitDecode();
                require(errors.isEmpty(), "Failed to decode a supported clip");
                float loud = headphones.peak();
                require(loud > .2 && speakers.peak() == 0, "Clip routed to the wrong device");
                volume.set(.5);
                VoiceNotePlayback.tick(client); drain();
                headphones.peak(); // Allow OpenAL to interpolate the gain change.
                float quiet = headphones.peak();
                require(quiet > .45 * loud && quiet < .55 * loud, "Voice volume did not control the clip");
                muted.set(true);
                VoiceNotePlayback.tick(client); drain(); headphones.peak();
                require(headphones.peak() < .00001 && speakers.peak() == 0, "Deafening failed to stop playback");
                muted.set(false); volume.set(1.0);
            }
            VoiceNotePlayback.play(note(16000), client, main::add, errors::add); awaitDecode();
            selected[0] = speakers.plasmo;
            VoiceNotePlayback.tick(client); drain(); headphones.peak();
            require(headphones.peak() == 0 && speakers.peak() == 0, "Old clip carried over on device change");
            VoiceNotePlayback.play(note(16000), client, main::add, errors::add); awaitDecode();
            require(speakers.peak() > .2 && headphones.peak() == 0, "New output selection ignored");
            VoiceNotePlayback.stop(); drain(); speakers.peak();
            require(speakers.peak() == 0 && errors.isEmpty(), "Disconnect left a clip playing");
        }
        System.out.println("Both supported voice-note rates played only on the chosen output. Volume, deafen, device change and disconnect passed.");
    }
}
