# App 对 `AI/auto_status.txt` 的展示约定

写入方协议在 [Kin-Daemon](https://github.com/kktwo2923-creator/Kin-Daemon) 的 `STATUS_PROTOCOL.md`（本仓库不改守护）。本文件只约束 **Kin App 怎么读、怎么显示**。`cpu_max_little` / `cpu_max_big` 的单位是 **MHz**，不是 kHz。

守护 `writeFsmStatus` 落盘前已经把簇上限从 kHz 换成 MHz（`caps / 1000`）。App 若再除以 1000，约 2467 会显示成约 2MHz。

| Key | 单位 | App 展示 |
| --- | --- | --- |
| `cpu_max_little` / `cpu_max_big` | MHz | 整数直接写成 `MHz`，禁止再 `/1000` |
| `temp` | ℃ | 决策结温 |
| `batt` | % | 电量 |
| `cur_ma` | mA | 充/放电电流 |
| `timestamp` | Unix 秒 | `ageS = now - timestamp` |

## 何时出数字

实时指标里的电量、电流、温度，以及状态卡上的频率上限，要同时满足才显示数字：

- `/sdcard/Android/Kin/mode.txt` 为 `auto`。这一轮没读到模式（未知）时不据此隐藏；读到了且不是 `auto` 则隐藏。
- `fsm` 非空，且不是 `INACTIVE`（忽略大小写）。
- 守护进程仍在运行。确认未运行时不展示数字。

`ageS > 10` 时这些数字仍然显示，但灰显，并标「已过期」。`ageS == 10` 不算过期。没有 `timestamp`（`ageS < 0`）时不算过期。

同一份快照里的 GPU 占用、CPU 占用、系统负载、屏幕跟随电量 / 电流 / 温度一起隐藏或灰显。AI 学习（省电倾向、作息）不属于这组实时数字。
