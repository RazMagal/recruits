---
name: recruits-networking
description: Add or change a client/server packet in Recruits (SimpleChannel messages). Use when a GUI action must reach the server, when state must be pushed to the client, or when the log shows "Unknown custom packet identifier: recruits:default".
---

# Networking in Recruits

All ~100 packets go over one `SimpleChannel` (`Main.SIMPLE_CHANNEL`, channel
`recruits:default`), declared in `Main.setup()`.

## The rule

**Never register a message with corelib's `CommonRegistry.registerMessage`.**
Use the local helper `Main.registerMessage(SimpleChannel, int, Class)`.

corelib 1.0.0 for 1.20.1 enqueues the handler but never calls
`ctx.setPacketHandled(true)`. Forge's `NetworkHooks.onCustomPayload` then returns
`false`, and vanilla logs `Unknown custom packet identifier: recruits:default` for
*every* packet — the handler still runs, so the symptom is log spam plus a
misleading "packet is broken" impression. The local helper builds the message with
Forge's native `messageBuilder(...).consumerNetworkThread(...)` and sets the flag
(see the javadoc on the method in `Main.java`).

## Adding a message

1. Create `network/MessageXxx.java` implementing corelib's `Message`:
   a **public no-arg constructor** (the decoder instantiates it reflectively),
   `toBytes`/`fromBytes`, `getExecutingSide()` returning `Dist.CLIENT` or
   `Dist.DEDICATED_SERVER`, and `executeClientSide`/`executeServerSide`.
2. Append `MessageXxx.class` to the `messages[]` array in `Main.setup()`. The loop
   registers each entry with its array index as the packet id — **append at the end;
   inserting or reordering renumbers every later packet** and breaks compatibility
   with any client/server built from other sources.
3. Send it with `Main.SIMPLE_CHANNEL.sendToServer(new MessageXxx(...))` or
   `Main.SIMPLE_CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), msg)`.

## Things to check when a GUI "doesn't do anything"

- The handler body runs on the network thread only long enough to `enqueueWork`;
  world/entity mutation happens on the main thread. Do not touch level state
  directly in `fromBytes`.
- `executeServerSide` gets the sending player from `ctx.getSender()` — it is null on
  the client side, so guard.
- Screens under `client/` may only *send*; anything authoritative lives server-side
  and must be echoed back with its own message, or the client will show stale data
  until the next sync.
- Entity state that the client renders (state, follow, target/mount ids, morale,
  hunger, xp) is **synced entity data** on `AbstractRecruitEntity`, not packets —
  add to the synced data there instead of inventing a packet.
