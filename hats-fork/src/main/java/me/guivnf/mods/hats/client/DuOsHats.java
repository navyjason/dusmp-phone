package me.guivnf.mods.hats.client;

import java.util.Objects;
import java.util.UUID;
import me.guivnf.mods.hats.client.trade.ClientTradeState;
import me.guivnf.mods.hats.common.trade.TradeErrorType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Client presentation hooks for the DuSMP edition, December 2026. */
public final class DuOsHats {
    private DuOsHats() {}

    public interface Screens {
        void open();
        void openLauncher();
        default void openPlacement() {}
        default void tradeChanged() {}
        default void incomingOffer(UUID id) {}
        default void tradePartnerLeft(UUID partner) {}
        default void tradeResolved(boolean accepted, String otherName) {}
        default void tradeError(TradeErrorType type, String details) {}
    }

    private static Screens screens = new Screens() {
        public void open() { alert(Component.literal("Open Hats in the DuOS phone.")); }
        public void openLauncher() { open(); }
        public void tradePartnerLeft(UUID partner) {
            if (partner.equals(ClientTradeState.getActiveBuilderTarget())) {
                ClientTradeState.setActiveBuilderTarget(null);
                alert(Component.literal("Trade partner left your range."));
            }
        }
        public void tradeResolved(boolean accepted, String otherName) {
            alert(Component.literal("Trade with " + otherName + (accepted ? " accepted." : " declined.")));
        }
        public void tradeError(TradeErrorType type, String details) {
            alert(Component.translatable(type.messageKey(), details));
        }
    };
    @Nullable private static String launcherSelection;

    public static void install(Screens value) { screens = Objects.requireNonNull(value); }
    public static Screens screens() { return screens; }
    public static void open() { screens.open(); }
    public static void openLauncher() { screens.openLauncher(); }
    public static void selectLauncher(@Nullable String name) { launcherSelection = name; }
    @Nullable public static String selectedLauncher() { return launcherSelection; }

    private static void alert(Component message) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(message, true);
    }
}
