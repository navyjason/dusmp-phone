package net.dusmp.phone;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** The handset has its own GUI scale. Keep the world HUD at the player's chosen scale. */
public final class HandsetScale {
    private HandsetScale() {}

    public static double scale(Screen screen, Window window) {
        double base = window.getGuiScale();
        if (base >= 3 || !PhoneWindow.handset(screen)) return base;
        // Keep a complete Minecraft GUI viewport even in windows too small to fit 3x.
        double fit = Math.min(window.getWidth() / 320.0, window.getHeight() / 240.0);
        return Math.max(base, Math.min(3.0, fit));
    }

    static void layout(ScreenEvent.Init.Pre event) {
        var screen = event.getScreen();
        if (!PhoneWindow.handset(screen)) return;
        var window = Handset.mc.getWindow();
        double scale = scale(screen,window);
        screen.width = (int)Math.ceil(window.getWidth() / scale);
        screen.height = (int)Math.ceil(window.getHeight() / scale);
    }

    public static int mouseWidth(int original) {
        var screen = Handset.mc.screen;
        return PhoneWindow.handset(screen) ? screen.width : original;
    }

    public static int mouseHeight(int original) {
        var screen = Handset.mc.screen;
        return PhoneWindow.handset(screen) ? screen.height : original;
    }
}
