package com.talhanation.recruits;

import com.talhanation.recruits.client.gui.overlay.ClaimOverlayManager;
import com.talhanation.recruits.client.events.CommandCategoryManager;
import com.talhanation.recruits.client.events.KeyEvents;
import com.talhanation.recruits.client.events.ClientPlayerEvents;
import com.talhanation.recruits.client.gui.commandscreen.CombatCategory;
import com.talhanation.recruits.client.gui.commandscreen.MovementCategory;
import com.talhanation.recruits.client.gui.commandscreen.OtherCategory;
import com.talhanation.recruits.commands.PatrolSpawnCommand;
import com.talhanation.recruits.commands.RecruitsAdminCommands;
import com.talhanation.recruits.config.RecruitsClientConfig;
import com.talhanation.recruits.config.RecruitsServerConfig;
import com.talhanation.recruits.init.*;
import com.talhanation.recruits.network.*;
import de.maxhenkel.corelib.CommonRegistry;
import de.maxhenkel.corelib.net.Message;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import com.mojang.datafixers.util.Pair;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.*;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.simple.SimpleChannel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.Map;
import java.util.UUID;

@Mod(Main.MOD_ID)
public class Main {
    public static final String MOD_ID = "recruits";
    public static SimpleChannel SIMPLE_CHANNEL;
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);
    public static boolean isMusketModLoaded;
    public static boolean isSmallShipsLoaded;
    public static boolean isSmallShipsCompatible;
    public static boolean isSiegeWeaponsLoaded;
    public static boolean isSiegeWeaponsCompatible;
    public static boolean isEpicKnightsLoaded;
    public static boolean isCorpseLoaded;
    public static boolean isRPGZLoaded;

    public Main() {
        final IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();

        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, RecruitsServerConfig.SERVER);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, RecruitsClientConfig.CLIENT);
        RecruitsClientConfig.loadConfig(RecruitsClientConfig.CLIENT, FMLPaths.CONFIGDIR.get().resolve("recruits-client.toml"));

        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> {
                    FMLJavaModLoadingContext.get().getModEventBus().addListener(Main.this::clientSetup);
                    FMLJavaModLoadingContext.get().getModEventBus().addListener(ModShortcuts::registerBindings);
                }
        );

        modEventBus.addListener(this::setup);
        ModBlocks.BLOCKS.register(modEventBus);
        ModPois.POIS.register(modEventBus);
        ModProfessions.PROFESSIONS.register(modEventBus);
        ModScreens.MENU_TYPES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModEntityTypes.ENTITY_TYPES.register(modEventBus);

        FMLJavaModLoadingContext.get().getModEventBus().addListener(this::addCreativeTabs);

        //ModSounds.SOUNDS.register(modEventBus);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        PatrolSpawnCommand.register(event.getDispatcher());
        RecruitsAdminCommands.register(event.getDispatcher());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void setup(final FMLCommonSetupEvent event) {
        MinecraftForge.EVENT_BUS.register(new RecruitEvents());
        MinecraftForge.EVENT_BUS.register(new VillagerEvents());
        MinecraftForge.EVENT_BUS.register(new PillagerEvents());
        MinecraftForge.EVENT_BUS.register(new CommandEvents());
        MinecraftForge.EVENT_BUS.register(new DebugEvents());
        MinecraftForge.EVENT_BUS.register(new FactionEvents());
        MinecraftForge.EVENT_BUS.register(new DamageEvent());
        MinecraftForge.EVENT_BUS.register(new UpdateChecker());
        MinecraftForge.EVENT_BUS.register(new ClaimEvents());
        MinecraftForge.EVENT_BUS.register(this);

        // Drop legacy TICKING entity chunk tickets when a level loads.
        // AbstractChunkLoaderEntity now always forces chunks with ticking=false: Forge grants a
        // level-31 ENTITY_TICKING ticket either way, so leaders and their armies keep ticking,
        // and the flag only adds random block ticks + hostile mob spawning with no player around
        // (which derailed night marches into endless combat). Tickets written by earlier builds
        // are persisted in <world>/data/chunks.dat and re-applied on every boot, and nothing else
        // can ever release them because we no longer register any ticking ticket to match.
        // NON-ticking entity tickets are deliberately kept: they are what lets an interrupted
        // march resume after a server restart.
        event.enqueueWork(() -> ForgeChunkManager.setForcedChunkLoadingCallback(MOD_ID, (level, ticketHelper) -> {
            int removed = 0;
            for (Map.Entry<UUID, Pair<LongSet, LongSet>> entry : ticketHelper.getEntityTickets().entrySet()) {
                // getSecond() == the fully-ticking set. The map is unmodifiable and does not
                // reflect removals, so removing while iterating it is safe (Forge javadoc).
                for (long chunk : entry.getValue().getSecond()) {
                    ticketHelper.removeTicket(entry.getKey(), chunk, true);
                    removed++;
                }
            }
            if (removed > 0) {
                LOGGER.info("Released {} legacy ticking chunk ticket(s) in {}", removed, level.dimension().location());
            }
        }));

        SIMPLE_CHANNEL = CommonRegistry.registerChannel(Main.MOD_ID, "default");

        Class[] messages = {
                MessageAggro.class,
                MessageAggroGui.class,
                MessageAssassinate.class,
                MessageAssassinCount.class,
                MessageAssassinGui.class,
                MessageMountEntity.class,
                MessageMountEntityGui.class,
                MessageClearTargetGui.class,
                MessageCommandScreen.class,
                MessageDisband.class,
                MessageMovement.class,
                MessageFollowGui.class,
                MessageGroup.class,
                MessageListen.class,
                MessageRecruitGui.class,
                MessageHireGui.class,
                MessageHire.class,
                MessageProtectEntity.class,
                MessageDismount.class,
                MessageDismountGui.class,
                MessageUpkeepPos.class,
                MessageStrategicFire.class,
                MessageShields.class,
                MessageDebugGui.class,
                MessageUpkeepEntity.class,
                MessageClearTarget.class,
                MessageCreateTeam.class,
                MessageOpenTeamEditScreen.class,
                MessageLeaveTeam.class,
                MessageTeamMainScreen.class,
                MessageOpenTeamInspectionScreen.class,
                MessageOpenTeamListScreen.class,
                MessageAddPlayerToTeam.class,
                MessageOpenTeamAddPlayerScreen.class,
                MessageAddRecruitToTeam.class,
                MessageSendJoinRequestTeam.class,
                MessageRemoveFromTeam.class,
                MessageOpenDisbandScreen.class,
                MessageAssignRecruitToPlayer.class,
                MessageWriteSpawnEgg.class,
                MessageBackToMountEntity.class,
                MessageDisbandGroup.class,
                MessageAssignGroupToPlayer.class,
                MessagePromoteRecruit.class,
                MessageOpenPromoteScreen.class,
                MessageOpenSpecialScreen.class,
                MessageSendMessenger.class,
                MessagePatrolLeaderSetWaitTime.class,
                MessageToClientUpdateLeaderScreen.class,
                MessagePatrolLeaderAddWayPoint.class,
                MessagePatrolLeaderRemoveWayPoint.class,
                MessagePatrolLeaderSetPatrolState.class,
                MessagePatrolLeaderSetCycle.class,
                MessagePatrolLeaderSetInfoMode.class,
                MessageAssignGroupToCompanion.class,
                MessagePatrolLeaderSetPatrollingSpeed.class,
                MessageToClientUpdateHireState.class,
                MessageRemoveAssignedGroupFromCompanion.class,
                MessageAnswerMessenger.class,
                MessageToClientOpenMessengerAnswerScreen.class,
                MessageClearUpkeepGui.class,
                MessageApplyNoGroup.class,
                MessageToClientUpdateGroups.class,
                MessagePatrolLeaderSetRoute.class,
                MessagePatrolLeaderSetEnemyAction.class,
                MessageSetLeaderGroup.class,
                MessageTransferRoute.class,
                MessageToClientReceiveRoute.class,
                MessageFormationFollowMovement.class,
                MessageRest.class,
                MessageRangedFire.class,
                MessageSaveFormationFollowMovement.class,
                MessageClearUpkeep.class,
                MessageToClientUpdateFactions.class,
                MessageToClientUpdateOnlinePlayers.class,
                MessageChangeDiplomacyStatus.class,
                MessageToClientSetToast.class,
                MessageToClientUpdateDiplomacyList.class,
                MessageSaveTeamSettings.class,
                MessageToClientSetDiplomaticToast.class,
                MessageScoutTask.class,
                MessageToClientOpenTakeOverScreen.class,
                MessageToClientUpdateClaims.class,
                MessageUpdateClaim.class,
                MessageDoPayment.class,
                MessageToClientUpdateClaim.class,
                MessageToClientUpdateOwnFaction.class,
                MessageDeleteClaim.class,
                MessageToClientOpenNobleTradeScreen.class,
                MessageHireFromNobleVillager.class,
                MessageAttack.class,
                MessageToClientUpdateUnitInfo.class,
                MessageUpdateGroup.class,
                MessageMergeGroup.class,
                MessageSplitGroup.class,
                MessageAssignNearbyRecruitsInGroup.class,
                MessageTeleportPlayer.class,
                MessageSendTreaty.class,
                MessageAnswerTreaty.class,
                MessageToClientOpenTreatyAnswerScreen.class,
                MessageToClientUpdateTreaties.class,
                MessageFaceCommand.class,
                MessageSetTargetPrio.class,
                MessageAddEmbargo.class,
                MessageRemoveEmbargo.class,
                MessageToClientUpdateEmbargoes.class,
                MessageAddEmbargoFaction.class,
                MessageToClientWorldMapIdentity.class,
                MessageDebugScreen.class,
                MessageToClientUpdateMessengerScreen.class
        };


        for (int i = 0; i < messages.length; i++){
            registerMessage(SIMPLE_CHANNEL, i, messages[i]);
        }


        isMusketModLoaded = ModList.get().isLoaded("musketmod");//MusketMod
        isSmallShipsLoaded = ModList.get().isLoaded("smallships");//small ships
        isSiegeWeaponsLoaded = ModList.get().isLoaded("siegeweapons");//siege weapons
        isRPGZLoaded = ModList.get().isLoaded("rpgz");//rpgz mod
        isCorpseLoaded = ModList.get().isLoaded("corpse");//corpse mod
        isEpicKnightsLoaded = ModList.get().isLoaded("magistuarmory");//epic knights mod

        isSmallShipsCompatible = false;
        if(isSmallShipsLoaded){
            String smallshipsversion = ModList.get().getModFileById("smallships").versionString();
            isSmallShipsCompatible = isVersionAtLeast(smallshipsversion, "2.0.0-b1.4");
        }

        isSiegeWeaponsCompatible = false;
        if(isSiegeWeaponsLoaded){
            String siegeweaponsVersion = ModList.get().getModFileById("siegeweapons").versionString();
            isSiegeWeaponsCompatible = isVersionAtLeast(siegeweaponsVersion, "0.2.5");
        }
    }

    /**
     * Replacement for corelib's {@link CommonRegistry#registerMessage} that also marks the
     * packet as handled on the context. Without this, Forge's {@code NetworkHooks.onCustomPayload}
     * returns {@code false} and the vanilla client logs
     * {@code "Unknown custom packet identifier: recruits:default"} even though the message
     * handler did run. See corelib 1.0.0 for 1.20.1.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T extends Message> void registerMessage(SimpleChannel channel, int index, Class<T> messageClass) {
        channel.messageBuilder(messageClass, index)
                .encoder((msg, buf) -> msg.toBytes(buf))
                .decoder(buf -> {
                    try {
                        T msg = messageClass.getDeclaredConstructor().newInstance();
                        msg.fromBytes(buf);
                        return msg;
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException("Failed to instantiate " + messageClass.getName(), e);
                    }
                })
                .consumerNetworkThread((msg, ctxSupplier) -> {
                    NetworkEvent.Context ctx = ctxSupplier.get();
                    if (msg.getExecutingSide() == Dist.CLIENT) {
                        ctx.enqueueWork(() -> msg.executeClientSide(ctx));
                    } else if (msg.getExecutingSide() == Dist.DEDICATED_SERVER) {
                        ctx.enqueueWork(() -> msg.executeServerSide(ctx));
                    }
                    ctx.setPacketHandled(true);
                    return true;
                })
                .add();
    }

    @SubscribeEvent
    @OnlyIn(Dist.CLIENT)
    public void clientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(ModScreens::registerMenus);
        MinecraftForge.EVENT_BUS.register(new KeyEvents());
        MinecraftForge.EVENT_BUS.register(new ClientPlayerEvents());
        MinecraftForge.EVENT_BUS.register(new ClaimOverlayManager());

        CommandCategoryManager.register(new MovementCategory(), -2);
        CommandCategoryManager.register(new CombatCategory(), -3);
        CommandCategoryManager.register(new OtherCategory(), -1);
    }

    private void addCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreativeModeTabs.SPAWN_EGGS)) {
            event.accept(ModItems.BOWMAN_SPAWN_EGG.get());
            event.accept(ModItems.RECRUIT_SHIELD_SPAWN_EGG.get());
            event.accept(ModItems.RECRUIT_SPAWN_EGG.get());
            event.accept(ModItems.NOMAD_SPAWN_EGG.get());
            event.accept(ModItems.HORSEMAN_SPAWN_EGG.get());
            event.accept(ModItems.CROSSBOWMAN_SPAWN_EGG.get());
            event.accept(ModItems.VILLAGER_NOBLE_SPAWN_EGG.get());
            event.accept(ModItems.ROCKETEER_SPAWN_EGG.get());
            event.accept(ModItems.MORTARMAN_SPAWN_EGG.get());
            event.accept(ModItems.SABOTEUR_SPAWN_EGG.get());
        }

        if (event.getTabKey().equals(CreativeModeTabs.COMBAT)) {
            event.accept(ModItems.BACKTAB.get());
            event.accept(ModItems.ROCK.get());
            event.accept(ModItems.ROCKET_ITEM.get());
            event.accept(ModItems.MORTAR_ROUND.get());
        }

        if (event.getTabKey().equals(CreativeModeTabs.FUNCTIONAL_BLOCKS)){
            event.accept(ModBlocks.RECRUIT_BLOCK.get());
            event.accept(ModBlocks.BOWMAN_BLOCK.get());
            event.accept(ModBlocks.RECRUIT_SHIELD_BLOCK.get());
            event.accept(ModBlocks.CROSSBOWMAN_BLOCK.get());
            event.accept(ModBlocks.HORSEMAN_BLOCK.get());
            event.accept(ModBlocks.NOMAD_BLOCK.get());
        }
    }

    public static boolean isVersionAtLeast(String installedVersion, String minVersion) {
        String[] installed = installedVersion.split("[.\\-]", -1);
        String[] minimum  = minVersion.split("[.\\-]", -1);

        int len = Math.max(installed.length, minimum.length);
        for (int i = 0; i < len; i++) {
            String a = i < installed.length ? installed[i] : "0";
            String b = i < minimum.length  ? minimum[i]   : "0";

            int cmp;
            try {
                cmp = Integer.compare(Integer.parseInt(a), Integer.parseInt(b));
            } catch (NumberFormatException e) {
                cmp = a.compareTo(b);
            }

            if (cmp != 0) return cmp > 0;
        }
        return true;
    }
}
