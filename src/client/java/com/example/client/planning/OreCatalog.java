package com.example.client.planning;

import java.util.Locale;

/**
 * ข้อมูลแร่แต่ละชนิด: บล็อกไหนคือแร่อะไร ดรอปเป็นไอเทมอะไร ต้องใช้ pickaxe ระดับไหน และควรขุดที่ระดับ Y เท่าไร
 * ไม่แตะโลกของเกมโดยตรง จึงเขียน unit test ได้
 */
public final class OreCatalog {
	/** ระดับ pickaxe: -1 = ไม่ใช่ pickaxe, 0 = ไม้/ทอง, 1 = หิน, 2 = เหล็ก, 3 = เพชร/เนเธอไรต์ */
	public static final int NO_PICKAXE = -1;

	public enum OreType {
		ANY(0, 16),
		COAL(0, 48),
		COPPER(1, 48),
		IRON(1, 16),
		LAPIS(1, 0),
		GOLD(2, -16),
		REDSTONE(2, -58),
		DIAMOND(2, -58),
		EMERALD(2, 16);

		private final int requiredLevel;
		private final int targetY;

		OreType(int requiredLevel, int targetY) {
			this.requiredLevel = requiredLevel;
			this.targetY = targetY;
		}

		/** pickaxe ระดับต่ำสุดที่ขุดแล้วได้ของ (ขุดด้วยระดับต่ำกว่านี้ แร่จะแตกหายไปเฉยๆ) */
		public int requiredLevel() {
			return requiredLevel;
		}

		/** ระดับความสูงที่เจอแร่ชนิดนี้บ่อย ใช้เป็นจุดหมายของการขุดบันไดลง */
		public int targetY() {
			return targetY;
		}

		public String id() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	private OreCatalog() {
	}

	/** แปลงข้อความจากคำสั่ง เช่น "iron" → IRON (คืน null ถ้าไม่รู้จัก) */
	public static OreType parse(String text) {
		if (text == null) return null;
		for (OreType type : OreType.values()) {
			if (type.id().equals(text.toLowerCase(Locale.ROOT))) return type;
		}
		return null;
	}

	/** ชนิดแร่ของบล็อก เช่น "deepslate_iron_ore" → IRON (แร่จากนรกและบล็อกอื่นคืน null) */
	public static OreType typeOfBlock(String blockPath) {
		if (blockPath == null || !blockPath.endsWith("_ore") || blockPath.startsWith("nether_")) return null;
		String name = blockPath.substring(0, blockPath.length() - "_ore".length());
		if (name.startsWith("deepslate_")) name = name.substring("deepslate_".length());
		OreType type = parse(name);
		return type == OreType.ANY ? null : type;
	}

	/** บล็อกนี้เป็นแร่ที่ต้องการหรือไม่ (ANY = แร่ชนิดใดก็ได้) */
	public static boolean matchesBlock(OreType wanted, String blockPath) {
		OreType type = typeOfBlock(blockPath);
		return type != null && (wanted == OreType.ANY || wanted == type);
	}

	/** ไอเทมที่ได้จากการขุดแร่ เช่น "raw_iron" → IRON ใช้นับความคืบหน้าของงาน */
	public static OreType typeOfDrop(String itemPath) {
		if (itemPath == null) return null;
		return switch (itemPath) {
			case "coal" -> OreType.COAL;
			case "raw_copper" -> OreType.COPPER;
			case "raw_iron" -> OreType.IRON;
			case "lapis_lazuli" -> OreType.LAPIS;
			case "raw_gold" -> OreType.GOLD;
			case "redstone" -> OreType.REDSTONE;
			case "diamond" -> OreType.DIAMOND;
			case "emerald" -> OreType.EMERALD;
			default -> typeOfBlock(itemPath); // ขุดด้วย Silk Touch จะได้ตัวบล็อกแร่
		};
	}

	public static boolean matchesDrop(OreType wanted, String itemPath) {
		OreType type = typeOfDrop(itemPath);
		return type != null && (wanted == OreType.ANY || wanted == type);
	}

	/** ระดับของ pickaxe จากชื่อไอเทม */
	public static int pickaxeLevel(String itemPath) {
		if (itemPath == null || !itemPath.endsWith("_pickaxe")) return NO_PICKAXE;
		if (itemPath.startsWith("netherite_") || itemPath.startsWith("diamond_")) return 3;
		if (itemPath.startsWith("iron_")) return 2;
		if (itemPath.startsWith("stone_")) return 1;
		return 0;
	}

	/** ไอเทมที่ใช้คราฟต์ pickaxe หินได้ */
	public static boolean isStoneToolMaterial(String itemPath) {
		return "cobblestone".equals(itemPath) || "cobbled_deepslate".equals(itemPath) || "blackstone".equals(itemPath);
	}
}
