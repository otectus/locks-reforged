package melonslise.locks.common.util;

import java.security.SecureRandom;
import java.util.Observable;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nullable;

import melonslise.locks.Locks;
import melonslise.locks.common.item.LockItem;
import net.minecraft.network.codec.StreamCodec;
import melonslise.locks.common.key.Credential;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;

/**
 * A lock: a public credential (which keys carry and every client sees) and a secret combination.
 *
 * <p>The two must never be derivable from each other. A Lock exists in exactly one of three roles:
 * <ul>
 * <li><b>generated</b> — a new server-side lock, its combination drawn from a caller-supplied generator;</li>
 * <li><b>restored</b> — a server-side lock read back from NBT, its stored permutation validated and copied;</li>
 * <li><b>client view</b> — credential, length and locked state only. The combination is genuinely unknown here, so
 * {@link #getPin}/{@link #checkPin} throw rather than return a plausible answer.</li>
 * </ul>
 */
public class Lock extends Observable
{
	public final Credential credential;
	// index is the order, value is the pin number. Null on a client view, where the combination is unknown.
	@Nullable
	protected final byte[] combo;
	// Only meaningful on a client view, which has no combo array to measure.
	protected final int length;
	protected boolean locked;

	private Lock(Credential credential, @Nullable byte[] combo, int length, boolean locked)
	{
		if(credential == null)
			throw new IllegalArgumentException("A lock needs a credential");
		this.credential = credential;
		this.combo = combo;
		this.length = length;
		this.locked = locked;
	}

	/** A new lock with a freshly drawn combination. The credential never seeds the generator. */
	public static Lock generate(Credential credential, int length, boolean locked, Random rng)
	{
		return new Lock(credential, LockSecretPolicy.generate(rng, length), length, locked);
	}

	/**
	 * A lock read back from storage. The permutation is validated by the caller and copied here, so no other
	 * object keeps a writable alias into this lock's secret.
	 */
	public static Lock restore(Credential credential, byte[] combo, boolean locked)
	{
		return new Lock(credential, combo.clone(), combo.length, locked);
	}

	/** The client's view of a lock: everything it is allowed to know, and nothing else. */
	public static Lock clientView(Credential credential, int length, boolean locked)
	{
		return new Lock(credential, null, length, locked);
	}

	/** An independent lock with the same credential, state and combination — no shared array. */
	public Lock copy()
	{
		return new Lock(this.credential, this.combo == null ? null : this.combo.clone(), this.length, this.locked);
	}

	/** Whether this instance actually knows its combination (i.e. is not a client view). */
	public boolean hasCombo()
	{
		return this.combo != null;
	}

	/**
	 * A new lock for a stack that is about to be stored in a record. The stack is normalized first ({@link LockStacks#prepare}),
	 * so the record and its recoverable item always carry the same credential and pin count.
	 *
	 * @throws IllegalStateException when the stack's credential is malformed: a lock is never placed under an invented one
	 */
	public static Lock from(ItemStack stack)
	{
		LockStacks.prepare(stack);
		Credential credential = LockStacks.credentialOf(stack);
		if(credential == null)
			throw new IllegalStateException("Cannot create a lock from a stack with a malformed credential: " + stack);
		return generate(credential, LockItem.getLength(stack), !LockItem.isOpen(stack), ThreadLocalRandom.current());
	}

	public static final String KEY_ID = Credential.KEY_LEGACY, KEY_LENGTH = "Length", KEY_LOCKED = "Locked", KEY_COMBO = "Combo";
	// Provenance marker. Present means the combination has already been decided under the 1.7.5 rules, so the
	// id-derived migration below never runs twice and never rerolls a combination a player has already learned.
	public static final String KEY_SECRET_VERSION = "ComboVersion";
	private static final int SECRET_VERSION = 1;

	// The server-wide migration salt, read from the overworld's LocksSavedData at server start and cached here
	// as a plain field. fromNbt runs off-thread during chunk deserialization, where DimensionDataStorage must
	// not be touched, so this is the only value it may consult.
	private static volatile long migrationSalt;

	public static void setMigrationSalt(long salt)
	{
		migrationSalt = salt;
	}

	public static long getMigrationSalt()
	{
		return migrationSalt;
	}

	/** A stored lock whose credential is missing or malformed. Its record is quarantined, never given a made-up credential. */
	public static class MalformedCredentialException extends RuntimeException
	{
		private static final long serialVersionUID = 1L;

		public MalformedCredentialException(String message)
		{
			super(message);
		}
	}

