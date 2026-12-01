package melonslise.locks.common.init;

import com.mojang.serialization.Codec;

import melonslise.locks.Locks;
import melonslise.locks.common.item.InjectedChestLootModifier;
import net.minecraftforge.common.loot.IGlobalLootModifier;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class LocksLootModifiers
{
	private LocksLootModifiers() {}

	public static final DeferredRegister<Codec<? extends IGlobalLootModifier>> LOOT_MODIFIERS = DeferredRegister.create(ForgeRegistries.Keys.GLOBAL_LOOT_MODIFIER_SERIALIZERS, Locks.ID);

	public static final RegistryObject<Codec<InjectedChestLootModifier>> INJECTED_CHEST_LOOT = LOOT_MODIFIERS.register("injected_chest_loot", InjectedChestLootModifier.CODEC);

	public static void register()
	{
		LOOT_MODIFIERS.register(FMLJavaModLoadingContext.get().getModEventBus());
	}
}
