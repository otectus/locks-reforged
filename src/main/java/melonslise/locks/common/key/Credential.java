package melonslise.locks.common.key;

import java.util.Locale;
import java.util.UUID;

import javax.annotation.Nullable;

import io.netty.handler.codec.DecoderException;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;

/**
 * The public value a lock and its matching keys share. Several locks may share one on purpose (a key made for one lock
 * and later paired to another), so it is never a record identity, and nothing secret is ever derived from it.
 *
 * <p>Two formats exist and never match each other:
 * <ul>
 * <li>{@link Legacy}: the 32-bit integer every lock and key carried before 1.8.2, stored as an integer {@code Id} tag.
 * Existing legacy pairs keep working exactly as before, including 0 and negative values; an accidental collision between
 * two old credentials cannot be undone without provenance the save does not have, so such locks stay equivalent.</li>
 * <li>{@link Modern}: a random 128-bit UUID, stored as a 4-int array under {@code Credential}. Every lock created from
 * 1.8.2 on gets one. It is compared whole; it is never truncated to an integer, and a legacy key never opens it.</li>
 * </ul>
 *
 * <p>Pure data: reading never writes, and nothing here touches registries, so it is safe off the main thread and in tests.
 */
public sealed interface Credential permits Credential.Legacy, Credential.Modern
{
	/** Item and lock-record tag of a legacy credential: an integer. */
	String KEY_LEGACY = "Id";
	/** Item and lock-record tag of a modern credential: an int array of length 4 (a UUID). */
	String KEY_MODERN = "Credential";

	/** Short form for tooltips and diagnostics. Never used for matching. */
	String display();

	record Legacy(int value) implements Credential
	{
		@Override
		public String display()
		{
			return Integer.toString(this.value);
		}
	}

	record Modern(UUID value) implements Credential
	{
		public Modern
		{
			if(value == null)
				throw new IllegalArgumentException("A modern credential needs a UUID");
		}

		@Override
		public String display()
		{
			// The first 8 hex digits are plenty for a person comparing two tooltips; matching always uses all 128 bits.
			return this.value.toString().substring(0, 8).toUpperCase(Locale.ROOT);
		}
	}

	/** A fresh modern credential from {@link UUID#randomUUID()} (a cryptographically strong source). Thread-safe. */
	static Credential generate()
	{
		return new Modern(UUID.randomUUID());
	}

	/** What a tag says about its credential. Reading never writes anything. */
	enum Status
	{
		/** No credential at all: an unpaired key, or a lock that has not been initialized yet. */
		MISSING,
		VALID,
		/** A credential tag of the wrong type or shape. Never silently replaced: that would break its matching keys. */
		MALFORMED
	}

	record Read(Status status, @Nullable Credential credential)
	{
		static final Read MISSING = new Read(Status.MISSING, null);
		static final Read MALFORMED = new Read(Status.MALFORMED, null);

		public boolean valid()
		{
			return this.status == Status.VALID;
		}
	}

	/**
	 * Reads the credential out of a tag without changing it. A modern tag takes precedence when it is well formed (a
	 * build older than 1.8.2 may have added a stray integer beside it); a present but malformed modern tag makes the
	 * whole credential malformed, whatever else is there.
	 */
	static Read read(@Nullable CompoundTag tag)
	{
		if(tag == null)
			return Read.MISSING;
		if(tag.contains(KEY_MODERN))
		{
			if(tag.contains(KEY_MODERN, Tag.TAG_INT_ARRAY))
			{
				int[] raw = tag.getIntArray(KEY_MODERN);
				if(raw.length == 4)
					return new Read(Status.VALID, new Modern(UUIDUtil.uuidFromIntArray(raw)));
			}
			return Read.MALFORMED;
		}
		if(tag.contains(KEY_LEGACY))
			return tag.contains(KEY_LEGACY, Tag.TAG_INT) ? new Read(Status.VALID, new Legacy(tag.getInt(KEY_LEGACY))) : Read.MALFORMED;
		return Read.MISSING;
	}

	/** Writes a credential into a tag, removing the other format's tag so a stack never carries two. */
	static void write(CompoundTag tag, Credential credential)
	{
		if(credential instanceof Legacy legacy)
		{
			tag.remove(KEY_MODERN);
			tag.putInt(KEY_LEGACY, legacy.value());
		}
		else if(credential instanceof Modern modern)
		{
			tag.remove(KEY_LEGACY);
			tag.putIntArray(KEY_MODERN, UUIDUtil.uuidToIntArray(modern.value()));
		}
	}

	byte NET_NONE = 0, NET_LEGACY = 1, NET_MODERN = 2;

	static void toBuf(FriendlyByteBuf buf, @Nullable Credential credential)
	{
		if(credential instanceof Legacy legacy)
		{
			buf.writeByte(NET_LEGACY);
			buf.writeInt(legacy.value());
		}
		else if(credential instanceof Modern modern)
		{
			buf.writeByte(NET_MODERN);
			buf.writeUUID(modern.value());
		}
		else
			buf.writeByte(NET_NONE);
	}

	@Nullable
	static Credential fromBuf(FriendlyByteBuf buf)
	{
		byte kind = buf.readByte();
		return switch(kind)
		{
			case NET_NONE -> null;
			case NET_LEGACY -> new Legacy(buf.readInt());
			case NET_MODERN -> new Modern(buf.readUUID());
			default -> throw new DecoderException("Unknown credential format " + kind);
		};
	}
}
