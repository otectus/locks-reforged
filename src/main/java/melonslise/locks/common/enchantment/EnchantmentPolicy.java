package melonslise.locks.common.enchantment;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.init.LocksEnchantments;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.Weight;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

/**
 * The one place that decides whether a Locks Reforged enchantment applies and how often it is randomly acquired.
 *
 * <p>Every effect lookup goes through {@link #level}, every availability filter through {@link #isEnabled}, and every
 * supported random pool through {@link #shapeCandidates} or {@link #pickUniform}. A disabled enchantment is therefore
 * inert everywhere at once — there is no second boolean read directly from the config that could keep an effect alive
 * behind a master switch.
 *
 * <p>Enchantments are data-driven in 1.21, so a Locks enchantment is recognised by its registry key, never by holder
 * identity: holders belong to one world's registry and go stale with it.
 *
 * <p>The effective policy is an immutable {@link EnchantmentPolicySnapshot} published through a volatile field and
 * rebuilt on config load/reload of the server spec (server side, and on clients when the server config is synced to
 * them). It resets to defaults when the server config unloads, so a second world in the same client session never
 * inherits the first world's policy.
 */
public final class EnchantmentPolicy
{
	private static volatile EnchantmentPolicySnapshot current = EnchantmentPolicySnapshot.DEFAULTS;
	// Bumped whenever a reload changes which enchantment effects apply. Picking sessions cache effective levels when
	// they open, so they compare against this and end instead of running on stale rules.
	private static final AtomicInteger EPOCH = new AtomicInteger();

	private static final Map<ResourceKey<Enchantment>, LocksEnchantmentKind> KINDS = buildKinds();

	// The acquisition source of the selection currently running on this thread, as a stack so nested selections
	// cannot leak into each other. Thread-local, so concurrent world-generation workers never see each other's source.
	private static final ThreadLocal<ArrayDeque<AcquisitionSource>> SCOPE = ThreadLocal.withInitial(ArrayDeque::new);

	private EnchantmentPolicy() {}

	public static EnchantmentPolicySnapshot snapshot()
	{
		return current;
	}

	public static int epoch()
	{
		return EPOCH.get();
	}

	// ---- Enablement and effects -------------------------------------------------------------------------------

	/** The Locks kind of an enchantment key, or null for vanilla and other mods' enchantments. */
	@Nullable
	public static LocksEnchantmentKind kindOf(@Nullable ResourceKey<Enchantment> key)
	{
		return key == null ? null : KINDS.get(key);
	}

	/** The Locks kind of an enchantment holder, or null for vanilla, other mods' and unregistered enchantments. */
	@Nullable
	public static LocksEnchantmentKind kindOf(@Nullable Holder<Enchantment> enchantment)
	{
		return enchantment == null ? null : enchantment.unwrapKey().map(KINDS::get).orElse(null);
	}

	public static boolean isLocksEnchantment(@Nullable Holder<Enchantment> enchantment)
	{
		return kindOf(enchantment) != null;
	}

	/**
	 * Whether the enchantment is effectively enabled (master AND its own switch). Always true for enchantments that
	 * are not Locks Reforged's. Deterministic — safe for filters that vanilla runs repeatedly for previews.
	 */
	public static boolean isEnabled(@Nullable Holder<Enchantment> enchantment)
	{
		LocksEnchantmentKind kind = kindOf(enchantment);
		return kind == null || current.isEnabled(kind);
	}

	public static boolean isEnabled(@Nullable ResourceKey<Enchantment> key)
	{
		LocksEnchantmentKind kind = kindOf(key);
		return kind == null || current.isEnabled(kind);
	}

	public static boolean isEnabled(LocksEnchantmentKind kind)
	{
		return current.isEnabled(kind);
	}

	/**
	 * The enchantment's level on the stack, or 0 when the enchantment is disabled. The single effect lookup. The holder
	 * is taken from the stack's own enchantments, so no registry access is needed and it works on any thread, and the
	 * level is read through the stack's gameplay hook, so other mods' level modifiers (GetEnchantmentLevelEvent) apply
	 * exactly as they do to vanilla enchantments.
	 */
	public static int level(ResourceKey<Enchantment> enchantment, ItemStack stack)
	{
		if(stack.isEmpty() || !isEnabled(enchantment))
			return 0;
		for(Holder<Enchantment> holder : stack.getTagEnchantments().keySet())
			if(holder.is(enchantment))
				return stack.getEnchantmentLevel(holder);
		return 0;
	}

