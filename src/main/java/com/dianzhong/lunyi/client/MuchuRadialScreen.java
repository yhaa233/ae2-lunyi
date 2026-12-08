package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.MuchuPickaxe;
import com.dianzhong.lunyi.network.MuchuConfigPayload;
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
 * 暮初星夜轮盘：五个扇区分别控制精准采集、时运（1~255）、效率（1~255）、自动熔炼与全能工具（斧/铲/锄/剪）。
 * 选中或悬停时运/效率时底部显示等级拖动条与快捷预设；选中或悬停全能工具时底部显示斧头、铲子、锄头、剪刀独立开关。
 */
public final class MuchuRadialScreen extends Screen {
    private static final int SECTOR_COUNT = 5;
    private static final float SECTOR_ANGLE = 360.0f / SECTOR_COUNT; // 72°

    private static final int SECTOR_SILK = 0;       // 正上 (-90°)
    private static final int SECTOR_FORTUNE = 1;    // 右上 (-18°)
    private static final int SECTOR_EFFICIENCY = 2; // 右下 (+54°)
    private static final int SECTOR_SMELT = 3;      // 左下 (+126°)
    private static final int SECTOR_OMNI = 4;       // 左上 (+198°)

    private static final float INNER_RADIUS = 34.0f;
    private static final float OUTER_RADIUS = 102.0f;
    private static final int ARC_SEGMENTS = 24;
    private static final int SLIDER_WIDTH = 176;
    private static final int SLIDER_HEIGHT = 12;

    private static final ItemStack ICON_SILK = new ItemStack(Items.DIAMOND_ORE);
    private static final ItemStack ICON_FORTUNE = new ItemStack(Items.DIAMOND);
    private static final ItemStack ICON_EFFICIENCY = new ItemStack(Items.GOLDEN_PICKAXE);
    private static final ItemStack ICON_SMELT = new ItemStack(Items.BLAZE_POWDER);
    private static final ItemStack ICON_OMNI = new ItemStack(Items.SHEARS);

    private static final ItemStack ICON_AXE = new ItemStack(Items.NETHERITE_AXE);
    private static final ItemStack ICON_SHOVEL = new ItemStack(Items.NETHERITE_SHOVEL);
    private static final ItemStack ICON_HOE = new ItemStack(Items.NETHERITE_HOE);
    private static final ItemStack ICON_SHEARS = new ItemStack(Items.SHEARS);

    private static final int[] QUICK_PRESETS = {1, 5, 50, 100, 255};
    private static final int SUB_BTN_WIDTH = 66;
    private static final int SUB_BTN_HEIGHT = 24;
    private static final int SUB_BTN_GAP = 6;

    private final InteractionHand hand;
    private final long openedAtMs = System.currentTimeMillis();
    private MuchuPickaxe.Settings settings;
    private int hoveredSector = -1;
    /** 底部面板当前显示的调节区：SECTOR_FORTUNE / SECTOR_EFFICIENCY / SECTOR_OMNI。 */
    private int activeDetailSector = SECTOR_FORTUNE;
    private boolean draggingSlider;

    public MuchuRadialScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.muchu_radial"));
        this.hand = hand;
        this.settings = MuchuPickaxe.readSettings(stack);
        if (settings.efficiencyEnabled() && !settings.fortuneEnabled()) {
            this.activeDetailSector = SECTOR_EFFICIENCY;
        } else if (settings.activeOmniCount() > 0 && !settings.fortuneEnabled() && !settings.efficiencyEnabled()) {
            this.activeDetailSector = SECTOR_OMNI;
        }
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

