package com.example.client.survival;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

/**
 * ด่านสุดท้ายหลังพฤติกรรมทุกแบบกดปุ่มแล้ว: ถ้าปุ่มที่กดอยู่จะพาตกหน้าผาหรือลงลาวา
 * ให้ปล่อยปุ่มเดินและย่อตัว (ย่อตัว = เกมไม่ยอมให้เดินตกขอบ)
 */
public final class LedgeGuard {
	private static final double[] LOOK_AHEAD = {0.5, 1.1};
	private static boolean sneaking;

	private LedgeGuard() {
	}

	public static void apply(Minecraft client) {
		var player = client.player;
		var options = client.options;
		boolean forward = options.keyUp.isDown();
		boolean backward = options.keyDown.isDown();
		boolean danger = false;
		if (player != null && client.level != null && player.onGround() && !player.isInWater() && (forward || backward)) {
			double yaw = Math.toRadians(player.getYRot() + (forward ? 0.0 : 180.0));
			for (double distance : LOOK_AHEAD) {
				BlockPos ahead = BlockPos.containing(player.getX() - Math.sin(yaw) * distance,
						player.getY() + 0.01, player.getZ() + Math.cos(yaw) * distance);
				if (Hazards.isDeadlyStep(client.level, ahead)) {
					danger = true;
					break;
				}
			}
		}
		if (danger) {
			options.keyUp.setDown(false);
			options.keyDown.setDown(false);
			options.keySprint.setDown(false);
			options.keyJump.setDown(false);
			options.keyShift.setDown(true);
			sneaking = true;
		} else if (sneaking) {
			release(client);
		}
	}

	public static void release(Minecraft client) {
		if (sneaking) client.options.keyShift.setDown(false);
		sneaking = false;
	}
}
