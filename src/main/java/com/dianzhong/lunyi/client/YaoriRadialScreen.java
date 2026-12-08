package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.YaoriSword;
import com.dianzhong.lunyi.network.YaoriConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * 曜日日轮轮盘：联机任意玩家手持曜日按 G 打开，可随时开关抢夺并调节 1~255 等级。
 */
public final class YaoriRadialScreen extends Screen {
    private static final float INNER_RADIUS = 32.0f;
    private static final float OUTER_RADIUS = 88.0f;
    private static final int ARC_SEGMENTS = 48;
    private static final int SLIDER_WIDTH = 176;
    private static final int SLIDER_HEIGHT = 12;

    private static final ItemStack ICON_LOOTING = new ItemStack(Items.NETHER_STAR);
    private static final int[] QUICK_PRESETS = {1, 3, 50, 100, 255};

    private final InteractionHand hand;
    private final long openedAtMs = System.currentTimeMillis();
    private YaoriSword.Settings settings;
    private boolean draggingSlider;

    public YaoriRadialScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.yaori_radial"));
        this.hand = hand;
        this.settings = YaoriSword.readSettings(stack);
    }

    private int centerX() {
        return this.width / 2;
    }

    private int centerY() {
        return this.height / 2 - 16;
    }

    private int sliderLeft() {
        return centerX() - SLIDER_WIDTH / 2;
    }

    private int sliderTop() {
        return centerY() + (int) OUTER_RADIUS + 26;
    }

    private int presetBarTop() {
        return sliderTop() + 18;
    }

    private ItemStack currentStack() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return ItemStack.EMPTY;
        return mc.player.getItemInHand(hand);
    }

    private void applySettings(YaoriSword.Settings next) {
        if (next.equals(this.settings)) return;
        this.settings = next;
        ItemStack stack = currentStack();
        if (stack.is(ModItems.YAORI.get())) {
            YaoriSword.writeSettings(stack, next);
        }
        PacketDistributor.sendToServer(YaoriConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
    }

    private void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.35F, 1.25F);
        }
    }

    private boolean isInRing(double mouseX, double mouseY) {
        double dist = Math.hypot(mouseX - centerX(), mouseY - centerY());
        return dist >= INNER_RADIUS && dist <= OUTER_RADIUS + 10.0;
    }

    private void setLevel(int level) {
        int clamped = YaoriSword.clampLootingLevel(level);
        YaoriSword.Settings next = settings.withLootingLevel(clamped);
        if (!next.lootingEnabled()) {
            next = next.withLootingEnabled(true);
        }
        applySettings(next);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ItemStack stack = currentStack();
        if (!stack.is(ModItems.YAORI.get())) {
            this.onClose();
            return;
        }

        int cx = centerX();
        int cy = centerY();
        boolean hovered = isInRing(mouseX, mouseY);
        boolean enabled = settings.lootingEnabled();

        graphics.fill(0, 0, this.width, this.height, 0x55140608);
        graphics.drawCenteredString(this.font, this.title, cx, cy - (int) OUTER_RADIUS - 20, 0xFFFFE5A8);

        int fillColor;
        int rimColor;
        if (enabled && hovered) {
            fillColor = 0xE65C1A24;
            rimColor = 0xFFFFDF73;
        } else if (enabled) {
            fillColor = 0xD844121B;
            rimColor = 0xFFFFAE34;
        } else if (hovered) {
            fillColor = 0xD8361922;
            rimColor = 0xFFD89AA8;
        } else {
            fillColor = 0xC41D0B12;
            rimColor = 0xFF663844;
        }

        Matrix4f pose = graphics.pose().last().pose();
        drawRing(pose, cx, cy, INNER_RADIUS + 2.0f, OUTER_RADIUS, fillColor);
        drawRing(pose, cx, cy, OUTER_RADIUS - 2.6f, OUTER_RADIUS + 0.6f, rimColor);

        // 中心日轮盘与曜日图标
        drawDisc(pose, cx, cy, INNER_RADIUS, 0xEE18080D);
        drawRing(pose, cx, cy, INNER_RADIUS - 1.8f, INNER_RADIUS + 0.8f, 0xFFFFB84D);
        graphics.renderItem(stack, cx - 8, cy - 8);

        // 环顶图标与环底状态文字
        int topY = cy - (int) ((INNER_RADIUS + OUTER_RADIUS) * 0.52f);
        graphics.renderItem(ICON_LOOTING, cx - 8, topY - 12);
        graphics.drawCenteredString(this.font, Component.translatable("enchantment.minecraft.looting"),
                cx, topY + 6, enabled ? 0xFFFFF3CC : 0xFFC8B4B8);

        int botY = cy + (int) ((INNER_RADIUS + OUTER_RADIUS) * 0.48f);
        Component status = enabled
                ? Component.literal("Lv." + settings.lootingLevel())
                : Component.translatable("gui.ae2_lunyi.muchu.off")
                        .append(" (").append(Integer.toString(settings.lootingLevel())).append(")");
        graphics.drawCenteredString(this.font, status, cx, botY - 4, enabled ? 0xFFFFD866 : 0xFF998088);

        renderLevelControls(graphics, mouseX, mouseY);

        graphics.drawCenteredString(this.font, Component.translatable("gui.ae2_lunyi.yaori.hint"),
                cx, presetBarTop() + 24, 0xFFCBB4A8);
    }

    private void renderLevelControls(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = sliderLeft();
        int top = sliderTop();
        int right = left + SLIDER_WIDTH;
        int level = settings.lootingLevel();
        boolean enabled = settings.lootingEnabled();

        Component header = Component.translatable("enchantment.minecraft.looting").copy()
                .append("  Lv.")
                .append(Integer.toString(level))
                .append(enabled ? "" : " (")
                .append(enabled ? Component.empty() : Component.translatable("gui.ae2_lunyi.muchu.off"))
                .append(enabled ? "" : ")");
        graphics.drawCenteredString(this.font, header, centerX(), top - 12,
                enabled ? 0xFFFFD866 : 0xFFB8A0A4);

        graphics.fill(left - 1, top - 1, right + 1, top + SLIDER_HEIGHT + 1, 0xFFB86B35);
        graphics.fill(left, top, right, top + SLIDER_HEIGHT, 0xDD200C10);
        float frac = (level - YaoriSword.MIN_LOOTING_LEVEL)
                / (float) (YaoriSword.LOOTING_LEVEL - YaoriSword.MIN_LOOTING_LEVEL);
        int fillW = Math.round(frac * SLIDER_WIDTH);
        graphics.fill(left, top, left + fillW, top + SLIDER_HEIGHT, enabled ? 0xFFD96B27 : 0xFF5A343B);
        int knobX = left + Mth.clamp(fillW - 2, 0, SLIDER_WIDTH - 4);
        graphics.fill(knobX, top - 2, knobX + 4, top + SLIDER_HEIGHT + 2, 0xFFFFF2C2);

        int btnW = 32;
        int gap = 4;
        int totalW = QUICK_PRESETS.length * btnW + (QUICK_PRESETS.length - 1) * gap;
        int bx = centerX() - totalW / 2;
        int by = presetBarTop();
        for (int preset : QUICK_PRESETS) {
            boolean hover = mouseX >= bx && mouseX < bx + btnW && mouseY >= by && mouseY < by + 16;
            boolean selected = level == preset && enabled;
            int bg = selected ? 0xE67A2820 : (hover ? 0xDD4A1E24 : 0xCC220D12);
            int border = selected ? 0xFFFFDF73 : (hover ? 0xFFE6984C : 0xFF6B3A42);
            graphics.fill(bx - 1, by - 1, bx + btnW + 1, by + 17, border);
            graphics.fill(bx, by, bx + btnW, by + 16, bg);
            graphics.drawCenteredString(this.font, Integer.toString(preset), bx + btnW / 2, by + 4,
                    selected ? 0xFFFFFFFF : 0xFFE8D0C8);
            bx += btnW + gap;
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        int sLeft = sliderLeft();
        int sTop = sliderTop();
        if (mouseX >= sLeft - 4 && mouseX <= sLeft + SLIDER_WIDTH + 4
                && mouseY >= sTop - 4 && mouseY <= sTop + SLIDER_HEIGHT + 4) {
            draggingSlider = true;
            updateSliderFromMouse(mouseX);
            playClick();
            return true;
        }

        int btnW = 32;
        int gap = 4;
        int totalW = QUICK_PRESETS.length * btnW + (QUICK_PRESETS.length - 1) * gap;
        int bx = centerX() - totalW / 2;
        int by = presetBarTop();
        for (int preset : QUICK_PRESETS) {
            if (mouseX >= bx && mouseX < bx + btnW && mouseY >= by && mouseY < by + 16) {
                setLevel(preset);
                playClick();
                return true;
            }
            bx += btnW + gap;
        }

        if (isInRing(mouseX, mouseY)) {
            applySettings(settings.withLootingEnabled(!settings.lootingEnabled()));
            playClick();
            return true;
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingSlider && button == 0) {
            updateSliderFromMouse(mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingSlider && button == 0) {
            draggingSlider = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void updateSliderFromMouse(double mouseX) {
        float frac = (float) Mth.clamp((mouseX - sliderLeft()) / SLIDER_WIDTH, 0.0, 1.0);
        int level = YaoriSword.MIN_LOOTING_LEVEL
                + Math.round(frac * (YaoriSword.LOOTING_LEVEL - YaoriSword.MIN_LOOTING_LEVEL));
        setLevel(level);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0) return false;
        int step = hasControlDown() ? 50 : (hasShiftDown() ? 10 : 1);
        int delta = scrollY > 0 ? step : -step;
        int nextLvl = YaoriSword.clampLootingLevel(settings.lootingLevel() + delta);
        YaoriSword.Settings next = settings.withLootingLevel(nextLvl);
        if (!next.lootingEnabled() && delta > 0) {
            next = next.withLootingEnabled(true);
        }
        applySettings(next);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE
                || (System.currentTimeMillis() - openedAtMs >= 120L
                && ModKeyMappings.MUCHU_RADIAL.matches(keyCode, scanCode))) {
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void drawRing(Matrix4f pose, float cx, float cy, float innerR, float outerR, int argb) {
        float a = ((argb >>> 24) & 0xFF) / 255.0f;
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float g = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= ARC_SEGMENTS; i++) {
            double rad = Math.PI * 2.0 * i / ARC_SEGMENTS;
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            buffer.addVertex(pose, cx + cos * outerR, cy + sin * outerR, 0.0f).setColor(r, g, b, a);
            buffer.addVertex(pose, cx + cos * innerR, cy + sin * innerR, 0.0f).setColor(r, g, b, a);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void drawDisc(Matrix4f pose, float cx, float cy, float radius, int argb) {
        float a = ((argb >>> 24) & 0xFF) / 255.0f;
        float r = ((argb >>> 16) & 0xFF) / 255.0f;
        float g = ((argb >>> 8) & 0xFF) / 255.0f;
        float b = (argb & 0xFF) / 255.0f;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);

        var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        buffer.addVertex(pose, cx, cy, 0.0f).setColor(r, g, b, a);
        int segs = 36;
        for (int i = 0; i <= segs; i++) {
            double rad = Math.PI * 2.0 * i / segs;
            buffer.addVertex(pose, cx + (float) Math.cos(rad) * radius, cy + (float) Math.sin(rad) * radius, 0.0f)
                    .setColor(r, g, b, a);
        }
        BufferUploader.drawWithShader(buffer.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }
}
