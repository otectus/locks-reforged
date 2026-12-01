# Locks Reforged: keys, key rings and credentials

How keys work in Locks Reforged 1.8.2 for NeoForge 1.21.1: making and copying them, key rings, Curios, the Master Key,
lock upgrades, what happens to old saves, and how damaged data is handled.

- [Credentials](#credentials)
- [Key Blanks, pairing and copying](#key-blanks-pairing-and-copying)
- [Using keys](#using-keys)
- [Key rings](#key-rings)
- [Worn key rings (Curios)](#worn-key-rings-curios)
- [The Master Key](#the-master-key)
- [Locks: placing, removing, upgrading](#locks-placing-removing-upgrading)
- [Where locks and credentials come from](#where-locks-and-credentials-come-from)
- [Older saves and keys](#older-saves-and-keys)
- [Damaged or unusual data](#damaged-or-unusual-data)

## Credentials

A lock and the keys that open it share a **credential**. It is public: the item tooltip shows a short form of it (unless
the server sets `Hide Lock ID`). It is never the secret pin order, which only the server knows, and it is not the lock's
record number either (`/locks info` shows that one). Several locks may share one credential on purpose, when one key was
paired to several of them.

There are two formats, and they never match each other:

| Format | Where | Shown as |
| --- | --- | --- |
| Legacy: a 32-bit integer | every lock and key made before 1.8.2 (the `locks:lock_id` item component; `Id` in 1.20.1 saves) | the number |
| 128-bit (UUID) | every lock that gets a credential from 1.8.2 on (the `locks:credential` item component) | its first 8 hex digits |

A stack carries one of the two components, never both. Items from a 1.20.1 world keep their credential when they are
first loaded: an integer `Id` becomes `locks:lock_id`, and the 128-bit `Credential` tag of the Forge 1.8.2 release becomes
`locks:credential`.

A legacy key opens exactly the legacy locks with the same number, and a 128-bit key exactly the 128-bit locks with the
same full value. A 128-bit credential is never shortened into a number, and a legacy key never opens a new lock.

Reading a credential never creates or changes one. A credential is created only by the server, for a lock: when it is
crafted, when it first sits in an inventory, when it is placed, or when it is the source of a key pairing.

## Key Blanks, pairing and copying

| Item | Recipe |
| --- | --- |
| Key Blank | Shaped: four iron nuggets over one iron ingot (three rows, so a crafting table is needed). Stackable; carries no credential. |
| Key (paired) | `locks:crafting_key`: one Key Blank plus one unplaced lock **or** one paired key, anywhere in the grid. Fits the 2x2 inventory grid. |
| Key Ring | Shaped: four iron nuggets. Nine slots. |
| Master Key | No survival recipe. |

Pairing rules:

- Exactly one source (an unplaced lock or an already paired key) and exactly one Key Blank slot; nothing else in the grid.
  Two sources, two blank slots, an unpaired key, a key with a damaged credential, a key ring, a lock pick, the Master Key or
  any unrelated item fails the craft.
- One blank is used per craft. The source goes back to its slot **once**, unchanged: its name, enchantments, owner and
  other data stay. A stack of N stackable source items (an item a pack added to `locks:keys` or `locks:locks`) stays N.
  Shift-clicking a stack of blanks cuts one key per blank.
- The new key carries only the credential: not the source's name, owner, enchantments or anything else.
- A blank cannot copy a lock that is already placed; take the lock off first (it stays the same lock).
- A brand-new lock without a credential gets one on the server when it is put into a crafting grid, before the result is
  shown, so the key and the lock always match.
- Apart from that one-time credential, the pairing preview changes nothing: cancelling it consumes nothing.
- Create's mechanical crafter pairs keys too, returning the source once (see
  [Create compatibility](create-compatibility.md#mechanical-crafters-and-key-pairing)). Other automated crafters that do not
  run the server's grid preparation only pair sources that already have a credential.

## Using keys

Right-click a locked block with a key in your **main hand**. Every lock on the clicked block that the key opens is acted
on together (on a Create vault, every lock attached anywhere on it; on a recognised modded door, every lock on the
door):

- if **any** of them is locked, all of them are unlocked;
- otherwise all of them are locked.

A key never acts on a lock it does not open, and such a lock keeps the block shut. The decision is the same whatever order
the locks are found in, and a lock seen twice (a double chest on a chunk border) changes once. One sound plays per click.
The off hand is never used for credentials; a shield or anything else in the off hand is ignored.

Locking first closes the doors the lock protects. If a door cannot close, its lock stays open and you are told why.

Gestures, so that each one stays unambiguous:

| Gesture | Result |
| --- | --- |
| Key, key ring or Master Key in the main hand | Unlock or lock, as above. |
| Lock pick in the main hand, on a locked block | The lock-picking minigame. |
| Awareness owner, plain click | Opens the block without touching the lock. |
| Awareness owner, sneak + empty hand | Unlocks their own lock. |
| Worn Curios ring, looking at the lock model | Unlock or lock (only the lock you are looking at). |
| Empty hand on a locked block, server allows itemless picking | The minigame, without a pick. |
| Sneak + empty hand on an **unlocked** lock | Takes the lock off (if the server allows it and the lock is not fixed). |

## Key rings

A key ring holds up to nine paired keys. It only accepts ordinary paired keys with a valid credential: blanks, unpaired
keys, damaged keys, other key rings, the Master Key, lock picks and unrelated items are refused, whether you use the ring's
screen or another mod puts items in through its item handler.

- Right-click with the ring to open it. The screen belongs to that exact ring in that exact slot; if the ring leaves the
  slot (dropped, swapped, moved, lost on death) the screen closes. While it is open, the ring itself cannot be picked up,
  swapped with a number key or the off-hand key, thrown, or collected by a double click.
- Shift-clicking moves keys in and out through the ring's own storage, so nothing is lost or duplicated, also with
  stackable keys from other mods.
- A held ring acts like a key for every key it holds (all of them at once, as described above).
- Carry On: carrying a locked block that requires authorization accepts a matching key or ring anywhere in your inventory.

## Worn key rings (Curios)

With Curios installed, a key ring can be worn in the charm slot.

- **Opening it**: sneak and right-click the air with an empty main hand. The server checks everything again (sneaking,
  empty main hand, no other screen open, a ring actually worn) and opens your first worn ring, in a fixed order. The client
  never chooses the ring and cannot name anyone else's. Repeated requests are rate-limited.
- **Using it**: a worn ring acts only when you click the lock model itself, unobstructed, so it never relocks a chest just
  because you opened it. A click anywhere else on the block behaves as if no ring were worn, and sneak + empty hand on an
  unlocked lock still takes the lock off.

## The Master Key

The Master Key opens and closes every lock on the clicked target, using the same rule as a key (any locked: unlock all;
otherwise lock all). It is a distinct item with no survival recipe. Adding it to `locks:keys` does not make it an ordinary
key, and it cannot go into a key ring or be used to pair keys.

## Locks: placing, removing, upgrading

- **Placing** settles the lock's credential and pin count on the item first, then stores exactly that item with the lock.
  The held lock is used up only when the lock was really placed; a refused placement keeps it.
- **Removing** an unlocked lock (sneak + empty hand) gives back that same item, with the same credential: put it back on
  and the old keys still fit. A lock fixed in place by an administrator cannot be removed this way.
- **Upgrading a diamond lock to netherite** (smithing table, netherite upgrade template + netherite ingot) keeps the
  credential, name, enchantments, owner and other data, so its keys still fit. The pin count is taken from the netherite
  tier: a lock that had been placed and taken off before no longer keeps the diamond tier's pin count. One template, one
  lock and one ingot are used.
- Anvil renaming and enchanting, and the grindstone, keep the credential.
- The netherite upgrade is the only recipe that takes a lock. Every other lock recipe (including the gold and diamond
  locks built around an iron lock mechanism) makes a new lock, which gets a new credential.

## Where locks and credentials come from

| Source | Credential |
| --- | --- |
| Crafting, `/give`, loot, villager and wandering-trader offers, creative tab | A new one, when the lock is crafted or first sits in an inventory. |
| World generation and structure-template randomization | A new one per lock. |
| A structure template without randomization | The captured lock's credential, so its keys fit every placement; each placement still gets its own pin order and its own item. |
| Carry On moving a locked block | Unchanged. |
| `/locks ensure` creating a lock | A new one. |
| Pairing a key | The source's. |

## Older saves and keys

- Every legacy lock and key keeps working exactly as before. Nothing is re-rolled when you update.
- Two old locks that happen to share a number are still opened by each other's keys. Old saves do not record which key was
  made for which lock, so this cannot be undone safely and Locks does not try.
- Locks saved before 1.8.2 that were stored with an item lacking a credential (an old placement-order issue) get the
  lock's credential back on the item when they load, so removing them later gives back a lock that matches its keys.
- Keys made by `/give` without a credential used to pick up a random one when they sat in an inventory, which made them a
  key for nothing. From 1.8.2 they stay unpaired ("Unpaired" in the tooltip) and open nothing. To make a working key, craft
  a Key Blank with the lock (or with a paired key). Keys that already picked up a random credential keep it.
- Network protocol 7 (the NeoForge protocol line, independent of Forge's): client and server must both run 1.8.2.

## Damaged or unusual data

- **A lock or key with a damaged credential** (a 1.20.1 `Id` or `Credential` tag of the wrong type or shape, which the
  item components can never hold) shows "Damaged credential" in its tooltip, opens nothing, cannot be placed or paired, and
  is never given a made-up credential. The damaged tag stays where it is in the item's custom data. A key with no
  credential at all is simply unpaired.
- **A saved lock record that cannot be read** (a damaged or missing credential, an item that no longer exists, impossible
  bounds) is kept in its chunk exactly as it was, but is not enforced. The server log names it, and `/locks info` on any
  block of that chunk says how many such records the chunk holds. It is never deleted or given a new credential.
- **Key ring contents that are not valid** (left by older versions or other tools: a nested ring, a blank, an unpaired key,
  a key past the ring's nine slots, and from 1.20.1 saves two keys claiming the same slot or a slot number out of range)
  are never used as keys. They are set aside at the next change to the ring or when its owner opens it (the
  `locks:key_ring_quarantine` component, at most 64 entries), and opening the ring hands every set-aside item back to the
  owner (into the inventory, or dropped at their feet when it is full), once. 1.20.1 entries for items that no longer exist stay stored in the
  ring's custom data untouched until a server that knows the item again hands them back. Stack sizes larger than an item
  can have are reduced to its maximum.
- **Two saved copies of one lock that disagree** (a lock spanning two chunks, saved by an older build, which recorded no
  revision): the copy loaded first stays in use, the other chunk is pointed at it, and the disagreement is logged once
  with the record number. Nothing is merged or re-rolled. From 1.8.2 on, such a lock is also saved once per dimension,
  and a chunk's copy replaces that saved copy only when it is newer and the lock is not already in use.
