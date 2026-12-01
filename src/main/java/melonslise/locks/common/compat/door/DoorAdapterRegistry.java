package melonslise.locks.common.compat.door;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import javax.annotation.Nullable;

import melonslise.locks.common.compat.door.adapter.LeafDoorAdapter;
import melonslise.locks.common.compat.door.adapter.MacawGarageAdapter;
import melonslise.locks.common.compat.door.adapter.ManyIdeasBigDoorAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Selects the adapter for a block from its class (see {@link DoorFamilies}), most specific first and the generic
 * vanilla-style leaf adapter last. The per-class answer is cached in a {@link ClassValue}, so the guards on hot paths
 * such as neighbour updates cost one lookup for blocks that are not doors.
 */
public final class DoorAdapterRegistry
{
	private DoorAdapterRegistry() {}

	private static final List<DoorAdapter> ADAPTERS = List.of(
		MacawGarageAdapter.INSTANCE,
		ManyIdeasBigDoorAdapter.INSTANCE,
		LeafDoorAdapter.DRAMATIC_TALL_SLIDING,
		LeafDoorAdapter.DRAMATIC_TALL,
		LeafDoorAdapter.DRAMATIC_SHORT,
		LeafDoorAdapter.CREATE_SLIDING,
		LeafDoorAdapter.MANYIDEAS_DOUBLE,
		LeafDoorAdapter.MACAW_JAPANESE,
		LeafDoorAdapter.VANILLA);

	private static final ClassValue<Optional<String>> FAMILY = new ClassValue<>()
	{
		@Override
		protected Optional<String> computeValue(Class<?> type)
		{
			return Optional.ofNullable(DoorFamilies.select(type));
		}
	};

	/**
	 * Which half of a click a block class implements itself: bit 1 for {@code useItemOn}, bit 2 for {@code useWithoutItem}.
	 * Since 1.20.5 a click is dispatched to both in turn, and a door's own code runs in whichever it overrides (Macaw's
	 * garages and ManyIdeas' doors in the first, vanilla, Dramatic and Create doors in the second); the click guard runs
	 * only there, so a request is planned once, where the door acts. An unreadable hierarchy counts as both.
	 */
	private static final ClassValue<Integer> CLICK_HANDLERS = new ClassValue<>()
	{
		@Override
		protected Integer computeValue(Class<?> type)
		{
			int bits = 0;
			try
			{
				for(Class<?> c = type; c != null && c != BlockBehaviour.class; c = c.getSuperclass())
					for(Method method : c.getDeclaredMethods())
						if(method.getName().equals("useItemOn") && Arrays.equals(method.getParameterTypes(), USE_ITEM_ON))
							bits |= 1;
						else if(method.getName().equals("useWithoutItem") && Arrays.equals(method.getParameterTypes(), USE_WITHOUT_ITEM))
							bits |= 2;
			}
			catch(Throwable t)
			{
				return 3;
			}
			return bits;
		}
	};

	private static final Class<?>[] USE_ITEM_ON = { ItemStack.class, BlockState.class, Level.class, BlockPos.class, Player.class, InteractionHand.class, BlockHitResult.class };
	private static final Class<?>[] USE_WITHOUT_ITEM = { BlockState.class, Level.class, BlockPos.class, Player.class, BlockHitResult.class };

	/** Whether the block's own class acts on {@code useItemOn}. */
	public static boolean handlesUseItemOn(Block block)
	{
		return (CLICK_HANDLERS.get(block.getClass()) & 1) != 0;
	}

	/** Whether the block's own class acts on {@code useWithoutItem}. */
	public static boolean handlesUseWithoutItem(Block block)
	{
		return (CLICK_HANDLERS.get(block.getClass()) & 2) != 0;
	}

	public static List<DoorAdapter> adapters()
	{
		return ADAPTERS;
	}

	@Nullable
	public static String familyOf(Block block)
	{
		return FAMILY.get(block.getClass()).orElse(null);
	}

	@Nullable
	public static DoorAdapter adapterFor(Block block)
	{
		String family = familyOf(block);
		return family == null ? null : byFamily(family);
	}

	@Nullable
	public static DoorAdapter adapterFor(BlockState state)
	{
		return adapterFor(state.getBlock());
	}

	@Nullable
	public static DoorAdapter byFamily(String family)
	{
		return switch(family)
		{
			case DoorFamilies.MCWDOORS_GARAGE -> MacawGarageAdapter.INSTANCE;
			case DoorFamilies.MANYIDEAS_BIG -> ManyIdeasBigDoorAdapter.INSTANCE;
			case DoorFamilies.DRAMATIC_TALL_SLIDING -> LeafDoorAdapter.DRAMATIC_TALL_SLIDING;
			case DoorFamilies.DRAMATIC_TALL -> LeafDoorAdapter.DRAMATIC_TALL;
			case DoorFamilies.DRAMATIC_SHORT -> LeafDoorAdapter.DRAMATIC_SHORT;
			case DoorFamilies.CREATE_SLIDING -> LeafDoorAdapter.CREATE_SLIDING;
			case DoorFamilies.MANYIDEAS_DOUBLE -> LeafDoorAdapter.MANYIDEAS_DOUBLE;
			case DoorFamilies.MCWDOORS_JAPANESE -> LeafDoorAdapter.MACAW_JAPANESE;
			case DoorFamilies.VANILLA_LEAF -> LeafDoorAdapter.VANILLA;
			default -> null;
		};
	}

	/** The adapter owning a binding's provider id, or null when this build does not know the provider. */
	@Nullable
	public static DoorAdapter forProvider(String provider)
	{
		for(DoorAdapter adapter : ADAPTERS)
			if(adapter instanceof BindingProvider bp && bp.ownsProvider(provider))
				return adapter;
		return null;
	}

	/** Implemented by adapters whose locks carry bindings. */
	public interface BindingProvider
	{
		boolean ownsProvider(String provider);
	}
}
