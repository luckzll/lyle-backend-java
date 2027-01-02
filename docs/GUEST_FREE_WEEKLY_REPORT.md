# 访客免费生成一次周报（Java 契约）

本文描述隔离分支上的 Java 配套。当前改动未合并、未上线、未部署。

对照：

- 基线：`cursor/download-source-analytics-e1a8` / `fd35fa71ed995a47f7798ea761274b4e0374590c`
- Python 访客生成：`lyle-ai-service-python` / `cursor/guest-free-weekly-report-35e1`

## 转发路径

Java 对外接口保持：

- `GET /api/experience/guest-weekly-reports/quota?visitorId=`
- `POST /api/experience/guest-weekly-reports`

Java 转发到 Python 已实现接口：

- `GET /ai/experience/guest-weekly-reports/{visitor_id}/quota`
- `POST /ai/experience/guest-weekly-reports/{visitor_id}`

请求体只转发 `notes`。不要再调用 `/ai/guest/weekly-reports/{visitorId}`。

## 公开接口

### 查询一次免费是否还可用

`GET /api/experience/guest-weekly-reports/quota?visitorId=`

```json
{
  "visitorId": "guest-visitor-01",
  "freeGenerationAvailable": true,
  "remainingFreeGenerations": 1,
  "used": false,
  "loginRequired": false,
  "minNotesLength": 20,
  "maxNotesLength": 4000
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

成功响应包含 `markdown`，以及 `sections.progress`、`sections.blockers`、`sections.nextWeek`。同时保留 `nextPlan`，内容与 `nextWeek` 相同。

## 输入长度

`notes` 去掉首尾空白后最少 20 字、最多 4000 字。少于 20 或超过 4000 都拒绝，不占用免费次数。

## 一次免费

服务端按 `visitorId` 判定。Java 本地配额与 Python 配额任一显示已用完，查询接口都返回 `used=true`、`loginRequired=true`。失败不占用次数。

Python `409 login_required` 映射为 Java `409 GUEST_FREE_GENERATION_USED`。  
Python `409 generation_in_progress` 映射为 Java `409 GUEST_GENERATION_IN_PROGRESS`，不当成已用完。

## 错误码

| HTTP | code | 含义 | 是否占用免费次数 |
| --- | --- | --- | --- |
| 400 | `VISITOR_ID_REQUIRED` | 缺少访客标识 | 否 |
| 400 | `VISITOR_ID_INVALID` | 访客标识不合法，或使用了 `anonymous-auth` | 否 |
| 400 | `NOTES_REQUIRED` | 纪要为空 | 否 |
| 400 | `NOTES_TOO_SHORT` | 少于 20 字 | 否 |
| 400 | `NOTES_TOO_LONG` | 超过 4000 字 | 否 |
| 409 | `GUEST_FREE_GENERATION_USED` | 该访客已成功免费生成过一次，需登录 | 已占用 |
| 409 | `GUEST_GENERATION_IN_PROGRESS` | 同一访客正在生成 | 否 |
| 502 | `GUEST_GENERATION_FAILED` | Python 失败或不可用 | 否 |
| 502 | `GUEST_GENERATION_INCOMPLETE` | 结果缺少三个栏目 | 否 |

统计和日志不记录纪要正文或周报正文。

## 回退

1. 不合并本分支即可保持现状。
2. 若已在隔离环境执行 `V39`，回退应用版本后可保留新表。
3. 本迁移只新增表，不做破坏性变更。

## 测试输出

`mvn test`：

```
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 -- in GuestWeeklyReportServiceTest
[INFO] Tests run: 2, Failures: 0, Errors: 0, Skipped: 0 -- in AiServiceClientGuestWeeklyReportTest
[WARNING] Tests run: 497, Failures: 0, Errors: 0, Skipped: 15
[INFO] BUILD SUCCESS
```
