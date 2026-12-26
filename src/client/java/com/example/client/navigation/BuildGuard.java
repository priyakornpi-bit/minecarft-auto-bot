package com.example.client.navigation;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/**
 * กันขุดสิ่งก่อสร้าง: บล็อกธรรมชาติ (ดิน หิน ฯลฯ) ที่อยู่ใกล้ของที่คนทำขึ้นถือว่าเป็นส่วนของสิ่งก่อสร้าง
 * สร้างใหม่ทุกครั้งที่หาเส้นทาง เพราะผลที่จำไว้จะเก่าเมื่อโลกเปลี่ยน
 */
public final class BuildGuard {
	/** ระยะรอบบล็อก (ทุกแกน) ที่ถ้าเจอของคนทำจะไม่ขุด 3 = โคนกำแพงสูง 3 ที่มีคบไฟด้านบน */
	private static final int RADIUS = 3;
	private static final String[] SUFFIXES = {"_planks", "_stairs", "_slab", "_wall", "_fence", "_fence_gate",
			"_door", "_trapdoor", "_wool", "_concrete", "_shulker_box", "_carpet", "bricks", "glass",
			"glass_pane", "torch", "lantern", "_glazed_terracotta"};
	/** crafting_table ไม่อยู่ในรายการ เพราะบอทวางเองระหว่างทาง */
	private static final Set<String> EXACT = Set.of("ladder", "chest", "trapped_chest", "barrel", "furnace",
			"blast_furnace", "smoker", "bookshelf", "anvil", "scaffolding", "rail", "hopper", "shulker_box", "enchanting_table");

	private final ClientLevel level;
	/** chunk section ไหนมีของคนทำบ้าง ภูมิประเทศล้วนจะข้ามการตรวจทีละบล็อกได้ */
	private final Map<Long, Boolean> sections = new HashMap<>();

	public BuildGuard(ClientLevel level) {
		this.level = level;
	}

	static boolean isCraftedPath(String path) {
		if (path.equals("moss_carpet") || path.equals("pale_moss_carpet")) return false;
		if (EXACT.contains(path) || path.endsWith("_bed") || path.endsWith("_sign")) return true;
		for (String suffix : SUFFIXES) {
			if (path.endsWith(suffix)) return true;
		}
		return false;
	}

	private static boolean isCrafted(BlockState state) {
		return !state.isAir() && isCraftedPath(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath());
	}

	public boolean isNearBuild(BlockPos center) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int dx = -RADIUS; dx <= RADIUS; dx++) {
			for (int dy = -RADIUS; dy <= RADIUS; dy++) {
				for (int dz = -RADIUS; dz <= RADIUS; dz++) {
					pos.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
					if (sectionMayContainBuild(pos) && isCrafted(level.getBlockState(pos))) return true;
				}
			}
		}
		return false;
	}

	private boolean sectionMayContainBuild(BlockPos pos) {
		if (level.isOutsideBuildHeight(pos.getY())) return false;
		long key = net.minecraft.core.SectionPos.asLong(pos);
		return sections.computeIfAbsent(key, ignored -> level.getChunk(pos.getX() >> 4, pos.getZ() >> 4)
				.getSection(level.getSectionIndex(pos.getY())).maybeHas(BuildGuard::isCrafted));
	}
}
