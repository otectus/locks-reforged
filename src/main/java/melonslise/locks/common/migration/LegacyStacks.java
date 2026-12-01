package melonslise.locks.common.migration;

import com.mojang.datafixers.DataFixer;
import com.mojang.serialization.Dynamic;

import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * Runs a 1.20.1-shaped ItemStack tag ({id, Count, tag:{...}}) through vanilla's item_stack data fixer.
 *
 * Vanilla's own componentization only reaches stacks it knows are stacks: the chunk lockable list and a key
 * ring's "Items" list are opaque payloads under a Forge capability and a modded item's tag respectively, so
 * ItemStackComponentizationFix never descends into either (it handles nested "Items" only for minecraft:bundle
 * and for the vanilla container block entities under BlockEntityTag). Both therefore have to be fixed by hand,
 * which is what this does: tag.Enchantments becomes minecraft:enchantments, and this mod's unrecognised keys
 * (Id/Open/Length/Owner/Strength/Items) land in minecraft:custom_data where LocksItemData picks them up.
 */
public final class LegacyStacks
{
	/**
	 * Data version of Minecraft 1.20.1, the last version Locks Reforged shipped for on Forge. Nested stacks carry
	 * no DataVersion of their own, so this is the from-version used when the enclosing tag does not supply one.
	 */
	public static final int DATA_VERSION_1_20_1 = 3465;

	private LegacyStacks() {}

	public static int currentDataVersion()
	{
		return SharedConstants.getCurrentVersion().getDataVersion().getVersion();
	}

	public static DataFixer fixer()
	{
		MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
		DataFixer fixer = server == null ? null : server.getFixerUpper();
		return fixer == null ? DataFixers.getDataFixer() : fixer;
	}

	/** Returns the tag unchanged when there is nothing to do, so callers can use it unconditionally. */
	public static CompoundTag fix(DataFixer fixer, CompoundTag stack, int fromVersion, int toVersion)
	{
		if(stack.contains("count", Tag.TAG_ANY_NUMERIC) || stack.contains("components", Tag.TAG_COMPOUND))
			return stack;
		if(stack.contains("Count", Tag.TAG_BYTE) && !stack.contains("components", Tag.TAG_COMPOUND))
			fromVersion = DATA_VERSION_1_20_1;
		if(stack.isEmpty() || fromVersion <= 0 || fromVersion >= toVersion)
			return stack;
		Dynamic<Tag> fixed = fixer.update(References.ITEM_STACK, new Dynamic<>(NbtOps.INSTANCE, stack), fromVersion, toVersion);
		return (CompoundTag) fixed.getValue();
	}

	/** Convenience for nested stacks, which have no DataVersion of their own. */
	public static CompoundTag fix(CompoundTag stack)
	{
		return fix(fixer(), stack, DATA_VERSION_1_20_1, currentDataVersion());
	}
}
