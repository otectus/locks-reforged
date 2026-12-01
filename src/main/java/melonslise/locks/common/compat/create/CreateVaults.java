package melonslise.locks.common.compat.create;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Reads a Create item vault's own bookkeeping without depending on Create at compile time. Every field and method used
 * here exists with the same name and type in the supported release line (verified against Create 6.0.10 for NeoForge
 * 1.21.1); the names are Create's own and 1.21.1 runs on Mojang names everywhere, so they are the same in development
 * and in production. Nothing here calls a Create method that could load another chunk ({@code getControllerBE} would):
 * the controller position is read from its field and the caller checks that chunk before looking at it.
 */
public final class CreateVaults
{
	public static final ResourceLocation VAULT_BLOCK = ResourceLocation.fromNamespaceAndPath(CreateCompat.MOD_ID, "item_vault");
	private static final String ENTITY_CLASS = "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity";
	private static final String VERSIONED_WRAPPER = "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper";
	private static final String CAPABILITY_HOLDER = "com.simibubi.create.foundation.ICapabilityProvider";

	private static volatile boolean resolved;
	@Nullable
	private static Block vaultBlock;
	@Nullable
	private static Class<?> entityClass;
	private static Field controllerField, radiusField, lengthField, capabilityField;
	@Nullable
	private static Method holderGet;

	private CreateVaults() {}

	private static void resolve()
	{
		if(resolved)
			return;
		synchronized(CreateVaults.class)
		{
			if(resolved)
				return;
			if(CreateCompat.installed())
			{
				if(BuiltInRegistries.BLOCK.containsKey(VAULT_BLOCK))
					vaultBlock = BuiltInRegistries.BLOCK.get(VAULT_BLOCK);
				try
				{
					Class<?> type = Class.forName(ENTITY_CLASS, false, CreateVaults.class.getClassLoader());
					controllerField = field(type, "controller");
					radiusField = field(type, "radius");
					lengthField = field(type, "length");
					// Create's own lazy holder (com.simibubi.create.foundation.ICapabilityProvider), set to null on every
					// rebuild and replaced by a fresh one: its identity is what ties a vault guard to one topology.
					capabilityField = field(type, "itemCapability");
					holderGet = Class.forName(CAPABILITY_HOLDER, false, CreateVaults.class.getClassLoader()).getMethod("getCapability");
					entityClass = type;
				}
				catch(Throwable t)
				{
					Locks.LOGGER.error("Could not read Create's item vault data; vault locks are unavailable", t);
					entityClass = null;
				}
			}
			resolved = true;
		}
	}

	private static Field field(Class<?> type, String name) throws NoSuchFieldException
	{
		Field f = type.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	/** Whether this is Create's item vault block, whatever the adapter's state. */
	public static boolean isVaultState(BlockState state)
	{
		if(!CreateCompat.installed())
			return false;
		resolve();
		return vaultBlock != null && state.is(vaultBlock);
	}

	public static boolean isVaultEntity(@Nullable BlockEntity be)
	{
		if(be == null || !CreateCompat.installed())
			return false;
		resolve();
		return entityClass != null && entityClass.isInstance(be);
	}

	/** The vault's controller position as the member stores it; the member itself when it is the controller. */
	@Nullable
	public static BlockPos controllerOf(BlockEntity be)
	{
		try
		{
			BlockPos controller = (BlockPos) controllerField.get(be);
			return controller == null ? be.getBlockPos() : controller;
		}
		catch(Throwable t)
		{
			return null;
		}
	}

	public static boolean isController(BlockEntity be)
	{
		BlockPos controller = controllerOf(be);
		return controller != null && controller.equals(be.getBlockPos());
	}

	/** Width and height (Create's "radius"), meaningful on a controller. */
	public static int width(BlockEntity controller)
	{
		try
		{
			return radiusField.getInt(controller);
		}
		catch(Throwable t)
		{
			return -1;
		}
	}

	/** Length along the vault's axis, meaningful on a controller. */
	public static int length(BlockEntity controller)
	{
		try
		{
			return lengthField.getInt(controller);
		}
		catch(Throwable t)
		{
			return -1;
		}
	}

	/** The vault's capability holder as Create stores it right now (null while it is being rebuilt). */
	@Nullable
	public static Object capabilityHolder(BlockEntity vault)
	{
		try
		{
			return capabilityField.get(vault);
		}
		catch(Throwable t)
		{
			return null;
		}
	}

	/** The vault's horizontal axis from its block state, or null for anything that is not a horizontal vault. */
	@Nullable
	public static VaultGeometry.Axis axisOf(BlockState state)
	{
		if(!state.hasProperty(BlockStateProperties.HORIZONTAL_AXIS))
			return null;
		Direction.Axis axis = state.getValue(BlockStateProperties.HORIZONTAL_AXIS);
		return axis == Direction.Axis.X ? VaultGeometry.Axis.X : axis == Direction.Axis.Z ? VaultGeometry.Axis.Z : null;
	}

	/**
	 * Tells Create's inventory-version tracking that a vault's contents may now behave differently, so a funnel, chute,
	 * packager or stock link that cached "nothing to move here" asks again. Called when a lock on the vault changes state;
	 * no item moved, which is exactly the case Create's own version counter does not see.
	 */
	public static void bumpInventoryVersion(BlockEntity controller)
	{
		try
		{
			Object holder = capabilityHolder(controller);
			if(holder == null || holderGet == null)
				return;
			Object handler = holderGet.invoke(holder);
			if(handler == null || !VERSIONED_WRAPPER.equals(handler.getClass().getName()))
				return;
			Method increment = handler.getClass().getMethod("incrementVersion");
			increment.invoke(handler);
		}
		catch(Throwable t)
		{
			Locks.LOGGER.debug("Could not bump a Create vault's inventory version: {}", t.toString());
		}
	}
}
