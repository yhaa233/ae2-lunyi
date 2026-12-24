package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.item.GoldenScepterItem;
import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import com.dianzhong.lunyi.item.StructureNameLocalizer;
import com.dianzhong.lunyi.network.ScepterCreationConfigPayload;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * 「世界权柄 · 创世模式」全金色 6 扇区轮盘：
 * 时间权能 / 空间权能 / 生命权能 / 破坏权能 / 魔法权能 / 创造权能。
 * <ul>
 *   <li>左键扇区：切换当前激活权能；</li>
 *   <li>右键生命 / 魔法 / 创造权能（或点击底部配置按钮）：打开对应的搜索选择界面。</li>
 * </ul>
 */
public final class ScepterCreationRadialScreen extends Screen {
    private static final int SECTOR_COUNT = 6;
    private static final float SECTOR_ANGLE = 360.0f / SECTOR_COUNT; // 60°

    private static final CreationAuthority[] SECTORS = {
            CreationAuthority.TIME,        // 0: 正上 (-90°)
            CreationAuthority.SPACE,       // 1: 右上 (-30°)
            CreationAuthority.LIFE,        // 2: 右下 (+30°)
            CreationAuthority.DESTRUCTION, // 3: 正下 (+90°)
            CreationAuthority.MAGIC,       // 4: 左下 (+150°)
            CreationAuthority.CREATION     // 5: 左上 (+210°)
    };

    private static final ItemStack[] ICONS = {
            new ItemStack(Items.CLOCK),
            new ItemStack(Items.ENDER_PEARL),
            new ItemStack(Items.SPAWNER),
            new ItemStack(Items.TNT),
            new ItemStack(Items.POTION),
            new ItemStack(Items.STRUCTURE_BLOCK)
    };

    private static final float INNER_RADIUS = 38.0f;
    private static final float OUTER_RADIUS = 112.0f;
    private static final int ARC_SEGMENTS = 24;
    private static final int CONFIG_BTN_W = 168;
    private static final int CONFIG_BTN_H = 22;

    private final InteractionHand hand;
    private final long openedAtMs = System.currentTimeMillis();
    private GoldenScepterItem.CreationSettings settings;
    private int hoveredSector = -1;

    public ScepterCreationRadialScreen(InteractionHand hand, ItemStack stack) {
        super(Component.translatable("gui.ae2_lunyi.scepter_creation_radial"));
        this.hand = hand;
        this.settings = GoldenScepterItem.readCreationSettings(stack);
    }

    private int centerX() {
        return this.width / 2;
    }

    private int centerY() {
        return this.height / 2 - 18;
    }

    private int configBtnLeft() {
        return centerX() - CONFIG_BTN_W / 2;
    }

    private int configBtnTop() {
        return centerY() + (int) OUTER_RADIUS + 26;
    }

