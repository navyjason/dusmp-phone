package net.dusmp.phone;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class PlayerPoseScreen extends Screen implements PhoneWindow.Surface {
    private final Screen parent;
    private int x, y, w, h;
    private PlayerPreview preview;

    PlayerPoseScreen(Screen parent) {
        super(Component.literal("Sprite animation"));
        this.parent = parent;
    }

    @Override public void shiftPhone(int dx, int dy) { x += dx; y += dy; }

    @Override protected void init() {
        w = CallBanner.phoneWidth(width, height);
        h = CallBanner.contentHeight(height);
        x = PhoneWindow.x(width, w);
        y = CallBanner.contentY(height);
        addRenderableWidget(new DuOsButton(x+7, y+8, 17, 17, "Back", DuOsButton.Style.BACK, this::onClose));
        PlayerPose[] choices = PlayerPose.values();
        int rows = Math.ceilDiv(choices.length, 2);
        int buttonHeight = Math.clamp((h - 42) / (rows + 4), 12, 19);
        int controlsTop = y+h-23-rows*buttonHeight-(rows-1)*3;
        if (preview != null) preview.releaseSprite();
        preview = addRenderableWidget(new PlayerPreview(x+9, y+30, w-18, controlsTop-y-32));
        int half = (w-21)/2;
        for (int i = 0; i < choices.length; i++) {
            PlayerPose pose = choices[i];
            boolean selected = pose == PlayerPose.selected();
            int left = choices.length%2==1 && i==choices.length-1 ? x+(w-half)/2 : x+9+i%2*(half+3);
            var button = new DuOsButton(left, controlsTop+i/2*(buttonHeight+3), half, buttonHeight,
                    pose.label, selected ? DuOsButton.Style.PRIMARY : DuOsButton.Style.NORMAL, () -> choose(pose));
            if (selected) button.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("Selected")));
            addRenderableWidget(button);
        }
    }

    private void choose(PlayerPose pose) {
        if (pose == PlayerPose.selected()) return;
        PhonePreferences.PLAYER_POSE.set(pose);
        PhonePreferences.SPEC.save();
        boolean keyboard = minecraft.getLastInputType().isKeyboard();
        rebuildWidgets();
        if (keyboard) for (var child : children())
            if (child instanceof DuOsButton b && b.getMessage().getString().equals(pose.label)) setFocused(b);
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float delta) {}

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        DuOsTheme.handset(g, x, y, w, h);
        String title = font.width(getTitle()) <= w-57 ? getTitle().getString() : "Animation";
        DuOsTheme.title(g, x, y, w, title, AppTile.App.VOICE, false);
        super.render(g, mx, my, delta);
    }

    @Override public void removed() {
        if (preview != null) preview.releaseSprite();
        preview = null;
        super.removed();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
