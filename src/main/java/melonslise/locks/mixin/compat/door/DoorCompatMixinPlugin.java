package melonslise.locks.mixin.compat.door;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import java.io.InputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import melonslise.locks.common.compat.door.DoorCompat;
import melonslise.locks.common.compat.door.DoorCompat.HookState;

/**
 * Selects the optional door-mod hooks in {@code locks_doors.mixins.json}. A hook is applied only when its mod is
 * installed, the installed version is one this build was verified against, and the target class really declares every
 * method the hook needs; the check reads the target's bytecode before anything is applied. Every decision is recorded
 * in {@link DoorCompat}, so an installed but unsupported combination becomes a clear diagnostic and an unavailable
 * adapter instead of a crash or a silent claim of protection. Missing mods are skipped quietly.
 *
 * <p>Uses {@code LoadingModList} (through {@link DoorCompat#modVersion}) because this runs during early bootstrap, the
 * same approach as {@code CarryOnMixinPlugin}. Names of methods that override Minecraft methods are checked in both
 * their development and production spellings, since the hooks target them by both.
 */
public class DoorCompatMixinPlugin implements IMixinConfigPlugin
{
	private static final String ENTITY = "Lnet/minecraft/world/entity/Entity;", LEVEL = "Lnet/minecraft/world/level/Level;",
		STATE = "Lnet/minecraft/world/level/block/state/BlockState;", POS = "Lnet/minecraft/core/BlockPos;", DIRECTION = "Lnet/minecraft/core/Direction;",
		PLAYER = "Lnet/minecraft/world/entity/player/Player;";
	public static final String SET_OPEN_DESC = "(" + ENTITY + LEVEL + STATE + POS + "Z)V";

	private record Rule(String modId, Predicate<String> versions, String versionNote, String[][] methods) {}

	private static String[] method(String desc, String... names)
	{
		String[] out = new String[names.length + 1];
		out[0] = desc;
		System.arraycopy(names, 0, out, 1, names.length);
		return out;
	}

	private static final String PKG = "melonslise.locks.mixin.compat.door.";

	private static final Map<String, Rule> RULES = Map.ofEntries(
		Map.entry(PKG + "mcwdoors.RetractingGarageDoorMixin", new Rule("mcwdoors", v -> "1.1.5".equals(v), "1.1.5",
			new String[][] { method("(" + LEVEL + POS + "Z" + DIRECTION + ")V", "toggleDoor") })),
		Map.entry(PKG + "mcwdoors.PersistentGarageDoorMixin", new Rule("mcwdoors", v -> "1.1.2".equals(v), "1.1.2",
			new String[][] { method("(" + LEVEL + POS + "Z" + DIRECTION + ")V", "garageDoor"), method("(" + LEVEL + STATE + POS + "Z)V", "openDoor") })),
		Map.entry(PKG + "mcwdoors.JapaneseDoorsMixin", new Rule("mcwdoors", v -> v != null, "any (when the setter is overridden)",
			new String[][] { method(SET_OPEN_DESC, "setOpen", "m_153165_") })),
		Map.entry(PKG + "dramaticdoors.TallDoorBlockMixin", new Rule("dramaticdoors", v -> DoorCompat.versionIn(v, "1.20.1-3.3"), "1.20.1-3.3.x",
			new String[][] { method(SET_OPEN_DESC, "setOpen"), method("(" + LEVEL + POS + "Z)V", "toggleDoor"), method("(" + LEVEL + STATE + POS + ")V", "tryOpenDoubleDoor") })),
		Map.entry(PKG + "dramaticdoors.ShortDoorBlockMixin", new Rule("dramaticdoors", v -> DoorCompat.versionIn(v, "1.20.1-3.3"), "1.20.1-3.3.x",
			new String[][] { method(SET_OPEN_DESC, "setOpen"), method("(" + LEVEL + POS + "Z)V", "toggleDoor"), method("(" + LEVEL + STATE + POS + ")V", "tryOpenDoubleDoor") })),
		Map.entry(PKG + "dramaticdoors.TallCreateSlidingDoorBlockMixin", new Rule("dramaticdoors", v -> DoorCompat.versionIn(v, "1.20.1-3.3"), "1.20.1-3.3.x",
			new String[][] { method(SET_OPEN_DESC, "setOpen") })),
		Map.entry(PKG + "doubledoors.DoubleDoorsUtilMixin", new Rule("doubledoors", v -> DoorCompat.versionIn(v, "7"), "7.x",
			new String[][] { method("(" + PLAYER + LEVEL + POS + STATE + "Ljava/lang/Boolean;)Z", "processDoor") })),
		Map.entry(PKG + "quark.DoubleDoorOpeningModuleMixin", new Rule("quark", v -> DoorCompat.versionIn(v, "4.0"), "4.0-x",
			new String[][] { method("(" + LEVEL + PLAYER + POS + ")Z", "openBlock") })),
		Map.entry(PKG + "manyideas.MultiBlockInvoker", new Rule("manyideas_core", v -> DoorCompat.versionIn(v, "1.4", "1.5", "1.6"), "1.4.2 to 1.6.x",
			new String[][] { method("(" + STATE + POS + ")" + POS, "getZeroPos"), method("()I", "getXSize"), method("()I", "getYSize"), method("()I", "getZSize"),
				method("()[[[Z", "hasBlockStatesAtPos"), method("(" + LEVEL + POS + "Z)Z", "checkBlockAtPos") })),
		Map.entry(PKG + "manyideas.BigDoorMixin", new Rule("manyideas_core", v -> DoorCompat.versionIn(v, "1.4", "1.5", "1.6"), "1.4.2 to 1.6.x",
			new String[][] { method("(" + LEVEL + STATE + POS + "I" + PLAYER + ")V", "setBlockStateValue") })),
		Map.entry(PKG + "manyideas.DoubleDoorBlockMixin", new Rule("manyideas_core", v -> DoorCompat.versionIn(v, "1.4", "1.5", "1.6"), "1.4.2 to 1.6.x",
			new String[][] { method(SET_OPEN_DESC, "setOpen", "m_153165_"), method("(" + LEVEL + STATE + POS + "I" + PLAYER + ")V", "setBlockStateValue") })),
		Map.entry(PKG + "create.SlidingDoorBlockMixin", new Rule("create", v -> DoorCompat.versionIn(v, "6.0"), "6.0.x",
			new String[][] { method(SET_OPEN_DESC, "setOpen", "m_153165_") })));

