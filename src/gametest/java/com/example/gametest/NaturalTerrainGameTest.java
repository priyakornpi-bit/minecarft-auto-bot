package com.example.gametest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * เดินตามบนโลกที่เกมสร้างเอง (เนิน น้ำ ป่า ถ้ำจริง): ผู้เล่นอีกคนย้ายไปทีละช่วง บอทต้องไปถึงทุกช่วงโดยไม่ตาย
 * รันเมื่อไม่กำหนด AUTOBOT_SCENARIO หรือกำหนดเป็น natural_terrain, เปลี่ยนโลกได้ด้วย AUTOBOT_SEED
 */
public class NaturalTerrainGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("autobot-gametest");
	private static final int LEG = 100;
	/** ช่วงละไม่เกิน 3 นาที (บางช่วงต้องขุด/ต่อบล็อกขึ้นหน้าผาสูงหลายสิบบล็อก) */
	private static final int LEG_TICKS = 3600;

	@Override
	public void runTest(ClientGameTestContext context) {
		String only = System.getenv().getOrDefault("AUTOBOT_SCENARIO", "");
		if (!only.isEmpty() && !Arrays.asList(only.split(",")).contains("natural_terrain")) return;
		String seed = System.getenv().getOrDefault("AUTOBOT_SEED", "autobot");
		FollowSurvivalGameTest.muteSound(context);
		List<String> failures = new ArrayList<>();
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false)
				.adjustSettings(settings -> settings.setSeed(seed)).create()) {
			world.getConnection().waitForChunksRender();
			String bot = context.computeOnClient(client -> client.player.getScoreboardName());
			UUID botId = context.computeOnClient(client -> client.player.getUUID());
			for (String command : new String[]{"gamemode survival " + bot, "difficulty normal", "time set day",
					"give " + bot + " iron_sword", "give " + bot + " stone_pickaxe", "give " + bot + " dirt 64",
					"give " + bot + " bread 32"}) {
				world.getServer().runCommand(command);
				context.waitTick();
			}
			// AUTOBOT_ARMOR=1 ให้เกราะเหล็กและโล่ ใช้เทียบอัตรารอด
			if (System.getenv("AUTOBOT_ARMOR") != null) {
				for (String item : new String[]{"iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots", "shield"}) {
					world.getServer().runCommand("give " + bot + " " + item);
					context.waitTick();
				}
			}
			context.waitTicks(60);
			FollowSurvivalGameTest.spawnFriend(world);
			context.waitTicks(10);
			BlockPos start = context.computeOnClient(client -> client.player.blockPosition());
			moveFriend(context, world, surface(world, start.getX() + 4, start.getZ()));
			// ฉากนี้วัดการเดินทางอย่างเดียว ปิดการแวะตัดไม้ (มีฉาก follow_work_wood ทดสอบแยก)
			context.runOnClient(client -> client.player.connection.sendCommand("autobot wood 0"));
			context.runOnClient(client -> client.player.connection.sendCommand("autobot follow Friend"));
			context.getInput().pressKey(InputConstants.getKey("key.keyboard.comma"));

			int[][] legs = {{LEG, 0}, {LEG, LEG}, {0, LEG}, {-LEG, LEG}};
			// AUTOBOT_LEGS=3 รันแค่ช่วงแรกๆ ตอนไล่หาสาเหตุ
			int limit = Integer.parseInt(System.getenv().getOrDefault("AUTOBOT_LEGS", "6"));
			for (int i = 0; i < Math.min(limit, legs.length); i++) {
				BlockPos goal = surface(world, start.getX() + legs[i][0], start.getZ() + legs[i][1]);
				leg(context, world, botId, "surface leg " + (i + 1), goal, failures);
			}
			BlockPos last = surface(world, start.getX() - LEG, start.getZ() + LEG);
			BlockPos cave = findCave(world, last);
			if (cave != null && limit > legs.length) {
				leg(context, world, botId, "down into a cave", cave, failures);
				leg(context, world, botId, "back to the surface",
						surface(world, start.getX(), start.getZ()), failures);
			} else {
				LOGGER.info("natural_terrain: no cave found near {}", last);
			}
			context.takeScreenshot("natural_terrain");
			context.getInput().pressKey(InputConstants.getKey("key.keyboard.period"));
			context.waitTicks(5);
			context.runOnClient(client -> client.player.connection.sendCommand("autobot wood 256"));
		}
		if (!failures.isEmpty()) throw new AssertionError("Natural terrain (seed " + seed + "): "
				+ String.join("; ", failures));
	}

	private void leg(ClientGameTestContext context, TestSingleplayerContext world, UUID botId, String name,
			BlockPos goal, List<String> failures) {
		moveFriend(context, world, goal);
		int deathsBefore = deaths(world, botId);
		double distance = Double.MAX_VALUE;
		float lowest = 20;
		int elapsed = 0;
		DamageLog damageLog = new DamageLog();
		damageLog.check(LOGGER, world, botId, name);
		while (elapsed < LEG_TICKS && distance > 4.5 && deaths(world, botId) == deathsBefore) {
			for (int part = 0; part < 20; part += 5) {
				context.waitTicks(5);
				damageLog.check(LOGGER, world, botId, name);
			}
			elapsed += 20;
			double[] state = context.computeOnClient(client -> {
				var player = client.player;
				int blocks = 0;
				int pickaxe = 0;
				var inventory = player.getInventory();
				for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
					var stack = inventory.getItem(slot);
					if (com.example.client.inventory.BlockPlacer.isScaffold(stack)) blocks += stack.getCount();
					if (com.example.client.inventory.BlockPlacer.pathOf(stack).equals("stone_pickaxe")) {
						pickaxe = stack.getMaxDamage() - stack.getDamageValue();
					}
				}
				return new double[]{Math.sqrt(player.blockPosition().distSqr(goal)), player.getHealth(),
						player.getX(), player.getY(), player.getZ(), blocks, pickaxe, player.isInWater() ? 1 : 0};
			});
			distance = state[0];
			lowest = (float) Math.min(lowest, state[1]);
			if (elapsed % 200 == 0) {
				LOGGER.info("natural_terrain {} t={} at {},{},{} goal {} distance {} hp {} blocks {} pickaxe {} water {}",
						name, elapsed, (int) state[2], (int) state[3], (int) state[4], goal.toShortString(),
						(int) distance, state[1], (int) state[5], (int) state[6], (int) state[7]);
			}
		}
		boolean died = deaths(world, botId) > deathsBefore;
		boolean passed = !died && distance <= 4.5;
		LOGGER.info("RESULT natural_terrain {} {} goal={} ticks={} distance={} lowestHealth={} deaths={}", name,
				passed ? "PASS" : "FAIL", goal.toShortString(), elapsed, (int) distance, lowest, died ? 1 : 0);
		if (!passed) failures.add(name + (died ? " died" : " stopped " + (int) distance + " blocks away"));
	}

	private static int deaths(TestSingleplayerContext world, UUID botId) {
		return world.getServer().computeOnServer(server -> server.getPlayerList().getPlayer(botId)
				.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.DEATHS)));
	}

	private static void moveFriend(ClientGameTestContext context, TestSingleplayerContext world, BlockPos to) {
		world.getServer().runCommand("tp Friend " + to.getX() + " " + to.getY() + " " + to.getZ());
		context.waitTicks(10);
	}

	/** จุดยืนบนผิวโลกที่ (x,z) โหลด chunk ให้ก่อนอ่านความสูง */
	private static BlockPos surface(TestSingleplayerContext world, int x, int z) {
		return world.getServer().computeOnServer(server -> {
			var level = server.overworld();
			level.getChunk(x >> 4, z >> 4);
			return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
		});
	}

	/** โพรงใต้ดินที่ยืนได้ใกล้จุดที่กำหนด (ลึกจากผิวอย่างน้อย 8 บล็อก ไม่มีของเหลว) */
	private static BlockPos findCave(TestSingleplayerContext world, BlockPos around) {
		return world.getServer().computeOnServer(server -> {
			var level = server.overworld();
			for (int radius = 0; radius <= 32; radius += 4) {
				for (int dx = -radius; dx <= radius; dx += 4) {
					for (int dz = -radius; dz <= radius; dz += 4) {
						int x = around.getX() + dx;
						int z = around.getZ() + dz;
						level.getChunk(x >> 4, z >> 4);
						int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
						for (int y = top - 8; y > top - 40; y--) {
							BlockPos feet = new BlockPos(x, y, z);
							if (level.getBlockState(feet).isAir() && level.getBlockState(feet.above()).isAir()
									&& level.getBlockState(feet.below()).isSolidRender()) {
								return feet;
							}
						}
					}
				}
			}
			return null;
		});
	}
}
