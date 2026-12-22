package com.dianzhong.lunyi.item;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.List;
import java.util.UUID;

import com.dianzhong.lunyi.compat.ae2.planner.HugeCount;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.Nullable;

public class InfiniteStorageCellItem extends Item {
    private static final String CELL_ID = "ae2_lunyi_cell_id";
    private static final String STORED = "ae2_lunyi_cell_stored";
    private static final String STORED_HUGE = "ae2_lunyi_cell_stored_huge";
    private static final int MAX_INLINE_SUMMARY_DIGITS = 512;

    private static final String[] UNITS = {"", "K", "M", "G", "T", "P", "E", "Z", "Y", "R", "Q"};
    private static final MathContext DISPLAY_PRECISION = new MathContext(3);

    public InfiniteStorageCellItem() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(getDescriptionId() + ".stored", storedDisplay(stack))
                .withStyle(ChatFormatting.GRAY));
    }

    public static String storedDisplay(ItemStack stack) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (data.contains(STORED_HUGE)) {
            String huge = data.copyTag().getString(STORED_HUGE);
            if (!huge.isEmpty()) {
                return huge;
            }
        }
        return formatStored(stored(stack));
    }

    public static String formatStored(BigInteger amount) {
        if (amount == null || amount.signum() <= 0) {
            return "0";
        }
        if (amount.compareTo(BigInteger.valueOf(1000)) < 0) {
            return amount.toString();
        }
        if (amount.bitLength() > 2048) {
            return HugeCount.of(amount).formatShort();
        }
        BigDecimal rounded = new BigDecimal(amount).round(DISPLAY_PRECISION);
        int exponent = rounded.precision() - 1 - rounded.scale();
        int group = exponent / 3;
        if (group >= UNITS.length) {
            return rounded.movePointLeft(exponent).stripTrailingZeros().toPlainString() + "e" + exponent;
        }
        return rounded.movePointLeft(group * 3).stripTrailingZeros().toPlainString() + UNITS[group];
    }

    public static String formatStored(HugeCount amount) {
        return amount == null || amount.signum() <= 0 ? "0" : amount.formatShort();
    }

    @Nullable
    public static UUID id(ItemStack stack) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (!data.contains(CELL_ID)) {
            return null;
        }
        CompoundTag tag = data.copyTag();
        return tag.hasUUID(CELL_ID) ? tag.getUUID(CELL_ID) : null;
    }

    public static BigInteger stored(ItemStack stack) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (data.contains(STORED)) {
            byte[] amount = data.copyTag().getByteArray(STORED);
            if (amount.length > 0) {
                return new BigInteger(1, amount);
            }
        }
        if (data.contains(STORED_HUGE) && !data.copyTag().getString(STORED_HUGE).isEmpty()) {
            return BigInteger.ONE;
        }
        return BigInteger.ZERO;
    }

    public static void setIdIfAbsent(ItemStack stack, UUID id) {
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        if (data.contains(CELL_ID)) {
            return;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (!tag.hasUUID(CELL_ID)) {
                tag.putUUID(CELL_ID, id);
            }
        });
    }

    public static void setSummary(ItemStack stack, UUID id, BigInteger amount) {
        setSummaryHuge(stack, id, HugeCount.of(amount));
    }

    public static void setSummaryHuge(ItemStack stack, UUID id, HugeCount amount) {
        HugeCount safe = amount == null || amount.signum() <= 0 ? HugeCount.ZERO : amount;
        BigInteger inline = safe.toBigIntegerOrNull(MAX_INLINE_SUMMARY_DIGITS);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putUUID(CELL_ID, id);
            if (inline != null) {
                tag.putByteArray(STORED, inline.toByteArray());
                tag.remove(STORED_HUGE);
            } else {
                tag.remove(STORED);
                tag.putString(STORED_HUGE, safe.formatShort());
            }
        });
    }
}
