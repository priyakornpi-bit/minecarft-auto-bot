package com.example.client.survival;

/**
 * ตัดสินใจเรื่องเอาตัวรอดแบบกฎตายตัว (ไม่ผ่าน RL เพราะการสุ่มลองผิดลองถูกตอนเลือดน้อยแปลว่าตาย)
 * ลำดับ: ถอย/หลบ → กิน → สู้ → พักฟื้นเลือด → ทำงานตามคำสั่ง
 */
public final class SurvivalPolicy {
	/** เลือดไม่เกินค่านี้ (มีอาวุธ) ให้เลิกสู้ */
	public static final float RETREAT_HEALTH_ARMED = 12.0F;
	/** ไม่มีอาวุธฆ่าช้า โดนตีนานกว่า จึงต้องถอยเร็วกว่า */
	public static final float RETREAT_HEALTH_UNARMED = 14.0F;
	/** ฟื้นถึงค่านี้แล้วจึงกลับไปทำงาน */
	public static final float RECOVERED_HEALTH = 17.0F;
	/** ศัตรูอยู่ไกลกว่านี้จึงมีเวลากินอาหาร */
	public static final double SAFE_EATING_DISTANCE = 8.0;
	/** เกมฟื้นเลือดให้เมื่อหลอดอาหารถึง 18 */
	private static final int REGEN_FOOD = 18;

	private boolean recovering;

	public enum Response { WORK, REST, EAT, FIGHT, RETREAT }

	/**
	 * @param hostiles ศัตรูที่อยู่ในระยะอันตราย
	 * @param closeHostiles ศัตรูที่อยู่ประชิด (ไม่เกิน 6 บล็อก)
	 * @param nearestDistance ระยะถึงศัตรูตัวใกล้สุด (ไม่มีศัตรู = ค่าใหญ่ๆ)
	 * @param mustAvoid มี Creeper/Warden ที่ห้ามเข้าไปสู้
	 */
	public record Situation(float health, int food, boolean hasFood, int hostiles, int closeHostiles,
			double nearestDistance, boolean mustAvoid, boolean armed) {
	}

	public Response decide(Situation now) {
		float retreatAt = now.armed() ? RETREAT_HEALTH_ARMED : RETREAT_HEALTH_UNARMED;
		if (now.health() <= retreatAt) recovering = true;
		if (now.health() >= RECOVERED_HEALTH) recovering = false;

		boolean threatened = now.hostiles() > 0;
		boolean hungry = now.hasFood() && (now.food() <= 14 || (now.health() < 20.0F && now.food() < REGEN_FOOD));
		if (threatened) {
			boolean outnumbered = now.closeHostiles() >= (now.armed() ? 3 : 2);
			boolean retreat = now.mustAvoid() || recovering || outnumbered;
			if (hungry && now.nearestDistance() > SAFE_EATING_DISTANCE && !now.mustAvoid()) return Response.EAT;
			return retreat ? Response.RETREAT : Response.FIGHT;
		}
		if (hungry) return Response.EAT;
		// พักรอเลือดเด้งเฉพาะเมื่อเลือดเด้งได้จริง ไม่งั้นจะยืนรอตลอดไปและไม่ได้ออกไปหาอาหาร
		if (recovering && now.food() >= REGEN_FOOD) return Response.REST;
		return Response.WORK;
	}

	public boolean isRecovering() {
		return recovering;
	}

	public void reset() {
		recovering = false;
	}
}
