package melonslise.locks.common.compat.door;

import java.util.Arrays;

import javax.annotation.Nullable;

import melonslise.locks.common.util.Cuboid6i;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;

/**
 * The optional, versioned door metadata on a lock record. A record without one keeps the plain cuboid semantics every
 * lock had before 1.8.1; a record with one protects exactly the blocks listed here, and its {@code bb} is only the
 * broad-phase bound used for chunk indexing.
 *
 * <p>Three position sets are kept apart:
 * <ul>
 * <li><b>anchor</b> — the durable identity of the door, normally a control that survives ordinary opening and closing
 * (the top of a retracting garage column). It never moves while the door works normally;</li>
 * <li><b>controls</b> — every durable block of the assembly: the persistent tops of a retracting garage, every panel of
 * a persistent one;</li>
 * <li><b>members</b> — the blocks present right now: the controls plus whatever panels the current state has
 * generated. Air where a panel used to be is not a member.</li>
 * </ul>
 *
 * <p>Instances are immutable; a geometry change produces a new binding with a higher {@link #revision}. The revision is
 * not a credential: the lock's id, key and combination never change with it. Pure data, so it is unit-tested without
 * a Minecraft runtime. Unknown providers keep their opaque {@link #extra} data and are never discarded.
 */
public final class DoorBinding
{
	/** Hard ceiling for any decoded collection, whatever the server config says. Keeps a malformed record bounded. */
	public static final int MAX_CODEC_MEMBERS = 8192;
	public static final int MAX_PROVIDER_LENGTH = 64;
	/** Coordinates beyond this are outside every Minecraft world (the border is at 30 million). */
	public static final int MAX_HORIZONTAL = 30_000_000, MAX_VERTICAL = 2048;

	public static final String KEY_PROVIDER = "Provider", KEY_SCHEMA = "Schema", KEY_ANCHOR = "Anchor", KEY_CONTROLS = "Controls",
		KEY_MEMBERS = "Members", KEY_REVISION = "Revision", KEY_EXTRA = "Extra";

	public final String provider;
	public final int schema;
	public final long anchor;
	// Sorted, duplicate-free packed BlockPos values (BlockPos#asLong). Never exposed directly: callers get copies.
	private final long[] controls, members;
	public final int revision;
	@Nullable
	private final CompoundTag extra;

	private DoorBinding(String provider, int schema, long anchor, long[] controls, long[] members, int revision, @Nullable CompoundTag extra)
	{
		this.provider = provider;
		this.schema = schema;
		this.anchor = anchor;
		this.controls = controls;
		this.members = members;
		this.revision = revision;
		this.extra = extra;
	}

	/**
	 * A new binding. Members always include the controls, the anchor must be a control, and every position must lie
	 * inside the world limits; anything else is rejected rather than silently repaired.
	 */
	public static DoorBinding of(String provider, int schema, BlockPos anchor, long[] controls, long[] members, int revision, @Nullable CompoundTag extra)
	{
		if(provider == null || provider.isEmpty() || provider.length() > MAX_PROVIDER_LENGTH)
			throw new IllegalArgumentException("Invalid door provider id: " + provider);
		long[] c = normalize(controls);
		long[] m = union(c, normalize(members));
		long a = anchor.asLong();
		if(c.length == 0 || Arrays.binarySearch(c, a) < 0)
			throw new IllegalArgumentException("Door anchor " + anchor + " is not one of its controls");
		if(m.length > MAX_CODEC_MEMBERS)
			throw new IllegalArgumentException("Door binding with " + m.length + " members exceeds the hard limit of " + MAX_CODEC_MEMBERS);
		for(long p : m)
			if(!inWorld(p))
				throw new IllegalArgumentException("Door member outside the world: " + BlockPos.of(p));
		return new DoorBinding(provider, schema, a, c, m, revision, extra == null ? null : extra.copy());
	}

	public BlockPos anchorPos()
	{
		return BlockPos.of(this.anchor);
	}

	public int memberCount()
	{
		return this.members.length;
	}

	public int controlCount()
	{
		return this.controls.length;
	}

	public long[] members()
	{
		return this.members.clone();
	}

	public long[] controls()
	{
		return this.controls.clone();
	}

	@Nullable
	public CompoundTag extra()
	{
		return this.extra == null ? null : this.extra.copy();
	}

