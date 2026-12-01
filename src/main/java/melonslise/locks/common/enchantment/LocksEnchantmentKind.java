package melonslise.locks.common.enchantment;

/**
 * The twelve Locks Reforged enchantments as plain data, so enablement and weighting can be reasoned about and
 * unit-tested without a registry. {@link EnchantmentPolicy} maps the registered enchantments onto these.
 *
 * <p>The label matches the wording of the existing {@code Enable ...} keys, so the new per-enchantment acquisition
 * keys read the same way in the server config.
 */
public enum LocksEnchantmentKind
{
	SHOCKING("shocking", "Shocking", Target.LOCK),
	STURDY("sturdy", "Sturdy", Target.LOCK),
	COMPLEXITY("complexity", "Complexity", Target.LOCK),
	SILENT("silent", "Silent", Target.LOCK),
	AUTO_PICK("auto_pick", "Auto Pick", Target.LOCK),
	REINFORCED("reinforced", "Reinforced", Target.LOCK),
	AWARENESS("awareness", "Awareness", Target.LOCK),
	FINESSE("finesse", "Finesse", Target.LOCK_PICK),
	ATTUNEMENT("attunement", "Attunement", Target.LOCK_PICK),
	GROUNDED("grounded", "Grounded", Target.LOCK_PICK),
	QUIET_HAND("quiet_hand", "Quiet Hand", Target.LOCK_PICK),
	LAST_CATCH("last_catch", "Last Catch", Target.LOCK_PICK);

	public enum Target
	{
		LOCK,
		LOCK_PICK
	}

	/** Registry path under the {@code locks} namespace. */
	public final String id;
	public final String label;
	public final Target target;

	LocksEnchantmentKind(String id, String label, Target target)
	{
		this.id = id;
		this.label = label;
		this.target = target;
	}
}
