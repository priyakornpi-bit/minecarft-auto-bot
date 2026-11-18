package com.example.client.inventory;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** เครื่องมืออ่าน inventory และตรวจว่าของใหม่สามารถเก็บเข้ากระเป๋าได้หรือไม่ */
public final class InventoryManager {
	// กำหนดเกณฑ์ความทนทานขั้นต่ำไว้ที่ 12% (0.12) เพื่อหยุดใช้ก่อนเครื่องมือจะพังหายไป
	private static final double MIN_TOOL_REMAINING = 0.12;

	// ปิด Constructor เพื่อบังคับให้เรียกใช้ผ่านชื่อคลาสแบบ static เท่านั้น (ประหยัดหน่วยความจำ)
	private InventoryManager() {
	}

	/** ตรวจสอบว่ากระเป๋าของบอทยังมีที่ว่างสำหรับเก็บไอเทมที่ตกพื้น (dropped) หรือไม่ */
	public static boolean canStore(LocalPlayer player, ItemStack dropped) {
			if(player == null || dropped == null) 
			{return false;}
		 // ตรวจสอบความถูกต้องของพารามิเตอร์ 
		// วนลูปเช็กทุกช่องในกระเป๋า (ตั้งแต่ช่อง 0 จนถึงขนาดสูงสุดของกระเป๋า)
			for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stored = player.getInventory().getItem(slot);
			// เงื่อนไขที่เก็บได้: ช่องนั้นว่างเปล่า OR เป็นไอเทมชนิดเดียวกันและยังไม่เต็มกอง (MaxStackSize)
				if (stored.isEmpty() || (ItemStack.isSameItemSameComponents(stored, dropped)
						&& stored.getCount() < stored.getMaxStackSize())) {
				return true; // พบที่ว่าง คืนค่า true ทันที
			}
		}
		return false; // กระเป๋าเต็มทุกช่อง เก็บเพิ่มไม่ได้
	}

	/** นับจำนวนไอเทมเป้าหมายทั้งหมดที่มีอยู่ในกระเป๋า */
	public static int count(LocalPlayer player, ItemStack target) {
		if (player == null || target == null)
			return 0; // ตรวจสอบความถูกต้องของพารามิเตอร์
		int total = 0;
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stored = player.getInventory().getItem(slot);
			// เช็กว่าเป็นไอเทมชนิดเดียวกันและมีคุณสมบัติ (Components) ตรงกันทุกประการ
			if (ItemStack.isSameItemSameComponents(stored, target)) {
				total += stored.getCount(); // บวกจำนวนชิ้นสะสมเข้าไป
			}
		}
		return total;
	}

	/** คืนหมายเลขช่อง Hotbar (0-8) ของเครื่องมือที่ดีที่สุดและยังทนทานเกินเกณฑ์ 12% */
	public static int findUsableToolSlot(LocalPlayer player, String toolType) {
		int bestSlot = -1; // ค่าเริ่มต้น -1 หมายถึง "หาไม่เจอ"
		double bestScore = Double.NEGATIVE_INFINITY; // ตั้งคะแนนเริ่มต้นให้ต่ำที่สุดเพื่อรอเปรียบเทียบ
		
		// สแกนเฉพาะ 9 ช่องแรก (Hotbar) เพราะบอทถือได้เฉพาะช่องเหล่านี้
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (!isTool(stack, toolType)) continue; // ข้ามไปถ้าไม่ใช่เครื่องมือชนิดที่ต้องการ
			
			double remaining = remainingDurability(stack);
			if (remaining < MIN_TOOL_REMAINING) continue; // ข้ามไปถ้าความทนทานต่ำกว่า 12% (กันพัง)
			
			// คำนวณคะแนน: ให้ความสำคัญกับระดับวัสดุ (คูณ 100) มากกว่าความทนทาน (คูณ 10)
			double score = materialTier(stack) * 100.0 + remaining * 10.0;
			if (score > bestScore) {
				bestScore = score;
				bestSlot = slot;
			}
		}
		return bestSlot;
	}

	/** คืนเครื่องมือที่ทนที่สุด แม้จะใกล้พัง (< 12%) เพื่อใช้เป็นทางเลือกสำรอง (Fallback) ชั่วคราว */
	public static int findBestToolSlot(LocalPlayer player, String toolType) {
		int bestSlot = -1;
		double bestScore = Double.NEGATIVE_INFINITY;
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (!isTool(stack, toolType)) continue; // ไม่กรองเกณฑ์ 12% ออก เพื่อดึงตัวที่เหลืออยู่มาใช้แก้ขัด
			double score = materialTier(stack) * 100.0 + remainingDurability(stack) * 10.0;
			if (score > bestScore) {
				bestScore = score;
				bestSlot = slot;
			}
		}
		return bestSlot;
	}

	/** เช็กว่าเครื่องมือเหลือใช้ได้ไม่เกิน 3 ครั้ง: เลิกใช้แล้วตีด้วยมือแทน จะได้ไม่พังหายไป */
	public static boolean isAlmostBroken(ItemStack stack) {
		return stack.getMaxDamage() > 0 && stack.getMaxDamage() - stack.getDamageValue() <= 3;
	}

	/** คำนวณสัดส่วนความทนทานที่เหลืออยู่ (ค่าอยู่ระหว่าง 0.0 ถึง 1.0) */
	public static double remainingDurability(ItemStack stack) {
		int maximum = stack.getMaxDamage();
		if (maximum <= 0) return 1.0; // ถ้าเป็นไอเทมที่ไม่มีวันพัง ให้คืนค่าเต็ม 1.0 (100%)
		return Math.max(0.0, (maximum - stack.getDamageValue()) / (double) maximum);
	}

	/** คืนค่าความทนทานที่เหลือเป็นเปอร์เซ็นต์ (0-100) ของเครื่องมือที่ดีที่สุดใน hotbar (-1 ถ้าไม่มี) */
	public static int bestToolRemainingPercent(Player player, String toolType) {
		double bestRemaining = -1.0;
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			if (isTool(stack, toolType)) bestRemaining = Math.max(bestRemaining, remainingDurability(stack));
		}
		// แปลงทศนิยม (เช่น 0.85) เป็นเปอร์เซ็นต์จำนวนเต็ม (85) เพื่อส่งให้ PerceptionSnapshot
		return bestRemaining < 0.0 ? -1 : (int) Math.round(bestRemaining * 100.0);
	}

	/** ตรวจสอบว่าไอเทมในช่องเป็นเครื่องมือชนิดที่ระบุหรือไม่ (เช็กจากชื่อลงท้าย เช่น _axe, _pickaxe) */
	private static boolean isTool(ItemStack stack, String toolType) {
		return !stack.isEmpty()
				&& BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_" + toolType)
				&& stack.getMaxDamage() > 0;
	}

	/** ให้คะแนนลำดับชั้นของวัสดุ (Tier) เพื่อให้บอทเลือกใช้วัสดุที่ขุดเร็วและแรงที่สุดก่อน */
	private static int materialTier(ItemStack stack) {
		String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		if (path.startsWith("netherite_")) return 6; // เนเธอร์ไรต์ (ดีที่สุด)
		if (path.startsWith("diamond_")) return 5;   // เพชร
		if (path.startsWith("iron_")) return 4;      // เหล็ก
		if (path.startsWith("stone_")) return 3;     // หิน
		if (path.startsWith("golden_")) return 2;    // ทอง (ขุดเร็วแต่พังไวมาก)
		return 1;                                    // ไม้ (ระดับเริ่มต้น)
	}
}