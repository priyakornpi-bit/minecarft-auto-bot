package com.example.client.navigation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * A* สำหรับเดินทางไปหาเป้าหมายในภูมิประเทศจริง: เดิน ขึ้น/ลง ว่ายน้ำ เปิดประตู ขุด ต่อสะพาน และต่อเสา
 * ถ้าไปไม่ถึงในจำนวนโหนดที่กำหนด จะคืนเส้นทางบางส่วนไปยังจุดที่ใกล้เป้าหมายที่สุด (เดินต่อแล้วค่อยหาใหม่)
 * (GridPathfinder ยังใช้กับงานระยะสั้นที่ห้ามแก้ไขบล็อก)
 */
public final class TravelPathfinder {
	/** ต้นทุนคูณ 10: เดิน 1 บล็อก = 10 */
	private static final int WALK = 10;
	private static final int UP = 20;
	private static final int DROP_PER_BLOCK = 5;
	private static final int SWIM = 25;
	private static final int DOOR = 15;
	private static final int PLACE = 60;
	private static final int PILLAR = 80;
	/** เป้าหมายอยู่ต่ำกว่าเกินเท่านี้ ห้ามต่อสะพานออกไป (จะไปค้างกลางอากาศเหนือเป้าหมายโดยลงไม่ได้) */
	private static final int NO_BRIDGE_ABOVE = 8;
	/** น้ำหนัก heuristic คูณ 10: 12 = 1.2 เท่า ค้นเส้นทางที่ถูกและยังเร็วพอ */
	public static final int NORMAL_WEIGHT = 12;
	/** ใช้ตอนวนติดอยู่ที่เดิม: มุ่งเข้าหาเป้าหมายแม้ต้องขุดหรือต่อบล็อก */
	public static final int GREEDY_WEIGHT = 60;
	/** ตกได้ไม่เกินนี้โดยไม่เสียเลือด */
	private static final int SAFE_DROP = 3;

	/** ข้อมูลภูมิประเทศที่ตัวหาเส้นทางต้องรู้ */
	public interface Terrain {
		/** ไม่มีอะไรกีดขวาง ไม่ใช่ของเหลว และไม่ทำให้บาดเจ็บ */
		boolean isPassable(BlockPos position);

		boolean isWater(BlockPos position);

		/** ยอมให้หัวจมน้ำที่ช่องนี้ได้ (ต้องมีทางกลับขึ้นไปหายใจ) */
		default boolean canSubmerge(BlockPos position) {
			return true;
		}

		/** ยืนบนด้านบนของบล็อกนี้ได้ */
		boolean isFloor(BlockPos position);

		/** ประตู/ประตูรั้วที่ปิดอยู่และเปิดด้วยมือได้ */
		default boolean isClosedDoor(BlockPos position) {
			return false;
		}

		/** ต้นทุนการขุดบล็อกนี้ ค่าติดลบ = ห้ามขุด */
		default int breakCost(BlockPos position) {
			return -1;
		}

		/** วางบล็อกลงช่องนี้ได้ */
		default boolean canPlaceAt(BlockPos position) {
			return false;
		}

		/** ยืนตรงนี้แล้วเป็นอันตราย (ลาวาข้างตัว มอนสเตอร์ระเบิด ฯลฯ) */
		default boolean isDanger(BlockPos feet) {
			return false;
		}
	}

	public enum Move { START, WALK, UP, DOWN, SWIM, BRIDGE, PILLAR }

	/**
	 * @param feet ตำแหน่งเท้าหลังทำก้าวนี้เสร็จ
	 * @param breaks บล็อกที่ต้องขุดก่อน (เรียงจากบนลงล่าง)
	 * @param door ประตูที่ต้องเปิด (null = ไม่มี)
	 * @param place ตำแหน่งที่ต้องวางบล็อกรองเท้า (null = ไม่ต้องวาง)
	 */
	public record Step(BlockPos feet, Move move, List<BlockPos> breaks, BlockPos door, BlockPos place) {
	}

	/** @param complete false = ไปได้แค่บางส่วน */
	public record Route(List<Step> steps, boolean complete) {
		public static final Route NONE = new Route(List.of(), false);
	}

	private record Node(Step step, Node parent, int cost, int blocksUsed, int total) {
	}

	/**
	 * @param range ถือว่าถึงเมื่ออยู่ห่าง target ไม่เกินค่านี้
	 * @param blocks จำนวนบล็อกที่มีให้วาง
	 */
	public Route find(BlockPos start, BlockPos target, double range, int blocks, Terrain terrain, int maxNodes) {
		return find(start, target, range, blocks, terrain, maxNodes, NORMAL_WEIGHT);
	}

