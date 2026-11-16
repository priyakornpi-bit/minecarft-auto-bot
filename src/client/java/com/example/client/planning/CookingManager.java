package com.example.client.planning;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import java.util.function.Predicate;

/**
 * ใช้เตาเผาผ่านเมนูจริงของเกม (เหมือนผู้เล่นคลิก) ทีละ tick:
 * เปิดเตา → เก็บของสุกที่ค้างอยู่ → ใส่ของดิบช่องบน → ใส่เชื้อเพลิงช่องล่างให้พอ → ปิดเตา
 * เตาเผาทำงานต่อเองฝั่งเซิร์ฟเวอร์ บอทจึงไปทำอย่างอื่นก่อน แล้วค่อยกลับมาเก็บได้
 */
public final class CookingManager {
	private static final int INPUT_SLOT = 0;
	private static final int FUEL_SLOT = 1;
	private static final int RESULT_SLOT = 2;
	private static final int MAX_WAIT_TICKS = 40;

	public enum CookStatus {
		/** กำลังเปิดเตา/รอหน้าจอ */
		WORKING,
		/** ใส่ของดิบเข้าเตาแล้ว (ดู lastLoadedCount) */
		LOADED,
		/** เก็บของสุกแล้ว และไม่มีของดิบให้ใส่เพิ่ม */
		DONE,
		/** เปิดเตาไม่ได้ / ไม่มีเชื้อเพลิง */
		FAILED
	}

	private enum Phase { IDLE, WAIT_FOR_SCREEN }

	private static Phase phase = Phase.IDLE;
	private static int waitTicks;
	private static int lastLoadedCount;
	private static String failureReason;

	private CookingManager() {
	}

	public static boolean isBusy() {
		return phase != Phase.IDLE;
	}

	/** จำนวนของดิบที่ใส่ล่าสุด ใช้คำนวณว่าต้องรอนานเท่าไร (เตาเผา 10 วินาทีต่อชิ้น) */
	public static int lastLoadedCount() {
		return lastLoadedCount;
	}

	public static String failureReason() {
		return failureReason;
	}

	public static void reset() {
		phase = Phase.IDLE;
		waitTicks = 0;
	}

	/** เรียกทุก tick ตอนยืนอยู่ในระยะเอื้อมของเตา */
	public static CookStatus tick(Minecraft client, BlockPos furnace) {
		return tick(client, furnace, stack -> FoodCatalog.isCookable(path(stack)));
	}

	/** เรียกทุก tick โดยเลือกของดิบที่จะใส่เตาเอง เช่น raw_iron สำหรับงานขุดแร่ */
	public static CookStatus tick(Minecraft client, BlockPos furnace, Predicate<ItemStack> input) {
		if (client.player == null || client.gameMode == null) return CookStatus.FAILED;
		if (phase == Phase.IDLE) {
			BlockHitResult hit = new BlockHitResult(
					new Vec3(furnace.getX() + 0.5, furnace.getY() + 1.0, furnace.getZ() + 0.5), Direction.UP, furnace, false);
			client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit);
			phase = Phase.WAIT_FOR_SCREEN;
			waitTicks = 0;
			return CookStatus.WORKING;
		}
		if (!(client.player.containerMenu instanceof AbstractFurnaceMenu menu)) {
			if (++waitTicks > MAX_WAIT_TICKS) {
				reset();
				failureReason = "the furnace did not open";
				return CookStatus.FAILED;
			}
			return CookStatus.WORKING;
		}