	public boolean isMember(BlockPos pos)
	{
		return Arrays.binarySearch(this.members, pos.asLong()) >= 0;
	}

	public boolean isMember(long packed)
	{
		return Arrays.binarySearch(this.members, packed) >= 0;
	}

	public boolean isControl(long packed)
	{
		return Arrays.binarySearch(this.controls, packed) >= 0;
	}

	/** Whether any member of this binding is inside the cuboid (exclusive upper corner, like every Cuboid6i). */
	public boolean anyMemberIn(Cuboid6i box)
	{
		for(long p : this.members)
			if(box.intersects(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p), BlockPos.getX(p) + 1, BlockPos.getY(p) + 1, BlockPos.getZ(p) + 1))
				return true;
		return false;
	}

	/** Whether the two bindings share a member. Both arrays are sorted, so this is a linear merge. */
	public boolean sharesMember(DoorBinding other)
	{
		int i = 0, j = 0;
		while(i < this.members.length && j < other.members.length)
		{
			long a = this.members[i], b = other.members[j];
			if(a == b)
				return true;
			if(a < b)
				++i;
			else
				++j;
		}
		return false;
	}

	/** The broad-phase bound: the smallest cuboid holding every member and control. */
	public Cuboid6i bounds()
	{
		int x1 = Integer.MAX_VALUE, y1 = Integer.MAX_VALUE, z1 = Integer.MAX_VALUE, x2 = Integer.MIN_VALUE, y2 = Integer.MIN_VALUE, z2 = Integer.MIN_VALUE;
		for(long p : this.members)
		{
			int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
			x1 = Math.min(x1, x);
			y1 = Math.min(y1, y);
			z1 = Math.min(z1, z);
			x2 = Math.max(x2, x);
			y2 = Math.max(y2, y);
			z2 = Math.max(z2, z);
		}
		return new Cuboid6i(new BlockPos(x1, y1, z1), new BlockPos(x2, y2, z2));
	}

	/**
	 * The same door with a new set of present members, one revision later. The controls and anchor are kept; members
	 * are re-unioned with the controls, so a reconciliation can never drop a durable control by accident.
	 */
	public DoorBinding withMembers(long[] members)
	{
		return of(this.provider, this.schema, this.anchorPos(), this.controls, members, this.nextRevision(), this.extra);
	}

	/**
	 * The same door after some of its controls were destroyed. The anchor moves to the lowest surviving control (by
	 * packed order, so the choice is deterministic) only when its own control is gone. Returns null when no control
	 * survives: the door itself is gone.
	 */
	@Nullable
	public DoorBinding withSurvivingControls(long[] survivingControls, long[] members)
	{
		long[] c = normalize(survivingControls);
		// Only positions that were already controls may survive as controls. A new block at an old coordinate is
		// never adopted here; that is what keeps a replacement block from inheriting this door's identity.
		long[] kept = Arrays.stream(c).filter(this::isControl).toArray();
		if(kept.length == 0)
			return null;
		long anchor = Arrays.binarySearch(kept, this.anchor) >= 0 ? this.anchor : kept[0];
		return of(this.provider, this.schema, BlockPos.of(anchor), kept, members, this.nextRevision(), this.extra);
	}

	public int nextRevision()
	{
		return this.revision == Integer.MAX_VALUE ? 1 : this.revision + 1;
	}

	/** Same provider, schema, anchor, controls and members. Revision is deliberately ignored. */
	public boolean sameGeometry(DoorBinding other)
	{
		return other != null && this.provider.equals(other.provider) && this.schema == other.schema && this.anchor == other.anchor
			&& Arrays.equals(this.controls, other.controls) && Arrays.equals(this.members, other.members);
	}

	// ---- Codecs ------------------------------------------------------------------------------------------------------

	public static CompoundTag toNbt(DoorBinding binding)
	{
		CompoundTag nbt = new CompoundTag();
		nbt.putString(KEY_PROVIDER, binding.provider);
		nbt.putInt(KEY_SCHEMA, binding.schema);
		nbt.putLong(KEY_ANCHOR, binding.anchor);
		nbt.put(KEY_CONTROLS, new LongArrayTag(binding.controls.clone()));
		nbt.put(KEY_MEMBERS, new LongArrayTag(binding.members.clone()));
		nbt.putInt(KEY_REVISION, binding.revision);
		if(binding.extra != null)
			nbt.put(KEY_EXTRA, binding.extra.copy());
		return nbt;
	}

	/**
	 * Reads a binding written by {@link #toNbt}. A malformed binding throws, so the caller can keep the record with
	 * no binding (and its legacy cuboid) instead of losing it; an unknown provider is returned as-is, since its data
	 * is opaque here and must survive until a build that understands it.
	 */
	public static DoorBinding fromNbt(CompoundTag nbt)
	{
		if(!nbt.contains(KEY_PROVIDER, Tag.TAG_STRING) || !nbt.contains(KEY_ANCHOR, Tag.TAG_LONG)
			|| !nbt.contains(KEY_CONTROLS, Tag.TAG_LONG_ARRAY) || !nbt.contains(KEY_MEMBERS, Tag.TAG_LONG_ARRAY))
			throw new IllegalArgumentException("Door binding is missing required fields");
		long[] controls = nbt.getLongArray(KEY_CONTROLS), members = nbt.getLongArray(KEY_MEMBERS);
		if(controls.length > MAX_CODEC_MEMBERS || members.length > MAX_CODEC_MEMBERS)
			throw new IllegalArgumentException("Door binding exceeds the hard member limit");
		CompoundTag extra = nbt.contains(KEY_EXTRA, Tag.TAG_COMPOUND) ? nbt.getCompound(KEY_EXTRA) : null;
		return of(nbt.getString(KEY_PROVIDER), nbt.getInt(KEY_SCHEMA), BlockPos.of(nbt.getLong(KEY_ANCHOR)), controls, members, nbt.getInt(KEY_REVISION), extra);
	}

	/**
	 * The client copy: provider, anchor, members and revision. Controls and provider data stay on the server; the
	 * client only needs what it renders and what it can click.
	 */
	public static void toBuf(FriendlyByteBuf buf, DoorBinding binding)
	{
		buf.writeUtf(binding.provider, MAX_PROVIDER_LENGTH);
		buf.writeVarInt(binding.schema);
		buf.writeLong(binding.anchor);
		buf.writeVarInt(binding.revision);
		buf.writeVarInt(binding.members.length);
		for(long p : binding.members)
			buf.writeLong(p);
	}

	/** Bounded decode of {@link #toBuf}. The client treats the anchor as its only control. */
	public static DoorBinding fromBuf(FriendlyByteBuf buf)
	{
		String provider = buf.readUtf(MAX_PROVIDER_LENGTH);
		int schema = buf.readVarInt();
		long anchor = buf.readLong();
		int revision = buf.readVarInt();
		int count = buf.readVarInt();
		if(count < 1 || count > MAX_CODEC_MEMBERS)
			throw new IllegalArgumentException("Door binding member count out of range: " + count);
		long[] members = new long[count];
		for(int a = 0; a < count; ++a)
			members[a] = buf.readLong();
		return of(provider, schema, BlockPos.of(anchor), new long[] { anchor }, members, revision, null);
	}

	// ---- Helpers -----------------------------------------------------------------------------------------------------

	static long[] normalize(long[] positions)
	{
		long[] copy = positions == null ? new long[0] : positions.clone();
		Arrays.sort(copy);
		int n = 0;
		for(int a = 0; a < copy.length; ++a)
			if(n == 0 || copy[n - 1] != copy[a])
				copy[n++] = copy[a];
		return n == copy.length ? copy : Arrays.copyOf(copy, n);
	}

	static long[] union(long[] a, long[] b)
	{
		long[] out = new long[a.length + b.length];
		System.arraycopy(a, 0, out, 0, a.length);
		System.arraycopy(b, 0, out, a.length, b.length);
		return normalize(out);
	}

	private static boolean inWorld(long packed)
	{
		int x = BlockPos.getX(packed), y = BlockPos.getY(packed), z = BlockPos.getZ(packed);
		return Math.abs(x) <= MAX_HORIZONTAL && Math.abs(z) <= MAX_HORIZONTAL && Math.abs(y) <= MAX_VERTICAL;
	}

	@Override
	public String toString()
	{
		return "DoorBinding{" + this.provider + "/" + this.schema + " anchor=" + this.anchorPos().toShortString() + " controls=" + this.controls.length
			+ " members=" + this.members.length + " rev=" + this.revision + "}";
	}
}
