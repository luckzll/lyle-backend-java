# 文档下载统计与来源记录

本文描述 Java 后端在隔离分支上的接口契约。当前改动未合并、未上线、未部署。

对照分支：

- 前端 `lyle-frontend-vue` / `cursor/document-analytics-tracking-fc24`
- Python `lyle-ai-service-python` / `cursor/document-download-stats-a3df`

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

公共字段：`eventType`、`visitorId`、`outcome`、`page`、`utmSource`、`utmMedium`、`utmCampaign`、`utmContent`、`utmTerm`、`referrer`。前端还可能带 `occurredAt`，Java 目前忽略该字段。

访客标识接受 `crypto.randomUUID()` 生成的带连字符 UUID。

## 已登录上报

`POST /api/experience/events`

- 需要登录。用户身份只取 JWT。
- 下载类事件由 Java 写入 `experience_download_event`，再转发到 Python `POST /ai/experience/events/{userId}`。
- 转发时补上 Python 校验字段：
  - `document_download_started`：`status=downloaded`，`actionType=download`
  - `document_save_succeeded`：`status=saved`，`actionType=save`
  - `document_save_cancelled`：`status=cancelled`，`actionType=cancel`
  - `document_save_failed`：`status=failed`，`actionType=save`
- `page` 若不在 Python 允许的 `chat` / `execution-center` / `guest` 中，转发时改为 `chat`。
- 内部账号转发时带 `internalAccount=true`。

首次成功口径分开返回，不再把发起下载和确认保存混成一个 `firstSuccess`：

- `firstDownloadStarted` / `firstDownloadStartedAt`
- `firstSaveSucceeded` / `firstSaveSucceededAt`

## 未登录上报

`POST /api/experience/public-events`

登录页匿名事件保持兼容，仍记到 `anonymous-auth`。

下载类事件：

- 必须带稳定 `visitorId`
- Java 按原始 `visitorId` 落库
- 转发到 Python `POST /ai/experience/guest-events/{visitorId}`，路径中放原始访客标识，不再使用 `guest:{visitorId}`
- 访客示例周报转发时把 `page` 设为 `guest`，`actionType=sample_report`

访客示例周报失败（`outcome=failed`）会在 Java 入库。当前 Python 规则要求该事件 `status=downloaded`，因此失败样本不会伪造成功转发，响应里 `pythonForwarded=false`。

## 首次访问来源

`POST /api/experience/attribution` 记录访客首次 UTM / referrer。注册和邮箱验证码登录也可附带来源字段。

## 内部测试账号

- `app_user.role = ADMIN`
- `EXPERIENCE_EXCLUDED_USERNAMES`
- `EXPERIENCE_EXCLUDED_USER_IDS`

Java 统计排除这些账号，并在转发给 Python 时设置 `internalAccount`。

## 管理统计

`GET /api/admin/experience/analytics?days=7` 仍需 `ADMIN`。`documentDownloads` 分别给出 `firstDownloadStartedUsers` 与 `firstSaveSucceededUsers`。

## 仍未对齐

- Python 访客示例周报目前只接受 `status=downloaded`，失败结果只能留在 Java。
- Python UTM 只接受 64 位以内的 `A-Za-z0-9._-`；前端最长 200，中文 `utm_term` 能进 Java，Python 会丢弃该字段。
- Java 首次来源尚未转发到 Python `guest-acquisition` / `acquisition` 接口。
- 前端 `occurredAt` 尚未入库。

## 回退

1. 不合并本分支即可保持现状。
2. 若已在隔离环境执行 `V37`，回退应用版本后可保留新表。
3. 本迁移只新增表，不做破坏性变更。
