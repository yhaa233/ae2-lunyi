package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.network.ScepterConfigPayload;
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
import net.minecraft.core.GlobalPos;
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
 * 「世界权柄 · 工具模式」全金色 11 扇区融合轮盘：
 * <ul>
 *   <li>精准采集 / 时运 (1~255) / 效率 (1~255) / 抢夺 (1~255) / 斩首 / 捕捉 / 击杀友好生物 / 掉落收集（挖掘与战利品分别选默认·背包·AE）/ AE 自动连接 / 自动熔炼 / 全能工具（斧·铲·锄·剪逐项开关）。</li>
 * </ul>
 */
public final class ScepterToolRadialScreen extends Screen {
    private static final int SECTOR_COUNT = 11;
    private static final float SECTOR_ANGLE = 360.0f / SECTOR_COUNT;

    private static final int SECTOR_SILK = 0;          // 正上 (-90°)
    private static final int SECTOR_FORTUNE = 1;
    private static final int SECTOR_EFFICIENCY = 2;
    private static final int SECTOR_LOOTING = 3;
    private static final int SECTOR_BEHEADING = 4;     // 斩首（掉落生物头颅）
    private static final int SECTOR_CAPTURING = 5;     // 捕捉（掉落生物刷怪蛋）
    private static final int SECTOR_KILL_FRIENDLY = 6; // 日蚀斩是否击杀友好生物
    private static final int SECTOR_DROPS = 7;         // 掉落收集（挖掘/战利品分开）
    private static final int SECTOR_AE_LINK = 8;       // AE 无线自动连接开关
    private static final int SECTOR_SMELT = 9;
    private static final int SECTOR_OMNI = 10;

    private static final float INNER_RADIUS = 38.0f;
    private static final float OUTER_RADIUS = 120.0f;
    private static final int ARC_SEGMENTS = 24;
    private static final int SLIDER_WIDTH = 188;
    private static final int SLIDER_HEIGHT = 12;

    private static final ItemStack ICON_SILK = new ItemStack(Items.DIAMOND_ORE);
    private static final ItemStack ICON_FORTUNE = new ItemStack(Items.DIAMOND);
    private static final ItemStack ICON_EFFICIENCY = new ItemStack(Items.GOLDEN_PICKAXE);
    private static final ItemStack ICON_LOOTING = new ItemStack(Items.NETHERITE_SWORD);
    private static final ItemStack ICON_BEHEADING = new ItemStack(Items.WITHER_SKELETON_SKULL);
    private static final ItemStack ICON_CAPTURING = new ItemStack(Items.ZOMBIE_SPAWN_EGG);
    private static final ItemStack ICON_KILL_FRIENDLY = new ItemStack(Items.POPPY);
    private static final ItemStack ICON_DROPS = new ItemStack(Items.ENDER_CHEST);
    private static final ItemStack ICON_AE_LINK = new ItemStack(Items.END_CRYSTAL);
    private static final ItemStack ICON_SMELT = new ItemStack(Items.BLAZE_POWDER);
    private static final ItemStack ICON_OMNI = new ItemStack(Items.SHEARS);

    private static final ItemStack ICON_AXE = new ItemStack(Items.NETHERITE_AXE);
    private static final ItemStack ICON_SHOVEL = new ItemStack(Items.NETHERITE_SHOVEL);
    private static final ItemStack ICON_HOE = new ItemStack(Items.NETHERITE_HOE);
    private static final ItemStack ICON_SHEARS = new ItemStack(Items.SHEARS);

    private static final ItemStack ICON_MINING_DROP = new ItemStack(Items.NETHERITE_PICKAXE);
    private static final ItemStack ICON_LOOT_DROP = new ItemStack(Items.NETHERITE_SWORD);

    private static final int[] TOOL_PRESETS = {1, 5, 50, 100, 255};
    private static final int[] LOOTING_PRESETS = {1, 3, 50, 100, 255};
    private static final int SUB_BTN_WIDTH = 66;
    private static final int SUB_BTN_HEIGHT = 24;
    private static final int SUB_BTN_GAP = 6;
    private static final int DROP_BTN_WIDTH = 128;
    private static final int DROP_BTN_HEIGHT = 26;
    private static final int DROP_BTN_GAP = 10;
    private static final int AE_BTN_WIDTH = 200;
    private static final int AE_BTN_HEIGHT = 22;

    private final InteractionHand hand;
    private final long openedAtMs = System.currentTimeMillis();
    private GoldenScepterItem.Settings settings;
    private int hoveredSector = -1;
    /** 底部详情面板当前显示的扇区：SECTOR_FORTUNE / SECTOR_EFFICIENCY / SECTOR_LOOTING / SECTOR_DROPS / SECTOR_OMNI。 */
    private int activeDetailSector = SECTOR_LOOTING;
    private boolean draggingSlider;

