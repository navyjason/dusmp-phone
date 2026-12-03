package net.dusmp.phone;

import net.neoforged.neoforge.common.ModConfigSpec;

final class PhonePreferences {
    private static final ModConfigSpec.Builder builder=new ModConfigSpec.Builder();
    static final ModConfigSpec.BooleanValue SILENT=builder.comment("Keep visual phone notifications and mute their sounds.").define("silent",false);
    static final ModConfigSpec.ConfigValue<String> RINGTONE=builder.comment("Incoming call tone on this device.").define("ringtone","streetline");
    static final ModConfigSpec.BooleanValue EFFECTS=builder.comment("Play sent-message and call activity sounds.").define("phoneEffects",true);
    static final ModConfigSpec.ConfigValue<String> PRIMARY=builder.define("phonePrimary","BANANA");
    static final ModConfigSpec.ConfigValue<String> ACCENT=builder.define("phoneAccent","GOLD");
    static final ModConfigSpec.ConfigValue<String> PAYBRO_PASSWORD_HASH=builder
            .comment("Local Paybro password hash used by Paybro login.")
            .define("paybroPasswordHash","");
    static final ModConfigSpec.EnumValue<PlayerPose> PLAYER_POSE=builder
            .comment("Pose of your player model on the phone home screen.")
            .defineEnum("homePlayerPose",PlayerPose.STAND);
    static final ModConfigSpec.DoubleValue WINDOW_X=builder.defineInRange("phonePositionX",0.5,0.0,1.0);
    static final ModConfigSpec.DoubleValue WINDOW_Y=builder.defineInRange("phonePositionY",0.5,0.0,1.0);
    static final ModConfigSpec SPEC=builder.build();
}
