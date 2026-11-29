package com.example.client.follow;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;

/**
 * จำและค้นหาตำแหน่งของคนที่กำลังตาม แม้จะหลุดระยะมองเห็นหรืออยู่อีกมิติ
 * บอททำงานเฉพาะโลกที่เครื่องนี้เป็นเจ้าของ (Singleplayer / เปิด LAN เอง) จึงถามเซิร์ฟเวอร์ในเครื่องได้
 */
public final class LeaderTracker {
	public record Report(UUID id, ResourceKey<Level> dimension, BlockPos position) {
	}

	/** จุดที่เห็นล่าสุดแยกตามมิติ: ใช้หาพอร์ทัลที่เป้าหมายเดินเข้าไป */
	private final Map<ResourceKey<Level>, BlockPos> lastSeen = new HashMap<>();
	private UUID id;
	private volatile Report report;
	/** เพิ่มทุกครั้งที่เปลี่ยนเป้าหมาย เพื่อทิ้งคำตอบเก่าที่เซิร์ฟเวอร์ส่งมาช้า */
	private volatile int generation;

	public void reset() {
		generation++;
		id = null;
		report = null;
		lastSeen.clear();
	}

	/** เห็นเป้าหมายด้วยตา (ข้อมูลฝั่ง client) */
	public void seen(Entity leader) {
		id = leader.getUUID();
		lastSeen.put(leader.level().dimension(), leader.blockPosition().immutable());
	}

	/** ตัวที่กำลังตามอยู่ (null = ยังไม่เจอ) */
	public UUID id() {
		return id;
	}

	public BlockPos lastSeen(ResourceKey<Level> dimension) {
		return lastSeen.get(dimension);
	}

	/** รายงานล่าสุดจากเซิร์ฟเวอร์ (null = หาไม่เจอ เช่น ออกจากเกมหรืออยู่ในพื้นที่ที่ไม่ได้โหลด) */
	public Report report() {
		Report current = report;
		if (current != null) {
			id = current.id();
			lastSeen.put(current.dimension(), current.position());
		}
		return current;
	}

	/** ขอตำแหน่งใหม่ ทำงานบนเธรดเซิร์ฟเวอร์แล้วเก็บผลไว้ให้ tick ถัดๆ ไปอ่าน */
	public void request(Minecraft client, String query) {
		MinecraftServer server = client.getSingleplayerServer();
		if (server == null || client.player == null) return;
		UUID wanted = id;
		UUID self = client.player.getUUID();
		int asked = generation;
		server.execute(() -> {
			Entity found = wanted == null ? null : byId(server, wanted);
			// ตัวเดิมหายไปจากโลกแล้ว (ตาย/ออกจากเกม): หาตัวใหม่ที่ตรงกับคำสั่ง
			if (found == null || !found.isAlive()) found = search(server, query, self);
			if (asked != generation) return;
			report = found == null || !found.isAlive() ? null
					: new Report(found.getUUID(), found.level().dimension(), found.blockPosition().immutable());
		});
	}

	private static Entity byId(MinecraftServer server, UUID id) {
		ServerPlayer player = server.getPlayerList().getPlayer(id);
		if (player != null) return player;
		for (ServerLevel level : server.getAllLevels()) {
			Entity entity = level.getEntity(id);
			if (entity != null) return entity;
		}
		return null;
	}

	private static Entity search(MinecraftServer server, String query, UUID self) {
		ServerPlayer me = server.getPlayerList().getPlayer(self);
		List<FollowTargets.Candidate> candidates = new ArrayList<>();
		List<Entity> entities = new ArrayList<>();
		for (ServerLevel level : server.getAllLevels()) {
			for (Entity entity : level.getAllEntities()) {
				if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.getUUID().equals(self)) continue;
				double distance = me != null && me.level() == level ? me.distanceTo(living) : 1.0E9;
				candidates.add(new FollowTargets.Candidate(entities.size(),
						living instanceof ServerPlayer other ? other.getScoreboardName() : null,
						living.getCustomName() == null ? null : living.getCustomName().getString(),
						BuiltInRegistries.ENTITY_TYPE.getKey(living.getType()).getPath(), distance));
				entities.add(living);
			}
		}
		FollowTargets.Candidate chosen = FollowTargets.choose(query, candidates);
		return chosen == null ? null : entities.get(chosen.id());
	}
}
