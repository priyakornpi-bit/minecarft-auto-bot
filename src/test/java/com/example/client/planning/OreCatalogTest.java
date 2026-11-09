package com.example.client.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.example.client.planning.OreCatalog.OreType;

class OreCatalogTest {
	@Test
	void recognisesStoneAndDeepslateOres() {
		assertEquals(OreType.IRON, OreCatalog.typeOfBlock("iron_ore"));
		assertEquals(OreType.IRON, OreCatalog.typeOfBlock("deepslate_iron_ore"));
		assertEquals(OreType.LAPIS, OreCatalog.typeOfBlock("deepslate_lapis_ore"));
		assertNull(OreCatalog.typeOfBlock("nether_gold_ore"));
		assertNull(OreCatalog.typeOfBlock("stone"));
	}

	@Test
	void anyMatchesEveryOverworldOreButNotOtherBlocks() {
		assertTrue(OreCatalog.matchesBlock(OreType.ANY, "coal_ore"));
		assertTrue(OreCatalog.matchesBlock(OreType.ANY, "deepslate_diamond_ore"));
		assertFalse(OreCatalog.matchesBlock(OreType.ANY, "cobblestone"));
		assertFalse(OreCatalog.matchesBlock(OreType.IRON, "coal_ore"));
	}

	@Test
	void countsDropsTowardsTheTask() {
		assertTrue(OreCatalog.matchesDrop(OreType.IRON, "raw_iron"));
		assertTrue(OreCatalog.matchesDrop(OreType.IRON, "iron_ore")); // Silk Touch
		assertTrue(OreCatalog.matchesDrop(OreType.ANY, "lapis_lazuli"));
		assertFalse(OreCatalog.matchesDrop(OreType.COAL, "raw_iron"));
		assertFalse(OreCatalog.matchesDrop(OreType.ANY, "cobblestone"));
	}

	@Test
	void ranksPickaxesByMiningLevel() {
		assertEquals(OreCatalog.NO_PICKAXE, OreCatalog.pickaxeLevel("wooden_axe"));
		assertEquals(0, OreCatalog.pickaxeLevel("wooden_pickaxe"));
		assertEquals(0, OreCatalog.pickaxeLevel("golden_pickaxe"));
		assertEquals(1, OreCatalog.pickaxeLevel("stone_pickaxe"));
		assertEquals(2, OreCatalog.pickaxeLevel("iron_pickaxe"));
		assertEquals(3, OreCatalog.pickaxeLevel("netherite_pickaxe"));
	}

	@Test
	void ironNeedsStonePickaxeAndDiamondNeedsIron() {
		assertEquals(1, OreType.IRON.requiredLevel());
		assertEquals(2, OreType.DIAMOND.requiredLevel());
		assertEquals(OreType.IRON, OreCatalog.parse("IRON"));
		assertNull(OreCatalog.parse("mithril"));
	}
}
