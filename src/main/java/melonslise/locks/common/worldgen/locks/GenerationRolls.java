package melonslise.locks.common.worldgen.locks;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

/**
 * The deterministic random source for a generated container's <b>chance and tier</b>, derived from the world seed, the
 * dimension, the container's canonical position and an epoch. The world-generation feature and the new-chunk
 * finalizer therefore reach the same decision for the same container, so a second pass can never reroll a chest the
 * first one skipped, and a chunk that is regenerated or revisited gets the same tier.
 *
 * <p>Deliberately <em>not</em> used for anything secret. A lock's combination and key credential keep coming from
 * their own server-side entropy ({@code Lock.from}), so knowing the world seed reveals at most which tier a container
 * would get, never how to open it. Enchantment rolls also use the pass's ordinary random source.
 *
 * <p>Passes over freshly generated chunks use epoch 0. Structure replacements and explicit integrations pass the game
 * time, so a later respawn of the same structure is a new roll while repeated callbacks within one tick agree.
 */
public final class GenerationRolls
{
	// Fixed salt so these rolls never line up with another seed-derived sequence that mixes the same inputs.
	private static final long SALT = 0x4C6F636B73476E31L;

	private GenerationRolls() {}

	/**
	 * @param dimension the dimension id, e.g. {@code minecraft:overworld}. {@link String#hashCode} is specified, so the
	 *                  result is stable across runs and JVMs
	 * @param packedPos the canonical position as {@code BlockPos#asLong}
	 */
	public static long seed(long worldSeed, String dimension, long packedPos, long epoch)
	{
		long h = mix(worldSeed ^ SALT);
		h = mix(h ^ dimension.hashCode());
		h = mix(h ^ packedPos);
		return mix(h ^ epoch);
	}

	public static RandomSource forCandidate(long worldSeed, String dimension, long packedPos, long epoch)
	{
		return new XoroshiroRandomSource(seed(worldSeed, dimension, packedPos, epoch));
	}

	// SplitMix64's finalizer: every input bit affects every output bit.
	private static long mix(long z)
	{
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
}
