package com.example.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import com.example.client.follow.FollowTargets;
import com.example.client.follow.LeaderTracker;
import com.example.client.inventory.BlockPlacer;
import com.example.client.inventory.InventoryManager;
import com.example.client.navigation.GridPathfinder;
import com.example.client.navigation.TravelNavigator;
import com.example.client.perception.PerceptionSnapshot;
import com.example.client.planning.CookingManager;
import com.example.client.planning.CraftingManager;
import com.example.client.planning.FoodCatalog;
import com.example.client.planning.FoodCatalog.FoodSource;
import com.example.client.planning.OreCatalog;
import com.example.client.planning.OreCatalog.OreType;
import com.example.client.planning.ReplantPlanner;
import com.example.client.planning.ResourcePlanner;
import com.example.client.rl.QLearningAgent;
import com.example.client.rl.RewardCalculator;
import com.example.client.rl.RewardConfig;
import com.example.client.rl.RlAction;
import com.example.client.rl.RlCommand;
import com.example.client.rl.RlEpisode;
import com.example.client.rl.RlState;
import com.example.client.survival.ArmorEquipper;
import com.example.client.survival.CombatGear;
import com.example.client.survival.EscapePlanner;
import com.example.client.survival.Hazards;
import com.example.client.survival.LedgeGuard;
import com.example.client.survival.Shelter;
import com.example.client.survival.SurvivalPolicy;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;                   // ตั้งค่าปุ่มลัดเปิด/ปิดบอท (, และ .)
import net.minecraft.tags.BlockTags;                    // ออบเจกต์หลักของเกมฝั่งผู้เล่น
import net.minecraft.tags.FluidTags;           // ตัวละครผู้เล่น
import net.minecraft.tags.ItemTags;      // โลกฝั่งไคลเอนต์ (อ่านบล็อก/เอนทิตี)
import net.minecraft.world.InteractionHand; // สั่งขุดบล็อก / โจมตี / ใช้ไอเทม
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;                       // พิกัดบล็อก (X, Y, Z) สำหรับ A*
import net.minecraft.world.entity.monster.Creeper;                      // ทิศทาง 6 ด้าน
import net.minecraft.world.entity.monster.Enemy;       // อ่านคุณสมบัติพิเศษของไอเทม
import net.minecraft.world.entity.monster.warden.Warden;   // คลังข้อมูลกลาง (ชื่อรหัสบล็อก/ไอเทม)
import net.minecraft.world.item.ItemStack;                     // ตำแหน่งแบบทศนิยม
import net.minecraft.world.item.component.SwingAnimation;                     // กล่องค้นหาเอนทิตีรอบตัว
import net.minecraft.world.level.block.state.BlockState;           // ผลการชี้เป้าบล็อก
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;                // ผลการชี้เป้าทั่วไป
import net.minecraft.world.phys.HitResult;                            // คำนวณมุมหมุนหัว (yaw/pitch)
import net.minecraft.world.phys.Vec3;              // ข้อความแจ้งสถานะบอท

public class TemplateModClient implements ClientModInitializer {
	private static KeyMapping toggleKey;
	private static KeyMapping emergencyStopKey;
	private static boolean autoMode;
	private static boolean screenStopRequested;
	private static int scanCooldown;
	private static int woodScanCooldown;
	private static int woodSearchRadius;
	private static int blockedTicks;
	private static int woodAttackTicks;
	private static int itemChaseTicks;
	private static final Set<BlockPos> unreachableLogs = new HashSet<>();
	private static final Set<Integer> ignoredItems = new HashSet<>();
	/** ตำแหน่งที่กำลังจะวางบล็อกใต้เท้าระหว่างกระโดดต่อเสา (null = ไม่ได้กำลังกระโดด) */
	private static BlockPos pillarBase;
	private static int pillarJumpTicks;
	/** บล็อกดินที่กำลังขุดเพื่อเอามาต่อเสา */
	private static BlockPos scaffoldDigTarget;
	private static int scaffoldDigTicks;
	/** บล็อกที่บอทวางต่อเสาเอง ใช้รู้ว่าต้องขุดลงทางไหนและไม่ขุดบล็อกของโลกจริง */
	private static final Set<BlockPos> placedScaffold = new HashSet<>();
	private static final ReplantPlanner REPLANT = new ReplantPlanner();
	private static BlockPos swimTarget;
	private static int swimRescanCooldown;
	private static boolean swimNoticeSent;
	private static final Set<BlockPos> badShores = new HashSet<>();
	private static final Set<BlockPos> unreachableOres = new HashSet<>();
	// ---- Watchdog ตรวจอาการติด ----
	/** ตำแหน่งอ้างอิงล่าสุดที่บอทเคลื่อนที่ออกมาได้ ถ้ากดเดินแต่ไม่ห่างจากจุดนี้นานเกินไป = ติด */
	private static Vec3 stuckAnchor;
	private static long stuckAnchorTick;
	private static long lastStuckTick;
	private static int stuckStreak;
	private static int stuckEvents;
	private static int unstuckTicks;
	private static float unstuckYaw;
	private static int idleTicks;
	/** ทิศอ้อมที่เลือกแล้วต้องเดินต่อสักพัก ไม่งั้นจะสลับซ้าย/ขวาทุก tick จนไม่ขยับ */
	private static int detourTicks;
	private static float detourYaw;
	private static int pillarFailures;
	private static BlockPos climbNoticeLog;
	// ---- งานขุดแร่ (/autobot ore) ----
	/** งานขุดแร่ที่ผู้ใช้สั่ง (null = ไม่มีงาน ใช้พฤติกรรมเก็บไม้/ขุดแร่ผิวดินแบบเดิม) */
	private static OreType oreTask;
	private static int oreTaskAmount;
	/** จำนวนแร่ชนิดนั้นที่มีอยู่ตอนเริ่มงาน ใช้คำนวณว่าขุดเพิ่มได้กี่ชิ้น */
	private static int oreBaseline;
	private static int lastOreProgress;
	private static int oreScanCooldown;
	private static int oreMineTicks;
	private static int upgradeFailures;
	private static BlockPos oreSmeltFurnace;
	private static long oreSmeltReadyTick;
	private static int oreSmeltFailures;
	/** ทิศที่กำลังขุดบันได/อุโมงค์ */
	private static Direction mineDirection;
	private static BlockPos mineLastFeet;
	private static int mineLegSteps;
	private static int mineTurnIndex;
	private static BlockPos mineDigTarget;
	private static int mineDigTicks;
	private static int mineNoticeCooldown;
	private static int mineBlockedTurns;
	private static String lastNoticeText;
	private static long lastNoticeTick;
	// ---- หาอาหาร (/autobot food) ----
	/** แหล่งอาหารที่ผู้เล่นเลือก: ล่าสัตว์ / เก็บผลไม้ / เก็บเกี่ยวฟาร์ม */
	private static FoodSource foodSource = FoodSource.HUNT;
	/** หาอาหารเองเมื่ออาหารในกระเป๋าเหลือน้อย */
	private static boolean foodAuto = true;
	/** เป้าหมายจำนวนอาหารในกระเป๋า (0 = ไม่มีงานหาอาหาร) */
	private static int foodTaskTarget;
	private static long foodAutoRetryTick;
	private static int foodSearchTicks;
	private static int foodScanCooldown;
	private static LivingEntity targetAnimal;
	private static int huntTicks;
	private static BlockPos targetForage;
	private static int forageTicks;
	private static int forageUseCooldown;
	private static final Set<Integer> ignoredAnimals = new HashSet<>();
	private static final Set<BlockPos> ignoredForage = new HashSet<>();
	/** แปลงที่เก็บเกี่ยวแล้ว → เมล็ดที่ต้องปลูกคืน */
	private static final java.util.Map<BlockPos, String> harvestedCrops = new java.util.HashMap<>();
	/** เตาที่กำลังเผาของอยู่ และเวลาที่ของจะสุก */
	private static BlockPos cookFurnace;
	private static long cookReadyTick;
	private static int cookFailures;
	private static int breadFailures;
	/** บล็อกที่กำลังทุบเพื่อหนีจากจุดที่ติด */
	private static BlockPos unstuckDigTarget;
	private static int unstuckDigTicks;
	private static final int STRIP_LONG_LEG = 32;
	private static final int STRIP_SHORT_LEG = 3;
	private static int mobAttackCooldown;
	private static long runTicks;
	private static int startLogs;
	private static int startOreItems;
	private static int engagedMobs;
	private static int defeatedMobs;
	private static boolean reportActive;
	private static boolean autoEating;
	private static int previousFoodSlot = -1;
	private static int foodNoticeCooldown;
	private static int toolNoticeCooldown;
	private static int durabilityNoticeCooldown;
	private static int respawnCooldown;
	private static boolean deathRecoveryPending;
	private static int criticalJumpTicks;
	private static int rlActionTicks;
	private static RlAction activeRlAction;
	private static BlockPos targetOre;
	private static BlockPos targetWood;
	private static LivingEntity targetMob;
	private static ItemEntity targetItem;
	private static ItemStack targetItemStack;
	private static int targetItemCountBefore;
	private static ItemCollectionStatus itemCollectionStatus = ItemCollectionStatus.NONE;
	private static PerceptionSnapshot latestPerception;
	private static List<BlockPos> activePath = List.of();
	private static BlockPos pathTarget;
	private static int pathIndex;
	private static int pathRefreshCooldown;
	private static final GridPathfinder PATHFINDER = new GridPathfinder();
	private static final QLearningAgent RL_AGENT = new QLearningAgent();
	private static final RlEpisode RL_EPISODE = new RlEpisode(RL_AGENT);
	private static final RewardCalculator REWARD_CALCULATOR = new RewardCalculator(RewardConfig.defaults());
	private static final KeyMapping.Category KEY_CATEGORY =
			KeyMapping.Category.register(Identifier.fromNamespaceAndPath("minecraft-auto-bot", "controls"));

	// ---- เอาตัวรอด ----
	private static final SurvivalPolicy SURVIVAL = new SurvivalPolicy();
	/** บล็อกต่อเสา/ก่อที่หลบที่ควรมีติดตัว (ที่หลบภัยใช้ 10 ก้อน) */
	private static final int SHELTER_STOCK = 12;
	private static BlockPos escapeTarget;
	private static int escapeTicks;
	private static Direction shelterExit;
	private static boolean backingOff;
	private static boolean shieldUp;
	/** ศัตรูที่เจอแล้วต้องพ้นระยะเพิ่มอีกเท่านี้จึงเลิกนับ กันสลับ หนี/กลับไปทำงาน ถี่ๆ ที่ขอบระยะจนโดนตามทัน */
	private static final double ALARM_MARGIN = 6.0;
	private static final Set<Integer> alarmedMobs = new HashSet<>();
	/** ไม่มีเส้นทางใดเดินเข้าใกล้ Creeper/Warden กว่าระยะนี้ */
	private static final double LETHAL_NO_GO = 8.0;
	/** Creeper/Warden ต้องอยู่ไกลกว่านี้จึงจะมีเวลาก่อที่หลบ หรือเปิดที่หลบออกมา */
	private static final double LETHAL_SHELTER_CLEARANCE = 9.0;
	/** มีศัตรูรอบที่หลบตั้งแต่เท่านี้ตัว ยังไม่ออกไป */
	private static final int SHELTER_CROWD = 3;
	/** ระยะเฝ้าระวังของมอนสเตอร์ยิงไกล */
	private static final double RANGED_DISTANCE = 16.0;
	// ---- เดินตาม (/autobot follow) ----
	private static final double FOLLOW_DISTANCE = 3.0;
	/** null = ไม่ได้สั่งเดินตาม, ว่าง = ตามผู้เล่นคนอื่นที่ใกล้ที่สุด */
	private static String followQuery;
	/** ถึงตัวเป้าหมายแล้วกำลังยืนรอ (watchdog ไม่ควรนับว่าติด) */
	private static boolean followWaiting;
	/** ตำแหน่งของคนที่ตามอยู่ (เห็นเอง หรือถามจากเซิร์ฟเวอร์ในเครื่องเมื่อหลุดระยะ/อยู่อีกมิติ) */
	private static final LeaderTracker LEADER = new LeaderTracker();
	private static final TravelNavigator TRAVEL = new TravelNavigator(TemplateModClient::selectToolForBlock);
	/** ยอมให้ขุดและวางบล็อกระหว่างตาม (/autobot follow build on|off) */
	private static boolean followBuild = true;
	/** เครื่องมือเหลือใช้ไม่เกินนี้ครั้ง ให้เตรียมอันใหม่ก่อนพังกลางทาง */
	private static final int SPARE_PICKAXE_USES = 15;
	private static long gearCraftTick;
	/** เครื่องมือที่กำลังคราฟต์เอง ("sword" / "pickaxe") null = ไม่ได้ทำ */
	private static String gearCrafting;
	/** เคยมี pickaxe ระหว่างรอบนี้: คราฟต์ pickaxe เฉพาะเพื่อทดแทน ไม่เอาไม้ที่เก็บได้ไปทำเองถ้าไม่เคยมี */
	private static boolean hadPickaxe;
	/** อยู่ใกล้คนที่ตามไม่เกินนี้จึงเฝ้าระวังลาวาไหล (ไกลกว่านี้ตัวนำทางเป็นคนเลี่ยง) */
	private static final double LAVA_WATCH = 10.0;
	/** จำนวน tick สูงสุดที่รอให้ลาวาข้างหัวหน้าหยุดไหลก่อนเดินตามต่อ (3 วินาที) */
	private static final int LAVA_HOLD_MAX = 60;
	private static int lavaHoldTicks;
	/** จุดที่กำลังถอยไปหลบลาวา (null = ไม่ได้หลบ) */
	private static BlockPos lavaRefuge;
	/** ระยะจากคนที่ตามที่ยังแวะทำงาน (ตัดไม้ หาอาหาร ขุดแร่) ได้ */
	private static final double WORK_LEASH = 16.0;
	/** ตำแหน่งคนที่ตามอยู่ขณะทำงาน ใช้จำกัดรัศมีเลือกเป้าหมายงาน (null = ไม่จำกัด) */
	private static BlockPos workAnchor;
	/** เขาขยับเกินเท่านี้บล็อกถือว่าเดินต่อแล้ว ให้ทิ้งงานไปตาม */
	private static final double LEADER_MOVED = 4.0;
	/** ต้องหยุดอยู่กับที่นานเท่านี้จึงเริ่มงาน (5 วินาที) */
	private static final int REST_BEFORE_WORK = 100;
	private static BlockPos leaderRestSpot;
	private static long leaderRestSince;
	private static boolean arrivedBeside;
	private static boolean workAvailable;
	private static long workScanTick;
	private static BlockPos portalTarget;
	private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> currentDimension;