		// เมนูเปิดแล้ว: ทำทุกคลิกให้จบใน tick เดียว แล้วปิดเตา
		Inventory inventory = client.player.getInventory();
		if (menu.getSlot(RESULT_SLOT).hasItem()) {
			client.gameMode.handleContainerInput(menu.containerId, RESULT_SLOT, 0, ContainerInput.QUICK_MOVE, client.player);
		}
		int loaded = 0;
		failureReason = null;
		if (!menu.getSlot(INPUT_SLOT).hasItem()) {
			int raw = findInventoryIndex(inventory, input);
			if (raw >= 0) loaded = moveWholeStack(client, menu, raw, INPUT_SLOT);
		}
		int toCook = menu.getSlot(INPUT_SLOT).hasItem() ? menu.getSlot(INPUT_SLOT).getItem().getCount() : 0;
		if (toCook > 0 && !menu.getSlot(FUEL_SLOT).hasItem() && !addFuel(client, menu, toCook)) {
			failureReason = "no fuel (coal, charcoal, planks or logs)";
		}
		client.player.closeContainer();
		reset();
		lastLoadedCount = toCook;
		if (failureReason != null) return CookStatus.FAILED;
		return loaded > 0 || toCook > 0 ? CookStatus.LOADED : CookStatus.DONE;
	}

	/** ใส่เชื้อเพลิงให้พอเผา toCook ชิ้น: ถ่านก่อน (8 ชิ้น/ก้อน) แล้วค่อยแผ่นไม้/ท่อนไม้ (1.5 ชิ้น/อัน) */
	private static boolean addFuel(Minecraft client, AbstractFurnaceMenu menu, int toCook) {
		Inventory inventory = client.player.getInventory();
		int best = -1;
		double bestPerFuel = 0;
		for (int slot = 0; slot < 36; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) continue;
			double perFuel = FoodCatalog.smeltsPerFuel(path(stack), stack.is(ItemTags.PLANKS), stack.is(ItemTags.LOGS));
			if (perFuel > bestPerFuel) {
				bestPerFuel = perFuel;
				best = slot;
			}
		}
		if (best < 0) return false;
		int needed = (int) Math.ceil(toCook / bestPerFuel);
		int sourceSlot = menuSlotFor(menu, inventory, best);
		if (sourceSlot < 0) return false;
		// หยิบทั้งกอง → คลิกขวาช่องเชื้อเพลิงทีละชิ้นตามจำนวนที่ต้องใช้ → วางที่เหลือคืนช่องเดิม
		client.gameMode.handleContainerInput(menu.containerId, sourceSlot, 0, ContainerInput.PICKUP, client.player);
		for (int i = 0; i < needed && !menu.getCarried().isEmpty(); i++) {
			client.gameMode.handleContainerInput(menu.containerId, FUEL_SLOT, 1, ContainerInput.PICKUP, client.player);
		}
		if (!menu.getCarried().isEmpty()) {
			client.gameMode.handleContainerInput(menu.containerId, sourceSlot, 0, ContainerInput.PICKUP, client.player);
		}
		return menu.getSlot(FUEL_SLOT).hasItem();
	}

	/** หยิบทั้งกองจากกระเป๋าไปวางในช่องของเตา คืนจำนวนที่ย้ายได้ */
	private static int moveWholeStack(Minecraft client, AbstractFurnaceMenu menu, int inventoryIndex, int target) {
		int sourceSlot = menuSlotFor(menu, client.player.getInventory(), inventoryIndex);
		if (sourceSlot < 0) return 0;
		int count = client.player.getInventory().getItem(inventoryIndex).getCount();
		client.gameMode.handleContainerInput(menu.containerId, sourceSlot, 0, ContainerInput.PICKUP, client.player);
		client.gameMode.handleContainerInput(menu.containerId, target, 0, ContainerInput.PICKUP, client.player);
		if (!menu.getCarried().isEmpty()) {
			count -= menu.getCarried().getCount();
			client.gameMode.handleContainerInput(menu.containerId, sourceSlot, 0, ContainerInput.PICKUP, client.player);
		}
		return count;
	}

	private static int menuSlotFor(AbstractFurnaceMenu menu, Inventory inventory, int inventoryIndex) {
		for (Slot slot : menu.slots) {
			if (slot.container == inventory && slot.getContainerSlot() == inventoryIndex) return slot.index;
		}
		return -1;
	}

	private static int findInventoryIndex(Inventory inventory, java.util.function.Predicate<ItemStack> wanted) {
		for (int slot = 0; slot < 36; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && wanted.test(stack)) return slot;
		}
		return -1;
	}

	private static String path(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
	}

	/** เวลาที่ต้องรอ (tick): เตาเผา 200 tick ต่อชิ้น เผื่อเวลาอีก 2 วินาที */
	public static int cookTicksFor(int items) {
		return items * 200 + 40;
	}
}