	public static ResourceKey<Enchantment> key(LocksEnchantmentKind kind)
	{
		return switch(kind)
		{
			case SHOCKING -> LocksEnchantments.SHOCKING;
			case STURDY -> LocksEnchantments.STURDY;
			case COMPLEXITY -> LocksEnchantments.COMPLEXITY;
			case SILENT -> LocksEnchantments.SILENT;
			case AUTO_PICK -> LocksEnchantments.AUTO_PICK;
			case REINFORCED -> LocksEnchantments.REINFORCED;
			case AWARENESS -> LocksEnchantments.AWARENESS;
			case FINESSE -> LocksEnchantments.FINESSE;
			case ATTUNEMENT -> LocksEnchantments.ATTUNEMENT;
			case GROUNDED -> LocksEnchantments.GROUNDED;
			case QUIET_HAND -> LocksEnchantments.QUIET_HAND;
			case LAST_CATCH -> LocksEnchantments.LAST_CATCH;
		};
	}

	private static Map<ResourceKey<Enchantment>, LocksEnchantmentKind> buildKinds()
	{
		Map<ResourceKey<Enchantment>, LocksEnchantmentKind> map = new HashMap<>();
		for(LocksEnchantmentKind kind : LocksEnchantmentKind.values())
			map.put(key(kind), kind);
		return Map.copyOf(map);
	}

	// ---- Lifecycle --------------------------------------------------------------------------------------------

	/**
	 * Rebuilds and atomically publishes the policy from the loaded server config. Called for config Loading and
	 * Reloading of the server spec, including the copy a client receives when it joins a server.
	 */
	public static void rebuildFromConfig()
	{
		if(!LocksServerConfig.SPEC.isLoaded())
			return;
		EnchantmentPolicySnapshot.Builder b = EnchantmentPolicySnapshot.builder()
			.master(LocksServerConfig.ENABLE_LOCKS_ENCHANTMENTS.get());
		for(LocksEnchantmentKind kind : LocksEnchantmentKind.values())
			b.enabled(kind, LocksServerConfig.enableSwitch(kind).get())
				.kindMultiplier(kind, LocksServerConfig.acquisitionWeightMultiplier(kind).get());
		for(AcquisitionSource source : AcquisitionSource.values())
			b.sourceEnabled(source, LocksServerConfig.sourceEnabled(source).get())
				.sourceMultiplier(source, LocksServerConfig.sourceAppearanceMultiplier(source).get());
		b.traderLockEnchantChance(LocksServerConfig.TRADER_LOCK_ENCHANT_CHANCE.get());
		publish(b.build());
	}

	/** Back to defaults when the server config unloads (world closed, client disconnected). */
	public static void reset()
	{
		publish(EnchantmentPolicySnapshot.DEFAULTS);
	}

	public static void publish(EnchantmentPolicySnapshot next)
	{
		EnchantmentPolicySnapshot previous = current;
		current = next;
		if(!next.sameEffects(previous))
			EPOCH.incrementAndGet();
		for(String diagnostic : next.diagnostics())
			Locks.LOGGER.warn("Enchantment policy: {}", diagnostic);
		if(next != previous)
			Locks.LOGGER.debug("Published {}", next);
	}

	/**
	 * Whether an anvil result newly adds, or raises the level of, a disabled Locks enchantment compared with the left
	 * input. Reads stored enchantments for enchanted books, so book-on-book merges are covered too.
	 */
	public static boolean raisesDisabledEnchantment(ItemStack left, ItemStack result)
	{
		if(result.isEmpty())
			return false;
		return EnchantmentApplicationPolicy.raisesDisabled(levels(left), levels(result), key -> kindOf(key) != null && !isEnabled(key));
	}

	private static Map<ResourceKey<Enchantment>, Integer> levels(ItemStack stack)
	{
		Map<ResourceKey<Enchantment>, Integer> map = new HashMap<>();
		if(stack.isEmpty())
			return map;
		for(Object2IntMap.Entry<Holder<Enchantment>> entry : EnchantmentHelper.getEnchantmentsForCrafting(stack).entrySet())
			entry.getKey().unwrapKey().ifPresent(key -> map.put(key, entry.getIntValue()));
		return map;
	}

	// ---- Acquisition scope ------------------------------------------------------------------------------------

	/**
	 * Runs one selection under an acquisition source, restoring the previous source even if the selection throws.
	 * Weighted pools read the source in {@link #shapeCandidates}; without a scope nothing is reshaped.
	 */
	public static <T> T withSource(AcquisitionSource source, Supplier<T> selection)
	{
		ArrayDeque<AcquisitionSource> stack = SCOPE.get();
		stack.push(source);
		try
		{
			return selection.get();
		}
		finally
		{
			stack.pop();
		}
	}

	@Nullable
	public static AcquisitionSource currentSource()
	{
		return SCOPE.get().peek();
	}

	// ---- Weighted pools ---------------------------------------------------------------------------------------

