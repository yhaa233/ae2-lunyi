package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.network.CraftPlanPayload;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * AE2 风格的合成规划界面：显示缺料与校验失败原因。
 * <p>
 * 列表最多显示 5 条，其余折叠成「还有 N 项」。
 */
public final class CraftPlanScreen extends Screen {
    private static final int MAX_ROWS = 5;
    private static final int ROW_HEIGHT = 22;
    private static final int PANEL_WIDTH = 380;

    private final CraftPlanPayload plan;
    private int panelLeft;
    private int panelTop;

    public CraftPlanScreen(CraftPlanPayload plan) {
        super(Component.literal("合成规划"));
        this.plan = plan;
    }

    @Override
    protected void init() {
        panelLeft = (this.width - PANEL_WIDTH) / 2;
        panelTop = Math.max(30, (this.height - 180) / 2);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics, mouseX, mouseY, partialTick);

        int right = panelLeft + PANEL_WIDTH;
        graphics.fill(panelLeft - 6, panelTop - 26, right + 6, panelTop + 120, 0xE0101014);

        graphics.drawCenteredString(this.font, this.title, this.width / 2, panelTop - 20, 0xFFFFFFFF);

        ResourceLocation target = ResourceLocation.tryParse(plan.targetId());
        ItemStack targetStack = target == null ? ItemStack.EMPTY
                : new ItemStack(BuiltInRegistries.ITEM.get(target));
        graphics.renderItem(targetStack, panelLeft, panelTop);
        graphics.drawString(this.font,
                Component.literal("目标：" + plan.targetId() + " × " + plan.requested()),
                panelLeft + 20, panelTop + 4, 0xFFE8E8E8, false);

        List<CraftPlanPayload.Entry> entries = plan.entries();
        int shown = Math.min(MAX_ROWS, entries.size());
        int y = panelTop + 24;
        for (int i = 0; i < shown; i++) {
            CraftPlanPayload.Entry entry = entries.get(i);
            ResourceLocation id = ResourceLocation.tryParse(entry.itemId());
            ItemStack stack = id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
            graphics.renderItem(stack, panelLeft, y);

            boolean error = entry.reason() != null && !entry.reason().isEmpty();
            int color = error ? 0xFFFF6B6B : 0xFFAAAAAA;
            String text = entry.itemId() + "  需要 " + entry.need() + " / 现有 " + entry.have();
            graphics.drawString(this.font, text, panelLeft + 20, y + 4, color, false);
            if (error) {
                graphics.drawString(this.font, entry.reason(), panelLeft + 20, y + 12, 0xFFFF9A9A, false);
            }
            y += ROW_HEIGHT;
        }

        if (entries.size() > shown) {
            graphics.drawString(this.font,
                    Component.literal("还有 " + (entries.size() - shown) + " 项未显示"),
                    panelLeft + 20, y + 4, 0xFFAAAAAA, false);
            y += ROW_HEIGHT;
        }

        graphics.drawCenteredString(this.font, Component.literal("ESC 关闭"),
                this.width / 2, panelTop + 108, 0xFFAAAAAA);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
