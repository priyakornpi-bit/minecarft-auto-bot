package com.example.client.survival;

import java.util.Set;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;

/** บล็อกที่ทำให้บาดเจ็บ และการตรวจหน้าผา/ลาวาข้างหน้า */
public final class Hazards {
	/** ตกเกิน 3 บล็อกเริ่มเสียเลือด */
	private static final int SAFE_DROP = 3;
	private static final Set<String> HARMFUL = Set.of("fire", "soul_fire", "magma_block", "cactus", "campfire",
			"soul_campfire", "sweet_berry_bush", "powder_snow", "wither_rose");

	private Hazards() {
	}

	public static boolean isHarmfulPath(String blockPath) {
		return HARMFUL.contains(blockPath);
	}

	public static boolean isHarmful(ClientLevel level, BlockPos pos) {
		return isHarmfulPath(BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getPath());
	}

	public static boolean isLava(ClientLevel level, BlockPos pos) {
		return level.getFluidState(pos).is(FluidTags.LAVA);
	}

	/** ยืนตรงนี้แล้วเจ็บ: ตัวหรือพื้นเป็นของอันตราย หรือมีลาวาติดข้างตัว */
	public static boolean isDangerousStand(ClientLevel level, BlockPos feet) {
		if (isHarmful(level, feet) || isHarmful(level, feet.above()) || isHarmful(level, feet.below())) return true;
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if (isLava(level, feet.relative(side))) return true;
		}
		return false;
	}

	/** เดินเข้าช่องนี้ (ระดับเท้า) แล้วจะตกสูง หรือตกลงลาวา/ของร้อน */
	public static boolean isDeadlyStep(ClientLevel level, BlockPos feet) {
		for (int down = 0; down <= SAFE_DROP + 1; down++) {
			BlockPos pos = feet.below(down);
			if (isLava(level, pos) || isHarmful(level, pos)) return true;
			if (!level.getFluidState(pos).isEmpty()) return false; // ตกลงน้ำไม่เจ็บ
			if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) return false;
		}
		return true;
	}
}
