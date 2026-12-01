package melonslise.locks.common.worldgen.locks;

import javax.annotation.Nullable;

import melonslise.locks.common.service.LockTargetResolver;
import melonslise.locks.common.util.Cuboid6i;
import melonslise.locks.common.util.Transform;
import melonslise.locks.common.worldgen.LockGenerationPolicy;
import net.minecraft.core.BlockPos;

/**
 * One generated container that passed classification: everything the valuation, selection and commit steps need, read
 * once. Immutable.
 *
 * @param anchor          the canonical (owning) position; for a double chest, its left half
 * @param footprint       every block one lock covers
 * @param lootTable       the canonical half's unresolved loot table, or null
 * @param prefilled       no loot table, but stored items accepted as generated treasure
 * @param target          the lock geometry kind
 * @param kind            the generation category whose switch and chance apply
 * @param adapter         the id of the adapter that read it
 * @param partnerVerified false when the far half of a double chest is in a chunk that is not loaded yet: the decision is
 *                        made now from the canonical half, and committing waits for that chunk
 */
public record ContainerCandidate(BlockPos anchor, Cuboid6i footprint, String blockId, @Nullable String lootTable, boolean prefilled, Transform transform,
	LockTargetResolver.Kind target, LockGenerationPolicy.TargetKind kind, GenerationOrigin origin, String adapter, ContainerContents contents,
	boolean partnerVerified)
{
	public ContainerCandidate
	{
		anchor = anchor.immutable();
	}
}
