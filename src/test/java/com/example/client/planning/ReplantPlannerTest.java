package com.example.client.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;

class ReplantPlannerTest {
	@Test
	void mapsLogsToMatchingSaplings() {
		assertEquals("oak_sapling", ReplantPlanner.saplingFor("oak_log"));
		assertEquals("birch_sapling", ReplantPlanner.saplingFor("stripped_birch_log"));
		assertEquals("dark_oak_sapling", ReplantPlanner.saplingFor("dark_oak_wood"));
		assertEquals("mangrove_propagule", ReplantPlanner.saplingFor("mangrove_log"));
	}

	@Test
	void ignoresNetherStemsAndUnknownBlocks() {
		assertNull(ReplantPlanner.saplingFor("crimson_stem"));
		assertNull(ReplantPlanner.saplingFor("stone"));
		assertNull(ReplantPlanner.saplingFor(null));
	}

	@Test
	void picksNearestReadySiteWithinRadius() {
		ReplantPlanner planner = new ReplantPlanner();
		BlockPos near = new BlockPos(3, 64, 0);
		BlockPos notReady = new BlockPos(1, 64, 0);
		BlockPos far = new BlockPos(40, 64, 0);
		planner.remember(near, "oak_sapling");
		planner.remember(notReady, "oak_sapling");
		planner.remember(far, "oak_sapling");

		BlockPos chosen = planner.nearestSite(new BlockPos(0, 64, 0), 24, pos -> !pos.equals(notReady));

		assertEquals(near, chosen);
		planner.forget(near);
		assertNull(planner.nearestSite(new BlockPos(0, 64, 0), 24, pos -> !pos.equals(notReady)));
		assertTrue(planner.isSite(far));
	}
}
