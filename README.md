# Minecraft Auto Bot

Fabric client mod for singleplayer automation experiments.

## Controls

-  toggles automatic mode. The player gathers nearby logs, defends against nearby hostile mobs, then scans nearby blocks for ore.
-  immediately disables automation and releases the movement and attack controls.

Automatic mode only runs in a local singleplayer world. When a run ends, a report is appended to `run/auto-bot-report.txt` with duration, log and ore item gains, defeated hostile mobs, and the stop reason. The ore scan checks a small area around the player and mines the nearest exposed ore block. This is an early example, so it does not manage tools or inventory.

## คำสั่งเดินตาม

กด `,` เพื่อเปิดบอท แล้วใช้คำสั่ง:

| คำสั่ง | ผล |
|---|---|
| `/autobot follow` | ตามผู้เล่นคนอื่นที่ใกล้ที่สุด (เช่น เพื่อนที่เข้ามาผ่าน Open to LAN) |
| `/autobot follow <ชื่อ>` | ตามผู้เล่นชื่อนั้น หรือม็อบที่ตั้งชื่อด้วย name tag หรือชนิดม็อบ เช่น `villager` |
| `/autobot follow build on` / `off` | ยอมให้/ห้ามขุดและวางบล็อกระหว่างเดินทาง (ค่าเริ่มต้น on) |
| `/autobot follow stop` | เลิกตาม กลับไปทำงานเดิม |

### การเดินทาง
- เดิน ขึ้น/ลงขั้น (ลงได้ไม่เกิน 3 บล็อก) ว่ายน้ำข้าม และเปิดประตูไม้/ประตูรั้ว
- เมื่อไม่มีทางเดิน จะขุด ต่อสะพาน หรือต่อเสา ต้องมีดิน/หินในกระเป๋าจึงวางบล็อกได้ ขุดหินเร็วขึ้นถ้ามี pickaxe
- ขุดเฉพาะบล็อกธรรมชาติ (ดิน หิน ทราย ใบไม้ แร่ ฯลฯ และ cobblestone) ไม่ขุดแผ่นไม้ กระจก หรือบล็อกเก็บของ บล็อกธรรมชาติที่อยู่ภายใน 3 บล็อกจากของที่คนทำ (ไม้แปรรูป ประตู กระจก คบไฟ หีบ เตียง ฯลฯ) ก็ไม่ขุด แต่สิ่งก่อสร้างที่เป็นดินหรือหินล้วนบอทแยกจากภูมิประเทศไม่ได้ ให้ใช้ `build off`
- ตอนเดินตาม ถ้า pickaxe เหลือใช้ไม่เกิน 15 ครั้งและในกระเป๋ามีวัสดุ (หิน/เหล็ก/เพชร พร้อมไม้) บอทคราฟต์อันใหม่เอง (เฉพาะเมื่อเคยมี pickaxe อยู่แล้ว)
- เมื่อมีลาวาไหลเข้ามาใกล้ตอนอยู่ข้างคนที่ตาม บอทถอยไปจุดปลอดภัยและรอห่างออกมาจนกว่าจะพ้นลาวา
- พื้นที่ที่มอนสเตอร์หนาแน่น ให้ใส่เกราะและโล่ให้บอท ตอนทดสอบแบบไม่มีเกราะในป่าทึบบอทตาย 2 ใน 4 รอบ แบบมีเกราะเหล็กและโล่ไม่ตายใน 4 รอบ
- เป้าหมายหลุดระยะมองเห็น บอทถามตำแหน่งจากเซิร์ฟเวอร์ในเครื่องแล้วเดินไปหา (ผู้เล่นหาได้ทุกระยะ ม็อบหาได้เฉพาะในพื้นที่ที่โหลดอยู่)
- เป้าหมายข้ามมิติ บอทเดินเข้าพอร์ทัลใกล้จุดที่เห็นเขาล่าสุด
- บนภูเขาสูง การขุดบันไดขึ้นใช้เวลาหลายนาที พก pickaxe สำรองและดินให้พอ เมื่อ pickaxe พังบอทจะเลี่ยงการขุดหิน
- ดำน้ำตามได้ลึกสุด 16 บล็อก เฉพาะจุดที่ว่ายขึ้นตรงๆ ถึงอากาศได้ เมื่ออากาศเหลือน้อยจะขึ้นไปหายใจเองแล้วดำลงใหม่ ไม่ตามเข้าอุโมงค์ใต้น้ำหรือใต้เพดาน
- ไม่ขุดบล็อกที่ติดน้ำหรือลาวา ถ้ำใต้ทะเลที่ต้องขุดทะลุพื้นทะเลจึงไปไม่ถึง