	@Override
	public void onInitializeClient() {
		toggleKey = new KeyMapping(
				"key.minecraft-auto-bot.toggle",
				InputConstants.getKey("key.keyboard.comma").getValue(),
				KEY_CATEGORY);
		emergencyStopKey = new KeyMapping(
				"key.minecraft-auto-bot.emergency_stop",
				InputConstants.getKey("key.keyboard.period").getValue(),
				KEY_CATEGORY);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				LiteralArgumentBuilder.<FabricClientCommandSource>literal("autobot")
						.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("follow")
								.executes(context -> {
									startFollow(Minecraft.getInstance(), "");
									return 1;
								})
								.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("stop")
										.executes(context -> {
											stopFollow(Minecraft.getInstance());
											return 1;
										}))
								.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("build")
										.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("on")
												.executes(context -> {
													followBuild = true;
													context.getSource().sendFeedback(Component.literal(
															"[Auto Bot] While following I may dig and place blocks."));
													return 1;
												}))
										.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("off")
												.executes(context -> {
													followBuild = false;
													context.getSource().sendFeedback(Component.literal(
															"[Auto Bot] While following I will not change any blocks to travel."));
													return 1;
												})))
								.then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument(
										"target", StringArgumentType.greedyString())
										.executes(context -> {
											startFollow(Minecraft.getInstance(),
													StringArgumentType.getString(context, "target"));
											return 1;
										})))
						.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("wood")
								.then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument(
										"amount", IntegerArgumentType.integer(0, 2304))
										.executes(context -> {
											ResourcePlanner.setWoodTarget(
													IntegerArgumentType.getInteger(context, "amount"));
											context.getSource().sendFeedback(Component.literal(
													"[Auto Bot] Wood target set to "
															+ ResourcePlanner.woodTarget() + " logs."));
											return 1;
										})))
						.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("ore")
								.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("stop")
										.executes(context -> {
											stopOreTask(Minecraft.getInstance(), "Ore task cancelled by command.");
											return 1;
										}))
								.then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument(
										"type", StringArgumentType.word())
										.suggests((context, builder) -> SharedSuggestionProvider.suggest(
												java.util.Arrays.stream(OreType.values()).map(OreType::id), builder))
										.then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument(
												"amount", IntegerArgumentType.integer(1, 2304))
												.executes(context -> {
													OreType type = OreCatalog.parse(
															StringArgumentType.getString(context, "type"));
													if (type == null) {
														context.getSource().sendError(Component.literal(
																"[Auto Bot] Unknown ore. Use: any, coal, copper, iron, lapis, gold, redstone, diamond, emerald."));
														return 0;
													}
													startOreTask(Minecraft.getInstance(), type,
															IntegerArgumentType.getInteger(context, "amount"));
													return 1;
												}))))
						.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("food")
								.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("stop")
										.executes(context -> {
											stopFoodTask(Minecraft.getInstance(), "Food task cancelled by command.");
											return 1;
										}))
								.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("source")
										.then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument(
												"source", StringArgumentType.word())
												.suggests((context, builder) -> SharedSuggestionProvider.suggest(
														java.util.Arrays.stream(FoodSource.values()).map(FoodSource::id), builder))
												.executes(context -> {
													FoodSource source = FoodCatalog.parseSource(
															StringArgumentType.getString(context, "source"));
													if (source == null) {
														context.getSource().sendError(Component.literal(
																"[Auto Bot] Unknown food source. Use: hunt, fruit or farm."));
														return 0;
													}
													foodSource = source;
													resetFoodSearch();
													context.getSource().sendFeedback(Component.literal(
															"[Auto Bot] Food source set to " + source.id() + "."));
													return 1;
												})))
								.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("auto")
										.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("on")
												.executes(context -> {
													foodAuto = true;
													context.getSource().sendFeedback(Component.literal(
															"[Auto Bot] I will gather food by myself when it runs low."));
													return 1;
												}))
										.then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("off")
												.executes(context -> {
													foodAuto = false;
													context.getSource().sendFeedback(Component.literal(
															"[Auto Bot] Automatic food gathering is off."));
													return 1;
												})))
								.then(RequiredArgumentBuilder.<FabricClientCommandSource, Integer>argument(
										"amount", IntegerArgumentType.integer(1, 256))
										.executes(context -> {
											startFoodTask(Minecraft.getInstance(),
													IntegerArgumentType.getInteger(context, "amount"));
											return 1;
										})))));
		// ตอนบอทเปิดกระเป๋า/โต๊ะคราฟต์/เตา เกมไม่ส่งปุ่มลัดให้ จึงต้องดักปุ่มหยุดฉุกเฉินจากหน้าต่างเอง
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (!(screen instanceof AbstractContainerScreen<?>)) return;
			ScreenKeyboardEvents.afterKeyPress(screen).register((current, key) -> {
				if (autoMode && emergencyStopKey.matches(key)) screenStopRequested = true;
			});
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			onClientTick(client);
			holdJumpInWater(client);
			guardBystanders(client);
			// ก้าวที่ตัวนำทางตรวจแล้วว่าปลอดภัย (ลงที่ต่ำ/ย่อตัวริมขอบ) ไม่ต้องให้ด่านกันตกหยุด
			if (autoMode && client.player != null && client.player.isAlive() && !TRAVEL.isTrustedStep()) {
				LedgeGuard.apply(client);
			} else {
				LedgeGuard.release(client);
			}
		});
	}

	private static boolean takeScreenStopRequest() {
		boolean requested = screenStopRequested;
		screenStopRequested = false;
		return requested;
	}

	/**
	 * การต่อสู้และล่าสัตว์โจมตีเป้าหมายโดยตรง ปุ่มซ้ายที่กดค้างจึงใช้ขุดบล็อกเท่านั้น
	 * ถ้ามีสิ่งมีชีวิตบังอยู่ (เช่น คนที่ตาม) ต้องปล่อยปุ่ม ไม่งั้นจะตีเขา
	 * ปุ่มขวาตอนยกโล่ก็เช่นกัน คลิกขวาใส่ชาวบ้านจะเปิดหน้าต่างแลกของ
	 */
	private static void guardBystanders(Minecraft client) {
		if (!autoMode || !isAimingAtEntity(client)) return;
		client.options.keyAttack.setDown(false);
		if (shieldUp && !(((EntityHitResult) client.hitResult).getEntity() instanceof Enemy)) {
			client.options.keyUse.setDown(false);
		}
	}

	private static boolean isAimingAtEntity(Minecraft client) {
		return client.hitResult instanceof EntityHitResult;
	}

	/**
	 * ทำหลังพฤติกรรมทุกแบบตัดสินใจเสร็จ (ไม่ว่า onClientTick จะ return ออกทางไหน):
	 * ถ้าเท้าอยู่ในน้ำและกำลังกดเดิน ให้ "กดกระโดดค้าง" จนกว่าจะพ้นน้ำ
	 *
	 * ในน้ำ ปุ่มกระโดดไม่ใช่การกระโดด แต่เป็นการว่ายขึ้นทีละนิดทุก tick ที่กดอยู่
	 * โค้ดเดินปกติกดกระโดดแค่ 1 tick (และเฉพาะตอน onGround) จึงลอยขึ้นนิดเดียวแล้วจมกลับ
	 * ปีนขึ้นตลิ่งไม่ได้ การกดค้างพร้อมเดินหน้าชนตลิ่งจะทำให้เกมดันตัวขึ้นจากน้ำได้เอง
	 */
	private static void holdJumpInWater(Minecraft client) {
		var player = client.player;
		if (!autoMode || player == null || !player.isAlive() || !player.isInWater()) return;
		// ตัวนำทางกำลังดำน้ำตามคน (มันคุมอากาศและพาขึ้นเอง)
		if (TRAVEL.isDiving()) return;
		// ตอนเดินตามให้ลอยตัวไว้เสมอแม้ยืนรอ และใกล้หมดอากาศต้องว่ายขึ้นทุกกรณี
		if (!client.options.keyUp.isDown() && followQuery == null && player.getAirSupply() > 120) return;
		client.options.keyJump.setDown(true);
		// sprint ตอนหัวจมน้ำ = ท่าว่ายดำน้ำตามมุมกล้อง จะพาจมลง ไม่ใช่ขึ้นฝั่ง
		if (player.isUnderWater()) client.options.keySprint.setDown(false);
	}

	private static void onClientTick(Minecraft client) {
		releaseBackOff(client);
		TRAVEL.releaseKeys(client);
		while (toggleKey.consumeClick()) {
			if (client.getSingleplayerServer() == null || client.player == null) {
				message(client, "Automatic mode is available in Singleplayer only.");
				continue;
			}
			autoMode = !autoMode;
			if (autoMode) {
				runTicks = 0;
				startLogs = countLogs(client);
				startOreItems = countOreItems(client);
				engagedMobs = 0;
				defeatedMobs = 0;
				reportActive = true;
				woodScanCooldown = 0;
				woodSearchRadius = 16;
				blockedTicks = 0;
				woodAttackTicks = 0;
				itemChaseTicks = 0;
				unreachableLogs.clear();
				ignoredItems.clear();
				pillarBase = null;
				scaffoldDigTarget = null;
				swimTarget = null;
				swimNoticeSent = false;
				badShores.clear();
				unreachableOres.clear();
				stuckAnchor = null;
				stuckStreak = 0;
				stuckEvents = 0;
				unstuckTicks = 0;
				idleTicks = 0;
				detourTicks = 0;
				pillarFailures = 0;
				climbNoticeLog = null;
				resetMineState();
				resetFoodSearch();
				ignoredAnimals.clear();
				ignoredForage.clear();
				cookFailures = 0;
				breadFailures = 0;
				unstuckDigTarget = null;
				targetOre = null;
				targetWood = null;
				targetMob = null;
				targetItem = null;
				targetItemStack = null;
				targetItemCountBefore = 0;
				itemCollectionStatus = ItemCollectionStatus.NONE;
				autoEating = false;
				previousFoodSlot = -1;
				foodNoticeCooldown = 0;
				toolNoticeCooldown = 0;
				respawnCooldown = 0;
				deathRecoveryPending = false;
				criticalJumpTicks = 0;
				rlActionTicks = 0;
				activeRlAction = null;
				TRAVEL.reset();
				portalTarget = null;
				currentDimension = null;
				gearCraftTick = 0;
				gearCrafting = null;
				hadPickaxe = false;
				workScanTick = 0;
				leaderRestSpot = null;
				arrivedBeside = false;
				resetSurvival();
				clearPath();
				RL_EPISODE.reset();
				try {
					RL_AGENT.load(Path.of("run", "auto-bot-q-table.tsv"));
				} catch (IOException exception) {
					chatMessage(client, "Could not load RL Q-table: " + exception.getMessage());
				}
				chatMessage(client, "The system is running.");
				message(client, "Automatic mode enabled: moving, gathering wood, defending, and mining.");
			} else {
				stopInputs(client);
				Shelter.reset();
				finishRun(client, "Stopped by user.");
				message(client, "Automatic mode disabled.");
			}
		}
		while (emergencyStopKey.consumeClick() || takeScreenStopRequest()) {
			autoMode = false;
			targetOre = null;
			targetWood = null;
			targetMob = null;
			targetItem = null;
			targetItemStack = null;
			targetItemCountBefore = 0;
			itemCollectionStatus = ItemCollectionStatus.NONE;
			pillarBase = null;
			scaffoldDigTarget = null;
			detourTicks = 0;
			unstuckTicks = 0;
			pillarFailures = 0;
			stopEating(client, false);
			resetSurvival();
			TRAVEL.reset();
			CookingManager.reset();
			clearPath();
			stopInputs(client);
			finishRun(client, "Emergency stop.");
			message(client, "Emergency stop: automatic control disabled.");
		}

		if (autoMode && reportActive && (client.player == null || client.level == null || client.getSingleplayerServer() == null)) {
			autoMode = false;
			Shelter.reset();
			stopInputs(client);
			finishRun(client, "World closed or Singleplayer session ended.");
			return;
		}
		if (!autoMode || client.player == null || client.level == null || client.getSingleplayerServer() == null) {
			return;
		}
		if (!client.player.isAlive()) {
			handleDeathAndRespawn(client);
			return;
		}
		deathRecoveryPending = false;
		handleDimensionChange(client);
		latestPerception = PerceptionSnapshot.capture(client);
		runTicks++;
		checkToolDurability(client);
		// เดิมแจ้งทุก 1 วินาที ทำให้แชทรกจนมองไม่เห็นข้อความสำคัญ (เช่น แจ้งว่าติด) จึงลดเหลือทุก 60 วินาที
		if (runTicks % 1200 == 0) {
			chatMessage(client, "The system is running: " + elapsedSeconds() + " seconds.");
		}
		if (autoEating && client.player.getFoodData().getFoodLevel() >= 20) stopEating(client, true);
		if (targetMob != null && !targetMob.isAlive()) {
			defeatedMobs++;
			targetMob = null;
			criticalJumpTicks = 0;
		}
		List<LivingEntity> hostiles = findHostiles(client);
		LivingEntity nearbyHostile = hostiles.isEmpty() ? null : hostiles.get(0);
		if (nearbyHostile != null && nearbyHostile != targetMob) {
			engagedMobs++;
		}
		targetMob = nearbyHostile;
		// อยู่ในน้ำลึกหรือลาวา: A* หาทางไม่ได้เพราะไม่มีพื้นให้ยืน จึงต้องว่ายเข้าฝั่งก่อนทำอย่างอื่น
		// ตอนเดินตาม ตัวนำทางว่ายน้ำไปหาเป้าหมายเอง (ลาวายังต้องรีบขึ้นฝั่ง)
		if (needsToSwim(client) && (followQuery == null || client.player.isInLava())) {
			Shelter.reset();
			handleSwimming(client);
			return;
		}
		if (swimNoticeSent) {
			swimNoticeSent = false;
			swimTarget = null;
			badShores.clear();
		}
		if (!isCrafting() && !CookingManager.isBusy()) {
			if (runTicks % 20 == 0) ArmorEquipper.equipOne(client);
			if (runTicks % 10 == 5) CombatGear.equipOffhand(client);
		}
		// เอาตัวรอดมาก่อนทุกอย่าง รวมถึง watchdog (ท่าแก้อาการติดไม่สนใจมอนสเตอร์)
		if (runSurvivalStep(client, hostiles)) {
			unstuckTicks = 0;
			unstuckDigTarget = null;
			stuckAnchor = null;
			idleTicks = 0;
			followWaiting = false;
			return;
		}
		// ตรวจอาการติดจากผลของ tick ที่แล้ว (ปุ่มที่กดไว้ + ตำแหน่งตอนนี้) ถ้ากำลังแก้อาการติดอยู่ให้ทำต่อ
		if (craftMissingGear(client)) return;
		// ตอนเดินตาม ตัวนำทางแก้อาการติดเอง watchdog ใช้เฉพาะตอนแวะทำงาน
		if (followQuery != null) {
			runFollowStep(client);
			return;
		}
		if (updateStuckWatchdog(client)) return;
		RlAction action = chooseRlAction(client);
		// เก็บท่อนไม้/แร่ที่หล่นก่อนตีต้นถัดไป ไม่งั้นของที่ตัดได้จะตกค้างอยู่บนพื้น
		// ห้ามวิ่งไปเก็บของตอนยืนบนเสา ไม่งั้นจะเดินตกเสา
		boolean onPillar = pillarBase != null || isOnOwnScaffold(client);
		boolean collecting = action == RlAction.FOLLOW_COMMAND || action == RlAction.GATHER
				|| ((oreTask != null || foodTaskActive()) && action == RlAction.MINE);
		if (collecting && !onPillar) {
			if (targetItem == null || !targetItem.isAlive()) {
				targetItem = findNearbyItem(client);
				itemChaseTicks = 0;
				if (targetItem != null) {
					targetItemStack = targetItem.getItem().copy();
					targetItemCountBefore = countMatchingItems(client, targetItemStack);
					itemCollectionStatus = ItemCollectionStatus.APPROACHING;
				}
			} else if (++itemChaseTicks > 200) {
				// เก็บไม่ได้ภายใน 10 วินาที (ตกน้ำ/ติดหลุม) ข้ามชิ้นนี้ไป
				ignoredItems.add(targetItem.getId());
				targetItem = null;
				targetItemStack = null;
				itemCollectionStatus = ItemCollectionStatus.INACCESSIBLE;
				clearPath();
			}
			if (targetItem != null) {
				handleItem(client);
				return;
			}
		}
		// เตรียมบล็อกไว้ก่อที่หลบภัยก่อนเริ่มงาน (ตอนโดนล้อมแล้วหาไม่ทัน)
		if (!onPillar && !isCrafting() && !CookingManager.isBusy() && stockShelterBlocks(client)) return;
		// อาหารมาก่อนงานอื่น (หิวตายก่อนขุดแร่เสร็จไม่ได้)
		if ((action == RlAction.FOLLOW_COMMAND || action == RlAction.GATHER || action == RlAction.MINE)
				&& runFoodTask(client)) return;
		if (oreTask != null && (action == RlAction.FOLLOW_COMMAND || action == RlAction.GATHER
				|| action == RlAction.MINE)) {
			runOreTask(client);
			return;
		}
		if (action == RlAction.FOLLOW_COMMAND || action == RlAction.GATHER) {
			if (runGatherStep(client, false)) return;
		}
		if (action == RlAction.FOLLOW_COMMAND || action == RlAction.MINE) {
			runMiningStep(client);
			return;
		}
		stopInputs(client);
	}

	// ===================== Watchdog: ตรวจและแก้อาการติด =====================

	/**
	 * ตรวจอาการติด 2 แบบ แล้วแก้ให้อัตโนมัติ:
	 * 1) "กดเดินแต่ไม่ไปไหน" — กด W อยู่แต่ตำแหน่งแนวราบขยับไม่ถึง 1 บล็อกใน 2.5 วินาที
	 *    (รวมถึงลูปกระโดดชนกำแพง เพราะวัดเฉพาะแนวราบ การกระโดดขึ้นลงไม่นับว่าเคลื่อนที่)
	 * 2) "ยืนนิ่งไม่ทำอะไร" — ไม่ได้กดปุ่มใดเลยนาน 10 วินาที
	 * @return true ถ้า tick นี้กำลังทำท่าแก้อาการติด (ไม่ต้องทำพฤติกรรมอื่น)
	 */
	private static boolean updateStuckWatchdog(Minecraft client) {
		var player = client.player;
		if (unstuckTicks > 0) {
			unstuckTicks--;
			performUnstuck(client);
			return true;
		}
		// อยู่บนเสา/กำลังต่อเสา/กำลังคราฟต์ เป็นการยืนนิ่งที่ตั้งใจ ไม่นับว่าติด
		boolean intentionalStill = pillarBase != null || isOnOwnScaffold(client) || isCrafting() || CookingManager.isBusy()
				|| autoEating || followWaiting || player.containerMenu != player.inventoryMenu;
		var o = client.options;
		boolean anyInput = o.keyUp.isDown() || o.keyAttack.isDown() || o.keyUse.isDown() || o.keyJump.isDown();
		if (!anyInput && !intentionalStill && player.onGround()) {
			if (++idleTicks >= 200) {
				idleTicks = 0;
				String blamed = blameCurrentTarget(client);
				chatMessage(client, "Idle for 10 seconds (" + blamed + "). Dropping the current task.");
				stuckEvents++;
			}
		} else {
			idleTicks = 0;
		}

		Vec3 position = player.position();
		boolean tryingToMove = o.keyUp.isDown() && !intentionalStill;
		double dx = stuckAnchor == null ? 0 : position.x - stuckAnchor.x;
		double dz = stuckAnchor == null ? 0 : position.z - stuckAnchor.z;
		if (!tryingToMove || stuckAnchor == null || dx * dx + dz * dz > 1.0) {
			stuckAnchor = position;
			stuckAnchorTick = runTicks;
			return false;
		}
		if (runTicks - stuckAnchorTick < 50) return false;

		// ติดแล้ว: ถ้าติดซ้ำภายใน 30 วินาที ให้เลิกเป้าหมายปัจจุบัน (เป้าหมายนั้นน่าจะเข้าไม่ถึงจริง)
		stuckEvents++;
		stuckStreak = runTicks - lastStuckTick < 600 ? stuckStreak + 1 : 1;
		lastStuckTick = runTicks;
		stuckAnchor = position;
		stuckAnchorTick = runTicks;
		// มีบล็อกขวางข้างหน้าที่ทุบได้: ทุบออกเลย (มือเปล่าก็ทุบได้ทุกบล็อก ยกเว้น bedrock)
		BlockPos blocker = findBreakableBlocker(client);
		if (blocker != null) {
			unstuckDigTarget = blocker;
			unstuckDigTicks = 0;
			unstuckYaw = player.getYRot();
			unstuckTicks = 15;
			chatMessage(client, "Stuck: " + blockPath(client.level, blocker) + " is in the way. Breaking it to get out.");
			performUnstuck(client);
			return true;
		}
		String reason = stuckStreak >= 2 ? blameCurrentTarget(client) : "retrying";
		chatMessage(client, "Stuck: walking but not moving for 2.5 seconds (" + reason + "). Backing off.");
		clearPath();
		detourTicks = 0;
		// หมุนสลับซ้าย/ขวา และถอยหลังเมื่อติดหลายครั้ง เพื่อไม่ให้แก้ด้วยท่าเดิมซ้ำๆ
		float turn = switch (stuckStreak % 3) {
			case 1 -> 90.0F;
			case 2 -> -90.0F;
			default -> 180.0F;
		};
		unstuckYaw = player.getYRot() + turn;
		unstuckTicks = 15;
		performUnstuck(client);
		return true;
	}

	/** เดินไปทาง unstuckYaw สั้นๆ: กระโดดเฉพาะเมื่อมีขั้นให้ขึ้นจริง และไม่เดินตกหน้าผา */
	private static void performUnstuck(Minecraft client) {
		var player = client.player;
		var level = client.level;
		if (unstuckDigTarget != null) {
			if (isEmptyCollision(level, unstuckDigTarget)) {
				unstuckDigTarget = findBreakableBlocker(client); // ทุบหัวแล้ว: ทุบช่องเท้าต่อถ้ายังขวาง
				unstuckDigTicks = 0;
			} else if (++unstuckDigTicks > 300) {
				chatMessage(client, "Could not break " + blockPath(level, unstuckDigTarget) + " in 15 seconds. Turning away.");
				unstuckDigTarget = null;
				unstuckYaw = player.getYRot() + 90.0F;
			}
			if (unstuckDigTarget != null) {
				unstuckTicks = Math.max(unstuckTicks, 2); // ทุบให้เสร็จก่อนค่อยเดิน
				faceBlock(client, unstuckDigTarget);
				client.options.keyUp.setDown(false);
				client.options.keySprint.setDown(false);
				client.options.keyJump.setDown(false);
				selectToolForBlock(client, level.getBlockState(unstuckDigTarget));
				client.options.keyAttack.setDown(true);
				return;
			}
		}
		player.setYRot(unstuckYaw);
		player.setXRot(0.0F);
		BlockPos feet = standingCell(client);
		BlockPos ahead = feet.relative(player.getDirection());
		boolean walkable = canStandAt(level, ahead) || canStandAt(level, ahead.below());
		boolean step = !walkable && canStepUp(level, feet, ahead);
		client.options.keyAttack.setDown(false);
		client.options.keySprint.setDown(false);
		if (player.isInWater()) {
			client.options.keyUp.setDown(true);
			client.options.keyJump.setDown(true);
		} else if (walkable || step) {
			client.options.keyUp.setDown(true);
			client.options.keyJump.setDown(step && player.onGround());
		} else {
			// ทิศนี้ก็ตัน: หมุนต่ออีก 90° แล้วลองใหม่ tick หน้า
			client.options.keyUp.setDown(false);
			client.options.keyJump.setDown(false);
			unstuckYaw += 90.0F;
		}
	}

	/** เลิกเป้าหมายที่ทำให้ติด และจำไว้ไม่ให้เลือกซ้ำ คืนชื่อเป้าหมายไว้แสดงในแชท */
	private static String blameCurrentTarget(Minecraft client) {
		clearPath();
		if (client.player.isInWater() && swimTarget != null) {
			badShores.add(swimTarget);
			swimTarget = null;
			return "shore unreachable";
		}
		// ติดตอนไล่/หนีมอนสเตอร์ (เช่น มีรั้วกั้น) ไม่เกี่ยวกับต้นไม้หรือของ อย่าทิ้งเป้าหมายอื่น
		if (targetMob != null) return "mob behind an obstacle";
		if (targetAnimal != null) {
			ignoredAnimals.add(targetAnimal.getId());
			targetAnimal = null;
			return "animal unreachable";
		}
		if (targetForage != null) {
			giveUpForage();
			return "food unreachable";
		}
		if (targetItem != null) {
			ignoredItems.add(targetItem.getId());
			targetItem = null;
			targetItemStack = null;
			itemCollectionStatus = ItemCollectionStatus.INACCESSIBLE;
			return "item unreachable";
		}
		if (scaffoldDigTarget != null) {
			scaffoldDigTarget = null;
			return "dirt unreachable";
		}
		if (targetWood != null) {
			unreachableLogs.add(targetWood);
			targetWood = null;
			pillarBase = null;
			woodAttackTicks = 0;
			blockedTicks = 0;
			return "tree unreachable";
		}
		if (targetOre != null) {
			unreachableOres.add(targetOre);
			targetOre = null;
			return "ore unreachable";
		}
		if (followQuery != null) return "cannot reach the one I am following";
		if (oreTask != null && mineDirection != null) {
			mineDirection = mineDirection.getClockWise();
			mineLegSteps = 0;
			return "tunnel blocked";
		}
		return "exploring";
	}

	private static boolean isCrafting() {
		return CraftingManager.isBusy();
	}

	/**
	 * ช่องที่ "เท้ายืนอยู่จริง" สำหรับใช้คำนวณเส้นทาง
	 * blockPosition() ใช้ไม่ได้ตรงๆ เมื่อยืนบนบล็อกที่ไม่เต็มก้อน (แผ่นหิน ทางเดินดิน หิมะ ฟาร์ม)
	 * เพราะเท้าจะอยู่ในช่องของบล็อกนั้นเอง และตอนลอยตัวหลังกระโดดเท้าจะอยู่สูงกว่าพื้น 1 ช่อง
	 */
	private static BlockPos standingCell(Minecraft client) {
		BlockPos feet = client.player.blockPosition();
		if (canStandAt(client.level, feet)) return feet;
		if (canStandAt(client.level, feet.above())) return feet.above();
		if (canStandAt(client.level, feet.below())) return feet.below();
		return feet;
	}

	/** เลือก action ที่อนุญาตในสถานะปัจจุบัน แล้วฝึกจากรางวัลของช่วงก่อนหน้า */
	private static RlAction chooseRlAction(Minecraft client) {
		var player = client.player;
		boolean needsWood = oreTask == null && !foodTaskActive() && ResourcePlanner.needsMoreWood(countLogs(client));
		List<RlAction> legal = new ArrayList<>();
		int food = player.getFoodData().getFoodLevel();
		// การกิน/สู้/หนีตัดสินใน runSurvivalStep แล้ว RL เลือกเฉพาะงานที่ทำตอนปลอดภัย
		legal.add(RlAction.FOLLOW_COMMAND);
		if (needsWood) legal.add(RlAction.GATHER);
		else legal.add(RlAction.MINE);

		boolean mustChoose = activeRlAction == null || rlActionTicks <= 0 || !legal.contains(activeRlAction);
		if (mustChoose) {
			if (activeRlAction != null) {
				boolean completedWoodGoal = activeRlAction == RlAction.GATHER
						&& !ResourcePlanner.needsMoreWood(countLogs(client));
				double reward = REWARD_CALCULATOR.score(player.isAlive(), player.getHealth(), food,
						player.getFoodData().getSaturationLevel(), completedWoodGoal);
				RL_EPISODE.addReward(reward);
			}
			RlCommand command = foodTaskActive() ? RlCommand.KEEP_FED
					: oreTask != null ? RlCommand.MINE_ORE
					: needsWood ? RlCommand.GATHER_WOOD : RlCommand.FOLLOW_USER_COMMAND;
			String context = foodTaskActive() ? "food=" + foodSource.id()
					: oreTask != null ? "ore=" + oreTask.id()
					: "wood-target=" + ResourcePlanner.woodTarget();
			RlState state = RlState.observe(command, latestPerception, player, context);
			activeRlAction = RL_EPISODE.chooseAction(state, legal);
			rlActionTicks = 20;
		}
		rlActionTicks--;
		return activeRlAction;
	}

	/** @param force true = เก็บไม้ต่อแม้ครบเป้าแล้ว (ใช้ตอนต้องการไม้ไปคราฟต์ pickaxe) */
	private static boolean runGatherStep(Minecraft client, boolean force) {
		if (!force && !ResourcePlanner.needsMoreWood(countLogs(client))) return false;
		if (pillarBase == null && tryReplant(client)) return true;
		if (targetWood == null || !isLog(client.level, targetWood)) {
			targetWood = findNearbyLog(client, woodSearchRadius);
			woodAttackTicks = 0;
			if (targetWood != null) rememberTreeBase(client, targetWood);
		}
		if (targetWood != null) {
			woodSearchRadius = 16;
			handleWood(client);
			return true;
		}
		// ตัดต้นนี้หมดแล้วแต่ยังยืนบนเสา: ขุดเสาลงก่อน (ได้ดินคืนด้วย)
		if (isOnOwnScaffold(client)) {
			digDown(client);
			return true;
		}
		if (woodScanCooldown-- <= 0) {
			woodScanCooldown = 20;
			woodSearchRadius = Math.min(96, woodSearchRadius + 16);
			chatMessage(client, "No tree nearby. Searching within " + woodSearchRadius + " blocks.");
		}
		lookDownWhileSearchingForTree(client);
		exploreForward(client);
		return true;
	}

	private static void runMiningStep(Minecraft client) {
		if (isOnOwnScaffold(client)) {
			digDown(client);
			return;
		}
		if (tryReplant(client)) return;
		if (targetWood != null) {
			targetWood = null;
			chatMessage(client, "Wood target reached: " + countLogs(client) + "/"
					+ ResourcePlanner.woodTarget() + " logs.");
		}
		if (scanCooldown-- <= 0 || targetOre == null) {
			scanCooldown = 10;
			targetOre = findNearbyOre(client);
		}
		if (targetOre == null) {
			exploreForward(client);
			client.options.keyAttack.setDown(false);
			return;
		}
		if (client.level.getBlockState(targetOre).isAir()) {
			targetOre = null;
			client.options.keyAttack.setDown(false);
			clearPath();
			return;
		}

		var player = client.player;
		double dx = targetOre.getX() + 0.5 - player.getX();
		double dy = targetOre.getY() + 0.5 - player.getEyeY();
		double dz = targetOre.getZ() + 0.5 - player.getZ();
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (distance > 4.3) {
			NavigationResult result = navigateToInteraction(client, targetOre, 4.0);
			if (result == NavigationResult.MOVING) return;
			if (distance > 4.5) {
				// ไม่มีเส้นทางและตีไม่ถึง: เดิมจะยืนตีลมค้างอยู่ตรงนี้ตลอด
				unreachableOres.add(targetOre);
				targetOre = null;
				clearPath();
				return;
			}
		}
		facePosition(player, dx, dy, dz);
		if (!selectTool(client, "pickaxe")) {
			// ไม่มี pickaxe และไม่ได้กำลังคราฟต์: ข้ามแร่นี้ไปเดินสำรวจต่อ แทนการยืนนิ่ง
			if (!CraftingManager.isWorkingOn("pickaxe")) {
				unreachableOres.add(targetOre);
				targetOre = null;
			}
			return;
		}
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyAttack.setDown(distance <= 4.5);
	}

	// ===================== หาอาหาร (/autobot food) =====================

	private static final int FOOD_LOW_STOCK = 3;
	private static final int FOOD_AUTO_TARGET = 8;

	/** จำนวนอาหารในกระเป๋า: ของกินได้ + ของดิบที่เผาได้ + ข้าวสาลี (3 ต้น = ขนมปัง 1 ก้อน) */
	private static int foodStock(Minecraft client) {
		var inventory = client.player.getInventory();
		int food = BlockPlacer.count(inventory, stack -> {
			String path = BlockPlacer.pathOf(stack);
			return FoodCatalog.isSafeToEat(path) || FoodCatalog.isCookable(path);
		});
		return food + countItemPath(client, "wheat") / 3;
	}

	private static int countItemPath(Minecraft client, String path) {
		return BlockPlacer.count(client.player.getInventory(), stack -> BlockPlacer.pathOf(stack).equals(path));
	}

	private static int rawCookableCount(Minecraft client) {
		return BlockPlacer.count(client.player.getInventory(), stack -> FoodCatalog.isCookable(BlockPlacer.pathOf(stack)));
	}

	private static boolean foodTaskActive() {
		return foodTaskTarget > 0;
	}

	private static void startFoodTask(Minecraft client, int amount) {
		int stock = foodStock(client);
		foodTaskTarget = stock + amount;
		resetFoodSearch();
		cookFailures = 0;
		breadFailures = 0;
		chatMessage(client, "Food task: gather " + amount + " food by " + foodSource.id() + " (have " + stock + ").");
		if (!autoMode) chatMessage(client, "Press , to start the bot.");
	}

	private static void stopFoodTask(Minecraft client, String reason) {
		if (!foodTaskActive()) return;
		foodTaskTarget = 0;
		resetFoodSearch();
		clearPath();
		if (autoMode) stopInputs(client);
		if (reason != null) chatMessage(client, reason);
	}

	private static void resetFoodSearch() {
		targetAnimal = null;
		targetForage = null;
		forageTicks = 0;
		huntTicks = 0;
		foodSearchTicks = 0;
		foodScanCooldown = 0;
	}

	/** อาหารใกล้หมด: เริ่มหาเอง (ไม่เริ่มตอนอยู่ใต้ดิน เพราะไม่มีสัตว์หรือพืชให้หา) */
	private static void checkAutoFood(Minecraft client) {
		if (!foodAuto || foodTaskActive() || runTicks < foodAutoRetryTick) return;
		int stock = foodStock(client);
		boolean starving = client.player.getFoodData().getFoodLevel() <= 6 && stock == 0;
		if (stock >= FOOD_LOW_STOCK && !starving) return;
		if (!client.level.canSeeSky(client.player.blockPosition().above())) {
			oreNotice(client, "Food is low (" + stock + " left) but I am underground. Bring food or take me to the surface.");
			return;
		}
		foodTaskTarget = Math.max(FOOD_AUTO_TARGET, stock + 1);
		resetFoodSearch();
		chatMessage(client, "Food is low (" + stock + " left). Gathering food by " + foodSource.id() + ".");
	}

	/**
	 * ลำดับงานอาหารในแต่ละ tick:
	 * [1] ของในเตาสุกแล้ว → กลับไปเก็บ  [2] มีข้าวสาลี 3 ต้น → อบขนมปัง
	 * [3] อาหารครบแล้ว → เอาของดิบไปเผา แล้วจบงาน  [4] ยังไม่ครบ → หาจากแหล่งที่ผู้เล่นเลือก
	 * @return true ถ้า tick นี้ใช้ไปกับเรื่องอาหาร
	 */
	private static boolean runFoodTask(Minecraft client) {
		if (isOnOwnScaffold(client)) return false;
		if (cookFurnace != null && runTicks >= cookReadyTick) return tendFurnace(client);
		checkAutoFood(client);
		if (!foodTaskActive()) return false;

		if (countItemPath(client, "wheat") >= 3 && breadFailures < 3) {
			CraftingManager.CraftingStatus status = craftAtTable(client, "bread", false);
			if (status == CraftingManager.CraftingStatus.WORKING) return true;
			if (++breadFailures >= 3) chatMessage(client, "Could not bake bread (need a crafting table or planks).");
		}
		int stock = foodStock(client);
		if (stock >= foodTaskTarget) {
			if (cookFurnace == null && rawCookableCount(client) > 0 && cookFailures < 3 && startCooking(client)) return true;
			stopFoodTask(client, "Food task complete: " + stock + " food in inventory"
					+ (cookFurnace != null ? ", the rest is cooking in the furnace." : "."));
			return false;
		}
		// หาไม่เจอนาน 60 วินาที: เลิกก่อน แล้วค่อยลองใหม่อีก 2 นาที (ไม่เดินวนหาไปตลอด)
		if (targetAnimal == null && targetForage == null && ++foodSearchTicks > 1200) {
			foodAutoRetryTick = runTicks + 2400;
			stopFoodTask(client, "Could not find food by " + foodSource.id()
					+ " for 60 seconds. Try another source with /autobot food source <hunt|fruit|farm>.");
			return false;
		}
		switch (foodSource) {
			case HUNT -> huntStep(client);
			case FRUIT -> forageStep(client);
			case FARM -> farmStep(client);
		}
		return true;
	}

	// ---- ล่าสัตว์ ----

	private static void huntStep(Minecraft client) {
		var player = client.player;
		if (targetAnimal == null || !targetAnimal.isAlive()) {
			targetAnimal = findHuntTarget(client);
			huntTicks = 0;
			if (targetAnimal == null) {
				oreNotice(client, "No animals to hunt nearby. Exploring to find some.");
				player.setXRot(0.0F);
				exploreForward(client);
				return;
			}
			foodSearchTicks = 0;
		}
		if (++huntTicks > 600) {
			ignoredAnimals.add(targetAnimal.getId());
			targetAnimal = null;
			clearPath();
			return;
		}
		double dx = targetAnimal.getX() - player.getX();
		double dz = targetAnimal.getZ() - player.getZ();
		double distance = player.distanceTo(targetAnimal);
		if (distance > 2.8) {
			// มองเห็นและอยู่ใกล้: วิ่งตรงเข้าไป (สัตว์วิ่งหนีตลอด คำนวณ A* ใหม่ทุก tick จะหนักเกินไป)
			if (distance < 10.0 && player.hasLineOfSight(targetAnimal)) {
				clearPath();
				moveToward(client, dx, dz);
			} else if (navigateToInteraction(client, targetAnimal.blockPosition(), 2.5) != NavigationResult.MOVING) {
				moveToward(client, dx, dz);
			}
			return;
		}
		faceEntity(player, targetAnimal);
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(false);
		selectWeapon(client);
		if (player.getAttackStrengthScale(0.5F) >= 0.9F) {
			client.gameMode.attack(player, targetAnimal);
			player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
		}
	}

	/** สัตว์ตัวโตที่ใกล้ที่สุด: ไม่ล่าลูกสัตว์ สัตว์ที่มีชื่อ/ผูกเชือก และเหลือพ่อแม่พันธุ์ไว้ชนิดละ 2 ตัว */
	private static LivingEntity findHuntTarget(Minecraft client) {
		var player = client.player;
		List<LivingEntity> animals = client.level.getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(32.0),
				entity -> entity.isAlive() && FoodCatalog.isHuntable(entityPath(entity)));
		LivingEntity best = null;
		double bestDistance = Double.MAX_VALUE;
		for (LivingEntity animal : animals) {
			if (animal.isBaby() || animal.hasCustomName() || ignoredAnimals.contains(animal.getId())
					|| !withinLeash(animal.blockPosition())) continue;
			if (animal instanceof net.minecraft.world.entity.Leashable leashable && leashable.isLeashed()) continue;
			long adults = animals.stream().filter(other -> other.getType() == animal.getType() && !other.isBaby()).count();
			if (adults <= 2) continue;
			double distance = animal.distanceToSqr(player);
			if (distance < bestDistance) {
				best = animal;
				bestDistance = distance;
			}
		}
		return best;
	}

	private static String entityPath(LivingEntity entity) {
		return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
	}

	/** ดาบก่อน แล้วขวาน ถ้าไม่มีหรือใกล้พังให้ใช้มือเปล่า */
	private static void selectWeapon(Minecraft client) {
		var player = client.player;
		for (String tool : new String[]{"sword", "axe"}) {
			if (InventoryManager.findBestToolSlot(player, tool) < 0) {
				// อาวุธอยู่ในกระเป๋าด้านใน: ย้ายขึ้น hotbar ก่อน
				BlockPlacer.prepareHotbar(client, stack -> BlockPlacer.pathOf(stack).endsWith("_" + tool));
			}
			int slot = InventoryManager.findBestToolSlot(player, tool);
			if (slot >= 0 && !InventoryManager.isAlmostBroken(player.getInventory().getItem(slot))) {
				player.getInventory().setSelectedSlot(slot);
				return;
			}
		}
		selectHandSlot(client);
	}

	// ---- เก็บผลไม้/พืชป่า ----

	private static void forageStep(Minecraft client) {
		var level = client.level;
		if (targetForage != null && !isForageReady(level, targetForage)) {
			targetForage = null;
			foodScanCooldown = 0; // เก็บเสร็จ: สแกนหาต้นถัดไปทันที
			client.options.keyAttack.setDown(false);
		}
		if (targetForage == null) {
			if (foodScanCooldown-- <= 0) {
				foodScanCooldown = 20;
				targetForage = findBlockNearby(client, 16, 6, pos -> isForageReady(level, pos));
				forageTicks = 0;
			}
			if (targetForage == null) {
				oreNotice(client, "No ripe berries, glow berries or melons nearby. Exploring.");
				client.player.setXRot(0.0F);
				exploreForward(client);
				return;
			}
			foodSearchTicks = 0;
		}
		if (++forageTicks > 400 || approachForage(client, targetForage)) {
			if (forageTicks > 400) giveUpForage();
			return;
		}
		String path = blockPath(level, targetForage);
		faceBlock(client, targetForage);
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		if (path.equals("melon")) {
			// แตงโมทุบแล้วได้ชิ้นแตงโม (ใช้ขวานเร็วกว่า ถ้าไม่มีก็มือเปล่า)
			selectToolForBlock(client, level.getBlockState(targetForage));
			client.options.keyAttack.setDown(true);
		} else {
			// เบอร์รี่: คลิกขวาที่พุ่มเพื่อเก็บ พุ่มจะโตใหม่ได้อีก (ไม่ต้องทุบทิ้ง)
			client.options.keyAttack.setDown(false);
			selectHandSlot(client);
			if (forageUseCooldown-- <= 0) {
				forageUseCooldown = 5;
				useBlock(client, targetForage);
			}
		}
	}

	private static boolean isForageReady(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		if (ignoredForage.contains(pos)) return false;
		BlockState state = level.getBlockState(pos);
		String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		return switch (path) {
			case "sweet_berry_bush" -> intProperty(state, "age") >= 2;
			case "cave_vines", "cave_vines_plant" -> booleanProperty(state, "berries");
			case "melon" -> true;
			default -> false;
		};
	}

	// ---- เก็บเกี่ยวฟาร์ม ----

	private static void farmStep(Minecraft client) {
		var level = client.level;
		if (tryReplantCrop(client)) return;
		if (targetForage != null && !isMatureCrop(level, targetForage)) {
			targetForage = null;
			foodScanCooldown = 0;
			client.options.keyAttack.setDown(false);
		}
		if (targetForage == null) {
			if (foodScanCooldown-- <= 0) {
				foodScanCooldown = 20;
				targetForage = findBlockNearby(client, 16, 4, pos -> isMatureCrop(level, pos));
				forageTicks = 0;
				if (targetForage != null) {
					// จำแปลงไว้ปลูกคืนหลังเก็บเกี่ยว
					harvestedCrops.put(targetForage.immutable(), FoodCatalog.seedFor(blockPath(level, targetForage)));
				}
			}
			if (targetForage == null) {
				boolean farmNearby = findBlockNearby(client, 16, 4, pos -> FoodCatalog.isCrop(blockPath(level, pos))) != null;
				foodAutoRetryTick = runTicks + 2400;
				stopFoodTask(client, farmNearby
						? "Crops are not ripe yet. I will check the farm again later."
						: "No farm within 16 blocks. Plant wheat, carrots, potatoes or beetroot on farmland first.");
				return;
			}
			foodSearchTicks = 0;
		}
		if (++forageTicks > 400 || approachForage(client, targetForage)) {
			if (forageTicks > 400) giveUpForage();
			return;
		}
		faceBlock(client, targetForage);
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false); // ห้ามกระโดดในฟาร์ม: ตกลงบนดินไถจะเหยียบแปลงพัง
		selectHandSlot(client);
		client.options.keyAttack.setDown(true); // พืชที่โตเต็มที่แตกในครั้งเดียว
	}

	private static boolean isMatureCrop(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		if (ignoredForage.contains(pos)) return false;
		BlockState state = level.getBlockState(pos);
		if (!FoodCatalog.isCrop(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath())) return false;
		int age = intProperty(state, "age");
		return age >= 0 && age == maxIntProperty(state, "age");
	}

	/** แปลงที่เก็บเกี่ยวแล้วและมีเมล็ด: ปลูกคืน (คลิกขวาด้วยเมล็ดบนดินไถ) */
	private static boolean tryReplantCrop(Minecraft client) {
		var level = client.level;
		var player = client.player;
		for (var entry : new ArrayList<>(harvestedCrops.entrySet())) {
			BlockPos crop = entry.getKey();
			String seed = entry.getValue();
			if (crop.equals(targetForage)) continue; // ยังเก็บเกี่ยวไม่เสร็จ
			if (seed == null || !blockPath(level, crop.below()).equals("farmland")
					|| FoodCatalog.isCrop(blockPath(level, crop))) {
				harvestedCrops.remove(crop); // ดินไถหาย หรือมีพืชปลูกอยู่แล้ว
				continue;
			}
			if (!level.getBlockState(crop).isAir() || countItemPath(client, seed) == 0
					|| crop.distSqr(player.blockPosition()) > 24 * 24) continue;
			double dx = crop.getX() + 0.5 - player.getX();
			double dy = crop.getY() - player.getEyeY();
			double dz = crop.getZ() + 0.5 - player.getZ();
			if (Math.sqrt(dx * dx + dy * dy + dz * dz) > 4.0) {
				NavigationResult route = navigateToInteraction(client, crop, 3.5);
				if (route == NavigationResult.MOVING) return true;
				if (route == NavigationResult.NO_PATH) {
					harvestedCrops.remove(crop);
					continue;
				}
			}
			int slot = BlockPlacer.prepareHotbar(client, stack -> BlockPlacer.pathOf(stack).equals(seed));
			if (slot < 0) continue;
			stopInputs(client);
			facePosition(player, dx, dy, dz);
			BlockPlacer.placeOnTop(client, slot, crop.below());
			harvestedCrops.remove(crop);
			return true;
		}
		return false;
	}

	// ---- เตาเผา ----

	/** หาเตา (หรือวาง/คราฟต์เตาใหม่) แล้วใส่ของดิบเผา คืน true ถ้า tick นี้ยังทำอยู่ */
	private static boolean startCooking(Minecraft client) {
		if (!hasFuel(client)) {
			cookFailures = 3;
			chatMessage(client, "No fuel for the furnace (coal, charcoal, planks or logs). Keeping the raw food.");
			return false;
		}
		BlockPos furnace = findBlockNearby(client, 10, 4, pos -> isIronFurnace(client.level, pos));
		if (furnace == null) {
			if (countItemPath(client, "furnace") > 0) {
				if (placeFurnaceNearby(client)) return true;
				cookFailures++;
				return false;
			}
			// เช็กหินก่อน ไม่งั้นระบบคราฟต์จะเสียไม้ไปทำโต๊ะคราฟต์ก่อนแล้วค่อยรู้ว่าหินไม่พอ
			boolean hasStone = false;
			for (String stone : new String[]{"cobblestone", "cobbled_deepslate", "blackstone"}) {
				for (int slot = 0; slot < 36; slot++) {
					ItemStack stack = client.player.getInventory().getItem(slot);
					if (BlockPlacer.pathOf(stack).equals(stone) && stack.getCount() >= 8) hasStone = true;
				}
			}
			CraftingManager.CraftingStatus status = hasStone
					? craftAtTable(client, "furnace", false) : CraftingManager.CraftingStatus.NO_MATERIALS;
			if (status == CraftingManager.CraftingStatus.WORKING) return true;
			if (++cookFailures == 1) {
				chatMessage(client, "No furnace nearby, and crafting one needs 8 cobblestone in one stack. Keeping the raw food.");
			}
			return false;
		}
		return useFurnace(client, furnace);
	}

	private static boolean tendFurnace(Minecraft client) {
		if (!isFurnace(client.level, cookFurnace) || cookFurnace.distSqr(client.player.blockPosition()) > 64 * 64) {
			chatMessage(client, "Lost track of the furnace; the cooked food is still inside at " + cookFurnace.toShortString() + ".");
			cookFurnace = null;
			return false;
		}
		return useFurnace(client, cookFurnace);
	}

	private static boolean useFurnace(Minecraft client, BlockPos furnace) {
		var player = client.player;
		double dx = furnace.getX() + 0.5 - player.getX();
		double dy = furnace.getY() + 0.5 - player.getEyeY();
		double dz = furnace.getZ() + 0.5 - player.getZ();
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (distance > 4.0 && !CookingManager.isBusy()) {
			NavigationResult route = navigateToInteraction(client, furnace, 3.5);
			if (route == NavigationResult.MOVING) return true;
			if (distance > 4.5) {
				if (++cookFailures >= 3) {
					chatMessage(client, "Cannot reach the furnace at " + furnace.toShortString() + ".");
					cookFurnace = null;
				}
				return false;
			}
		}
		stopInputs(client);
		facePosition(player, dx, dy, dz);
		CookingManager.CookStatus status = CookingManager.tick(client, furnace);
		switch (status) {
			case WORKING -> {
				return true;
			}
			case LOADED -> {
				int items = CookingManager.lastLoadedCount();
				cookFurnace = furnace.immutable();
				cookReadyTick = runTicks + CookingManager.cookTicksFor(items);
				chatMessage(client, "Cooking " + items + " raw food in the furnace. I will collect it in about "
						+ CookingManager.cookTicksFor(items) / 20 + " seconds.");
				return false;
			}
			case DONE -> {
				cookFurnace = null;
				chatMessage(client, "Collected the cooked food from the furnace.");
				return false;
			}
			default -> {
				cookFailures++;
				chatMessage(client, "Furnace problem: " + CookingManager.failureReason() + ".");
				if (CookingManager.failureReason() != null && CookingManager.failureReason().startsWith("no fuel")) cookFailures = 3;
				cookFurnace = null;
				return false;
			}
		}
	}

	private static boolean hasFuel(Minecraft client) {
		return BlockPlacer.count(client.player.getInventory(), stack -> FoodCatalog.smeltsPerFuel(
				BlockPlacer.pathOf(stack), stack.is(ItemTags.PLANKS), stack.is(ItemTags.LOGS)) > 0) > 0;
	}

	private static boolean isFurnace(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		String path = blockPath(level, pos);
		return path.equals("furnace") || path.equals("smoker");
	}

	private static boolean isIronFurnace(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		return blockPath(level, pos).equals("furnace");
	}

	/** วางเตาเผาจากกระเป๋าลงบนพื้นข้างตัว */
	private static boolean placeFurnaceNearby(Minecraft client) {
		var level = client.level;
		BlockPos feet = standingCell(client);
		for (Direction direction : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
			BlockPos ground = feet.relative(direction).below();
			BlockPos spot = ground.above();
			if (isEmptyCollision(level, ground) || isTallCollision(level, ground) || !isEmptyCollision(level, spot)
					|| !level.getFluidState(spot).isEmpty()) continue;
			int slot = BlockPlacer.prepareHotbar(client, stack -> BlockPlacer.pathOf(stack).equals("furnace"));
			if (slot < 0) return false;
			facePosition(client.player, spot.getX() + 0.5 - client.player.getX(), spot.getY() - client.player.getEyeY(),
					spot.getZ() + 0.5 - client.player.getZ());
			if (BlockPlacer.placeOnTop(client, slot, ground)) {
				chatMessage(client, "Placed a furnace for cooking.");
				return true;
			}
		}
		return false;
	}

	// ---- ตัวช่วยร่วม ----

	/** เดินเข้าไปให้อยู่ในระยะเอื้อม คืน true ถ้ายังเดินอยู่ (หรือไปไม่ได้แล้วเลิกเป้าหมายนี้) */
	private static boolean approachForage(Minecraft client, BlockPos pos) {
		var player = client.player;
		double dx = pos.getX() + 0.5 - player.getX();
		double dy = pos.getY() + 0.5 - player.getEyeY();
		double dz = pos.getZ() + 0.5 - player.getZ();
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (distance <= 4.0) return false;
		NavigationResult route = navigateToInteraction(client, pos, 3.5);
		if (route == NavigationResult.MOVING) return true;
		if (distance > 4.5) {
			giveUpForage();
			return true;
		}
		return false;
	}

	private static void giveUpForage() {
		if (targetForage != null) ignoredForage.add(targetForage);
		targetForage = null;
		forageTicks = 0;
		clearPath();
	}

	private static BlockPos findBlockNearby(Minecraft client, int radius, int vertical,
			java.util.function.Predicate<BlockPos> wanted) {
		BlockPos origin = client.player.blockPosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-radius, -vertical, -radius),
				origin.offset(radius, vertical, radius))) {
			double distance = pos.distSqr(origin);
			if (distance >= bestDistance || !wanted.test(pos) || !withinLeash(pos)) continue;
			best = pos.immutable();
			bestDistance = distance;
		}
		return best;
	}

	private static String blockPath(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getPath();
	}

	private static void faceBlock(Minecraft client, BlockPos pos) {
		var player = client.player;
		facePosition(player, pos.getX() + 0.5 - player.getX(), pos.getY() + 0.5 - player.getEyeY(),
				pos.getZ() + 0.5 - player.getZ());
	}

	/** คลิกขวาที่บล็อก (เก็บเบอร์รี่ เปิดเตา ฯลฯ) */
	private static void useBlock(Minecraft client, BlockPos pos) {
		BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
		client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
		client.player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
	}

	/** อ่านค่า property ตัวเลขของบล็อกตามชื่อ เช่น "age" (คืน -1 ถ้าไม่มี) */
	private static int intProperty(BlockState state, String name) {
		for (var property : state.getProperties()) {
			if (property.getName().equals(name) && state.getValue(property) instanceof Integer value) return value;
		}
		return -1;
	}

	private static int maxIntProperty(BlockState state, String name) {
		for (var property : state.getProperties()) {
			if (!property.getName().equals(name)) continue;
			int max = -1;
			for (Object value : property.getPossibleValues()) {
				if (value instanceof Integer number) max = Math.max(max, number);
			}
			return max;
		}
		return -1;
	}

	private static boolean booleanProperty(BlockState state, String name) {
		for (var property : state.getProperties()) {
			if (property.getName().equals(name) && state.getValue(property) instanceof Boolean value) return value;
		}
		return false;
	}

	// ===================== มือเปล่า: ทุบได้ทุกบล็อกเมื่อไม่มี/เครื่องมือใกล้พัง =====================

	/**
	 * "มือเปล่า": เลือกช่อง hotbar ที่ว่าง หรือถือของที่ไม่ใช่เครื่องมือ
	 * ตีแรงเท่ามือเปล่า ทุบได้ทุกบล็อก (ยกเว้น bedrock) และไม่ทำให้เครื่องมือที่ใกล้พังหายไป
	 */
	private static void selectHandSlot(Minecraft client) {
		var inventory = client.player.getInventory();
		int fallback = -1;
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				inventory.setSelectedSlot(slot);
				return;
			}
			if (fallback < 0 && stack.getMaxDamage() == 0 && stack.get(DataComponents.FOOD) == null) fallback = slot;
		}
		if (fallback >= 0) inventory.setSelectedSlot(fallback);
	}

	/** เลือกเครื่องมือที่เหมาะกับบล็อก ถ้าไม่มีหรือใกล้พังให้ใช้มือเปล่า */
	private static void selectToolForBlock(Minecraft client, BlockState state) {
		var player = client.player;
		if (state.is(BlockTags.MINEABLE_WITH_PICKAXE)) {
			if (!selectBestPickaxe(client, 0)) selectHandSlot(client);
			return;
		}
		String tool = state.is(BlockTags.MINEABLE_WITH_SHOVEL) ? "shovel"
				: state.is(BlockTags.MINEABLE_WITH_AXE) ? "axe" : null;
		if (tool != null) {
			int slot = InventoryManager.findBestToolSlot(player, tool);
			if (slot >= 0 && !InventoryManager.isAlmostBroken(player.getInventory().getItem(slot))) {
				player.getInventory().setSelectedSlot(slot);
				return;
			}
		}
		selectHandSlot(client);
	}

	/** บล็อกข้างหน้าที่ทุบออกได้เพื่อหนีจากจุดที่ติด (ไม่ทุบ bedrock, ของที่เก็บของไว้, หรือบล็อกที่ติดลาวา/น้ำ) */
	private static BlockPos findBreakableBlocker(Minecraft client) {
		var level = client.level;
		BlockPos feet = standingCell(client);
		BlockPos ahead = feet.relative(client.player.getDirection());
		var builds = new com.example.client.navigation.BuildGuard(level);
		for (BlockPos pos : new BlockPos[]{ahead.above(), ahead}) {
			if (isEmptyCollision(level, pos)) continue;
			BlockState state = level.getBlockState(pos);
			if (state.getDestroySpeed(level, pos) < 0 || state.hasBlockEntity() || !isSafeToBreak(level, pos)) continue;
			if (builds.isNearBuild(pos) || (isLog(level, pos) && !hasNaturalLeaves(client, pos))) continue;
			return pos.immutable();
		}
		return null;
	}

	// ===================== ขุดแร่ตามคำสั่ง (/autobot ore) =====================

	private static void startOreTask(Minecraft client, OreType type, int amount) {
		oreTask = type;
		oreTaskAmount = amount;
		oreBaseline = countOreDrops(client, type);
		lastOreProgress = 0;
		targetOre = null;
		unreachableOres.clear();
		resetMineState();
		upgradeFailures = 0;
		oreSmeltFurnace = null;
		oreSmeltReadyTick = 0;
		oreSmeltFailures = 0;
		clearPath();
		chatMessage(client, "Ore task: mine " + amount + " " + type.id()
				+ ". I will mine visible ore first, otherwise dig down to Y=" + type.targetY() + ".");
		if (type.requiredLevel() >= 2 && bestPickaxeLevel(client) < type.requiredLevel()) {
			chatMessage(client, type.id() + " needs an iron pickaxe or better. I can only craft wooden and stone ones.");
		}
		if (!autoMode) chatMessage(client, "Press , to start the bot.");
	}

	private static void stopOreTask(Minecraft client, String reason) {
		if (oreTask == null) return;
		oreTask = null;
		targetOre = null;
		resetMineState();
		oreSmeltFurnace = null;
		clearPath();
		if (autoMode) stopInputs(client);
		chatMessage(client, reason);
	}

	private static void resetMineState() {
		mineDirection = null;
		mineLastFeet = null;
		mineLegSteps = 0;
		mineTurnIndex = 0;
		mineDigTarget = null;
		mineDigTicks = 0;
		mineBlockedTurns = 0;
		oreMineTicks = 0;
	}

	/**
	 * ลำดับงานในแต่ละ tick:
	 * [1] ครบจำนวนแล้วหรือยัง → [2] เตรียม pickaxe → [3] ขุดแร่ที่มองเห็น/เอื้อมถึง → [4] ไม่เจอก็ขุดบันได/อุโมงค์หา
	 */
	private static void runOreTask(Minecraft client) {
		if (isOnOwnScaffold(client)) {
			digDown(client);
			return;
		}
		// [1] นับจากไอเทมในกระเป๋าเทียบกับตอนเริ่มงาน
		int progress = countOreDrops(client, oreTask) - oreBaseline;
		if (progress > lastOreProgress) {
			lastOreProgress = progress;
			chatMessage(client, "Ore progress: " + Math.min(progress, oreTaskAmount) + "/" + oreTaskAmount
					+ " " + oreTask.id() + ".");
		}
		if (progress >= oreTaskAmount) {
			stopOreTask(client, "Ore task complete: mined " + progress + " " + oreTask.id() + ".");
			return;
		}
		// [2] เครื่องมือ
		if (!ensurePickaxe(client) || oreTask == null) return;
		int level = bestPickaxeLevel(client);
		// [3] แร่ที่มองเห็น (ผนังถ้ำ/อุโมงค์/ผิวดิน) หรือฝังอยู่แต่อยู่ในระยะเอื้อม
		if (targetOre != null && !isWantedOre(client, targetOre, level)) {
			targetOre = null;
			oreScanCooldown = 0; // เพิ่งขุดเสร็จ: สแกนทันที แร่มักอยู่ติดกันเป็นสายแร่
			client.options.keyAttack.setDown(false);
		}
		if (targetOre == null && oreScanCooldown-- <= 0) {
			oreScanCooldown = 20;
			targetOre = findOreForTask(client, level);
			oreMineTicks = 0;
		}
		if (targetOre != null) {
			mineOre(client);
			return;
		}
		// [4] ไม่เจอแร่: ขุดบันไดลงไประดับที่แร่ชนิดนี้มีเยอะ แล้วขุดอุโมงค์หา
		digTowardOreLevel(client);
	}

	/**
	 * เตรียม pickaxe ให้พร้อม:
	 * - ไม่มีเลย → คราฟต์ pickaxe ไม้ (ไม้ไม่พอก็ไปตัดไม้ก่อน)
	 * - มีแค่ไม้ แต่ได้หินมา 3 ก้อนแล้ว → อัปเกรดเป็น pickaxe หิน
	 * - งานต้องใช้ pickaxe หิน (เหล็ก/ทองแดง/ลาพิส) → เก็บไม้สำรองไว้ก่อนลงใต้ดิน เพราะใต้ดินไม่มีต้นไม้
	 * @return true ถ้าพร้อมขุด, false ถ้า tick นี้ใช้ไปกับการเตรียม
	 */
	private static boolean ensurePickaxe(Minecraft client) {
		var inventory = client.player.getInventory();
		int level = bestPickaxeLevel(client);
		int required = oreTask.requiredLevel();
		if (required >= 2 && level < required) {
			if (level < 2) {
				if (!ensureIronPickaxe(client)) return false;
				level = bestPickaxeLevel(client);
			}
			if (level < required) {
				stopOreTask(client, oreTask.id() + " needs an iron pickaxe or better.");
				return false;
			}
		}
		int stone = BlockPlacer.count(inventory, stack -> OreCatalog.isStoneToolMaterial(BlockPlacer.pathOf(stack)));
		if (level == 0 && stone >= 3 && upgradeFailures < 3) {
			CraftingManager.CraftingStatus status = craftTool(client, "pickaxe");
			if (status == CraftingManager.CraftingStatus.WORKING) return false;
			if (bestPickaxeLevel(client) >= 1) {
				chatMessage(client, "Upgraded to a stone pickaxe.");
			} else if (++upgradeFailures >= 3) {
				chatMessage(client, "Could not craft a stone pickaxe (need sticks or planks and a crafting table).");
			}
			level = bestPickaxeLevel(client);
		}
		if (level == OreCatalog.NO_PICKAXE) {
			CraftingManager.CraftingStatus status = craftTool(client, "pickaxe");
			if (status == CraftingManager.CraftingStatus.WORKING || bestPickaxeLevel(client) >= 0) return false;
			oreNotice(client, "No pickaxe and not enough wood to craft one. Gathering logs first.");
			runGatherStep(client, true);
			return false;
		}
		if (level < required && upgradeFailures >= 3) {
			stopOreTask(client, oreTask.id() + " needs a stone pickaxe but crafting one failed 3 times. "
					+ "Give me sticks and a crafting table, then run the command again.");
			return false;
		}
		if (level < required && planksAvailable(inventory) < planksNeededForUpgrade(inventory)) {
			oreNotice(client, "Gathering extra wood so I can craft a stone pickaxe underground.");
			runGatherStep(client, true);
			return false;
		}
		return true;
	}

	/** เตรียมเหล็ก 3 ingots จาก raw iron แล้วคราฟต์ pickaxe เหล็กสำหรับแร่ระดับสูง */
	private static boolean ensureIronPickaxe(Minecraft client) {
		int ingots = countItemPath(client, "iron_ingot");
		if (ingots < 3) {
			if (oreSmeltFurnace != null) {
				if (runTicks < oreSmeltReadyTick) return false;
				if (useOreSmeltingFurnace(client)) return false;
				if (oreSmeltFurnace != null) return false;
				ingots = countItemPath(client, "iron_ingot");
			}
			if (ingots < 3) {
				if (countItemPath(client, "raw_iron") == 0) {
					stopOreTask(client, oreTask.id()
							+ " needs an iron pickaxe. Bring an iron pickaxe or at least 3 raw iron.");
					return false;
				}
				startOreSmelting(client);
				return false;
			}
		}

		CraftingManager.CraftingStatus status = craftTool(client, "pickaxe");
		if (status == CraftingManager.CraftingStatus.WORKING) return false;
		if (bestPickaxeLevel(client) >= 2) {
			chatMessage(client, "Smelted iron and crafted an iron pickaxe.");
			return true;
		}
		if (++oreSmeltFailures >= 3) {
			stopOreTask(client, "Could not craft an iron pickaxe. Need 3 iron ingots, 2 sticks and a crafting table.");
		}
		return false;
	}

	private static boolean startOreSmelting(Minecraft client) {
		if (!hasFuel(client)) {
			if (++oreSmeltFailures >= 3) {
				stopOreTask(client, "Cannot smelt iron: no furnace fuel.");
			}
			return false;
		}
		BlockPos furnace = findBlockNearby(client, 10, 4, pos -> isFurnace(client.level, pos));
		if (furnace == null) {
			if (countItemPath(client, "furnace") > 0) {
				if (placeFurnaceNearby(client)) return false;
			} else {
				CraftingManager.CraftingStatus status = craftAtTable(client, "furnace", false);
				if (status == CraftingManager.CraftingStatus.WORKING) return false;
			}
			if (++oreSmeltFailures >= 3) {
				stopOreTask(client, "Cannot smelt iron: need a furnace and 3 raw iron.");
			}
			return false;
		}
		oreSmeltFurnace = furnace.immutable();
		return useOreSmeltingFurnace(client);
	}

	private static boolean useOreSmeltingFurnace(Minecraft client) {
		if (!isIronFurnace(client.level, oreSmeltFurnace)) {
			oreSmeltFurnace = null;
			return false;
		}
		double dx = oreSmeltFurnace.getX() + 0.5 - client.player.getX();
		double dy = oreSmeltFurnace.getY() + 0.5 - client.player.getEyeY();
		double dz = oreSmeltFurnace.getZ() + 0.5 - client.player.getZ();
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (distance > 4.0 && !CookingManager.isBusy()) {
			NavigationResult route = navigateToInteraction(client, oreSmeltFurnace, 3.5);
			if (route == NavigationResult.MOVING) return true;
			if (distance > 4.5) return false;
		}
		stopInputs(client);
		facePosition(client.player, dx, dy, dz);
		CookingManager.CookStatus status = CookingManager.tick(client, oreSmeltFurnace,
				stack -> BlockPlacer.pathOf(stack).equals("raw_iron"));
		switch (status) {
			case WORKING -> {
				return true;
			}
			case LOADED -> {
				oreSmeltReadyTick = runTicks + CookingManager.cookTicksFor(CookingManager.lastLoadedCount());
				return true;
			}
			case DONE -> {
				oreSmeltFurnace = null;
				return false;
			}
			default -> {
				oreSmeltFurnace = null;
				if (++oreSmeltFailures >= 3) {
					stopOreTask(client, "Furnace failed while smelting raw iron.");
				}
				return false;
			}
		}
	}

	/** ไม้ที่แปลงเป็นแผ่นไม้ได้ทั้งหมด (1 ท่อน = 4 แผ่น) */
	private static int planksAvailable(net.minecraft.world.entity.player.Inventory inventory) {
		return BlockPlacer.count(inventory, stack -> stack.is(ItemTags.LOGS)) * 4
				+ BlockPlacer.count(inventory, stack -> stack.is(ItemTags.PLANKS));
	}

	/** แผ่นไม้ที่ต้องใช้อัปเกรด: ไม้ 2 แผ่นทำ stick + 4 แผ่นทำโต๊ะคราฟต์ใหม่ (โต๊ะบนผิวดินอยู่ไกลเกินไป) */
	private static int planksNeededForUpgrade(net.minecraft.world.entity.player.Inventory inventory) {
		int sticks = BlockPlacer.count(inventory, stack -> BlockPlacer.pathOf(stack).equals("stick"));
		int tables = BlockPlacer.count(inventory, stack -> BlockPlacer.pathOf(stack).equals("crafting_table"));
		return (sticks >= 2 ? 0 : 2) + (tables > 0 ? 0 : 4);
	}

	private static int countOreDrops(Minecraft client, OreType type) {
		if (client.player == null || type == null) return 0;
		return BlockPlacer.count(client.player.getInventory(),
				stack -> OreCatalog.matchesDrop(type, BlockPlacer.pathOf(stack)));
	}

	/** ระดับ pickaxe ที่ดีที่สุดในกระเป๋า (ไม่นับอันที่ใกล้พัง) */
	private static int bestPickaxeLevel(Minecraft client) {
		if (client.player == null) return OreCatalog.NO_PICKAXE;
		int best = OreCatalog.NO_PICKAXE;
		var inventory = client.player.getInventory();
		for (int slot = 0; slot < 36; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || InventoryManager.remainingDurability(stack) < 0.05) continue;
			best = Math.max(best, OreCatalog.pickaxeLevel(BlockPlacer.pathOf(stack)));
		}
		return best;
	}

	/** ถือ pickaxe ระดับสูงสุดที่มี (ย้ายขึ้น hotbar ให้ถ้าอยู่ในกระเป๋าด้านใน) */
	private static boolean selectBestPickaxe(Minecraft client, int minLevel) {
		var inventory = client.player.getInventory();
		int bestIndex = -1;
		double bestScore = -1;
		for (int slot = 0; slot < 36; slot++) {
			ItemStack stack = inventory.getItem(slot);
			int pickaxeLevel = OreCatalog.pickaxeLevel(BlockPlacer.pathOf(stack));
			double durability = InventoryManager.remainingDurability(stack);
			if (stack.isEmpty() || pickaxeLevel < minLevel || durability < 0.05 || InventoryManager.isAlmostBroken(stack)) continue;
			double score = pickaxeLevel * 10 + durability;
			if (score > bestScore) {
				bestScore = score;
				bestIndex = slot;
			}
		}
		if (bestIndex < 0) return false;
		if (bestIndex < 9) {
			inventory.setSelectedSlot(bestIndex);
			return true;
		}
		String path = BlockPlacer.pathOf(inventory.getItem(bestIndex));
		int hotbar = BlockPlacer.prepareHotbar(client, stack -> BlockPlacer.pathOf(stack).equals(path));
		if (hotbar < 0) return false;
		inventory.setSelectedSlot(hotbar);
		return true;
	}

	/** เป็นแร่ที่งานต้องการ ขุดด้วย pickaxe ที่มีแล้วได้ของ และยังไม่เคยถูกตัดสินว่าเข้าไม่ถึง */
	private static boolean isWantedOre(Minecraft client, BlockPos pos, int pickaxeLevel) {
		if (unreachableOres.contains(pos)) return false;
		String path = BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(pos).getBlock()).getPath();
		OreType type = OreCatalog.typeOfBlock(path);
		return type != null && OreCatalog.matchesBlock(oreTask, path) && type.requiredLevel() <= pickaxeLevel;
	}

	/** แร่ที่ใกล้ที่สุด: ต้องโผล่ให้เห็น (ติดกับช่องอากาศ) หรืออยู่ในระยะเอื้อม (ทุบหินที่บังออกได้) */
	private static BlockPos findOreForTask(Minecraft client, int pickaxeLevel) {
		var player = client.player;
		BlockPos origin = player.blockPosition();
		Vec3 eye = player.getEyePosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-12, -8, -12), origin.offset(12, 8, 12))) {
			if (!isWantedOre(client, pos, pickaxeLevel) || !withinLeash(pos)) continue;
			double distance = pos.distToCenterSqr(eye);
			if (distance >= bestDistance) continue;
			if (distance > 4.5 * 4.5 && !isExposed(client.level, pos)) continue;
			best = pos.immutable();
			bestDistance = distance;
		}
		return best;
	}

	private static boolean isExposed(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		for (Direction direction : Direction.values()) {
			if (level.getBlockState(pos.relative(direction)).isAir()) return true;
		}
		return false;
	}

	/** ทุบบล็อกนี้แล้วลาวา/น้ำจะไหลเข้ามาหรือไม่ (มีของเหลวติดด้านใดด้านหนึ่ง) */
	private static boolean isSafeToBreak(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		if (!level.getFluidState(pos).isEmpty()) return false;
		for (Direction direction : Direction.values()) {
			if (!level.getFluidState(pos.relative(direction)).isEmpty()) return false;
		}
		return true;
	}

	/** บล็อกที่เป้าเล็งชนจริง (อาจเป็นหินที่บังแร่อยู่ ไม่ใช่ตัวแร่) */
	private static BlockPos aimedBlock(Minecraft client) {
		if (client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
			return hit.getBlockPos();
		}
		return null;
	}

	private static void mineOre(Minecraft client) {
		var player = client.player;
		BlockPos ore = targetOre;
		if (++oreMineTicks > 400) {
			giveUpOre(client, "Could not reach this ore in 20 seconds. Looking for another.");
			return;
		}
		double dx = ore.getX() + 0.5 - player.getX();
		double dy = ore.getY() + 0.5 - player.getEyeY();
		double dz = ore.getZ() + 0.5 - player.getZ();
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (distance > 4.4) {
			NavigationResult route = navigateToInteraction(client, ore, 4.0);
			if (route == NavigationResult.MOVING) return;
			if (distance > 4.5) {
				giveUpOre(client, null);
				return;
			}
		}
		facePosition(player, dx, dy, dz);
		BlockPos aimed = aimedBlock(client);
		if (!isSafeToBreak(client.level, ore) || (aimed != null && !isSafeToBreak(client.level, aimed))) {
			giveUpOre(client, "Skipping ore next to lava or water.");
			return;
		}
		String path = BuiltInRegistries.BLOCK.getKey(client.level.getBlockState(ore).getBlock()).getPath();
		OreType type = OreCatalog.typeOfBlock(path);
		if (!selectBestPickaxe(client, type == null ? 0 : type.requiredLevel())) {
			giveUpOre(client, null);
			return;
		}
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(true);
	}

	private static void giveUpOre(Minecraft client, String reason) {
		if (targetOre != null) unreachableOres.add(targetOre);
		targetOre = null;
		oreMineTicks = 0;
		clearPath();
		stopInputs(client);
		if (reason != null) chatMessage(client, reason);
	}

	/**
	 * ขุดหาแร่เมื่อมองไม่เห็นแร่เลย:
	 * - สูงกว่าระดับเป้าหมาย → ขุดบันไดลง (ทุบหัว เท้า และขั้นถัดไป แล้วเดินลง)
	 * - ถึงระดับแล้ว → ขุดอุโมงค์สูง 2 บล็อกแบบซิกแซก (ยาว 32 → เลี้ยว → 3 → เลี้ยว)
	 * ผนังอุโมงค์จะเผยแร่ออกมา แล้ว findOreForTask จะเจอเองในรอบสแกนถัดไป
	 */
	private static void digTowardOreLevel(Minecraft client) {
		var player = client.player;
		var level = client.level;
		if (!player.onGround() && !player.isInWater()) {
			client.options.keyAttack.setDown(false);
			return; // กำลังตกลงขั้นบันได รอเท้าแตะพื้นก่อน
		}
		BlockPos feet = standingCell(client);
		if (mineDirection == null) {
			mineDirection = player.getDirection();
			mineLegSteps = 0;
		}
		if (mineLastFeet == null || mineLastFeet.getX() != feet.getX() || mineLastFeet.getZ() != feet.getZ()) {
			if (mineLastFeet != null) {
				mineLegSteps++;
				mineBlockedTurns = 0;
			}
			mineLastFeet = feet;
		}
		boolean descending = feet.getY() > oreTask.targetY();
		if (!descending && mineLegSteps >= (mineTurnIndex % 2 == 0 ? STRIP_LONG_LEG : STRIP_SHORT_LEG)) {
			// ลำดับเลี้ยว ขวา ขวา ซ้าย ซ้าย ทำให้อุโมงค์เป็นรูปงูเลื้อย ไม่วนกลับทางเดิม
			mineDirection = mineTurnIndex % 4 < 2 ? mineDirection.getClockWise() : mineDirection.getCounterClockWise();
			mineTurnIndex++;
			mineLegSteps = 0;
		}
		Direction direction = mineDirection;
		BlockPos ahead = feet.relative(direction);
		BlockPos nextFeet = descending ? ahead.below() : ahead;
		List<BlockPos> toClear = descending ? List.of(ahead.above(), ahead, nextFeet) : List.of(ahead.above(), ahead);

		String danger = mineDanger(level, toClear, nextFeet);
		if (danger != null) {
			turnMineDirection(client, danger);
			return;
		}
		// ทุบจากบนลงล่าง: หัวก่อน กันกรวด/ทรายร่วงลงมาทับช่องเท้า
		for (BlockPos block : toClear) {
			if (!isEmptyCollision(level, block)) {
				breakMineBlock(client, block);
				return;
			}
		}
		mineDigTarget = null;
		player.setYRot(direction.toYRot());
		player.setXRot(descending ? 30.0F : 0.0F);
		client.options.keyAttack.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyUp.setDown(true);
	}

	/** ทางข้างหน้าอันตรายหรือไม่ (คืนเหตุผล หรือ null ถ้าปลอดภัย) */
	private static String mineDanger(net.minecraft.client.multiplayer.ClientLevel level, List<BlockPos> toClear,
			BlockPos nextFeet) {
		for (BlockPos block : toClear) {
			if (!isSafeToBreak(level, block)) return "lava or water ahead";
			if (level.getBlockState(block).getDestroySpeed(level, block) < 0) return "unbreakable block ahead";
		}
		// พื้นของก้าวถัดไปเป็นโพรง (ถ้ำ): ยอมตกได้ไม่เกิน 3 บล็อก และห้ามมีลาวาข้างล่าง
		BlockPos probe = nextFeet.below();
		int drop = 0;
		while (drop < 4 && isEmptyCollision(level, probe)) {
			if (isLava(level, probe)) return "lava below";
			drop++;
			probe = probe.below();
		}
		if (drop >= 4) return "deep drop ahead";
		if (isLava(level, probe)) return "lava below";
		return null;
	}

	private static void turnMineDirection(Minecraft client, String reason) {
		stopInputs(client);
		mineDirection = (mineDirection == null ? client.player.getDirection() : mineDirection).getClockWise();
		mineLegSteps = 0;
		mineDigTarget = null;
		if (++mineBlockedTurns >= 4) {
			stopOreTask(client, "Blocked on every side (" + reason + "). Ore task stopped for safety.");
			return;
		}
		oreNotice(client, "Changing tunnel direction: " + reason + ".");
	}

	private static void breakMineBlock(Minecraft client, BlockPos block) {
		var player = client.player;
		if (!block.equals(mineDigTarget)) {
			mineDigTarget = block.immutable();
			mineDigTicks = 0;
		}
		if (++mineDigTicks > 200) {
			turnMineDirection(client, "a block would not break");
			return;
		}
		facePosition(player, block.getX() + 0.5 - player.getX(), block.getY() + 0.5 - player.getEyeY(),
				block.getZ() + 0.5 - player.getZ());
		selectToolForBlock(client, client.level.getBlockState(block));
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(true);
	}

	/** แจ้งในแชท แต่ไม่ซ้ำข้อความเดิมภายใน 20 วินาที */
	private static void oreNotice(Minecraft client, String text) {
		if (text.equals(lastNoticeText) && runTicks - lastNoticeTick < 400) return;
		lastNoticeText = text;
		lastNoticeTick = runTicks;
		chatMessage(client, text);
	}

	/** ถอยไปยังระยะปลอดภัยของศัตรู โดย Creeper และ Warden จะได้ระยะมากเป็นพิเศษ */
	private static void handleFlee(Minecraft client) {
		if (client.player == null || targetMob == null) {
			stopInputs(client);
			return;
		}
		// บนเสาปลอดภัยจากมอนสเตอร์เดินพื้นส่วนใหญ่ อยู่นิ่งดีกว่าวิ่งตกเสา
		if (isOnOwnScaffold(client)) {
			stopInputs(client);
			return;
		}
		var player = client.player;
		client.options.keyUse.setDown(false);
		client.options.keyAttack.setDown(false);
		if (escapeTarget == null || escapeTicks-- <= 0 || escapeTarget.distToCenterSqr(player.position()) < 4.0) {
			escapeTarget = chooseEscapeTarget(client);
			escapeTicks = 15;
		}
		if (escapeTarget != null) {
			if (navigateToInteraction(client, escapeTarget, 0.8) == NavigationResult.MOVING) return;
			escapeTarget = null;
		}
		List<LivingEntity> lethal = findLethal(client);
		LivingEntity runFrom = lethal.isEmpty() ? targetMob : lethal.get(0);
		moveToward(client, player.getX() - runFrom.getX(), player.getZ() - runFrom.getZ());
	}

	/** Creeper/Warden ในรัศมีมองกว้าง เรียงจากใกล้ไปไกล */
	private static List<LivingEntity> findLethal(Minecraft client) {
		var player = client.player;
		return client.level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(24.0),
				mob -> mob.isAlive() && mustKeepDistanceFrom(mob)
						&& Math.abs(mob.getY() - player.getY()) <= 6.0).stream()
				.sorted((first, second) -> Double.compare(
						first.distanceToSqr(player), second.distanceToSqr(player)))
				.toList();
	}

	/** จุดหนีที่เดินไปถึงได้จริงและห่างศัตรูทุกตัวที่สุด */
	private static BlockPos chooseEscapeTarget(Minecraft client) {
		var player = client.player;
		// มองกว้างกว่าระยะอันตราย ไม่งั้นอาจหนีเข้าหาตัวที่รออยู่ถัดไป
		List<EscapePlanner.Point> threats = client.level.getEntitiesOfClass(LivingEntity.class,
				player.getBoundingBox().inflate(24.0),
				mob -> mob instanceof Enemy && mob.isAlive() && isProvoked(mob)
						&& Math.abs(mob.getY() - player.getY()) <= 6.0).stream()
				.map(mob -> new EscapePlanner.Point(mob.getX(), mob.getZ())).toList();
		List<EscapePlanner.Point> lethal = findLethal(client).stream()
				.map(mob -> new EscapePlanner.Point(mob.getX(), mob.getZ())).toList();
		BlockPos here = standingCell(client);
		// วนอยู่ใกล้คนที่ตามเฉพาะตอนมีศัตรูตัวเดียวและเลือดยังดี
		// โดนหลายตัวหรือเลือดน้อยต้องวิ่งตรงออกไป (เราเร็วกว่า การวนกลับคือเดินเข้าฝูง) แล้วค่อยเดินกลับทีหลัง
		BlockPos seen = LEADER.lastSeen(client.level.dimension());
		boolean mayCircle = followQuery != null && seen != null && threats.size() <= 1 && !SURVIVAL.isRecovering();
		EscapePlanner.Point anchor = mayCircle
				? new EscapePlanner.Point(seen.getX() + 0.5, seen.getZ() + 0.5) : null;
		int tried = 0;
		for (EscapePlanner.Point point : EscapePlanner.rankEscapePoints(
				new EscapePlanner.Point(player.getX(), player.getZ()), threats, lethal, 12.0, anchor)) {
			for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3}) {
				BlockPos candidate = BlockPos.containing(point.x(), here.getY() + dy, point.z());
				if (!canStandAt(client.level, candidate) || Hazards.isDangerousStand(client.level, candidate)) continue;
				if (!PATHFINDER.findPathToAny(here, List.of(candidate), safePassability(client, here), 600).isEmpty()) {
					return candidate;
				}
				if (++tried >= 6) return null; // จำกัดจำนวน A* ต่อ tick
				break;
			}
		}
		return null;
	}

	/** ช่องที่ A* เดินผ่านได้: ยืนได้และไม่เจ็บ (ยกเว้นช่องที่ยืนอยู่ ไม่งั้นจะเดินออกจากที่อันตรายไม่ได้) */
	private static GridPathfinder.Passability safePassability(Minecraft client, BlockPos here) {
		List<LivingEntity> lethal = findLethal(client);
		return new GridPathfinder.Passability() {
			@Override
			public boolean canStandAt(BlockPos feet) {
				return TemplateModClient.canStandAt(client.level, feet)
						&& (feet.equals(here)
								|| (!Hazards.isDangerousStand(client.level, feet) && !approachesLethal(feet)));
			}

			/** อยู่ในเขตอันตรายและใกล้ตัวมันกว่าจุดที่ยืน (ถ้าอยู่ในเขตแล้วยังเดินถอยออกได้) */
			private boolean approachesLethal(BlockPos feet) {
				for (LivingEntity mob : lethal) {
					double there = mob.distanceToSqr(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
					if (there < LETHAL_NO_GO * LETHAL_NO_GO
							&& there < mob.distanceToSqr(here.getX() + 0.5, here.getY(), here.getZ() + 0.5)) {
						return true;
					}
				}
				return false;
			}

			@Override
			public boolean hasFloorAt(BlockPos floor) {
				return !isLava(client.level, floor) && !isEmptyCollision(client.level, floor)
						&& !isTallCollision(client.level, floor);
			}

			@Override
			public boolean isClear(BlockPos position) {
				return isEmptyCollision(client.level, position);
			}
		};
	}

	// ===================== เอาตัวรอด =====================

	/** @return true ถ้า tick นี้ใช้ไปกับการเอาตัวรอด (ห้ามทำงานอื่น) */
	private static boolean runSurvivalStep(Minecraft client, List<LivingEntity> hostiles) {
		var player = client.player;
		int close = (int) hostiles.stream().filter(mob -> mob.distanceToSqr(player) <= 36.0).count();
		boolean mustAvoid = hostiles.stream().anyMatch(TemplateModClient::mustKeepDistanceFrom);
		double nearest = targetMob == null ? Double.MAX_VALUE : player.distanceTo(targetMob);
		boolean hasFood = findBestFoodSlot(player) >= 0;
		SurvivalPolicy.Response response = SURVIVAL.decide(new SurvivalPolicy.Situation(player.getHealth(),
				player.getFoodData().getFoodLevel(), hasFood, hostiles.size(), close, nearest, mustAvoid, hasWeapon(client)));
		if (Shelter.isActive()) {
			runShelterStep(client, hostiles, hasFood);
			return true;
		}
		if (autoEating && response != SurvivalPolicy.Response.EAT) stopEating(client, true);
		if (response == SurvivalPolicy.Response.WORK) return false;
		// หน้าจอคราฟต์/เตาที่เปิดค้างทำให้ขยับไม่ได้ ต้องปิดก่อน
		if (isCrafting() || player.containerMenu != player.inventoryMenu) {
			CraftingManager.cancel(client);
			CookingManager.reset();
			if (player.containerMenu != player.inventoryMenu) player.closeContainer();
		}
		LivingEntity creeper = huntableCreeper(client, hostiles);
		if (creeper != null && response == SurvivalPolicy.Response.RETREAT) {
			targetMob = creeper;
			handleCreeper(client, creeper);
			return true;
		}
		// มีลูกธนูจะมาหรือ Creeper กำลังระเบิดใกล้ตัว: ยกโล่หันเข้าหา
		LivingEntity shot = blockWorthy(client, hostiles);
		// ตอนต้องถอยหรือกิน ไม่ยืนยกโล่ค้าง (จะไม่ได้หนีไปก่อที่หลบ) ยกเว้น Creeper กำลังระเบิด
		if (shot instanceof Creeper && response != SurvivalPolicy.Response.EAT) {
			raiseShield(client, shot);
			return true;
		}
		if (shot != null && response == SurvivalPolicy.Response.FIGHT && player.distanceTo(shot) > 3.0) {
			raiseShield(client, shot);
			// เดินเข้าหาคนยิงทั้งที่ยกโล่อยู่ ไม่ยืนรับธนูอยู่กับที่
			client.options.keyUp.setDown(true);
			client.options.keyJump.setDown(player.horizontalCollision && player.onGround());
			return true;
		}
		switch (response) {
			case EAT -> {
				return handleAutoEating(client);
			}
			case FIGHT -> handleMob(client);
			case RETREAT -> {
				if (SURVIVAL.isRecovering() && !lethalWithin(client, LETHAL_SHELTER_CLEARANCE) && Shelter.canStart(client)) {
					Shelter.start(client);
					shelterExit = null;
					chatMessage(client, "Health is low (" + (int) player.getHealth() + "). Building a shelter.");
					runShelterStep(client, hostiles, hasFood);
				} else if (targetMob != null) {
					handleFlee(client);
				} else {
					stopInputs(client);
				}
			}
			default -> stopInputs(client);
		}
		return true;
	}

	/** เลือดต้องเหลืออย่างน้อยเท่านี้จึงเข้าไปตี Creeper */
	private static final float CREEPER_HUNT_HEALTH = 16.0F;
	/** ศัตรูอื่นต้องอยู่ไกลกว่านี้ จึงมีสมาธิจัดการ Creeper */
	private static final double CREEPER_SOLO_RANGE = 14.0;

	/** Creeper ที่ตีแล้วถอยได้อย่างปลอดภัย: มีอาวุธ เลือดดี และมีมันตัวเดียวอยู่ใกล้ (null = ให้หนี) */
	private static LivingEntity huntableCreeper(Minecraft client, List<LivingEntity> hostiles) {
		var player = client.player;
		if (SURVIVAL.isRecovering() || player.getHealth() < CREEPER_HUNT_HEALTH || !hasWeapon(client)
				|| player.isInWater() || isOnOwnScaffold(client)) {
			return null;
		}
		LivingEntity creeper = null;
		for (LivingEntity mob : hostiles) { // เรียงจากใกล้ไปไกล
			if (creeper == null && mob instanceof Creeper) creeper = mob;
			else if (mob.distanceToSqr(player) <= CREEPER_SOLO_RANGE * CREEPER_SOLO_RANGE) return null;
		}
		if (creeper == null || Math.abs(creeper.getY() - player.getY()) > 1.5 || !player.hasLineOfSight(creeper)) return null;
		return creeper;
	}

	/**
	 * วิ่งเข้าตีหนึ่งครั้ง (วิ่งตีทำให้มันกระเด็น) แล้วถอยออกจนอาวุธฟื้นแรง
	 * ถ้ามันเริ่มพองตัวให้ถอยให้พ้น 7 บล็อกซึ่งชนวนจะดับ หรือยกโล่ถ้าถอยไม่ทัน
	 */
	private static void handleCreeper(Minecraft client, LivingEntity target) {
		var player = client.player;
		Creeper creeper = (Creeper) target;
		double distance = player.distanceTo(creeper);
		boolean swelling = creeper.getSwellDir() > 0;
		selectWeapon(client);
		client.options.keyAttack.setDown(false);
		client.options.keyUse.setDown(false);
		client.options.keyJump.setDown(false);
		if (swelling && distance < 7.5) {
			if (CombatGear.holdsShield(client) && creeper.getSwelling(1.0F) > 0.5F && distance < 5.0) {
				raiseShield(client, creeper);
			} else {
				moveToward(client, player.getX() - creeper.getX(), player.getZ() - creeper.getZ());
			}
			return;
		}
		faceEntity(player, creeper);
		if (player.getAttackStrengthScale(0.5F) < 0.9F) {
			client.options.keyUp.setDown(false);
			client.options.keySprint.setDown(false);
			if (distance < 6.0) {
				client.options.keyDown.setDown(true);
				backingOff = true;
			}
			return;
		}
		client.options.keyUp.setDown(true);
		client.options.keySprint.setDown(true);
		if (player.isWithinEntityInteractionRange(creeper, 0.0)) {
			client.gameMode.attack(player, creeper);
			player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
		}
	}

	/** เวลาที่ค้างโล่ต่อหลังเห็นการง้าง ครอบคลุมจังหวะปล่อยและเวลาบินของลูกธนู */
	private static final int ARROW_FLIGHT_TICKS = 24;
	private static LivingEntity shieldThreat;
	private static long shieldHoldUntil;

	/** ตัวที่ควรยกโล่รับ: คนยิงธนูที่กำลังง้างอยู่ หรือ Creeper ที่ใกล้ระเบิดในระยะประชิด */
	private static LivingEntity blockWorthy(Minecraft client, List<LivingEntity> hostiles) {
		if (!CombatGear.holdsShield(client)) return null;
		var player = client.player;
		// ลูกธนูยังบินอยู่หลังมันปล่อยสาย จึงต้องค้างโล่ไว้ต่ออีกช่วงหนึ่ง
		if (runTicks < shieldHoldUntil && shieldThreat != null && shieldThreat.isAlive()) return shieldThreat;
		for (LivingEntity mob : hostiles) {
			if (!player.hasLineOfSight(mob)) continue;
			if (mob instanceof Creeper creeper && creeper.getSwelling(1.0F) > 0.5F && mob.distanceToSqr(player) < 25.0) {
				return mob;
			}
			if (safeDistance(mob) == RANGED_DISTANCE && mob.isUsingItem() && mob.getTicksUsingItem() >= 8) {
				shieldThreat = mob;
				shieldHoldUntil = runTicks + ARROW_FLIGHT_TICKS;
				return mob;
			}
		}
		return null;
	}

	private static void raiseShield(Minecraft client, LivingEntity threat) {
		var player = client.player;
		// ของในมือหลักต้องไม่ใช่ของที่คลิกขวาได้ ไม่งั้นจะกินหรือวางบล็อกแทนการยกโล่
		if (hasWeapon(client)) selectWeapon(client);
		else selectHandSlot(client);
		stopEating(client, false);
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(false);
		faceEntity(player, threat);
		// กำลังกินอยู่ ต้องปล่อยปุ่มก่อนหนึ่ง tick จึงจะเปลี่ยนไปยกโล่ได้
		client.options.keyUse.setDown(!isUsing(client, InteractionHand.MAIN_HAND));
		shieldUp = true;
	}

	private static boolean isUsing(Minecraft client, InteractionHand hand) {
		return client.player.isUsingItem() && client.player.getUsedItemHand() == hand;
	}

	/** สร้างที่หลบ → พักฟื้น (กินไปด้วย) → ทุบกำแพงออกเมื่อเลือดกลับมาพอ */
	private static void runShelterStep(Minecraft client, List<LivingEntity> hostiles, boolean hasFood) {
		var player = client.player;
		int food = player.getFoodData().getFoodLevel();
		boolean cannotHeal = food < 18 && !hasFood;
		boolean healed = !SURVIVAL.isRecovering() || (cannotHeal && hostiles.isEmpty());
		// มี Creeper หรือฝูงมอนสเตอร์รออยู่ข้างนอก: ยังไม่เปิด (มองไม่เห็นเรานานๆ มันจะเดินจากไปเอง)
		if (healed && !lethalWithin(client, LETHAL_SHELTER_CLEARANCE) && enemiesWithin(client, 6.0) < SHELTER_CROWD) {
			stopEating(client, true);
			if (shelterExit == null) shelterExit = safestSide(client, hostiles);
			selectToolForBlock(client, client.level.getBlockState(player.blockPosition().relative(shelterExit)));
			if (Shelter.open(client, shelterExit)) shelterExit = null;
			return;
		}
		if (!Shelter.isComplete(client)) {
			stopEating(client, true);
			// มอนสเตอร์ที่ยืนขวางช่องกำแพง: ตีให้กระเด็นออกไปก่อน
			if (targetMob != null && player.distanceTo(targetMob) <= 3.0 && player.getAttackStrengthScale(0.5F) >= 0.9F) {
				selectWeapon(client);
				faceEntity(player, targetMob);
				client.gameMode.attack(player, targetMob);
				player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
				return;
			}
			if (!Shelter.tick(client)) {
				stopInputs(client);
				chatMessage(client, "Could not finish the shelter here. Running instead.");
			}
			return;
		}
		boolean wantsFood = hasFood && (food <= 14 || (player.getHealth() < 20.0F && food < 18)
				|| (autoEating && food < 20));
		if (!wantsFood || !handleAutoEating(client)) {
			stopEating(client, true);
			stopInputs(client);
		}
	}

	private static boolean lethalWithin(Minecraft client, double distance) {
		return findLethal(client).stream().anyMatch(mob -> mob.distanceToSqr(client.player) <= distance * distance);
	}

	/** จำนวนศัตรูรอบตัว นับรวมตัวที่มีกำแพงบัง */
	private static long enemiesWithin(Minecraft client, double distance) {
		return client.level.getEntitiesOfClass(LivingEntity.class, client.player.getBoundingBox().inflate(distance),
				mob -> mob instanceof Enemy && mob.isAlive() && isProvoked(mob)
						&& mob.distanceToSqr(client.player) <= distance * distance).size();
	}

	private static Direction safestSide(Minecraft client, List<LivingEntity> hostiles) {
		Direction best = Direction.NORTH;
		double bestDistance = -1.0;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos outside = client.player.blockPosition().relative(side, 2);
			double nearest = hostiles.stream().mapToDouble(mob -> mob.distanceToSqr(outside.getX() + 0.5,
					outside.getY(), outside.getZ() + 0.5)).min().orElse(Double.MAX_VALUE);
			// ฝั่งที่ออกไปแล้วยืนได้มาก่อน ไม่ทุบออกไปเจอหน้าผาหรือลาวา
			if (!canStandAt(client.level, client.player.blockPosition().relative(side, 2))) nearest *= 0.1;
			if (nearest > bestDistance) {
				best = side;
				bestDistance = nearest;
			}
		}
		return best;
	}

	private static boolean hasWeapon(Minecraft client) {
		return BlockPlacer.count(client.player.getInventory(), stack -> {
			String path = BlockPlacer.pathOf(stack);
			return (path.endsWith("_sword") || path.endsWith("_axe")) && !InventoryManager.isAlmostBroken(stack);
		}) > 0;
	}

	private static boolean hasSparePickaxe(Minecraft client) {
		return BlockPlacer.count(client.player.getInventory(), stack -> BlockPlacer.pathOf(stack).endsWith("_pickaxe")
				&& stack.getMaxDamage() - stack.getDamageValue() > SPARE_PICKAXE_USES) > 0;
	}

	/**
	 * ยังปลอดภัยแต่ไม่มีอาวุธ หรือตอนเดินตามแล้ว pickaxe ใกล้พัง: คราฟต์จากวัสดุในกระเป๋า
	 * @return true ถ้ากำลังคราฟต์
	 */
	private static boolean craftMissingGear(Minecraft client) {
		hadPickaxe |= BlockPlacer.count(client.player.getInventory(),
				stack -> BlockPlacer.pathOf(stack).endsWith("_pickaxe")) > 0;
		if (gearCrafting == null) {
			if (isCrafting() || CookingManager.isBusy() || runTicks < gearCraftTick || !client.player.onGround()) {
				return false;
			}
			if (!hasWeapon(client) && hasToolMaterials(client, 2)) {
				gearCrafting = "sword";
			} else if (followQuery != null && followBuild && hadPickaxe && !hasSparePickaxe(client)
					&& hasToolMaterials(client, 3)) {
				gearCrafting = "pickaxe";
			} else {
				return false;
			}
		}
		// การคราฟต์มีหลายขั้น (ไม้ → โต๊ะ → ด้าม → เครื่องมือ) และว่างชั่วครู่ระหว่างขั้น จึงจำเองว่ายังทำอยู่
		boolean done = gearCrafting.equals("sword") ? hasWeapon(client) : hasSparePickaxe(client);
		if ((!done || isCrafting()) && craftTool(client, gearCrafting) == CraftingManager.CraftingStatus.WORKING) {
			return true;
		}
		gearCrafting = null;
		if (!done) gearCraftTick = runTicks + 1200; // พลาดแล้วค่อยลองใหม่ใน 1 นาที
		return false;
	}

	/** มีวัสดุหัวเครื่องมือตามจำนวน + ของทำด้าม + โต๊ะคราฟต์ (มีอยู่ ใกล้ๆ หรือทำใหม่ได้) */
	private static boolean hasToolMaterials(Minecraft client, int units) {
		var inventory = client.player.getInventory();
		int planks = planksAvailable(inventory);
		boolean table = countItemPath(client, "crafting_table") > 0
				|| CraftingManager.findNearbyCraftingTable(client.level, client.player.blockPosition(), 16) != null;
		boolean sticks = countItemPath(client, "stick") >= 2;
		boolean stone = BlockPlacer.count(inventory,
				stack -> OreCatalog.isStoneToolMaterial(BlockPlacer.pathOf(stack))) >= units
				|| countItemPath(client, "iron_ingot") >= units || countItemPath(client, "diamond") >= units;
		int needed = (table ? 0 : 4) + (sticks ? 0 : 2) + (stone ? 0 : units);
		return planks >= needed;
	}

	/** ขุดดินใกล้มือเก็บไว้ก่อที่หลบภัย คืน true ถ้ากำลังขุด */
	private static boolean stockShelterBlocks(Minecraft client) {
		var player = client.player;
		if (BlockPlacer.count(player.getInventory(), BlockPlacer::isScaffold) >= SHELTER_STOCK || !player.onGround()) {
			return false;
		}
		if (scaffoldDigTarget == null || client.level.getBlockState(scaffoldDigTarget).isAir()
				|| scaffoldDigTarget.distToCenterSqr(player.getEyePosition()) > 16.0) {
			scaffoldDigTarget = findDiggableDirt(client);
			scaffoldDigTicks = 0;
			if (scaffoldDigTarget == null) return false;
		}
		if (++scaffoldDigTicks > 100) return false; // ขุดไม่ออก: ไม่ให้ขวางงานหลัก
		faceBlock(client, scaffoldDigTarget);
		selectToolForBlock(client, client.level.getBlockState(scaffoldDigTarget));
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(true);
		return true;
	}

	private static void resetSurvival() {
		SURVIVAL.reset();
		Shelter.reset();
		shelterExit = null;
		escapeTarget = null;
		shieldThreat = null;
		shieldHoldUntil = 0;
		lavaRefuge = null;
		lavaHoldTicks = 0;
		alarmedMobs.clear();
		followWaiting = false;
	}

	private static void releaseBackOff(Minecraft client) {
		if (backingOff) client.options.keyDown.setDown(false);
		backingOff = false;
		// โล่ยกค้างเฉพาะ tick ที่สั่ง พฤติกรรมอื่นจะได้ไม่เดินช้าเพราะปุ่มค้าง
		if (shieldUp) client.options.keyUse.setDown(false);
		shieldUp = false;
	}

	// ===================== เดินตาม (/autobot follow) =====================

	private static void startFollow(Minecraft client, String query) {
		followQuery = query.trim();
		followWaiting = false;
		LEADER.reset();
		TRAVEL.reset();
		portalTarget = null;
		leaderRestSpot = null;
		arrivedBeside = false;
		targetWood = null;
		targetOre = null;
		clearPath();
		String who = followQuery.isEmpty() ? "the nearest player" : followQuery;
		chatMessage(client, "Following " + who + ". Use /autobot follow stop to end.");
		if (client.level != null && findLeader(client) == null) {
			chatMessage(client, "I cannot see " + who + " yet. I will look for them in this world.");
		}
		if (!autoMode) chatMessage(client, "Press , to start the bot.");
	}

	private static void stopFollow(Minecraft client) {
		if (followQuery == null) return;
		followQuery = null;
		followWaiting = false;
		workAnchor = null;
		LEADER.reset();
		TRAVEL.reset();
		clearPath();
		if (autoMode) stopInputs(client);
		chatMessage(client, "Stopped following.");
	}

	/** เปลี่ยนมิติแล้วเส้นทางและเป้าหมายในโลกเดิมใช้ไม่ได้อีก */
	private static void handleDimensionChange(Minecraft client) {
		var dimension = client.level.dimension();
		if (dimension.equals(currentDimension)) return;
		if (currentDimension != null) {
			TRAVEL.reset();
			clearPath();
			resetSurvival();
			targetWood = null;
			targetOre = null;
			targetItem = null;
			targetItemStack = null;
			targetAnimal = null;
			targetForage = null;
			pillarBase = null;
			stuckAnchor = null;
			placedScaffold.clear();
		}
		currentDimension = dimension;
		portalTarget = null;
	}

	private static LivingEntity findLeader(Minecraft client) {
		var player = client.player;
		List<LivingEntity> living = new ArrayList<>();
		for (var entity : client.level.entitiesForRendering()) {
			if (entity == player || !(entity instanceof LivingEntity other) || !other.isAlive()) continue;
			// เจอตัวเดิมที่ตามอยู่: เลือกตัวนั้น ไม่สลับไปตัวชนิดเดียวกันที่อยู่ใกล้กว่า
			if (other.getUUID().equals(LEADER.id())) {
				LEADER.seen(other);
				return other;
			}
			living.add(other);
		}
		if (LEADER.id() != null) return null;
		List<FollowTargets.Candidate> candidates = new ArrayList<>();
		for (LivingEntity entity : living) {
			boolean isPlayer = entity instanceof net.minecraft.world.entity.player.Player;
			candidates.add(new FollowTargets.Candidate(entity.getId(),
					isPlayer ? entity.getScoreboardName() : null,
					entity.getCustomName() == null ? null : entity.getCustomName().getString(),
					entityPath(entity), player.distanceTo(entity)));
		}
		FollowTargets.Candidate chosen = FollowTargets.choose(followQuery, candidates);
		LivingEntity leader = chosen == null ? null : (LivingEntity) client.level.getEntity(chosen.id());
		if (leader != null) LEADER.seen(leader);
		return leader;
	}

	private static void runFollowStep(Minecraft client) {
		var player = client.player;
		followWaiting = false;
		if (runTicks % 20 == 0) LEADER.request(client, followQuery);
		LivingEntity leader = findLeader(client);
		if (leader != null) {
			portalTarget = null;
			double distance = player.distanceTo(leader);
			if (avoidLavaBeside(client, leader, distance)) return;
			if (mayWorkBeside(leader, distance) && runFollowWork(client, leader)) return;
			workAnchor = null;
			if (!arrivedBeside || distance > WORK_LEASH) dropWorkTargets();
			if (distance <= FOLLOW_DISTANCE && player.hasLineOfSight(leader)) {
				waitBeside(client, leader);
				return;
			}
			travelTo(client, followPoint(client, leader), distance <= FOLLOW_DISTANCE ? 1.5 : 2.5);
			return;
		}
		workAnchor = null;
		dropWorkTargets();
		LeaderTracker.Report report = LEADER.report();
		if (report != null && !report.dimension().equals(client.level.dimension())) {
			followThroughPortal(client);
			return;
		}
		BlockPos destination = report != null ? report.position() : LEADER.lastSeen(client.level.dimension());
		if (destination != null && destination.distSqr(player.blockPosition()) > 9.0) {
			travelTo(client, destination, 2.5);
			return;
		}
		stopInputs(client);
		followWaiting = true;
		oreNotice(client, "Lost sight of the one I am following. Waiting here.");
	}

	/**
	 * ลาวาไหลเข้ามาตอนอยู่ข้างคนที่ตาม: ถอยไปจุดปลอดภัยก่อนที่จะโดนตัว และไม่เดินกลับเข้าไปขณะรอบตัวเขายังมีลาวาไหล
	 * @return true ถ้า tick นี้ใช้ไปกับการหลบ
	 */
	private static boolean avoidLavaBeside(Minecraft client, LivingEntity leader, double distance) {
		if (distance <= FOLLOW_DISTANCE) lavaHoldTicks = 0;
		if (distance > LAVA_WATCH) {
			lavaRefuge = null;
			lavaHoldTicks = 0;
			return false;
		}
		var level = client.level;
		BlockPos feet = standingCell(client);
		if (lavaRefuge == null) {
			if (Hazards.isDangerousStand(level, feet) || flowingLavaWithin(level, feet, 2)) {
				lavaRefuge = findLavaRefuge(client, feet, leader.blockPosition());
				if (lavaRefuge == null) return false;
			} else if (distance > FOLLOW_DISTANCE && lavaHoldTicks < LAVA_HOLD_MAX && flowingLavaWithin(level, leader.blockPosition(), 2)) {
				// รอให้ลาวาข้างคนที่ตามหยุดไหล แต่รอได้จำกัดเวลา: ถ้าเขายืนข้างลาวาไหลนิ่งๆ จะรอค้างตลอดไม่ได้
				lavaHoldTicks++;
				stopInputs(client);
				followWaiting = true;
				return true;
			} else {
				return false;
			}
		}
		if (feet.distSqr(lavaRefuge) <= 1.0 || flowingLavaWithin(level, lavaRefuge, 2)) {
			lavaRefuge = null; // ถึงแล้ว หรือลาวาไหลมาถึง: tick หน้าประเมินใหม่
			stopInputs(client);
			return true;
		}
		travelTo(client, lavaRefuge, 1.0);
		return true;
	}

	/** ลาวาที่กำลังไหล (ไม่ใช่บ่อนิ่ง) ในรัศมีแนวราบ ตั้งแต่พื้นถึงเหนือหัว */
	private static boolean flowingLavaWithin(ClientLevel level, BlockPos center, int radius) {
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -1, -radius), center.offset(radius, 3, radius))) {
			var fluid = level.getFluidState(pos);
			if (fluid.is(FluidTags.LAVA) && !fluid.isSource()) return true;
		}
		return false;
	}

	/** จุดยืนที่ห่างลาวาไหล เลือกจุดที่ใกล้ทั้งตัวเองและคนที่ตาม */
	private static BlockPos findLavaRefuge(Minecraft client, BlockPos feet, BlockPos leader) {
		BlockPos best = null;
		double bestScore = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-7, -1, -7), feet.offset(7, 1, 7))) {
			double score = pos.distSqr(feet) + pos.distSqr(leader);
			if (score >= bestScore || !canStandAt(client.level, pos) || Hazards.isDangerousStand(client.level, pos)
					|| flowingLavaWithin(client.level, pos, 3)) {
				continue;
			}
			best = pos.immutable();
			bestScore = score;
		}
		return best;
	}

	private static void travelTo(Minecraft client, BlockPos destination, double range) {
		var player = client.player;
		client.options.keyUse.setDown(false);
		List<LivingEntity> lethal = findLethal(client);
		TravelNavigator.Status status = TRAVEL.travel(client, destination, range, followBuild,
				feet -> lethal.stream().anyMatch(mob -> mob.distanceToSqr(feet.getX() + 0.5, feet.getY(),
						feet.getZ() + 0.5) < LETHAL_NO_GO * LETHAL_NO_GO));
		if (status == TravelNavigator.Status.NO_PATH) {
			client.options.keyAttack.setDown(false);
			moveToward(client, destination.getX() + 0.5 - player.getX(), destination.getZ() + 0.5 - player.getZ());
		} else if (status == TravelNavigator.Status.ARRIVED) {
			stopInputs(client);
			followWaiting = true;
		}
	}

	/** เป้าหมายบินหรือกระโดดอยู่กลางอากาศ: ไปยืนบนพื้นใต้ตัวเขา ไม่ต่อเสาขึ้นไปหา */
	private static BlockPos followPoint(Minecraft client, LivingEntity leader) {
		BlockPos at = leader.blockPosition();
		if (isGrounded(client, leader)) return at;
		for (int down = 0; down <= 48; down++) {
			BlockPos floor = at.below(down + 1);
			if (!isEmptyCollision(client.level, floor) || !client.level.getFluidState(floor).isEmpty()) return floor.above();
		}
		return at;
	}

	/** ยืนบนอะไรสักอย่างหรืออยู่ในน้ำ (ค่า onGround ของเอนทิตีอื่นฝั่ง client เชื่ออย่างเดียวไม่ได้) */
	private static boolean isGrounded(Minecraft client, LivingEntity entity) {
		return entity.onGround() || entity.isInWater() || !isEmptyCollision(client.level,
				BlockPos.containing(entity.getX(), entity.getY() - 0.2, entity.getZ()));
	}

	private static void waitBeside(Minecraft client, LivingEntity leader) {
		var player = client.player;
		clearPath();
		TRAVEL.reset();
		// ระหว่างรอ: เก็บของที่หล่นใกล้ๆ และขุดดินสำรองไว้ก่อที่หลบ
		ItemEntity drop = findNearbyItem(client);
		if (drop != null && player.distanceTo(drop) < 4.0 && leader.distanceTo(drop) < 6.0) {
			client.options.keyAttack.setDown(false);
			moveToward(client, drop.getX() - player.getX(), drop.getZ() - player.getZ());
			return;
		}
		if (stockShelterBlocks(client)) return;
		stopInputs(client);
		faceEntity(player, leader);
		followWaiting = true;
	}

	/**
	 * แวะทำงานได้เมื่อเดินมาถึงตัวแล้วและเขาหยุดอยู่กับที่สักพัก
	 * (ถ้าทำงานทันทีที่เข้าระยะ บอทจะตัดไม้กลางทางแทนที่จะตามไปให้ถึง)
	 */
	private static boolean mayWorkBeside(LivingEntity leader, double distance) {
		if (leaderRestSpot == null || leader.blockPosition().distSqr(leaderRestSpot) > LEADER_MOVED * LEADER_MOVED) {
			leaderRestSpot = leader.blockPosition().immutable();
			leaderRestSince = runTicks;
			arrivedBeside = false;
		}
		if (distance <= FOLLOW_DISTANCE + 1.0) arrivedBeside = true;
		return arrivedBeside && distance <= WORK_LEASH && runTicks - leaderRestSince >= REST_BEFORE_WORK;
	}

	/** แวะทำงานใกล้คนที่ตาม (หาอาหาร ขุดแร่ที่สั่งไว้ ตัดไม้) คืน true ถ้า tick นี้ใช้ทำงาน */
	private static boolean runFollowWork(Minecraft client, LivingEntity leader) {
		if (isCrafting() || CookingManager.isBusy()) {
			workAnchor = leader.blockPosition();
		} else {
			// เป้าหมายกำลังเดินทางหรือลอยตัวอยู่: ตามก่อน
			if (!isGrounded(client, leader) || leader.isInWater() || client.player.isInWater()) return false;
			workAnchor = leader.blockPosition();
		}
		if (runTicks >= workScanTick) {
			workScanTick = runTicks + 20;
			if (foodAuto) checkAutoFood(client);
			workAvailable = foodWorkAvailable(client) || oreWorkAvailable(client) || woodWorkAvailable(client);
		}
		if (!workAvailable) return false;
		if (updateStuckWatchdog(client)) return true;
		if (targetItem != null && (!targetItem.isAlive() || ++itemChaseTicks > 200)) {
			if (targetItem.isAlive()) ignoredItems.add(targetItem.getId());
			targetItem = null;
			targetItemStack = null;
			clearPath();
		}
		if (targetItem == null && !isOnOwnScaffold(client) && pillarBase == null) {
			ItemEntity drop = findNearbyItem(client);
			if (drop != null && withinLeash(drop.blockPosition())) {
				targetItem = drop;
				itemChaseTicks = 0;
				targetItemStack = drop.getItem().copy();
				targetItemCountBefore = countMatchingItems(client, targetItemStack);
				itemCollectionStatus = ItemCollectionStatus.APPROACHING;
			}
		}
		if (targetItem != null) {
			handleItem(client);
			return true;
		}
		if (foodWorkAvailable(client) && runFoodTask(client)) return true;
		if (oreWorkAvailable(client)) {
			runOreTask(client);
			return true;
		}
		return woodWorkAvailable(client) && runGatherStep(client, false);
	}

	private static boolean foodWorkAvailable(Minecraft client) {
		if (cookFurnace != null && runTicks >= cookReadyTick) return withinLeash(cookFurnace);
		if (!foodTaskActive()) return false;
		if (foodStock(client) >= foodTaskTarget || countItemPath(client, "wheat") >= 3) return true;
		return switch (foodSource) {
			case HUNT -> (targetAnimal != null && targetAnimal.isAlive()) || findHuntTarget(client) != null;
			case FRUIT -> targetForage != null
					|| findBlockNearby(client, 16, 6, pos -> isForageReady(client.level, pos)) != null;
			case FARM -> targetForage != null
					|| findBlockNearby(client, 16, 4, pos -> isMatureCrop(client.level, pos)) != null;
		};
	}

	private static boolean oreWorkAvailable(Minecraft client) {
		if (oreTask == null) return false;
		int level = bestPickaxeLevel(client);
		return level >= oreTask.requiredLevel() && level != OreCatalog.NO_PICKAXE
				&& (targetOre != null || findOreForTask(client, level) != null);
	}

	private static boolean woodWorkAvailable(Minecraft client) {
		if (oreTask != null || !ResourcePlanner.needsMoreWood(countLogs(client))) return false;
		return targetWood != null || isOnOwnScaffold(client) || findNearbyLog(client, (int) WORK_LEASH) != null;
	}

	private static boolean withinLeash(BlockPos pos) {
		return followQuery == null || workAnchor == null || pos.distSqr(workAnchor) <= WORK_LEASH * WORK_LEASH;
	}

	private static void dropWorkTargets() {
		targetWood = null;
		targetOre = null;
		targetAnimal = null;
		targetForage = null;
		targetItem = null;
		targetItemStack = null;
		pillarBase = null;
		workAvailable = false;
		workScanTick = 0;
	}

	/** เป้าหมายอยู่อีกมิติ: ไปที่พอร์ทัลใกล้จุดที่เห็นเขาล่าสุด แล้วยืนในพอร์ทัลจนข้ามไป */
	private static void followThroughPortal(Minecraft client) {
		var player = client.player;
		if (isPortal(client, player.blockPosition())) {
			stopInputs(client);
			TRAVEL.reset();
			followWaiting = true;
			return;
		}
		BlockPos spot = LEADER.lastSeen(client.level.dimension());
		if (spot == null) {
			stopInputs(client);
			followWaiting = true;
			oreNotice(client, "The one I follow is in another dimension. Take me near the portal they used.");
			return;
		}
		if (portalTarget != null && !isPortal(client, portalTarget)) portalTarget = null;
		if (portalTarget == null && runTicks % 10 == 0) {
			double best = Double.MAX_VALUE;
			for (BlockPos pos : BlockPos.betweenClosed(spot.offset(-16, -8, -16), spot.offset(16, 8, 16))) {
				if (!isPortal(client, pos) || isPortal(client, pos.below())) continue;
				double distance = pos.distSqr(spot);
				if (distance < best) {
					best = distance;
					portalTarget = pos.immutable();
				}
			}
		}
		if (portalTarget == null) {
			if (spot.distSqr(player.blockPosition()) > 9.0) {
				travelTo(client, spot, 2.5);
			} else {
				stopInputs(client);
				followWaiting = true;
				oreNotice(client, "The one I follow left this dimension and I cannot find the portal.");
			}
			return;
		}
		double dx = portalTarget.getX() + 0.5 - player.getX();
		double dz = portalTarget.getZ() + 0.5 - player.getZ();
		if (Math.hypot(dx, dz) <= 2.5 && Math.abs(portalTarget.getY() - player.getY()) <= 1.0) {
			TRAVEL.reset();
			client.options.keyAttack.setDown(false);
			moveToward(client, dx, dz);
			client.options.keySprint.setDown(false);
		} else {
			travelTo(client, portalTarget, 1.5);
		}
	}

	private static boolean isPortal(Minecraft client, BlockPos pos) {
		return blockPath(client.level, pos).endsWith("_portal");
	}

	// [1] กำหนดชุดสถานะการนำทาง
    private enum NavigationResult { ARRIVED, MOVING, NO_PATH }

    /**
     * เดินตามเส้นทาง A* และคำนวณเส้นทางใหม่เมื่อเป้าหมายเปลี่ยน หรือบล็อกบนเส้นทางถูกขวาง
     * 
     * @param client ออบเจกต์ตัวควบคุมเกม Minecraft
     * @param target พิกัดเป้าหมาย (BlockPos)
     * @param range ระยะโต้ตอบที่อนุญาต
     * @return NavigationResult ผลลัพธ์การนำทาง (ARRIVED, MOVING, หรือ NO_PATH)
     */
    private static NavigationResult navigateToInteraction(Minecraft client, BlockPos target, double range) {
        var player = client.player;
        
        // [2] Guard Clause: ตรวจสอบความปลอดภัยเบื้องต้น ป้องกัน NullPointerException (NPE)
        if (player == null || client.level == null) return NavigationResult.NO_PATH;

        // [3] คำนวณระยะห่างแกน X, Y, Z ระหว่างผู้เล่นกับเป้าหมาย (อ้างอิงจากจุดศูนย์กลางบล็อก +0.5)
        double tx = target.getX() + 0.5 - player.getX();
        double ty = target.getY() + 0.5 - player.getEyeY();
        double tz = target.getZ() + 0.5 - player.getZ();

        // [4] หากระยะห่างปัจจุบันน้อยกว่าหรือเท่ากับระยะ range ที่กำหนด คืนค่า ARRIVED (ถึงจุดหมายแล้ว)
        if (tx * tx + ty * ty + tz * tz <= range * range) return NavigationResult.ARRIVED;

        return followPath(client, target, () -> {
            List<BlockPos> goals = new ArrayList<>();
            int radius = (int) Math.ceil(range) + 1;
            // สแกนหาโหนดเป้าหมายที่ยืนได้อย่างปลอดภัยรอบๆ รัศมี range
            for (BlockPos candidate : BlockPos.betweenClosed(
                    target.offset(-radius, -radius, -radius), target.offset(radius, radius, radius))) {
                if (!canStandAt(client.level, candidate)) continue;
                double gx = candidate.getX() - target.getX();
                double gy = candidate.getY() - target.getY();
                double gz = candidate.getZ() - target.getZ();
                if (gx * gx + gy * gy + gz * gz <= range * range) goals.add(candidate.immutable());
            }
            return goals;
        });
    }

    /**
     * เดินตาม A* ไปยังจุดยืนจุดใดจุดหนึ่งใน goals
     * @param pathKey ใช้ระบุว่าเป้าหมายเปลี่ยนหรือยัง (เปลี่ยนเมื่อไรจะคำนวณเส้นทางใหม่)
     */
    private static NavigationResult followPath(Minecraft client, BlockPos pathKey, Supplier<List<BlockPos>> goalSupplier) {
        var player = client.player;
        BlockPos target = pathKey;

        // [4.5] กำลังลอยกลางอากาศ (หลังกระโดด/ตก): ห้ามคำนวณเส้นทางใหม่ เพราะตำแหน่งกลางอากาศ
        // ไม่ใช่จุดที่ยืนได้ A* จะคืนเส้นทางว่าง แล้วบอทจะสลับไปโหมดสำรองจนดูเหมือนค้าง
        if (!player.onGround() && !player.isInWater()) {
            if (!activePath.isEmpty() && pathIndex < activePath.size()) {
                BlockPos next = activePath.get(pathIndex);
                facePosition(player, next.getX() + 0.5 - player.getX(), 0.0, next.getZ() + 0.5 - player.getZ());
            }
            client.options.keyJump.setDown(false);
            return NavigationResult.MOVING;
        }
        BlockPos here = standingCell(client);

        // [5] เช็กเงื่อนไขการคำนวณเส้นทางใหม่: เป้าหมายเปลี่ยน โหนดถัดไปถูกบล็อกขวาง หรือหลุดออกนอกเส้นทาง
        boolean targetChanged = pathTarget == null || !pathTarget.equals(target);
        boolean nextBlocked = !activePath.isEmpty() && pathIndex < activePath.size()
                && !canStandAt(client.level, activePath.get(pathIndex));
        boolean offPath = !activePath.isEmpty() && pathIndex < activePath.size()
                && here.distManhattan(activePath.get(pathIndex)) > 3;

        // [6] สั่งประมวลผล A* ใหม่เมื่อเข้าเงื่อนไข หรือ Cooldown หมดลง
        if (targetChanged || activePath.isEmpty() || nextBlocked || offPath || pathRefreshCooldown-- <= 0) {
            List<BlockPos> goals = goalSupplier.get();

            // เรียกใช้อัลกอริทึม A* เพื่อค้นหาเส้นทาง
            activePath = PATHFINDER.findPathToAny(here, goals, safePassability(client, here), 1800);
            pathTarget = target.immutable();
            pathIndex = activePath.size() > 1 ? 1 : 0;
            pathRefreshCooldown = 10; // รีเซ็ต Cooldown การสแกน A* ใหม่เป็น 10 Ticks

            if (activePath.isEmpty()) return NavigationResult.NO_PATH;
        }

        // [7] ขยับ pathIndex ไปยังโหนดถัดไป: ถ้ายืนอยู่บนโหนดใดใน 4 โหนดข้างหน้า ให้ข้ามไปเลย
        // (เดิมเทียบแค่โหนดเดียวด้วย blockPosition ถ้าวิ่งเลยหรือยืนบนแผ่นหิน index จะไม่ขยับและเดินวน)
        for (int i = pathIndex; i < Math.min(activePath.size(), pathIndex + 4); i++) {
            if (activePath.get(i).equals(here)) {
                pathIndex = i + 1;
                break;
            }
        }

        // [8] หากเดินครบทุกโหนดในเส้นทางแล้ว ให้ล้างเส้นทางแล้ว คืนค่า ARRIVED
        if (pathIndex >= activePath.size()) {
            clearPath();
            return NavigationResult.ARRIVED;
        }

        // [9] ดึงพิกัดถัดไปจากเส้นทาง หากยืนไม่ได้ให้ยกเลิกการเดิน
        BlockPos next = activePath.get(pathIndex);
        if (!canStandAt(client.level, next)) {
            clearPath();
            stopInputs(client);
            return NavigationResult.MOVING;
        }

        // [10] คำนวณองศาหมุนหน้า และสั่งกดปุ่มเดินหน้า/กระโดดไปยังโหนดถัดไป
        double mx = next.getX() + 0.5 - player.getX();
        double mz = next.getZ() + 0.5 - player.getZ();
        facePosition(player, mx, 0.0, mz);
        startSprintForward(client, shouldJumpTowardNext(client, here, next));
        client.options.keyAttack.setDown(false);

        return NavigationResult.MOVING;
    }

	private static void clearPath() {
		activePath = List.of();
		pathTarget = null;
		pathIndex = 0;
		pathRefreshCooldown = 0;
	}

	/**
	 * กระโดดเฉพาะเมื่อโหนดถัดไปของ A* สูงกว่าจุดที่ยืนจริง และเหนือหัวว่าง
	 * (เดิมดูทิศจาก getDirection() ซึ่งไม่ตรงกับทิศของเส้นทางเสมอ ทำให้กระโดดโดยไม่จำเป็นวนไปเรื่อยๆ)
	 */
	private static boolean shouldJumpTowardNext(Minecraft client, BlockPos here, BlockPos next) {
		var player = client.player;
		if (player == null || !player.onGround()) return false;
		return next.getY() > here.getY() && isEmptyCollision(client.level, here.above(2));
	}

	/** ศัตรูที่อยู่ในระยะอันตราย เรียงจากใกล้ไปไกล */
	private static List<LivingEntity> findHostiles(Minecraft client) {
		var player = client.player;
		if (player == null || client.level == null) {
			return List.of();
		}
		// Slime ไม่ได้สืบทอด Monster ใน Minecraft เวอร์ชันนี้ แต่เป็น Enemy เช่นเดียวกับศัตรูทั่วไป
		List<LivingEntity> hostiles = client.level.getEntitiesOfClass(
				LivingEntity.class,
				player.getBoundingBox().inflate(32.0),
				mob -> {
					if (!(mob instanceof Enemy) || !mob.isAlive() || !isProvoked(mob)) return false;
					double range = safeDistance(mob) + (alarmedMobs.contains(mob.getId()) ? ALARM_MARGIN : 0.0);
					return mob.distanceToSqr(player) <= range * range
							// ไม่นับมอนสเตอร์ในถ้ำใต้ดินหรือหลังกำแพงที่มองไม่เห็น ยกเว้นตัวที่อยู่ใกล้มาก
							&& (player.hasLineOfSight(mob)
									|| (mob.distanceToSqr(player) <= 25.0 && Math.abs(mob.getY() - player.getY()) <= 2.0));
				}
		).stream()
				.sorted((first, second) -> Double.compare(
						first.distanceToSqr(player), second.distanceToSqr(player)))
				.toList();
		alarmedMobs.clear();
		hostiles.forEach(mob -> alarmedMobs.add(mob.getId()));
		return hostiles;
	}

	/** Enderman และ Zombified Piglin ไม่โจมตีก่อน ตีมันก่อนคือหาเรื่องตาย จึงนับเฉพาะตอนมันโกรธแล้ว */
	private static boolean isProvoked(LivingEntity mob) {
		String path = entityPath(mob);
		if (!path.equals("enderman") && !path.equals("zombified_piglin")) return true;
		return mob instanceof net.minecraft.world.entity.Mob angry && angry.isAggressive();
	}

	/** ระยะนี้กัน Creeper ระเบิด กัน Warden และให้ทันก่อนมอนสเตอร์ยิงไกล */
	private static double safeDistance(LivingEntity mob) {
		if (mob instanceof Warden) return 24.0;
		return switch (entityPath(mob)) {
			case "skeleton", "stray", "bogged", "parched", "pillager" -> RANGED_DISTANCE;
			default -> 12.0;
		};
	}

	private static boolean mustKeepDistanceFrom(LivingEntity mob) {
		return mob instanceof Creeper || mob instanceof Warden;
	}

	/** เริ่มกินเมื่อระดับอาหารต่ำ แล้วถือปุ่มใช้ไอเทมจนอาหารกลับมาเต็ม */
	private static boolean handleAutoEating(Minecraft client) {
		var player = client.player;
		if (player == null) return false;
		int food = player.getFoodData().getFoodLevel();
		if (food >= 20) {
			stopEating(client, true);
			return false;
		}

		int foodSlot = findBestFoodSlot(player);
		if (foodSlot >= 9) {
			// อาหารอยู่ในกระเป๋าด้านใน: สลับขึ้น hotbar ก่อนกิน
			String foodPath = BlockPlacer.pathOf(player.getInventory().getItem(foodSlot));
			foodSlot = BlockPlacer.prepareHotbar(client, stack -> BlockPlacer.pathOf(stack).equals(foodPath));
		}
		if (foodSlot < 0) {
			stopEating(client, true);
			if (food <= 6) {
				if (foodNoticeCooldown-- <= 0) {
					foodNoticeCooldown = 100;
					chatMessage(client, "Food is critical and I have no safe food; continuing until you stop it.");
				}
				return false;
			}
			if (foodNoticeCooldown-- <= 0) {
				foodNoticeCooldown = 100;
				chatMessage(client, "Food is low and I have no safe food. Use /autobot food <amount> or give me food.");
			}
			return false;
		}

		if (!autoEating) {
			autoEating = true;
			previousFoodSlot = player.getInventory().getSelectedSlot();
		}
		player.getInventory().setSelectedSlot(foodSlot);
		client.options.keyUp.setDown(false);
		client.options.keyAttack.setDown(false);
		// กำลังยกโล่ค้างอยู่ ต้องปล่อยปุ่มก่อนหนึ่ง tick ไม่งั้นเกมยกโล่ต่อและไม่ได้กิน
		client.options.keyUse.setDown(!isUsing(client, InteractionHand.OFF_HAND));
		return true;
	}

	private static int findBestFoodSlot(net.minecraft.client.player.LocalPlayer player) {
		int bestSlot = -1;
		int bestScore = Integer.MIN_VALUE;
		var inventory = player.getInventory();
		// ค้นทั้งกระเป๋า (0-35) และเลือกของที่อิ่มที่สุดก่อน; ไก่ดิบ/เนื้อเน่า ฯลฯ ไม่กิน (FoodCatalog.isSafeToEat)
		for (int slot = 0; slot < 36; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || stack.get(DataComponents.FOOD) == null) continue;
			String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
			if (!FoodCatalog.isSafeToEat(path)) continue;
			int score = FoodCatalog.eatPriority(path) + (slot < 9 ? 1 : 0);
			if (stack.getCount() > 1) score += 1;
			if (score > bestScore) {
				bestScore = score;
				bestSlot = slot;
			}
		}
		return bestSlot;
	}

	private static void stopEating(Minecraft client, boolean restoreSlot) {
		client.options.keyUse.setDown(false);
		if (restoreSlot && autoEating && previousFoodSlot >= 0 && client.player != null) {
			client.player.getInventory().setSelectedSlot(previousFoodSlot);
		}
		autoEating = false;
		previousFoodSlot = -1;
	}

	private static void handleMob(Minecraft client) {
		var player = client.player;
		if (player == null || targetMob == null || !targetMob.isAlive() || client.gameMode == null) {
			stopInputs(client);
			return;
		}

		selectWeapon(client);
		faceEntity(player, targetMob);
		double distance = player.distanceTo(targetMob);
		boolean mayWalk = !isOnOwnScaffold(client);
		// ระหว่างรอดาบฟื้นแรง ยกโล่กัน (ถ้ามี) และถอยออกห่างให้มอนสเตอร์ตีไม่ถึง
		shieldUp = CombatGear.holdsShield(client) && distance < 4.0 && player.getAttackStrengthScale(0.5F) < 0.9F;
		client.options.keyUse.setDown(shieldUp);
		if (mayWalk && distance < 2.5 && player.getAttackStrengthScale(0.5F) < 0.9F) {
			client.options.keyDown.setDown(true);
			backingOff = true;
		}
		client.options.keyUp.setDown(mayWalk && distance > 2.8);
		client.options.keySprint.setDown(mayWalk && distance > 3.5);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(false);
		// ไล่ตามมอนสเตอร์แล้วเจอขั้นบันได 1 บล็อก: กระโดดขึ้นไป ไม่ยืนติดอยู่หน้าขั้น
		BlockPos feet = standingCell(client);
		BlockPos ahead = feet.relative(player.getDirection());
		if (mayWalk && distance > 2.8 && player.onGround()
				&& !canStandAt(client.level, ahead) && canStepUp(client.level, feet, ahead)) {
			client.options.keyJump.setDown(true);
		}
		if (mobAttackCooldown > 0) mobAttackCooldown--;
		if (distance > 3.5 || mobAttackCooldown > 0 || player.getAttackStrengthScale(0.5F) < 0.9F) {
			criticalJumpTicks = 0;
			return;
		}

		// Critical hit ต้องโจมตีขณะกำลังตก และห้าม sprint จึงกระโดดหนึ่งครั้งก่อนแล้วรอจังหวะตก
		if (canAttemptCritical(player)) {
			client.options.keyUp.setDown(false);
			client.options.keySprint.setDown(false);
			if (player.onGround()) {
				criticalJumpTicks = 1;
				client.options.keyJump.setDown(true);
				return;
			}
			criticalJumpTicks++;
			if (player.getDeltaMovement().y >= 0.0 && criticalJumpTicks < 12) return;
		}

		if (distance <= 3.5) {
			client.gameMode.attack(player, targetMob);
			player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
			mobAttackCooldown = 4;
			criticalJumpTicks = 0;
		}
	}

	private static boolean canAttemptCritical(net.minecraft.client.player.LocalPlayer player) {
		return !player.isInWater() && !player.onClimbable() && !player.isPassenger();
	}

	private static ItemEntity findNearbyItem(Minecraft client) {
		var player = client.player;
		if (player == null || client.level == null) return null;
		// เก็บดิน/หินที่หล่นด้วยเมื่อบล็อกสำหรับต่อเสาเหลือน้อย
		boolean wantsScaffold = BlockPlacer.count(player.getInventory(), BlockPlacer::isScaffold) < 16;
		return client.level.getEntitiesOfClass(
				ItemEntity.class,
				player.getBoundingBox().inflate(16.0),
				item -> item.isAlive() && !ignoredItems.contains(item.getId())
						&& (ResourcePlanner.isWantedItem(item)
								|| FoodCatalog.isFoodRelated(BlockPlacer.pathOf(item.getItem()))
								|| (wantsScaffold && BlockPlacer.isScaffold(item.getItem())))
						&& InventoryManager.canStore(player, item.getItem())
		).stream()
				.min((first, second) -> Double.compare(
						first.distanceToSqr(player), second.distanceToSqr(player)))
				.orElse(null);
	}

	private static void handleItem(Minecraft client) {
		var player = client.player;
		if (player == null || targetItem == null || !targetItem.isAlive()) {
			if (player != null && targetItemStack != null) {
				int countAfter = countMatchingItems(client, targetItemStack);
				if (countAfter > targetItemCountBefore) {
					itemCollectionStatus = ItemCollectionStatus.COLLECTED;
					chatMessage(client, "Item collected: "
							+ BuiltInRegistries.ITEM.getKey(targetItemStack.getItem()).getPath());
				} else if (!InventoryManager.canStore(player, targetItemStack)) {
					itemCollectionStatus = ItemCollectionStatus.INVENTORY_FULL;
					chatMessage(client, "Item not collected: inventory is full.");
				} else {
					itemCollectionStatus = ItemCollectionStatus.DESPAWNED;
				}
			}
			targetItem = null;
			targetItemStack = null;
			targetItemCountBefore = 0;
			stopInputs(client);
			return;
		}
		double dx = targetItem.getX() - player.getX();
		double dy = targetItem.getY() - player.getEyeY();
		double dz = targetItem.getZ() - player.getZ();
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (distance <= 1.5) {
			stopInputs(client);
			return;
		}
		NavigationResult route = navigateToInteraction(client, targetItem.blockPosition(), 1.5);
		if (route == NavigationResult.MOVING) return;
		moveToward(client, dx, dz);
	}

	/** เดินตรงไปทาง dx,dz: กระโดดขึ้นขั้น 1 บล็อก ลงเนิน 1 บล็อก และอ้อมเมื่อเจอกำแพงสูง */
	private static void moveToward(Minecraft client, double dx, double dz) {
		var player = client.player;
		client.options.keyAttack.setDown(false);
		// กำลังอ้อมอยู่: เดินทิศอ้อมต่อให้ครบก่อน ไม่หันกลับหาเป้าหมายทุก tick (สาเหตุอาการส่ายไปมาแต่ไม่ขยับ)
		if (detourTicks > 0) {
			detourTicks--;
			player.setYRot(detourYaw);
			player.setXRot(0.0F);
			BlockPos feet = standingCell(client);
			BlockPos ahead = feet.relative(player.getDirection());
			boolean step = !canStandAt(client.level, ahead) && canStepUp(client.level, feet, ahead);
			startSprintForward(client, step && player.onGround());
			return;
		}
		facePosition(player, dx, 0.0, dz);
		BlockPos feet = standingCell(client);
		BlockPos ahead = feet.relative(player.getDirection());
		if (canStandAt(client.level, ahead) || canStandAt(client.level, ahead.below())) {
			startSprintForward(client, false);
		} else if (canStepUp(client.level, feet, ahead)) {
			startSprintForward(client, player.onGround());
		} else {
			handleDetour(client, player);
		}
	}

	/**
	 * เดินสำรวจตอนยังไม่มีเป้าหมาย: เดินตรงตามแนวแกน กระโดดขึ้นขั้น ลงเนินได้
	 * ไม่เดินตกหน้าผาหรือลงน้ำลึก (เพราะ canStandAt ต้องมีพื้นแข็ง) และเลี้ยวเมื่อทางตัน
	 */
	private static void exploreForward(Minecraft client) {
		var player = client.player;
		var level = client.level;
		Direction direction = player.getDirection();
		player.setYRot(direction.toYRot());
		BlockPos feet = standingCell(client);
		BlockPos ahead = feet.relative(direction);
		if (canStandAt(level, ahead) || canStandAt(level, ahead.below())) {
			startSprintForward(client, false);
			return;
		}
		if (canStepUp(level, feet, ahead)) {
			startSprintForward(client, player.onGround());
			return;
		}
		for (Direction turn : new Direction[] {
				direction.getCounterClockWise(), direction.getClockWise(), direction.getOpposite()}) {
			BlockPos side = feet.relative(turn);
			if (canStandAt(level, side) || canStandAt(level, side.below()) || canStepUp(level, feet, side)) {
				player.setYRot(turn.toYRot());
				startSprintForward(client, false);
				return;
			}
		}
		stopInputs(client);
	}

	/** ขึ้นไปยืนบนบล็อกข้างหน้าได้ด้วยการกระโดด 1 ครั้ง (ต้องมีที่ว่างเหนือหัวตอนกระโดดด้วย) */
	private static boolean canStepUp(net.minecraft.client.multiplayer.ClientLevel level, BlockPos feet, BlockPos ahead) {
		return canStandAt(level, ahead.above()) && isEmptyCollision(level, feet.above(2));
	}

	private static int countMatchingItems(Minecraft client, ItemStack target) {
		return client.player == null ? 0 : InventoryManager.count(client.player, target);
	}

	/**
     * [Refactored 3D Detour] ฟังก์ชันหลบสิ่งกีดขวางฉุกเฉินแบบ 3 มิติ
     * ตำแหน่งในไฟล์จริง: บรรทัดที่ 684 (ใน TemplateModClient_2.java)
     */
    private static void handleDetour(Minecraft client, net.minecraft.client.player.LocalPlayer player) {
        // [1] Guard Clause: ตรวจสอบความพร้อมของตัวละครและแมปเกม ป้องกันเกม Crash
        if (player == null || client.level == null) {
            stopInputs(client);
            return;
        }

        Direction direction = player.getDirection();
        Direction left = direction.getCounterClockWise();
        Direction right = direction.getClockWise();
        BlockPos feet = standingCell(client);

        // [2] สแกนหาพิกัดทางเบี่ยงที่ยืนได้ปลอดภัย ทั้งฝั่งซ้ายและขวา แบบ 3 มิติ (Y+1, Y, Y-1)
        BlockPos detourPos = find3DDetourPos(client.level, feet.relative(left));
        Direction targetDirection = left;

        if (detourPos == null) {
            detourPos = find3DDetourPos(client.level, feet.relative(right));
            targetDirection = right;
        }

        // [3] หากสแกนทั้งซ้ายและขวาแล้วไม่เจอจุดยืนที่ปลอดภัยเลย ให้สั่งหยุดเดิน
        if (detourPos == null) {
            stopInputs(client);
            return;
        }

        // [4] หมุนมุมมอง (Yaw) ไปยังทิศทางเบี่ยงที่พบ
        player.setYRot(targetDirection.toYRot());
        player.setXRot(0.0F);
        // ยึดทิศอ้อมนี้ไว้ 10 tick (ครึ่งวินาที) ให้เดินพ้นสิ่งกีดขวางจริงก่อนหันกลับหาเป้าหมาย
        detourTicks = 10;
        detourYaw = targetDirection.toYRot();

        // [5] สั่งเดินหน้า และสั่งกระโดดอัตโนมัติถ้าจุดเบี่ยงอยู่สูงกว่าระดับเท้าเดิม (Y+1)
        boolean needJump = detourPos.getY() > feet.getY();
        startSprintForward(client, needJump);
        client.options.keyAttack.setDown(false);
    }

    /**
     * [ Helper Function เพิ่มใหม่ ] วางต่อท้ายฟังก์ชัน handleDetour (ประมาณบรรทัด 705)
     * สแกนพิกัดยืนปลอดภัยในแนวดิ่ง (+1, 0, -1 บล็อก)
     */
    private static BlockPos find3DDetourPos(net.minecraft.client.multiplayer.ClientLevel level, BlockPos sidePos) {
        if (canStandAt(level, sidePos)) return sidePos;         // ระดับความสูงเดิม (Y)
        if (canStandAt(level, sidePos.above())) return sidePos.above(); // ขึ้นเนิน 1 บล็อก (Y+1)
        if (canStandAt(level, sidePos.below())) return sidePos.below(); // ลงเนิน 1 บล็อก (Y-1)
        return null;
    }

	private static BlockPos findNearbyLog(Minecraft client, int radius) {
		var player = client.player;
		if (player == null || client.level == null) {
			return null;
		}
		BlockPos origin = player.blockPosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		int verticalRadius = Math.min(12, Math.max(5, radius / 4));
		for (BlockPos pos : BlockPos.betweenClosed(
				origin.offset(-radius, -verticalRadius, -radius),
				origin.offset(radius, verticalRadius, radius))) {
			if (!isLog(client.level, pos) || unreachableLogs.contains(pos) || !withinLeash(pos)) continue;
			double distance = pos.distToCenterSqr(player.position());
			if (distance >= bestDistance || distance > (double) radius * radius) continue;
			if (!hasNaturalLeaves(client, pos)) continue;
			best = pos.immutable();
			bestDistance = distance;
		}
		return best;
	}

	private static int countLogs(Minecraft client) {
		if (client.player == null) {
			return 0;
		}
		int total = 0;
		var inventory = client.player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			var stack = inventory.getItem(slot);
			if (stack.is(ItemTags.LOGS)) {
				total += stack.count();
			}
		}
		return total;
	}

	private static int countOreItems(Minecraft client) {
		if (client.player == null) return 0;
		int total = 0;
		var inventory = client.player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			var stack = inventory.getItem(slot);
			String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
			if (path.endsWith("_ore") || path.startsWith("raw_") || path.equals("coal")
					|| path.equals("diamond") || path.equals("emerald") || path.equals("lapis_lazuli")
					|| path.equals("redstone") || path.equals("quartz") || path.equals("amethyst_shard")) {
				total += stack.getCount();
			}
		}
		return total;
	}

	/** ต้นไม้จริง: มีใบที่เกิดเองใกล้ท่อนนี้ หรือใกล้ยอดลำต้นเดียวกัน (ต้นใหญ่ใบอยู่สูงเกินระยะสแกนจากโคน) */
	private static boolean hasNaturalLeaves(Minecraft client, BlockPos log) {
		if (hasNaturalLeavesNear(client, log)) return true;
		BlockPos top = log;
		for (int i = 0; i < 32 && isLog(client.level, top.above()); i++) top = top.above();
		return top.getY() - log.getY() > 5 && hasNaturalLeavesNear(client, top);
	}

	/** มีใบไม้ที่เกิดเอง (ไม่ใช่ใบที่ผู้เล่นวาง) อยู่ใกล้ด้านบน */
	private static boolean hasNaturalLeavesNear(Minecraft client, BlockPos log) {
		for (BlockPos pos : BlockPos.betweenClosed(log.offset(-2, 0, -2), log.offset(2, 7, 2))) {
			BlockState state = client.level.getBlockState(pos);
			if (state.is(BlockTags.LEAVES) && !booleanProperty(state, "persistent")) return true;
		}
		return false;
	}

	private static boolean isLog(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		return level.getBlockState(pos).is(BlockTags.LOGS);
	}

	private static void handleWood(Minecraft client) {
		var player = client.player;
		if (player == null || targetWood == null || client.level == null) {
			stopInputs(client);
			return;
		}
		if (!isLog(client.level, targetWood)) {
			targetWood = null;
			blockedTicks = 0;
			woodAttackTicks = 0;
			stopInputs(client);
			return;
		}
		double dx = targetWood.getX() + 0.5 - player.getX();
		double dy = targetWood.getY() + 0.5 - player.getEyeY();
		double dz = targetWood.getZ() + 0.5 - player.getZ();
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		// กำลังลอยกลางอากาศระหว่างต่อเสา ต้องวางบล็อกให้เสร็จก่อนทำอย่างอื่น
		if (pillarBase != null) {
			climbTowardLog(client, 0);
			return;
		}
		if (distance > 4.5) {
			int rise = targetWood.getY() - player.blockPosition().getY();
			double horizontal = Math.sqrt(dx * dx + dz * dz);
			// ท่อนไม้อยู่สูงเกินเอื้อม แต่เรายืนอยู่ใต้ต้นแล้ว: ต่อบล็อกใต้เท้าขึ้นไป
			if (rise >= 3 && horizontal <= 2.0) {
				climbTowardLog(client, rise);
				return;
			}
			// ท่อนถัดไปอยู่ห่างออกไปด้านข้าง/ด้านล่าง: ขุดเสาลงก่อน ไม่กระโดดลงมาให้เจ็บ
			if (isOnOwnScaffold(client)) {
				digDown(client);
				return;
			}
			woodAttackTicks = 0;
			BlockPos log = targetWood;
			NavigationResult route = rise >= 3
					? followPath(client, log, () -> standSpotsBelow(client.level, log))
					: navigateToInteraction(client, log, 4.0);
			if (route == NavigationResult.MOVING) {
				blockedTicks = 0;
				return;
			}
			// ไม่มีเส้นทาง A* หรือเดินจบแล้วแต่ยังไม่ถึงระยะ: เดินตรง/อ้อมสั้นๆ แล้วเลิกถ้าติดนานเกินไป
			if (++blockedTicks == 1) chatMessage(client, "Path blocked. Looking for a safe route.");
			if (blockedTicks >= 60) {
				abandonLog(client, "Cannot reach the tree safely. Searching for another tree.");
				return;
			}
			moveToward(client, dx, dz);
			return;
		}
		// อยู่ในระยะตีแล้ว: ไม่ต้องตรวจทางข้างหน้า (บล็อกข้างหน้ามักเป็นลำต้นเอง) แค่หันไปตี
		blockedTicks = 0;
		facePosition(player, dx, dy, dz);
		// มีคนหรือสัตว์บังลำต้นอยู่: ขยับเข้าไปให้พ้นก่อนตี
		if (isAimingAtEntity(client) && Math.hypot(dx, dz) > 1.8) {
			client.options.keyAttack.setDown(false);
			moveToward(client, dx, dz);
			client.options.keySprint.setDown(false);
			return;
		}
		if (!selectTool(client, "axe")) return;
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(true);
		// มือเปล่าใช้ ~3 วินาทีต่อท่อน; ถ้าเกิน 15 วินาทีแปลว่ามีอะไรบังอยู่
		if (++woodAttackTicks > 300) {
			abandonLog(client, "Could not break this log. Searching for another tree.");
		}
	}

	private static void abandonLog(Minecraft client, String reason) {
		if (targetWood != null) unreachableLogs.add(targetWood);
		targetWood = null;
		blockedTicks = 0;
		woodAttackTicks = 0;
		pillarBase = null;
		scaffoldDigTarget = null;
		clearPath();
		stopInputs(client);
		chatMessage(client, reason);
	}

	// ===================== ต่อเสาปีนต้นไม้ (pillar up) =====================

	/** จุดยืนบนพื้นในคอลัมน์ใต้ท่อนไม้ (รวมช่องรอบๆ 3x3) สำหรับเดินไปยืนก่อนต่อเสา */
	private static List<BlockPos> standSpotsBelow(net.minecraft.client.multiplayer.ClientLevel level, BlockPos log) {
		List<BlockPos> spots = new ArrayList<>();
		for (int ox = -1; ox <= 1; ox++) {
			for (int oz = -1; oz <= 1; oz++) {
				for (int down = 1; down <= 14; down++) {
					BlockPos candidate = log.offset(ox, -down, oz);
					if (canStandAt(level, candidate)) {
						spots.add(candidate.immutable());
						break;
					}
				}
			}
		}
		return spots;
	}

	/**
	 * ต่อเสาแบบที่ผู้เล่นทำ: มองลงตรงๆ กระโดด แล้ววางบล็อกใต้เท้าตอนตัวลอยสูงเกิน 1 บล็อก
	 * @param rise ท่อนไม้สูงกว่าเท้ากี่บล็อก (0 = แค่ทำขั้นตอนวางบล็อกที่ค้างอยู่ให้เสร็จ)
	 */
	private static void climbTowardLog(Minecraft client, int rise) {
		var player = client.player;
		var level = client.level;
		BlockPos feet = player.blockPosition();
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);

		// [1] ลอยอยู่หลังกระโดด: รอจนเท้าสูงพ้นช่องเดิม แล้ววางบล็อกลงช่องนั้น
		if (pillarBase != null) {
			client.options.keyJump.setDown(false);
			client.options.keyAttack.setDown(false);
			player.setXRot(90.0F);
			if (player.getY() >= pillarBase.getY() + 1.0 && isEmptyCollision(level, pillarBase)) {
				int slot = BlockPlacer.prepareHotbar(client, BlockPlacer::isScaffold);
				if (slot >= 0 && BlockPlacer.placeOnTop(client, slot, pillarBase.below())) {
					placedScaffold.add(pillarBase.immutable());
					pillarFailures = 0;
				} else {
					notePillarFailure(client);
				}
				pillarBase = null;
			} else if (++pillarJumpTicks > 20) {
				pillarBase = null; // กระโดดไม่ขึ้น (หัวชน/ไม่ได้อยู่บนพื้น)
				notePillarFailure(client);
			}
			return;
		}
		if (!player.onGround()) {
			client.options.keyJump.setDown(false);
			return;
		}
		if (rise > 16) {
			abandonLog(client, "This log is too high to climb. Searching for another tree.");
			return;
		}

		// [2] มีใบไม้หรือบล็อกบังเหนือหัว: ทุบออกก่อน ไม่งั้นกระโดดไม่ขึ้น
		if (!isEmptyCollision(level, feet.above(2))) {
			player.setXRot(-90.0F);
			client.options.keyJump.setDown(false);
			client.options.keyAttack.setDown(true);
			if (++woodAttackTicks > 300) abandonLog(client, "Something above my head will not break. Giving up on this log.");
			return;
		}

		// [3] เตรียมบล็อกให้พอก่อนเริ่มปีน (ปีนแล้วลงมาขุดดินเพิ่มไม่ได้)
		boolean onPillar = isOnOwnScaffold(client);
		int have = BlockPlacer.count(player.getInventory(), BlockPlacer::isScaffold);
		int needed = Math.min(8, Math.max(1, rise - 3));
		if (have == 0 || (!onPillar && have < needed)) {
			if (onPillar) {
				abandonLog(client, "Out of blocks for climbing. Coming back down.");
				return;
			}
			collectScaffold(client, needed);
			return;
		}

		// [4] มองลง กระโดด แล้วจำตำแหน่งที่จะวางบล็อก
		if (!onPillar && !targetWood.equals(climbNoticeLog)) {
			climbNoticeLog = targetWood;
			chatMessage(client, "Log is too high. Building up with blocks (" + have + " available).");
		}
		client.options.keyAttack.setDown(false);
		player.setXRot(90.0F);
		client.options.keyJump.setDown(true);
		pillarBase = feet.immutable();
		pillarJumpTicks = 0;
	}

	/** วางบล็อกพลาด 3 ครั้งติด = ต่อเสาตรงนี้ไม่ได้ (เช่น ถูกเซิร์ฟเวอร์ปฏิเสธ/ไม่มีของใน hotbar) เลิกก่อนเป็นลูปกระโดด */
	private static void notePillarFailure(Minecraft client) {
		if (++pillarFailures >= 3) {
			pillarFailures = 0;
			abandonLog(client, "Could not place blocks to climb (3 failed jumps). Searching for another tree.");
		}
	}

	/** ไม่มีบล็อกต่อเสา: ขุดดินข้างตัวทีละก้อน (ระบบเก็บของจะไปเก็บดินที่หล่นให้เอง) */
	private static void collectScaffold(Minecraft client, int needed) {
		var player = client.player;
		var level = client.level;
		if (scaffoldDigTarget != null && level.getBlockState(scaffoldDigTarget).isAir()) {
			scaffoldDigTarget = null; // ขุดเสร็จแล้ว รอบหน้าระบบเก็บของจะเดินไปเก็บดิน
			stopInputs(client);
			return;
		}
		if (scaffoldDigTarget == null) {
			scaffoldDigTarget = findDiggableDirt(client);
			scaffoldDigTicks = 0;
			if (scaffoldDigTarget == null) {
				abandonLog(client, "Need blocks to climb but there is no dirt nearby. Searching for another tree.");
				return;
			}
			chatMessage(client, "Digging dirt to build up to the high logs (need " + needed + ").");
		}
		double dx = scaffoldDigTarget.getX() + 0.5 - player.getX();
		double dy = scaffoldDigTarget.getY() + 0.5 - player.getEyeY();
		double dz = scaffoldDigTarget.getZ() + 0.5 - player.getZ();
		facePosition(player, dx, dy, dz);
		selectToolForBlock(client, client.level.getBlockState(scaffoldDigTarget));
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
		client.options.keyAttack.setDown(true);
		if (++scaffoldDigTicks > 200) {
			scaffoldDigTarget = null;
			abandonLog(client, "Could not dig dirt for climbing. Searching for another tree.");
		}
	}

	/** หาบล็อกดินที่โผล่พ้นผิวรอบตัว (ไม่ใช่ใต้เท้า และไม่ใช่จุดที่จะปลูกต้นกล้า) */
	private static BlockPos findDiggableDirt(Minecraft client) {
		var level = client.level;
		BlockPos feet = client.player.blockPosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		var builds = new com.example.client.navigation.BuildGuard(level);
		for (int ox = -2; ox <= 2; ox++) {
			for (int oz = -2; oz <= 2; oz++) {
				if (ox == 0 && oz == 0) continue;
				for (int oy = -1; oy <= 0; oy++) {
					BlockPos pos = feet.offset(ox, oy, oz).below();
					BlockState state = level.getBlockState(pos);
					if (!state.is(BlockTags.DIRT) || REPLANT.isSite(pos.above())) continue;
					// ต้องโล่งด้านบน (isAir กันไม่ให้ขุดดินใต้ต้นกล้า/ดอกไม้)
					if (!level.getBlockState(pos.above()).isAir() || builds.isNearBuild(pos)) continue;
					double distance = pos.distToCenterSqr(client.player.getEyePosition());
					if (distance < bestDistance && distance <= 16.0) {
						best = pos.immutable();
						bestDistance = distance;
					}
				}
			}
		}
		return best;
	}

	/** ยืนอยู่บนบล็อกที่บอทวางต่อเสาเองหรือไม่ (ดูบล็อกแข็งก้อนแรกใต้เท้าภายใน 3 บล็อก) */
	private static boolean isOnOwnScaffold(Minecraft client) {
		if (client.player == null || client.level == null || placedScaffold.isEmpty()) return false;
		BlockPos feet = client.player.blockPosition();
		for (int down = 1; down <= 3; down++) {
			BlockPos pos = feet.below(down);
			if (placedScaffold.contains(pos)) {
				if (!client.level.getBlockState(pos).isAir()) return true;
				placedScaffold.remove(pos);
				return false;
			}
			if (!isEmptyCollision(client.level, pos)) return false;
		}
		return false;
	}

	/** ขุดเสาที่ตัวเองวางไว้ลงทีละก้อน (มองลงตรงๆ แล้วตี) จะได้บล็อกคืนและไม่ตกลงมาเจ็บ */
	private static void digDown(Minecraft client) {
		var player = client.player;
		stopInputs(client);
		if (!player.onGround()) return; // กำลังตกลงไปยืนบนก้อนถัดไป รอก่อน
		BlockPos below = player.blockPosition().below();
		if (!placedScaffold.contains(below) || client.level.getBlockState(below).isAir()) {
			placedScaffold.remove(below);
			return;
		}
		selectToolForBlock(client, client.level.getBlockState(below));
		player.setXRot(90.0F);
		client.options.keyAttack.setDown(true);
	}

	// ===================== ปลูกต้นกล้าคืน (replant) =====================

	/** ไล่ลงตามลำต้นหาท่อนล่างสุด ถ้าตั้งอยู่บนดินให้จำไว้เป็นจุดปลูกคืน */
	private static void rememberTreeBase(Minecraft client, BlockPos log) {
		var level = client.level;
		BlockPos base = log;
		for (int i = 0; i < 24 && isLog(level, base.below()); i++) base = base.below();
		if (!level.getBlockState(base.below()).is(BlockTags.DIRT)) return;
		String logPath = BuiltInRegistries.BLOCK.getKey(level.getBlockState(base).getBlock()).getPath();
		REPLANT.remember(base, ReplantPlanner.saplingFor(logPath));
	}

	/** จุดปลูกพร้อมแล้ว: ตัดลำต้นเหนือจุดนั้นหมดแล้ว ช่องว่าง และพื้นยังเป็นดิน */
	private static boolean readyToReplant(net.minecraft.client.multiplayer.ClientLevel level, BlockPos site) {
		if (!level.getBlockState(site.below()).is(BlockTags.DIRT)) return false;
		if (!level.getBlockState(site).canBeReplaced() || !level.getFluidState(site).isEmpty()) return false;
		for (int up = 1; up <= 12; up++) {
			if (isLog(level, site.above(up))) return false;
		}
		return true;
	}

	/** มีต้นกล้าในกระเป๋าและมีจุดปลูกค้างอยู่ใกล้ๆ: เดินไปปลูก คืน true ถ้ากำลังทำงานนี้อยู่ */
	private static boolean tryReplant(Minecraft client) {
		var player = client.player;
		var level = client.level;
		if (REPLANT.isEmpty() || isOnOwnScaffold(client)) return false;
		if (BlockPlacer.count(player.getInventory(), BlockPlacer::isSapling) == 0) return false;
		BlockPos site = REPLANT.nearestSite(player.blockPosition(), 24, pos -> readyToReplant(level, pos));
		if (site == null) return false;

		double dx = site.getX() + 0.5 - player.getX();
		double dy = site.getY() - player.getEyeY();
		double dz = site.getZ() + 0.5 - player.getZ();
		if (Math.sqrt(dx * dx + dy * dy + dz * dz) > 4.0) {
			NavigationResult route = navigateToInteraction(client, site, 3.5);
			if (route == NavigationResult.MOVING) return true;
			if (route == NavigationResult.NO_PATH) {
				REPLANT.forget(site);
				return false;
			}
		}
		String preferred = REPLANT.saplingAt(site);
		int slot = BlockPlacer.prepareHotbar(client, stack -> BlockPlacer.pathOf(stack).equals(preferred));
		if (slot < 0) slot = BlockPlacer.prepareHotbar(client, BlockPlacer::isSapling);
		if (slot < 0) return false;
		stopInputs(client);
		facePosition(player, dx, dy, dz);
		String planted = BlockPlacer.pathOf(player.getInventory().getItem(slot));
		if (BlockPlacer.placeOnTop(client, slot, site.below())) {
			chatMessage(client, "Replanted " + planted + " where the tree was cut (" + site.toShortString() + ").");
		}
		REPLANT.forget(site);
		return true;
	}

	// ===================== ว่ายน้ำ (swim) =====================

	/** ตกน้ำลึก (ไม่มีพื้นให้ยืน) หรือหัวจมน้ำ */
	private static boolean needsToSwim(Minecraft client) {
		var player = client.player;
		if (player.isInLava()) return true;
		if (!player.isInWater()) return false;
		return player.isUnderWater() || !canStandAt(client.level, player.blockPosition());
	}

	/** กดกระโดดค้างเพื่อลอยขึ้นผิวน้ำ แล้วว่ายตรงไปยังฝั่งที่ใกล้ที่สุด (ถึงฝั่งก็ปีนขึ้นได้เพราะยังกดกระโดด) */
	private static void handleSwimming(Minecraft client) {
		var player = client.player;
		clearPath();
		client.options.keyAttack.setDown(false);
		client.options.keyUse.setDown(false);
		// ไม่ sprint: sprint ในน้ำคือดำน้ำตามมุมกล้อง ซึ่งจะพาจมลงไป
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(true);
		if (swimTarget == null || swimRescanCooldown-- <= 0 || !isDryStand(client.level, swimTarget)) {
			swimTarget = findNearestShore(client, 16);
			swimRescanCooldown = 20;
		}
		if (!swimNoticeSent) {
			swimNoticeSent = true;
			chatMessage(client, swimTarget != null
					? "In deep water. Swimming to the nearest shore."
					: "In deep water and no shore in sight. Swimming forward.");
		}
		if (swimTarget != null) {
			facePosition(player, swimTarget.getX() + 0.5 - player.getX(), 0.0, swimTarget.getZ() + 0.5 - player.getZ());
		} else {
			player.setXRot(0.0F);
		}
		client.options.keyUp.setDown(true);
	}

	private static boolean isDryStand(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		return canStandAt(level, pos) && level.getFluidState(pos).isEmpty();
	}

	private static BlockPos findNearestShore(Minecraft client, int radius) {
		BlockPos origin = client.player.blockPosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		// ปีนจากน้ำขึ้นบกได้สูงสุด 1 บล็อก ฝั่งที่สูงกว่านั้นว่ายไปก็ติดชนตลิ่ง (ลูปว่าย+กระโดด)
		for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-radius, -1, -radius), origin.offset(radius, 1, radius))) {
			if (badShores.contains(pos) || !isDryStand(client.level, pos)) continue;
			double distance = pos.distSqr(origin);
			if (distance < bestDistance) {
				best = pos.immutable();
				bestDistance = distance;
			}
		}
		return best;
	}

	private static boolean canStandAt(net.minecraft.client.multiplayer.ClientLevel level, BlockPos feet) {
		BlockPos head = feet.above();
		BlockPos floor = feet.below();
		return !isLava(level, feet)
				&& !isLava(level, floor)
				&& isEmptyCollision(level, feet)
				&& isEmptyCollision(level, head)
				&& !isEmptyCollision(level, floor)
				// รั้ว/กำแพงสูง 1.5 บล็อก: ด้านบนดูเหมือนยืนได้ แต่กระโดดขึ้นไม่ถึง (สาเหตุลูปกระโดดชนรั้ว)
				&& !isTallCollision(level, floor);
	}

	private static boolean isTallCollision(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		var shape = level.getBlockState(pos).getCollisionShape(level, pos);
		return !shape.isEmpty() && shape.max(Direction.Axis.Y) > 1.0;
	}

	private static void faceEntity(net.minecraft.client.player.LocalPlayer player, LivingEntity entity) {
		double dx = entity.getX() - player.getX();
		double dy = entity.getEyeY() - player.getEyeY();
		double dz = entity.getZ() - player.getZ();
		facePosition(player, dx, dy, dz);
	}

	private static void facePosition(net.minecraft.client.player.LocalPlayer player, double dx, double dy, double dz) {
		float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
		float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
		player.setYRot(yaw);
		player.setXRot(pitch);
	}

	private static BlockPos findNearbyOre(Minecraft client) {
		var player = client.player;
		BlockPos origin = player.blockPosition();
		BlockPos best = null;
		double bestDistance = Double.MAX_VALUE;
		for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-6, -4, -6), origin.offset(6, 4, 6))) {
			BlockState state = client.level.getBlockState(pos);
			Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
			if (id == null || !(id.getPath().endsWith("_ore") || id.getPath().equals("ancient_debris"))) continue;
			if (unreachableOres.contains(pos)) continue;
			double distance = pos.distToCenterSqr(player.position());
			if (distance < bestDistance && distance <= 36.0 && client.level.getBlockState(pos.above()).isAir()) {
				best = pos.immutable();
				bestDistance = distance;
			}
		}
		return best;
	}

	private static boolean selectTool(Minecraft client, String toolType) {
		if (client.player == null) return false;
		var inventory = client.player.getInventory();
		int usableSlot = InventoryManager.findUsableToolSlot(client.player, toolType);
		if (usableSlot >= 0) {
			inventory.setSelectedSlot(usableSlot);
			CraftingManager.cancel(client);
			return true;
		}

		// ระหว่างงานขุดแร่ ไม้ต้องเก็บไว้ทำ pickaxe: ไม่คราฟต์ขวาน ใช้ขวานที่มีหรือตีด้วยมือแทน
		if (toolType.equals("axe") && (oreTask != null || foodTaskActive())) {
			int axe = InventoryManager.findBestToolSlot(client.player, "axe");
			if (axe >= 0 && !InventoryManager.isAlmostBroken(inventory.getItem(axe))) inventory.setSelectedSlot(axe);
			else selectHandSlot(client);
			return true;
		}
		CraftingManager.CraftingStatus crafting = craftTool(client, toolType);
		if (crafting == CraftingManager.CraftingStatus.WORKING) return false;
		int fallbackSlot = InventoryManager.findBestToolSlot(client.player, toolType);
		// เหลือใช้ได้ไม่เกิน 3 ครั้ง: เก็บไว้ไม่ให้พัง แล้วใช้มือเปล่าแทน (แร่ยังต้องใช้ pickaxe จึงไม่ใช้มือ)
		if (fallbackSlot >= 0 && InventoryManager.isAlmostBroken(inventory.getItem(fallbackSlot))) fallbackSlot = -1;
		if (fallbackSlot >= 0) {
			if (crafting == CraftingManager.CraftingStatus.NO_MATERIALS
					&& InventoryManager.remainingDurability(inventory.getItem(fallbackSlot)) < 0.12
					&& toolNoticeCooldown-- <= 0) {
				toolNoticeCooldown = 100;
				chatMessage(client, "Tool is worn; missing materials or a nearby crafting table for replacement.");
			}
			inventory.setSelectedSlot(fallbackSlot);
			return true;
		}
		// ท่อนไม้/ดินตีด้วยมือเปล่าได้ ถ้ายังไม่มีเครื่องมือก็ตีไปก่อน แล้วค่อยคราฟต์เมื่อมีไม้พอ
		if (toolType.equals("axe") || toolType.equals("shovel")) {
			selectHandSlot(client);
			return true;
		}
		if (toolNoticeCooldown-- <= 0) {
			toolNoticeCooldown = 100;
			chatMessage(client, "No " + toolType + " is available; place a crafting table nearby and gather materials.");
		}
		return false;
	}

	/**
	 * เดินไปโต๊ะคราฟต์ใกล้ๆ (หรือหาที่วางโต๊ะ) แล้วคราฟต์เครื่องมือด้วยวัสดุที่ดีที่สุดที่มี
	 * @return WORKING ถ้ายังเดิน/คราฟต์อยู่, NO_MATERIALS/NO_TABLE ถ้าทำไม่ได้
	 */
	private static CraftingManager.CraftingStatus craftTool(Minecraft client, String toolType) {
		return craftAtTable(client, toolType, true);
	}

	/** @param isTool true = เครื่องมือ (ต้องใช้ stick), false = ของทั่วไป เช่น "furnace", "bread" */
	private static CraftingManager.CraftingStatus craftAtTable(Minecraft client, String toolType, boolean isTool) {
		BlockPos table = CraftingManager.isWorkingOn(toolType)
				? null
				: CraftingManager.findNearbyCraftingTable(client.level, client.player.blockPosition(), 16);
		if (table != null && table.distToCenterSqr(client.player.position()) > 16.0) {
			NavigationResult route = navigateToInteraction(client, table, 3.5);
			if (route == NavigationResult.MOVING) return CraftingManager.CraftingStatus.WORKING;
		}
		CraftingManager.CraftingStatus crafting = isTool
				? CraftingManager.ensureTool(client, toolType, table)
				: CraftingManager.ensureItem(client, toolType, table);
		if (crafting == CraftingManager.CraftingStatus.WORKING) {
			stopInputs(client);
			return crafting;
		}
		if (crafting == CraftingManager.CraftingStatus.NO_TABLE) {
			BlockPos placementStand = CraftingManager.findNearbyTablePlacementStand(client, 12);
			if (placementStand != null) {
				NavigationResult route = navigateToInteraction(client, placementStand, 0.8);
				if (route == NavigationResult.MOVING) return CraftingManager.CraftingStatus.WORKING;
			}
		}
		return crafting;
	}

	/** แจ้งเตือนเมื่อขวานหรือพลั่วใน hotbar ใกล้พัง; ค่าเหลือก็มาจาก PerceptionSnapshot */
	private static void checkToolDurability(Minecraft client) {
		if (latestPerception == null || !latestPerception.worldAvailable()) return;
		if (durabilityNoticeCooldown > 0) {
			durabilityNoticeCooldown--;
			return;
		}
		int axe = latestPerception.axeDurabilityPercent();
		int shovel = latestPerception.shovelDurabilityPercent();
		if ((axe >= 0 && axe <= 20) || (shovel >= 0 && shovel <= 20)) {
			durabilityNoticeCooldown = 200;
			if (axe >= 0 && axe <= 20 && shovel >= 0 && shovel <= 20) {
				chatMessage(client, "Axe and shovel durability are low (20% or less).");
			} else if (axe >= 0 && axe <= 20) {
				chatMessage(client, "Axe durability is low (20% or less).");
			} else {
				chatMessage(client, "Shovel durability is low (20% or less).");
			}
		}
	}

	/** ตายแล้วล้างเฉพาะเป้าหมายชั่วคราว ส่งคำสั่งเกิดใหม่ และเก็บเป้าหมายหลักของผู้ใช้ไว้ */
	private static void handleDeathAndRespawn(Minecraft client) {
		stopInputs(client);
		stopEating(client, false);
		clearPath();
		targetOre = null;
		targetWood = null;
		targetMob = null;
		targetItem = null;
		targetItemStack = null;
		activeRlAction = null;
		rlActionTicks = 0;
		criticalJumpTicks = 0;
		pillarBase = null;
		scaffoldDigTarget = null;
		swimTarget = null;
		detourTicks = 0;
		unstuckTicks = 0;
		pillarFailures = 0;
		stuckAnchor = null;
		resetMineState();
		targetOre = null;
		resetFoodSearch();
		unstuckDigTarget = null;
		CookingManager.reset();
		CraftingManager.cancel(client);
		resetSurvival();
		releaseBackOff(client);
		if (!deathRecoveryPending) {
			RL_EPISODE.addReward(RewardConfig.defaults().deathPenalty());
			deathRecoveryPending = true;
			chatMessage(client, "You died. Respawning and resuming the current task.");
		}
		if (respawnCooldown-- <= 0) {
			respawnCooldown = 20;
			client.player.respawn();
		}
	}

	private static boolean isLava(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		return level.getFluidState(pos).is(FluidTags.LAVA);
	}

	private static boolean isEmptyCollision(net.minecraft.client.multiplayer.ClientLevel level, BlockPos pos) {
		return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}

	private static void finishRun(Minecraft client, String reason) {
		CraftingManager.cancel(client);
		if (!reportActive) return;
		stopEating(client, true);
		clearPath();
		long seconds = elapsedSeconds();
		int logsGained = client.player == null ? 0 : Math.max(0, countLogs(client) - startLogs);
		int oreItemsGained = client.player == null ? 0 : Math.max(0, countOreItems(client) - startOreItems);
		String report = "[" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "]"
				+ " duration=" + seconds + "s, logs_gained=" + logsGained
				+ ", ore_items_gained=" + oreItemsGained + ", hostile_mobs_engaged=" + engagedMobs
				+ ", hostile_mobs_defeated=" + defeatedMobs
				+ ", stuck_events=" + stuckEvents
				+ ", stop_reason=" + reason + System.lineSeparator();
		try {
			RL_EPISODE.finish(client.player != null && !client.player.isAlive()
					? RewardConfig.defaults().deathPenalty() : 0.0);
			Path qTablePath = Path.of("run", "auto-bot-q-table.tsv");
			RL_AGENT.save(qTablePath);
			chatMessage(client, "RL Q-table saved (" + RL_AGENT.getKnownStateCount() + " states).");
		} catch (IOException exception) {
			chatMessage(client, "Could not save RL Q-table: " + exception.getMessage());
		}
		try {
			Path reportPath = Path.of("run", "auto-bot-report.txt");
			Files.createDirectories(reportPath.getParent());
			Files.writeString(reportPath, report, StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
			chatMessage(client, "Run report saved to run/auto-bot-report.txt (" + seconds + " seconds).");
		} catch (IOException exception) {
			chatMessage(client, "Could not save run report: " + exception.getMessage());
		}
		reportActive = false;
		runTicks = 0;
	}

	private static void lookDownWhileSearchingForTree(Minecraft client) {
		if (client.player == null) {
			return;
		}
		client.player.setXRot(Math.max(client.player.getXRot(), 25.0F));
	}

	private static void stopInputs(Minecraft client) {
		releaseBackOff(client);
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyAttack.setDown(false);
		client.options.keyUse.setDown(false);
		client.options.keyJump.setDown(false);
	}

	/** กดเดินและวิ่งพร้อมกัน; ใช้ jump เฉพาะก้าวขึ้นบล็อกเพื่อลดการกระโดดสะดุด */
	private static void startSprintForward(Minecraft client, boolean jump) {
		client.options.keyUp.setDown(true);
		client.options.keySprint.setDown(true);
		client.options.keyJump.setDown(jump);
	}

	private static void message(Minecraft client, String text) {
		if (client.player != null) client.player.sendOverlayMessage(Component.literal("[Auto Bot] " + text));
	}

	private static void chatMessage(Minecraft client, String text) {
		if (client.player != null) {
			client.player.sendSystemMessage(Component.literal("[Auto Bot] " + text));
		}
	}

	private static long elapsedSeconds() {
		return runTicks / 20;
	}
}
