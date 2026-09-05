package melonslise.locks.common.steel;

import java.util.Locale;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.conditions.ICondition;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;

/**
 * A recipe/advancement condition ({@code "type": "locks:steel"}) that gates a recipe on the current
 * {@link NativeSteelPolicy} decision. Unlike NeoForge's stock {@code neoforge:tag_empty}, it filters out Locks' own
 * tag entries, so it can tell whether a <em>foreign</em> mod actually provides steel even though Locks always
 * populates {@code c:ingots/steel}.
 *
 * <p>Usage — one {@code query} per condition:
 * <pre>{@code
 *   { "type": "locks:steel", "query": "native_ingot" }      // load only when the native ingot is active
 *   { "type": "locks:steel", "query": "native_nugget" }     // load only when the native nugget is active
 *   { "type": "locks:steel", "query": "steel_available" }   // load when any steel ingot exists (native or foreign)
 * }</pre>
 * Negate with the stock {@code neoforge:not} wrapper (e.g. the iron-mechanism fallback loads when steel is absent).
 */
public final class NativeSteelCondition implements ICondition
{
	public static final ResourceLocation NAME = Locks.id("steel");

	public enum Query
	{
		/** Native steel ingot fallback is active. */
		NATIVE_INGOT,
		/** Native steel nugget fallback is active. */
		NATIVE_NUGGET,
		/** Native steel ore generation is active. */
		NATIVE_ORE,
		/** A steel ingot exists at all (native fallback or any foreign provider). */
		STEEL_AVAILABLE;

		/** The lowercase form written in JSON, unchanged from 1.20.1 so shipped condition files still parse. */
		public String getSerializedName()
		{
			return this.name().toLowerCase(Locale.ROOT);
		}

		// comapFlatMap, not xmap: valueOf throws, and an unknown value in a datapack has to come back as a codec
		// error the loader can report against the offending file, not as an exception out of recipe parsing.
		public static final Codec<Query> CODEC = Codec.STRING.comapFlatMap(raw ->
		{
			for(Query query : values())
				if(query.getSerializedName().equals(raw.toLowerCase(Locale.ROOT)))
					return DataResult.success(query);
			return DataResult.error(() -> "Unknown locks:steel query: " + raw);
		}, Query::getSerializedName);
	}

	// Forge's IConditionSerializer is gone: a condition now carries its own MapCodec, registered by id in
	// NeoForgeRegistries.Keys.CONDITION_CODECS (LocksConditions). The JSON field name and accepted values are
	// unchanged.
	public static final MapCodec<NativeSteelCondition> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
		Query.CODEC.fieldOf("query").forGetter(c -> c.query)
	).apply(inst, NativeSteelCondition::new));

	private final Query query;

	public NativeSteelCondition(Query query)
	{
		this.query = query;
	}

	@Override
	public MapCodec<? extends ICondition> codec()
	{
		return CODEC;
	}

	@Override
	public boolean test(IContext context)
	{
		NativeSteelState state = NativeSteelPolicy.compute(new ConditionTagView(context), currentMode());
		switch (query)
		{
			case NATIVE_INGOT:
				return state.nativeIngotActive();
			case NATIVE_NUGGET:
				return state.nativeNuggetActive();
			case NATIVE_ORE:
				return state.nativeOreActive();
			case STEEL_AVAILABLE:
			default:
				return state.steelAvailable();
		}
	}

	/**
	 * The configured steel mode, defaulting to {@link SteelMaterialMode#AUTO} if the SERVER config is not loaded
	 * yet (recipe conditions can be evaluated in contexts where the server spec has not been populated).
	 */
	public static SteelMaterialMode currentMode()
	{
		try
		{
			if (LocksServerConfig.SPEC.isLoaded())
				return LocksServerConfig.STEEL_MATERIAL_MODE.get();
		}
		catch (RuntimeException ignored)
		{
			// Config not available in this context — fall through to AUTO.
		}
		return SteelMaterialMode.AUTO;
	}

	@Override
	public String toString()
	{
		return "locks:steel(" + query.getSerializedName() + ")";
	}
}