### งานระหว่างตาม
เมื่อบอทเดินมาถึงตัวแล้วและเป้าหมายหยุดอยู่กับที่ 5 วินาที บอทจะหาอาหารเมื่อใกล้หมด ขุดแร่ตามคำสั่ง `/autobot ore` และตัดไม้ตาม `/autobot wood <จำนวน>` (ตั้ง 0 เพื่อปิด) โดยตัดเฉพาะต้นไม้ที่มีใบเกิดเอง ไม่ตัดเสาหรือบ้านไม้ โดยอยู่ในระยะ 16 บล็อกจากเป้าหมาย ถ้าเป้าหมายขยับเกิน 4 บล็อกจะทิ้งงานแล้วตาม

บอททำงานเฉพาะโลกที่เครื่องนี้เป็นเจ้าของ (Singleplayer หรือเปิด LAN เอง) ใช้กับเซิร์ฟเวอร์ของคนอื่นไม่ได้

## ระบบเอาตัวรอด

ทำงานก่อนคำสั่งทุกอย่าง และตัดสินใจด้วยกฎตายตัว (RL เลือกเฉพาะงานตอนปลอดภัย):

- สู้ด้วยดาบหรือขวานที่ดีที่สุด ถอยห่างระหว่างรออาวุธฟื้นแรง และสวมเกราะที่มีในกระเป๋าเอง
- ไม่มีอาวุธแต่มีไม้หรือหินพอ จะคราฟต์ดาบเองตอนปลอดภัย
- มือซ้าย: ถือโล่ (ยกตอนโดนง้างธนู ตอนรอดาบฟื้นแรง และตอน Creeper ใกล้ระเบิด) เปลี่ยนเป็น totem เมื่อเลือดไม่เกิน 10
- Creeper ตัวเดียว: ถ้ามีอาวุธและเลือด 16 ขึ้นไป จะวิ่งตีแล้วถอยจนฆ่าได้ นอกนั้นหนี ส่วน Warden หนีอย่างเดียว
- ไม่โจมตี Enderman/Zombified Piglin ที่ยังไม่โกรธ
- เมื่อโดนหลายตัว บอทจะวิ่งตรงออกไป อาจไกลหลายร้อยบล็อก แล้วค่อยเดินกลับมาหาคนที่ตาม
- เลือดเหลือน้อย (12 ถ้ามีอาวุธ, 14 ถ้าไม่มี): ก่อกำแพงและหลังคารอบตัว (วาง 1 ก้อนทุก 3 tick) กินอาหาร รอเลือดถึง 17 และไม่มี Creeper หรือฝูงมอนสเตอร์ติดที่หลบ จึงออกมา
- ขุดดินสำรองไว้ 12 ก้อนสำหรับก่อที่หลบ
- ไม่เดินตกที่สูงเกิน 3 บล็อก ไม่เดินเข้าลาวา ไฟ แมกมา หรือกระบองเพชร
- ปุ่ม `.` หยุดฉุกเฉินได้แม้บอทเปิดกระเป๋า โต๊ะคราฟต์ หรือเตาอยู่

บอทยังตายได้ เช่น ไม่มีเกราะและอาวุธแล้วโดนรุมตอนกลางคืน หรือกระเป๋าไม่มีอาหารและบล็อก ให้พกอาวุธ อาหาร และดินไว้เสมอ

### ทดสอบในเกม

```bash
./gradlew runClientGameTest
```

เปิดหน้าต่างเกมและรันฉากทดสอบใน `src/gametest/` อัตโนมัติ ใช้โลกชั่วคราวใน `build/` ไม่แตะโลกใน `run/saves`

