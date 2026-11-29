package com.example.client.survival;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HazardsTest {
	@Test
	void knowsWhichBlocksHurt() {
		assertTrue(Hazards.isHarmfulPath("magma_block"));
		assertTrue(Hazards.isHarmfulPath("cactus"));
		assertFalse(Hazards.isHarmfulPath("grass_block"));
	}
}
