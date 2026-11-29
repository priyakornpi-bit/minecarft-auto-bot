package com.example.client.survival;

import com.example.client.inventory.BlockPlacer;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** สวมเกราะที่มีในกระเป๋าลงช่องที่ยังว่าง (shift-click เหมือนผู้เล่น) */
public final class ArmorEquipper {
	private ArmorEquipper() {
	}

	/** @return true ถ้าเพิ่งสั่งสวมเกราะ 1 ชิ้น */
	public static boolean equipOne(Minecraft client) {
		var player = client.player;
		if (player == null || client.gameMode == null || player.containerMenu != player.inventoryMenu) return false;
		var menu = player.inventoryMenu;
		for (Slot slot : menu.slots) {
			if (slot.container != player.getInventory() || slot.getContainerSlot() >= 36) continue;
			ItemStack stack = slot.getItem();
			if (stack.isEmpty() || !isArmor(stack)) continue;
			var equippable = stack.get(DataComponents.EQUIPPABLE);
			if (equippable == null || !player.getItemBySlot(equippable.slot()).isEmpty()) continue;
			client.gameMode.handleContainerInput(menu.containerId, slot.index, 0, ContainerInput.QUICK_MOVE, player);
			return true;
		}
		return false;
	}

	private static boolean isArmor(ItemStack stack) {
		String path = BlockPlacer.pathOf(stack);
		return path.endsWith("_helmet") || path.endsWith("_chestplate")
				|| path.endsWith("_leggings") || path.endsWith("_boots");
	}
}
