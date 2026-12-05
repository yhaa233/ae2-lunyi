package com.dianzhong.lunyi.compat.ae2;

import appeng.api.stacks.AEKey;
import com.dianzhong.lunyi.compat.ae2.planner.CraftPlan;

/**
 * Replaces the ThreadLocal flag cluster in WheelchairCpu.
 * CraftExecutor returns one of these; CraftingSubmitMixin switches on it.
 */
public sealed interface SubmitOutcome {
    /** Crafting succeeded; materials consumed, outputs queued in PendingDeliveries. */
    record Success(@org.jetbrains.annotations.Nullable appeng.api.networking.crafting.ICraftingLink link) implements SubmitOutcome {}

    /** The grid has reached its short-term request limit for this output. */
    record Busy() implements SubmitOutcome {}
    record InsufficientStorage() implements SubmitOutcome {}

    /** CraftPlanner2 could not build a valid plan (missing materials or validation errors). */
    record PlanFailed(CraftPlan plan) implements SubmitOutcome {}

    /** Storage extraction failed mid-transaction (already-consumed items rolled back). */
    record MissingMaterials(AEKey item, long need, long have) implements SubmitOutcome {}

    /** A pattern's encoded recipe no longer matches the current recipe definition. */
    record StalePattern(AEKey item) implements SubmitOutcome {}

    /** Pattern could not be verified (no recipe info available); hand off to another CPU. */
    record Unverifiable(AEKey item) implements SubmitOutcome {}

    /** Pattern is forged / not a real recipe; block the whole job. */
    record Rejected(AEKey item) implements SubmitOutcome {}

    /** This job doesn't belong to us (no core/wheelchair on this grid, or config disabled). */
    record NotOurs() implements SubmitOutcome {}
}
