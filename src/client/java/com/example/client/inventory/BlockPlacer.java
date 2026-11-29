package com.example.client.inventory;

import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** ย้ายไอเทมเข้า hotbar และวางบล็อกผ่าน gameMode เหมือนผู้เล่นคลิกขวาจริง */
public final class BlockPlacer {
	/** บล็อกราคาถูกที่ใช้ต่อเสาปีนขึ้นได้ (ไม่ใช้ไม้/แผ่นไม้ เพราะต้องเก็บไว้คราฟต์) */
	private static final Set<String> SCAFFOLD_ITEMS = Set.of(
			"dirt", "coarse_dirt", "rooted_dirt", "cobblestone", "cobbled_deepslate", "netherrack",
			"stone", "granite", "diorite", "andesite", "tuff", "deepslate", "blackstone", "moss_block", "mud");

	private BlockPlacer() {
	}

	public static boolean isScaffold(ItemStack stack) {
		return !stack.isEmpty() && SCAFFOLD_ITEMS.contains(pathOf(stack));
	}

	public static boolean isSapling(ItemStack stack) {
		return !stack.isEmpty() && (stack.is(ItemTags.SAPLINGS) || pathOf(stack).equals("mangrove_propagule"));
	}

	public static String pathOf(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
	}

	public static int count(Inventory inventory, Predicate<ItemStack> wanted) {
		int total = 0;
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && wanted.test(stack)) total += stack.getCount();
		}
		return total;
	}

	/**
	 * คืนช่อง hotbar (0-8) ที่ถือไอเทมตามเงื่อนไข ถ้าของอยู่ในกระเป๋าด้านในจะสลับขึ้น hotbar ให้
	 * คืน -1 ถ้าไม่มีของ หรือมีหน้าจออื่นเปิดอยู่
	 */
	@SuppressWarnings("null")
	public static int prepareHotbar(Minecraft client, Predicate<ItemStack> wanted) {
		if (client.player == null || client.gameMode == null) return -1;
		@SuppressWarnings("null")
		Inventory inventory = client.player.getInventory();
		for (int slot = 0; slot < 9; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && wanted.test(stack)) return slot;
		}
		int source = -1;
		for (int slot = 9; slot < 36; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && wanted.test(stack)) {
				source = slot;
				break;
			}
		}
		if (source < 0 || client.player.containerMenu != client.player.inventoryMenu) return -1;

		int target = chooseHotbarSlot(inventory);
		@SuppressWarnings("null")
		var menu = client.player.inventoryMenu;
		for (Slot slot : menu.slots) {
			if (slot.container == inventory && slot.getContainerSlot() == source) {
				// SWAP = กดเลขช่อง hotbar ขณะชี้ไอเทม: สลับของสองช่องในคลิกเดียว
				client.gameMode.handleContainerInput(menu.containerId, slot.index, target,
						ContainerInput.SWAP, client.player);
				return target;
			}
		}
		return -1;
	}

	/** เลือกช่องว่างก่อน ถ้าไม่มีให้ใช้ช่องที่ไม่ใช่เครื่องมือหรืออาหาร */
	private static int chooseHotbarSlot(Inventory inventory) {
		for (int slot = 0; slot < 9; slot++) {
			if (inventory.getItem(slot).isEmpty()) return slot;
		}
		for (int slot = 8; slot >= 0; slot--) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.getMaxDamage() == 0 && stack.get(net.minecraft.core.component.DataComponents.FOOD) == null) {
				return slot;
			}
		}
		return 8;
	}

	/** วางไอเทมในช่อง hotbar ลงบนหน้าบนของบล็อก support (เหมือนคลิกขวาที่พื้น) */
	public static boolean placeOnTop(Minecraft client, int hotbarSlot, BlockPos support) {
		return place(client, hotbarSlot, support, Direction.UP);
	}

	/** คลิกขวาที่หน้า face ของบล็อก support เพื่อวางบล็อกติดกับหน้านั้น */
	@SuppressWarnings("null")
	public static boolean place(Minecraft client, int hotbarSlot, BlockPos support, Direction face) {
		if (client.player == null || client.gameMode == null || hotbarSlot < 0 || hotbarSlot > 8) return false;
		client.player.getInventory().setSelectedSlot(hotbarSlot);
		BlockHitResult hit = new BlockHitResult(
				new Vec3(support.getX() + 0.5 + face.getStepX() * 0.5, support.getY() + 0.5 + face.getStepY() * 0.5,
						support.getZ() + 0.5 + face.getStepZ() * 0.5),
				face, support, false);
		@SuppressWarnings("null")
		boolean placed = client.gameMode.useItemOn(client.player, InteractionHand.MAIN_HAND, hit).consumesAction();
		if (placed) client.player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
		return placed;
	}
}
