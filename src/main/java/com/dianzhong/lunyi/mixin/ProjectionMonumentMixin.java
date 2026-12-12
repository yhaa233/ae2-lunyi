package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.network.StructurePreviewWorld;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.levelgen.structure.structures.OceanMonumentPieces$OceanMonumentPiece")
abstract class ProjectionMonumentMixin extends StructurePiece {
    protected ProjectionMonumentMixin(StructurePieceType type, int depth, BoundingBox box) {
        super(type, depth, box);
    }

    @Inject(method = "spawnElder", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$deferElder(WorldGenLevel world, BoundingBox box, int x, int y, int z, CallbackInfo ci) {
        if (StructurePreviewWorld.captureElder(world, box, getWorldPos(x, y, z))) ci.cancel();
    }
}
