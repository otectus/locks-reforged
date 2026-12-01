package melonslise.locks.common.util;

import java.util.Locale;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * Where a placed lock record came from. Optional, persisted provenance written by 1.8.0 and later.
 *
 * <p>Records saved before 1.8.0 carry no origin and read back as {@link #LEGACY_UNKNOWN}, which means "not known",
 * never "generated". Nothing may infer an origin from a missing owner, from a record sitting inside a structure, or
 * from its lock tier: only code that actually created the record may name its origin.
 */
public enum LockOrigin
{
	/** Placed by a player with a lock item. */
	PLAYER,
	/** Created by an automatic world-generation pass (natural generation or a structure respawn). */
	WORLDGEN,
	/** Created by an operator command ({@code /locks ensure}). */
	COMMAND,
	/** Placed as part of a structure template instance (the template's own lock data). */
	STRUCTURE_TEMPLATE,
	/** No provenance recorded: a record saved before origins existed, or a client-side view. */
	LEGACY_UNKNOWN;

	public static final String KEY = "Origin";

	/** Reads the optional origin tag. Absent or unrecognized values are {@link #LEGACY_UNKNOWN}, never an error. */
	public static LockOrigin fromNbt(CompoundTag nbt)
	{
		return nbt.contains(KEY, Tag.TAG_STRING) ? byName(nbt.getString(KEY)) : LEGACY_UNKNOWN;
	}

	/**
	 * Writes the origin tag. {@link #LEGACY_UNKNOWN} is written as no tag at all, so a record that never had an origin
	 * round-trips without gaining one and an older build reading the save sees exactly what it wrote.
	 */
	public static void toNbt(CompoundTag nbt, LockOrigin origin)
	{
		if(origin != null && origin != LEGACY_UNKNOWN)
			nbt.putString(KEY, origin.name());
	}

	public static LockOrigin byName(String name)
	{
		if(name == null)
			return LEGACY_UNKNOWN;
		for(LockOrigin origin : values())
			if(origin.name().equalsIgnoreCase(name))
				return origin;
		return LEGACY_UNKNOWN;
	}

	/**
	 * Whether an automatic pass may treat this record as its own: reset it, or replace it when its target was proven
	 * replaced. Player, command and unknown records are never claimed by automation.
	 */
	public boolean isAutomatic()
	{
		return this == WORLDGEN || this == STRUCTURE_TEMPLATE;
	}

	/** Lower-case name for operator-facing diagnostics. */
	public String id()
	{
		return this.name().toLowerCase(Locale.ROOT);
	}
}
