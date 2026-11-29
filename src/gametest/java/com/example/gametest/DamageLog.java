package com.example.gametest;

import java.util.UUID;

import org.slf4j.Logger;

import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.world.entity.monster.Enemy;

/** บันทึกสาเหตุและสภาพรอบตัวทุกครั้งที่เลือดบอทลด จะได้ไม่ต้องเดาจาก log ว่าเจ็บเพราะอะไร */
final class DamageLog {
	private float last = 20;

	void check(Logger logger, TestSingleplayerContext world, UUID botId, String scenario) {
		String line = world.getServer().computeOnServer(server -> {
			var player = server.getPlayerList().getPlayer(botId);
			if (player == null) return null;
			float health = player.getHealth();
			float before = last;
			last = health;
			if (health >= before) return null;
			var source = player.getLastDamageSource();
			var feet = player.blockPosition();
			var level = player.level();
			var near = level.getEntities(player, player.getBoundingBox().inflate(8.0), e -> e instanceof Enemy)
					.stream().map(e -> e.getType().toShortString() + "@" + (int) e.distanceTo(player)).toList();
			return String.format("hp %.1f -> %.1f source=%s pos=%s feet=%s below=%s fire=%d enemies=%s", before, health,
					source == null ? "?" : source.getMsgId(), feet.toShortString(), level.getBlockState(feet).getBlock(),
					level.getBlockState(feet.below()).getBlock(), player.getRemainingFireTicks(), near);
		});
		if (line != null) logger.info("DAMAGE {} {}", scenario, line);
	}
}
