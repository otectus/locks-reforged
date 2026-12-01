package melonslise.locks.common.worldgen.locks;

/**
 * Which automatic pass found a generated-container candidate. Every origin applies the same classification, valuation
 * and selection rules; they differ only in what they may assume about the blocks they read.
 */
public enum GenerationOrigin
{
	/** The {@code locks:lock_chests} biome feature, run while the chunk is still generating. */
	WORLDGEN_FEATURE("worldgen_feature", true),
	/** The safety net that runs once when a freshly generated chunk becomes a full chunk. */
	NEW_CHUNK_FINALIZATION("new_chunk_finalization", true),
	/** A structure regenerated inside chunks that already existed (Respawning Structures). */
	STRUCTURE_REPLACEMENT("structure_replacement", false),
	/** Another mod reported a region it has just placed, through {@link LocksGeneratedContainers}. */
	EXPLICIT_INTEGRATION("explicit_integration", false);

	public final String id;
	/**
	 * Whether every block this pass reads was placed by world generation and nothing else. Only these passes may trust
	 * a container's stored items as generated treasure, and only they share one deterministic decision per container;
	 * already generated chunks can hold player containers and get a fresh decision per event.
	 */
	public final boolean freshChunk;

	GenerationOrigin(String id, boolean freshChunk)
	{
		this.id = id;
		this.freshChunk = freshChunk;
	}

	public static GenerationOrigin byId(String id)
	{
		for(GenerationOrigin origin : values())
			if(origin.id.equals(id))
				return origin;
		return NEW_CHUNK_FINALIZATION;
	}
}