	/** @param weight น้ำหนัก heuristic คูณ 10 ยิ่งมากยิ่งพุ่งหาเป้าหมายโดยไม่สนต้นทุน */
	public Route find(BlockPos start, BlockPos target, double range, int blocks, Terrain terrain, int maxNodes,
			int weight) {
		PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> a.total() != b.total()
				? Integer.compare(a.total(), b.total()) : Integer.compare(b.cost(), a.cost()));
		Map<BlockPos, Integer> best = new HashMap<>();
		Set<BlockPos> closed = new HashSet<>();
		Node first = new Node(new Step(start.immutable(), Move.START, List.of(), null, null), null, 0, 0,
				heuristic(start, target));
		open.add(first);
		best.put(first.step().feet(), 0);
		Node closest = first;
		int closestScore = heuristic(start, target);
		List<Node> next = new ArrayList<>();

		for (int visited = 0; !open.isEmpty() && visited < maxNodes; visited++) {
			Node current = open.remove();
			BlockPos feet = current.step().feet();
			if (!closed.add(feet)) continue;
			if (feet.distSqr(target) <= range * range) return new Route(reconstruct(current), true);
			int score = heuristic(feet, target);
			if (score < closestScore) {
				closest = current;
				closestScore = score;
			}
			next.clear();
			expand(current, blocks, feet.getY() - target.getY() > NO_BRIDGE_ABOVE ? 0 : blocks, terrain, next);
			for (Node node : next) {
				BlockPos to = node.step().feet();
				if (closed.contains(to) || node.cost() >= best.getOrDefault(to, Integer.MAX_VALUE)) continue;
				best.put(to, node.cost());
				open.add(new Node(node.step(), node.parent(), node.cost(), node.blocksUsed(),
						node.cost() + heuristic(to, target) * weight / 10));
			}
		}
		return closest == first ? Route.NONE : new Route(reconstruct(closest), false);
	}

	private static void expand(Node node, int blocks, int bridgeBlocks, Terrain terrain, List<Node> out) {
		BlockPos here = node.step().feet();
		boolean swimming = terrain.isWater(here);
		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos ahead = here.relative(side);
			level(node, bridgeBlocks, terrain, ahead, out);
			climb(node, terrain, here, ahead, out);
			descend(node, terrain, ahead, out);
		}
		if (swimming) {
			if (terrain.isWater(here.above())) {
				add(node, out, here.above(), Move.SWIM, SWIM, List.of(), null, null, terrain);
			}
			// ดำลงเฉพาะจุดที่ยังกลับขึ้นไปหายใจได้
			if (terrain.isWater(here.below()) && terrain.canSubmerge(here.below())) {
				add(node, out, here.below(), Move.SWIM, SWIM, List.of(), null, null, terrain);
			}
		} else if (node.blocksUsed() < blocks && terrain.canPlaceAt(here)) {
			// ต่อเสา: กระโดดแล้ววางบล็อกใต้เท้า
			List<BlockPos> breaks = new ArrayList<>();
			int clear = enter(terrain, here.above(2), breaks);
			if (clear >= 0) add(node, out, here.above(), Move.PILLAR, PILLAR + clear, breaks, null, here, terrain);
		}
	}

	/** เดินระดับเดียวกัน ว่ายน้ำ หรือต่อสะพาน */
	private static void level(Node node, int blocks, Terrain terrain, BlockPos ahead, List<Node> out) {
		if (terrain.isWater(ahead)) {
			List<BlockPos> breaks = new ArrayList<>();
			if (terrain.isWater(ahead.above())) {
				if (terrain.canSubmerge(ahead)) add(node, out, ahead, Move.SWIM, SWIM, breaks, null, null, terrain);
			} else {
				int head = enter(terrain, ahead.above(), breaks);
				if (head >= 0) add(node, out, ahead, Move.SWIM, SWIM + head, breaks, null, null, terrain);
			}
			return;
		}
		List<BlockPos> breaks = new ArrayList<>();
		BlockPos door = null;
		int cost;
		if (terrain.isClosedDoor(ahead)) {
			door = ahead;
			cost = DOOR;
		} else {
			int head = enter(terrain, ahead.above(), breaks);
			int body = enter(terrain, ahead, breaks);
			if (head < 0 || body < 0) return;
			cost = head + body;
		}
		if (terrain.isFloor(ahead.below())) {
			add(node, out, ahead, Move.WALK, WALK + cost, breaks, door, null, terrain);
		} else if (door == null && node.blocksUsed() < blocks && terrain.canPlaceAt(ahead.below())
				&& !terrain.isWater(ahead.below()) && !terrain.isWater(node.step().feet())) {
			add(node, out, ahead, Move.BRIDGE, WALK + PLACE + cost, breaks, null, ahead.below(), terrain);
		}
	}

	/** กระโดดขึ้น 1 บล็อก (รวมการปีนจากน้ำขึ้นฝั่ง และการขุดเป็นบันไดขึ้น) */
	private static void climb(Node node, Terrain terrain, BlockPos here, BlockPos ahead, List<Node> out) {
		if (!terrain.isFloor(ahead)) return;
		List<BlockPos> breaks = new ArrayList<>();
		int ownHead = terrain.isWater(here.above(2)) ? 0 : enter(terrain, here.above(2), breaks);
		int head = enter(terrain, ahead.above(2), breaks);
		int body = enter(terrain, ahead.above(), breaks);
		if (ownHead < 0 || head < 0 || body < 0) return;
		add(node, out, ahead.above(), Move.UP, UP + ownHead + head + body, breaks, null, null, terrain);
	}

	/** ก้าวลง 1-3 บล็อก หรือกระโดดลงน้ำ หรือขุดเป็นบันไดลง */
	private static void descend(Node node, Terrain terrain, BlockPos ahead, List<Node> out) {
		List<BlockPos> breaks = new ArrayList<>();
		int head = enter(terrain, ahead.above(), breaks);
		int body = enter(terrain, ahead, breaks);
		if (head < 0 || body < 0) return;
		for (int depth = 1; depth <= SAFE_DROP; depth++) {
			BlockPos feet = ahead.below(depth);
			if (terrain.isWater(feet)) {
				add(node, out, feet, Move.DOWN, WALK + depth * DROP_PER_BLOCK + head + body, breaks, null, null,
						terrain);
				return;
			}
			if (!terrain.isPassable(feet)) {
				// ขุดบันไดลงได้ทีละ 1 ชั้น โดยพื้นใต้บล็อกที่ขุดต้องแน่น
				if (depth != 1 || !terrain.isFloor(feet.below())) return;
				List<BlockPos> stair = new ArrayList<>(breaks);
				int dig = enter(terrain, feet, stair);
				if (dig >= 0) {
					add(node, out, feet, Move.DOWN, WALK + DROP_PER_BLOCK + head + body + dig, stair, null, null,
							terrain);
				}
				return;
			}
			if (terrain.isFloor(feet.below())) {
				add(node, out, feet, Move.DOWN, WALK + depth * DROP_PER_BLOCK + head + body, breaks, null, null,
						terrain);
				return;
			}
		}
	}

	/** ต้นทุนการทำให้ช่องนี้เดินผ่านได้ (เติมรายการที่ต้องขุด) ค่าติดลบ = ผ่านไม่ได้ */
	private static int enter(Terrain terrain, BlockPos position, List<BlockPos> breaks) {
		if (terrain.isPassable(position)) return 0;
		int cost = terrain.breakCost(position);
		if (cost >= 0) breaks.add(position.immutable());
		return cost;
	}

	private static void add(Node parent, List<Node> out, BlockPos feet, Move move, int cost,
			List<BlockPos> breaks, BlockPos door, BlockPos place, Terrain terrain) {
		if (terrain.isDanger(feet)) return;
		BlockPos to = feet.immutable();
		int total = parent.cost() + cost;
		out.add(new Node(new Step(to, move, List.copyOf(breaks), door == null ? null : door.immutable(),
				place == null ? null : place.immutable()), parent, total,
				parent.blocksUsed() + (place == null ? 0 : 1), total));
	}

	private static int heuristic(BlockPos from, BlockPos target) {
		int flat = Math.abs(from.getX() - target.getX()) + Math.abs(from.getZ() - target.getZ());
		int rise = target.getY() - from.getY();
		// ขึ้นที่สูงแพงกว่าเดินราบ ถ้าประเมินต่ำไป A* จะกวาดพื้นราบเป็นวงกว้างก่อนยอมต่อบล็อกขึ้นไป
		// ขาลงก็ต้องใช้ทั้งทางราบและทางลง ถ้าให้น้ำหนักน้อย จุดที่ลอยอยู่เหนือเป้าหมายจะดูเหมือนใกล้ถึง
		return flat * WALK + Math.max(0, rise) * UP + Math.max(0, -rise) * WALK;
	}

	private static List<Step> reconstruct(Node node) {
		ArrayDeque<Step> steps = new ArrayDeque<>();
		for (Node current = node; current != null; current = current.parent()) steps.addFirst(current.step());
		return List.copyOf(steps);
	}
}