    private void applySettings(MuchuPickaxe.Settings next) {
        if (next.equals(this.settings)) return;
        this.settings = next;
        ItemStack stack = currentStack();
        if (stack.is(ModItems.MUCHU.get())) {
            MuchuPickaxe.writeSettings(stack, next);
        }
        PacketDistributor.sendToServer(MuchuConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
    }

    private void playClick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.35F, 1.25F);
        }
    }

    private int sectorAt(double mouseX, double mouseY) {
        double dx = mouseX - centerX();
        double dy = mouseY - centerY();
        double dist = Math.hypot(dx, dy);
        if (dist < INNER_RADIUS || dist > OUTER_RADIUS + 10.0) {
            return -1;
        }
        double deg = Math.toDegrees(Math.atan2(dy, dx)) + 90.0;
        if (deg < 0) deg += 360.0;
        return ((int) Math.floor(((deg + SECTOR_ANGLE * 0.5) % 360.0) / SECTOR_ANGLE)) % SECTOR_COUNT;
    }

    private boolean isSectorEnabled(int sector) {
        return switch (sector) {
            case SECTOR_SILK -> settings.silkTouch();
            case SECTOR_FORTUNE -> settings.fortuneEnabled();
            case SECTOR_EFFICIENCY -> settings.efficiencyEnabled();
            case SECTOR_SMELT -> settings.autoSmelt();
            case SECTOR_OMNI -> settings.activeOmniCount() > 0;
            default -> false;
        };
    }

    private void toggleSector(int sector) {
        MuchuPickaxe.Settings next = switch (sector) {
            case SECTOR_SILK -> settings.withSilkTouch(!settings.silkTouch());
            case SECTOR_FORTUNE -> {
                activeDetailSector = SECTOR_FORTUNE;
                yield settings.withFortuneEnabled(!settings.fortuneEnabled());
            }
            case SECTOR_EFFICIENCY -> {
                activeDetailSector = SECTOR_EFFICIENCY;
                yield settings.withEfficiencyEnabled(!settings.efficiencyEnabled());
            }
            case SECTOR_SMELT -> settings.withAutoSmelt(!settings.autoSmelt());
            case SECTOR_OMNI -> {
                activeDetailSector = SECTOR_OMNI;
                yield settings.withOmniTool(!settings.omniTool());
            }
            default -> settings;
        };
        applySettings(next);
        playClick();
    }

    private void toggleOmniSubTool(int index) {
        MuchuPickaxe.Settings next = switch (index) {
            case 0 -> settings.withAxeEnabled(!settings.isAxeActive());
            case 1 -> settings.withShovelEnabled(!settings.isShovelActive());
            case 2 -> settings.withHoeEnabled(!settings.isHoeActive());
            case 3 -> settings.withShearsEnabled(!settings.isShearsActive());
            default -> settings;
        };
        applySettings(next);
        playClick();
    }

    private void adjustSectorLevel(int sector, int delta) {
        if (sector == SECTOR_FORTUNE) {
            activeDetailSector = SECTOR_FORTUNE;
            int nextLvl = MuchuPickaxe.clampLevel(settings.fortuneLevel() + delta);
            MuchuPickaxe.Settings next = settings.withFortuneLevel(nextLvl);
            if (!next.fortuneEnabled() && delta > 0) {
                next = next.withFortuneEnabled(true);
            }
            applySettings(next);
        } else if (sector == SECTOR_EFFICIENCY) {
            activeDetailSector = SECTOR_EFFICIENCY;
            int nextLvl = MuchuPickaxe.clampLevel(settings.efficiencyLevel() + delta);
            MuchuPickaxe.Settings next = settings.withEfficiencyLevel(nextLvl);
            if (!next.efficiencyEnabled() && delta > 0) {
                next = next.withEfficiencyEnabled(true);
            }
            applySettings(next);
        }
    }

    private void setActiveLevel(int level) {
        int clamped = MuchuPickaxe.clampLevel(level);
        if (activeDetailSector == SECTOR_FORTUNE) {
            MuchuPickaxe.Settings next = settings.withFortuneLevel(clamped);
            if (!next.fortuneEnabled()) next = next.withFortuneEnabled(true);
            applySettings(next);
        } else if (activeDetailSector == SECTOR_EFFICIENCY) {
            MuchuPickaxe.Settings next = settings.withEfficiencyLevel(clamped);
            if (!next.efficiencyEnabled()) next = next.withEfficiencyEnabled(true);
            applySettings(next);
        }
    }

    private int activeLevelValue() {
        return activeDetailSector == SECTOR_FORTUNE ? settings.fortuneLevel() : settings.efficiencyLevel();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ItemStack stack = currentStack();
        if (!stack.is(ModItems.MUCHU.get())) {
            this.onClose();
            return;
        }

        int cx = centerX();
        int cy = centerY();
        hoveredSector = sectorAt(mouseX, mouseY);
        if (hoveredSector == SECTOR_FORTUNE || hoveredSector == SECTOR_EFFICIENCY || hoveredSector == SECTOR_OMNI) {
            activeDetailSector = hoveredSector;
        }

        graphics.fill(0, 0, this.width, this.height, 0x55080514);
        graphics.drawCenteredString(this.font, this.title, cx, cy - (int) OUTER_RADIUS - 20, 0xFFE6DCFF);

        Matrix4f pose = graphics.pose().last().pose();
        for (int s = 0; s < SECTOR_COUNT; s++) {
            float midDeg = -90.0f + s * SECTOR_ANGLE;
            float startDeg = midDeg - SECTOR_ANGLE * 0.5f + 2.0f;
            float endDeg = midDeg + SECTOR_ANGLE * 0.5f - 2.0f;
            boolean enabled = isSectorEnabled(s);
            boolean hovered = (hoveredSector == s);

            int fillColor;
            int rimColor;
            if (enabled && hovered) {
                fillColor = 0xE633246A;
                rimColor = 0xFF9CE8FF;
            } else if (enabled) {
                fillColor = 0xD8221A4B;
                rimColor = 0xFF7B68EE;
            } else if (hovered) {
                fillColor = 0xD8241D3C;
                rimColor = 0xFFB8A9E8;
            } else {
                fillColor = 0xC4110D20;
                rimColor = 0xFF3E355E;
            }

            drawRingSector(pose, cx, cy, INNER_RADIUS + 2.0f, OUTER_RADIUS, startDeg, endDeg, fillColor);
            drawRingSector(pose, cx, cy, OUTER_RADIUS - 2.6f, OUTER_RADIUS + 0.6f, startDeg, endDeg, rimColor);
        }

        // 中心圆盘与暮初图标
        drawDisc(pose, cx, cy, INNER_RADIUS, 0xEE0D091A);
        drawRingSector(pose, cx, cy, INNER_RADIUS - 1.8f, INNER_RADIUS + 0.8f, 0.0f, 360.0f, 0xFF8C7AE6);
        graphics.renderItem(stack, cx - 8, cy - 8);

        // 五个扇区的图标、名称与状态文字
        drawSectorContent(graphics, cx, cy, SECTOR_SILK, ICON_SILK,
                Component.translatable("gui.ae2_lunyi.muchu.silk_touch"),
                statusText(settings.silkTouch()), settings.silkTouch());
        drawSectorContent(graphics, cx, cy, SECTOR_FORTUNE, ICON_FORTUNE,
                Component.translatable("gui.ae2_lunyi.muchu.fortune"),
                levelStatusText(settings.fortuneEnabled(), settings.fortuneLevel()), settings.fortuneEnabled());
        drawSectorContent(graphics, cx, cy, SECTOR_EFFICIENCY, ICON_EFFICIENCY,
                Component.translatable("gui.ae2_lunyi.muchu.efficiency"),
                levelStatusText(settings.efficiencyEnabled(), settings.efficiencyLevel()), settings.efficiencyEnabled());
        drawSectorContent(graphics, cx, cy, SECTOR_SMELT, ICON_SMELT,
                Component.translatable("gui.ae2_lunyi.muchu.auto_smelt"),
                statusText(settings.autoSmelt()), settings.autoSmelt());
        int omniCount = settings.activeOmniCount();
        Component omniStatus = omniCount > 0
                ? Component.literal(omniCount + "/4")
                : Component.translatable("gui.ae2_lunyi.muchu.off");
        drawSectorContent(graphics, cx, cy, SECTOR_OMNI, ICON_OMNI,
                Component.translatable("gui.ae2_lunyi.muchu.omni_tool"),
                omniStatus, omniCount > 0);

        if (activeDetailSector == SECTOR_OMNI) {
            renderOmniSubControls(graphics, mouseX, mouseY);
        } else {
            renderLevelControls(graphics, mouseX, mouseY);
        }

        graphics.drawCenteredString(this.font, Component.translatable("gui.ae2_lunyi.muchu.hint"),
                cx, presetBarTop() + 26, 0xFFB0A8C8);
    }

    private void drawSectorContent(GuiGraphics graphics, int cx, int cy, int sector, ItemStack icon,
                                   Component label, Component status, boolean enabled) {
        double midRad = Math.toRadians(-90.0 + sector * SECTOR_ANGLE);
        double r = (INNER_RADIUS + OUTER_RADIUS) * 0.52;
        int sx = cx + (int) Math.round(Math.cos(midRad) * r);
        int sy = cy + (int) Math.round(Math.sin(midRad) * r);

        graphics.renderItem(icon, sx - 8, sy - 16);
        graphics.drawCenteredString(this.font, label, sx, sy + 2, enabled ? 0xFFFFFFFF : 0xFFC0B8D8);
        graphics.drawCenteredString(this.font, status, sx, sy + 12, enabled ? 0xFF7CEEFF : 0xFF8880A0);
    }

    /** 底部全能工具子开关：斧头 / 铲子 / 锄头 / 剪刀，可逐项单独关闭或开启。 */
    private void renderOmniSubControls(GuiGraphics graphics, int mouseX, int mouseY) {
        int top = sliderTop();
        boolean anyOn = settings.activeOmniCount() > 0;
        Component header = Component.translatable("gui.ae2_lunyi.muchu.omni_detail");
        graphics.drawCenteredString(this.font, header, centerX(), top - 12,
                anyOn ? 0xFF9CE8FF : 0xFFAAA0C2);

        ItemStack[] icons = {ICON_AXE, ICON_SHOVEL, ICON_HOE, ICON_SHEARS};
        Component[] labels = {
                Component.translatable("gui.ae2_lunyi.muchu.tool.axe"),
                Component.translatable("gui.ae2_lunyi.muchu.tool.shovel"),
                Component.translatable("gui.ae2_lunyi.muchu.tool.hoe"),
                Component.translatable("gui.ae2_lunyi.muchu.tool.shears")
        };
        boolean[] active = {
                settings.isAxeActive(),
                settings.isShovelActive(),
                settings.isHoeActive(),
                settings.isShearsActive()
        };

        int totalW = 4 * SUB_BTN_WIDTH + 3 * SUB_BTN_GAP;
        int bx = centerX() - totalW / 2;
        int by = top + 2;
        for (int i = 0; i < 4; i++) {
            boolean hover = mouseX >= bx && mouseX < bx + SUB_BTN_WIDTH
                    && mouseY >= by && mouseY < by + SUB_BTN_HEIGHT;
            boolean on = active[i];
            int bg = on ? (hover ? 0xE63A2A78 : 0xD8241C52) : (hover ? 0xDD261F42 : 0xCC141024);
            int border = on ? (hover ? 0xFF9CE8FF : 0xFF7B68EE) : (hover ? 0xFF8C7AE6 : 0xFF443A68);

            graphics.fill(bx - 1, by - 1, bx + SUB_BTN_WIDTH + 1, by + SUB_BTN_HEIGHT + 1, border);
            graphics.fill(bx, by, bx + SUB_BTN_WIDTH, by + SUB_BTN_HEIGHT, bg);
            graphics.renderItem(icons[i], bx + 4, by + 4);
            graphics.drawString(this.font, labels[i], bx + 23, by + 4, on ? 0xFFFFFFFF : 0xFFAAA0C2, false);
            graphics.drawString(this.font, statusText(on), bx + 23, by + 14, on ? 0xFF7CEEFF : 0xFF807898, false);
            bx += SUB_BTN_WIDTH + SUB_BTN_GAP;
        }
    }

    private void renderLevelControls(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = sliderLeft();
        int top = sliderTop();
        int right = left + SLIDER_WIDTH;
        int level = activeLevelValue();
        boolean activeEnabled = activeDetailSector == SECTOR_FORTUNE
                ? settings.fortuneEnabled() : settings.efficiencyEnabled();

        Component labelKey = activeDetailSector == SECTOR_FORTUNE
                ? Component.translatable("gui.ae2_lunyi.muchu.fortune")
                : Component.translatable("gui.ae2_lunyi.muchu.efficiency");
        Component header = labelKey.copy()
                .append("  Lv.")
                .append(Integer.toString(level))
                .append(activeEnabled ? "" : " (")
                .append(activeEnabled ? Component.empty() : Component.translatable("gui.ae2_lunyi.muchu.off"))
                .append(activeEnabled ? "" : ")");
        graphics.drawCenteredString(this.font, header, centerX(), top - 12,
                activeEnabled ? 0xFF9CE8FF : 0xFFAAA0C2);

        graphics.fill(left - 1, top - 1, right + 1, top + SLIDER_HEIGHT + 1, 0xFF6B5BA8);
        graphics.fill(left, top, right, top + SLIDER_HEIGHT, 0xDD141024);
        float frac = (level - MuchuPickaxe.MIN_LEVEL) / (float) (MuchuPickaxe.MAX_LEVEL - MuchuPickaxe.MIN_LEVEL);
        int fillW = Math.round(frac * SLIDER_WIDTH);
        graphics.fill(left, top, left + fillW, top + SLIDER_HEIGHT, activeEnabled ? 0xFF6A5ACD : 0xFF443B66);
        int knobX = left + Mth.clamp(fillW - 2, 0, SLIDER_WIDTH - 4);
        graphics.fill(knobX, top - 2, knobX + 4, top + SLIDER_HEIGHT + 2, 0xFFE6F4FF);

        int btnW = 32;
        int gap = 4;
        int totalW = QUICK_PRESETS.length * btnW + (QUICK_PRESETS.length - 1) * gap;
        int bx = centerX() - totalW / 2;
        int by = presetBarTop();
        for (int preset : QUICK_PRESETS) {
            boolean hover = mouseX >= bx && mouseX < bx + btnW && mouseY >= by && mouseY < by + 16;
            boolean selected = level == preset && activeEnabled;
            int bg = selected ? 0xE63A2A78 : (hover ? 0xDD28204A : 0xCC151026);
            int border = selected ? 0xFF9CE8FF : (hover ? 0xFF8C7AE6 : 0xFF443A68);
            graphics.fill(bx - 1, by - 1, bx + btnW + 1, by + 17, border);
            graphics.fill(bx, by, bx + btnW, by + 16, bg);
            graphics.drawCenteredString(this.font, Integer.toString(preset), bx + btnW / 2, by + 4,
                    selected ? 0xFFFFFFFF : 0xFFD0C8EC);
            bx += btnW + gap;
        }
    }

    private static Component statusText(boolean enabled) {
        return Component.translatable(enabled ? "gui.ae2_lunyi.muchu.on" : "gui.ae2_lunyi.muchu.off");
    }

    private static Component levelStatusText(boolean enabled, int level) {
        if (enabled) {
            return Component.literal("Lv." + level);
        }
        return Component.translatable("gui.ae2_lunyi.muchu.off").append(" (").append(Integer.toString(level)).append(")");
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 右键扇区仅切换底部详情面板，不改变总开关
        if (button == 1) {
            int sector = sectorAt(mouseX, mouseY);
            if (sector == SECTOR_FORTUNE || sector == SECTOR_EFFICIENCY || sector == SECTOR_OMNI) {
                activeDetailSector = sector;
                playClick();
                return true;
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        if (activeDetailSector == SECTOR_OMNI) {
            int totalW = 4 * SUB_BTN_WIDTH + 3 * SUB_BTN_GAP;
            int bx = centerX() - totalW / 2;
            int by = sliderTop() + 2;
            for (int i = 0; i < 4; i++) {
                if (mouseX >= bx && mouseX < bx + SUB_BTN_WIDTH
                        && mouseY >= by && mouseY < by + SUB_BTN_HEIGHT) {
                    toggleOmniSubTool(i);
                    return true;
                }
                bx += SUB_BTN_WIDTH + SUB_BTN_GAP;
            }
        } else {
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
                    setActiveLevel(preset);
                    playClick();
                    return true;
                }
                bx += btnW + gap;
            }
        }

        int sector = sectorAt(mouseX, mouseY);
        if (sector >= 0) {
            toggleSector(sector);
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
        int level = MuchuPickaxe.MIN_LEVEL + Math.round(frac * (MuchuPickaxe.MAX_LEVEL - MuchuPickaxe.MIN_LEVEL));
        setActiveLevel(level);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0) return false;
        int step = hasControlDown() ? 50 : (hasShiftDown() ? 10 : 1);
        int delta = scrollY > 0 ? step : -step;
        int sector = sectorAt(mouseX, mouseY);
        if (sector == SECTOR_FORTUNE || sector == SECTOR_EFFICIENCY) {
            adjustSectorLevel(sector, delta);
            return true;
        }
        if (activeDetailSector == SECTOR_FORTUNE || activeDetailSector == SECTOR_EFFICIENCY) {
            adjustSectorLevel(activeDetailSector, delta);
            return true;
        }
        return false;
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
