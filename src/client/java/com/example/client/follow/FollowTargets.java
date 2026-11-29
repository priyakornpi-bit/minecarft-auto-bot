package com.example.client.follow;

import java.util.List;

/** เลือกว่า /autobot follow <ชื่อ> หมายถึงใคร: ชื่อผู้เล่น → ชื่อป้าย → ชนิดสัตว์/ม็อบ (เลือกตัวใกล้สุด) */
public final class FollowTargets {
	private FollowTargets() {
	}

	/**
	 * @param playerName ชื่อผู้เล่น (null ถ้าไม่ใช่ผู้เล่น)
	 * @param customName ชื่อที่ตั้งด้วย name tag (null ถ้าไม่มี)
	 */
	public record Candidate(int id, String playerName, String customName, String typePath, double distance) {
	}

	/** @param query ว่าง = ผู้เล่นคนอื่นที่ใกล้ที่สุด คืน null ถ้าไม่พบ */
	public static Candidate choose(String query, List<Candidate> candidates) {
		String wanted = query == null ? "" : query.trim();
		Candidate best = null;
		int bestRank = Integer.MAX_VALUE;
		for (Candidate candidate : candidates) {
			int rank = rank(wanted, candidate);
			if (rank < 0) continue;
			if (rank < bestRank || (rank == bestRank && candidate.distance() < best.distance())) {
				best = candidate;
				bestRank = rank;
			}
		}
		return best;
	}

	private static int rank(String wanted, Candidate candidate) {
		if (wanted.isEmpty()) return candidate.playerName() != null ? 0 : -1;
		if (wanted.equalsIgnoreCase(candidate.playerName())) return 0;
		if (wanted.equalsIgnoreCase(candidate.customName())) return 1;
		if (wanted.equalsIgnoreCase(candidate.typePath())) return 2;
		return -1;
	}
}
