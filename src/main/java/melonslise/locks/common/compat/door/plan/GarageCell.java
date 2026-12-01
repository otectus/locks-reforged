package melonslise.locks.common.compat.door.plan;

import java.util.Objects;

import javax.annotation.Nullable;

import net.minecraft.core.Direction;

/**
 * One block as the Macaw's garage planners see it. The block identity is an opaque key (the Block instance at runtime,
 * a plain string in tests): the native code compares identities with {@code ==}, never classes or names, so two garage
 * colours are two different doors.
 */
public record GarageCell(Kind kind, @Nullable Object block, @Nullable Part part, @Nullable Direction facing, boolean open, boolean powered)
{
	public enum Kind
	{
		/** {@code BlockState#isAir}: air, cave air and the void air returned outside the build height. */
		AIR,
		GARAGE,
		/** Anything else: an obstruction for the native downward fill, never a member. */
		OTHER
	}

	/** {@code GarageDoor.GaragePart}. BOTTOM only exists in the persistent-panel (1.1.2) family. */
	public enum Part
	{
		TOP,
		MIDDLE,
		BOTTOM
	}

	public static final GarageCell AIR = new GarageCell(Kind.AIR, null, null, null, false, false);
	public static final GarageCell OTHER = new GarageCell(Kind.OTHER, null, null, null, false, false);

	public static GarageCell garage(Object block, Part part, Direction facing, boolean open, boolean powered)
	{
		return new GarageCell(Kind.GARAGE, Objects.requireNonNull(block), part, facing, open, powered);
	}

	public boolean isAir()
	{
		return this.kind == Kind.AIR;
	}

	/** The native {@code getBlock() == this} test. */
	public boolean isBlock(Object block)
	{
		return this.kind == Kind.GARAGE && Objects.equals(this.block, block);
	}

	public GarageCell withOpen(boolean open)
	{
		return new GarageCell(this.kind, this.block, this.part, this.facing, open, this.powered);
	}

	public GarageCell withPowered(boolean powered)
	{
		return new GarageCell(this.kind, this.block, this.part, this.facing, this.open, powered);
	}
}
