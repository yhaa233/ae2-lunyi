package com.dianzhong.lunyi.item;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.ArmillaryKeystoneBlock;
import com.dianzhong.lunyi.block.PrismCoreBlock;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.network.ScepterPreviewPayload.GhostBlock;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;

public final class MultiblockBuilderItem extends Item {
    private static final String MESSAGE = "message.ae2_lunyi.builder.";

    public enum Kind {
        GLOBE,
        PRISM,
        ARMILLARY
    }

    private final Kind kind;

    public MultiblockBuilderItem() {
        this(Kind.GLOBE);
    }

    public MultiblockBuilderItem(boolean prism) {
        this(prism ? Kind.PRISM : Kind.GLOBE);
    }

    public MultiblockBuilderItem(Kind kind) {
        super(new Properties().stacksTo(1).rarity(Rarity.EPIC));
        this.kind = kind == null ? Kind.GLOBE : kind;
    }

    public Kind kind() {
        return kind;
    }

    public boolean isPrism() {
        return kind == Kind.PRISM;
    }

    public boolean isArmillary() {
        return kind == Kind.ARMILLARY;
    }

    @Nullable
    public BuilderPlan plan(Direction facing) {
        return switch (kind) {
            case PRISM -> BuilderPlan.prism(facing);
            case ARMILLARY -> BuilderPlan.armillary(facing);
            case GLOBE -> BuilderPlan.globe(facing);
        };
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("item.ae2_lunyi.multiblock_builder.materials").withStyle(ChatFormatting.GOLD));
        var point = GoldenScepterItem.getAeLinkPos(stack);
        if (point != null) lines.add(Component.literal("ME  "+point.dimension().location()+"  "+point.pos().toShortString())
                .withStyle(ChatFormatting.AQUA));
        if (kind == Kind.PRISM) {
            if (!com.dianzhong.lunyi.block.AstralResearchData.isClientStargateUnlocked()) {
                lines.add(Component.translatable("item.ae2_lunyi.prism_builder.research_locked").withStyle(ChatFormatting.RED));
            }
            lines.add(Component.translatable("item.ae2_lunyi.prism_builder.size").withStyle(ChatFormatting.AQUA));
            lines.add(Component.translatable("item.ae2_lunyi.prism_builder.use").withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("message.ae2_lunyi.prism.link").withStyle(ChatFormatting.LIGHT_PURPLE));
            lines.add(Component.translatable("item.ae2_lunyi.multiblock_builder.preview").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (kind == Kind.ARMILLARY) {
            lines.add(Component.translatable("item.ae2_lunyi.armillary_builder.size").withStyle(ChatFormatting.GOLD));
            lines.add(Component.translatable("item.ae2_lunyi.armillary_builder.use").withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("item.ae2_lunyi.armillary_builder.showcase").withStyle(ChatFormatting.YELLOW));
            lines.add(Component.translatable("item.ae2_lunyi.multiblock_builder.preview").withStyle(ChatFormatting.GRAY));
            return;
        }
        lines.add(Component.translatable("item.ae2_lunyi.multiblock_builder.globe").withStyle(ChatFormatting.AQUA));
        lines.add(Component.translatable("item.ae2_lunyi.multiblock_builder.use").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.ae2_lunyi.multiblock_builder.preview").withStyle(ChatFormatting.GRAY));
        lines.add(Component.translatable("item.ae2_lunyi.multiblock_builder.repair").withStyle(ChatFormatting.GOLD));
    }

    @Nullable
    public static BlockHitResult pick(Player player) {
        var hit = player.pick(64, 1, false);
        return hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK ? block : null;
    }

    @Nullable
    public static BlockPos entrance(Player player, BlockPos clicked, Direction face) {
        // Align to an existing step when repairing, or to the replaceable grass itself.
        if (player.isShiftKeyDown() || BuilderPlan.replaceable(player.level().getBlockState(clicked))) return clicked;
        return face == Direction.UP ? clicked.above() : null;
    }

    // Outside vanilla reach the game invokes use(). Resolve the ray on the server too, then
    // re-enter the normal stack placement path for NeoForge snapshots and claim events.
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        BlockHitResult hit = pick(player);
        if (hit == null) {
            if (!level.isClientSide()) message(player, "ground");
            return InteractionResultHolder.fail(stack);
        }
        return new InteractionResultHolder<>(stack.useOn(new UseOnContext(player, hand, hit)), stack);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getLevel().isClientSide()) return InteractionResult.SUCCESS;
        if (!(context.getPlayer() instanceof ServerPlayer player) || !player.mayBuild()
                || player.isSpectator() || player.getCooldowns().isOnCooldown(this)) return InteractionResult.FAIL;
        var level = player.serverLevel();
        var clicked = context.getClickedPos();
        var tool = context.getItemInHand();
        if (player.isShiftKeyDown()) {
            if (Ae2Compat.tryBindWirelessAccessPoint(level,clicked,tool)) {
                player.displayClientMessage(Component.translatable(MESSAGE+"linked"),true);
                return InteractionResult.CONSUME;
            }
            if (isPrism() && level.getBlockEntity(clicked) instanceof PrismCoreBlock.Core core) {
                var point = GoldenScepterItem.getAeLinkPos(tool);
                if (point != null) core.bind(point.equals(core.wireless()) ? null : point);
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism."+
                        (point == null ? "link" : core.wireless() == null ? "wired" : "linked")),true);
                return InteractionResult.CONSUME;
            }
        }
        BlockPos origin = entrance(player, clicked, context.getClickedFace());
        if (origin == null) return message(player, "ground");
        BuilderPlan plan = plan(player.getDirection());
        if (plan == null) return message(player,
                kind == Kind.PRISM ? "prism_missing" : kind == Kind.ARMILLARY ? "armillary_missing" : "missing");
        if (isPrism()) {
            var core = origin.relative(player.getDirection(), BuilderPlan.PRISM_FRONT).above(16);
            if (level.hasChunk(core.getX() >> 4, core.getZ() >> 4)) {
                var state = level.getBlockState(core);
                if (state.getBlock() instanceof PrismCoreBlock && state.getValue(PrismCoreBlock.PHASE) != PrismCoreBlock.IDLE)
                    return message(player, "prism_complete");
            }
        }
        if (kind == Kind.GLOBE) plan = plan.forSite(level, player, origin);
        boolean upgrading = !plan.previous().isEmpty();
        var changes = new ArrayList<GhostBlock>();
        var conflict = plan.check(level, player, origin, changes);
        if (conflict != null) return message(player, conflict.reason(), conflict.pos().toShortString());
        if (changes.isEmpty()) return message(player,
                kind == Kind.PRISM ? "prism_complete" : kind == Kind.ARMILLARY ? "armillary_complete" : "complete");
        var wireless = GoldenScepterItem.getAeLinkPos(tool);
        final BuilderMaterials materials;
        if (player.isCreative()) {
            materials = null;
        } else {
            if (wireless == null) return message(player,"unlinked");
            var stock = Ae2Compat.builderStock(player,wireless);
            if (stock == null) return message(player,"offline");
            materials = new BuilderMaterials(stock);
            if (!materials.reserve(player,changes)) return InteractionResult.FAIL;
        }

        // NeoForge captures the changes until the multi-place event is accepted. On an
        // interrupted write, restore just this attempt before returning to the event hook.
        int start = level.capturedBlockSnapshots.size();
        try {
            for (var block : changes) {
                BlockPos pos = origin.offset(block.offset());
                if ((!upgrading && !BuilderPlan.replaceable(level.getBlockState(pos))) ||
                        !level.setBlock(pos, block.state(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) {
                    throw new IllegalStateException("Could not place builder block at "+pos);
                }
            }
        } catch (RuntimeException ex) {
            try {
                rollback(level, start);
            } finally {
                if (materials != null) materials.refund(player);
            }
            ae2lunyi.LOGGER.error("Builder interrupted at {}", origin, ex);
            return message(player, "failed");
        }
        player.getCooldowns().addCooldown(this, 20);
        // A claim may still cancel the entire placement when this method returns.
        if (materials != null && level.capturedBlockSnapshots.size() > start)
            materials.watch(level.capturedBlockSnapshots.getFirst());
        var checkPos = origin.offset(changes.getFirst().offset());
        var expected = level.getBlockState(checkPos);
        var lens = origin.relative(player.getDirection(),BuilderPlan.PRISM_FRONT).above(16);
        var keystonePos = origin.relative(player.getDirection(), ArmillaryKeystoneBlock.FRONT_OFFSET)
                .above(ArmillaryKeystoneBlock.KEYSTONE_Y);
        int count = changes.size();
        var server = level.getServer();
        server.tell(new TickTask(server.getTickCount(), () -> {
            if ((materials != null && !materials.finish(player)) || level.getBlockState(checkPos) != expected) {
                message(player, "protected", checkPos.toShortString());
                return;
            }
            if (isPrism() && wireless != null && level.getBlockEntity(lens) instanceof PrismCoreBlock.Core core) core.bind(wireless);
            if (isArmillary()) ArmillaryKeystoneBlock.tryFormNow(level, keystonePos);
            level.playSound(null, origin, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1F, 1.1F);
            String placedKey = kind == Kind.PRISM ? "prism_placed"
                    : kind == Kind.ARMILLARY ? "armillary_placed"
                    : (upgrading ? "upgraded" : "placed");
            player.displayClientMessage(Component.translatable(MESSAGE + placedKey, count)
                    .withStyle(ChatFormatting.AQUA), true);
        }));
        return InteractionResult.CONSUME;
    }

    private static void rollback(ServerLevel level, int start) {
        boolean capturing = level.captureBlockSnapshots;
        boolean restoring = level.restoringBlockSnapshots;
        try {
            level.captureBlockSnapshots = false;
            level.restoringBlockSnapshots = true;
            var snapshots = level.capturedBlockSnapshots;
            while (snapshots.size() > start) snapshots.removeLast().restore();
        } finally {
            level.restoringBlockSnapshots = restoring;
            level.captureBlockSnapshots = capturing;
        }
    }

    private static InteractionResult message(Player player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(MESSAGE + key, args).withStyle(ChatFormatting.RED), true);
        return InteractionResult.FAIL;
    }
}
