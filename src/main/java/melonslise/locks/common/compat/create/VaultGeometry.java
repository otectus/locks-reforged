package melonslise.locks.common.compat.create;

import java.util.ArrayList;
import java.util.List;

import melonslise.locks.common.util.Cuboid6i;

/**
 * The shape of a Create item vault, from the values its controller stores. Pure integer math, unit-tested.
 *
 * <p>Verified against Create 0.5.1.j and 6.0.8 ({@code ItemVaultBlockEntity#initCapability} and
 * {@code ConnectivityHandler}): the controller is the vault's minimum corner; a vault is {@code width} blocks wide and
 * tall ({@code radius} in Create, 1 to 3) and {@code length} blocks long along its horizontal axis (1 to three times its
 * width). The largest vault is 3 x 3 x 9 = 81 blocks. Members are enumerated here inclusively; {@link #bounds} returns a
 * {@link Cuboid6i} with an exclusive upper corner, the Locks convention.
 */
public final class VaultGeometry
{
	public static final int MAX_WIDTH = 3;
	public static final int MAX_MEMBERS = MAX_WIDTH * MAX_WIDTH * maxLength(MAX_WIDTH);

	public enum Axis
	{
		X,
		Z
	}

	private VaultGeometry() {}

	public static int maxLength(int width)
	{
		return width * 3;
	}

	/** Whether Create could have formed a vault of this size. */
	public static boolean validSize(int width, int length)
	{
		return width >= 1 && width <= MAX_WIDTH && length >= 1 && length <= maxLength(width);
	}

	public static int memberCount(int width, int length)
	{
		return width * width * length;
	}

	/** The vault's protected volume. Width extends along +Y and the cross axis; length along the vault's axis. */
	public static Cuboid6i bounds(int cx, int cy, int cz, Axis axis, int width, int length)
	{
		int dx = axis == Axis.X ? length : width;
		int dz = axis == Axis.Z ? length : width;
		return new Cuboid6i(cx, cy, cz, cx + dx, cy + width, cz + dz);
	}

	/** Every member position as {x, y, z}, in Create's own order (length, then width, then depth). */
	public static List<int[]> members(int cx, int cy, int cz, Axis axis, int width, int length)
	{
		List<int[]> out = new ArrayList<>(memberCount(width, length));
		for(int along = 0; along < length; ++along)
			for(int a = 0; a < width; ++a)
				for(int b = 0; b < width; ++b)
					out.add(axis == Axis.Z ? new int[] { cx + a, cy + b, cz + along } : new int[] { cx + along, cy + a, cz + b });
		return out;
	}

	/**
	 * A value that changes whenever the vault's topology does: its controller, axis, width or length. Two different
	 * vaults, or one vault before and after a merge, a split or a rotation, never share one.
	 */
	public static long fingerprint(long controller, Axis axis, int width, int length)
	{
		long h = controller;
		h = h * 31L + axis.ordinal();
		h = h * 31L + width;
		h = h * 31L + length;
		return h;
	}

	/** The outcome of checking what the world says about each member against what the controller describes. */
	public enum Membership
	{
		COMPLETE,
		/** A member is missing, is not a vault, or belongs to another controller. */
		INCOMPLETE,
		/** A member's chunk is not loaded, so membership cannot be proven right now. */
		UNAVAILABLE
	}

	/** What one member position holds, as the resolver reads it. */
	public enum MemberState
	{
		/** A vault whose controller is the expected one, with the expected axis. */
		MEMBER,
		/** Anything else: air, another block, another vault's member, a different axis. */
		FOREIGN,
		UNLOADED
	}

	public interface MemberProbe
	{
		MemberState at(int x, int y, int z);
	}

	/** Checks every member position. Unavailable wins over incomplete: nothing may be decided from a partial view. */
	public static Membership check(int cx, int cy, int cz, Axis axis, int width, int length, MemberProbe probe)
	{
		if(!validSize(width, length))
			return Membership.INCOMPLETE;
		boolean incomplete = false;
		for(int[] p : members(cx, cy, cz, axis, width, length))
		{
			MemberState state = probe.at(p[0], p[1], p[2]);
			if(state == MemberState.UNLOADED)
				return Membership.UNAVAILABLE;
			if(state != MemberState.MEMBER)
				incomplete = true;
		}
		return incomplete ? Membership.INCOMPLETE : Membership.COMPLETE;
	}
}
