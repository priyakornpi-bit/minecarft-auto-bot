package com.example.client.navigation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;

class TravelPathfinderTest {
	/** โลกจำลอง: พื้นแน่นที่ y &lt; 0 ยกเว้นช่องที่กำหนดเป็นอากาศ/น้ำ และบล็อกที่เติมเข้าไป */
	private static final class World implements TravelPathfinder.Terrain {
		final Set<BlockPos> solid = new HashSet<>();
		final Set<BlockPos> holes = new HashSet<>();
		final Set<BlockPos> water = new HashSet<>();
		boolean diggable = true;
		boolean placeable = true;
		boolean mayDive = true;

		@Override
		public boolean canSubmerge(BlockPos p) {
			return mayDive;
		}

		boolean isSolid(BlockPos p) {
			return !water.contains(p) && !holes.contains(p) && (p.getY() < 0 || solid.contains(p));
		}

		@Override
		public boolean isPassable(BlockPos p) {
			return !isSolid(p) && !water.contains(p);
		}

		@Override
		public boolean isWater(BlockPos p) {
			return water.contains(p);
		}

		@Override
		public boolean isFloor(BlockPos p) {
			return isSolid(p);
		}

		@Override
		public int breakCost(BlockPos p) {
			return diggable && isSolid(p) ? 40 : -1;
		}

		@Override
		public boolean canPlaceAt(BlockPos p) {
			return placeable && !isSolid(p);
		}
	}

	private static final BlockPos START = new BlockPos(0, 0, 0);
	private final TravelPathfinder finder = new TravelPathfinder();

	private TravelPathfinder.Route find(World world, BlockPos target, int blocks) {
		return finder.find(START, target, 1.0, blocks, world, 20000);
	}

	private static boolean uses(TravelPathfinder.Route route, TravelPathfinder.Move move) {
		return route.steps().stream().anyMatch(step -> step.move() == move);
	}

	@Test
	void walksOnFlatGroundWithoutChangingBlocks() {
		var route = find(new World(), new BlockPos(6, 0, 0), 64);
		assertTrue(route.complete());
		assertTrue(route.steps().stream().allMatch(step -> step.place() == null && step.breaks().isEmpty()));
	}

	@Test
	void bridgesAcrossADeepGap() {
		World world = new World();
		for (int x = 3; x <= 5; x++) {
			for (int z = -30; z <= 30; z++) {
				for (int y = -10; y < 0; y++) world.holes.add(new BlockPos(x, y, z));
			}
		}
		var route = find(world, new BlockPos(8, 0, 0), 16);
		assertTrue(route.complete());
		assertTrue(uses(route, TravelPathfinder.Move.BRIDGE));
	}

	@Test
	void doesNotBridgeWithoutBlocks() {
		World world = new World();
		world.diggable = false;
		for (int x = 3; x <= 5; x++) {
			for (int z = -400; z <= 400; z++) {
				for (int y = -10; y < 0; y++) world.holes.add(new BlockPos(x, y, z));
			}
		}
		assertFalse(find(world, new BlockPos(8, 0, 0), 0).complete());
	}

	@Test
	void pillarsUpToAHighTarget() {
		var route = find(new World(), new BlockPos(0, 6, 0), 16);
		assertTrue(route.complete());
		assertTrue(uses(route, TravelPathfinder.Move.PILLAR));
	}

	@Test
	void digsStairsUpWhenItHasNoBlocks() {
		World world = new World();
		for (int x = 2; x <= 12; x++) {
			for (int y = 0; y < 4; y++) {
				for (int z = -6; z <= 6; z++) world.solid.add(new BlockPos(x, y, z));
			}
		}
		var route = find(world, new BlockPos(10, 4, 0), 0);
		assertTrue(route.complete());
		assertTrue(uses(route, TravelPathfinder.Move.UP));
	}

	@Test
	void swimsAcrossWater() {
		World world = new World();
		world.diggable = false;
		world.placeable = false;
		for (int x = 3; x <= 9; x++) {
			for (int z = -30; z <= 30; z++) {
				for (int y = -3; y < 0; y++) world.water.add(new BlockPos(x, y, z));
			}
		}
		var route = find(world, new BlockPos(12, 0, 0), 0);
		assertTrue(route.complete());
		assertTrue(uses(route, TravelPathfinder.Move.SWIM));
	}

	private static World pool() {
		World world = new World();
		world.diggable = false;
		world.placeable = false;
		for (int x = 3; x <= 9; x++) {
			for (int z = -4; z <= 4; z++) {
				for (int y = -8; y < 0; y++) world.water.add(new BlockPos(x, y, z));
			}
		}
		return world;
	}

	@Test
	void divesToATargetOnTheBottom() {
		var route = find(pool(), new BlockPos(6, -8, 0), 0);
		assertTrue(route.complete());
		assertTrue(route.steps().get(route.steps().size() - 1).feet().getY() <= -7);
	}

	@Test
	void staysAtTheSurfaceWhenItMayNotSubmerge() {
		World world = pool();
		world.mayDive = false;
		var route = find(world, new BlockPos(6, -8, 0), 0);
		assertFalse(route.complete());
		assertTrue(route.steps().stream()
				.noneMatch(step -> world.isWater(step.feet()) && world.isWater(step.feet().above())));
	}

	@Test
	void neverDropsMoreThanThreeBlocks() {
		World world = new World();
		world.diggable = false;
		for (int x = 2; x <= 40; x++) {
			for (int z = -40; z <= 40; z++) {
				for (int y = -8; y < 0; y++) world.holes.add(new BlockPos(x, y, z));
			}
		}
		var route = find(world, new BlockPos(6, -8, 0), 0);
		BlockPos previous = START;
		for (var step : route.steps()) {
			assertTrue(previous.getY() - step.feet().getY() <= 3);
			previous = step.feet();
		}
		assertFalse(route.complete());
	}

	@Test
	void doesNotBridgeOutHighAboveALowerTarget() {
		World world = new World();
		// ที่ราบสูงจบที่ x = 2 หลังจากนั้นเป็นหน้าผาลึก 30 บล็อก
		for (int x = 3; x <= 60; x++) {
			for (int z = -60; z <= 60; z++) {
				for (int y = -30; y < 0; y++) world.holes.add(new BlockPos(x, y, z));
			}
		}
		var route = finder.find(START, new BlockPos(20, -30, 0), 1.0, 64, world, 5000);
		assertFalse(uses(route, TravelPathfinder.Move.BRIDGE));
		assertTrue(route.complete() || route.steps().stream()
				.noneMatch(step -> step.feet().getX() > 2 && step.feet().getY() >= 0));
	}

	@Test
	void returnsPartialRouteTowardAFarTarget() {
		var route = finder.find(START, new BlockPos(500, 0, 0), 1.0, 0, new World(), 300);
		assertFalse(route.complete());
		assertTrue(route.steps().get(route.steps().size() - 1).feet().getX() > 10);
		assertEquals(START, route.steps().get(0).feet());
	}
}
