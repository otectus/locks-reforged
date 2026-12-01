package melonslise.locks.common.compat.door;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import melonslise.locks.Locks;
import melonslise.locks.common.compat.create.CreateVaultLocks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Create contraptions and locks. Locks supports Create's doors only where they stand: a lock record has no durable
 * representation on a moving contraption yet, so a contraption may not pick up a locked block, a bound door, or a door
 * that carries a lock. Create's movement check refuses such a block before anything leaves the world, and the lock
 * stays exactly where it was. Unlocked plain locks on other blocks behave as before.
 *
 * <p>Registered through Create's public {@code BlockMovementChecks} API by reflection (6.0 and 0.5.1 keep it in different
 * packages), so Locks needs no Create classes to build or to run without Create. Since 1.8.2 the contraption hook in
 * {@code locks_create.mixins.json} answers first on both release lines, so a check another mod registers later cannot
 * override this one.
 */
public final class CreateMovementCompat
{
	private CreateMovementCompat() {}

	// Create's public movement-check API: in the api package since 6.0, in the contraptions package in 0.5.1.
	private static final String[] MOVEMENT_CHECK_APIS = { "com.simibubi.create.api.contraption.BlockMovementChecks", "com.simibubi.create.content.contraptions.BlockMovementChecks" };

	public static void register()
	{
		if(!DoorCompat.isLoaded("create"))
			return;
		for(String api : MOVEMENT_CHECK_APIS)
		{
			try
			{
				Class<?> checks = Class.forName(api);
				Class<?> allowed = Class.forName(api + "$MovementAllowedCheck");
				@SuppressWarnings({ "unchecked", "rawtypes" })
				Class<? extends Enum> result = (Class<? extends Enum>) Class.forName(api + "$CheckResult");
				@SuppressWarnings("unchecked")
				Object fail = Enum.valueOf(result, "FAIL"), pass = Enum.valueOf(result, "PASS");
				Object check = Proxy.newProxyInstance(allowed.getClassLoader(), new Class<?>[] { allowed }, (proxy, method, args) ->
				{
					if(method.getDeclaringClass() == Object.class)
						return switch(method.getName())
						{
							case "equals" -> proxy == args[0];
							case "hashCode" -> System.identityHashCode(proxy);
							default -> "LocksLockedBlockMovementCheck";
						};
					return refusesMovement((Level) args[1], (BlockPos) args[2]) ? fail : pass;
				});
				Method register = checks.getMethod("registerMovementAllowedCheck", allowed);
				register.invoke(null, check);
				DoorCompat.recordHook("create:BlockMovementChecks", checks.getName(), DoorCompat.HookState.APPLIED, "registered");
				Locks.LOGGER.info("Create detected: contraptions will not move locked blocks, locked doors or vaults carrying a lock");
				return;
			}
			catch(ClassNotFoundException e)
			{
				// Not this release line's API; try the next location.
			}
			catch(Throwable t)
			{
				DoorCompat.recordHook("create:BlockMovementChecks", api, DoorCompat.HookState.REFUSED, t.toString());
				Locks.LOGGER.warn("Could not register the Locks movement check with Create's API; the contraption hook (locks_create.mixins.json) still refuses locked blocks", t);
				return;
			}
		}
		DoorCompat.recordHook("create:BlockMovementChecks", MOVEMENT_CHECK_APIS[0], DoorCompat.HookState.REFUSED, "no movement-check API in this Create version");
		Locks.LOGGER.warn("Create {} has no movement-check API Locks knows; only the contraption hook (locks_create.mixins.json) refuses locked blocks", DoorCompat.modVersion("create"));
	}

	/**
	 * Whether a contraption must leave this block where it is. Server side; loaded chunks only. Refused: a block under a
	 * locked lock, a bound door or a door carrying any lock, a block under a fixed (non-removable) lock, and every member
	 * of a Create vault that carries any lock, locked or not: a lock record cannot travel with a moving vault, and a vault
	 * must have its lock removed before it is rebuilt or moved.
	 */
	public static boolean refusesMovement(Level level, BlockPos pos)
	{
		if(level == null || level.isClientSide || !level.hasChunkAt(pos))
			return false;
		if(!CreateVaultLocks.attachedAt(level, pos).isEmpty())
			return true;
		for(Lockable lkb : DoorLockService.locksAt(level, pos))
		{
			if(lkb.lock.isLocked() || lkb.binding != null || !lkb.removable)
				return true;
			if(DoorAdapterRegistry.adapterFor(level.getBlockState(pos)) != null)
				return true;
		}
		return false;
	}

	/**
	 * Fails the assembly with Create's own error type, so the player sees why (on the goggles, or the station screen)
	 * instead of a generic "unmovable block". Returns normally only if Create's error type cannot be built, in which case
	 * the caller refuses the block plainly.
	 */
	public static void throwAssemblyRefusal(BlockPos pos)
	{
		Throwable refusal;
		try
		{
			Class<?> type = Class.forName("com.simibubi.create.content.contraptions.AssemblyException", false, CreateMovementCompat.class.getClassLoader());
			refusal = (Throwable) type.getConstructor(Component.class).newInstance(Component.translatable(Locks.ID + ".create.assembly_refused", pos.getX(), pos.getY(), pos.getZ()));
		}
		catch(ReflectiveOperationException | LinkageError | ClassCastException e)
		{
			return;
		}
		CreateMovementCompat.<RuntimeException>sneakyThrow(refusal);
	}

	// Create's assembly declares its checked exception on the method that calls the movement check, so it may be thrown
	// from the check itself.
	@SuppressWarnings("unchecked")
	private static <T extends Throwable> void sneakyThrow(Throwable t) throws T
	{
		throw (T) t;
	}
}
