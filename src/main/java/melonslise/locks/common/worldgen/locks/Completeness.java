package melonslise.locks.common.worldgen.locks;

import java.util.Locale;

/**
 * How much of a loot table the estimator understood. The distinction that matters: <em>unknown</em> is never the same
 * as <em>empty</em>. A table of custom entries the estimator cannot price is {@link #UNKNOWN}, not a complete table
 * worth zero.
 */
public enum Completeness
{
	/** Every draw lands on an entry the estimator can price; the value is a full estimate (zero only when truly empty). */
	COMPLETE,
	/** Some draws land on entries it cannot price; the value covers the understood part only, so it is a lower bound. */
	PARTIAL,
	/** Nothing it can price, or no table to read; the value carries no information. */
	UNKNOWN;

	public String id()
	{
		return this.name().toLowerCase(Locale.ROOT);
	}
}