	/**
	 * Reshapes a weighted candidate pool (vanilla's {@code getAvailableEnchantmentResults}) for the current source,
	 * before any selection or compatibility filtering happens: zero-weight Locks candidates are removed, the rest are
	 * reweighted, and every other candidate keeps its vanilla odds. With no source in scope, or when the source is at
	 * its defaults, the list is returned untouched. (Disabled enchantments never reach the list: the candidate stream
	 * is filtered by {@link #isEnabled} before vanilla builds it, whatever the source.)
	 */
	public static void shapeCandidates(List<EnchantmentInstance> list)
	{
		AcquisitionSource source = currentSource();
		if(source == null || list.isEmpty())
			return;
		EnchantmentPolicySnapshot policy = current;
		if(policy.isIdentity(source))
			return;
		int size = list.size();
		int[] baseline = new int[size];
		double[] factor = new double[size];
		boolean owned = false;
		for(int i = 0; i < size; ++i)
		{
			EnchantmentInstance inst = list.get(i);
			baseline[i] = inst.getWeight().asInt();
			LocksEnchantmentKind kind = kindOf(inst.enchantment);
			factor[i] = kind == null ? Double.NaN : policy.acquisitionFactor(source, kind);
			owned |= kind != null;
		}
		if(!owned)
			return;
		int[] weights = EnchantmentWeighting.weights(baseline, factor);
		List<EnchantmentInstance> shaped = new ArrayList<>(size);
		for(int i = 0; i < size; ++i)
		{
			EnchantmentInstance inst = list.get(i);
			if(weights[i] <= 0)
			{
				logRejected(source, inst.enchantment, policy);
				continue;
			}
			shaped.add(weights[i] == baseline[i] ? inst : new WeightedEnchantmentInstance(inst.enchantment, inst.level, weights[i]));
		}
		list.clear();
		list.addAll(shaped);
	}

	// ---- Uniform pools ----------------------------------------------------------------------------------------

	/**
	 * Whether a uniform pool for this source must leave vanilla's code path: the source is not at its defaults, or the
	 * pool contains a disabled Locks enchantment. In 1.21 uniform pools are tags or a datapack's explicit list and none
	 * of them goes through an availability check, so only this keeps a disabled enchantment out of them.
	 */
	public static boolean overridesUniform(AcquisitionSource source, List<Holder<Enchantment>> pool)
	{
		if(!current.isIdentity(source))
			return true;
		for(Holder<Enchantment> enchantment : pool)
			if(!isEnabled(enchantment))
				return true;
		return false;
	}

	/**
	 * Picks one candidate from a pool that vanilla draws uniformly: every candidate has baseline weight 1, Locks
	 * candidates are multiplied by their factor, and anything that ends at zero is removed first. Returns null when no
	 * eligible candidate remains, so the caller can fall back to an unenchanted result instead of looping.
	 */
	@Nullable
	public static Holder<Enchantment> pickUniform(AcquisitionSource source, List<Holder<Enchantment>> candidates, RandomSource rng)
	{
		if(candidates.isEmpty())
			return null;
		EnchantmentPolicySnapshot policy = current;
		int size = candidates.size();
		int[] baseline = new int[size];
		double[] factor = new double[size];
		for(int i = 0; i < size; ++i)
		{
			baseline[i] = 1;
			LocksEnchantmentKind kind = kindOf(candidates.get(i));
			factor[i] = kind == null ? Double.NaN : policy.acquisitionFactor(source, kind);
		}
		int[] weights = EnchantmentWeighting.weights(baseline, factor);
		for(int i = 0; i < size; ++i)
			if(weights[i] <= 0)
				logRejected(source, candidates.get(i), policy);
		long total = EnchantmentWeighting.total(weights);
		if(total <= 0L)
			return null;
		int index = EnchantmentWeighting.select(weights, rng.nextInt((int) total));
		return index < 0 ? null : candidates.get(index);
	}

	private static void logRejected(AcquisitionSource source, Holder<Enchantment> enchantment, EnchantmentPolicySnapshot policy)
	{
		if(!Locks.LOGGER.isDebugEnabled())
			return;
		LocksEnchantmentKind kind = kindOf(enchantment);
		String reason = kind == null ? "not_owned"
			: !policy.isMasterEnabled() ? "master_disabled"
			: !policy.isEnabled(kind) ? "enchantment_disabled"
			: !policy.isSourceEnabled(source) ? "source_disabled"
			: "zero_weight";
		Locks.LOGGER.debug("Enchantment policy removed {} from a {} pool: {}", enchantment.unwrapKey().map(key -> key.location().toString()).orElse("?"),
			source.id, reason);
	}

	/** An enchantment candidate whose weight was set by this policy rather than taken from its definition. */
	public static final class WeightedEnchantmentInstance extends EnchantmentInstance
	{
		private final Weight weight;

		public WeightedEnchantmentInstance(Holder<Enchantment> enchantment, int level, int weight)
		{
			super(enchantment, level);
			this.weight = Weight.of(weight);
		}

		@Override
		public Weight getWeight()
		{
			return this.weight;
		}
	}
}
