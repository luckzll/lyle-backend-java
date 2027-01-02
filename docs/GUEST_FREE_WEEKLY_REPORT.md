# 访客免费生成一次周报（Java 契约）

本文描述隔离分支上的 Java 配套。当前改动未合并、未上线、未部署。

对照：

- 基线：`cursor/download-source-analytics-e1a8` / `fd35fa71ed995a47f7798ea761274b4e0374590c`
- 前端访客示例：`lyle-frontend-vue` / `cursor/guest-sample-weekly-report-6cff`
- 前端统计：`lyle-frontend-vue` / `cursor/document-analytics-tracking-fc24`
- Python 统计：`lyle-ai-service-python` / `cursor/document-download-stats-a3df`

## 为什么 Java 必须改

现有生成能力都不能直接给未登录访客用：

- `POST /api/chat/send` 与 `POST /api/chat/stream` 需要登录，并走用户额度。
- `POST /api/briefings/weekly/generate` 需要登录，内容来自项目任务和目标，不接收贴入的纪要。
- 访客示例周报目前是前端静态成品，Java 只接收下载统计。
- 前端不直连 Python。生成必须由 Java 公开接口转发。

因此 Java 新增公开生成接口，按访客标识在服务端限制一次免费，再转发到 Python 生成。已登录聊天、文档编辑和下载接口保持不变。

现有 Python 分支还没有访客纪要生成接口。Java 约定转发到：

`POST /ai/guest/weekly-reports/{visitorId}`

Python 配套需要实现该接口。Python 未就绪时，Java 会返回明确失败，且不占用免费次数。

不要复用 `POST /ai/briefings/{userId}/weekly/generate`，也不要把访客请求记到 `anonymous-auth`。

## 公开接口

上下文路径仍是 `/api`。

### 查询一次免费是否还可用

`GET /api/experience/guest-weekly-reports/quota?visitorId=`

不需要登录、邮箱、安全验证或验证码。

成功：

```json
{
  "visitorId": "guest-visitor-01",
  "freeGenerationAvailable": true,
  "loginRequired": false,
  "minNotesLength": 1,
  "maxNotesLength": 8000
}
```

### 免费生成

`POST /api/experience/guest-weekly-reports`

```json
{
  "visitorId": "guest-visitor-01",
  "notes": "本周完成访客首页评审……"
}
```

成功：

```json
{
  "accepted": true,
  "succeeded": true,
  "guestFree": true,
  "visitorId": "guest-visitor-01",
  "title": "周会纪要整理成周报",
  "filename": "周会纪要整理成周报.md",
  "markdown": "# 周会纪要整理成周报\n\n## 本周进展\n...",
  "progress": "...",
  "blockers": "...",
  "nextPlan": "...",
  "sections": {
    "progress": "...",
    "blockers": "...",
    "nextPlan": "..."
  },
  "freeGenerationAvailable": false,
  "loginRequiredForNextGeneration": true,
  "loginPromptAfterDownload": true,
  "maxNotesLength": 8000
}
```

下载仍由前端用返回的 `markdown` 在浏览器本地生成文件，与现有示例周报下载方式一致。下载后再出现登录引导由前端处理。Java 继续接收原有下载统计事件。

## 输入与访客标识

- `visitorId` 必须匹配 `/^[A-Za-z0-9._-]{8,64}$/`，并拒绝 `anonymous-auth`。
- `notes` 去掉首尾空白后长度 1 到 8000。超长直接拒绝，不调用生成。
- 不要求邮箱、安全验证、验证码或登录。

## 一次免费如何判定

服务端按 `visitorId` 写入 `guest_weekly_report_quota`：

1. 首次请求先插入 `reserved`。
2. 生成成功后改为 `succeeded`，此后同一访客再生成返回登录提示。
3. 生成失败删除 `reserved`，不记为已使用。
4. `reserved` 超过 180 秒可重试，避免进程中断后永久占住。
5. 浏览器本地状态不能单独决定是否还能免费生成。

同一 IP 每分钟最多 10 次该接口请求，作为额外限流。一次免费仍以服务端访客标识为准。

## 错误码

失败响应包含 `code`、`message`、`loginRequired`、`quotaConsumed`、`succeeded=false`。

| HTTP | code | 含义 | 是否占用免费次数 |
| --- | --- | --- | --- |
| 400 | `VISITOR_ID_REQUIRED` | 缺少访客标识 | 否 |
| 400 | `VISITOR_ID_INVALID` | 访客标识不合法，或使用了 `anonymous-auth` | 否 |
| 400 | `NOTES_REQUIRED` | 纪要为空 | 否 |
| 400 | `NOTES_TOO_LONG` | 纪要超过 8000 字 | 否 |
| 409 | `GUEST_FREE_GENERATION_USED` | 该访客已成功免费生成过一次，需登录 | 已占用 |
| 409 | `GUEST_GENERATION_IN_PROGRESS` | 同一访客正在生成 | 否 |
| 502 | `GUEST_GENERATION_FAILED` | Python 失败或不可用 | 否 |
| 502 | `GUEST_GENERATION_INCOMPLETE` | 结果缺少「本周进展」「阻塞项」或「下周计划」 | 否 |

## Python 请求与响应

Java 转发：

```json
{
  "visitorId": "guest-visitor-01",
  "notes": "……",
  "guestFree": true
}
```

Python 成功响应至少提供下面之一：

- `markdown`，且正文包含「本周进展」「阻塞项」「下周计划」
- 或 `progress` / `blockers` / `nextPlan`，或 `sections.progress` / `sections.blockers` / `sections.nextPlan`

可选：`title`、`filename`。

Python 不要把纪要或周报正文写入统计或日志。Java 转发失败时也不会把 Python 错误详情回给前端。

## 统计

`guest_weekly_report_generation` 只保存：

- `visitor_id`
- `outcome`：`succeeded` / `failed`
- `guest_free`：访客免费生成为 1
- `input_length`
- `error_code`
- `python_forwarded`
- `created_at`

不保存纪要正文，不保存生成出的周报正文。日志只记访客标识、输入长度、成功/失败和是否访客免费生成。

下载统计迁移仍是 `V38`。本次新增迁移是 `V39__add_guest_weekly_report_generation.sql`，只建新表。

当前 Python 下载统计白名单还没有生成事件。生成成败先记在 Java 表中，避免向 Python 发送它会拒绝的事件。

## 回退

1. 不合并本分支即可保持现状。
2. 若已在隔离环境执行 `V39`，回退应用版本后可保留新表。
3. 本迁移只新增表，不做破坏性变更。

## 测试输出

`mvn test`：

```
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0 -- in V39GuestWeeklyReportMigrationContractTest
[INFO] Tests run: 1, Failures: 0, Errors: 0, Skipped: 0 -- in V38DownloadAnalyticsMigrationContractTest
[INFO] Tests run: 64, Failures: 0, Errors: 0, Skipped: 0 -- in ControllerIntegrationTest
[INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0 -- in GuestWeeklyReportServiceTest
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 -- in DownloadAnalyticsServiceTest
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0 -- in ChatServiceImplTest
[INFO] Tests run: 6, Failures: 0, Errors: 0, Skipped: 0 -- in ChatControllerTest
[WARNING] Tests run: 488, Failures: 0, Errors: 0, Skipped: 15
[INFO] BUILD SUCCESS
```

