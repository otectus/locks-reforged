package melonslise.locks.common.compat.create;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.core.Direction;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Reads a Create item vault's own bookkeeping without depending on Create at compile time. Every field and method used
 * here exists with the same name and type in both supported release lines (0.5.1.j and 6.0.8); the names are Create's
 * own, which are not obfuscated, so they are the same in development and in production. Nothing here calls a Create
 * method that could load another chunk ({@code getControllerBE} would): the controller position is read from its field
 * and the caller checks that chunk before looking at it.
 */
public final class CreateVaults
{
	public static final ResourceLocation VAULT_BLOCK = new ResourceLocation(CreateCompat.MOD_ID, "item_vault");
	private static final String ENTITY_CLASS = "com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity";
	private static final String VERSIONED_WRAPPER = "com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper";

	private static volatile boolean resolved;
	@Nullable
	private static Block vaultBlock;
	@Nullable
	private static Class<?> entityClass;
	private static Field controllerField, radiusField, lengthField, capabilityField;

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
				if(ForgeRegistries.BLOCKS.containsKey(VAULT_BLOCK))
					vaultBlock = ForgeRegistries.BLOCKS.getValue(VAULT_BLOCK);
				try
				{
					Class<?> type = Class.forName(ENTITY_CLASS, false, CreateVaults.class.getClassLoader());
					controllerField = field(type, "controller");
					radiusField = field(type, "radius");
					lengthField = field(type, "length");
					capabilityField = field(type, "itemCapability");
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
			LazyOptional<?> capability = (LazyOptional<?>) capabilityField.get(controller);
			if(capability == null || !capability.isPresent())
				return;
			Object handler = capability.resolve().orElse(null);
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
