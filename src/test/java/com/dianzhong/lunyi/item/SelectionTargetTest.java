package com.dianzhong.lunyi.item;

import static org.junit.jupiter.api.Assertions.*;

import com.dianzhong.lunyi.item.GoldenScepterItem.CreationAuthority;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class SelectionTargetTest {
    private static GlobalPos at(int x, int y, int z) {
        return GlobalPos.of(Level.OVERWORLD, new BlockPos(x, y, z));
    }

    @Test
    void moveOnlyOnePointAllowCrossingAndNeverExtrudeSinglePoint() {
        var a = at(1, 10, 3);
        var b = at(5, 12, 4);
        var single = SelectionTarget.FIRST.move(a, null, Direction.NORTH, -1, 16, 5, 16, -64, 319);
        assertEquals(at(1, 10, 4), single.first());
        assertNull(single.second());
        var crossed = SelectionTarget.FIRST.move(a, b, Direction.EAST, 50, 16, 5, 16, -64, 319);
        assertEquals(at(20, 10, 3), crossed.first());
        assertEquals(b, crossed.second());
        var limited = SelectionTarget.SECOND.move(a, b, Direction.DOWN, 50, 16, 5, 16, -64, 319);
        assertEquals(at(5, 6, 4), limited.second());
        assertEquals(a, limited.first());
    }

    @Test
    void wholeBoxMovesFiftyEvenForTimeAndClampsBothPointsAtWorldHeight() {
        var a = at(8, 316, 7);
        var b = at(1, 318, 6);
        var moved = SelectionTarget.BOX.move(a, b, Direction.WEST, 50, 16, 5, 16, -64, 319);
        assertEquals(at(-42, 316, 7), moved.first());
        assertEquals(at(-49, 318, 6), moved.second());
        var raised = SelectionTarget.BOX.move(a, b, Direction.UP, 50, 16, 5, 16, -64, 319);
        assertEquals(at(8, 317, 7), raised.first());
        assertEquals(at(1, 319, 6), raised.second());
    }

    @Test
    void raySelectsNearestPointOrEdgeButNotInterior() {
        var a = BlockPos.ZERO;
        var b = new BlockPos(7, 7, 7);
        assertEquals(SelectionTarget.FIRST, SelectionTarget.pick(a, b, new Vec3(.5, .5, -5), new Vec3(.5, .5, 12)));
        assertEquals(SelectionTarget.SECOND, SelectionTarget.pick(a, b, new Vec3(7.5, 7.5, 12), new Vec3(7.5, 7.5, -5)));
        assertEquals(SelectionTarget.BOX, SelectionTarget.pick(a, b, new Vec3(4, 0, -5), new Vec3(4, 0, 12)));
        assertNull(SelectionTarget.pick(a, b, new Vec3(4, 4, -5), new Vec3(4, 4, 12)));
    }

    @Test
    void focusIsPerAuthorityAndSurvivesItemCopy() {
        var stack = new ItemStack(Items.STICK);
        SelectionTarget.BOX.save(stack, CreationAuthority.SPACE);
        SelectionTarget.FIRST.save(stack, CreationAuthority.TIME);
        assertEquals(SelectionTarget.BOX, SelectionTarget.read(stack.copy(), CreationAuthority.SPACE, true, true));
        assertEquals(SelectionTarget.FIRST, SelectionTarget.read(stack.copy(), CreationAuthority.TIME, true, true));
        assertEquals(SelectionTarget.SECOND, SelectionTarget.read(stack.copy(), CreationAuthority.SPACE, false, true));
        assertNull(SelectionTarget.points(stack, CreationAuthority.DESTRUCTION).first());
    }
}
