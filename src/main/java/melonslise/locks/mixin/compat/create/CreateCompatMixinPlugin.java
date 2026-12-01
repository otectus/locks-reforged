package melonslise.locks.mixin.compat.create;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import melonslise.locks.common.compat.create.CreateCompat;
import melonslise.locks.common.compat.door.DoorCompat.HookState;

/**
 * Selects the Create hooks in {@code locks_create.mixins.json}. A hook is applied only when Create is installed, its
 * version belongs to the release line this build was verified against (6.0.x, the only line released for NeoForge
 * 1.21.1), and the target class really has
 * everything the hook relies on: the methods it injects into, the fields it reads and the calls it attaches to, checked
 * in the target's bytecode before anything is applied. Every decision is recorded in {@link CreateCompat}, so an
 * unverified Create version becomes a clear startup diagnostic and refused vault locks, never a silent partial adapter.
 * Without Create, nothing is applied and nothing is logged.
 *
 * <p>All targeted members are Create's own or carry only Minecraft and NeoForge types in their descriptors; 1.21.1 runs on
 * Mojang names in development and production alike, so no refmap is involved.
 */
public class CreateCompatMixinPlugin implements IMixinConfigPlugin
{
	private static final String PKG = "melonslise.locks.mixin.compat.create.";
	private static final String STATE = "Lnet/minecraft/world/level/block/state/BlockState;", LEVEL = "Lnet/minecraft/world/level/Level;",
		POS = "Lnet/minecraft/core/BlockPos;", BE = "Lnet/minecraft/world/level/block/entity/BlockEntity;";

	/** A method that must exist: descriptor and name. */
	private record Method(String name, String desc) {}

	/** A call that must appear inside a method of the target. */
	private record Call(String inMethod, String inDesc, String owner, String name, String desc) {}

	private record Rule(List<Method> methods, List<String> fields, List<Call> calls) {}

	private static final Map<String, Rule> RULES = Map.of(
		PKG + "ItemVaultBlockEntityMixin", new Rule(
			List.of(new Method("initCapability", "()V")),
			List.of("itemCapability", "controller", "radius", "length"),
			List.of(new Call("initCapability", "()V", "com/simibubi/create/foundation/blockEntity/behaviour/inventory/VersionedInventoryWrapper", "<init>", "(Lnet/neoforged/neoforge/items/IItemHandlerModifiable;)V"))),
		PKG + "ItemVaultBlockMixin", new Rule(
			List.of(new Method("onWrenched", "(" + STATE + "Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;")),
			List.of(), List.of()),
		PKG + "ConnectivityHandlerMixin", new Rule(
			List.of(new Method("formMulti", "(" + BE + ")V"), new Method("partAt", "(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/world/level/BlockGetter;" + POS + ")" + BE)),
			List.of(), List.of()),
		PKG + "ContraptionMixin", new Rule(
			List.of(new Method("movementAllowed", "(" + STATE + LEVEL + POS + ")Z")),
			List.of(), List.of()),
		PKG + "MechanicalCrafterBlockEntityMixin", new Rule(
			List.of(new Method("tick", "()V")),
			List.of("groupedItems"),
			List.of(new Call("tick", "()V", "com/simibubi/create/content/kinetics/crafter/RecipeGridHandler", "tryToApplyRecipe",
				"(" + LEVEL + "Lcom/simibubi/create/content/kinetics/crafter/RecipeGridHandler$GroupedItems;)Lnet/minecraft/world/item/ItemStack;"))));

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
		String version = CreateCompat.version();
		if(version == null)
			return false;
		Rule rule = RULES.get(mixinClassName);
		if(rule == null)
		{
			CreateCompat.recordHook(mixinClassName, targetClassName, HookState.REFUSED, "no rule for this hook");
			return false;
		}
		CreateCompat.Family family = CreateCompat.family(version);
		if(family == null)
		{
			CreateCompat.recordHook(mixinClassName, targetClassName, HookState.REFUSED, "Create " + version + " is not a verified version (expected 6.0.x)");
			return false;
		}
		String missing = missing(targetClassName, rule);
		if(missing != null)
		{
			CreateCompat.recordHook(mixinClassName, targetClassName, HookState.REFUSED, missing);
			return false;
		}
		CreateCompat.recordHook(mixinClassName, targetClassName, HookState.ACCEPTED, "Create " + version + " (" + family.line + ")");
		return true;
	}

	/** Null when the target has everything the hook needs, otherwise what is missing. */
	private static String missing(String targetClassName, Rule rule)
	{
		ClassNode node = new ClassNode();
		// The raw class file, read as a resource: ModLauncher does not hand out untransformed bytecode, and running the
		// transformers here could re-enter Mixin itself.
		try(InputStream in = MixinService.getService().getResourceAsStream(targetClassName.replace('.', '/') + ".class"))
		{
			if(in == null)
				return "target class " + targetClassName + " was not found";
			new ClassReader(in.readAllBytes()).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
		}
		catch(Throwable t)
		{
			return "target class " + targetClassName + " could not be read: " + t;
		}
		for(Method method : rule.methods())
			if(find(node, method.name(), method.desc()) == null)
				return "missing method " + method.name() + method.desc() + " in " + targetClassName;
		for(String field : rule.fields())
		{
			boolean found = false;
			for(FieldNode f : node.fields)
				if(f.name.equals(field))
				{
					found = true;
					break;
				}
			if(!found)
				return "missing field " + field + " in " + targetClassName;
		}
		for(Call call : rule.calls())
		{
			MethodNode in = find(node, call.inMethod(), call.inDesc());
			if(in == null || !calls(in, call))
				return "missing call to " + call.owner() + "." + call.name() + call.desc() + " in " + call.inMethod();
		}
		return null;
	}

	private static MethodNode find(ClassNode node, String name, String desc)
	{
		for(MethodNode m : node.methods)
			if(m.name.equals(name) && m.desc.equals(desc))
				return m;
		return null;
	}

	private static boolean calls(MethodNode method, Call call)
	{
		for(AbstractInsnNode insn : method.instructions)
			if(insn instanceof MethodInsnNode invoke && invoke.owner.equals(call.owner()) && invoke.name.equals(call.name()) && invoke.desc.equals(call.desc()))
				return true;
		return false;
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
		CreateCompat.recordHook(mixinClassName, targetClassName, HookState.APPLIED, "applied");
	}
}
