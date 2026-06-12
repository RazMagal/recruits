package com.talhanation.recruits.network;

import com.talhanation.recruits.ClaimEvents;
import com.talhanation.recruits.world.RecruitsClaim;
import de.maxhenkel.corelib.net.Message;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.network.NetworkEvent;


public class MessageDeleteClaim implements Message<MessageDeleteClaim> {

    private CompoundTag claimNBT;

    public MessageDeleteClaim(){

    }

    public MessageDeleteClaim(RecruitsClaim claim) {
        this.claimNBT = claim.toNBT();
    }

    public Dist getExecutingSide() {
        return Dist.DEDICATED_SERVER;
    }

    public void executeServerSide(NetworkEvent.Context context){
        ServerPlayer sender = context.getSender();
        if (sender == null) return;

        RecruitsClaim incoming = RecruitsClaim.fromNBT(this.claimNBT);
        if (incoming == null) return;

        // Resolve the authoritative claim by UUID — never trust the client's NBT copy for
        // ownership. Without this, any client could craft a packet (claim UUIDs are broadcast to
        // everyone) and delete ANY faction's claim.
        RecruitsClaim claim = null;
        for (RecruitsClaim c : ClaimEvents.recruitsClaimManager.getAllClaims()) {
            if (c.getUUID().equals(incoming.getUUID())) { claim = c; break; }
        }
        if (claim == null) return;

        // Only a member of the owning faction may delete its claim.
        if (sender.getTeam() == null || !sender.getTeam().getName().equals(claim.getOwnerFactionStringID())) return;

        ClaimEvents.recruitsClaimManager.removeClaim(claim);
        ClaimEvents.recruitsClaimManager.broadcastClaimsToAll(sender.serverLevel());
    }
    public MessageDeleteClaim fromBytes(FriendlyByteBuf buf) {
        this.claimNBT = buf.readNbt();
        return this;
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeNbt(claimNBT);
    }
}
