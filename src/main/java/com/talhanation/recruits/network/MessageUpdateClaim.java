package com.talhanation.recruits.network;

import com.talhanation.recruits.ClaimEvents;
import com.talhanation.recruits.client.ClientManager;
import com.talhanation.recruits.config.RecruitsServerConfig;
import com.talhanation.recruits.world.RecruitsClaim;
import de.maxhenkel.corelib.net.Message;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.network.NetworkEvent;


public class MessageUpdateClaim implements Message<MessageUpdateClaim> {

    private CompoundTag claimNBT;

    public MessageUpdateClaim(){

    }

    public MessageUpdateClaim(RecruitsClaim claim) {
        this.claimNBT = claim.toNBT();
    }

    public Dist getExecutingSide() {
        return Dist.DEDICATED_SERVER;
    }

    public void executeServerSide(NetworkEvent.Context context){
        if(!RecruitsServerConfig.AllowClaiming.get()) return;
        if(context.getSender().level().dimension() != Level.OVERWORLD) return;

        ServerPlayer sender = context.getSender();
        if (sender == null) return;

        RecruitsClaim updatedClaim = RecruitsClaim.fromNBT(this.claimNBT);
        if (updatedClaim == null) return;

        // The claim must belong to the sender's own faction — without this a crafted packet could
        // create or overwrite a claim for any faction (client controls the whole claim NBT).
        if (sender.getTeam() == null || !sender.getTeam().getName().equals(updatedClaim.getOwnerFactionStringID())) return;

        // And it must not overwrite chunks already owned by a different faction: addOrUpdateClaim
        // blindly put()s every claimed chunk, so without this guard an "update" could steal territory.
        for (ChunkPos pos : updatedClaim.getClaimedChunks()) {
            RecruitsClaim existing = ClaimEvents.recruitsClaimManager.getClaim(pos);
            if (existing != null && !existing.getOwnerFactionStringID().equals(updatedClaim.getOwnerFactionStringID())) return;
        }

        ClaimEvents.recruitsClaimManager.addOrUpdateClaim(sender.serverLevel(), updatedClaim);
    }
    public MessageUpdateClaim fromBytes(FriendlyByteBuf buf) {
        this.claimNBT = buf.readNbt();
        return this;
    }

    public void toBytes(FriendlyByteBuf buf) {
        buf.writeNbt(claimNBT);
    }
}
