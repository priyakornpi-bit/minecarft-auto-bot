package com.example.client.follow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.client.follow.FollowTargets.Candidate;

class FollowTargetsTest {
	private static final List<Candidate> NEARBY = List.of(
			new Candidate(1, null, null, "cow", 2),
			new Candidate(2, "Alex", null, "player", 20),
			new Candidate(3, "Sam", null, "player", 9),
			new Candidate(4, null, "Bessie", "cow", 30));

	@Test
	void picksTheNearestPlayerWithoutAName() {
		assertEquals(3, FollowTargets.choose("", NEARBY).id());
	}

	@Test
	void matchesPlayerNameNameTagAndType() {
		assertEquals(2, FollowTargets.choose("alex", NEARBY).id());
		assertEquals(4, FollowTargets.choose("Bessie", NEARBY).id());
		assertEquals(1, FollowTargets.choose("cow", NEARBY).id());
	}

	@Test
	void returnsNothingWhenThereIsNoMatch() {
		assertNull(FollowTargets.choose("villager", NEARBY));
		assertNull(FollowTargets.choose("", List.of(NEARBY.get(0))));
	}
}
