package com.example.client.survival;

import java.util.ArrayList;
import java.util.List;

import com.example.client.inventory.BlockPlacer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * ที่หลบภัยฉุกเฉิน: ก่อกำแพง 2 ชั้นรอบตัวพร้อมหลังคา แล้วพักฟื้นเลือดข้างใน
 * กันได้ทั้งมอนสเตอร์ประชิด ลูกธนู และแมงมุมที่ปีนกำแพง
 */
public final class Shelter {
	private static final int GIVE_UP_TICKS = 100;
	/** เว้นกี่ tick ต่อการวาง 1 ก้อน (คนคลิกวางรัวๆ ได้ราว 6-7 ก้อนต่อวินาที) */
	private static final int TICKS_PER_PLACEMENT = 3;
	private static int placeCooldown;
	private static BlockPos center;
	private static int stalledTicks;
	private static int lastMissing;
	private static BlockPos failedAt;
	private static boolean sneaking;

	private Shelter() {
	}

	private record Part(BlockPos target, BlockPos support, Direction face) {
	}

	public static boolean isActive() {
		return center != null;
	}

	public static void reset() {
		releaseSneak(Minecraft.getInstance());
		center = null;
		stalledTicks = 0;
		failedAt = null;
	}

	/** เริ่มสร้างได้เมื่อยืนบนพื้น มีบล็อกพอ และจุดนี้ยังไม่เคยสร้างพลาด */
	public static boolean canStart(Minecraft client) {
		var player = client.player;
		if (!player.onGround() || player.isInWater()) return false;
		BlockPos feet = BlockPos.containing(player.getX(), player.getY() + 0.2, player.getZ());
		if (feet.equals(failedAt)) return false;
		int have = BlockPlacer.count(player.getInventory(), BlockPlacer::isScaffold);
		return have >= missing(client, feet).size();
	}

	public static void start(Minecraft client) {
		var player = client.player;
		center = BlockPos.containing(player.getX(), player.getY() + 0.2, player.getZ());
		stalledTicks = 0;
		placeCooldown = 0;
		lastMissing = Integer.MAX_VALUE;
	}

	public static boolean isComplete(Minecraft client) {
		return center != null && missing(client, center).isEmpty();
	}

	/**
	 * สร้างต่อ 1 ขั้น: ขยับเข้ากลางช่อง (ยืนคร่อมช่องจะวางกำแพงด้านนั้นไม่ได้) และวางด้านที่วางได้ไปพร้อมกัน
	 * @return false ถ้าสร้างไม่สำเร็จและยกเลิกแล้ว
	 */
	public static boolean tick(Minecraft client) {
		var player = client.player;
		var options = client.options;
		options.keyAttack.setDown(false);
		options.keyUse.setDown(false);
		options.keySprint.setDown(false);
		options.keyJump.setDown(false);
		options.keyUp.setDown(false);
		double dx = center.getX() + 0.5 - player.getX();
		double dz = center.getZ() + 0.5 - player.getZ();
		double offset = Math.max(Math.abs(dx), Math.abs(dz));
		if (offset > 1.5) { // ถูกตีกระเด็นออกจากจุดสร้าง
			reset();
			return false;
		}
		List<Part> parts = missing(client, center);
		if (parts.isEmpty()) {
			releaseSneak(client);
			return true;
		}
		if (++stalledTicks > GIVE_UP_TICKS) {
			failedAt = center;
			center = null;
			releaseSneak(client);
			return false;
		}
		// ตัวกว้าง 0.6 บล็อก เยื้องจากกลางช่องเกิน 0.2 จะล้ำเข้าช่องกำแพง
		boolean offCentre = offset > 0.15;
		if (offCentre) {
			player.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
		}
		options.keyShift.setDown(offCentre);
		sneaking = offCentre;
		options.keyUp.setDown(offCentre);
		if (placeCooldown > 0) placeCooldown--;
		for (Part part : parts) {
			if (placeCooldown > 0) break;
			if (!isSolid(client, part.support())) continue;
			int slot = BlockPlacer.prepareHotbar(client, BlockPlacer::isScaffold);
			if (slot < 0) break;
			// ช่องที่มีตัวเราหรือมอนสเตอร์ทับอยู่จะวางไม่ได้ ข้ามไปด้านถัดไป
			if (BlockPlacer.place(client, slot, part.support(), part.face())) placeCooldown = TICKS_PER_PLACEMENT;
		}
		int remaining = missing(client, center).size();
		if (remaining < lastMissing) {
			lastMissing = remaining;
			stalledTicks = 0;
		}
		if (remaining == 0) releaseSneak(client); // สร้างเสร็จแล้วจะไม่ถูกเรียกอีก ต้องปล่อยตรงนี้
		return true;
	}

	/**
	 * ทุบกำแพงด้านที่ระบุ (หัวก่อนแล้วเท้า) เพื่อออกจากที่หลบ
	 * @return true เมื่อเปิดทางเรียบร้อยและปิดสถานะที่หลบแล้ว
	 */
	public static boolean open(Minecraft client, Direction side) {
		var player = client.player;
		client.options.keyUp.setDown(false);
		releaseSneak(client);
		for (BlockPos pos : new BlockPos[]{center.relative(side).above(), center.relative(side)}) {
			if (!isSolid(client, pos)) continue;
			double dx = pos.getX() + 0.5 - player.getX();
			double dy = pos.getY() + 0.5 - player.getEyeY();
			double dz = pos.getZ() + 0.5 - player.getZ();
			player.setYRot((float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0));
			player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
			client.options.keyAttack.setDown(true);
			return false;
		}
		client.options.keyAttack.setDown(false);
		center = null;
		return true;
	}

	private static void releaseSneak(Minecraft client) {
		if (sneaking) client.options.keyShift.setDown(false);
		sneaking = false;
	}

	/** ก้อนที่ยังขาด เรียงตามลำดับที่วางได้จริง: กำแพงล่าง → บน → เสาค้ำหลังคา → หลังคา */
	private static List<Part> missing(Minecraft client, BlockPos feet) {
		List<Part> parts = new ArrayList<>();
		for (int height = 0; height < 2; height++) {
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos target = feet.relative(side).above(height);
				if (!isSolid(client, target)) parts.add(new Part(target, target.below(), Direction.UP));
			}
		}
		BlockPos roof = feet.above(2);
		if (!isSolid(client, roof)) {
			BlockPos beam = roof.relative(Direction.NORTH);
			if (!isSolid(client, beam)) parts.add(new Part(beam, beam.below(), Direction.UP));
			parts.add(new Part(roof, beam, Direction.SOUTH));
		}
		return parts;
	}

	private static boolean isSolid(Minecraft client, BlockPos pos) {
		return !client.level.getBlockState(pos).getCollisionShape(client.level, pos).isEmpty();
	}
}
