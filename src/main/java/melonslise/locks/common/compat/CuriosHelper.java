package melonslise.locks.common.compat;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import melonslise.locks.Locks;
import melonslise.locks.common.key.Credential;
import melonslise.locks.common.key.KeyCredentials;
import melonslise.locks.common.util.Lockable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;

/**
 * Curios key rings: rings worn in a Curios slot instead of held. Safe without Curios installed; every method answers as
 * if nothing were worn. Reads only: nothing here writes a credential or changes a ring.
 */
public final class CuriosHelper
{
	private static boolean curiosLoaded = false;

	// Slack in front of the clicked face within which a worn ring may count a lock model as aimed at. The model sits
	// 0.05 in front of the block face; anything further away is behind something else.
	private static final double AIM_SLACK = 0.25d;

	private CuriosHelper() {}

	public static void init()
	{
		curiosLoaded = ModList.get().isLoaded("curios");
		if (curiosLoaded)
			Locks.LOGGER.info("Curios detected — key ring curio support enabled");
	}

	public static boolean isLoaded()
	{
		return curiosLoaded;
	}

	/** Every worn key ring, in the server's fixed order (slot identifier, then index). */
	public static List<CuriosCompat.EquippedRing> equippedRings(Player player)
	{
		return curiosLoaded ? CuriosCompat.equippedRings(player) : List.of();
	}

	/** The live stack in one Curios slot, or EMPTY. */
	public static ItemStack stackInSlot(Player player, String slot, int index)
	{
		return curiosLoaded ? CuriosCompat.stackInSlot(player, slot, index) : ItemStack.EMPTY;
	}

	/** Every distinct credential the player's worn key rings present, from their validated contents. */
	public static Set<Credential> wornCredentials(Player player)
	{
		Set<Credential> out = new LinkedHashSet<>();
		for (CuriosCompat.EquippedRing ring : equippedRings(player))
			out.addAll(KeyCredentials.ringCredentials(ring.stack()));
		return out;
	}

	/**
	 * Whether the player is deliberately looking at this record's lock model, unobstructed, within the distance of the
	 * face they clicked. A worn ring has no held item to aim with, so this is what keeps it from toggling a lock every
	 * time its owner simply opens the chest. Only the record actually clicked is tested, never every loaded lock that
	 * happens to share a credential.
	 */
	public static boolean isAimingAt(Player player, Lockable lkb, Vec3 clickedAt)
	{
		Lockable.State state = lkb.getLockState(player.level());
		if (state == null)
			return false;
		Vec3 eye = player.getEyePosition(1.0F);
		double reach = eye.distanceTo(clickedAt) + AIM_SLACK;
		Vec3 end = eye.add(player.getViewVector(1.0F).scale(reach));
		return state.bb.inflate(1d / 32d).clip(eye, end).isPresent();
	}
}
