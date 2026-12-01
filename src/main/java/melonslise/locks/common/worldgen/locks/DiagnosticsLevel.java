package melonslise.locks.common.worldgen.locks;

/** 'Generation Diagnostics': how much the generated-container passes write to the server log. */
public enum DiagnosticsLevel
{
	/** Nothing per container or per chunk. Counters are still kept for '/locks generation stats'. */
	OFF,
	/** One summary line per dimension every few minutes while generation is happening, and one when the server stops. */
	SUMMARY,
	/** Also one line for every container decision. Verbose; meant for investigating a specific structure. */
	DEBUG
}
