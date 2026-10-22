package melonslise.locks.common.init;

import melonslise.locks.Locks;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

public final class LocksBlockTags
{
	private LocksBlockTags() {}

	public static final TagKey<Block>
		LOCKABLE = bind("lockable"),
		// Blocks that automatic generation never locks, whatever their category. Empty by default.
		GENERATION_BLACKLIST = bind("generation_blacklist"),
		// Extra single-block barrel targets for blocks that are not BarrelBlock subclasses. Membership alone is not
		// enough: the block entity must also be a loot container. Empty by default.
		BARREL_TARGETS = bind("barrel_targets");

	public static TagKey<Block> bind(String name)
	{
		return BlockTags.create(new ResourceLocation(Locks.ID, name));
	}
}
