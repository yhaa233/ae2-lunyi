package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem.SpaceSettings;
import com.dianzhong.lunyi.network.CaptureSpacePayload;
import com.dianzhong.lunyi.item.SpacePocketStorage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class SpaceCaptureNameScreen extends Screen {
    private final boolean offhand;
    private final SpaceSettings region;
    private EditBox field;
    private Button confirm;

    SpaceCaptureNameScreen(boolean offhand, SpaceSettings region) {
        super(Component.translatable("gui.ae2_lunyi.scepter.space.capture_name"));
        this.offhand = offhand;
        this.region = region;
    }

    @Override
    protected void init() {
        int x = width / 2 - 100;
        int y = height / 2;
        String previous = field == null ? "" : field.getValue();
        field = addRenderableWidget(new EditBox(font, x, y - 10, 200, 20, title));
        field.setMaxLength(SpacePocketStorage.MAX_NAME_LENGTH);
        confirm = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> submit())
                .bounds(x + 104, y + 18, 96, 20).build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> onClose())
                .bounds(x, y + 18, 96, 20).build());
        field.setResponder(value -> confirm.active = !value.isBlank());
        field.setValue(previous);
        confirm.active = !previous.isBlank();
        setInitialFocus(field);
    }

    private void submit() {
        if (!confirm.active) return;
        confirm.active = false;
        PacketDistributor.sendToServer(new CaptureSpacePayload(offhand, region.pos1().dimension().location(),
                region.pos1().pos(), region.pos2().pos(), field.getValue().strip()));
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (field.isFocused() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            submit();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 29, 0xffffdc91);
    }
}
