package com.talhanation.recruits.entities;
import com.talhanation.recruits.Main;
import com.talhanation.recruits.config.RecruitsServerConfig;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.world.ForgeChunkManager;
import org.jetbrains.annotations.NotNull;

import java.util.*;

public abstract class AbstractChunkLoaderEntity extends BowmanEntity {
    private Optional<RecruitsChunk> loadedChunk = Optional.empty();
    private int loadedRadius = 1;
    /**
     * Forge fires our LoadingValidationCallback (Main.setup) BEFORE it reinstates persisted
     * tickets, so anything the callback drops is gone for good. loadedChunk/loadedRadius come
     * back from NBT regardless, so without a forced first pass a loader that never changes
     * chunk — an idle leader, a scout holding position — would take the early return in
     * updateChunkLoading and silently force nothing at all for the rest of the session.
     */
    private boolean forcedChunksResynced = false;

    public AbstractChunkLoaderEntity(EntityType<? extends AbstractChunkLoaderEntity> entityType, Level world) {
        super(entityType, world);
    }

    ///////////////////////////////////TICK/////////////////////////////////////////

    public void tick() {
        super.tick();
        if(shouldLoadChunk()) updateChunkLoading();
    }

    public boolean shouldLoadChunk(){
        return true;
    }

    /**
     * Radius (in chunks) of the force-loaded square around this entity. Leaders widen it
     * while marching an army so the whole column keeps entity-ticking, not just the 3x3
     * around the leader (a 15-30 man formation is 15-25 blocks deep; the GUARANTEED ticking
     * margin of a radius-r window is only 16*r blocks — the leader may sit on a chunk edge —
     * so with r=1 the rear ranks froze, unloaded and were dropped from the army).
     */
    protected int getChunkLoadRadius() {
        return 1;
    }

    public void updateChunkLoading(){
        if (this.getCommandSenderWorld().isClientSide() || !RecruitsServerConfig.RecruitsChunkLoading.get()) return;
        // die() has already released everything; re-forcing through the ~20-tick death
        // animation would only churn (and remove() releases it again straight after).
        if (this.isDeadOrDying()) return;

        RecruitsChunk currentChunk = new RecruitsChunk(this.chunkPosition().x, this.chunkPosition().z);
        int radius = this.getChunkLoadRadius();
        boolean resync = !forcedChunksResynced;

        // RecruitsChunk has proper equals/hashCode now; without them this comparison was
        // always false and every leader un-forced and re-forced all its chunks EVERY TICK
        // (each re-add is a blocking full chunk load on the server thread).
        if (!resync && loadedChunk.isPresent() && currentChunk.equals(loadedChunk.get()) && radius == loadedRadius) return;

        Set<RecruitsChunk> want = getSetOfChunks(currentChunk, radius);
        Set<RecruitsChunk> have = loadedChunk.isPresent() ? getSetOfChunks(loadedChunk.get(), loadedRadius) : new HashSet<>();

        for (RecruitsChunk chunk : have) {
            if (!want.contains(chunk)) this.setForceChunk(chunk, false);
        }
        for (RecruitsChunk chunk : want) {
            // On the resync pass force everything: re-adding an already-forced chunk is a
            // no-op in Forge, but skipping it after the callback dropped the ticket is not.
            if (resync || !have.contains(chunk)) this.setForceChunk(chunk, true);
        }
        loadedChunk = Optional.of(currentChunk);
        loadedRadius = radius;
        forcedChunksResynced = true;
    }

    ////////////////////////////////////DATA////////////////////////////////////

    public void addAdditionalSaveData(CompoundTag nbt) {
        super.addAdditionalSaveData(nbt);
        if(loadedChunk.isPresent()) {
            nbt.putInt("chunkX", loadedChunk.get().x);
            nbt.putInt("chunkZ", loadedChunk.get().z);
            nbt.putInt("chunkRadius", loadedRadius);
        }
    }

    public void readAdditionalSaveData(CompoundTag nbt) {
        super.readAdditionalSaveData(nbt);
        if (nbt.contains("chunkX")) {
            int x = nbt.getInt("chunkX");
            int z = nbt.getInt("chunkZ");
            loadedChunk = Optional.of(new RecruitsChunk(x, z));
            loadedRadius = nbt.contains("chunkRadius") ? nbt.getInt("chunkRadius") : 1;
        }
    }

