package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public enum SelectionTarget {
    FIRST, SECOND, BOX;

    private static String key(CreationAuthority authority) {
        return "SelectionTarget_" + authority.name();
    }

    public void save(ItemStack stack, CreationAuthority authority) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putByte(key(authority), (byte) ordinal()));
    }

    public static SelectionTarget read(ItemStack stack, CreationAuthority authority, boolean first, boolean second) {
        if (!first) return SECOND;
        if (!second) return FIRST;
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        String key = key(authority);
        int id = tag.contains(key) ? tag.getByte(key) : SECOND.ordinal();
        return id >= 0 && id < values().length ? values()[id] : SECOND;
    }

    public record Points(@Nullable GlobalPos first, @Nullable GlobalPos second) {}

    public static Points points(ItemStack stack, CreationAuthority authority) {
        return switch (authority) {
            case TIME -> {
                var s = GoldenScepterItem.readTimeSettings(stack);
                yield new Points(s.pos1(), s.pos2());
            }
            case SPACE -> {
                var s = GoldenScepterItem.readSpaceSettings(stack);
                yield new Points(s.pos1(), s.pos2());
            }
            default -> new Points(null, null);
        };
    }

    // Clamp the displacement once for the whole box, so a height limit never squashes it.
    public Points move(GlobalPos first, GlobalPos second, Direction facing, int delta,
                       int spanX, int spanY, int spanZ, int minY, int maxY) {
        if ((this != SECOND && first == null) || (this != FIRST && second == null)
                || (first != null && second != null && !first.dimension().equals(second.dimension()))) {
            return new Points(first, second);
        }
        var axis = facing.getAxis();
        int step = facing.getAxisDirection().getStep() * Math.clamp(delta, -50, 50);
        int min = axis == Direction.Axis.Y ? minY : -30_000_000;
        int max = axis == Direction.Axis.Y ? maxY : 29_999_999;
        var selected = this == SECOND ? second : first;
        var other = this == SECOND ? first : second;
        int a = selected.pos().get(axis);
        int low = min - a, high = max - a;
        if (other != null) {
            int b = other.pos().get(axis);
            if (this == BOX) {
                low = Math.max(low, min - b);
                high = Math.min(high, max - b);
            } else {
                int radius = axis.choose(spanX, spanY, spanZ) - 1;
                low = Math.max(low, b - a - radius);
                high = Math.min(high, b - a + radius);
            }
        }
        if (low > high) return new Points(first, second);
        int distance = Math.clamp(step, low, high);
        return new Points(this == SECOND ? first : shift(first, axis, distance),
                this == FIRST ? second : shift(second, axis, distance));
    }

    private static GlobalPos shift(GlobalPos point, Direction.Axis axis, int distance) {
        return GlobalPos.of(point.dimension(), point.pos().relative(axis, distance));
    }

    @Nullable
    public static SelectionTarget pick(BlockPos first, BlockPos second, Vec3 start, Vec3 end) {
        double a = hit(first, start, end);
        double b = hit(second, start, end);
        if (first != null && second != null && (first.equals(second) || !Double.isFinite(Math.min(a, b)))) {
            var box = new AABB(first).minmax(new AABB(second));
            for (int i = 0; i < 4; i++) {
                double x = (i & 1) == 0 ? box.minX : box.maxX;
                double y = (i & 2) == 0 ? box.minY : box.maxY;
                double z = (i & 1) == 0 ? box.minZ : box.maxZ;
                double z2 = (i & 2) == 0 ? box.minZ : box.maxZ;
                if (edge(new AABB(box.minX, y, z, box.maxX, y, z), start, end)
                        || edge(new AABB(x, box.minY, z2, x, box.maxY, z2), start, end)
                        || edge(new AABB(x, y, box.minZ, x, y, box.maxZ), start, end)) return BOX;
            }
        }
        if (!Double.isFinite(Math.min(a, b))) return null;
        return a <= b ? FIRST : SECOND;
    }

    private static boolean edge(AABB edge, Vec3 start, Vec3 end) {
        var box = edge.inflate(0.16);
        return box.contains(start) || box.clip(start, end).isPresent();
    }

    private static double hit(BlockPos point, Vec3 start, Vec3 end) {
        if (point == null) return Double.POSITIVE_INFINITY;
        var box = new AABB(point).inflate(0.04);
        return box.contains(start) ? 0 : box.clip(start, end).map(start::distanceToSqr).orElse(Double.POSITIVE_INFINITY);
    }
}
