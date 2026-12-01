package melonslise.locks.common.compat.door;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * Structure-template handling of door bindings. A bound door is captured only when every member lies inside the
 * captured box (a partial door exports no lock at all), stored relative to the template origin, and placed by moving
 * its anchor, controls and members through the same mirror, rotation and pivot as the blocks. A stored facing in the
 * provider data turns with them.
 */
public final class DoorTemplates
{
	private DoorTemplates() {}

	private static final String KEY_FACING = "Facing";

	public static boolean contains(Cuboid6i box, DoorBinding binding)
	{
		for(long p : binding.members())
			if(!box.intersects(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p), BlockPos.getX(p) + 1, BlockPos.getY(p) + 1, BlockPos.getZ(p) + 1))
				return false;
		return true;
	}

	public static DoorBinding offset(DoorBinding binding, int dx, int dy, int dz)
	{
		return DoorBinding.of(binding.provider, binding.schema, binding.anchorPos().offset(dx, dy, dz), shift(binding.controls(), dx, dy, dz), shift(binding.members(), dx, dy, dz), 1, binding.extra());
	}

	private static long[] shift(long[] positions, int dx, int dy, int dz)
	{
		long[] out = new long[positions.length];
		for(int a = 0; a < positions.length; ++a)
			out[a] = BlockPos.offset(positions[a], dx, dy, dz);
		return out;
	}

	/** A template-relative binding placed at {@code start} with the template's settings. A fresh revision 1. */
	public static DoorBinding place(DoorBinding relative, StructurePlaceSettings settings, BlockPos start)
	{
		long[] controls = relative.controls(), members = relative.members();
		for(int a = 0; a < controls.length; ++a)
			controls[a] = StructureTemplate.calculateRelativePosition(settings, BlockPos.of(controls[a])).offset(start).asLong();
		for(int a = 0; a < members.length; ++a)
			members[a] = StructureTemplate.calculateRelativePosition(settings, BlockPos.of(members[a])).offset(start).asLong();
		BlockPos anchor = StructureTemplate.calculateRelativePosition(settings, relative.anchorPos()).offset(start);
		CompoundTag extra = relative.extra();
		if(extra != null && extra.contains(KEY_FACING))
		{
			Direction facing = Direction.byName(extra.getString(KEY_FACING));
			if(facing != null)
				extra.putString(KEY_FACING, settings.getRotation().rotate(settings.getMirror().mirror(facing)).getSerializedName());
		}
		return DoorBinding.of(relative.provider, relative.schema, anchor, controls, members, 1, extra);
	}
}
