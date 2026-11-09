package com.example.client.planning;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * ข้อมูลอาหาร: สัตว์ที่ล่าได้, อาหารที่กินปลอดภัย, ของดิบ → ของสุก, เชื้อเพลิง และพืชในฟาร์ม
 * ไม่แตะโลกของเกมโดยตรง จึงเขียน unit test ได้
 */
public final class FoodCatalog {
	/** แหล่งอาหารที่ผู้เล่นเลือกได้ด้วย /autobot food source <ชนิด> */
	public enum FoodSource {
		HUNT, FRUIT, FARM;

		public String id() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** สัตว์ที่ล่าเป็นอาหารได้ (ชื่อ entity type) */
	private static final Set<String> HUNTABLE = Set.of("cow", "pig", "sheep", "chicken", "rabbit", "mooshroom");

	/** ของดิบ → ของที่ได้หลังเผาในเตา */
	private static final Map<String, String> COOKED = Map.of(
			"beef", "cooked_beef",
			"porkchop", "cooked_porkchop",
			"mutton", "cooked_mutton",
			"chicken", "cooked_chicken",
			"rabbit", "cooked_rabbit",
			"cod", "cooked_cod",
			"salmon", "cooked_salmon",
			"potato", "baked_potato");

	/** กินแล้วมีโทษ: เป็นพิษ หิวเร็ว หรือวาร์ปไปที่อื่น */
	private static final Set<String> UNSAFE = Set.of(
			"rotten_flesh", "spider_eye", "poisonous_potato", "pufferfish", "chicken", "chorus_fruit", "suspicious_stew");

	/** อาหารพร้อมกินที่ไม่ต้องปรุง */
	private static final Set<String> READY_FOOD = Set.of(
			"apple", "sweet_berries", "glow_berries", "melon_slice", "carrot", "beetroot", "bread",
			"baked_potato", "pumpkin_pie", "cookie", "golden_carrot", "mushroom_stew", "beetroot_soup", "rabbit_stew",
			"cooked_beef", "cooked_porkchop", "cooked_mutton", "cooked_chicken", "cooked_rabbit", "cooked_cod",
			"cooked_salmon");

	/** พืชในฟาร์ม (ชื่อบล็อก) → เมล็ด/หัวที่ใช้ปลูกคืน */
	private static final Map<String, String> CROP_SEED = Map.of(
			"wheat", "wheat_seeds",
			"carrots", "carrot",
			"potatoes", "potato",
			"beetroots", "beetroot_seeds");

	private FoodCatalog() {
	}

	public static FoodSource parseSource(String text) {
		if (text == null) return null;
		for (FoodSource source : FoodSource.values()) {
			if (source.id().equals(text.toLowerCase(Locale.ROOT))) return source;
		}
		return null;
	}

	public static boolean isHuntable(String entityPath) {
		return HUNTABLE.contains(entityPath);
	}

	/** ของที่ได้หลังเผา (null = เผาไม่ได้) */
	public static String cookedVersion(String itemPath) {
		return COOKED.get(itemPath);
	}

	public static boolean isCookable(String itemPath) {
		return COOKED.containsKey(itemPath);
	}

	/** กินได้โดยไม่มีโทษ (เนื้อดิบที่ไม่ใช่ไก่ถือว่ากินได้ แต่เผาก่อนจะอิ่มกว่ามาก) */
	public static boolean isSafeToEat(String itemPath) {
		if (itemPath == null || UNSAFE.contains(itemPath)) return false;
		return READY_FOOD.contains(itemPath) || COOKED.containsKey(itemPath);
	}

	/** ไอเทมที่ควรเก็บเมื่อเจอบนพื้น: อาหารทุกแบบ ของดิบ ข้าวสาลี และเมล็ดสำหรับปลูกคืน */
	public static boolean isFoodRelated(String itemPath) {
		return isSafeToEat(itemPath) || isCookable(itemPath)
				|| "wheat".equals(itemPath) || CROP_SEED.containsValue(itemPath);
	}

	/** คะแนนความอิ่ม (ใช้เลือกกินของดีก่อน): ของสุก > ของพร้อมกิน > ของดิบ */
	public static int eatPriority(String itemPath) {
		if (itemPath == null) return 0;
		if (itemPath.startsWith("cooked_") || itemPath.equals("bread") || itemPath.equals("baked_potato")
				|| itemPath.equals("golden_carrot") || itemPath.endsWith("_stew") || itemPath.endsWith("_soup")
				|| itemPath.equals("pumpkin_pie")) return 100;
		if (READY_FOOD.contains(itemPath)) return 70;
		return 40;
	}

	/** จำนวนชิ้นที่เผาได้ต่อเชื้อเพลิง 1 ชิ้น (0 = ไม่ใช่เชื้อเพลิงที่บอทใช้) */
	public static double smeltsPerFuel(String itemPath, boolean isPlanks, boolean isLog) {
		if ("coal".equals(itemPath) || "charcoal".equals(itemPath)) return 8.0;
		if ("coal_block".equals(itemPath)) return 80.0;
		if (isPlanks || isLog) return 1.5;
		if ("stick".equals(itemPath)) return 0.5;
		return 0.0;
	}

	public static boolean isCrop(String blockPath) {
		return CROP_SEED.containsKey(blockPath);
	}

	/** เมล็ดหรือหัวที่ใช้ปลูกพืชชนิดนี้คืน */
	public static String seedFor(String cropBlockPath) {
		return CROP_SEED.get(cropBlockPath);
	}
}