    private ItemStack currentStack() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return ItemStack.EMPTY;
        return mc.player.getItemInHand(hand);
    }

    private void applySettings(GoldenScepterItem.CreationSettings next) {
        if (next.equals(this.settings)) return;
        this.settings = next;
        ItemStack stack = currentStack();
        if (ModItems.GOLDEN_SCEPTER.isBound() && stack.is(ModItems.GOLDEN_SCEPTER.get())) {
            GoldenScepterItem.writeCreationSettings(stack, next);
        }
        PacketDistributor.sendToServer(ScepterCreationConfigPayload.of(hand == InteractionHand.OFF_HAND, next));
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

    private void openPickerFor(CreationAuthority auth) {
        ItemStack stack = currentStack();
        if (!ModItems.GOLDEN_SCEPTER.isBound() || !stack.is(ModItems.GOLDEN_SCEPTER.get())) return;
        Minecraft mc = Minecraft.getInstance();
        switch (auth) {
            case LIFE -> {
                playClick();
                mc.setScreen(new ScepterEntityPickerScreen(hand, stack));
            }
            case MAGIC -> {
                playClick();
                mc.setScreen(new ScepterEffectPickerScreen(hand, stack));
            }
            case CREATION -> {
                playClick();
                mc.setScreen(new ScepterStructurePickerScreen(hand, stack));
            }
            case DESTRUCTION -> {
                playClick();
                mc.setScreen(new ScepterDestructionConfigScreen(hand, stack));
            }
            case TIME -> {
                playClick();
                mc.setScreen(new ScepterTimeConfigScreen(hand, stack));
            }
            case SPACE -> {
                playClick();
                mc.setScreen(new ScepterSpaceVaultScreen(hand, stack));
            }
            default -> {
                playClick();
                if (mc.player != null) {
                    mc.player.displayClientMessage(
                            Component.translatable("message.ae2_lunyi.scepter.auth_wip",
                                    Component.translatable(auth.translationKey)),
                            true);
                }
            }
        }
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

        graphics.fill(0, 0, this.width, this.height, 0x55120B03);
        graphics.drawCenteredString(this.font, this.title, cx, cy - (int) OUTER_RADIUS - 20, 0xFFFFE8A6);

        Matrix4f pose = graphics.pose().last().pose();
        for (int s = 0; s < SECTOR_COUNT; s++) {
            CreationAuthority auth = SECTORS[s];
            float midDeg = -90.0f + s * SECTOR_ANGLE;
            float startDeg = midDeg - SECTOR_ANGLE * 0.5f + 2.0f;
            float endDeg = midDeg + SECTOR_ANGLE * 0.5f - 2.0f;
            boolean active = (settings.activeAuthority() == auth);
            boolean hovered = (hoveredSector == s);

            int fillColor;
            int rimColor;
            if (!auth.implemented) {
                fillColor = hovered ? 0xCC261B0D : 0xB8140E07;
                rimColor = hovered ? 0xFF9C7D46 : 0xFF4A3A20;
            } else if (active && hovered) {
                fillColor = 0xEB6E440E;
                rimColor = 0xFFFFEC8E;
            } else if (active) {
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

        // 中心圆盘与世界权柄图标
        drawDisc(pose, cx, cy, INNER_RADIUS, 0xF2181006);
        drawRingSector(pose, cx, cy, INNER_RADIUS - 2.0f, INNER_RADIUS + 0.8f, 0.0f, 360.0f, 0xFFFFCE58);
        graphics.renderItem(stack, cx - 8, cy - 8);

        for (int s = 0; s < SECTOR_COUNT; s++) {
            CreationAuthority auth = SECTORS[s];
            double midRad = Math.toRadians(-90.0 + s * SECTOR_ANGLE);
            double r = (INNER_RADIUS + OUTER_RADIUS) * 0.53;
            int sx = cx + (int) Math.round(Math.cos(midRad) * r);
            int sy = cy + (int) Math.round(Math.sin(midRad) * r);

            graphics.renderItem(ICONS[s], sx - 8, sy - 16);
            boolean active = (settings.activeAuthority() == auth);
            int labelColor = !auth.implemented ? 0xFF948264 : (active ? 0xFFFFF8DF : 0xFFD8C6A0);
            int subColor = !auth.implemented ? 0xFF6E5E46 : (active ? 0xFFFFDC73 : 0xFFB0986E);

            graphics.drawCenteredString(this.font, Component.translatable(auth.translationKey), sx, sy + 2, labelColor);
            graphics.drawCenteredString(this.font, sectorSubLabel(auth), sx, sy + 12, subColor);
        }

        // 底部当前权能摘要与快捷配置按钮
        CreationAuthority inspectAuth = (hoveredSector >= 0 && SECTORS[hoveredSector].implemented)
                ? SECTORS[hoveredSector]
                : (settings.activeAuthority().implemented ? settings.activeAuthority() : CreationAuthority.LIFE);

        graphics.drawCenteredString(this.font, detailSummary(inspectAuth), cx, configBtnTop() - 13, 0xFFFFE28A);

        int bx = configBtnLeft();
        int by = configBtnTop();
        boolean btnHover = mouseX >= bx && mouseX < bx + CONFIG_BTN_W
                && mouseY >= by && mouseY < by + CONFIG_BTN_H;
        int btnBg = btnHover ? 0xEA68400F : 0xDE482B09;
        int btnBorder = btnHover ? 0xFFFFEC8E : 0xFFFFBF42;
        graphics.fill(bx - 1, by - 1, bx + CONFIG_BTN_W + 1, by + CONFIG_BTN_H + 1, btnBorder);
        graphics.fill(bx, by, bx + CONFIG_BTN_W, by + CONFIG_BTN_H, btnBg);
        graphics.drawCenteredString(this.font, configButtonLabel(inspectAuth), cx, by + 7, 0xFFFFF8DF);

        graphics.drawCenteredString(this.font, Component.translatable("gui.ae2_lunyi.scepter.creation_hint"),
                cx, by + CONFIG_BTN_H + 8, 0xFFD2BA8E);
    }

    private Component sectorSubLabel(CreationAuthority auth) {
        return switch (auth) {
            case LIFE -> {
                var list = settings.summonEntries();
                if (list.isEmpty()) yield Component.translatable("gui.ae2_lunyi.scepter.right_click_cfg");
                if (list.size() == 1) {
                    var only = list.get(0);
                    String name = EntityNbtCatalog.resolveEntryDisplayName(only);
                    yield trimText(only.count() > 1 ? (name + "×" + only.count()) : name, 9);
                }
                yield Component.translatable("gui.ae2_lunyi.scepter.selected_count_short", list.size());
            }
            case MAGIC -> {
                if (settings.magicSubMode() == GoldenScepterItem.MagicSubMode.ENCHANT) {
                    var list = settings.enchantments();
                    if (list.isEmpty()) yield Component.translatable("gui.ae2_lunyi.scepter.magic.tab_enchant");
                    if (list.size() == 1) yield Component.literal("附魔 Lv." + list.get(0).level());
                    yield Component.translatable("gui.ae2_lunyi.scepter.selected_count_short", list.size());
                }
                var list = settings.effects();
                if (list.isEmpty()) yield Component.translatable("gui.ae2_lunyi.scepter.right_click_cfg");
                if (list.size() == 1) yield Component.literal("Lv." + list.get(0).level());
                yield Component.translatable("gui.ae2_lunyi.scepter.selected_count_short", list.size());
            }
            case CREATION -> settings.structureId().isEmpty()
                    ? Component.translatable("gui.ae2_lunyi.scepter.right_click_cfg")
                    : trimText(StructureNameLocalizer.displayName(settings.structureId()), 8);
            case DESTRUCTION -> {
                var ds = GoldenScepterItem.readDestructionSettings(currentStack());
                if (ds.hasFullSelection()) {
                    yield trimText(ds.selectionSpanX() + "×" + ds.selectionSpanY() + "×" + ds.selectionSpanZ(), 10);
                }
                if (ds.silkTouch()) yield Component.translatable("gui.ae2_lunyi.muchu.silk_touch");
                if (ds.fortuneEnabled()) yield Component.literal("Lv." + ds.fortuneLevel());
                yield Component.translatable("gui.ae2_lunyi.scepter.right_click_cfg");
            }
            case TIME -> {
                var ts = GoldenScepterItem.readTimeSettings(currentStack());
                yield Component.literal(ts.accelRate() + "×");
            }
            case SPACE -> {
                var ss = GoldenScepterItem.readSpaceSettings(currentStack());
                if (ss.hasFullSelection()) {
                    yield trimText(ss.selectionSpanX() + "×" + ss.selectionSpanY() + "×" + ss.selectionSpanZ(), 10);
                }
                yield ss.selectedSnapshotId().isEmpty()
                        ? Component.translatable("gui.ae2_lunyi.scepter.right_click_cfg")
                        : Component.translatable("gui.ae2_lunyi.scepter.space.ready_short");
            }
            default -> Component.translatable("gui.ae2_lunyi.scepter.auth.wip");
        };
    }

    private Component detailSummary(CreationAuthority auth) {
        return switch (auth) {
            case LIFE -> {
                var list = settings.summonEntries();
                if (list.isEmpty()) yield Component.translatable("gui.ae2_lunyi.scepter.life_empty");
                if (list.size() == 1) {
                    var only = list.get(0);
                    String label = EntityNbtCatalog.resolveEntryDisplayName(only);
                    if (only.count() > 1) label = label + " ×" + only.count();
                    String idInfo = only.hasNbt() ? only.entityId() + " · NBT" : only.entityId();
                    yield Component.translatable("gui.ae2_lunyi.scepter.life_summary", label, idInfo);
                }
                yield Component.translatable("gui.ae2_lunyi.scepter.life_summary_multi",
                        list.size(), EntityNbtCatalog.resolveEntryDisplayName(list.get(0)));
            }
            case MAGIC -> {
                if (settings.magicSubMode() == GoldenScepterItem.MagicSubMode.ENCHANT) {
                    var list = settings.enchantments();
                    if (list.isEmpty()) yield Component.translatable("gui.ae2_lunyi.scepter.magic_enchant_empty");
                    var first = list.get(0);
                    if (list.size() == 1) {
                        yield Component.translatable("gui.ae2_lunyi.scepter.magic_enchant_summary",
                                resolveEnchantDisplayName(first.enchantId()), first.level());
                    }
                    yield Component.translatable("gui.ae2_lunyi.scepter.magic_enchant_summary_multi",
                            list.size(), resolveEnchantDisplayName(first.enchantId()), first.level());
                }
                var list = settings.effects();
                if (list.isEmpty()) yield Component.translatable("gui.ae2_lunyi.scepter.magic_empty");
                var first = list.get(0);
                if (list.size() == 1) {
                    yield Component.translatable("gui.ae2_lunyi.scepter.magic_summary",
                            resolveEffectDisplayName(first.effectId()),
                            first.level(),
                            formatDuration(first.durationSeconds()));
                }
                yield Component.translatable("gui.ae2_lunyi.scepter.magic_summary_multi",
                        list.size(), resolveEffectDisplayName(first.effectId()), first.level());
            }
            case CREATION -> settings.structureId().isEmpty()
                    ? Component.translatable("gui.ae2_lunyi.scepter.creation_empty")
                    : Component.translatable("gui.ae2_lunyi.scepter.creation_summary",
                            StructureNameLocalizer.displayName(settings.structureId()));
            case DESTRUCTION -> {
                var ds = GoldenScepterItem.readDestructionSettings(currentStack());
                String execKey = ClientSettings.keyName(ClientSettings.scepterExecuteKey);
                if (ds.hasFullSelection()) {
                    yield Component.translatable("gui.ae2_lunyi.scepter.destr_summary",
                            ds.selectionSpanX(), ds.selectionSpanY(), ds.selectionSpanZ(),
                            Component.translatable(ds.outputMode().translationKey), execKey);
                }
                yield Component.translatable("gui.ae2_lunyi.scepter.destr_empty", execKey);
            }
            case TIME -> {
                var ts = GoldenScepterItem.readTimeSettings(currentStack());
                String execKey = ClientSettings.keyName(ClientSettings.scepterExecuteKey);
                yield Component.translatable("gui.ae2_lunyi.scepter.time_summary",
                        ts.accelRate(), formatDuration(ts.durationSeconds()), execKey);
            }
            case SPACE -> {
                var ss = GoldenScepterItem.readSpaceSettings(currentStack());
                String execKey = ClientSettings.keyName(ClientSettings.scepterExecuteKey);
                if (ss.hasFullSelection()) {
                    yield Component.translatable("gui.ae2_lunyi.scepter.space_summary_box",
                            ss.selectionSpanX(), ss.selectionSpanY(), ss.selectionSpanZ(), execKey);
                }
                yield Component.translatable("gui.ae2_lunyi.scepter.space_summary", execKey);
            }
            default -> Component.translatable("gui.ae2_lunyi.scepter.auth.wip");
        };
    }

    private Component configButtonLabel(CreationAuthority auth) {
        return switch (auth) {
            case LIFE -> Component.translatable("gui.ae2_lunyi.scepter.open_life_picker");
            case MAGIC -> Component.translatable("gui.ae2_lunyi.scepter.open_magic_picker");
            case CREATION -> Component.translatable("gui.ae2_lunyi.scepter.open_creation_picker");
            case DESTRUCTION -> Component.translatable("gui.ae2_lunyi.scepter.open_destr_config");
            case TIME -> Component.translatable("gui.ae2_lunyi.scepter.open_time_config");
            case SPACE -> Component.translatable("gui.ae2_lunyi.scepter.open_space_vault");
            default -> Component.translatable("gui.ae2_lunyi.scepter.auth.wip");
        };
    }

    static String resolveEntityDisplayName(String idStr) {
        ResourceLocation id = ResourceLocation.tryParse(idStr);
        if (id != null) {
            var opt = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
            if (opt.isPresent()) {
                return opt.get().getDescription().getString();
            }
        }
        return shortStructureName(idStr);
    }

    static String resolveEffectDisplayName(String idStr) {
        ResourceLocation id = ResourceLocation.tryParse(idStr);
        if (id != null) {
            var opt = BuiltInRegistries.MOB_EFFECT.getOptional(id);
            if (opt.isPresent()) {
                return opt.get().getDisplayName().getString();
            }
        }
        return shortStructureName(idStr);
    }

    static String resolveEnchantDisplayName(String idStr) {
        ResourceLocation id = ResourceLocation.tryParse(idStr);
        Minecraft mc = Minecraft.getInstance();
        if (id != null && mc.level != null) {
            try {
                var reg = mc.level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
                var holder = reg.getHolder(net.minecraft.resources.ResourceKey.create(
                        net.minecraft.core.registries.Registries.ENCHANTMENT, id));
                if (holder.isPresent()) {
                    return holder.get().value().description().getString();
                }
            } catch (Throwable ignored) {
            }
        }
        return shortStructureName(idStr);
    }

    static String shortStructureName(String idStr) {
        int colon = idStr.indexOf(':');
        return colon >= 0 ? idStr.substring(colon + 1) : idStr;
    }

    static String formatDuration(int seconds) {
        if (seconds < 0) return Component.translatable("gui.ae2_lunyi.scepter.duration.infinite").getString();
        if (seconds < 60) return seconds + "s";
        return (seconds / 60) + "m";
    }

    private static Component trimText(String s, int maxChars) {
        if (s.length() <= maxChars) return Component.literal(s);
        return Component.literal(s.substring(0, maxChars - 1) + "…");
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int sector = sectorAt(mouseX, mouseY);
        if (button == 1) {
            if (sector >= 0) {
                openPickerFor(SECTORS[sector]);
                return true;
            }
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        int bx = configBtnLeft();
        int by = configBtnTop();
        if (mouseX >= bx && mouseX < bx + CONFIG_BTN_W && mouseY >= by && mouseY < by + CONFIG_BTN_H) {
            CreationAuthority target = settings.activeAuthority().implemented
                    ? settings.activeAuthority() : CreationAuthority.LIFE;
            openPickerFor(target);
            return true;
        }

        if (sector >= 0) {
            CreationAuthority auth = SECTORS[sector];
            applySettings(settings.withActiveAuthority(auth));
            playClick();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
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