	public static Lock fromNbt(CompoundTag nbt)
	{
		Credential.Read read = Credential.read(nbt);
		if(!read.valid())
			throw new MalformedCredentialException("lock credential is " + read.status().name().toLowerCase(java.util.Locale.ROOT));
		Credential credential = read.credential();
		boolean locked = nbt.getBoolean(KEY_LOCKED);
		byte[] combo = nbt.contains(KEY_COMBO) ? nbt.getByteArray(KEY_COMBO) : null;
		// Pre-combo-persistence saves stored only Id/Length/Locked; that combination was the id-derived shuffle
		// by definition, so reconstruct it and let the migration below reroll it like any other. Only a legacy
		// credential can be in that position: every modern lock has always stored its combination.
		if(combo == null)
		{
			int length = nbt.getByte(KEY_LENGTH) & 0xFF;
			if(length < LockSecretPolicy.MIN_LENGTH || length > LockSecretPolicy.MAX_LENGTH)
			{
				Locks.LOGGER.warn("Rejecting a lock ({}) with an out-of-range stored length of {}", credential.display(), length);
				length = LockSecretPolicy.MIN_LENGTH;
			}
			combo = credential instanceof Credential.Legacy legacy ? LockSecretPolicy.generate(new Random(legacy.value()), length) : LockSecretPolicy.generate(new SecureRandom(), length);
		}
		if(!LockSecretPolicy.isValidPermutation(combo, combo.length))
		{
			// Never allocate or accept state from a malformed record: replace it with a fresh salted combination
			// of a safe length rather than handing back a lock whose pins do not exist.
			int length = combo.length < LockSecretPolicy.MIN_LENGTH || combo.length > LockSecretPolicy.MAX_LENGTH
				? LockSecretPolicy.MIN_LENGTH : combo.length;
			Locks.LOGGER.warn("Lock {} has a malformed stored combination; regenerating it", credential.display());
			byte[] fresh = credential instanceof Credential.Legacy legacy
				? LockSecretPolicy.deriveLegacyReroll(migrationSalt, legacy.value(), length)
				: LockSecretPolicy.generate(new SecureRandom(), length);
			return restore(credential, fresh, locked);
		}
		// One-shot migration off the public id-derived combinations. Provenance is decidable: if the stored
		// permutation is exactly what new Random(id) produced, every client already knew it.
		if(credential instanceof Credential.Legacy legacy && nbt.getInt(KEY_SECRET_VERSION) < SECRET_VERSION && LockSecretPolicy.isLegacyIdDerived(legacy.value(), combo))
			combo = LockSecretPolicy.deriveLegacyReroll(migrationSalt, legacy.value(), combo.length);
		return restore(credential, combo, locked);
	}

	public static CompoundTag toNbt(Lock lock)
	{
		CompoundTag nbt = new CompoundTag();
		Credential.write(nbt, lock.credential);
		nbt.putByteArray(KEY_COMBO, lock.combo == null ? new byte[0] : lock.combo.clone());
		nbt.putBoolean(KEY_LOCKED, lock.locked);
		nbt.putInt(KEY_SECRET_VERSION, SECRET_VERSION);
		return nbt;
	}

	public static final StreamCodec<FriendlyByteBuf, Lock> STREAM_CODEC = StreamCodec.of(Lock::toBuf, Lock::fromBuf);

	public static Lock fromBuf(FriendlyByteBuf buf)
	{
		Credential credential = Credential.fromBuf(buf);
		int length = buf.readInt();
		boolean locked = buf.readBoolean();
		if(credential == null)
			throw new io.netty.handler.codec.DecoderException("A synchronized lock has no credential");
		// Bound before anything is sized off it. The client is only ever told how many pins there are, so this
		// is a view, never a functional lock.
		if(length < LockSecretPolicy.MIN_LENGTH || length > LockSecretPolicy.MAX_LENGTH)
		{
			Locks.LOGGER.warn("Received a lock ({}) with an out-of-range length of {}", credential.display(), length);
			length = LockSecretPolicy.MIN_LENGTH;
		}
		return clientView(credential, length, locked);
	}

	public static void toBuf(FriendlyByteBuf buf, Lock lock)
	{
		Credential.toBuf(buf, lock.credential);
		// Only send the combo length to the client — the pin order is server-authoritative
		buf.writeInt(lock.getLength());
		buf.writeBoolean(lock.isLocked());
	}

	public int getLength()
	{
		return this.combo == null ? this.length : this.combo.length;
	}

	public boolean isLocked()
	{
		return this.locked;
	}

	public void setLocked(boolean locked)
	{
		if(this.locked == locked)
			return;
		this.locked = locked;
		this.setChanged();
		this.notifyObservers();
	}

	/**
	 * Replaces the combination in place, keeping the credential, the pin count and the locked state, so every key, key
	 * ring and Lockable referencing this lock keeps working. Draws from {@code rng}, which callers must seed from server
	 * entropy — never from the credential, a position or the world seed. Notifies no observer: clients do not know the
	 * combination and the pin count is unchanged, so the caller persists the change itself.
	 *
	 * @throws IllegalStateException on a client view, which has no combination to replace
	 */
	public void reroll(Random rng)
	{
		if(this.combo == null)
			throw new IllegalStateException("Lock " + this.credential.display() + " is a client view and cannot be rerolled");
		byte[] next = LockSecretPolicy.rerollDistinct(rng, this.combo);
		System.arraycopy(next, 0, this.combo, 0, next.length);
	}

	public int getPin(int index)
	{
		// A client view has no combination. Failing loudly here is deliberate: a silent plausible answer is
		// exactly the regression this class exists to prevent.
		if(this.combo == null)
			throw new IllegalStateException("Lock " + this.credential.display() + " is a client view and does not know its combination");
		return this.combo[index];
	}

	public boolean checkPin(int index, int pin)
	{
		return this.getPin(index) == pin;
	}
}
