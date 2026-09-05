package melonslise.locks.common.storage;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;

/*
 * The player's pending lock selection, held as the locks:selection data attachment (LocksAttachments.SELECTION).
 * Purely transient: never serialized, never copied on death.
 */
public class Selection
{
	@Nullable
	public BlockPos pos;

	@Nullable
	public BlockPos get()
	{
		return this.pos;
	}

	public void set(@Nullable BlockPos pos)
	{
		this.pos = pos;
	}
}
