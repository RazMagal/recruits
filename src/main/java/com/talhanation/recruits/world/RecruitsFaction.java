package com.talhanation.recruits.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;


public class RecruitsFaction {
    public String stringID;
    public String teamDisplayName;
    public UUID teamLeaderID;
    public String teamLeaderName;
    public CompoundTag banner;
    public List<String> joinRequests = new ArrayList<>();
    public List<RecruitsPlayerInfo> members = new ArrayList<>();
    public int players;
    public int npcs;
    public byte unitColor;
    public int teamColor;
    public int maxPlayers;
    public int maxNPCs;
    public int maxNPCsPerPlayer = -1;
    private int biome = -1;
    private boolean isNpcFaction = false;
    @Nullable
    private BlockPos villageCenter;
    private long createdAtTick = 0;
    private long leaderDeadTick = 0;
    private long lastExpansionTick = 0;
    private long lastDiplomacyTick = 0;
    private long lastRecruitTick = 0;
    private long lastOffensiveTick = 0;
    private int militaryStrength = 0;
    private SettlementData settlementData = new SettlementData();
    /** Commander leading this faction's one in-flight offensive, if any. */
    @Nullable private java.util.UUID activeOffensiveCommander;
    private long offensiveStartTick = 0;

    public RecruitsFaction(String stringID, String teamLeaderName, CompoundTag banner) {
        this.stringID = stringID;
        this.teamDisplayName = stringID;
        this.teamLeaderName = teamLeaderName;
        this.banner = banner;
    }

    public RecruitsFaction() {

    }

    public CompoundTag getBanner() {
        return banner;
    }

    public UUID getTeamLeaderUUID() {
        return teamLeaderID;
    }

    public String getStringID() {
        return stringID;
    }

    public String getTeamDisplayName() {
        return teamDisplayName;
    }

    public String getTeamLeaderName()  {
        return teamLeaderName;
    }

    public void setStringID(String stringID) {
        this.stringID = stringID;
    }

    public void setTeamDisplayName(String teamDisplayName) {
        this.teamDisplayName = teamDisplayName;
    }

    public void setTeamLeaderID(UUID uuid) {
        teamLeaderID = uuid;
    }

    public void setTeamLeaderName(String leaderName) {
        teamLeaderName = leaderName;
    }

    public void setBanner(CompoundTag nbt) {
        banner = nbt;
    }

    public void setPlayers(int players) {
        this.players = players;
    }

    public void setNPCs(int npcs) {
        this.npcs = npcs;
    }

    public void setMaxPlayers(int max) {
        this.maxPlayers = max;
    }

    public void setMaxNPCs(int max) {
        this.maxNPCs = max;
    }

    public boolean addPlayerAsJoinRequest(String player) {
        if (!joinRequests.contains(player)){
            joinRequests.add(player);
            return true;
        }
        return false;
    }

    public void removeJoinRequest(String player) {
        joinRequests.remove(player);
    }

    public List<String> getJoinRequests() {
        return joinRequests;
    }

    public void addMember(UUID uuid, String name) {
        if (members.stream().noneMatch(m -> m.getUUID().equals(uuid))) {
            members.add(new RecruitsPlayerInfo(uuid, name));
        }
    }

    public void removeMember(String name) {
        members.removeIf(m -> m.getName().equalsIgnoreCase(name));
    }

    public List<RecruitsPlayerInfo> getMembers() {
        return members;
    }

    public int getNPCs() {
        return npcs;
    }

    public int getPlayers() {
        return players;
    }

    public byte getUnitColor() {
        return unitColor;
    }

    public int  getMaxNPCsPerPlayer() {
        return maxNPCsPerPlayer;
    }

    public int getTeamColor() {
        return teamColor;
    }

    public int getMaxNPCs() {
        return maxNPCs;
    }

    public int getMaxPlayers() {
        return maxPlayers;
    }

    public void addNPCs(int x) {
        npcs += x;
        if (npcs < 0) npcs = 0;
    }

    public void addPlayer(int x) {
        players += x;
        if (players < 0) players = 0;
    }

    public void setUnitColor(byte unitColor) {
        this.unitColor = unitColor;
    }

    public void setTeamColor(int color) {
        this.teamColor = color;
    }

    public void setMaxNPCsPerPlayer(int maxNPCsPerPlayer) {
        this.maxNPCsPerPlayer = maxNPCsPerPlayer;
    }

