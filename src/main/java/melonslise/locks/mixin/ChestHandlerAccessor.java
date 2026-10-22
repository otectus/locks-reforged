package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.common.util.LazyOptional;

/** The chest's own (possibly double-chest) item handler, which Forge rebuilds lazily once cleared. */
@Mixin(ChestBlockEntity.class)
public interface ChestHandlerAccessor
{
	@Accessor(value = "chestHandler", remap = false)
	LazyOptional<?> locks$getChestHandler();

	@Accessor(value = "chestHandler", remap = false)
	void locks$setChestHandler(LazyOptional<?> handler);
}
