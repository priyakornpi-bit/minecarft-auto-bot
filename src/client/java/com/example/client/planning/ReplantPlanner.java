package com.example.client.planning;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.core.BlockPos;

/**
 * จำตำแหน่งโคนต้นไม้ที่บอทตัด เพื่อกลับมาปลูกต้นกล้าคืนในจุดเดิม
 * คลาสนี้ไม่แตะโลกของเกมโดยตรง จึงเขียน unit test ได้ง่าย
 */
public final class ReplantPlanner {
	private final Map<BlockPos, String> sites = new LinkedHashMap<>();

	/** แปลงชื่อท่อนไม้เป็นชื่อต้นกล้าที่ปลูกแล้วได้ต้นไม้ชนิดเดิม (null ถ้าปลูกบนดินไม่ได้) */
	public static String saplingFor(String logPath) {
		if (logPath == null) return null;
		String wood = logPath.startsWith("stripped_") ? logPath.substring("stripped_".length()) : logPath;
		if (wood.endsWith("_log")) wood = wood.substring(0, wood.length() - "_log".length());
		else if (wood.endsWith("_wood")) wood = wood.substring(0, wood.length() - "_wood".length());
		else return null;
		return switch (wood) {
			case "oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "cherry", "pale_oak" -> wood + "_sapling";
			case "mangrove" -> "mangrove_propagule";
			default -> null;
		};
	}

	/** บันทึกโคนต้น (ตำแหน่งท่อนล่างสุด) พร้อมชนิดต้นกล้าที่ควรปลูก */
	public void remember(BlockPos base, String saplingPath) {
		if (base == null || saplingPath == null) return;
		sites.putIfAbsent(base.immutable(), saplingPath);
	}

	public void forget(BlockPos base) {
		sites.remove(base);
	}

	public void clear() {
		sites.clear();
	}

	public boolean isEmpty() {
		return sites.isEmpty();
	}

	public boolean isSite(BlockPos pos) {
		return sites.containsKey(pos);
	}

	public String saplingAt(BlockPos base) {
		return sites.get(base);
	}

	/** จุดปลูกที่ใกล้ที่สุดภายในรัศมี และผ่านเงื่อนไข ready (เช่น ตัดต้นหมดแล้ว) */
	public BlockPos nearestSite(BlockPos origin, int radius, java.util.function.Predicate<BlockPos> ready) {
		BlockPos best = null;
		double bestDistance = (double) radius * radius;
		for (BlockPos site : sites.keySet()) {
			double distance = site.distSqr(origin);
			if (distance <= bestDistance && ready.test(site)) {
				best = site;
				bestDistance = distance;
			}
		}
		return best;
	}

	public int size() {
		return sites.size();
	}
}