    public boolean isNpcFaction() {
        return isNpcFaction;
    }

    public void setNpcFaction(boolean npcFaction) {
        this.isNpcFaction = npcFaction;
    }

    @Nullable
    public BlockPos getVillageCenter() {
        return villageCenter;
    }

    public void setVillageCenter(@Nullable BlockPos villageCenter) {
        this.villageCenter = villageCenter;
    }

    public long getCreatedAtTick() {
        return createdAtTick;
    }

    public void setCreatedAtTick(long createdAtTick) {
        this.createdAtTick = createdAtTick;
    }

    public long getLeaderDeadTick() {
        return leaderDeadTick;
    }

    public void setLeaderDeadTick(long leaderDeadTick) {
        this.leaderDeadTick = leaderDeadTick;
    }

    public long getLastExpansionTick() { return lastExpansionTick; }
    public void setLastExpansionTick(long tick) { this.lastExpansionTick = tick; }

    public long getLastDiplomacyTick() { return lastDiplomacyTick; }
    public void setLastDiplomacyTick(long tick) { this.lastDiplomacyTick = tick; }

    public long getLastRecruitTick() { return lastRecruitTick; }
    public void setLastRecruitTick(long tick) { this.lastRecruitTick = tick; }

    public long getLastOffensiveTick() { return lastOffensiveTick; }
    public void setLastOffensiveTick(long tick) { this.lastOffensiveTick = tick; }

    public int getMilitaryStrength() { return militaryStrength; }
    public void setMilitaryStrength(int militaryStrength) { this.militaryStrength = militaryStrength; }

    public SettlementData getSettlementData() { return settlementData; }
    public void setSettlementData(SettlementData data) { this.settlementData = data; }

    @Nullable
    public java.util.UUID getActiveOffensiveCommander() { return activeOffensiveCommander; }

    public long getOffensiveStartTick() { return offensiveStartTick; }

    public void setActiveOffensive(java.util.UUID commander, long startTick) {
        this.activeOffensiveCommander = commander;
        this.offensiveStartTick = startTick;
    }

    public void clearActiveOffensive() {
        this.activeOffensiveCommander = null;
        this.offensiveStartTick = 0;
    }

    @Override
    public String toString() {
        return this.getStringID();
    }

    public boolean equalsFaction(RecruitsFaction faction){
        if(faction == null) return false;
        return this.getStringID().equals(faction.getStringID());
    }

    public CompoundTag toNBT() {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("teamName", this.stringID);
        nbt.putString("teamDisplayName", this.teamDisplayName);
        nbt.putUUID("teamLeaderID", this.teamLeaderID);
        nbt.putString("teamLeaderName", this.teamLeaderName);
        nbt.put("banner", this.banner);

        ListTag joinRequestsTag = new ListTag();
        for (String request : joinRequests) {
            joinRequestsTag.add(StringTag.valueOf(request));
        }
        nbt.put("joinRequests", joinRequestsTag);

        ListTag membersTag = new ListTag();
        for (RecruitsPlayerInfo member : members) {
            membersTag.add(member.toNBT());
        }
        nbt.put("members", membersTag);

        nbt.putInt("players", this.players);
        nbt.putInt("npcs", this.npcs);
        nbt.putInt("maxPlayers", this.maxPlayers);
        nbt.putInt("maxNpcs", this.maxNPCs);
        nbt.putByte("unitColor", this.unitColor);
        nbt.putInt("teamColor", this.teamColor);
        nbt.putInt("biome", this.biome);
        nbt.putInt("maxNPCsPerPlayer", this.maxNPCsPerPlayer);
        nbt.putBoolean("isNpcFaction", this.isNpcFaction);
        if (villageCenter != null) nbt.putLong("villageCenter", villageCenter.asLong());
        nbt.putLong("createdAtTick", this.createdAtTick);
        nbt.putLong("leaderDeadTick", this.leaderDeadTick);
        nbt.putLong("lastExpansionTick", this.lastExpansionTick);
        nbt.putLong("lastDiplomacyTick", this.lastDiplomacyTick);
        nbt.putLong("lastRecruitTick", this.lastRecruitTick);
        nbt.putLong("lastOffensiveTick", this.lastOffensiveTick);
        nbt.putInt("militaryStrength", this.militaryStrength);
        nbt.put("settlementData", this.settlementData.toNBT());
        if (activeOffensiveCommander != null) {
            nbt.putUUID("activeOffensiveCommander", this.activeOffensiveCommander);
            nbt.putLong("offensiveStartTick", this.offensiveStartTick);
        }

        return nbt;
    }

