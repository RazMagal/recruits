package com.talhanation.recruits;

import com.talhanation.recruits.config.RecruitsServerConfig;
import net.minecraft.network.chat.Component;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.VillagerNobleEntity;
import com.talhanation.recruits.network.MessageToClientWorldMapIdentity;
import com.talhanation.recruits.util.ClaimUtil;
import com.talhanation.recruits.world.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DaylightDetectorBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class ClaimEvents {

    public static MinecraftServer server;
    public static RecruitsClaimManager recruitsClaimManager;

    // Provocation tracking: npcFactionID → playerFactionID → score
    private static final Map<String, Map<String, Integer>> provocationScores = new ConcurrentHashMap<>();

    // Unaffiliated trespasser tracking: playerUUID → (claimFactionID → firstSeenTick)
    private static final Map<UUID, Map<String, Long>> trespasserFirstSeen = new ConcurrentHashMap<>();

    // Players marked hostile by NPC factions: factionID → set of hostile player UUIDs
    private static final Map<String, Set<UUID>> hostilePlayers = new ConcurrentHashMap<>();

    public static void incrementProvocation(String npcFactionId, String playerFactionId, int amount) {
        provocationScores.computeIfAbsent(npcFactionId, k -> new ConcurrentHashMap<>())
                .merge(playerFactionId, amount, Integer::sum);
    }

    public static boolean isPlayerHostileToFaction(UUID playerUUID, String factionId) {
        Set<UUID> hostiles = hostilePlayers.get(factionId);
        return hostiles != null && hostiles.contains(playerUUID);
    }

    public static int siegeCounter;

    public static int detectionCounter;

    private static final int SIEGE_TICK_INTERVAL = 100;

    private static final int DETECTION_TICK_INTERVAL = 300;

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        server = event.getServer();
        ServerLevel level = server.overworld();

        recruitsClaimManager = new RecruitsClaimManager();
        recruitsClaimManager.load(level);
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        recruitsClaimManager.save(server.overworld());
    }

    @SubscribeEvent
    public void onWorldSave(LevelEvent.Save event){
        recruitsClaimManager.save(server.overworld());
    }

    @SubscribeEvent
    public void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event){
        if(event.getEntity().getCommandSenderWorld().isClientSide()) return;

        if(event.getEntity() instanceof ServerPlayer player){
            ServerLevel overworld = player.getServer().overworld();
            Main.SIMPLE_CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                    new MessageToClientWorldMapIdentity(RecruitsWorldSaveData.get(overworld).getWorldId()));
            recruitsClaimManager.sendClaimsTo(player);
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event){
        // ServerTickEvent fires twice per tick (START and END). Counting both made the siege
        // damage tick and the siege detection scan run at twice their configured rate, so a
        // claim was conquered in half of SiegeClaimsConquerTime.
        if(event.phase != TickEvent.Phase.END) return;
        if(event.getServer().overworld().isClientSide()) return;

        siegeCounter++;
        detectionCounter++;

        ServerLevel level = server.overworld();

        if(siegeCounter >= SIEGE_TICK_INTERVAL){
            siegeCounter = 0;
            tickActiveSieges(level);
        }

        if(detectionCounter >= DETECTION_TICK_INTERVAL){
            detectionCounter = 0;
            tickDetection(level);
        }
    }


    private void tickActiveSieges(ServerLevel level){
        // Kopie, da wir während der Iteration entfernen können
        List<RecruitsClaim> sieges = new ArrayList<>(recruitsClaimManager.getActiveSieges());

        for(RecruitsClaim claim : sieges){
            if(claim == null || claim.getOwnerFaction() == null) continue;

            List<LivingEntity> entities = ClaimUtil.getLivingEntitiesInClaim(level, claim, LivingEntity::isAlive);
            List<LivingEntity> attackers = new ArrayList<>();
            List<LivingEntity> defenders = new ArrayList<>();

            classifyEntities(entities, claim, attackers, defenders);

            int attackerSize = attackers.size();
            int defenderSize = defenders.size();

            if(attackerSize < RecruitsServerConfig.SiegeClaimsRecruitsAmount.get()){
                Main.LOGGER.info("Siege on '{}' ABORTED — attackers dropped to {} (< {}).",
                        claim.getName(), attackerSize, RecruitsServerConfig.SiegeClaimsRecruitsAmount.get());
                // Siege aborts: notify the parties that were besieging BEFORE clearing them.
                // (setUnderSiege(false) -> notifyAttackersSiegeFailed reads the still-populated list.)
                claim.setUnderSiege(false, level);
                claim.resetHealth();
                claim.setSiegeSpeedPercent(0f);
                claim.attackingParties.clear();
                claim.defendingParties.clear();
                recruitsClaimManager.removeActiveSiege(claim);
                recruitsClaimManager.broadcastClaimUpdateToAll(level, claim);
                siegeOverVillagers(level, claim);
                continue;
            }

            // Siege continues: rebuild parties from who is currently present (clears stale entries
            // and orders attackers by present unit count, so get(0) is the dominant attacker).
            updateParties(claim, attackers, defenders);

            Main.LOGGER.info("Siege on '{}' ({}): {} attackers vs {} defenders, health {}/{}",
                    claim.getName(), claim.getOwnerFactionStringID(), attackerSize, defenderSize,
                    claim.getHealth(), claim.getMaxHealth());

            // Siege-Speed prozentual berechnen basierend auf Ratio
            float speedPercent = calculateSiegeSpeedPercent(attackerSize, defenderSize);
            claim.setSiegeSpeedPercent(speedPercent);

            int baseDamage = 3;

            // SiegeEvent.Tick feuern – cancelable, Addons können Damage überschreiben
            com.talhanation.recruits.SiegeEvent.Tick tickEvent = new com.talhanation.recruits.SiegeEvent.Tick(claim, level, attackerSize, defenderSize, baseDamage);
            MinecraftForge.EVENT_BUS.post(tickEvent);

            if(!tickEvent.isCanceled()){
                claim.setHealth(claim.getHealth() - tickEvent.getDamage());
            }

            if(claim.getHealth() <= 0){
                claim.setSiegeSpeedPercent(0f);
                claim.setSiegeSuccess(level);
                Main.LOGGER.info("Siege on '{}' SUCCEEDED — claim conquered by '{}'.",
                        claim.getName(), claim.getOwnerFactionStringID());
                recruitsClaimManager.removeActiveSiege(claim);
                recruitsClaimManager.broadcastClaimUpdateToAll(level, claim);
                siegeOverVillagers(level, claim);
                continue;
            }

            // Broadcast an Spieler im Claim
            List<ServerPlayer> players = attackers.stream().filter(e -> e instanceof ServerPlayer).map(e -> (ServerPlayer) e).toList();
            recruitsClaimManager.broadcastClaimUpdateTo(claim, players);
            players = defenders.stream().filter(e -> e instanceof ServerPlayer).map(e -> (ServerPlayer) e).toList();
            recruitsClaimManager.broadcastClaimUpdateTo(claim, players);
        }
    }


    private void tickDetection(ServerLevel level){
        for(RecruitsClaim claim : recruitsClaimManager.getAllClaims()){
            if(claim == null || claim.getOwnerFaction() == null) continue;
            if(claim.isAdmin) continue;

            // Aktive Sieges werden bereits im Siege-Tick behandelt
            if(recruitsClaimManager.isActiveSiege(claim)) continue;

            // Scan claim chunks + extended range from watchtower detection bonus
            int detectionBonus = 0;
            RecruitsFaction ownerFactionRef = FactionEvents.recruitsFactionManager.getFactionByStringID(claim.getOwnerFactionStringID());
            if (ownerFactionRef != null && ownerFactionRef.getSettlementData() != null) {
                detectionBonus = ownerFactionRef.getSettlementData().getTotalDetectionBonus();
            }
            List<LivingEntity> entities = ClaimUtil.getLivingEntitiesInClaim(level, claim, LivingEntity::isAlive, detectionBonus);
            List<LivingEntity> attackers = new ArrayList<>();
            List<LivingEntity> defenders = new ArrayList<>();

            for(LivingEntity livingEntity : entities){
                takeOverVillager(level, claim, livingEntity);

                // Unaffiliated player territorial defense
                if (livingEntity instanceof ServerPlayer serverPlayer && serverPlayer.getTeam() == null
                        && RecruitsServerConfig.NpcHostileToUnaffiliated.get()) {
                    RecruitsFaction claimFaction = FactionEvents.recruitsFactionManager.getFactionByStringID(claim.getOwnerFactionStringID());
                    if (claimFaction != null && claimFaction.isNpcFaction()) {
                        handleUnaffiliatedTrespasser(level, serverPlayer, claim);
                    }
                }

            }

            // The villager take-over and the trespasser warning above deliberately work on the
            // full detection range (that is what the watchtowers buy you). The siege START
            // threshold must NOT: it has to count exactly what tickActiveSieges() counts, i.e.
            // entities standing IN the claim. Counting the widened list here let an army parked
            // outside a towered town start a siege that the next active-siege tick aborted — a
            // start/abort loop every DETECTION_TICK_INTERVAL.
            List<LivingEntity> inClaim = detectionBonus > 0 ? ClaimUtil.filterInClaim(claim, entities) : entities;
            classifyEntities(inClaim, claim, attackers, defenders);

            int attackerSize = attackers.size();

            if(attackerSize >= RecruitsServerConfig.SiegeClaimsRecruitsAmount.get()){
                if (RecruitsServerConfig.SiegeRequiresOwnerOnline.get()) {
                    RecruitsPlayerInfo ownerInfo = claim.getPlayerInfo();
                    if (ownerInfo != null) {
                        ServerPlayer onlineOwner = server.getPlayerList().getPlayer(ownerInfo.getUUID());
                        if (onlineOwner == null) {

                            Component msg = Component.translatable(
                                    "chat.recruits.text.siegeBlockedOwnerOffline",
                                    claim.getName(),
                                    ownerInfo.getName()
                            ).withStyle(net.minecraft.ChatFormatting.RED);
                            for (LivingEntity attacker : attackers) {
                                if (attacker instanceof ServerPlayer sp) sp.sendSystemMessage(msg);
                            }
                            continue;
                        }
                    }
                }
                // (2) Build parties from who is present RIGHT NOW, immediately before the siege
                // starts, so the bossbar/overlay is correct on the very first entry. Doing this
                // only here (instead of every tick for every claim) also avoids the stale buildup
                // that previously let a passing third faction end up as attackingParties.get(0).
                updateParties(claim, attackers, defenders);

                claim.setUnderSiege(true, level);
                recruitsClaimManager.addActiveSiege(claim);
                Main.LOGGER.info("Siege STARTED on '{}' ({}) by {} attackers.",
                        claim.getName(), claim.getOwnerFactionStringID(), attackerSize);
                recruitsClaimManager.broadcastClaimUpdateToAll(level, claim);
                sendVillagersHome(level, claim);
            }
        }

        // Provocation threshold check → declare war
        if (RecruitsServerConfig.NpcProvocationEnabled.get()) {
            checkProvocationThresholds(server.overworld());
        }
    }

    private void classifyEntities(List<LivingEntity> entities, RecruitsClaim claim, List<LivingEntity> attackers, List<LivingEntity> defenders){
        for(LivingEntity livingEntity : entities){
            if(!livingEntity.isAlive() || livingEntity.getTeam() == null) continue;

            String teamName = livingEntity.getTeam().getName();
            RecruitsFaction recruitsFaction = FactionEvents.recruitsFactionManager.getFactionByStringID(teamName);

            if(recruitsFaction == null) continue;

            RecruitsDiplomacyManager.DiplomacyStatus relation = FactionEvents.recruitsDiplomacyManager.getRelation(teamName, claim.getOwnerFactionStringID());

            if (recruitsFaction.getStringID().equals(claim.getOwnerFactionStringID()) || relation == RecruitsDiplomacyManager.DiplomacyStatus.ALLY) {
                defenders.add(livingEntity);
            }

            else if (!recruitsFaction.getStringID().equals(claim.getOwnerFactionStringID()) && relation == RecruitsDiplomacyManager.DiplomacyStatus.ENEMY){
                attackers.add(livingEntity);
            }
        }
    }

    /**
     * Rebuilds the attacking/defending party lists for the claim from the entities that are
     * CURRENTLY inside it.
     *
     * <p>Behaviour:
     * <ul>
     *   <li>Both lists are cleared first, so factions that merely passed through earlier (or a
     *       previous siege left behind) can no longer linger as stale entries.</li>
     *   <li>The MAIN attacker ({@code attackingParties.get(0)} - what the bossbar shows and what
     *       conquers on success) is <b>stable</b>: the faction that holds it keeps it as long as it
     *       is still present and still at/above the siege threshold. A faction that joins later
     *       with more units does NOT take over the siege ("no siege stealing").</li>
     *   <li>The main attacker only changes when the current holder drops below the threshold (or
     *       leaves): then the strongest faction that is itself at/above the threshold takes over;
     *       if none qualifies, the strongest present attacker is used.</li>
     *   <li>Remaining attacker factions are listed after the main one, ordered by present unit
     *       count (for the secondary banner row).</li>
     * </ul>
     */
    private void updateParties(RecruitsClaim claim, List<LivingEntity> attackers, List<LivingEntity> defenders){
        int threshold = RecruitsServerConfig.SiegeClaimsRecruitsAmount.get();

        // remember who was the main attacker BEFORE we clear, so we can keep them if still valid
        String previousMainId = (claim.attackingParties != null && !claim.attackingParties.isEmpty()
                && claim.attackingParties.get(0) != null)
                ? claim.attackingParties.get(0).getStringID()
                : null;

        claim.attackingParties.clear();
        claim.defendingParties.clear();

        // defenders: presence is enough, order is irrelevant for them
        for(LivingEntity livingEntity : defenders){
            if(livingEntity.getTeam() == null) continue;
            RecruitsFaction recruitsFaction = FactionEvents.recruitsFactionManager.getFactionByStringID(livingEntity.getTeam().getName());
            if(recruitsFaction == null) continue;
            if(!claim.getOwnerFaction().equalsFaction(recruitsFaction)) claim.addParty(claim.defendingParties, recruitsFaction);
        }

        // count present units per attacking faction (keyed by stringID; RecruitsFaction has no
        // equals/hashCode so the object itself is not a safe map key)
        java.util.Map<String, Integer> attackerCounts = new java.util.LinkedHashMap<>();
        java.util.Map<String, RecruitsFaction> attackerFactions = new java.util.LinkedHashMap<>();
        for(LivingEntity livingEntity : attackers){
            if(livingEntity.getTeam() == null) continue;
            RecruitsFaction recruitsFaction = FactionEvents.recruitsFactionManager.getFactionByStringID(livingEntity.getTeam().getName());
            if(recruitsFaction == null) continue;
            String id = recruitsFaction.getStringID();
            attackerCounts.merge(id, 1, Integer::sum);
            attackerFactions.putIfAbsent(id, recruitsFaction);
        }

        if(attackerCounts.isEmpty()) return;

        // factions ordered by present unit count, strongest first
        List<String> orderedIds = attackerCounts.entrySet().stream()
                .sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(java.util.Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toList());

        // decide the main attacker (strict anti-steal interpretation)
        String mainId;
        boolean previousStillPresent = previousMainId != null && attackerCounts.containsKey(previousMainId);

        if(previousStillPresent && attackerCounts.get(previousMainId) >= threshold){
            // holder still present AND still above threshold -> keep it (no stealing)
            mainId = previousMainId;
        } else {
            // holder dropped below threshold or is gone. The title only moves to a faction that is
            // ITSELF at/above the threshold ("...only if faction B is above the threshold at that
            // time"). If no one qualifies:
            //   - keep the previous holder if it is at least still present (it merely shrank), so a
            //     weaker late-joiner can't steal a siege just because the initiator thinned out;
            //   - only if the previous holder is entirely gone do we fall back to the strongest
            //     present attacker (otherwise there would be no main attacker at all).
            String strongestAboveThreshold = orderedIds.stream()
                    .filter(id -> attackerCounts.get(id) >= threshold)
                    .findFirst()
                    .orElse(null);

            if(strongestAboveThreshold != null){
                mainId = strongestAboveThreshold;
            } else if(previousStillPresent){
                mainId = previousMainId;
            } else {
                mainId = orderedIds.get(0);
            }
        }

        // add main attacker first, then the rest in strength order
        claim.addParty(claim.attackingParties, attackerFactions.get(mainId));
        for(String id : orderedIds){
            if(id.equals(mainId)) continue;
            claim.addParty(claim.attackingParties, attackerFactions.get(id));
        }
    }

    public static float calculateSiegeSpeedPercent(int attackerCount, int defenderCount) {
        if (attackerCount <= 0) return 0f;
        if (defenderCount <= 0) return 2.0f; // Keine Verteidiger = maximaler Speed
        return (float) attackerCount / (float) defenderCount;
    }

    public static void onRelationChanged(ServerLevel level, String factionA, String factionB) {
        if (level == null || recruitsClaimManager == null) return;

        ServerLevel claimLevel = (server != null) ? server.overworld() : level;

        ClaimEvents instance = new ClaimEvents();

        for (RecruitsClaim claim : recruitsClaimManager.getAllClaims()) {
            if (claim == null || claim.getOwnerFaction() == null) continue;

            String owner = claim.getOwnerFactionStringID();

            boolean ownerAffected = owner.equals(factionA) || owner.equals(factionB);
            boolean participantAffected = involvesFaction(claim, factionA) || involvesFaction(claim, factionB);
            if (!ownerAffected && !participantAffected) continue;

            List<LivingEntity> entities = ClaimUtil.getLivingEntitiesInClaim(claimLevel, claim, LivingEntity::isAlive);
            List<LivingEntity> attackers = new ArrayList<>();
            List<LivingEntity> defenders = new ArrayList<>();

            instance.classifyEntities(entities, claim, attackers, defenders);
            instance.updateParties(claim, attackers, defenders);

            recruitsClaimManager.broadcastClaimUpdateToAll(claimLevel, claim);
        }
    }

    private static boolean involvesFaction(RecruitsClaim claim, String factionId) {
        if (factionId == null) return false;
        for (RecruitsFaction f : claim.attackingParties) {
            if (f != null && factionId.equals(f.getStringID())) return true;
        }
        for (RecruitsFaction f : claim.defendingParties) {
            if (f != null && factionId.equals(f.getStringID())) return true;
        }
        return false;
    }

    private void takeOverVillager(ServerLevel level, RecruitsClaim claim, LivingEntity livingEntity) {
        if(!(livingEntity instanceof Villager || livingEntity instanceof VillagerNobleEntity)) return;
        if(!livingEntity.isAlive()) return;

        String teamName = claim.getOwnerFaction().getStringID();
        PlayerTeam team = level.getScoreboard().getPlayerTeam(teamName);
        if(team == null) return;

        if(livingEntity.getTeam() == null || !livingEntity.getTeam().getName().equals(team.getName())) level.getScoreboard().addPlayerToTeam(livingEntity.getStringUUID(), team);

        if(livingEntity instanceof VillagerNobleEntity noble){
            noble.updateTeam();
        }
    }

    public static List<AbstractRecruitEntity> getRecruitsOfTeamInRange(Level level, Player attackingPlayer, double radius, String teamId) {

        return level.getEntitiesOfClass(AbstractRecruitEntity.class, attackingPlayer.getBoundingBox().inflate(radius)).stream()
                .filter(recruit -> recruit.isAlive() && recruit.getTeam() != null && teamId.equals(recruit.getTeam().getName()))
                .toList();
    }
    @SubscribeEvent
    public void onBlockBreakEvent(BlockEvent.BreakEvent event) {
        if(event.getLevel().isClientSide()) return;

        ChunkAccess access = server.overworld().getChunk(event.getPos());
        RecruitsClaim claim = recruitsClaimManager.getClaim(access.getPos());
        Player player = event.getPlayer();

        if(player.isCreative() && player.hasPermissions(2)){
            return;
        }

        if(claim == null) {
            if(RecruitsServerConfig.BlockPlacingBreakingOnlyWhenClaimed.get()){
                event.setCanceled(true);
            }
            return;
        }
        if(!claim.isBlockBreakingAllowed()){
            boolean isInTeam = player.getTeam() != null && player.getTeam().getName().equals(claim.getOwnerFactionStringID());
            if(!isInTeam) event.setCanceled(true);
        }

        // Provocation: player from different faction breaks block in NPC claim
        if (claim != null && RecruitsServerConfig.NpcProvocationEnabled.get()) {
            RecruitsFaction ownerFaction = FactionEvents.recruitsFactionManager.getFactionByStringID(claim.getOwnerFactionStringID());
            if (ownerFaction != null && ownerFaction.isNpcFaction()
                    && player.getTeam() != null && !player.getTeam().getName().equals(claim.getOwnerFactionStringID())) {
                incrementProvocation(claim.getOwnerFactionStringID(), player.getTeam().getName(), 5);
            }
        }

    }

    @SubscribeEvent
    public void onBlockPlaceEvent(BlockEvent.EntityPlaceEvent event) {
        if(event.getLevel().isClientSide()) return;

        ChunkAccess access = server.overworld().getChunk(event.getPos());
        RecruitsClaim claim = recruitsClaimManager.getClaim(access.getPos());
        Entity entity = event.getEntity();

        if(entity instanceof Player player && player.isCreative() && player.hasPermissions(2)){
            return;
        }

        if(claim == null) {
            if(RecruitsServerConfig.BlockPlacingBreakingOnlyWhenClaimed.get()){
                event.setCanceled(true);
            }
            return;
        }
        if(!claim.isBlockPlacementAllowed()){
            boolean isInTeam = entity instanceof LivingEntity livingEntity && livingEntity.getTeam() != null && livingEntity.getTeam().getName().equals(claim.getOwnerFactionStringID());
            if(!isInTeam) event.setCanceled(true);
        }
    }
    @SubscribeEvent
    public void onExplosion(ExplosionEvent event) {
        if(event.getLevel().isClientSide()) return;
        Vec3 vec = event.getExplosion().getPosition();
        BlockPos pos = new BlockPos((int) vec.x, (int) vec.y, (int) vec.z);
        ChunkAccess access = server.overworld().getChunk(pos);
        RecruitsClaim claim = recruitsClaimManager.getClaim(access.getPos());

        Entity entity = event.getExplosion().getDirectSourceEntity();
        if(entity instanceof Player player && player.isCreative() && player.hasPermissions(2)){
            return;
        }

        if(claim != null && RecruitsServerConfig.ExplosionProtectionInClaims.get()){
            event.setCanceled(true);
        }
    }
    @SubscribeEvent
    public void onBucketInteract(FillBucketEvent event) {
        if(event.getLevel().isClientSide()) return;
        if(event.getTarget() == null) return;

        Vec3 vec = event.getTarget().getLocation();
        BlockPos pos = new BlockPos((int) vec.x, (int) vec.y, (int) vec.z);

        ChunkAccess access = server.overworld().getChunk(pos);
        RecruitsClaim claim = recruitsClaimManager.getClaim(access.getPos());
        if(claim == null) return;

        Player player = event.getEntity();

        if(player.isCreative() && player.hasPermissions(2)){
            return;
        }

        boolean isInTeam = player.getTeam() != null && player.getTeam().getName().equals(claim.getOwnerFactionStringID());
        if(!isInTeam) event.setCanceled(true);
    }

    @SubscribeEvent
    public void onBlockInteract(PlayerInteractEvent.RightClickBlock event) {
        if(event.getLevel().isClientSide()) return;
        ChunkAccess access = server.overworld().getChunk(event.getPos());
        RecruitsClaim claim = recruitsClaimManager.getClaim(access.getPos());
        if(claim == null) return;

        BlockPos pos = event.getHitVec().getBlockPos();
        Player player = event.getEntity();

        if(player.isCreative() && player.hasPermissions(2)){
            return;
        }

        if(claim.isBlockInteractionAllowed()) return;

        BlockState selectedBlock = player.getCommandSenderWorld().getBlockState(pos);
        BlockEntity blockEntity = player.getCommandSenderWorld().getBlockEntity(pos);

        if (selectedBlock.is(BlockTags.BUTTONS)
                || selectedBlock.is(BlockTags.DOORS)
                || selectedBlock.is(BlockTags.WOODEN_TRAPDOORS)
                || selectedBlock.is(BlockTags.WOODEN_BUTTONS)
                || selectedBlock.is(BlockTags.WOODEN_DOORS)
                || selectedBlock.is(BlockTags.SHULKER_BOXES)
                || selectedBlock.is(BlockTags.FENCE_GATES)
                || selectedBlock.is(BlockTags.ANVIL)
                || (selectedBlock.getBlock() instanceof LeverBlock)
                || (selectedBlock.getBlock() instanceof DiodeBlock)
                || (selectedBlock.getBlock() instanceof DaylightDetectorBlock)
                || (blockEntity instanceof Container)
        )
        {
            {
                boolean isInTeam = player.getTeam() != null && player.getTeam().getName().equals(claim.getOwnerFactionStringID());
                if(!isInTeam) event.setCanceled(true);
            }
        }
    }

    private void checkProvocationThresholds(ServerLevel level) {
        int threshold = RecruitsServerConfig.NpcProvocationThreshold.get();
        Iterator<Map.Entry<String, Map<String, Integer>>> it = provocationScores.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Map<String, Integer>> entry = it.next();
            String npcFactionId = entry.getKey();
            Map<String, Integer> targets = entry.getValue();

            Iterator<Map.Entry<String, Integer>> targetIt = targets.entrySet().iterator();
            while (targetIt.hasNext()) {
                Map.Entry<String, Integer> targetEntry = targetIt.next();
                if (targetEntry.getValue() >= threshold) {
                    String playerFactionId = targetEntry.getKey();
                    FactionEvents.recruitsDiplomacyManager.setRelation(
                            npcFactionId, playerFactionId,
                            RecruitsDiplomacyManager.DiplomacyStatus.ENEMY, level, true
                    );
                    Main.LOGGER.info("NPC Faction '{}' declared war on '{}' due to provocation!",
                            npcFactionId, playerFactionId);
                    targetIt.remove();
                }
            }
            if (targets.isEmpty()) it.remove();
        }
    }

    private void handleUnaffiliatedTrespasser(ServerLevel level, ServerPlayer player, RecruitsClaim claim) {
        String factionId = claim.getOwnerFactionStringID();
        long currentTick = level.getGameTime();

        Map<String, Long> playerSeen = trespasserFirstSeen.computeIfAbsent(player.getUUID(), k -> new HashMap<>());
        Long firstSeen = playerSeen.get(factionId);

        if (firstSeen == null) {
            // First detection — warn the player
            playerSeen.put(factionId, currentTick);
            RecruitsFaction faction = FactionEvents.recruitsFactionManager.getFactionByStringID(factionId);
            String factionName = faction != null ? faction.getTeamDisplayName() : factionId;
            player.sendSystemMessage(
                    Component.literal("[Warning] ").withStyle(net.minecraft.ChatFormatting.GOLD)
                            .append(Component.literal("You are trespassing on " + factionName + "'s territory. Leave or face consequences.")
                                    .withStyle(net.minecraft.ChatFormatting.YELLOW))
            );
        } else if (currentTick - firstSeen >= RecruitsServerConfig.NpcUnaffiliatedWarningTicks.get()) {
            // Grace period expired — mark player as hostile
            hostilePlayers.computeIfAbsent(factionId, k -> ConcurrentHashMap.newKeySet()).add(player.getUUID());
        }
    }

    public static void sendVillagersHome(ServerLevel level, RecruitsClaim claim) {
        List<LivingEntity> list = ClaimUtil.getLivingEntitiesInClaim(level, claim, livingEntity -> livingEntity instanceof Villager);

        for (LivingEntity living : list) {
            if(living instanceof Villager villager){
                Brain<?> brain = villager.getBrain();
                brain.setActiveActivityIfPossible(Activity.HIDE);
                brain.setMemory(MemoryModuleType.IS_PANICKING, true);
                brain.setMemory(MemoryModuleType.HEARD_BELL_TIME, level.getGameTime());
            }
        }
    }

    public static void siegeOverVillagers(ServerLevel level, RecruitsClaim claim) {
        List<LivingEntity> list = ClaimUtil.getLivingEntitiesInClaim(level, claim, livingEntity -> livingEntity instanceof Villager);

        for (LivingEntity living : list) {
            if(living instanceof Villager villager){
                Brain<?> brain = villager.getBrain();
                brain.setActiveActivityIfPossible(Activity.MEET);
                brain.eraseMemory(MemoryModuleType.IS_PANICKING);
                brain.eraseMemory(MemoryModuleType.HEARD_BELL_TIME);
            }
        }
    }
}