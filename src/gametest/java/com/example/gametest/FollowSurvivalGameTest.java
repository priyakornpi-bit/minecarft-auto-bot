package com.example.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;

import io.netty.channel.embedded.EmbeddedChannel;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;

/**
 * สั่ง /autobot follow ในโลกแบนจริง แล้วปล่อยอันตรายแบบต่างๆ ใส่บอท
 * แต่ละฉากอยู่ห่างกัน 200 บล็อก ผ่านเมื่อบอทไม่ตายเลยและทำตามเงื่อนไขของฉาก
 * เลือกรันบางฉากได้ด้วยตัวแปร AUTOBOT_SCENARIO=ชื่อ1,ชื่อ2
 */
public class FollowSurvivalGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("autobot-gametest");
	private static final int FLOOR_Y = -60;

	private ClientGameTestContext context;
	private TestSingleplayerContext world;
	private final List<String> failures = new ArrayList<>();
	private int arena;
	private int x;

	@Override
	public void runTest(ClientGameTestContext context) {
		this.context = context;
		muteSound(context);
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			this.world = singleplayer;
			world.getConnection().waitForChunksRender();
			botName = context.computeOnClient(client -> client.player.getScoreboardName());
			botId = context.computeOnClient(client -> client.player.getUUID());
			command("difficulty normal");
			command("gamerule minecraft:keep_inventory false");
			command("time set midnight");

			// ฉากต่อสู้ผลขึ้นกับจังหวะ จึงรันซ้ำได้เพื่อดูอัตรารอด: AUTOBOT_REPEAT=5 (เพิ่มอีก 5 รอบ)
			// ฉากอยู่ห่างกัน 400 บล็อกตามลำดับที่รัน ตั้งค่านี้เพื่อจำลองตำแหน่งของการรันชุดเต็ม
			arena = Integer.parseInt(System.getenv().getOrDefault("AUTOBOT_ARENA", "0"));
			int repeat = Integer.parseInt(System.getenv().getOrDefault("AUTOBOT_REPEAT", "0"));
			for (int round = 0; round <= repeat; round++) {
				run("follow_walk", this::followWalk);
				run("follow_around_lava", this::followAroundLava);
				run("follow_cliff", this::followCliff);
				run("follow_lava_flow", this::followLavaFlow);
				run("follow_water", this::followWater);
				run("follow_dive", this::followDive);
				run("follow_ravine", this::followRavine);
				run("follow_mountain_blocks", () -> followMountain(1000, "dirt 32"));
				run("follow_mountain_pickaxe", () -> followMountain(1600, "stone_pickaxe"));
				run("follow_out_of_cave", this::followOutOfCave);
				run("follow_door", this::followDoor);
				run("follow_keeps_builds", this::followKeepsBuilds);
				run("follow_replace_pickaxe", this::followReplacePickaxe);
				run("follow_player_far", this::followPlayerFar);
				run("follow_nether", this::followNether);
				run("follow_work_wood", this::followWorkWood);
				run("follow_work_food", this::followWorkFood);
				run("geared_vs_zombies", () -> fight(1200, true,
						List.of("iron_sword", "iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots", "bread 16"),
						"zombie", "zombie", "zombie"));
				run("unarmed_vs_zombies", () -> fight(1200, false, List.of(), "zombie", "zombie", "zombie"));
				run("creeper", () -> fight(600, false, List.of(), "creeper"));
				run("skeletons", () -> fight(1200, false,
						List.of("stone_sword", "bread 16", "dirt 32"), "skeleton", "skeleton"));
				run("mixed_night", () -> fight(1800, false,
						List.of("stone_sword", "bread 16", "dirt 32"),
						"zombie", "zombie", "zombie", "zombie", "skeleton", "spider", "creeper"));
				run("low_health_surrounded", this::lowHealthSurrounded);
				run("creeper_hunt_iron", () -> creeperHunt("iron_sword", "iron_helmet", "iron_chestplate",
						"iron_leggings", "iron_boots"));
				run("creeper_hunt_stone", () -> creeperHunt("stone_sword"));
				run("shield_skeletons", this::shieldSkeletons);
				run("totem", this::totem);
				run("craft_sword", this::craftSword);
				run("stop_while_crafting", this::stopWhileCrafting);
			}
		}
		if (!failures.isEmpty()) throw new AssertionError("Failed scenarios: " + String.join("; ", failures));
	}

	/** ปิดเสียงเกมระหว่างทดสอบ (มีผลเฉพาะโฟลเดอร์เกมของชุดทดสอบ) อยากฟังเสียงให้ตั้ง AUTOBOT_SOUND=1 */
	static void muteSound(ClientGameTestContext context) {
		if (System.getenv("AUTOBOT_SOUND") != null) return;
		var master = net.minecraft.sounds.SoundSource.MASTER;
		context.runOnClient(client -> client.options.getSoundSourceOptionInstance(master).set(0.0));
		float volume = context.computeOnClient(client -> client.options.getFinalSoundSourceVolume(master));
		LOGGER.info("game test master volume = {}", volume);
	}

	private void followWalk() {
		leader(20, 0);
		start();
		observe(200);
		expectNearLeader("first walk");
		command("tp @e[name=Leader] " + (x + 20) + " " + FLOOR_Y + " 18");
		observe(240);
		expectNearLeader("after the leader moved");
		expectUnhurt();
	}

	private void followAroundLava() {
		// บ่อลาวากว้าง 3 ขวางทางตรง มีทางอ้อมที่ปลายด้านหนึ่ง
		command("fill " + (x + 8) + " " + (FLOOR_Y - 1) + " -12 " + (x + 10) + " " + (FLOOR_Y - 1) + " 4 lava");
		leader(18, 0);
		start();
		observe(500);
		expectNearLeader("walk around lava");
		expectUnhurt();
	}

	private void followCliff() {
		// ยืนบนแท่นสูง 20 บล็อก ผู้นำอยู่ข้างล่าง: ต้องไม่เดินตกลงไป
		int top = FLOOR_Y + 20;
		command("fill " + (x - 3) + " " + (top - 1) + " -3 " + (x + 3) + " " + (top - 1) + " 3 stone");
		command("tp @p " + x + " " + top + " 0");
		context.waitTicks(20);
		leader(12, 0);
		start();
		observe(300);
		double y = context.computeOnClient(client -> client.player.getY());
		expect(y >= top - 1, "fell off the platform, y=" + y);
		expectUnhurt();
	}

	private void followWater() {
		// แม่น้ำกว้าง 9 ลึก 3 ยาวจนอ้อมไม่ได้ในระยะค้นหา
		command("fill " + (x + 6) + " " + (FLOOR_Y - 3) + " -60 " + (x + 14) + " " + (FLOOR_Y - 1) + " 60 water");
		leader(20, 0);
		start();
		observe(700);
		expectNearLeader("swim across the river");
		expectUnhurt();
	}

	private void followRavine() {
		// แท่นสูง 2 แท่นห่างกัน 5 บล็อก ต้องต่อสะพานข้าม
		int top = FLOOR_Y + 20;
		command("fill " + (x - 4) + " " + (top - 1) + " -4 " + (x + 4) + " " + (top - 1) + " 4 stone");
		command("fill " + (x + 10) + " " + (top - 1) + " -4 " + (x + 18) + " " + (top - 1) + " 4 stone");
		command("tp @p " + x + " " + top + " 0");
		command("give @p dirt 32");
		context.waitTicks(20);
		summonLeader(x + 14, top, 0);
		start();
		observe(800);
		expectNearLeader("bridge across the gap");
		expect(clientY() >= top - 0.1, "fell into the gap, y=" + clientY());
		expectUnhurt();
	}

	private void followMountain(int ticks, String tool) {
		command("fill " + (x + 8) + " " + FLOOR_Y + " -8 " + (x + 20) + " " + (FLOOR_Y + 9) + " 8 stone");
		command("give @p " + tool);
		context.waitTicks(10);
		summonLeader(x + 15, FLOOR_Y + 10, 0);
		start();
		observe(ticks);
		expectNearLeader("climb the mountain with " + tool);
		expectUnhurt();
	}

	/** สระลึก 10 บล็อก: ดำลงไปหาคนที่ก้นสระ ขึ้นหายใจเอง และไม่มุดใต้เพดานที่ขึ้นหายใจไม่ได้ */
	private void followDive() {
		command("fill " + (x - 3) + " " + FLOOR_Y + " -8 " + (x + 20) + " " + (FLOOR_Y + 9) + " 8 stone");
		command("fill " + (x + 5) + " " + FLOOR_Y + " -5 " + (x + 16) + " " + (FLOOR_Y + 9) + " 5 water");
		command("tp @p " + x + " " + (FLOOR_Y + 10) + " 0");
		context.waitTicks(20);
		summonLeader(x + 11, FLOOR_Y, 0);
		start();
		double[] seen = watchDive(900);
		expect(seen[0] <= 4.0, "never reached the diver, closest was " + seen[0]);
		expect(seen[1] > 20, "almost drowned, lowest air " + seen[1]);
		// ย้ายไปอยู่ใต้เพดานหิน (อุโมงค์ใต้น้ำ): ต้องไม่ตามเข้าไปจนจมน้ำ
		command("fill " + (x + 10) + " " + (FLOOR_Y + 3) + " -5 " + (x + 16) + " " + (FLOOR_Y + 3) + " 5 stone");
		command("tp @e[name=Leader] " + (x + 15) + " " + FLOOR_Y + " 0");
		seen = watchDive(900);
		expect(seen[1] > 20, "almost drowned under the ledge, lowest air " + seen[1]);
		command("tp @e[name=Leader] " + (x - 1) + " " + (FLOOR_Y + 10) + " 3");
		observe(400);
		expectNearLeader("climb out of the pool");
		expectUnhurt();
	}

	/** @return {ระยะใกล้ผู้นำที่สุด, อากาศต่ำสุด} */
	private double[] watchDive(int ticks) {
		double[] seen = {Double.MAX_VALUE, Double.MAX_VALUE};
		for (int elapsed = 0; elapsed < ticks; elapsed += 5) {
			context.waitTicks(5);
			double[] now = context.computeOnClient(client -> {
				var player = client.player;
				lowestHealth = Math.min(lowestHealth, player.getHealth());
				double distance = Double.MAX_VALUE;
				for (var entity : client.level.entitiesForRendering()) {
					if (entity.getName().getString().equals("Leader")) distance = player.distanceTo(entity);
				}
				return new double[]{distance, player.getAirSupply(), player.getX() - x, player.getY()};
			});
			seen[0] = Math.min(seen[0], now[0]);
			seen[1] = Math.min(seen[1], now[1]);
			if (elapsed % 100 == 0) {
				LOGGER.info("{} t={} distance={} air={} pos={},{}", current, elapsed, now[0], now[1], now[2], now[3]);
			}
		}
		return seen;
	}

	private void followOutOfCave() {
		command("fill " + (x - 7) + " " + FLOOR_Y + " -7 " + (x + 7) + " " + (FLOOR_Y + 5) + " 7 stone");
		command("fill " + (x - 2) + " " + FLOOR_Y + " -2 " + (x + 2) + " " + (FLOOR_Y + 2) + " 2 air");
		command("tp @p " + x + " " + FLOOR_Y + " 0");
		command("give @p stone_pickaxe");
		context.waitTicks(20);
		leader(14, 0);
		start();
		observe(1200);
		expectNearLeader("dig out of the cave");
		expectUnhurt();
	}

	private void followDoor() {
		// กำแพงแผ่นไม้ (ขุดไม่ได้) มีประตูบานเดียว
		command("fill " + (x + 6) + " " + FLOOR_Y + " -60 " + (x + 6) + " " + (FLOOR_Y + 3) + " 60 oak_planks");
		command("setblock " + (x + 6) + " " + FLOOR_Y + " 3 oak_door[facing=east,half=lower]");
		command("setblock " + (x + 6) + " " + (FLOOR_Y + 1) + " 3 oak_door[facing=east,half=upper]");
		leader(14, 0);
		start();
		observe(500);
		expectNearLeader("walk through the door");
		expectUnhurt();
	}

	/** กำแพงดินที่มีคบไฟติดอยู่เป็นระยะ = สิ่งก่อสร้าง ต้องเดินอ้อม ไม่ขุดทะลุ */
	private void followKeepsBuilds() {
		int wall = x + 6;
		command("fill " + wall + " " + FLOOR_Y + " -10 " + wall + " " + (FLOOR_Y + 2) + " 10 dirt");
		for (int z = -9; z <= 9; z += 3) command("setblock " + wall + " " + (FLOOR_Y + 3) + " " + z + " torch");
		leader(14, 0);
		start();
		observe(500);
		expectNearLeader("walk around the wall");
		int intact = world.getServer().computeOnServer(server -> {
			int count = 0;
			for (var pos : net.minecraft.core.BlockPos.betweenClosed(wall, FLOOR_Y, -10, wall, FLOOR_Y + 2, 10)) {
				if (server.overworld().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.DIRT)) count++;
			}
			return count;
		});
		expect(intact == 63, "dug into the wall, blocks left " + intact + " of 63");
		expectUnhurt();
	}

	/** pickaxe ใกล้พังแต่มีไม้และหิน: ทำอันใหม่เองแล้วขุดออกจากถ้ำ */
	private void followReplacePickaxe() {
		command("fill " + (x - 7) + " " + FLOOR_Y + " -7 " + (x + 7) + " " + (FLOOR_Y + 5) + " 7 stone");
		command("fill " + (x - 2) + " " + FLOOR_Y + " -2 " + (x + 2) + " " + (FLOOR_Y + 2) + " 2 air");
		command("tp @p " + x + " " + FLOOR_Y + " 0");
		command("give @p stone_sword");
		command("give @p stone_pickaxe[damage=127]");
		command("give @p oak_log 4");
		command("give @p cobblestone 8");
		context.waitTicks(20);
		leader(14, 0);
		start();
		observe(1200);
		int fresh = context.computeOnClient(client -> com.example.client.inventory.BlockPlacer.count(
				client.player.getInventory(), stack -> com.example.client.inventory.BlockPlacer.pathOf(stack)
						.endsWith("_pickaxe") && stack.getMaxDamage() - stack.getDamageValue() > 20));
		expect(fresh >= 1, "did not craft a replacement pickaxe");
		expectNearLeader("dig out with the new pickaxe");
		expectUnhurt();
	}

	/** ยืนรออยู่ข้างผู้นำแล้วมีลาวาไหลมาจากด้านหลัง ต้องถอยก่อนโดนตัว */
	private void followLavaFlow() {
		leader(4, 0);
		start();
		observe(200);
		int[] at = context.computeOnClient(client -> {
			var feet = client.player.blockPosition();
			return new int[]{feet.getX(), feet.getZ()};
		});
		command("setblock " + (at[0] - 3) + " " + FLOOR_Y + " " + at[1] + " lava");
		observe(600);
		expectUnhurt();
	}

	private void followPlayerFar() {
		addFriend(x + 220, 30);
		try {
			startFollowing("Friend");
			observe(1000);
			expectNear("Friend", "walk to a player 220 blocks away");
			command("tp Friend " + (x + 150) + " " + FLOOR_Y + " -60");
			observe(800);
			expectNear("Friend", "after the player moved away");
			expectUnhurt();
		} finally {
			removeFriend();
		}
	}

	private void followNether() {
		int portalX = x + 10;
		buildPortal("minecraft:overworld", portalX, FLOOR_Y, 0);
		int netherX = Math.floorDiv(portalX, 8);
		String nether = "execute in minecraft:the_nether run ";
		command(nether + "forceload add " + (netherX - 20) + " -20 " + (netherX + 30) + " 20");
		context.waitTicks(60);
		command(nether + "fill " + (netherX - 8) + " 69 -8 " + (netherX + 20) + " 69 8 netherrack");
		command(nether + "fill " + (netherX - 8) + " 70 -8 " + (netherX + 20) + " 76 8 air");
		buildPortal("minecraft:the_nether", netherX, 70, 0);
		addFriend(portalX, 3);
		// ปิดงานหาอาหารชั่วคราว: บอทที่หิวจะออกไปล่าสัตว์ในระยะ 16 บล็อก ซึ่งถูกต้อง แต่ทำให้ฉากนี้วัดการข้ามมิติไม่ได้
		// หยุดงานที่ค้างอยู่ด้วย เพราะ auto off กันแค่การเริ่มงานใหม่
		context.runOnClient(client -> client.player.connection.sendCommand("autobot food stop"));
		context.runOnClient(client -> client.player.connection.sendCommand("autobot food auto off"));
		try {
			startFollowing("Friend");
			observe(100);
			command(nether + "tp Friend " + (netherX + 12) + " 70 4");
			observe(800);
			expectDimension("minecraft:the_nether");
			expectNear("Friend", "after following into the Nether");
			command("execute in minecraft:overworld run tp Friend " + (portalX - 6) + " " + FLOOR_Y + " 4");
			observe(800);
			expectDimension("minecraft:overworld");
			expectNear("Friend", "after following back");
			expectUnhurt();
		} finally {
			// คืนค่าก่อนขั้นตอนอื่น เพื่อให้ทำงานแม้ stop() หรือ removeFriend() จะโยน exception
			context.runOnClient(client -> client.player.connection.sendCommand("autobot food auto on"));
			removeFriend();
			stop();
			command("execute in minecraft:overworld run tp @p " + x + " " + FLOOR_Y + " 0");
			context.waitTicks(40);
			command(nether + "forceload remove all");
		}
	}

	private void followWorkWood() {
		int treeX = x + 9;
		command("fill " + (treeX - 2) + " " + (FLOOR_Y + 3) + " -2 " + (treeX + 2) + " " + (FLOOR_Y + 4) + " 2 oak_leaves");
		command("fill " + treeX + " " + FLOOR_Y + " 0 " + treeX + " " + (FLOOR_Y + 3) + " 0 oak_log");
		// เสาไม้ที่ไม่มีใบ (สิ่งก่อสร้าง) ต้องไม่ถูกตัด
		command("fill " + (x + 4) + " " + FLOOR_Y + " 9 " + (x + 4) + " " + (FLOOR_Y + 2) + " 9 oak_log");
		leader(5, 0);
		// ให้ขวานไว้เลย ไม่งั้นบอทเอาท่อนไม้ที่ตัดได้ไปคราฟต์ขวานก่อน
		command("give @p stone_axe");
		command("give @p stone_sword");
		context.runOnClient(client -> client.player.connection.sendCommand("autobot wood 3"));
		context.runOnClient(client -> client.player.connection.sendCommand("autobot food auto off"));
		try {
			start();
			observe(900);
			int logs = clientCount("oak_log");
			expect(logs >= 3, "collected only " + logs + " logs");
			boolean standing = world.getServer().computeOnServer(server -> server.overworld()
					.getBlockState(new net.minecraft.core.BlockPos(x + 4, FLOOR_Y, 9)).is(net.minecraft.tags.BlockTags.LOGS));
			expect(standing, "cut a log pillar that is not a tree");
			expectNearLeader("after chopping");
		} finally {
			context.runOnClient(client -> client.player.connection.sendCommand("autobot wood 256"));
			context.runOnClient(client -> client.player.connection.sendCommand("autobot food auto on"));
		}
	}

	private void followWorkFood() {
		leader(5, 0);
		for (int i = 0; i < 5; i++) {
			command("summon pig " + (x + 9) + " " + FLOOR_Y + " " + (i - 2) + " {NoAI:1b}");
		}
		start();
		observe(900);
		int meat = clientCount("porkchop") + clientCount("cooked_porkchop");
		expect(meat >= 1, "did not gather any food");
		expectUnhurt();
	}

	private void creeperHunt(String... items) {
		for (String item : items) command("give @p " + item);
		leader(-6, 0);
		start();
		context.waitTicks(40);
		int before = mobKills();
		summon("creeper", x + 10, 3);
		observe(600);
		expect(mobKills() > before, "did not kill the creeper");
		expect(lowestHealth >= 14, "caught in the blast, lowest health " + lowestHealth);
		expectNearLeader("after the creeper");
	}

	private void shieldSkeletons() {
		command("give @p iron_sword");
		command("give @p shield");
		command("give @p bread 16");
		command("give @p dirt 32");
		leader(6, 0);
		start();
		context.waitTicks(60);
		boolean equipped = context.computeOnClient(client -> offhandIs(client, "shield"));
		expect(equipped, "shield is not in the off hand");
		// ฆ่าไม่ตาย เพื่อบังคับให้ต้องรับลูกธนูหลายดอก
		for (int side : new int[]{4, -5}) summon("skeleton", x + 12, side, ",Invulnerable:1b");
		int wear = 0;
		int drawing = 0;
		int blocking = 0;
		for (int tick = 0; tick < 900 && deaths() == deathsBefore; tick += 2) {
			context.waitTicks(2);
			int[] sample = context.computeOnClient(client -> {
				var player = client.player;
				lowestHealth = Math.min(lowestHealth, player.getHealth());
				int bows = 0;
				for (var entity : client.level.entitiesForRendering()) {
					if (entity instanceof net.minecraft.world.entity.monster.skeleton.AbstractSkeleton skeleton
							&& skeleton.isUsingItem()) {
						bows = Math.max(bows, skeleton.getTicksUsingItem() + 1);
					}
				}
				return new int[]{bows, player.isBlocking() ? 1 : 0,
						offhandIs(client, "shield") ? player.getOffhandItem().getDamageValue() : 0,
						client.options.keyUse.isDown() ? 1 : 0};
			});
			if (sample[0] > 0) drawing++;
			blocking += sample[1];
			wear = Math.max(wear, sample[2]);
			if (tick % 40 == 0) LOGGER.info("shield t={} bowTicks={} blocking={} use={}", tick, sample[0], sample[1], sample[3]);
		}
		LOGGER.info("shield wear {} samplesDrawing={} samplesBlocking={}", wear, drawing, blocking);
		expect(wear > 0, "the shield never blocked anything");
		expectFollowResumes();
	}

	private void totem() {
		command("give @p totem_of_undying");
		command("give @p shield");
		leader(4, 0);
		start();
		context.waitTicks(60);
		expect(context.computeOnClient(client -> offhandIs(client, "shield")), "should hold the shield at full health");
		command("damage @p 13");
		context.waitTicks(30);
		expect(context.computeOnClient(client -> offhandIs(client, "totem_of_undying")),
				"should hold the totem at low health");
	}

	/** กดปุ่มหยุดฉุกเฉินขณะบอทเปิดหน้าต่างคราฟต์ค้างอยู่ บอทต้องหยุด */
	private void stopWhileCrafting() {
		command("give @p oak_planks 12");
		leader(5, 0);
		start();
		boolean opened = false;
		for (int tick = 0; tick < 100 && !opened; tick++) {
			context.waitTick();
			opened = context.computeOnClient(client -> client.player.containerMenu != client.player.inventoryMenu
					|| client.gui.screen() != null);
		}
		expect(opened, "the bot never opened a crafting screen");
		context.getInput().pressKey(InputConstants.getKey("key.keyboard.period"));
		context.waitTicks(100);
		expect(clientCount("wooden_sword") == 0, "kept crafting after the emergency stop");
		expect(context.computeOnClient(client -> client.gui.screen() == null), "the screen stayed open");
	}

	private void craftSword() {
		command("give @p oak_planks 12");
		leader(5, 0);
		start();
		observe(300);
		expect(clientCount("wooden_sword") + clientCount("stone_sword") > 0, "did not craft a sword");
		expectNearLeader("after crafting");
	}

	private static boolean offhandIs(net.minecraft.client.Minecraft client, String item) {
		return BuiltInRegistries.ITEM.getKey(client.player.getOffhandItem().getItem()).getPath().equals(item);
	}

	private int mobKills() {
		UUID id = botId;
		return world.getServer().computeOnServer(server -> server.getPlayerList().getPlayer(id)
				.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.MOB_KILLS)));
	}

	private void fight(int ticks, boolean mustKill, List<String> items, String... mobs) {
		for (String item : items) command("give @p " + item);
		leader(6, 0);
		start();
		context.waitTicks(40);
		for (int i = 0; i < mobs.length; i++) {
			double angle = Math.PI * 2 * i / mobs.length + 0.4;
			summon(mobs[i], x + (int) Math.round(Math.cos(angle) * 10), (int) Math.round(Math.sin(angle) * 10));
		}
		observe(ticks);
		long left = world.getServer().computeOnServer(server -> server.overworld().getEntitiesOfClass(
				net.minecraft.world.entity.monster.Monster.class,
				server.getPlayerList().getPlayers().get(0).getBoundingBox().inflate(80)).stream().count());
		LOGGER.info("monsters left: {}", left);
		if (mustKill) expect(left == 0, left + " monsters still alive");
		expectFollowResumes();
	}

	/** เอาศัตรูออกแล้วบอทต้องกลับมาหาผู้นำเอง แม้จะหนีไปไกล */
	private void expectFollowResumes() {
		// หนีไปไกลได้หลายร้อยบล็อก จึงให้เวลาเดินกลับ 75 วินาที
		// คำสั่ง kill ลบได้เฉพาะตัวที่อยู่ในพื้นที่โหลดแล้ว จึงสั่งซ้ำระหว่างบอทเดินกลับ
		for (int elapsed = 0; elapsed < 1500; elapsed += 100) {
			command("kill @e[type=!minecraft:player,type=!minecraft:villager]");
			observe(100);
		}
		expectNearLeader("after the threats were removed");
	}

	private void lowHealthSurrounded() {
		command("give @p stone_sword");
		command("give @p cobblestone 32");
		command("give @p bread 16");
		context.waitTicks(20);
		command("damage @p 14");
		leader(4, 0);
		for (int i = 0; i < 3; i++) summon("zombie", x - 7, i * 3 - 3);
		start();
		observe(900);
		float health = context.computeOnClient(client -> client.player.getHealth());
		expect(health >= 14, "health did not recover: " + health);
		expectFollowResumes();
	}

	// ---- เครื่องมือของฉากทดสอบ ----

	private int deathsBefore;
	private float lowestHealth;

	private void run(String name, Runnable scenario) {
		String only = System.getenv().getOrDefault("AUTOBOT_SCENARIO", "");
		if (!only.isEmpty() && !java.util.Arrays.asList(only.split(",")).contains(name)) return;
		x = ++arena * 400;
		command("tp @p " + x + " " + FLOOR_Y + " 0");
		context.waitTicks(10);
		world.getConnection().waitForChunksRender();
		command("kill @e[type=!minecraft:player]");
		command("clear @p");
		command("effect clear @p");
		command("effect give @p minecraft:instant_health 1 10");
		command("effect give @p minecraft:saturation 1 20");
		context.waitTicks(30);
		deathsBefore = deaths();
		lowestHealth = 20;
		int failedBefore = failures.size();
		current = name;
		LOGGER.info("=== scenario {} ===", name);
		try {
			scenario.run();
		} finally {
			int died = deaths() - deathsBefore;
			expect(died == 0, "died " + died + " time(s)");
			context.takeScreenshot(name);
			LOGGER.info("RESULT {} {} lowestHealth={} deaths={}", name,
					failures.size() == failedBefore ? "PASS" : "FAIL", lowestHealth, died);
			stop();
		}
	}

	private String current;

	private String botName;
	private UUID botId;

	private void command(String command) {
		// มีผู้เล่นมากกว่า 1 คนได้ จึงระบุชื่อบอทแทน @p
		world.getServer().runCommand(command.replace("@p", botName));
		context.waitTick();
	}

	private void leader(int dx, int dz) {
		summonLeader(x + dx, FLOOR_Y, dz);
	}

	private void summonLeader(int leaderX, int leaderY, int leaderZ) {
		command("summon villager " + leaderX + " " + leaderY + " " + leaderZ
				+ " {CustomName:\"Leader\",NoAI:1b,Invulnerable:1b,Silent:1b}");
		context.waitTicks(10);
	}

	/** ผู้เล่นคนที่สองบนเซิร์ฟเวอร์ (เหมือนเพื่อนที่เข้ามาทาง LAN) อยู่โหมด creative เพื่อไม่ให้ตาย */
	private void addFriend(int friendX, int friendZ) {
		spawnFriend(world);
		context.waitTicks(10);
		command("tp Friend " + friendX + " " + FLOOR_Y + " " + friendZ);
		context.waitTicks(20);
	}

	/** สร้างผู้เล่นฝั่งเซิร์ฟเวอร์ชื่อ Friend โหมด creative (ผ่านรายชื่อผู้เล่นจริง บอทจึงเห็นเหมือนคนใน LAN) */
	static void spawnFriend(TestSingleplayerContext world) {
		world.getServer().runOnServer(server -> {
			var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "Friend"), false);
			var friend = new ServerPlayer(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation());
			var connection = new Connection(PacketFlow.SERVERBOUND);
			new EmbeddedChannel(connection);
			server.getPlayerList().placeNewPlayer(connection, friend, cookie);
			friend.setGameMode(GameType.CREATIVE);
		});
	}

	private void removeFriend() {
		world.getServer().runOnServer(server -> {
			var friend = server.getPlayerList().getPlayerByName("Friend");
			if (friend != null) server.getPlayerList().remove(friend);
		});
		context.waitTicks(10);
	}

	private void buildPortal(String dimension, int portalX, int portalY, int portalZ) {
		String in = "execute in " + dimension + " run ";
		command(in + "fill " + (portalX - 1) + " " + (portalY - 1) + " " + portalZ + " " + (portalX + 2) + " "
				+ (portalY + 3) + " " + portalZ + " obsidian");
		command(in + "fill " + portalX + " " + portalY + " " + portalZ + " " + (portalX + 1) + " " + (portalY + 2) + " "
				+ portalZ + " nether_portal[axis=x]");
	}

	private double clientY() {
		return context.computeOnClient(client -> client.player.getY());
	}

	private int clientCount(String item) {
		return context.computeOnClient(client -> {
			var inventory = client.player.getInventory();
			int total = 0;
			for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
				var stack = inventory.getItem(slot);
				if (!stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals(item)) {
					total += stack.getCount();
				}
			}
			return total;
		});
	}

	private void expectDimension(String wanted) {
		String actual = context.computeOnClient(client -> client.level.dimension().identifier().toString());
		expect(actual.equals(wanted), "expected dimension " + wanted + " but was " + actual);
	}

	private void summon(String mob, int mobX, int mobZ) {
		summon(mob, mobX, mobZ, "");
	}

	/** summon ที่ใส่ NBT จะไม่แจกอุปกรณ์เริ่มต้นให้ม็อบ จึงต้องใส่ธนูให้ Skeleton เอง */
	private void summon(String mob, int mobX, int mobZ, String extra) {
		String bow = mob.equals("skeleton") ? ",equipment:{mainhand:{id:\"minecraft:bow\",count:1}}" : "";
		command("summon " + mob + " " + mobX + " " + FLOOR_Y + " " + mobZ + " {PersistenceRequired:1b" + bow + extra + "}");
		if (!bow.isEmpty()) {
			boolean armed = world.getServer().computeOnServer(server -> server.overworld().getEntitiesOfClass(
					net.minecraft.world.entity.monster.skeleton.AbstractSkeleton.class,
					new net.minecraft.world.phys.AABB(mobX - 3, FLOOR_Y - 3, mobZ - 3, mobX + 4, FLOOR_Y + 4, mobZ + 4))
					.stream().anyMatch(skeleton -> !skeleton.getMainHandItem().isEmpty()));
			expect(armed, "the summoned skeleton has no bow");
		}
	}

	private void start() {
		startFollowing("Leader");
	}

	private void startFollowing(String who) {
		context.runOnClient(client -> client.player.connection.sendCommand("autobot follow " + who));
		context.getInput().pressKey(InputConstants.getKey("key.keyboard.comma"));
		context.waitTicks(2);
	}

	private void stop() {
		context.getInput().pressKey(InputConstants.getKey("key.keyboard.period"));
		context.waitTicks(2);
		context.runOnClient(client -> client.player.connection.sendCommand("autobot follow stop"));
		command("kill @e[type=!minecraft:player]");
		context.waitTicks(20);
	}

	private final DamageLog damageLog = new DamageLog();

	private void observe(int ticks) {
		for (int elapsed = 0; elapsed < ticks; elapsed += 20) {
			for (int part = 0; part < 20; part += 5) {
				context.waitTicks(5);
				damageLog.check(LOGGER, world, botId, current);
			}
			String status = context.computeOnClient(client -> {
				var player = client.player;
				lowestHealth = Math.min(lowestHealth, player.getHealth());
				return String.format("hp=%.1f food=%d pos=%.1f,%.1f,%.1f", player.getHealth(),
						player.getFoodData().getFoodLevel(), player.getX() - x, player.getY(), player.getZ());
			});
			if (elapsed % 100 == 0) LOGGER.info("{} t={} {}", current, elapsed, status);
			if (deaths() > deathsBefore) return;
		}
	}

	private int deaths() {
		UUID id = botId;
		return world.getServer().computeOnServer(server -> server.getPlayerList().getPlayer(id)
				.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.DEATHS)));
	}

	private void expectNearLeader(String step) {
		expectNear("Leader", step);
	}

	private void expectNear(String name, String step) {
		double distance = context.computeOnClient(client -> {
			for (var entity : client.level.entitiesForRendering()) {
				if (entity != client.player && entity.getName().getString().equals(name)) {
					return (double) client.player.distanceTo(entity);
				}
			}
			return -1.0;
		});
		expect(distance >= 0 && distance <= 4.5, step + ": distance to leader " + distance);
	}

	private void expectUnhurt() {
		expect(lowestHealth >= 20, "took damage, lowest health " + lowestHealth);
	}

	private void expect(boolean condition, String message) {
		if (condition) return;
		failures.add(current + ": " + message);
		LOGGER.error("{}: {}", current, message);
	}
}
