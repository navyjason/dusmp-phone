package net.dusmp.phone;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.audio.device.AlContextOutputDevice;

import static org.lwjgl.openal.AL10.*;

/** Plays one reviewed or received note through the listener's selected Plasmo device. */
final class VoiceNotePlayback {
    private static volatile VoiceNotePlayback active;
    private final AlContextOutputDevice device;
    private final long context;
    private final Executor main;
    private final Consumer<String> notify;
    private boolean updatePending;
    // Source and buffer are accessed exclusively on the selected device's OpenAL executor.
    private int source;
    private int buffer;

    private VoiceNotePlayback(AlContextOutputDevice device, Executor main, Consumer<String> notify) {
        this.device = device;
        this.context = device.getContextPointer();
        this.main = main;
        this.notify = notify;
    }

    static void play(byte[] data, PlasmoVoiceClient voice, Executor main, Consumer<String> notify) {
        stop();
        if (voice == null || voice.getConfig().getVoice().getDisabled().value()) {
            notify.accept("Enable voice audio to play this clip");
            return;
        }
        var device = voice.getDeviceManager().getOutputDevice().filter(AlContextOutputDevice::isOpen);
        if (device.isEmpty()) {
            notify.accept("Select an output device in Voice settings");
            return;
        }
        var note = new VoiceNotePlayback(device.get(), main, notify);
        active = note;
        float volume = voice.getConfig().getVoice().getVolume().value().floatValue();
        note.updatePending = true;
        CompletableFuture.supplyAsync(() -> decode(data)).thenCompose(audio ->
            note.device.runInContextAsync(() -> {
                if (active == note && note.sameContext()) note.start(audio, volume);
            })
        ).whenCompleteAsync((done, error) -> note.completed(error), main);
    }

    static void tick(PlasmoVoiceClient voice) {
        var note = active;
        if (note == null) return;
        if (voice == null || voice.getConfig().getVoice().getDisabled().value()
                || voice.getDeviceManager().getOutputDevice().orElse(null) != note.device || !note.sameContext()) {
            stop();
            return;
        }
        if (note.updatePending) return;
        note.updatePending = true;
        float volume = voice.getConfig().getVoice().getVolume().value().floatValue();
        note.device.runInContextAsync(() -> {
            if (active != note || !note.sameContext()) return;
            if (alGetSourcei(note.source, AL_SOURCE_STATE) == AL_STOPPED) {
                note.release();
                note.main.execute(() -> { if (active == note) active = null; });
            } else {
                alSourcef(note.source, AL_GAIN, volume);
            }
        }).whenCompleteAsync((done, error) -> note.completed(error), note.main);
    }

    static void stop() {
        var note = active;
        active = null;
        if (note != null && note.sameContext()) {
            note.device.runInContextAsync(() -> { if (note.sameContext()) note.release(); });
        }
    }

    private boolean sameContext() {
        return device.isOpen() && context != 0 && device.getContextPointer() == context;
    }

    private void completed(Throwable error) {
        if (active != this) return;
        updatePending = false;
        if (error != null) {
            stop();
            notify.accept("Could not play this voice clip");
        }
    }

    record Audio(short[] samples, int rate) {}

    static Audio decode(byte[] data) {
        try (var stream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(data))) {
            var format = stream.getFormat();
            int rate = (int) format.getSampleRate();
            long frames = stream.getFrameLength();
            if (!AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding()) || format.getChannels() != 1
                    || format.getSampleSizeInBits() != 16 || (rate != 16000 && rate != 22050)
                    || frames <= 0 || frames > 60L * rate) throw new IllegalArgumentException("Invalid voice clip");
            int size = Math.toIntExact(frames * 2);
            byte[] pcm = stream.readNBytes(size);
            if (pcm.length != size) throw new IllegalArgumentException("Incomplete voice clip");
            var samples = new short[(int)frames];
            ByteBuffer.wrap(pcm).order(format.isBigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN)
                    .asShortBuffer().get(samples);
            return new Audio(samples, rate);
        } catch (IOException | UnsupportedAudioFileException e) {
            throw new IllegalArgumentException("Unreadable voice clip", e);
        }
    }

    private void start(Audio audio, float volume) {
        buffer = alGenBuffers();
        source = alGenSources();
        if (source == 0 || buffer == 0) throw new IllegalStateException("Output device is busy");
        alBufferData(buffer, AL_FORMAT_MONO16, audio.samples(), audio.rate());
        alSourcei(source, AL_SOURCE_RELATIVE, AL_TRUE);
        alSourcei(source, AL_BUFFER, buffer);
        alSourcef(source, AL_GAIN, volume);
        alSourcePlay(source);
        if (alGetSourcei(source, AL_SOURCE_STATE) == AL_INITIAL) throw new IllegalStateException("Output failed");
    }

    private void release() {
        if (source != 0) { alDeleteSources(source); source = 0; }
        if (buffer != 0) { alDeleteBuffers(buffer); buffer = 0; }
    }
}