อย่าปิดหน้าต่างเกมระหว่างรัน ถ้าปิดกลางคัน Gradle อาจรายงาน `BUILD SUCCESSFUL` ทั้งที่รันไม่ครบ ให้นับบรรทัด `RESULT` ใน log

| ตัวแปร | ผล |
|---|---|
| `AUTOBOT_SCENARIO=mixed_night,creeper` | รันเฉพาะฉากที่ระบุ |
| `AUTOBOT_REPEAT=6` | รันฉากที่เลือกซ้ำเพิ่มอีก 6 รอบ |
| `AUTOBOT_SCENARIO=natural_terrain` | เดินตามบนโลกที่เกมสร้างเอง (เนิน น้ำ ป่า ถ้ำ) |
| `AUTOBOT_SEED=12345` | เปลี่ยน seed ของโลกในฉาก `natural_terrain` |
| `AUTOBOT_SOUND=1` | เปิดเสียงเกมระหว่างทดสอบ (ปกติชุดทดสอบปิดเสียง) |

## Reinforcement learning scaffold

The client RL package provides a tabular Q-learning core for mapping commands and observations to high-level actions. It includes discretized health, food, saturation, nearby-hostile and command-context state; epsilon-greedy action selection; transition updates; configurable reward weights; and Q-table persistence. The default reward is `+0.05` for each sampled alive step, `+0.20` when food is at least 18, another `+0.10` when saturation is at least 6, `-0.50` for food at most 6 or health at most 6, `-100` on death, and `+5` when a command completes.

The existing automation is still heuristic. To train and control it with RL, connect the selected `RlAction` to the matching controller behavior in `TemplateModClient.onClientTick`, and call `RlEpisode.addReward(...)` once per decision interval. Start by loading `run/auto-bot-q-table.tsv`, then save the agent when an episode ends. `RlEpisode` performs the Q update between consecutive decisions; use `finish(...)` for terminal outcomes such as death or a completed run. Sample rewards at the same cadence as decisions rather than every game tick.

```java
QLearningAgent agent = new QLearningAgent();
Path qTable = Path.of("run", "auto-bot-q-table.tsv");
agent.load(qTable);
RlEpisode episode = new RlEpisode(agent);
RewardCalculator rewards = new RewardCalculator(RewardConfig.defaults());

RlState state = RlState.observe(command, player, hostileNearby, "wood-gathering");
RlAction action = episode.chooseAction(state, List.of(RlAction.GATHER, RlAction.EAT, RlAction.FLEE));
// Execute the selected action, then add one reward sample per decision interval.
episode.addReward(rewards.score(player.isAlive(), player.getHealth(),
    player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel(), commandCompleted));
// At episode end:
episode.finish(terminalReward);
agent.save(qTable);
```

The main extension points are in `src/client/java/com/example/client/rl`: add command goals in `RlCommand`, add controller actions in `RlAction`, adjust discretization in `RlState`, and tune reward weights in `RewardConfig`.

## Setup

For setup instructions, please see the [Fabric Documentation page](https://docs.fabricmc.net/develop/getting-started/creating-a-project#setting-up) related to the IDE that you are using.

## Running and reporting

ใช้สคริปต์จากโฟลเดอร์โปรเจกต์เพื่อ compile, รัน unit tests และสร้าง mod artifact ตามลำดับ:

```bash
./run_bot.sh
```

สคริปต์ต้องใช้ Java 25 และจะสร้าง/อัปเดตไฟล์ดังนี้:

- `run/automation-report.md` — รายงานสรุปสถานะล่าสุดของทุกขั้นตอน
- `run/automation-run.log` — log เต็มจาก Gradle และ test
- `build/libs/` — Fabric mod artifact เมื่อ build สำเร็จ
- `run/auto-bot-report.txt` — รายงานการทำงานจริงที่เขียนโดยตัว mod ในเกม (ไม่ถูกเขียนทับโดยสคริปต์)

สคริปต์คืนค่า exit code `0` เมื่อทุกขั้นตอนผ่าน และคืนค่าอื่นเมื่อมี compile, test หรือ build ล้มเหลว เหมาะสำหรับใช้ใน CI และการตรวจสอบก่อนเปิดเกม

## License

This template is available under the CC0 license. Feel free to learn from it and incorporate it in your own projects.
