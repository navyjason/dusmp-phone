package net.dusmp.phone;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import su.plo.voice.api.client.audio.capture.ClientActivation.Type;
import su.plo.voice.client.ModVoiceClient;
import su.plo.voice.client.config.VoiceClientConfig;
import su.plo.voice.client.config.capture.ConfigClientActivation;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;

/** Apply DuSMP's initial microphone preferences once per local Plasmo profile. */
final class VoiceDefaults {
    private static boolean checked;

    static void whenReady() {
        if(checked || !Calls.supported() || ModVoiceClient.INSTANCE==null)return;
        var config=ModVoiceClient.INSTANCE.getConfig();
        if(config==null || config.getConfigFile()==null)return;
        checked=true;
        try {
            migrate(config);
        } catch(IOException | RuntimeException error) {
            LogUtils.getLogger().warn("Could not save the initial DuSMP microphone settings",error);
        }
    }

    static void migrate(VoiceClientConfig config) throws IOException {
        var marker=config.getConfigFile().toPath().resolveSibling("dusmp-voice-defaults-v1.applied");
        if(Files.exists(marker))return;
        var voice=config.getVoice();
        if(voice.getMicrophoneVolume().isDefault())voice.getMicrophoneVolume().set(2.0);
        if(voice.getActivationThreshold().isDefault())voice.getActivationThreshold().set(-36.0);

        var activations=config.getActivations();
        var proximity=activations.getActivation(VoiceActivation.PROXIMITY_ID).orElseGet(ConfigClientActivation::new);
        // A custom toggle also expresses an existing preference for push-to-talk.
        if(proximity.isDefault()){
            proximity.getConfigType().set(Type.VOICE);
            activations.put(VoiceActivation.PROXIMITY_ID,proximity);
        }
        config.save(false);
        Files.createFile(marker);
    }
}
