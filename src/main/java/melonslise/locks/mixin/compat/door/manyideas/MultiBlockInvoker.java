package melonslise.locks.mixin.compat.door.manyideas;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Narrow access to ManyIdeas Core's protected multi-block geometry ({@code MultiBlock}): the origin of a structure, its
 * dimensions, its occupancy mask and its own "is this my block" test. Locks walks the structure with these exactly as
 * {@code runForBlocks} does, instead of assuming a public API that does not exist. Only methods with Minecraft and
 * primitive types are used, so no ManyIdeas class is needed to compile. Verified against Core 3.0.0 and 3.1.0 (NeoForge
 * 1.21.1).
 */
@Pseudo
@Mixin(targets = "de.geheimagentnr1.manyideas_core.elements.blocks.template_blocks.multi_block.MultiBlock", remap = false)
public interface MultiBlockInvoker
{
	@Invoker(value = "getZeroPos", remap = false)
	BlockPos locks$getZeroPos(BlockState state, BlockPos pos);

	@Invoker(value = "getXSize", remap = false)
	int locks$getXSize();

	@Invoker(value = "getYSize", remap = false)
	int locks$getYSize();

	@Invoker(value = "getZSize", remap = false)
	int locks$getZSize();

	@Invoker(value = "hasBlockStatesAtPos", remap = false)
	boolean[][][] locks$hasBlockStatesAtPos();

	@Invoker(value = "checkBlockAtPos", remap = false)
	boolean locks$checkBlockAtPos(Level level, BlockPos pos, boolean checkIsBlockAtPos);
}
