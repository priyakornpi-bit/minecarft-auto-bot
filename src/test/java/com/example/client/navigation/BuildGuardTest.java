package com.example.client.navigation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BuildGuardTest {
	@Test
	void recognisesThingsPlayersBuildWith() {
		for (String path : new String[]{"oak_planks", "glass", "white_stained_glass_pane", "wall_torch", "oak_door",
				"cobblestone_stairs", "stone_brick_slab", "stone_bricks", "cobblestone_wall", "hopper",
				"shulker_box", "red_shulker_box", "enchanting_table", "red_carpet", "chest", "red_bed", "ladder"}) {
			assertTrue(BuildGuard.isCraftedPath(path), path);
		}
	}

	@Test
	void leavesNaturalTerrainDiggable() {
		for (String path : new String[]{"stone", "dirt", "grass_block", "cobblestone", "oak_log", "oak_leaves",
				"sandstone", "terracotta", "moss_carpet", "pale_moss_carpet", "iron_ore", "torchflower",
				"crafting_table", "snow"}) {
			assertFalse(BuildGuard.isCraftedPath(path), path);
		}
	}
}
