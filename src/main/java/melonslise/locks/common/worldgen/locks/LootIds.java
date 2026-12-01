package melonslise.locks.common.worldgen.locks;

import javax.annotation.Nullable;

/**
 * Namespaced id handling for loot JSON, mirroring {@code ResourceLocation}'s rules without depending on it, so the
 * estimator stays testable without Bootstrap. A missing namespace means {@code minecraft}, exactly as vanilla reads an
 * entry {@code type} or an item {@code name}; anything else keeps its own namespace. {@code othermod:item} is therefore
 * never mistaken for {@code minecraft:item}.
 */
public final class LootIds
{
	public static final String MINECRAFT = "minecraft";

	private LootIds() {}

	/**
	 * The fully qualified form of an id ({@code item} becomes {@code minecraft:item}), or null when it is not a valid
	 * id at all (empty, upper-case letters, spaces, a second colon).
	 */
	@Nullable
	public static String qualify(@Nullable String raw)
	{
		if(raw == null)
			return null;
		String id = raw.trim();
		if(id.isEmpty())
			return null;
		int colon = id.indexOf(':');
		// ResourceLocation#decompose: no colon, or a leading one, keeps the default namespace.
		String namespace = colon >= 1 ? id.substring(0, colon) : MINECRAFT;
		String path = colon >= 0 ? id.substring(colon + 1) : id;
		if(path.isEmpty() || !validNamespace(namespace) || !validPath(path))
			return null;
		return namespace + ":" + path;
	}

	public static String namespace(String qualified)
	{
		int colon = qualified.indexOf(':');
		return colon < 0 ? MINECRAFT : qualified.substring(0, colon);
	}

	public static String path(String qualified)
	{
		int colon = qualified.indexOf(':');
		return colon < 0 ? qualified : qualified.substring(colon + 1);
	}

	private static boolean validNamespace(String ns)
	{
		for(int i = 0; i < ns.length(); ++i)
		{
			char c = ns.charAt(i);
			if(!(c == '_' || c == '-' || c == '.' || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')))
				return false;
		}
		return true;
	}

	private static boolean validPath(String path)
	{
		for(int i = 0; i < path.length(); ++i)
		{
			char c = path.charAt(i);
			if(!(c == '_' || c == '-' || c == '.' || c == '/' || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')))
				return false;
		}
		return true;
	}
}
