package com.example.client.navigation;

import java.util.function.BiConsumer;
import java.util.function.Predicate;

import com.example.client.inventory.BlockPlacer;
import com.example.client.inventory.InventoryManager;
import com.example.client.survival.Hazards;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** เดินตามเส้นทางของ TravelPathfinder โดยกดปุ่มเหมือนผู้เล่น: เดิน กระโดด ว่าย เปิดประตู ขุด และวางบล็อก */
public final class TravelNavigator {
	private static final int MAX_NODES = 6000;
	private static final int REPLAN_TICKS = 40;
	private static final int STALL_TICKS = 80;
	private static final int DIG_LIMIT_TICKS = 400;
	/** ไม่เข้าใกล้เป้าหมายขึ้นเลยนานเท่านี้ = วนติดอยู่ในจุดอับ */
	private static final int NO_PROGRESS_TICKS = 160;
	private static final int GREEDY_MAX_NODES = 12000;
	/** เลิกโหมดพุ่งเข้าหาเมื่อเข้าใกล้ขึ้นอีกเท่านี้บล็อก */
	private static final double GREEDY_GAIN = 12.0;
	/** อากาศเหลือต่ำกว่านี้ (เต็ม 300) ต้องเลิกดำแล้วขึ้นไปหายใจ */
	private static final int SURFACE_AIR = 170;
	/** ดำลึกสุดเท่านี้บล็อก ว่ายขึ้นตรงๆ ใช้อากาศราว 100 tick จึงยังเหลือเผื่อ */
	private static final int MAX_DIVE_DEPTH = 16;
	/** ระยะค้นหาช่องที่ขึ้นไปหายใจได้ เมื่อมีอะไรบังอยู่เหนือหัว */
	private static final int AIR_SEARCH = 6;
	/** บล็อกธรรมชาติที่ยอมให้ขุด (ไม่รวมไม้แปรรูป กระจก ฯลฯ ซึ่งอาจเป็นสิ่งก่อสร้างของผู้เล่น) */
	private static final java.util.Set<String> NATURAL = java.util.Set.of("gravel", "clay", "sandstone",
			"red_sandstone", "calcite", "dripstone_block", "mud", "moss_block", "soul_sand", "soul_soil",
			"end_stone", "magma_block", "cobblestone", "cobbled_deepslate", "blackstone", "basalt", "smooth_basalt");

	public enum Status { MOVING, ARRIVED, NO_PATH }

	private final TravelPathfinder pathfinder = new TravelPathfinder();
	private final BiConsumer<Minecraft, BlockState> toolSelector;
	private TravelPathfinder.Route route = TravelPathfinder.Route.NONE;
	private BlockPos plannedFor;
	private int index;
	private int age;
	private int stall;
	private int digTicks;
	private int useCooldown;
	private BlockPos progressTarget;
	private double bestDistance;
	private int noProgress;
	private boolean greedy;
	private double greedyUntil;
	private boolean sneaking;
	private boolean trustedStep;
	private boolean diving;
	private boolean surfacing;

	public TravelNavigator(BiConsumer<Minecraft, BlockState> toolSelector) {
		this.toolSelector = toolSelector;
	}

	public void reset() {
		clearRoute();
		progressTarget = null;
		greedy = false;
	}

	private void clearRoute() {
		route = TravelPathfinder.Route.NONE;
		plannedFor = null;
		index = 0;
		age = 0;
		stall = 0;
		digTicks = 0;
	}

	/** เรียกต้น tick: ปล่อยปุ่มย่อตัวที่ค้างจาก tick ก่อน */
	public void releaseKeys(Minecraft client) {
		if (sneaking) client.options.keyShift.setDown(false);
		sneaking = false;
		trustedStep = false;
		diving = false;
	}

	/** true = กำลังดำน้ำตามเส้นทางโดยตั้งใจ ห้ามกดกระโดดค้างให้ลอยขึ้น */
	public boolean isDiving() {
		return diving;
	}

	/** true = ก้าวปัจจุบันตรวจแล้วว่าปลอดภัย (เช่น ก้าวลง) ไม่ต้องให้ LedgeGuard หยุด */
	public boolean isTrustedStep() {
		return trustedStep;
	}

