package melonslise.locks.common.compat.create;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import net.minecraft.network.chat.Component;

/**
 * The answer to "which complete vault is this?". Only {@link Status#VALID} carries a topology; every other status is a
 * refusal with a reason, and nothing is ever narrowed to the clicked block instead.
 */
public record VaultResolution(Status status, @Nullable VaultTopology topology)
{
	public enum Status
	{
		/** Not a Create vault block at all. */
		NOT_A_VAULT("not_a_vault"),
		/** A vault, but the installed Create version is not one this build supports, or vault locks are switched off. */
		UNSUPPORTED("unsupported"),
		/** The controller or a member is in a chunk that is not loaded, or the controller is momentarily missing. */
		UNAVAILABLE("unavailable"),
		/** The members do not form the vault the controller describes (being rebuilt, or corrupt). */
		INCOMPLETE("incomplete"),
		VALID("valid");

		public final String id;

		Status(String id)
		{
			this.id = id;
		}
	}

	static final VaultResolution NOT_A_VAULT = new VaultResolution(Status.NOT_A_VAULT, null);
	static final VaultResolution UNSUPPORTED = new VaultResolution(Status.UNSUPPORTED, null);
	static final VaultResolution UNAVAILABLE = new VaultResolution(Status.UNAVAILABLE, null);
	static final VaultResolution INCOMPLETE = new VaultResolution(Status.INCOMPLETE, null);

	static VaultResolution valid(VaultTopology topology)
	{
		return new VaultResolution(Status.VALID, topology);
	}

	public boolean valid()
	{
		return this.status == Status.VALID;
	}

	public boolean isVault()
	{
		return this.status != Status.NOT_A_VAULT;
	}

	/** A player-facing explanation of a refusal, naming what to do about it. */
	public Component message()
	{
		return Component.translatable(Locks.ID + ".status.vault." + this.status.id);
	}
}