    public ScepterToolRadialScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter_tool_radial"));
        this.hand = hand;
        this.settings = GoldenScepterItem.readSettings(stack);
        if (settings.hasAnyDropRouting()) {
            this.activeDetailSector = SECTOR_DROPS;
        } else if (settings.fortuneEnabled()) {
            this.activeDetailSector = SECTOR_FORTUNE;
        } else if (settings.efficiencyEnabled()) {
            this.activeDetailSector = SECTOR_EFFICIENCY;
        } else if (settings.lootingEnabled()) {
            this.activeDetailSector = SECTOR_LOOTING;
        } else if (settings.activeOmniCount() > 0) {
            this.activeDetailSector = SECTOR_OMNI;
        }
    }

    private int centerX() {
        return this.width / 2;
    }

    private int centerY() {
        return this.height / 2 - 20;
    }

    private int sliderLeft() {
        return centerX() - SLIDER_WIDTH / 2;
    }

    private int sliderTop() {
        return centerY() + (int) OUTER_RADIUS + 22;
    }

    private int presetBarTop() {
        return sliderTop() + 18;
    }

    private ItemStack currentStack() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return ItemStack.EMPTY;
        return mc.player.getItemInHand(hand);
    }

    private void applySettings(GoldenScepterItem.Settings next) {
        if (next.equals(this.settings)) return;
        this.settings = next;
        ItemStack stack = currentStack();
        if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
            GoldenScepterItem.writeSettings(stack, next);
        }
        PacketDistributor.sendToServer(ScepterConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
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

    private boolean isDetailSector(int sector) {
        return sector == SECTOR_FORTUNE || sector == SECTOR_EFFICIENCY
                || sector == SECTOR_LOOTING || sector == SECTOR_BEHEADING
                || sector == SECTOR_CAPTURING || sector == SECTOR_KILL_FRIENDLY
                || sector == SECTOR_DROPS || sector == SECTOR_AE_LINK
                || sector == SECTOR_OMNI;
    }

    private boolean isLevelSector(int sector) {
        return sector == SECTOR_FORTUNE || sector == SECTOR_EFFICIENCY || sector == SECTOR_LOOTING;
    }

    private boolean isSectorEnabled(int sector) {
        return switch (sector) {
            case SECTOR_SILK -> settings.silkTouch();
            case SECTOR_FORTUNE -> settings.fortuneEnabled();
            case SECTOR_EFFICIENCY -> settings.efficiencyEnabled();
            case SECTOR_LOOTING -> settings.lootingEnabled();
            case SECTOR_BEHEADING -> settings.beheading();
            case SECTOR_CAPTURING -> settings.capturing();
            case SECTOR_KILL_FRIENDLY -> settings.killFriendlyMobs();
            case SECTOR_DROPS -> settings.hasAnyDropRouting();
            case SECTOR_AE_LINK -> settings.aeAutoConnect();
            case SECTOR_SMELT -> settings.autoSmelt();
            case SECTOR_OMNI -> settings.activeOmniCount() > 0;
            default -> false;
        };
    }

    private void toggleSector(int sector) {
        GoldenScepterItem.Settings next = switch (sector) {
            case SECTOR_SILK -> settings.withSilkTouch(!settings.silkTouch());
            case SECTOR_FORTUNE -> {
                activeDetailSector = SECTOR_FORTUNE;
                yield settings.withFortuneEnabled(!settings.fortuneEnabled());
            }
            case SECTOR_EFFICIENCY -> {
                activeDetailSector = SECTOR_EFFICIENCY;
                yield settings.withEfficiencyEnabled(!settings.efficiencyEnabled());
            }
            case SECTOR_LOOTING -> {
                activeDetailSector = SECTOR_LOOTING;
                yield settings.withLootingEnabled(!settings.lootingEnabled());
            }
            case SECTOR_BEHEADING -> {
                activeDetailSector = SECTOR_BEHEADING;
                yield settings.withBeheading(!settings.beheading());
            }
            case SECTOR_CAPTURING -> {
                activeDetailSector = SECTOR_CAPTURING;
                yield settings.withCapturing(!settings.capturing());
            }
            case SECTOR_KILL_FRIENDLY -> {
                activeDetailSector = SECTOR_KILL_FRIENDLY;
                yield settings.withKillFriendlyMobs(!settings.killFriendlyMobs());
            }
            case SECTOR_DROPS -> {
                activeDetailSector = SECTOR_DROPS;
                yield cycleCombinedDropTarget(settings);
            }
            case SECTOR_AE_LINK -> {
                activeDetailSector = SECTOR_AE_LINK;
                yield settings.withAeAutoConnect(!settings.aeAutoConnect());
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

    /** 点击「掉落收集」扇区时在「全部默认 → 全部进背包 → 全部进 AE → 全部默认」间快捷切换；底部按钮可分别单独设置。 */
    private static GoldenScepterItem.Settings cycleCombinedDropTarget(GoldenScepterItem.Settings s) {
        if (!s.hasAnyDropRouting()) {
            return s.withBothDropTargets(GoldenScepterItem.DropTarget.INVENTORY);
        }
        if (s.miningDropTarget() == GoldenScepterItem.DropTarget.AE_NETWORK
                && s.lootDropTarget() == GoldenScepterItem.DropTarget.AE_NETWORK) {
            return s.withBothDropTargets(GoldenScepterItem.DropTarget.WORLD);
        }
        return s.withBothDropTargets(GoldenScepterItem.DropTarget.AE_NETWORK);
    }

    private void toggleOmniSubTool(int index) {
        GoldenScepterItem.Settings next = switch (index) {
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
            int nextLvl = GoldenScepterItem.clampLevel(settings.fortuneLevel() + delta);
            var next = settings.withFortuneLevel(nextLvl);
            if (!next.fortuneEnabled() && delta > 0) next = next.withFortuneEnabled(true);
            applySettings(next);
        } else if (sector == SECTOR_EFFICIENCY) {
            activeDetailSector = SECTOR_EFFICIENCY;
            int nextLvl = GoldenScepterItem.clampLevel(settings.efficiencyLevel() + delta);
            var next = settings.withEfficiencyLevel(nextLvl);
            if (!next.efficiencyEnabled() && delta > 0) next = next.withEfficiencyEnabled(true);
            applySettings(next);
        } else if (sector == SECTOR_LOOTING) {
            activeDetailSector = SECTOR_LOOTING;
            int nextLvl = GoldenScepterItem.clampLevel(settings.lootingLevel() + delta);
            var next = settings.withLootingLevel(nextLvl);
            if (!next.lootingEnabled() && delta > 0) next = next.withLootingEnabled(true);
            applySettings(next);
        }
    }

    private void setActiveLevel(int level) {
        int clamped = GoldenScepterItem.clampLevel(level);
        if (activeDetailSector == SECTOR_FORTUNE) {
            var next = settings.withFortuneLevel(clamped);
            if (!next.fortuneEnabled()) next = next.withFortuneEnabled(true);
            applySettings(next);
        } else if (activeDetailSector == SECTOR_EFFICIENCY) {
            var next = settings.withEfficiencyLevel(clamped);
            if (!next.efficiencyEnabled()) next = next.withEfficiencyEnabled(true);
            applySettings(next);
        } else if (activeDetailSector == SECTOR_LOOTING) {
            var next = settings.withLootingLevel(clamped);
            if (!next.lootingEnabled()) next = next.withLootingEnabled(true);
            applySettings(next);
        }
    }

    private int activeLevelValue() {
        return switch (activeDetailSector) {
            case SECTOR_FORTUNE -> settings.fortuneLevel();
            case SECTOR_EFFICIENCY -> settings.efficiencyLevel();
            default -> settings.lootingLevel();
        };
    }

    private int[] activePresets() {
        return activeDetailSector == SECTOR_LOOTING ? LOOTING_PRESETS : TOOL_PRESETS;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ItemStack stack = currentStack();
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !stack.is(ModItems.GOLDEN_SCEPTER.get())) {
            this.onClose();
            return;
        }

        int cx = centerX();
        int cy = centerY();
        hoveredSector = sectorAt(mouseX, mouseY);
        if (isDetailSector(hoveredSector)) {
            activeDetailSector = hoveredSector;
        }

        // 全金色皇室暖暗遮罩与标题
        graphics.fill(0, 0, this.width, this.height, 0x55120B03);
        graphics.drawCenteredString(this.font, this.title, cx, cy - (int) OUTER_RADIUS - 20, 0xFFFFE8A6);

        Matrix4f pose = graphics.pose().last().pose();
        for (int s = 0; s < SECTOR_COUNT; s++) {
            float midDeg = -90.0f + s * SECTOR_ANGLE;
            float startDeg = midDeg - SECTOR_ANGLE * 0.5f + 1.8f;
            float endDeg = midDeg + SECTOR_ANGLE * 0.5f - 1.8f;
            boolean enabled = isSectorEnabled(s);
            boolean hovered = (hoveredSector == s);

            int fillColor;
            int rimColor;
            if (enabled && hovered) {
                fillColor = 0xEB6E440E;
                rimColor = 0xFFFFEC8E;
            } else if (enabled) {
                fillColor = 0xDE4B2D08;
                rimColor = 0xFFFFBF42;
            } else if (hovered) {
                fillColor = 0xDC38240C;
                rimColor = 0xFFE0B866;
            } else {
                fillColor = 0xC81C1308;
                rimColor = 0xFF6B5028;
            }

            drawRingSector(pose, cx, cy, INNER_RADIUS + 2.0f, OUTER_RADIUS, startDeg, endDeg, fillColor);
            drawRingSector(pose, cx, cy, OUTER_RADIUS - 2.6f, OUTER_RADIUS + 0.6f, startDeg, endDeg, rimColor);
        }

        // 中心金色圆盘与世界权柄图标
        drawDisc(pose, cx, cy, INNER_RADIUS, 0xF2181006);
        drawRingSector(pose, cx, cy, INNER_RADIUS - 2.0f, INNER_RADIUS + 0.8f, 0.0f, 360.0f, 0xFFFFCE58);
        graphics.renderItem(stack, cx - 8, cy - 8);

        // 九个扇区内容
        drawSectorContent(graphics, cx, cy, SECTOR_SILK, ICON_SILK,
                Component.translatable("gui.ae2_lunyi.muchu.silk_touch"),
                statusText(settings.silkTouch()), settings.silkTouch());
        drawSectorContent(graphics, cx, cy, SECTOR_FORTUNE, ICON_FORTUNE,
                Component.translatable("gui.ae2_lunyi.muchu.fortune"),
                levelStatusText(settings.fortuneEnabled(), settings.fortuneLevel()), settings.fortuneEnabled());
        drawSectorContent(graphics, cx, cy, SECTOR_EFFICIENCY, ICON_EFFICIENCY,
                Component.translatable("gui.ae2_lunyi.muchu.efficiency"),
                levelStatusText(settings.efficiencyEnabled(), settings.efficiencyLevel()), settings.efficiencyEnabled());
        drawSectorContent(graphics, cx, cy, SECTOR_LOOTING, ICON_LOOTING,
                Component.translatable("enchantment.minecraft.looting"),
                levelStatusText(settings.lootingEnabled(), settings.lootingLevel()), settings.lootingEnabled());
        drawSectorContent(graphics, cx, cy, SECTOR_BEHEADING, ICON_BEHEADING,
                Component.translatable("gui.ae2_lunyi.scepter.beheading"),
                statusText(settings.beheading()), settings.beheading());
        drawSectorContent(graphics, cx, cy, SECTOR_CAPTURING, ICON_CAPTURING,
                Component.translatable("gui.ae2_lunyi.scepter.capturing"),
                statusText(settings.capturing()), settings.capturing());
        drawSectorContent(graphics, cx, cy, SECTOR_KILL_FRIENDLY, ICON_KILL_FRIENDLY,
                Component.translatable("gui.ae2_lunyi.scepter.kill_friendly"),
                statusText(settings.killFriendlyMobs()), settings.killFriendlyMobs());
        drawSectorContent(graphics, cx, cy, SECTOR_DROPS, ICON_DROPS,
                Component.translatable("gui.ae2_lunyi.scepter.drops"),
                dropSummaryStatus(), settings.hasAnyDropRouting());
        drawSectorContent(graphics, cx, cy, SECTOR_AE_LINK, ICON_AE_LINK,
                Component.translatable("gui.ae2_lunyi.scepter.ae_auto_connect"),
                statusText(settings.aeAutoConnect()), settings.aeAutoConnect());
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

        if (activeDetailSector == SECTOR_DROPS) {
            renderDropSubControls(graphics, stack, mouseX, mouseY);
        } else if (activeDetailSector == SECTOR_BEHEADING) {
            renderSingleToggleSubControls(graphics, mouseX, mouseY, ICON_BEHEADING,
                    settings.beheading(),
                    "gui.ae2_lunyi.scepter.beheading_detail",
                    "gui.ae2_lunyi.scepter.beheading_btn",
                    "gui.ae2_lunyi.scepter.beheading_tip_on",
                    "gui.ae2_lunyi.scepter.beheading_tip_off");
        } else if (activeDetailSector == SECTOR_CAPTURING) {
            renderSingleToggleSubControls(graphics, mouseX, mouseY, ICON_CAPTURING,
                    settings.capturing(),
                    "gui.ae2_lunyi.scepter.capturing_detail",
                    "gui.ae2_lunyi.scepter.capturing_btn",
                    "gui.ae2_lunyi.scepter.capturing_tip_on",
                    "gui.ae2_lunyi.scepter.capturing_tip_off");
        } else if (activeDetailSector == SECTOR_KILL_FRIENDLY) {
            renderKillFriendlySubControls(graphics, mouseX, mouseY);
        } else if (activeDetailSector == SECTOR_AE_LINK) {
            renderAeLinkSubControls(graphics, stack, mouseX, mouseY);
        } else if (activeDetailSector == SECTOR_OMNI) {
            renderOmniSubControls(graphics, mouseX, mouseY);
        } else {
            renderLevelControls(graphics, mouseX, mouseY);
        }

        graphics.drawCenteredString(this.font, Component.translatable("gui.ae2_lunyi.scepter.tool_hint"),
                cx, presetBarTop() + 30, 0xFFD2BA8E);
    }

    private Component dropSummaryStatus() {
        var m = settings.miningDropTarget();
        var l = settings.lootDropTarget();
        if (m == GoldenScepterItem.DropTarget.WORLD && l == GoldenScepterItem.DropTarget.WORLD) {
            return Component.translatable("gui.ae2_lunyi.muchu.off");
        }
        if (m == l) {
            return Component.translatable(m.translationKey);
        }
        return Component.translatable("gui.ae2_lunyi.scepter.drop.mixed");
    }

    private void drawSectorContent(GuiGraphics graphics, int cx, int cy, int sector, ItemStack icon,
                                   Component label, Component status, boolean enabled) {
        double midRad = Math.toRadians(-90.0 + sector * SECTOR_ANGLE);
        double r = (INNER_RADIUS + OUTER_RADIUS) * 0.56;
        int sx = cx + (int) Math.round(Math.cos(midRad) * r);
        int sy = cy + (int) Math.round(Math.sin(midRad) * r);

        graphics.renderItem(icon, sx - 8, sy - 16);
        graphics.drawCenteredString(this.font, label, sx, sy + 2, enabled ? 0xFFFFF8DF : 0xFFD0BE98);
        graphics.drawCenteredString(this.font, status, sx, sy + 12, enabled ? 0xFFFFDC73 : 0xFFA38C64);
    }

    /** 底部掉落收集面板：挖掘掉落 / 战利品掉落分别切换（默认 / 进背包 / 进 AE），下方展示 AE 无线绑定状态。 */
    private void renderDropSubControls(GuiGraphics graphics, ItemStack stack, int mouseX, int mouseY) {
        int top = sliderTop();
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.drops_detail"),
                centerX(), top - 12, 0xFFFFE28A);

        int totalW = 2 * DROP_BTN_WIDTH + DROP_BTN_GAP;
        int bx = centerX() - totalW / 2;
        int by = top + 1;

        drawDropButton(graphics, bx, by, ICON_MINING_DROP,
                Component.translatable("gui.ae2_lunyi.scepter.drops.mining"),
                settings.miningDropTarget(), mouseX, mouseY);
        drawDropButton(graphics, bx + DROP_BTN_WIDTH + DROP_BTN_GAP, by, ICON_LOOT_DROP,
                Component.translatable("gui.ae2_lunyi.scepter.drops.loot"),
                settings.lootDropTarget(), mouseX, mouseY);

        GlobalPos linked = GoldenScepterItem.getAeLinkPos(stack);
        Component aeStatus = (linked != null)
                ? Component.translatable("gui.ae2_lunyi.scepter.ae_status_bound",
                        linked.dimension().location().getPath(),
                        linked.pos().getX(), linked.pos().getY(), linked.pos().getZ())
                : Component.translatable("gui.ae2_lunyi.scepter.ae_status_unbound");
        graphics.drawCenteredString(this.font, aeStatus, centerX(), by + DROP_BTN_HEIGHT + 6,
                linked != null ? 0xFFFFDF73 : 0xFFC4A672);
    }

    /** 通用单开关底部面板（用于斩首 / 捕捉等独立功能）。 */
    private void renderSingleToggleSubControls(GuiGraphics graphics, int mouseX, int mouseY, ItemStack icon,
                                               boolean on, String detailKey, String btnKey,
                                               String tipOnKey, String tipOffKey) {
        int top = sliderTop();
        graphics.drawCenteredString(this.font,
                Component.translatable(detailKey),
                centerX(), top - 12, 0xFFFFE28A);

        int bx = centerX() - AE_BTN_WIDTH / 2;
        int by = top;
        boolean hover = mouseX >= bx && mouseX < bx + AE_BTN_WIDTH
                && mouseY >= by && mouseY < by + AE_BTN_HEIGHT;
        int bg = on ? (hover ? 0xEA68400F : 0xDE482B09) : (hover ? 0xDC34220C : 0xCC1B1208);
        int border = on ? (hover ? 0xFFFFEC8E : 0xFFFFBF42) : (hover ? 0xFFD8AF58 : 0xFF6B5028);

        graphics.fill(bx - 1, by - 1, bx + AE_BTN_WIDTH + 1, by + AE_BTN_HEIGHT + 1, border);
        graphics.fill(bx, by, bx + AE_BTN_WIDTH, by + AE_BTN_HEIGHT, bg);
        graphics.renderItem(icon, bx + 5, by + 3);
        Component btnText = Component.translatable(btnKey, statusText(on));
        graphics.drawCenteredString(this.font, btnText, bx + AE_BTN_WIDTH / 2 + 8, by + 7,
                on ? 0xFFFFF8DF : 0xFFD0BE98);

        Component tip = Component.translatable(on ? tipOnKey : tipOffKey);
        graphics.drawCenteredString(this.font, tip, centerX(), by + AE_BTN_HEIGHT + 7, 0xFFD2BA8E);
    }

    /** 底部友好生物击杀面板：切换日蚀斩是否击杀友好生物。 */
    private void renderKillFriendlySubControls(GuiGraphics graphics, int mouseX, int mouseY) {
        int top = sliderTop();
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.kill_friendly_detail"),
                centerX(), top - 12, 0xFFFFE28A);

        int bx = centerX() - AE_BTN_WIDTH / 2;
        int by = top;
        boolean hover = mouseX >= bx && mouseX < bx + AE_BTN_WIDTH
                && mouseY >= by && mouseY < by + AE_BTN_HEIGHT;
        boolean on = settings.killFriendlyMobs();
        int bg = on ? (hover ? 0xEA68400F : 0xDE482B09) : (hover ? 0xDC34220C : 0xCC1B1208);
        int border = on ? (hover ? 0xFFFFEC8E : 0xFFFFBF42) : (hover ? 0xFFD8AF58 : 0xFF6B5028);

        graphics.fill(bx - 1, by - 1, bx + AE_BTN_WIDTH + 1, by + AE_BTN_HEIGHT + 1, border);
        graphics.fill(bx, by, bx + AE_BTN_WIDTH, by + AE_BTN_HEIGHT, bg);
        graphics.renderItem(ICON_KILL_FRIENDLY, bx + 5, by + 3);
        Component btnText = Component.translatable("gui.ae2_lunyi.scepter.kill_friendly_btn", statusText(on));
        graphics.drawCenteredString(this.font, btnText, bx + AE_BTN_WIDTH / 2 + 8, by + 7,
                on ? 0xFFFFF8DF : 0xFFD0BE98);

        Component tip = Component.translatable(on
                ? "gui.ae2_lunyi.scepter.kill_friendly_tip_on"
                : "gui.ae2_lunyi.scepter.kill_friendly_tip_off");
        graphics.drawCenteredString(this.font, tip, centerX(), by + AE_BTN_HEIGHT + 7, 0xFFD2BA8E);
    }

    /** 底部 AE 无线远程连接面板：切换自动连接开关，并展示无线访问点绑定状态与手动连接提示。 */
    private void renderAeLinkSubControls(GuiGraphics graphics, ItemStack stack, int mouseX, int mouseY) {
        int top = sliderTop();
        graphics.drawCenteredString(this.font,
                Component.translatable("gui.ae2_lunyi.scepter.ae_link_detail"),
                centerX(), top - 12, 0xFFFFE28A);

        int bx = centerX() - AE_BTN_WIDTH / 2;
        int by = top;
        boolean hover = mouseX >= bx && mouseX < bx + AE_BTN_WIDTH
                && mouseY >= by && mouseY < by + AE_BTN_HEIGHT;
        boolean on = settings.aeAutoConnect();
        int bg = on ? (hover ? 0xEA68400F : 0xDE482B09) : (hover ? 0xDC34220C : 0xCC1B1208);
        int border = on ? (hover ? 0xFFFFEC8E : 0xFFFFBF42) : (hover ? 0xFFD8AF58 : 0xFF6B5028);

        graphics.fill(bx - 1, by - 1, bx + AE_BTN_WIDTH + 1, by + AE_BTN_HEIGHT + 1, border);
        graphics.fill(bx, by, bx + AE_BTN_WIDTH, by + AE_BTN_HEIGHT, bg);
        graphics.renderItem(ICON_AE_LINK, bx + 5, by + 3);
        Component btnText = Component.translatable("gui.ae2_lunyi.scepter.ae_auto_connect_btn", statusText(on));
        graphics.drawCenteredString(this.font, btnText, bx + AE_BTN_WIDTH / 2 + 8, by + 7,
                on ? 0xFFFFF8DF : 0xFFD0BE98);

        GlobalPos linked = GoldenScepterItem.getAeLinkPos(stack);
        Component aeStatus = (linked != null)
                ? Component.translatable("gui.ae2_lunyi.scepter.ae_status_bound",
                        linked.dimension().location().getPath(),
                        linked.pos().getX(), linked.pos().getY(), linked.pos().getZ())
                : Component.translatable("gui.ae2_lunyi.scepter.ae_status_unbound");
        graphics.drawCenteredString(this.font, aeStatus, centerX(), by + AE_BTN_HEIGHT + 3,
                linked != null ? 0xFFFFDF73 : 0xFFC4A672);

        Component modeHint = Component.translatable(on
                ? "gui.ae2_lunyi.scepter.ae_link_tip_auto"
                : "gui.ae2_lunyi.scepter.ae_link_tip_manual");
        graphics.drawCenteredString(this.font, modeHint, centerX(), by + AE_BTN_HEIGHT + 13, 0xFFD2BA8E);
    }

    private void drawDropButton(GuiGraphics graphics, int bx, int by, ItemStack icon,
                                Component label, GoldenScepterItem.DropTarget target,
                                int mouseX, int mouseY) {
        boolean hover = mouseX >= bx && mouseX < bx + DROP_BTN_WIDTH
                && mouseY >= by && mouseY < by + DROP_BTN_HEIGHT;
        boolean active = target != GoldenScepterItem.DropTarget.WORLD;
        int bg = active ? (hover ? 0xEA68400F : 0xDE482B09) : (hover ? 0xDC34220C : 0xCC1B1208);
        int border = active ? (hover ? 0xFFFFEC8E : 0xFFFFBF42) : (hover ? 0xFFD8AF58 : 0xFF6B5028);

        graphics.fill(bx - 1, by - 1, bx + DROP_BTN_WIDTH + 1, by + DROP_BTN_HEIGHT + 1, border);
        graphics.fill(bx, by, bx + DROP_BTN_WIDTH, by + DROP_BTN_HEIGHT, bg);
        graphics.renderItem(icon, bx + 5, by + 5);
        graphics.drawString(this.font, label, bx + 25, by + 4, active ? 0xFFFFF8DF : 0xFFD0BE98, false);
        graphics.drawString(this.font, Component.translatable(target.translationKey), bx + 25, by + 15,
                active ? 0xFFFFDC73 : 0xFFA38C64, false);
    }

    private void renderOmniSubControls(GuiGraphics graphics, int mouseX, int mouseY) {
        int top = sliderTop();
        boolean anyOn = settings.activeOmniCount() > 0;
        Component header = Component.translatable("gui.ae2_lunyi.muchu.omni_detail");
        graphics.drawCenteredString(this.font, header, centerX(), top - 12,
                anyOn ? 0xFFFFE28A : 0xFFC0A980);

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
            int bg = on ? (hover ? 0xEA68400F : 0xDE482B09) : (hover ? 0xDC34220C : 0xCC1B1208);
            int border = on ? (hover ? 0xFFFFEC8E : 0xFFFFBF42) : (hover ? 0xFFD8AF58 : 0xFF6B5028);

            graphics.fill(bx - 1, by - 1, bx + SUB_BTN_WIDTH + 1, by + SUB_BTN_HEIGHT + 1, border);
            graphics.fill(bx, by, bx + SUB_BTN_WIDTH, by + SUB_BTN_HEIGHT, bg);
            graphics.renderItem(icons[i], bx + 4, by + 4);
            graphics.drawString(this.font, labels[i], bx + 23, by + 4, on ? 0xFFFFF8DF : 0xFFD0BE98, false);
            graphics.drawString(this.font, statusText(on), bx + 23, by + 14, on ? 0xFFFFDC73 : 0xFFA38C64, false);
            bx += SUB_BTN_WIDTH + SUB_BTN_GAP;
        }
    }

    private void renderLevelControls(GuiGraphics graphics, int mouseX, int mouseY) {
        int left = sliderLeft();
        int top = sliderTop();
        int right = left + SLIDER_WIDTH;
        int level = activeLevelValue();
        boolean activeEnabled = switch (activeDetailSector) {
            case SECTOR_FORTUNE -> settings.fortuneEnabled();
            case SECTOR_EFFICIENCY -> settings.efficiencyEnabled();
            default -> settings.lootingEnabled();
        };

        Component labelKey = switch (activeDetailSector) {
            case SECTOR_FORTUNE -> Component.translatable("gui.ae2_lunyi.muchu.fortune");
            case SECTOR_EFFICIENCY -> Component.translatable("gui.ae2_lunyi.muchu.efficiency");
            default -> Component.translatable("enchantment.minecraft.looting");
        };
        Component header = labelKey.copy()
                .append("  Lv.")
                .append(Integer.toString(level))
                .append(activeEnabled ? "" : " (")
                .append(activeEnabled ? Component.empty() : Component.translatable("gui.ae2_lunyi.muchu.off"))
                .append(activeEnabled ? "" : ")");
        graphics.drawCenteredString(this.font, header, centerX(), top - 12,
                activeEnabled ? 0xFFFFE28A : 0xFFC0A980);

        graphics.fill(left - 1, top - 1, right + 1, top + SLIDER_HEIGHT + 1, 0xFFDCA842);
        graphics.fill(left, top, right, top + SLIDER_HEIGHT, 0xDD1A1107);
        float frac = (level - GoldenScepterItem.MIN_LEVEL) / (float) (GoldenScepterItem.MAX_LEVEL - GoldenScepterItem.MIN_LEVEL);
        int fillW = Math.round(frac * SLIDER_WIDTH);
        int barFill = activeEnabled ? 0xFFDF9728 : 0xFF5A4424;
        graphics.fill(left, top, left + fillW, top + SLIDER_HEIGHT, barFill);
        int knobX = left + Mth.clamp(fillW - 2, 0, SLIDER_WIDTH - 4);
        graphics.fill(knobX, top - 2, knobX + 4, top + SLIDER_HEIGHT + 2, 0xFFFFF4CE);

        int[] presets = activePresets();
        int btnW = 32;
        int gap = 4;
        int totalW = presets.length * btnW + (presets.length - 1) * gap;
        int bx = centerX() - totalW / 2;
        int by = presetBarTop();
        for (int preset : presets) {
            boolean hover = mouseX >= bx && mouseX < bx + btnW && mouseY >= by && mouseY < by + 16;
            boolean selected = level == preset && activeEnabled;
            int bg = selected ? 0xEA68400F : (hover ? 0xDC38240C : 0xCC1B1208);
            int border = selected ? 0xFFFFEC8E : (hover ? 0xFFDCA842 : 0xFF6B5028);
            graphics.fill(bx - 1, by - 1, bx + btnW + 1, by + 17, border);
            graphics.fill(bx, by, bx + btnW, by + 16, bg);
            graphics.drawCenteredString(this.font, Integer.toString(preset), bx + btnW / 2, by + 4,
                    selected ? 0xFFFFFFFF : 0xFFE2D0A4);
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
        if (button == 1) {
            int sector = sectorAt(mouseX, mouseY);
            if (isDetailSector(sector)) {
                activeDetailSector = sector;
                playClick();
                return true;
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        if (activeDetailSector == SECTOR_DROPS) {
            int totalW = 2 * DROP_BTN_WIDTH + DROP_BTN_GAP;
            int bx = centerX() - totalW / 2;
            int by = sliderTop() + 1;
            if (mouseX >= bx && mouseX < bx + DROP_BTN_WIDTH && mouseY >= by && mouseY < by + DROP_BTN_HEIGHT) {
                applySettings(settings.withMiningDropTarget(settings.miningDropTarget().next()));
                playClick();
                return true;
            }
            int bx2 = bx + DROP_BTN_WIDTH + DROP_BTN_GAP;
            if (mouseX >= bx2 && mouseX < bx2 + DROP_BTN_WIDTH && mouseY >= by && mouseY < by + DROP_BTN_HEIGHT) {
                applySettings(settings.withLootDropTarget(settings.lootDropTarget().next()));
                playClick();
                return true;
            }
        } else if (activeDetailSector == SECTOR_BEHEADING) {
            int bx = centerX() - AE_BTN_WIDTH / 2;
            int by = sliderTop();
            if (mouseX >= bx && mouseX < bx + AE_BTN_WIDTH && mouseY >= by && mouseY < by + AE_BTN_HEIGHT) {
                applySettings(settings.withBeheading(!settings.beheading()));
                playClick();
                return true;
            }
        } else if (activeDetailSector == SECTOR_CAPTURING) {
            int bx = centerX() - AE_BTN_WIDTH / 2;
            int by = sliderTop();
            if (mouseX >= bx && mouseX < bx + AE_BTN_WIDTH && mouseY >= by && mouseY < by + AE_BTN_HEIGHT) {
                applySettings(settings.withCapturing(!settings.capturing()));
                playClick();
                return true;
            }
        } else if (activeDetailSector == SECTOR_KILL_FRIENDLY) {
            int bx = centerX() - AE_BTN_WIDTH / 2;
            int by = sliderTop();
            if (mouseX >= bx && mouseX < bx + AE_BTN_WIDTH && mouseY >= by && mouseY < by + AE_BTN_HEIGHT) {
                applySettings(settings.withKillFriendlyMobs(!settings.killFriendlyMobs()));
                playClick();
                return true;
            }
        } else if (activeDetailSector == SECTOR_AE_LINK) {
            int bx = centerX() - AE_BTN_WIDTH / 2;
            int by = sliderTop();
            if (mouseX >= bx && mouseX < bx + AE_BTN_WIDTH && mouseY >= by && mouseY < by + AE_BTN_HEIGHT) {
                applySettings(settings.withAeAutoConnect(!settings.aeAutoConnect()));
                playClick();
                return true;
            }
        } else if (activeDetailSector == SECTOR_OMNI) {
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

            int[] presets = activePresets();
            int btnW = 32;
            int gap = 4;
            int totalW = presets.length * btnW + (presets.length - 1) * gap;
            int bx = centerX() - totalW / 2;
            int by = presetBarTop();
            for (int preset : presets) {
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
        int level = GoldenScepterItem.MIN_LEVEL + Math.round(frac * (GoldenScepterItem.MAX_LEVEL - GoldenScepterItem.MIN_LEVEL));
        setActiveLevel(level);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0) return false;
        int step = hasControlDown() ? 50 : (hasShiftDown() ? 10 : 1);
        int delta = scrollY > 0 ? step : -step;
        int sector = sectorAt(mouseX, mouseY);
        if (isLevelSector(sector)) {
            adjustSectorLevel(sector, delta);
            return true;
        }
        if (isLevelSector(activeDetailSector)) {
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
