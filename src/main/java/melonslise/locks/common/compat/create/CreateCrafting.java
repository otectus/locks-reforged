package melonslise.locks.common.compat.create;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import melonslise.locks.Locks;
import melonslise.locks.common.config.LocksServerConfig;
import melonslise.locks.common.recipe.KeyPairing;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Key pairing in Create's mechanical crafter. Supported only through the crafter hook
 * ({@code MechanicalCrafterBlockEntityMixin}), which returns the pairing's source item: wherever that hook is not active
 * (an unsupported Create version, the hook refused, or the server switched it off) the key recipe does not match in a
 * mechanical crafter at all, so the crafter ejects its grid and nothing is consumed.
 */
public final class CreateCrafting
{
	// Create 6 on 1.21.1 hands recipes its own CraftingInput subclass; a crafting table's input is always the vanilla class.
	private static final String CRAFTING_INPUT = "com.simibubi.create.content.kinetics.crafter.MechanicalCraftingInput";
	private static final AtomicBoolean REFUSAL_LOGGED = new AtomicBoolean();

	private static volatile boolean resolved;
	private static Field groupedItemsField, gridField;

	private CreateCrafting() {}

	/** Whether this grid is a mechanical crafter's in which key pairing must not happen. Pure class-name test otherwise. */
	public static boolean refusesPairing(CraftingInput inv)
	{
		if(!CreateCompat.installed() || !CRAFTING_INPUT.equals(inv.getClass().getName()))
			return false;
		boolean enabled = CreateCompat.crafterSupported() && (!LocksServerConfig.SPEC.isLoaded() || LocksServerConfig.CREATE_CRAFTER_PAIRING.get());
		if(!enabled && REFUSAL_LOGGED.compareAndSet(false, true))
			Locks.LOGGER.warn("Key pairing in Create's mechanical crafter is unavailable (Create {}, crafter hook {}, config {}); such crafts are ejected without consuming anything",
				CreateCompat.version(), CreateCompat.crafterSupported() ? "active" : "not applied",
				!LocksServerConfig.SPEC.isLoaded() || LocksServerConfig.CREATE_CRAFTER_PAIRING.get() ? "on" : "off");
		return !enabled;
	}

	/**
	 * Before a crafter evaluates its grid, a fresh lock that is the single source of a key pairing gets its credential,
	 * on the server, exactly as in a crafting table.
	 */
	public static void prepareGrid(BlockEntity crafter)
	{
		List<ItemStack> grid = gridOf(crafter);
		if(!grid.isEmpty())
			KeyPairing.prepareSources(grid.size(), grid::get);
	}

	private static List<ItemStack> gridOf(BlockEntity crafter)
	{
		try
		{
			resolve(crafter);
			Object grouped = groupedItemsField.get(crafter);
			if(grouped == null)
				return List.of();
			Map<?, ?> grid = (Map<?, ?>) gridField.get(grouped);
			List<ItemStack> out = new ArrayList<>(grid.size());
			for(Object value : grid.values())
				if(value instanceof ItemStack stack)
					out.add(stack);
			return out;
		}
		catch(Throwable t)
		{
			Locks.LOGGER.debug("Could not read a mechanical crafter's grid: {}", t.toString());
			return List.of();
		}
	}

	private static void resolve(BlockEntity crafter) throws ReflectiveOperationException
	{
		if(resolved)
			return;
		synchronized(CreateCrafting.class)
		{
			if(resolved)
				return;
			Field grouped = null;
			for(Class<?> type = crafter.getClass(); type != null && grouped == null; type = type.getSuperclass())
				try
				{
					grouped = type.getDeclaredField("groupedItems");
				}
				catch(NoSuchFieldException ignored) {}
			if(grouped == null)
				throw new NoSuchFieldException("groupedItems");
			grouped.setAccessible(true);
			Field grid = grouped.getType().getDeclaredField("grid");
			grid.setAccessible(true);
			groupedItemsField = grouped;
			gridField = grid;
			resolved = true;
		}
	}
}
