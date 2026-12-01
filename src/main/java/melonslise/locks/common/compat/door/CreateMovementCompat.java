package melonslise.locks.common.compat.door;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import melonslise.locks.Locks;
import melonslise.locks.common.util.Lockable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * Create contraptions and locks. Locks supports Create's doors only where they stand: a lock record has no durable
 * representation on a moving contraption yet, so a contraption may not pick up a locked block, a bound door, or a door
 * that carries a lock. Create's movement check refuses such a block before anything leaves the world, and the lock
 * stays exactly where it was. Unlocked plain locks on other blocks behave as before.
 *
 * <p>Registered through Create's public {@code BlockMovementChecks} API by reflection, so Locks needs no Create classes
 * to build or to run without Create.
 */
public final class CreateMovementCompat
{
	private CreateMovementCompat() {}

	public static void register()
	{
		if(!DoorCompat.isLoaded("create"))
			return;
		try
		{
			Class<?> checks = Class.forName("com.simibubi.create.api.contraption.BlockMovementChecks");
			Class<?> allowed = Class.forName("com.simibubi.create.api.contraption.BlockMovementChecks$MovementAllowedCheck");
			@SuppressWarnings({ "unchecked", "rawtypes" })
			Class<? extends Enum> result = (Class<? extends Enum>) Class.forName("com.simibubi.create.api.contraption.BlockMovementChecks$CheckResult");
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
			Locks.LOGGER.info("Create detected: contraptions will not move locked blocks or locked doors");
		}
		catch(Throwable t)
		{
			DoorCompat.recordHook("create:BlockMovementChecks", "com.simibubi.create.api.contraption.BlockMovementChecks", DoorCompat.HookState.REFUSED, t.toString());
			Locks.LOGGER.error("Could not register the Locks movement check with Create; contraptions may carry locked blocks away", t);
		}
	}

	/** Whether a contraption must leave this block where it is. Server side; loaded chunks only. */
	public static boolean refusesMovement(Level level, BlockPos pos)
	{
		if(level == null || level.isClientSide || !level.hasChunkAt(pos))
			return false;
		for(Lockable lkb : DoorLockService.locksAt(level, pos))
		{
			if(lkb.lock.isLocked() || lkb.binding != null)
				return true;
			if(DoorAdapterRegistry.adapterFor(level.getBlockState(pos)) != null)
				return true;
		}
		return false;
	}
}
