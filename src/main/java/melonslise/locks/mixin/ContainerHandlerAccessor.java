package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;

/**
 * Access to the item-handler capability Forge keeps on every container block entity, so a lock can revoke a handler
 * that another mod fetched and cached while the container was unlocked. Only that one optional is touched: invalidating
 * the whole capability provider would also kill other mods' attached capabilities, which reviveCaps never restores.
 */
@Mixin(BaseContainerBlockEntity.class)
public interface ContainerHandlerAccessor
{
	@Accessor(value = "itemHandler", remap = false)
	LazyOptional<?> locks$getItemHandler();

	@Accessor(value = "itemHandler", remap = false)
	void locks$setItemHandler(LazyOptional<?> handler);

	@Invoker(value = "createUnSidedHandler", remap = false)
	IItemHandler locks$createUnSidedHandler();
}