	@Override
	public void onLoad(String mixinPackage) {}

	@Override
	public String getRefMapperConfig()
	{
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName)
	{
		Rule rule = RULES.get(mixinClassName);
		if(rule == null)
		{
			DoorCompat.recordHook(mixinClassName, targetClassName, HookState.REFUSED, "no rule for this hook");
			return false;
		}
		String version = DoorCompat.modVersion(rule.modId());
		if(version == null)
		{
			DoorCompat.recordHook(mixinClassName, targetClassName, HookState.REFUSED, "absent: " + rule.modId() + " is not installed");
			return false;
		}
		if(!rule.versions().test(version))
		{
			DoorCompat.recordHook(mixinClassName, targetClassName, HookState.REFUSED, rule.modId() + " " + version + " is not a verified version (expected " + rule.versionNote() + ")");
			return false;
		}
		String missing = missingMethod(targetClassName, rule.methods());
		if(missing != null)
		{
			DoorCompat.recordHook(mixinClassName, targetClassName, HookState.REFUSED, missing);
			return false;
		}
		DoorCompat.recordHook(mixinClassName, targetClassName, HookState.ACCEPTED, rule.modId() + " " + version);
		return true;
	}

	/** Null when the target declares every required method (any one spelling of each), otherwise a reason. */
	private static String missingMethod(String targetClassName, String[][] methods)
	{
		ClassNode node = new ClassNode();
		// The raw class file, read as a resource: ModLauncher does not hand out untransformed bytecode, and running the
		// transformers here could re-enter Mixin itself. Only method names and descriptors are needed.
		try(InputStream in = MixinService.getService().getResourceAsStream(targetClassName.replace('.', '/') + ".class"))
		{
			if(in == null)
				return "target class " + targetClassName + " was not found";
			new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		}
		catch(Throwable t)
		{
			return "target class " + targetClassName + " could not be read: " + t;
		}
		for(String[] method : methods)
		{
			String desc = method[0];
			boolean found = false;
			for(int a = 1; a < method.length && !found; ++a)
				for(MethodNode m : node.methods)
					if(m.name.equals(method[a]) && m.desc.equals(desc))
					{
						found = true;
						break;
					}
			if(!found)
				return (method[1].equals("setOpen") ? "no-override: " : "missing method: ") + method[1] + desc + " in " + targetClassName;
		}
		return null;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

	@Override
	public List<String> getMixins()
	{
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo)
	{
		DoorCompat.recordHook(mixinClassName, targetClassName, HookState.APPLIED, "applied");
	}
}
