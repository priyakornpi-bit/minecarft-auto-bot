package com.example.client.planning;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.example.client.planning.FoodCatalog.FoodSource;

class FoodCatalogTest {
	@Test
	void parsesTheThreePlayerChoices() {
		assertEquals(FoodSource.HUNT, FoodCatalog.parseSource("hunt"));
		assertEquals(FoodSource.FRUIT, FoodCatalog.parseSource("FRUIT"));
		assertEquals(FoodSource.FARM, FoodCatalog.parseSource("farm"));
		assertNull(FoodCatalog.parseSource("fishing"));
	}

	@Test
	void huntsFarmAnimalsOnly() {
		assertTrue(FoodCatalog.isHuntable("cow"));
		assertTrue(FoodCatalog.isHuntable("chicken"));
		assertFalse(FoodCatalog.isHuntable("villager"));
		assertFalse(FoodCatalog.isHuntable("wolf"));
	}

	@Test
	void rawChickenMustBeCookedButRawBeefIsSafe() {
		assertFalse(FoodCatalog.isSafeToEat("chicken"));
		assertTrue(FoodCatalog.isCookable("chicken"));
		assertEquals("cooked_chicken", FoodCatalog.cookedVersion("chicken"));
		assertTrue(FoodCatalog.isSafeToEat("beef"));
		assertFalse(FoodCatalog.isSafeToEat("rotten_flesh"));
		assertFalse(FoodCatalog.isSafeToEat("stone"));
	}

	@Test
	void prefersCookedFoodWhenEating() {
		assertTrue(FoodCatalog.eatPriority("cooked_beef") > FoodCatalog.eatPriority("apple"));
		assertTrue(FoodCatalog.eatPriority("apple") > FoodCatalog.eatPriority("beef"));
	}

	@Test
	void knowsFuelAndCrops() {
		assertEquals(8.0, FoodCatalog.smeltsPerFuel("coal", false, false));
		assertEquals(1.5, FoodCatalog.smeltsPerFuel("oak_planks", true, false));
		assertEquals(0.0, FoodCatalog.smeltsPerFuel("dirt", false, false));
		assertEquals("wheat_seeds", FoodCatalog.seedFor("wheat"));
		assertEquals("potato", FoodCatalog.seedFor("potatoes"));
		assertTrue(FoodCatalog.isFoodRelated("wheat_seeds"));
		assertFalse(FoodCatalog.isCrop("grass_block"));
	}
}