    public static RecruitsFaction fromNBT(CompoundTag nbt) {
        if(nbt == null || nbt.isEmpty()) {
            return null;
        }
        RecruitsFaction team = new RecruitsFaction();
        team.setStringID(nbt.getString("teamName"));
        if(nbt.getString("teamDisplayName").isEmpty()){
            team.setTeamDisplayName(team.getStringID());
        }
        else
            team.setTeamDisplayName(nbt.getString("teamDisplayName"));

        team.setTeamLeaderID(nbt.getUUID("teamLeaderID"));
        team.setTeamLeaderName(nbt.getString("teamLeaderName"));
        team.setBanner(nbt.getCompound("banner"));

        ListTag joinRequestsTag = nbt.getList("joinRequests", 8);
        for (int i = 0; i < joinRequestsTag.size(); i++) {
            team.addPlayerAsJoinRequest(joinRequestsTag.getString(i));
        }

        ListTag membersTag = nbt.getList("members", 10);
        for (int i = 0; i < membersTag.size(); i++) {
            RecruitsPlayerInfo member = RecruitsPlayerInfo.getFromNBT(membersTag.getCompound(i));
            if (member != null) {
                team.members.add(member);
            }
        }

        team.setPlayers(nbt.getInt("players"));
        team.setNPCs(nbt.getInt("npcs"));
        team.setMaxPlayers(nbt.getInt("maxPlayers"));
        team.setMaxNPCs(nbt.getInt("maxNpcs"));
        team.setUnitColor(nbt.getByte("unitColor"));
        team.setTeamColor(nbt.getInt("teamColor"));
        team.biome = nbt.getInt("biome");
        team.setMaxNPCsPerPlayer(nbt.getInt("maxNPCsPerPlayer"));
        team.isNpcFaction = nbt.getBoolean("isNpcFaction");
        if (nbt.contains("villageCenter")) team.villageCenter = BlockPos.of(nbt.getLong("villageCenter"));
        team.createdAtTick = nbt.getLong("createdAtTick");
        team.leaderDeadTick = nbt.getLong("leaderDeadTick");
        team.lastExpansionTick = nbt.getLong("lastExpansionTick");
        team.lastDiplomacyTick = nbt.getLong("lastDiplomacyTick");
        team.lastRecruitTick = nbt.getLong("lastRecruitTick");
        team.lastOffensiveTick = nbt.getLong("lastOffensiveTick");
        team.militaryStrength = nbt.getInt("militaryStrength");
        if (nbt.contains("settlementData")) {
            team.settlementData = SettlementData.fromNBT(nbt.getCompound("settlementData"));
        }
        if (nbt.hasUUID("activeOffensiveCommander")) {
            team.activeOffensiveCommander = nbt.getUUID("activeOffensiveCommander");
            team.offensiveStartTick = nbt.getLong("offensiveStartTick");
        }
        return team;
    }

    public static CompoundTag toNBT(List<RecruitsFaction> list) {
        CompoundTag nbt = new CompoundTag();
        ListTag teamList = new ListTag();

        for (RecruitsFaction team : list) {
            teamList.add(team.toNBT());
        }

        nbt.put("Teams", teamList);
        return nbt;
    }

    public static List<RecruitsFaction> getListFromNBT(CompoundTag nbt) {
        List<RecruitsFaction> list = new ArrayList<>();
        ListTag teamList = nbt.getList("Teams", 10);

        for (int i = 0; i < teamList.size(); i++) {
            CompoundTag teamTag = teamList.getCompound(i);
            list.add(RecruitsFaction.fromNBT(teamTag));
        }

        return list;
    }

    public boolean canAddNPC() {
        if(getMaxNPCs() == 0) return true;
        else return getMaxNPCs() > getNPCs();
    }

    public boolean canAddPlayer() {
        if(getMaxPlayers() == 0) return true;
        else return getMaxPlayers() > getPlayers();
    }

    public enum PlayerRank {
        NONE,
        LEADER,
        CAPTAIN,
        COMMANDER,
    }
}
