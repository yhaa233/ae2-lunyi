package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.ae2lunyi;

import net.minecraft.core.NonNullList;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 背包保存的兜底。
 * <p>
 * 某些物品（例如组件数据不完整、附魔引用失效、ENTITY_DATA 缺 id）在 {@code ItemStack.save}
 * 时会抛异常，原版会让整个存档保存失败并崩溃。这里严格按照原版槽位编号规则
 * （主背包 {@code 0..35}、护甲 {@code 100..103}、副手 {@code 150}）逐个物品保存，
 * 损坏条目跳过并记日志，其余物品正常存档；读档时同时兼容并自动恢复旧版误保存为
 * {@code 36..40} 的护甲与副手槽位。
 */
@Mixin(Inventory.class)
public abstract class InventorySaveMixin {
    @Shadow
    @Final
    public NonNullList<ItemStack> items;

    @Shadow
    @Final
    public NonNullList<ItemStack> armor;

    @Shadow
    @Final
    public NonNullList<ItemStack> offhand;

    @Shadow
    @Final
    public Player player;

    @Inject(method = "save", at = @At("HEAD"), cancellable = true, require = 0, expect = 0)
    private void ae2lunyi$safeSave(ListTag listTag, CallbackInfoReturnable<ListTag> cir) {
        ae2lunyi$saveSection(listTag, this.items, 0);
        ae2lunyi$saveSection(listTag, this.armor, 100);
        ae2lunyi$saveSection(listTag, this.offhand, 150);
        cir.setReturnValue(listTag);
    }

    @Unique
    private void ae2lunyi$saveSection(ListTag listTag, NonNullList<ItemStack> section, int slotOffset) {
        var registries = this.player.registryAccess();
        for (int i = 0; i < section.size(); i++) {
            ItemStack stack = section.get(i);
            if (stack.isEmpty()) {
                continue;
            }
            int slotId = i + slotOffset;
            CompoundTag entry = new CompoundTag();
            entry.putByte("Slot", (byte) slotId);
            try {
                listTag.add(stack.save(registries, entry));
            } catch (Throwable t) {
                ae2lunyi.LOGGER.error(
                        "Skipping un-saveable item in slot {} ({}): {}", slotId, stack, t.getMessage());
            }
        }
    }

    /**
     * 兼容恢复：若旧版模组曾把护甲/副手误写成槽位 36..40，则在原版 load 之后将其恢复到空槽中。
     */
    @Inject(method = "load", at = @At("TAIL"), require = 0, expect = 0)
    private void ae2lunyi$recoverLegacySlots(ListTag listTag, CallbackInfo ci) {
        int itemsSize = this.items.size();
        int armorEnd = itemsSize + this.armor.size();
        int offhandEnd = armorEnd + this.offhand.size();
        var registries = this.player.registryAccess();
        int recovered = 0;

        for (int i = 0; i < listTag.size(); i++) {
            CompoundTag entry = listTag.getCompound(i);
            int slot = entry.getByte("Slot") & 255;
            if (slot >= itemsSize && slot < armorEnd) {
                int armorIdx = slot - itemsSize;
                if (this.armor.get(armorIdx).isEmpty()) {
                    ItemStack stack = ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY);
                    if (!stack.isEmpty()) {
                        this.armor.set(armorIdx, stack);
                        recovered++;
                    }
                }
            } else if (slot >= armorEnd && slot < offhandEnd) {
                int offhandIdx = slot - armorEnd;
                if (this.offhand.get(offhandIdx).isEmpty()) {
                    ItemStack stack = ItemStack.parse(registries, entry).orElse(ItemStack.EMPTY);
                    if (!stack.isEmpty()) {
                        this.offhand.set(offhandIdx, stack);
                        recovered++;
                    }
                }
            }
        }

        if (recovered > 0) {
            ae2lunyi.LOGGER.info("Recovered {} legacy armor/offhand item(s) saved in slots 36-40 for player {}",
                    recovered, this.player.getScoreboardName());
        }
    }
}
