package com.example.client.survival;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.client.survival.EscapePlanner.Point;

class EscapePlannerTest {
	private static final Point ORIGIN = new Point(0, 0);

	@Test
	void runsDirectlyAwayFromASingleThreat() {
		Point best = EscapePlanner.rankEscapePoints(ORIGIN, List.of(new Point(5, 0)), 10).get(0);
		assertTrue(best.x() < -9.9);
	}

	@Test
	void circlesBackInsteadOfLeavingTheLeaderFarBehind() {
		Point leader = new Point(40, 0);
		Point best = EscapePlanner.rankEscapePoints(ORIGIN, List.of(new Point(5, 0)), 12, leader).get(0);
		assertTrue(best.x() > -9, "should not keep running straight away: " + best);
		assertTrue(Math.hypot(best.x() - 5, best.z()) > 10, "but must still gain distance from the threat: " + best);
	}

	@Test
	void neverRunsTowardACreeperToShakeOffACloserMob() {
		Point skeleton = new Point(-1, 0);
		Point creeper = new Point(8, 0);
		Point leader = new Point(40, 0);
		Point best = EscapePlanner.rankEscapePoints(ORIGIN, List.of(skeleton, creeper), List.of(creeper), 12, leader)
				.get(0);
		assertTrue(Math.hypot(best.x() - 8, best.z()) > 14, "must move away from the creeper: " + best);
		assertTrue(best.x() < 0, "must not head toward it: " + best);
	}

	@Test
	void doesNotRunFromOneThreatIntoAnother() {
		Point best = EscapePlanner.rankEscapePoints(ORIGIN, List.of(new Point(5, 0), new Point(-5, 0)), 10).get(0);
		assertTrue(Math.abs(best.z()) > 9.9);
	}
}