    ////////////////////////////////////GET////////////////////////////////////

    private Set<RecruitsChunk> getSetOfChunks(RecruitsChunk chunk, int radius){
        Set<RecruitsChunk> set = new HashSet<>();

        for(int i = -radius; i <= radius; i++){
            for (int k = -radius; k <= radius; k++){
                set.add(new RecruitsChunk(chunk.x + i, chunk.z + k));
            }
        }
        return set;
    }

    ////////////////////////////////////SET////////////////////////////////////

    private void setForceChunk(RecruitsChunk chunk, boolean add) {
        // ticking=false. Forge grants a level-31 (ENTITY_TICKING) ticket either way, so
        // entities inside the forced chunks tick regardless; the flag only adds random
        // block ticks and HOSTILE MOB SPAWNING with no player nearby — which made night
        // marches flip into endless State.ATTACKING against spawned mobs. The freeze bug
        // was never this flag: it was the too-small window + the churn fixed above.
        ForgeChunkManager.forceChunk((ServerLevel) this.getCommandSenderWorld(), Main.MOD_ID, this, chunk.x, chunk.z, add, false);
    }

    private void releaseAllChunks() {
        loadedChunk.ifPresent(chunk -> this.getSetOfChunks(chunk, loadedRadius).forEach(c -> this.setForceChunk(c, false)));
        loadedChunk = Optional.empty();
    }

    /**
     * Release tickets on ANY destroying removal (death, /kill, discard), not just die().
     * discard() used to leak the tickets forever — they are persisted in data/chunks.dat
     * and re-applied on every boot. Deliberately NOT released on UNLOADED_*: that
     * persistence is what lets a march resume after a server restart.
     */
    @Override
    public void remove(net.minecraft.world.entity.Entity.RemovalReason reason) {
        if (!this.getCommandSenderWorld().isClientSide() && reason.shouldDestroy()) releaseAllChunks();
        super.remove(reason);
    }

    public void die(DamageSource dmg) {
        super.die(dmg);
        if(!this.getCommandSenderWorld().isClientSide) releaseAllChunks();
    }

    public static class RecruitsChunk {
        int x;
        int z;

        public RecruitsChunk(ChunkPos chunkPosition){
            this(chunkPosition.x, chunkPosition.z);
        }

        public RecruitsChunk(int x, int z){
            this.x = x;
            this.z = z;
        }

        public boolean isSame(RecruitsChunk otherChunk){
            if(otherChunk != null) return this.x == otherChunk.x && this.z == otherChunk.z;
            else return false;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof RecruitsChunk other && other.x == this.x && other.z == this.z;
        }

        @Override
        public int hashCode() {
            return 31 * x + z;
        }

        public RecruitsChunk getNextChunk(Direction direction) {
            RecruitsChunk recruitsChunk = null;
            switch (direction){
                case NORTH -> recruitsChunk = new RecruitsChunk(this.x, this.z - 1);
                case EAST -> recruitsChunk = new RecruitsChunk(this.x + 1, this.z);
                case SOUTH -> recruitsChunk = new RecruitsChunk(this.x, this.z + 1);
                case WEST -> recruitsChunk = new RecruitsChunk(this.x - 1, this.z);

                default -> {}
            }

            return recruitsChunk;
        }

        public static List<RecruitsChunk> getSurroundingChunks(@NotNull AbstractChunkLoaderEntity.RecruitsChunk currentChunk){
            List<RecruitsChunk> list = new ArrayList<>();

            for(int i = -1; i <= 1; i++){
                for(int k = -1; k <= 1; k++){
                    RecruitsChunk newChunk = new RecruitsChunk(currentChunk.x + i, currentChunk.z + k);
                    list.add(newChunk);
                }
            }
            return list;
        }

        public static List<RecruitsChunk> getChunksToUnload(List<RecruitsChunk> currentChunks, List<RecruitsChunk> prevChunks) {
            List<RecruitsChunk> list = new ArrayList<>();

            for(RecruitsChunk prevChunk : prevChunks){
                for(RecruitsChunk currentChunk : currentChunks) {
                    if(!currentChunk.isSame(prevChunk)) list.add(prevChunk);
                }
            }
            return list;
        }
    }
}