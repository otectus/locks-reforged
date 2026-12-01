package melonslise.locks.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;

/**
 * Read access to the two halves of a double chest's inventory, so a lock on either half can be matched to a viewer of
 * the joined inventory. Read-only by design.
 */
@Mixin(CompoundContainer.class)
public interface CompoundContainerAccessor
{
	@Accessor("container1")
	Container locks$getFirst();

	@Accessor("container2")
	Container locks$getSecond();
}
