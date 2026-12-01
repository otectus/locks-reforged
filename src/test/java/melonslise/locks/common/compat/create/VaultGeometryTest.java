package melonslise.locks.common.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import melonslise.locks.common.compat.create.VaultGeometry.Axis;
import melonslise.locks.common.compat.create.VaultGeometry.MemberState;
import melonslise.locks.common.compat.create.VaultGeometry.Membership;
import melonslise.locks.common.util.Cuboid6i;

/**
 * The shape of a Create item vault as Locks protects it. Mirrors Create 0.5.1.j / 6.0.8: controller at the minimum
 * corner, width (radius) 1-3 along +Y and the cross axis, length 1 to 3x width along the vault's axis.
 */
public class VaultGeometryTest
{
	@Test
	void sizesCreateCanForm()
	{
		for(int width = 1; width <= 3; ++width)
			for(int length = 1; length <= width * 3; ++length)
				assertTrue(VaultGeometry.validSize(width, length), width + "x" + length);
		assertFalse(VaultGeometry.validSize(0, 1));
		assertFalse(VaultGeometry.validSize(4, 1));
		assertFalse(VaultGeometry.validSize(1, 4), "a 1-wide vault is at most 3 long");
		assertFalse(VaultGeometry.validSize(2, 7));
		assertFalse(VaultGeometry.validSize(3, 10));
		assertFalse(VaultGeometry.validSize(3, 0));
	}

	@Test
	void theLargestVaultIsEightyOneBlocks()
	{
		assertEquals(81, VaultGeometry.MAX_MEMBERS);
		assertEquals(81, VaultGeometry.memberCount(3, 9));
		assertEquals(81, VaultGeometry.bounds(0, 0, 0, Axis.X, 3, 9).volume());
		assertEquals(81, VaultGeometry.members(0, 0, 0, Axis.Z, 3, 9).size());
		assertFalse(VaultGeometry.validSize(3, 10), "82+ blocks is never one vault");
	}

	@Test
	void boundsFollowTheAxis()
	{
		Cuboid6i alongX = VaultGeometry.bounds(10, 64, 20, Axis.X, 2, 6);
		assertEquals(new Cuboid6i(10, 64, 20, 16, 66, 22), alongX);
		Cuboid6i alongZ = VaultGeometry.bounds(10, 64, 20, Axis.Z, 2, 6);
		assertEquals(new Cuboid6i(10, 64, 20, 12, 66, 26), alongZ);
		assertEquals(3, VaultGeometry.bounds(0, 0, 0, Axis.Z, 1, 3).volume(), "1x1x3");
		assertEquals(1, VaultGeometry.bounds(0, 0, 0, Axis.X, 1, 1).volume(), "a single-block vault");
	}

	@Test
	void membersMatchCreatesOwnEnumerationAndStayInsideTheBounds()
	{
		for(Axis axis : Axis.values())
			for(int width = 1; width <= 3; ++width)
				for(int length = 1; length <= width * 3; ++length)
				{
					Cuboid6i box = VaultGeometry.bounds(-7, -3, -30, axis, width, length);
					List<int[]> members = VaultGeometry.members(-7, -3, -30, axis, width, length);
					Set<Long> distinct = new HashSet<>();
					for(int[] p : members)
					{
						assertTrue(box.intersects(p[0], p[1], p[2], p[0] + 1, p[1] + 1, p[2] + 1), "member outside the bounds");
						distinct.add(((long) p[0] << 40) ^ ((long) p[1] << 20) ^ p[2]);
					}
					assertEquals(box.volume(), members.size());
					assertEquals(members.size(), distinct.size(), "no member twice");
				}
		// Create's order: Z axis offsets (x + a, y + b, z + along), X axis (x + along, y + a, z + b).
		assertEquals(List.of(0, 0, 1), List.of(VaultGeometry.members(0, 0, 0, Axis.Z, 1, 2).get(1)[0], VaultGeometry.members(0, 0, 0, Axis.Z, 1, 2).get(1)[1], VaultGeometry.members(0, 0, 0, Axis.Z, 1, 2).get(1)[2]));
		assertEquals(1, VaultGeometry.members(0, 0, 0, Axis.X, 1, 2).get(1)[0]);
	}

	@Test
	void negativeCoordinatesWork()
	{
		Cuboid6i box = VaultGeometry.bounds(-1, -64, -1, Axis.X, 3, 9);
		assertEquals(-1, box.x1);
		assertEquals(8, box.x2);
		assertEquals(-61, box.y2);
		assertEquals(2, box.z2);
	}

	@Test
	void neighbouringVaultsDoNotOverlap()
	{
		Cuboid6i a = VaultGeometry.bounds(0, 64, 0, Axis.Z, 2, 4);
		Cuboid6i b = VaultGeometry.bounds(2, 64, 0, Axis.Z, 2, 4);
		assertFalse(a.intersects(b), "adjacent separate vaults are separate targets");
	}

	@Test
	void fingerprintChangesWithAnyTopologyChange()
	{
		long base = VaultGeometry.fingerprint(1234L, Axis.X, 2, 4);
		assertEquals(base, VaultGeometry.fingerprint(1234L, Axis.X, 2, 4));
		assertNotEquals(base, VaultGeometry.fingerprint(1235L, Axis.X, 2, 4), "another controller");
		assertNotEquals(base, VaultGeometry.fingerprint(1234L, Axis.Z, 2, 4), "rotated");
		assertNotEquals(base, VaultGeometry.fingerprint(1234L, Axis.X, 3, 4), "widened");
		assertNotEquals(base, VaultGeometry.fingerprint(1234L, Axis.X, 2, 5), "extended");
	}

	@Test
	void membershipMustBeCompleteAndLoaded()
	{
		assertEquals(Membership.COMPLETE, VaultGeometry.check(0, 0, 0, Axis.X, 2, 3, (x, y, z) -> MemberState.MEMBER));
		assertEquals(Membership.INCOMPLETE, VaultGeometry.check(0, 0, 0, Axis.X, 2, 3, (x, y, z) -> x == 2 && y == 1 && z == 1 ? MemberState.FOREIGN : MemberState.MEMBER),
			"one block of another vault, or air, breaks the vault");
		assertEquals(Membership.UNAVAILABLE, VaultGeometry.check(0, 0, 0, Axis.X, 2, 3, (x, y, z) -> x == 2 ? MemberState.UNLOADED : MemberState.FOREIGN),
			"an unloaded member makes the answer unavailable, never a smaller vault");
		assertEquals(Membership.INCOMPLETE, VaultGeometry.check(0, 0, 0, Axis.X, 3, 10, (x, y, z) -> MemberState.MEMBER), "an impossible size");
	}
}
