# 智能版 · App 内领取卡密接口契约（前端先行的约定）

App 端已实现（`com.ktwo.cts.license.FreeClaim` + `ProUnlockScreen`），服务端待实现。
目标是让「智能模式 → 领取卡密」不再跳转浏览器：点一下按钮，服务端按设备发卡并记账，
App 拿到卡密后立即激活本机，同时在页面上显示「今日在线人数」。

所有接口均为 `POST`/`GET` + JSON，请求头带 `X-API-Key`（与 `/api/verify` 同一个客户端密钥），
服务端返回统一信封：

```json
{ "success": true, "data": { }, "message": "" }
{ "success": false, "message": "人类可读的错误原因" }
```

人数相关字段允许是数字或数字字符串；App 侧同时兼容 `data` 包裹与顶层平铺。

---

## 1. 登记在线 / 今日在线人数

### `POST /api/free/presence`

App 进入智能版解锁页时调用一次，用于把设备记为「今日在线」，并取回人数。

请求：

```json
{
  "device_id": "ro.serialno",
  "device_info": "OnePlus PLK110",
  "app_version": "2.2.6",
  "app_version_code": 20206,
  "source": "smart_unlock"
}
```

响应：

```json
{
  "success": true,
  "data": {
    "today_online": 1286,
    "online_now": 143,
    "date": "2026-12-01"
  }
}
```

- `today_online`：当日去重设备数（必填）。
- `online_now`：最近 N 分钟（建议 5 分钟）内有心跳/请求的去重设备数（可选）。
- 同设备建议做 60s 节流：重复 presence 只刷新 `last_seen`，不重复计数。

### `GET /api/free/online`

只读人数，供页面每 60s 刷新，不写在线记录。

```json
{ "success": true, "data": { "today_online": 1286, "online_now": 143 } }
```

建议服务端缓存 30–60s，避免每次刷新都扫全表。

---

## 2. 领取卡密

### `POST /api/free/claim-app`

请求：

```json
{
  "device_id": "ro.serialno",
  "device_info": "OnePlus PLK110",
  "app_version": "2.2.6",
  "app_version_code": 20206,
  "channel": "app"
}
```

成功响应：

```json
{
  "success": true,
  "data": {
    "license_key": "FREE-XXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXXX",
    "days": 0,
    "claimed_at": "2026-12-01T11:45:00.000Z",
    "today_online": 1286,
    "online_now": 143
  }
}
```

同一 `device_id` 当日重复请求是**幂等**的：返回 `200`、同一张卡密，并带 `"already_claimed": true`。
这样客户端超时重试不会丢卡，也不会重复发卡。

失败约定（App 会原样展示 `message`）：

| HTTP | 场景 | 建议文案 |
| --- | --- | --- |
| 429 | 同一出口 IP 当日领取超过 10 张 | 同一网络今日领取次数已达上限，请明天再试 |
| 403 | API Key 错误 / 非 App 渠道 | 领取入口校验失败，请更新到最新版本后重试 |
| 404 | 接口未开放 | 领取服务暂未开放，请稍后再试 |
| 5xx | 内部错误 | 领取服务暂时不可用 |

### 服务端记账要求

1. **发卡**：沿用网页领取的卡密格式与产品，`FREE-` + 20 字节随机 hex（大写），`duration_days=0`（永久），
   `license_keys.status=0`，`product_id='PROD001'`，`note` 记录 `免费永久卡 / App领取 / <device_id>`。
2. **领取记录**：至少落一张 `app_claims`（或复用 `claim_history` 增加 `device_id` 列），字段：
   `device_id`、`device_info`、`app_version`、`ip`、`license_key`、`claimed_at`。
   同一 `device_id` 每自然日最多 1 张（按服务器时区或 UTC 明确其一）。
3. **在线记录**：`app_presence(device_id PRIMARY KEY, device_info, app_version, first_seen, last_seen)`；
   `today_online` = 当日 `verify_logs` 成功设备 ∪ `app_presence` 当日设备；`online_now` = 5 分钟内 presence。
4. **幂等**：同一设备当日重复请求返回 200 + 同一张卡密 + `already_claimed: true`，
   绝不再发新卡；客户端超时重试不会丢卡。
5. **安全**：`device_id` 做长度/字符白名单裁剪；按设备 + IP 双维度限流；不复用网页 `/api/free/claim`
   的 IP 绑定 `claim_token`（那个接口只允许本机 nginx 反代调用）。

---

## 3. App 侧行为

- 进入 `ProUnlockScreen`：`POST /api/free/presence`（失败静默）→ 显示今日在线人数 → 每 60s `GET /api/free/online`。
- 点「一键领取卡密」：`POST /api/free/claim-app` → 展示卡密并复制按钮 → 立即调用 `/api/verify` 激活本机。
- 激活成功后写入 `license.json`（沿用现有 Ed25519 令牌流程），并把 Pro 解锁态写入 Prefs。
- 领取失败：按钮恢复可点，错误文案来自服务端 `message`；不跳转任何网页。
