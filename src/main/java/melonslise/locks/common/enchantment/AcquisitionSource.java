package melonslise.locks.common.enchantment;

/**
 * The random-acquisition paths whose Locks Reforged enchantment frequency the server config can tune. Each has its
 * own {@code Enabled} switch and {@code Appearance Multiplier} under {@code [Enchantments.Acquisition.<id>]}.
 *
 * <p>Weighted sources keep vanilla's rarity weights as their baseline; uniform sources pick every candidate with
 * equal baseline weight, exactly as vanilla does for them. Commands, {@code /give} with NBT and fixed datapack items
 * are not acquisition sources: frequency settings never touch administrator-authored stacks.
 */
public enum AcquisitionSource
{
	/** Enchanting-table offers for locks, lock picks and books. Weighted. */
	ENCHANTING_TABLE("enchanting_table", true),
	/** Loot functions {@code enchant_with_levels} (weighted) and {@code enchant_randomly} (uniform), books included. */
	RANDOM_LOOT("random_loot", true),
	/** Newly generated librarian enchanted-book offers. Uniform. */
	VILLAGER_BOOKS("villager_books", false),
	/** Enchantments on newly generated wandering-trader lock offers. Weighted. */
	WANDERING_TRADER_LOCKS("wandering_trader_locks", true),
	/** Enchantments on locks placed by world generation. Weighted. */
	GENERATED_LOCKS("generated_locks", true);

	public final String id;
	/** Documentation only: random_loot mixes a weighted and a uniform function. */
	public final boolean weighted;

	AcquisitionSource(String id, boolean weighted)
	{
		this.id = id;
		this.weighted = weighted;
	}
}
