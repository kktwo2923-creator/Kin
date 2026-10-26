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

频率上限、FSM 六状态、GPU 占用、CPU 占用、系统负载、屏幕，要同时满足才显示数字：

- `/sdcard/Android/Kin/mode.txt` 为 `auto`。这一轮没读到模式（未知）时不据此隐藏；读到了且不是 `auto` 则隐藏。
- `fsm` 非空，且不是 `INACTIVE`（忽略大小写）。
- 守护进程仍在运行。确认未运行时不展示这些调频数值。

仍在 `auto` 且 `ageS > 10` 时，这些数字仍然显示，但灰显，并标「已过期」。`ageS == 10` 不算过期。没有 `timestamp`（`ageS < 0`）时不算过期。

非 `auto`、FSM 未激活或守护未运行时，上面的 FSM 数值隐藏。电量、电流、温度三行保留，只采用当前这一帧：

- 帧未过期且值 ≥ 0：显示数值。
- 值 < 0（含 `-1`）：显示「—」。
- 帧已过期（`ageS > 10`）：三行显示「—」。不用离开 auto 后停更快照里的旧正数；当前帧里的新正数照常显示。

AI 学习（省电倾向、作息）不属于这组实时数字。

## 非 auto 的前台行

对照 Kin-Daemon PR #3 的 `writeManualForeground`。`mode.txt` 不是 `auto` 时，FSM 数值仍然隐藏。状态卡在档位名下面加一行：

- `policy_reason=fengchi_takeover`：`前台：<应用标签> · 风驰游戏（系统接管）`
- `policy_reason=profile` 且 `profile` 非空：`前台：<应用标签> · <画像名>`（已知 key 用界面上的中文名，未知 key 原文）
- `policy_reason=global`，或 `profile` 为空：`前台：<应用标签> · 跟随全局`

包名空着时标签写成「—」。应用标签来自本机 PackageManager，解析失败则退回包名。

手动帧字段（缺任何一个都不崩）：

| Key | 含义 |
| --- | --- |
| `fsm` | 固定 `INACTIVE`。不展示 FSM 数字 |
| `mode` | 基础档。与 `resolved` 是同一个 token |
| `resolved` | 与 `mode` 相同。auto 实时帧仍可能是 `fsm`，不当成情景模式 |
| `fg_pkg` | 前台包名。非 auto 帧只有这个键，不读 `foreground_package` |
| `profile` | 画像 key。空串表示跟随全局 |
| `policy_reason` | `fengchi_takeover` / `profile` / `global` |
| `oiface` | `0` / `1`。缺字段或不是整数时当作没有 |
| `batt` / `cur_ma` / `temp` | 非 auto 仍保留这三行。当前未过期帧：≥0 显示数值，<0（含 `-1`）显示「—」。过期帧显示「—」 |

## 负数

实时指标和状态数值小于 0（含哨兵 `-1`）显示「—」，不显示负号数字。`0` 仍是有效读数。非 auto 时电量、电流、温度只用当前未过期帧：值 ≥ 0 显示数值，< 0（含 `-1`）显示「—」。过期帧里的旧正数不画出。FSM 数值在非 auto 时仍然隐藏。
