package com.example.client.survival;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** เลือกทิศหนีโดยดูศัตรูทุกตัวพร้อมกัน (หนีจากตัวเดียวอาจวิ่งเข้าหาอีกตัว) */
public final class EscapePlanner {
	private static final int DIRECTIONS = 16;
	/** หนีห่างจุดยึด (คนที่กำลังตาม) ได้เท่านี้โดยไม่เสียคะแนน */
	private static final double LEASH = 16.0;
	private static final double LEASH_WEIGHT = 0.75;
	/** Creeper/Warden โดนครั้งเดียวตาย จึงหนักกว่าศัตรูทั่วไป */
	private static final double LETHAL_WEIGHT = 3.0;
	/** ตัวอันตรายถึงตายอยู่ใกล้กว่านี้ ให้เลิกสนใจจุดยึด เอาชีวิตรอดก่อน */
	private static final double LETHAL_NEAR = 9.0;

	private EscapePlanner() {
	}

	public record Point(double x, double z) {
	}

	/** คืนจุดหนีรอบตัวที่ระยะ distance เรียงจากจุดที่ห่างศัตรูตัวใกล้สุดมากที่สุด */
	public static List<Point> rankEscapePoints(Point origin, List<Point> threats, double distance) {
		return rankEscapePoints(origin, threats, distance, null);
	}

	/** @param anchor จุดที่ไม่อยากหนีห่างเกินไป (null = ไม่มี) ทำให้หนีวนรอบแทนการวิ่งตรงจนหลุดระยะ */
	public static List<Point> rankEscapePoints(Point origin, List<Point> threats, double distance, Point anchor) {
		return rankEscapePoints(origin, threats, List.of(), distance, anchor);
	}

	/**
	 * @param threats ศัตรูทุกตัว
	 * @param lethal เฉพาะตัวที่โดนแล้วตาย (อยู่ใน threats ด้วยก็ได้)
	 */
	public static List<Point> rankEscapePoints(Point origin, List<Point> threats, List<Point> lethal,
			double distance, Point anchor) {
		boolean lethalNear = lethal.stream()
				.anyMatch(threat -> Math.hypot(origin.x() - threat.x(), origin.z() - threat.z()) < LETHAL_NEAR);
		Point leash = lethalNear ? null : anchor;
		List<Point> points = new ArrayList<>(DIRECTIONS);
		for (int i = 0; i < DIRECTIONS; i++) {
			double angle = Math.PI * 2.0 * i / DIRECTIONS;
			points.add(new Point(origin.x() + Math.cos(angle) * distance, origin.z() + Math.sin(angle) * distance));
		}
		points.sort(Comparator.comparingDouble((Point point) -> score(origin, point, threats)
				+ (lethal.isEmpty() ? 0.0 : LETHAL_WEIGHT * score(origin, point, lethal))
				- leashPenalty(point, leash)).reversed());
		return points;
	}

	private static double leashPenalty(Point point, Point anchor) {
		if (anchor == null) return 0.0;
		return LEASH_WEIGHT * Math.max(0.0, Math.hypot(point.x() - anchor.x(), point.z() - anchor.z()) - LEASH);
	}

	/** ระยะจากเส้นทางหนี (จุดกลางทางและปลายทาง) ถึงศัตรูตัวที่ใกล้ที่สุด ยิ่งมากยิ่งดี */
	private static double score(Point origin, Point target, List<Point> threats) {
		Point middle = new Point((origin.x() + target.x()) / 2.0, (origin.z() + target.z()) / 2.0);
		double nearestAtEnd = Double.MAX_VALUE;
		double nearestOnWay = Double.MAX_VALUE;
		for (Point threat : threats) {
			nearestAtEnd = Math.min(nearestAtEnd, Math.hypot(target.x() - threat.x(), target.z() - threat.z()));
			nearestOnWay = Math.min(nearestOnWay, Math.hypot(middle.x() - threat.x(), middle.z() - threat.z()));
		}
		return nearestAtEnd + nearestOnWay;
	}
}
