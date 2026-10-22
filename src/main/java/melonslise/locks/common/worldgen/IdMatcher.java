package melonslise.locks.common.worldgen;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Explicit, documented id matching for generation allow/deny lists — never substring guesses.
 *
 * <ul>
 * <li>{@code namespace:path} matches exactly that id;</li>
 * <li>{@code namespace:prefix/*} (a trailing {@code *} only) matches every id in that namespace whose path starts with
 * {@code prefix/};</li>
 * <li>{@code #namespace:tag} is a tag reference, kept separately for callers that can resolve tags (structures).</li>
 * </ul>
 * Anything else — a missing namespace, a {@code *} in the middle, an empty entry — is rejected with a diagnostic.
 */
public final class IdMatcher
{
	private final Set<String> exact;
	private final List<String> prefixes;
	private final List<String> tags;

	private IdMatcher(Set<String> exact, List<String> prefixes, List<String> tags)
	{
		this.exact = exact;
		this.prefixes = prefixes;
		this.tags = tags;
	}

	public static IdMatcher none()
	{
		return new IdMatcher(Set.of(), List.of(), List.of());
	}

	public boolean isEmpty()
	{
		return this.exact.isEmpty() && this.prefixes.isEmpty() && this.tags.isEmpty();
	}

	/** Whether the id matches an exact or prefix entry. Tags are not consulted here. */
	public boolean matchesId(String id)
	{
		if(id == null)
			return false;
		if(this.exact.contains(id))
			return true;
		for(String prefix : this.prefixes)
			if(id.startsWith(prefix))
				return true;
		return false;
	}

	/** Tag references without the leading {@code #}, in {@code namespace:path} form. */
	public List<String> tags()
	{
		return this.tags;
	}

	/**
	 * @param allowTags whether {@code #tag} entries are meaningful for this list; if not they are rejected
	 */
	public static IdMatcher parse(String key, List<? extends String> entries, boolean allowTags, List<String> diagnostics)
	{
		Set<String> exact = new HashSet<>();
		List<String> prefixes = new ArrayList<>();
		List<String> tags = new ArrayList<>();
		for(String raw : entries)
		{
			String entry = raw == null ? "" : raw.trim();
			boolean tag = entry.startsWith("#");
			String body = tag ? entry.substring(1) : entry;
			if(tag && !allowTags)
			{
				diagnostics.add("'" + key + "' does not accept tags; '" + entry + "' ignored");
				continue;
			}
			int colon = body.indexOf(':');
			int star = body.indexOf('*');
			boolean validStar = star < 0 || (!tag && star == body.length() - 1);
			if(colon <= 0 || colon == body.length() - 1 || !validStar || !isValidIdBody(body.replace("*", "")))
			{
				diagnostics.add("'" + key + "' entry '" + entry + "' is not a namespaced id (namespace:path, namespace:prefix/*"
					+ (allowTags ? " or #namespace:tag" : "") + "); ignored");
				continue;
			}
			if(tag)
				tags.add(body);
			else if(star >= 0)
				prefixes.add(body.substring(0, body.length() - 1));
			else
				exact.add(body);
		}
		return new IdMatcher(Set.copyOf(exact), List.copyOf(prefixes), List.copyOf(tags));
	}

	// Mirrors ResourceLocation's allowed characters without depending on it, so this stays testable without Bootstrap.
	private static boolean isValidIdBody(String body)
	{
		int colon = body.indexOf(':');
		String ns = body.substring(0, colon), path = body.substring(colon + 1);
		if(ns.isEmpty())
			return false;
		for(char c : ns.toCharArray())
			if(!(c == '_' || c == '-' || c == '.' || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')))
				return false;
		for(char c : path.toCharArray())
			if(!(c == '_' || c == '-' || c == '.' || c == '/' || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')))
				return false;
		return true;
	}
}
