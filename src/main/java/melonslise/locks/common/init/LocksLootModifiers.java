package melonslise.locks.common.init;

import com.mojang.serialization.MapCodec;

import melonslise.locks.Locks;
import melonslise.locks.common.loot.LocksLootModifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/*
 * Global loot modifier codecs. The id registered here is the "type" that data/locks/loot_modifiers/inject.json names.
 */
public final class LocksLootModifiers
{
	public static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> LOOT_MODIFIERS =
		DeferredRegister.create(NeoForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Locks.ID);

	public static final DeferredHolder<MapCodec<? extends IGlobalLootModifier>, MapCodec<LocksLootModifier>> INJECT =
		LOOT_MODIFIERS.register("inject", () -> LocksLootModifier.CODEC);

	private LocksLootModifiers() {}

	public static void register(IEventBus modBus)
	{
		LOOT_MODIFIERS.register(modBus);
	}
}