	/**
	 * @param mayBuild ยอมให้ขุดและวางบล็อก
	 * @param avoid ช่องที่ต้องเลี่ยงเพิ่มเติม
	 */
	public Status travel(Minecraft client, BlockPos target, double range, boolean mayBuild, Predicate<BlockPos> avoid) {
		var player = client.player;
		ClientLevel level = client.level;
		if (player == null || level == null || client.gameMode == null) return Status.NO_PATH;
		boolean swimming = player.isInWater();
		BlockPos here = swimming ? player.blockPosition()
				: BlockPos.containing(player.getX(), player.getY() + 0.5, player.getZ());
		if (here.distSqr(target) <= range * range && (player.onGround() || swimming)) {
			reset();
			return Status.ARRIVED;
		}
		if (player.isUnderWater() && player.getAirSupply() < SURFACE_AIR) {
			surfacing = true;
		} else if (player.getAirSupply() >= player.getMaxAirSupply()) {
			surfacing = false;
		}
		var terrain = new ClientTerrain(client, here, mayBuild, !surfacing, avoid);
		if (useCooldown > 0) useCooldown--;
		if (surfacing && player.isUnderWater()) return surface(client, terrain);
		trackProgress(here, target);

		TravelPathfinder.Step step = current();
		boolean busy = step != null && (digTicks > 0 || step.move() == TravelPathfinder.Move.PILLAR);
		boolean grounded = player.onGround() || swimming;
		boolean replan = step == null || plannedFor.distSqr(target) > 9.0 || stall > STALL_TICKS
				|| digTicks > DIG_LIMIT_TICKS || (grounded && !busy && (++age > REPLAN_TICKS || strayed(here)));
		if (replan && grounded) {
			int blocks = mayBuild ? BlockPlacer.count(player.getInventory(), BlockPlacer::isScaffold) : 0;
			route = pathfinder.find(here, target, range, blocks, terrain,
					greedy ? GREEDY_MAX_NODES : MAX_NODES,
					greedy ? TravelPathfinder.GREEDY_WEIGHT : TravelPathfinder.NORMAL_WEIGHT);
			plannedFor = target.immutable();
			index = route.steps().size() > 1 ? 1 : 0;
			age = 0;
			stall = 0;
			digTicks = 0;
			step = current();
		}
		if (step == null || step.move() == TravelPathfinder.Move.START) {
			clearRoute();
			return Status.NO_PATH;
		}

		client.options.keyUse.setDown(false);
		if (step.move() == TravelPathfinder.Move.PILLAR && !terrain.isFloor(step.place())) {
			return pillar(client, terrain, step);
		}
		if (!grounded) { // กำลังกระโดดหรือตก: มุ่งหน้าต่อไป
			face(client, step.feet());
			client.options.keyJump.setDown(false);
			client.options.keyAttack.setDown(false);
			return Status.MOVING;
		}
		advance(here, swimming, terrain);
		step = current();
		if (step == null) {
			clearRoute();
			return Status.MOVING;
		}

		for (BlockPos block : step.breaks()) {
			if (!terrain.isPassable(block)) return dig(client, terrain, block);
		}
		digTicks = 0;
		client.options.keyAttack.setDown(false);
		if (step.door() != null && terrain.isClosedDoor(step.door())) {
			stand(client);
			lookAt(client, Vec3.atCenterOf(step.door()));
			if (useCooldown == 0) {
				useCooldown = 10;
				BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(step.door()),
						player.getDirection().getOpposite(), step.door(), false);
				if (client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit).consumesAction()) stall = 0;
			}
			stall++;
			return Status.MOVING;
		}
		if (step.move() == TravelPathfinder.Move.BRIDGE && !terrain.isFloor(step.place())) {
			return bridge(client, step);
		}
		walk(client, terrain, here, step);
		return Status.MOVING;
	}

	/** ตรวจว่ายังเข้าใกล้เป้าหมายอยู่ไหม ถ้าไม่ ให้เปลี่ยนไปค้นแบบพุ่งเข้าหา */
	private void trackProgress(BlockPos here, BlockPos target) {
		double distance = Math.sqrt(here.distSqr(target));
		if (progressTarget == null || progressTarget.distSqr(target) > 64.0) {
			progressTarget = target.immutable();
			bestDistance = distance;
			noProgress = 0;
			greedy = false;
			return;
		}
		if (distance < bestDistance - 2.0) {
			bestDistance = distance;
			noProgress = 0;
		} else if (++noProgress > NO_PROGRESS_TICKS) {
			greedy = true;
			// พ้นจุดอับแล้วกลับไปค้นแบบปกติทันที ค้างโหมดนี้นานจะขุดทะลุภูเขาแทนการเดินตามทางจนเครื่องมือพัง
			greedyUntil = bestDistance - GREEDY_GAIN;
			noProgress = 0;
			clearRoute();
		}
		if (greedy && distance <= greedyUntil) greedy = false;
	}

	private TravelPathfinder.Step current() {
		return index > 0 && index < route.steps().size() ? route.steps().get(index) : null;
	}

	private boolean strayed(BlockPos here) {
		TravelPathfinder.Step step = current();
		if (step == null) return true;
		BlockPos from = route.steps().get(index - 1).feet();
		return here.distManhattan(step.feet()) > 3 && here.distManhattan(from) > 2;
	}

	/** ข้ามก้าวที่เดินผ่านแล้ว */
	private void advance(BlockPos here, boolean swimming, ClientTerrain terrain) {
		for (int i = Math.min(route.steps().size() - 1, index + 3); i >= index; i--) {
			var step = route.steps().get(i);
			BlockPos feet = step.feet();
			// ที่ผิวน้ำตัวลอยขึ้นลงจึงยอมคลาด 1 ช่อง แต่ช่องใต้น้ำต้องถึงระดับจริง ไม่งั้นก้าวดำลงจะถูกข้าม
			boolean reached = feet.equals(here) || (swimming && feet.getX() == here.getX() && feet.getZ() == here.getZ()
					&& Math.abs(feet.getY() - here.getY()) <= (terrain.isWater(feet.above()) ? 0 : 1));
			if (!reached || (step.place() != null && !terrain.isFloor(step.place()))) continue;
			index = i + 1;
			stall = 0;
			return;
		}
	}

	private Status dig(Minecraft client, ClientTerrain terrain, BlockPos block) {
		if (terrain.breakCost(block) < 0) { // สภาพเปลี่ยน (เช่น มีของเหลวโผล่ติดกัน)
			clearRoute();
			stand(client);
			client.options.keyAttack.setDown(false);
			return Status.MOVING;
		}
		digTicks++;
		stand(client);
		toolSelector.accept(client, client.level.getBlockState(block));
		lookAt(client, Vec3.atCenterOf(block));
		client.options.keyAttack.setDown(true);
		return Status.MOVING;
	}

	private Status pillar(Minecraft client, ClientTerrain terrain, TravelPathfinder.Step step) {
		var player = client.player;
		BlockPos base = step.place();
		for (BlockPos block : step.breaks()) {
			if (!terrain.isPassable(block)) return dig(client, terrain, block);
		}
		digTicks = 0;
		client.options.keyAttack.setDown(false);
		double dx = base.getX() + 0.5 - player.getX();
		double dz = base.getZ() + 0.5 - player.getZ();
		stall++;
		if (player.onGround() && Math.max(Math.abs(dx), Math.abs(dz)) > 0.2) { // เข้ากลางช่องก่อนกระโดด
			face(client, base);
			sneak(client);
			client.options.keyUp.setDown(true);
			client.options.keySprint.setDown(false);
			client.options.keyJump.setDown(false);
			return Status.MOVING;
		}
		stand(client);
		player.setXRot(90.0F);
		if (player.onGround()) {
			client.options.keyJump.setDown(true);
			return Status.MOVING;
		}
		if (player.getY() >= base.getY() + 1.0) {
			int slot = BlockPlacer.prepareHotbar(client, BlockPlacer::isScaffold);
			if (slot < 0) {
				clearRoute();
				return Status.MOVING;
			}
			if (BlockPlacer.placeOnTop(client, slot, base.below())) stall = 0;
		}
		return Status.MOVING;
	}

	/** ยืนที่เดิมแล้ววางบล็อกต่อออกไปข้างหน้า (คลิกด้านข้างของบล็อกใต้เท้า) */
	private Status bridge(Minecraft client, TravelPathfinder.Step step) {
		BlockPos from = route.steps().get(index - 1).feet();
		Direction side = Direction.getApproximateNearest(step.feet().getX() - from.getX(), 0,
				step.feet().getZ() - from.getZ());
		stand(client);
		sneak(client);
		stall++;
		int slot = BlockPlacer.prepareHotbar(client, BlockPlacer::isScaffold);
		if (slot < 0) {
			clearRoute();
			return Status.MOVING;
		}
		lookAt(client, Vec3.atCenterOf(step.place()));
		if (useCooldown == 0) {
			useCooldown = 4;
			if (BlockPlacer.place(client, slot, step.place().relative(side.getOpposite()), side)) stall = 0;
		}
		return Status.MOVING;
	}

	private void walk(Minecraft client, ClientTerrain terrain, BlockPos here, TravelPathfinder.Step step) {
		var player = client.player;
		BlockPos next = step.feet();
		boolean swimming = player.isInWater();
		if (!terrain.isWater(next) && !terrain.isFloor(next.below())) { // พื้นหายไปแล้ว
			clearRoute();
			stand(client);
			return;
		}
		stall++;
		face(client, next);
		int dx = Integer.signum(next.getX() - here.getX());
		int dz = Integer.signum(next.getZ() - here.getZ());
		boolean down = step.move() == TravelPathfinder.Move.DOWN;
		boolean edge = !swimming && !down && (step.move() == TravelPathfinder.Move.BRIDGE
				|| Hazards.isDeadlyStep(client.level, next.offset(dx, 0, dz)));
		if (edge) sneak(client);
		trustedStep = down || edge;
		double flat = Math.hypot(next.getX() + 0.5 - player.getX(), next.getZ() + 0.5 - player.getZ());
		boolean submerged = swimming && terrain.isWater(next) && terrain.isWater(next.above());
		client.options.keyUp.setDown(!submerged || flat > 0.3); // ดำขึ้นลงตรงๆ ไม่ต้องเดินหน้า
		client.options.keySprint.setDown(!edge && !swimming && step.move() == TravelPathfinder.Move.WALK
				&& straightAhead(3));
		if (submerged) { // ใต้น้ำ: กระโดด = ว่ายขึ้น ย่อตัว = ดำลง ไม่กดอะไร = ค่อยๆ จม
			diving = true;
			trustedStep = true;
			if (next.getY() < here.getY()) sneak(client);
			client.options.keyJump.setDown(next.getY() > here.getY());
			return;
		}
		boolean rise = next.getY() > player.getY() + 0.5;
		client.options.keyJump.setDown(swimming ? next.getY() >= here.getY() : rise && player.onGround() && flat < 1.6);
	}

	/** อากาศใกล้หมด: ว่ายขึ้นทันที ถ้ามีอะไรบังเหนือหัว ให้ว่ายออกไปช่องที่ขึ้นได้พร้อมกัน */
	private Status surface(Minecraft client, ClientTerrain terrain) {
		clearRoute();
		BlockPos here = client.player.blockPosition();
		client.options.keyAttack.setDown(false);
		client.options.keyUse.setDown(false);
		stand(client);
		if (!terrain.hasOpenColumn(here)) {
			BlockPos exit = BlockPos.betweenClosedStream(here.offset(-AIR_SEARCH, -1, -AIR_SEARCH),
							here.offset(AIR_SEARCH, 1, AIR_SEARCH))
					.filter(pos -> terrain.isWater(pos) && terrain.hasOpenColumn(pos))
					.map(BlockPos::immutable)
					.min(java.util.Comparator.comparingDouble(pos -> pos.distSqr(here)))
					.orElse(null);
			if (exit != null) {
				face(client, exit);
				client.options.keyUp.setDown(true);
			}
		}
		client.options.keyJump.setDown(true);
		return Status.MOVING;
	}

	/** ก้าวถัดไปเป็นทางเดินธรรมดาต่อเนื่อง จึงวิ่งได้ */
	private boolean straightAhead(int count) {
		if (index + count > route.steps().size()) return false;
		for (int i = index; i < index + count; i++) {
			var step = route.steps().get(i);
			if (step.move() != TravelPathfinder.Move.WALK || !step.breaks().isEmpty() || step.door() != null) return false;
		}
		return true;
	}

	private void sneak(Minecraft client) {
		client.options.keyShift.setDown(true);
		sneaking = true;
	}

	private static void stand(Minecraft client) {
		client.options.keyUp.setDown(false);
		client.options.keySprint.setDown(false);
		client.options.keyJump.setDown(false);
	}

	private static void face(Minecraft client, BlockPos cell) {
		var player = client.player;
		double dx = cell.getX() + 0.5 - player.getX();
		double dz = cell.getZ() + 0.5 - player.getZ();
		if (dx * dx + dz * dz > 0.01) player.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
		player.setXRot(0.0F);
	}

	private static void lookAt(Minecraft client, Vec3 point) {
		var player = client.player;
		double dx = point.x - player.getX();
		double dy = point.y - player.getEyeY();
		double dz = point.z - player.getZ();
		player.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
		player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
	}

	/** ข้อมูลภูมิประเทศจากโลกฝั่ง client */
	private static final class ClientTerrain implements TravelPathfinder.Terrain {
		private final ClientLevel level;
		private final BlockPos start;
		private final boolean mayBuild;
		private final boolean mayDive;
		private final boolean hasPickaxe;
		private final Predicate<BlockPos> avoid;
		private final BuildGuard builds;

		ClientTerrain(Minecraft client, BlockPos start, boolean mayBuild, boolean mayDive, Predicate<BlockPos> avoid) {
			this.level = client.level;
			this.start = start;
			this.mayBuild = mayBuild;
			this.mayDive = mayDive;
			this.avoid = avoid;
			this.builds = new BuildGuard(client.level);
			// พลั่วขุดหินที่ใกล้พังจะไม่ถูกหยิบใช้ จึงต้องคิดต้นทุนเท่ามือเปล่า
			this.hasPickaxe = BlockPlacer.count(client.player.getInventory(),
					stack -> BlockPlacer.pathOf(stack).endsWith("_pickaxe") && !InventoryManager.isAlmostBroken(stack)) > 0;
		}

		@Override
		public boolean isPassable(BlockPos pos) {
			BlockState state = level.getBlockState(pos);
			if (!state.getFluidState().isEmpty() || Hazards.isHarmful(level, pos)) return false;
			return state.getCollisionShape(level, pos).isEmpty() || (isDoorBlock(state) && isOpen(state));
		}

		@Override
		public boolean isWater(BlockPos pos) {
			BlockState state = level.getBlockState(pos);
			return state.getFluidState().is(FluidTags.WATER) && state.getCollisionShape(level, pos).isEmpty();
		}

		@Override
		public boolean canSubmerge(BlockPos pos) {
			return mayDive && hasOpenColumn(pos);
		}

		/** เหนือช่องนี้เป็นน้ำต่อเนื่องจนถึงอากาศภายในระยะดำ */
		boolean hasOpenColumn(BlockPos pos) {
			for (int up = 1; up <= MAX_DIVE_DEPTH; up++) {
				BlockPos above = pos.above(up);
				if (!isWater(above)) return isPassable(above);
			}
			return false;
		}

		@Override
		public boolean isFloor(BlockPos pos) {
			var shape = level.getBlockState(pos).getCollisionShape(level, pos);
			return !shape.isEmpty() && shape.max(Direction.Axis.Y) <= 1.0 && !Hazards.isLava(level, pos)
					&& !Hazards.isHarmful(level, pos) && !isDoorBlock(level.getBlockState(pos));
		}

		@Override
		public boolean isClosedDoor(BlockPos pos) {
			BlockState state = level.getBlockState(pos);
			return isDoorBlock(state) && !isOpen(state);
		}

		@Override
		public int breakCost(BlockPos pos) {
			if (!mayBuild) return -1;
			BlockState state = level.getBlockState(pos);
			if (state.getDestroySpeed(level, pos) < 0 || state.hasBlockEntity() || !isNatural(state)) return -1;
			for (Direction side : Direction.values()) {
				var fluid = level.getFluidState(pos.relative(side));
				// ขุดแล้วลาวาหรือน้ำไหลเข้าหาตัว: ห้าม (น้ำข้างใต้ไม่ไหลขึ้น)
				if (fluid.is(FluidTags.LAVA) || (side != Direction.DOWN && fluid.is(FluidTags.WATER))) return -1;
			}
			if (builds.isNearBuild(pos)) return -1;
			// ขุดหินด้วยมือเปล่าใช้ราว 7.5 วินาที (นานกว่าเดินอ้อมหลายสิบบล็อก) และไม่ได้บล็อกคืน
			return state.requiresCorrectToolForDrops() && !hasPickaxe ? 300 : 40;
		}

		@Override
		public boolean canPlaceAt(BlockPos pos) {
			return mayBuild && level.getBlockState(pos).canBeReplaced() && !Hazards.isLava(level, pos);
		}

		@Override
		public boolean isDanger(BlockPos feet) {
			return !feet.equals(start) && (Hazards.isDangerousStand(level, feet) || avoid.test(feet));
		}

		private static boolean isDoorBlock(BlockState state) {
			return state.is(BlockTags.WOODEN_DOORS) || state.is(BlockTags.FENCE_GATES);
		}

		private static boolean isOpen(BlockState state) {
			return state.hasProperty(BlockStateProperties.OPEN) && state.getValue(BlockStateProperties.OPEN);
		}

		private static boolean isNatural(BlockState state) {
			if (state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)
					|| state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.LEAVES)
					|| state.is(BlockTags.SNOW) || state.is(BlockTags.TERRACOTTA) || state.is(BlockTags.NYLIUM)
					|| state.is(BlockTags.SUBSTRATE_OVERWORLD)) {
				return true;
			}
			String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
			return path.endsWith("_ore") || NATURAL.contains(path);
		}
	}
}
