# 文档下载统计与来源记录

本文描述 Java 后端在隔离分支上的接口契约。当前改动未合并、未上线、未部署。

对照分支：

- 前端 `lyle-frontend-vue` / `cursor/document-analytics-tracking-fc24`（`1d2189e0ac7fcb4d772e4b6539d056c0c32834e0`）
- Python `lyle-ai-service-python` / `cursor/document-download-stats-a3df`（`ac3ce09999ca23d85ffa0985ceaa3438f6a23f44`）

下载统计迁移现为 `V38__add_download_events_and_acquisition_source.sql`，避免与已有 `V37__publish_model_credit_rates.sql` 冲突。

## 事件名与 outcome

前端实际发送：

| eventType | 前端 outcome | 含义 |
| --- | --- | --- |
| `document_download_started` | `downloaded` | 发起下载 |
| `document_save_succeeded` | `saved` | 确认保存成功 |
| `document_save_cancelled` | `cancelled` | 用户取消保存 |
| `document_save_failed` | `failed` | 保存失败 |
| `guest_sample_report_download_started` | `downloaded` 或 `failed` | 访客示例周报发起成功或失败 |

Java 也兼容旧值：`started` 记为发起下载，`succeeded` 记为确认保存。入库时会规范成 `downloaded` / `saved`。

公共字段：`eventType`、`visitorId`、`outcome`、`page`、`occurredAt`、`utmSource`、`utmMedium`、`utmCampaign`、`utmContent`、`utmTerm`、`referrer`。

访客标识接受 8 到 64 位、不含冒号的稳定标识，包括 `crypto.randomUUID()` 生成的带连字符 UUID。

## 已登录上报

`POST /api/experience/events`

- 需要登录。用户身份只取 JWT。
- 下载类事件由 Java 写入 `experience_download_event`，再转发到 Python `POST /ai/experience/events/{userId}`。
- 转发时补上 Python 校验字段，并带上 `visitorId`。Python 在已登录下载事件带 `visitorId` 时会尝试把访客关联到用户。
- 内部账号转发时带 `internalAccount=true`。

首次成功口径分开返回：

- `firstDownloadStarted` / `firstDownloadStartedAt`
- `firstSaveSucceeded` / `firstSaveSucceededAt`

## 未登录上报

`POST /api/experience/public-events`

登录页匿名事件保持兼容，仍记到 `anonymous-auth`。

下载类事件：

- 必须带稳定 `visitorId`
- Java 按原始 `visitorId` 落库
- 转发到 Python `POST /ai/experience/guest-events/{visitorId}`
- 访客示例周报转发时把 `page` 设为 `guest`，`actionType=sample_report`
- 失败时转发 `outcome=failed`、`status=failed`，不会改成 `downloaded`。Python `ac3ce09` 接受该失败，且失败不算成功。

## 首次访问来源

`POST /api/experience/attribution` 记录访客首次 UTM / referrer，并转发到 Python `POST /ai/experience/guest-acquisition/{visitorId}`。

注册和邮箱验证码登录写入用户首次来源后，转发到 Python `POST /ai/experience/acquisition/{userId}`，请求体带上 `visitorId`。Python 会把访客首次来源复制到用户，并写 `linked_anonymous_user_id`。

Python acquisition 请求体接受：`utmSource`、`utmMedium`、`utmCampaign`、`utmContent`、`utmTerm`、`referrer`、`landingPath`、`visitorId`。UTM 入库和转发最长 128，中文会保留。前端最长可到 200；超长但内容安全的 UTM 会截到 128 并保留该字段，不会因此拒绝整条事件。访客标识保持 8 到 64 位，不含冒号。

## occurredAt

前端发送 ISO-8601 `occurredAt`。Java 与 Python 使用同一窗口：能解析，且在近 365 天内、不明显晚于当前时间（不超过未来 1 天）时保存并转发；否则回退入库时间。

## 内部测试账号

- `app_user.role = ADMIN`
- `EXPERIENCE_EXCLUDED_USERNAMES`
- `EXPERIENCE_EXCLUDED_USER_IDS`

## 管理统计

`GET /api/admin/experience/analytics?days=7` 仍需 `ADMIN`。`documentDownloads` 分别给出 `firstDownloadStartedUsers` 与 `firstSaveSucceededUsers`。

## 回退

1. 不合并本分支即可保持现状。
2. 若已在隔离环境执行 `V38`，回退应用版本后可保留新表。
3. 本迁移只新增表和可空列，不做破坏性变更。
