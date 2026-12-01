package melonslise.locks.common.worldgen.locks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.worldgen.LockGenerationPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;

/**
 * Deterministic chance and tier rolls: stable for one container, different between containers, worlds, dimensions and
 * respawn epochs. (Lock combinations and credentials never use them; they keep their own server-side entropy.)
 */
public class GenerationRollsTest
{
	@Test
	void sameInputsSameSequence()
	{
		long pos = BlockPos.asLong(120, 64, -33);
		RandomSource a = GenerationRolls.forCandidate(42L, "minecraft:overworld", pos, 0L);
		RandomSource b = GenerationRolls.forCandidate(42L, "minecraft:overworld", pos, 0L);
		for(int i = 0; i < 16; ++i)
			assertEquals(a.nextLong(), b.nextLong());
	}

	@Test
	void everyInputMatters()
	{
		long pos = BlockPos.asLong(120, 64, -33);
		Set<Long> seeds = new HashSet<>();
		seeds.add(GenerationRolls.seed(42L, "minecraft:overworld", pos, 0L));
		seeds.add(GenerationRolls.seed(43L, "minecraft:overworld", pos, 0L));
		seeds.add(GenerationRolls.seed(42L, "minecraft:the_nether", pos, 0L));
		seeds.add(GenerationRolls.seed(42L, "minecraft:overworld", BlockPos.asLong(121, 64, -33), 0L));
		seeds.add(GenerationRolls.seed(42L, "minecraft:overworld", pos, 7000L));
		assertEquals(5, seeds.size());
	}

	@Test
	void chanceRollsAreStableAndRoughlyFair()
	{
		int passed = 0;
		for(int x = 0; x < 2000; ++x)
		{
			long pos = BlockPos.asLong(x, 70, x * 3);
			boolean first = LockGenerationPolicy.passes(0.5d, GenerationRolls.forCandidate(9L, "minecraft:overworld", pos, 0L).nextDouble());
			boolean again = LockGenerationPolicy.passes(0.5d, GenerationRolls.forCandidate(9L, "minecraft:overworld", pos, 0L).nextDouble());
			assertEquals(first, again, "the finalizer reaches the feature's verdict");
			if(first)
				++passed;
		}
		assertEquals(1000d, passed, 120d, "a 0.5 chance passes about half of the containers");
	}
}
