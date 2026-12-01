package melonslise.locks.common.worldgen;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An {@link IdMatcher} for blocks, with its {@code #tag} entries resolved to tag keys once at config compile time.
 * Matching reads only the state and its id, so it is safe on world-generation threads.
 */
public record BlockMatcher(IdMatcher ids, List<TagKey<Block>> tags)
{
	public static final BlockMatcher NONE = new BlockMatcher(IdMatcher.none(), List.of());

	public BlockMatcher
	{
		tags = List.copyOf(tags);
	}

	public static BlockMatcher of(IdMatcher ids)
	{
		List<TagKey<Block>> tags = new ArrayList<>();
		for(String tag : ids.tags())
		{
			ResourceLocation id = ResourceLocation.tryParse(tag);
			if(id != null)
				tags.add(TagKey.create(Registries.BLOCK, id));
		}
		return new BlockMatcher(ids, tags);
	}

	public boolean isEmpty()
	{
		return this.ids.isEmpty();
	}

	public boolean matches(BlockState state, String blockId)
	{
		if(this.ids.matchesId(blockId))
			return true;
		for(TagKey<Block> tag : this.tags)
			if(state.is(tag))
				return true;
		return false;
	}
}
