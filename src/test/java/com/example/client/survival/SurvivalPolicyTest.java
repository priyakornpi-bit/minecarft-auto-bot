package com.example.client.survival;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.example.client.survival.SurvivalPolicy.Response;
import com.example.client.survival.SurvivalPolicy.Situation;

class SurvivalPolicyTest {
	private final SurvivalPolicy policy = new SurvivalPolicy();

	private static Situation situation(float health, int food, boolean hasFood, int hostiles, int close,
			double nearest, boolean mustAvoid, boolean armed) {
		return new Situation(health, food, hasFood, hostiles, close, nearest, mustAvoid, armed);
	}

	private static Situation calm(float health, int food, boolean hasFood) {
		return situation(health, food, hasFood, 0, 0, Double.MAX_VALUE, false, true);
	}

	@Test
	void worksWhenHealthyAndAlone() {
		assertEquals(Response.WORK, policy.decide(calm(20, 20, true)));
	}

	@Test
	void fightsOneEnemyWhenHealthy() {
		assertEquals(Response.FIGHT, policy.decide(situation(20, 20, true, 1, 1, 3, false, true)));
	}

	@Test
	void neverFightsCreeperOrWhenOutnumbered() {
		assertEquals(Response.RETREAT, policy.decide(situation(20, 20, false, 1, 0, 9, true, true)));
		assertEquals(Response.RETREAT, policy.decide(situation(20, 20, false, 3, 3, 3, false, true)));
		assertEquals(Response.RETREAT, policy.decide(situation(20, 20, false, 2, 2, 3, false, false)));
	}

	@Test
	void retreatsEarlierWithoutAWeapon() {
		assertEquals(Response.FIGHT, policy.decide(situation(13, 20, false, 1, 1, 3, false, true)));
		assertEquals(Response.RETREAT, policy.decide(situation(13, 20, false, 1, 1, 3, false, false)));
	}

	@Test
	void keepsRecoveringUntilHealthIsBackNotJustAboveTheThreshold() {
		assertEquals(Response.RETREAT, policy.decide(situation(8, 20, false, 1, 1, 3, false, true)));
		assertEquals(Response.RETREAT, policy.decide(situation(14, 20, false, 1, 1, 3, false, true)));
		assertEquals(Response.REST, policy.decide(calm(14, 20, false)));
		assertEquals(Response.WORK, policy.decide(calm(17, 20, false)));
	}

	@Test
	void eatsToHealButNotInTheEnemysFace() {
		assertEquals(Response.EAT, policy.decide(calm(12, 17, true)));
		assertEquals(Response.EAT, policy.decide(situation(8, 10, true, 1, 0, 11, false, true)));
		assertEquals(Response.RETREAT, policy.decide(situation(8, 10, true, 1, 1, 3, false, true)));
	}

	@Test
	void doesNotRestForeverWhenItCannotRegenerate() {
		assertEquals(Response.WORK, policy.decide(calm(8, 5, false)));
	}
}
