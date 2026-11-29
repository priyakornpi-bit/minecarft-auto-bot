package com.example.client.survival;

import com.example.client.inventory.BlockPlacer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** จัดของมือซ้าย: totem (กันตาย) ตอนเลือดน้อย นอกนั้นถือโล่ */
public final class CombatGear {
	/** เลือดไม่เกินค่านี้ให้ถือ totem แทนโล่ */
	private static final float TOTEM_HEALTH = 10.0F;
	/** หมายเลขปุ่มของคลิก SWAP ที่หมายถึงช่องมือซ้าย (เหมือนกดปุ่ม F ในกระเป๋า) */
	private static final int OFFHAND_BUTTON = 40;

	private CombatGear() {
	}

	public static boolean isTotem(ItemStack stack) {
		return !stack.isEmpty() && stack.get(DataComponents.DEATH_PROTECTION) != null;
	}

	public static boolean isShield(ItemStack stack) {
		return !stack.isEmpty() && stack.get(DataComponents.BLOCKS_ATTACKS) != null
				&& BlockPlacer.pathOf(stack).equals("shield");
	}

	public static boolean holdsShield(Minecraft client) {
		return isShield(client.player.getOffhandItem())
				&& !client.player.getCooldowns().isOnCooldown(client.player.getOffhandItem());
	}

	/** @return true ถ้าเพิ่งสลับของเข้ามือซ้าย */
	public static boolean equipOffhand(Minecraft client) {
		var player = client.player;
		if (player == null || client.gameMode == null || player.containerMenu != player.inventoryMenu) return false;
		ItemStack held = player.getOffhandItem();
		boolean hasTotem = BlockPlacer.count(player.getInventory(), CombatGear::isTotem) > 0;
		boolean hasShield = BlockPlacer.count(player.getInventory(), CombatGear::isShield) > 0;
		if (!hasTotem && !hasShield) return false;
		boolean wantTotem = hasTotem && (player.getHealth() <= TOTEM_HEALTH || !hasShield);
		if (wantTotem ? isTotem(held) : isShield(held)) return false;
		var menu = player.inventoryMenu;
		for (Slot slot : menu.slots) {
			if (slot.container != player.getInventory() || slot.getContainerSlot() >= 36) continue;
			ItemStack stack = slot.getItem();
			if (wantTotem ? !isTotem(stack) : !isShield(stack)) continue;
			client.gameMode.handleContainerInput(menu.containerId, slot.index, OFFHAND_BUTTON, ContainerInput.SWAP, player);
			return true;
		}
		return false;
	}
}
