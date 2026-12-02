package net.dusmp.phone;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import su.plo.config.provider.toml.TomlConfiguration;
import su.plo.voice.api.client.audio.capture.ClientActivation.Type;
import su.plo.voice.api.util.AudioUtil;
import su.plo.voice.client.audio.filter.GainFilter;
import su.plo.voice.client.config.VoiceClientConfig;
import su.plo.voice.client.config.capture.ConfigClientActivation;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;

/** Exercise native Plasmo TOML defaults, migrations, overrides and microphone calibration. */
final class VoiceDefaultsChecks {
    private static VoiceClientConfig profile(Path path) throws IOException {
        Files.createDirectories(path.getParent());
        VoiceClientConfig config=Files.exists(path)?new TomlConfiguration().load(VoiceClientConfig.class,path.toFile()):new VoiceClientConfig();
        config.setConfigFile(path.toFile());
        return config;
    }

    private static ConfigClientActivation activation(VoiceClientConfig config) {
        return config.getActivations().getActivation(VoiceActivation.PROXIMITY_ID).orElseGet(ConfigClientActivation::new);
    }

    private static void assertProfile(VoiceClientConfig config,Type type,double gain,double threshold) {
        if(activation(config).getConfigType().value()!=type || config.getVoice().getMicrophoneVolume().value()!=gain ||
                config.getVoice().getActivationThreshold().value()!=threshold)
            throw new AssertionError("Unexpected voice preferences in "+config.getConfigFile());
    }

    static void run() throws IOException {
        Path root=Files.createTempDirectory("dusmp-voice-defaults");
        for(String scenario:new String[]{"fresh","stock","custom","partly-custom"}){
            var file=root.resolve(scenario).resolve("client.toml");
            var config=profile(file);
            assertProfile(config,Type.PUSH_TO_TALK,1.0,-30.0);
            if(scenario.equals("custom")){
                config.getVoice().getMicrophoneVolume().set(0.65);
                config.getVoice().getActivationThreshold().set(-43.0);
                config.getVoice().getInputDevice().set("fixture microphone");
                var existing=activation(config);existing.getConfigToggle().set(true);
                config.getActivations().put(VoiceActivation.PROXIMITY_ID,existing);
            }
            if(scenario.equals("partly-custom"))config.getVoice().getActivationThreshold().set(-24.0);
            if(!scenario.equals("fresh")){config.save(false);config=profile(file);}
            VoiceDefaults.migrate(config);
            var updated=profile(file);
            if(scenario.equals("custom")){
                assertProfile(updated,Type.PUSH_TO_TALK,0.65,-43.0);
                if(!activation(updated).getConfigToggle().value() || !"fixture microphone".equals(updated.getVoice().getInputDevice().value()))
                    throw new AssertionError("Custom device or activation toggle changed");
            }else assertProfile(updated,Type.VOICE,2.0,scenario.equals("partly-custom")?-24.0:-36.0);

            var prox=activation(updated);prox.getConfigType().set(Type.PUSH_TO_TALK);
            updated.getActivations().put(VoiceActivation.PROXIMITY_ID,prox);
            updated.getVoice().getMicrophoneVolume().set(1.0);updated.getVoice().getActivationThreshold().set(-30.0);
            updated.save(false);
            VoiceDefaults.migrate(profile(file));
            assertProfile(profile(file),Type.PUSH_TO_TALK,1.0,-30.0);
        }

        short[] quieter=new short[960];
        for(int i=0;i<quieter.length;i++)quieter[i]=(short)(4500*Math.sin(2*Math.PI*440*i/48000.0));
        if(AudioUtil.containsMinAudioLevel(quieter,-30.0) || !AudioUtil.containsMinAudioLevel(quieter,-36.0))
            throw new AssertionError("Lower threshold did not admit the quieter synthetic speech-band tone");
        var gain=profile(root.resolve("fresh/client.toml")).getVoice().getMicrophoneVolume();
        gain.set(2.0);
        var louder=new GainFilter(gain).process(null,quieter.clone());
        if(AudioUtil.getHighestAbsoluteSample(louder)!=2*AudioUtil.getHighestAbsoluteSample(quieter))
            throw new AssertionError("Plasmo gain did not double the sample peak");
        System.out.println("Verified fresh/stock/custom/partial Plasmo TOML, manual reset after restart, quieter raw activation and 2x outgoing level.");
    }
}
