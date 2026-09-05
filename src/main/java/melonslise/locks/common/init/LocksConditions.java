package melonslise.locks.common.init;

import com.mojang.serialization.MapCodec;

import melonslise.locks.Locks;
import melonslise.locks.common.steel.NativeSteelCondition;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/*
 * Recipe/advancement condition codecs. Forge's setup-time CraftingHelper.register is gone: a condition codec is a
 * registry entry now, so locks:steel is registered here under exactly the id its shipped JSON already uses.
 */
public final class LocksConditions
{
	public static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
		DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, Locks.ID);

	public static final DeferredHolder<MapCodec<? extends ICondition>, MapCodec<NativeSteelCondition>> STEEL =
		CONDITIONS.register(NativeSteelCondition.NAME.getPath(), () -> NativeSteelCondition.CODEC);

	private LocksConditions() {}

	public static void register(IEventBus modBus)
	{
		CONDITIONS.register(modBus);
	}
}
