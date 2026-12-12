package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.network.ScepterConfigPayload;
import com.dianzhong.lunyi.registry.ModItems;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄」按住模式键 弹出的模式切换轮盘：
 * <ul>
 *   <li>左侧扇区：工具模式（融合曜日与暮初全部功能，按 G 调参）；</li>
 *   <li>右侧扇区：创世模式（预留扩展）；</li>
 *   <li>按住模式键 移向目标模式后松开模式键 即自动确认切换，也支持直接左键点击，ESC 取消。</li>
 * </ul>
 */
public final class ScepterModeRadialScreen extends Screen {
    private static final float INNER_RADIUS = 38.0f;
    private static final float OUTER_RADIUS = 112.0f;
    private static final int ARC_SEGMENTS = 36;

    private static final ItemStack ICON_CREATION = new ItemStack(Items.NETHER_STAR);

    private final InteractionHand hand;
    private GoldenScepterItem.Settings settings;
    private GoldenScepterItem.Mode hoveredMode = null;
    private boolean finished = false;

    public ScepterModeRadialScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter_mode_radial"));
        this.hand = hand;
        this.settings = GoldenScepterItem.readSettings(stack);
    }

    private int centerX() {
        return this.width / 2;
    }

    private int centerY() {
        return this.height / 2;
    }

    private ItemStack currentStack() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return ItemStack.EMPTY;
        return mc.player.getItemInHand(hand);
    }

    private GoldenScepterItem.Mode modeAt(double mouseX, double mouseY) {
        double dx = mouseX - centerX();
        double dy = mouseY - centerY();
        double dist = Math.hypot(dx, dy);
        if (dist < 16.0 || dist > OUTER_RADIUS + 48.0) {
            return null;
        }
        return dx < 0.0 ? GoldenScepterItem.Mode.TOOL : GoldenScepterItem.Mode.CREATION;
    }

    private void commitMode(GoldenScepterItem.Mode mode) {
        if (finished) return;
        finished = true;
        if (mode != null && mode != settings.mode()) {
            GoldenScepterItem.Settings next = settings.withMode(mode);
            this.settings = next;
            ItemStack stack = currentStack();
            if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
                GoldenScepterItem.writeSettings(stack, next);
            }
            PacketDistributor.sendToServer(ScepterConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.75F,
                        mode == GoldenScepterItem.Mode.TOOL ? 1.15F : 1.40F);
                ChatFormatting color = mode == GoldenScepterItem.Mode.TOOL ? ChatFormatting.GOLD : ChatFormatting.AQUA;
                mc.player.displayClientMessage(
                        Component.translatable("message.ae2_lunyi.scepter.mode_switched",
                                Component.translatable(mode.translationKey).withStyle(color))
                                .withStyle(ChatFormatting.YELLOW),
                        true);
            }
        }
        this.onClose();
    }

    private boolean isModeKeyHeld() {
        Minecraft mc = Minecraft.getInstance();
        long window = mc.getWindow().getWindow();
        return GLFW.glfwGetKey(window, ClientSettings.scepterModeKey) == GLFW.GLFW_PRESS
                || ClientSettings.isModeKey(GLFW.GLFW_KEY_RIGHT_CONTROL) && GLFW.glfwGetKey(window, GLFW.GLFW_KEY_RIGHT_CONTROL) == GLFW.GLFW_PRESS;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ItemStack stack = currentStack();
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !stack.is(ModItems.GOLDEN_SCEPTER.get())) {
            this.onClose();
            return;
        }

        hoveredMode = modeAt(mouseX, mouseY);
        if (!isModeKeyHeld()) {
            commitMode(hoveredMode);
            return;
        }

        int cx = centerX();
        int cy = centerY();

        graphics.fill(0, 0, this.width, this.height, 0x550C0810);
        graphics.drawCenteredString(this.font, this.title, cx, cy - (int) OUTER_RADIUS - 22, 0xFFFFE4A8);

        Matrix4f pose = graphics.pose().last().pose();

        // 左侧半环：工具模式（94° ~ 266°）
        drawModeSector(pose, cx, cy, 94.0f, 266.0f,
                settings.mode() == GoldenScepterItem.Mode.TOOL,
                hoveredMode == GoldenScepterItem.Mode.TOOL,
                0xE64E310E, 0xD835210A, 0xFFFFD466, 0xFFE0A438);

        // 右侧半环：创世模式（-86° ~ 86°）
        drawModeSector(pose, cx, cy, -86.0f, 86.0f,
                settings.mode() == GoldenScepterItem.Mode.CREATION,
                hoveredMode == GoldenScepterItem.Mode.CREATION,
                0xE6143E52, 0xD80E2B3B, 0xFF7CEEFF, 0xFF4FB8D6);

        // 中心圆盘与世界权柄图标
        drawDisc(pose, cx, cy, INNER_RADIUS, 0xF0150E16);
        drawRingSector(pose, cx, cy, INNER_RADIUS - 2.0f, INNER_RADIUS + 0.8f, 0.0f, 360.0f, 0xFFFFCA58);
        graphics.renderItem(stack, cx - 8, cy - 11);
        graphics.drawCenteredString(this.font,
                Component.translatable(settings.mode().translationKey),
                cx, cy + 10,
                settings.mode() == GoldenScepterItem.Mode.TOOL ? 0xFFFFDF80 : 0xFF8BEBFF);

        // 左侧扇区内容：工具模式（曜日 + 暮初）
        int leftX = cx - (int) ((INNER_RADIUS + OUTER_RADIUS) * 0.50f);
        if (ModItems.YAORI.isBound() && ModItems.MUCHU.isBound()) {
            graphics.renderItem(new ItemStack(ModItems.YAORI.get()), leftX - 17, cy - 22);
            graphics.renderItem(new ItemStack(ModItems.MUCHU.get()), leftX + 1, cy - 22);
        } else {
            graphics.renderItem(new ItemStack(Items.NETHERITE_PICKAXE), leftX - 8, cy - 22);
        }
        boolean toolActive = settings.mode() == GoldenScepterItem.Mode.TOOL;
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.mode.tool"),
                leftX, cy + 0, toolActive || hoveredMode == GoldenScepterItem.Mode.TOOL ? 0xFFFFFFFF : 0xFFE0CFA8);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.mode.tool.desc"),
                leftX, cy + 12, toolActive ? 0xFFFFD86B : 0xFFB8A480);

        // 右侧扇区内容：创世模式
        int rightX = cx + (int) ((INNER_RADIUS + OUTER_RADIUS) * 0.50f);
        graphics.renderItem(ICON_CREATION, rightX - 8, cy - 22);
        boolean creationActive = settings.mode() == GoldenScepterItem.Mode.CREATION;
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.mode.creation"),
                rightX, cy + 0, creationActive || hoveredMode == GoldenScepterItem.Mode.CREATION ? 0xFFFFFFFF : 0xFFC0D8E4);
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.mode.creation.desc"),
                rightX, cy + 12, creationActive ? 0xFF7CEEFF : 0xFF88A8B8);

        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.mode_hint", ClientSettings.keyName(ClientSettings.scepterModeKey)),
                cx, cy + (int) OUTER_RADIUS + 16, 0xFFD8C49E);
    }

    private static void drawModeSector(Matrix4f pose, int cx, int cy, float startDeg, float endDeg,
                                       boolean selected, boolean hovered,
                                       int hoverFill, int activeFill, int hoverRim, int activeRim) {
        int fill;
        int rim;
        if (hovered) {
            fill = hoverFill;
            rim = hoverRim;
        } else if (selected) {
            fill = activeFill;
            rim = activeRim;
        } else {
            fill = 0xC816101B;
            rim = 0xFF4C3E58;
        }
        drawRingSector(pose, cx, cy, INNER_RADIUS + 2.5f, OUTER_RADIUS, startDeg, endDeg, fill);
        drawRingSector(pose, cx, cy, OUTER_RADIUS - 3.0f, OUTER_RADIUS + 0.8f, startDeg, endDeg, rim);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            GoldenScepterItem.Mode mode = modeAt(mouseX, mouseY);
            if (mode != null) {
                commitMode(mode);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            finished = true;
            this.onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (ClientSettings.isModeKey(keyCode)) {
            if (!isModeKeyHeld()) {
                commitMode(hoveredMode);
                return true;
            }
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static void drawRingSector(Matrix4f pose, float cx, float cy, float innerR, float outerR,
                                       float startDeg, float endDeg, int argb) {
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
            float t = i / (float) ARC_SEGMENTS;
            double rad = Math.toRadians(startDeg + (endDeg - startDeg) * t);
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
