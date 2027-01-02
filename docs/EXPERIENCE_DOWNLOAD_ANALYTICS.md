# 文档下载统计与来源记录

本文描述 Java 后端在隔离分支上的接口契约。当前改动未合并、未上线、未部署。

前端访客示例周报仍在 `lyle-frontend-vue` 的 `cursor/guest-sample-weekly-report-6cff`。Python 产品事件仍写入 `experience_product_event`。这两个仓库本次没有提交。

## 事件名

| eventType | 含义 | outcome |
| --- | --- | --- |
| `document_download_started` | 发起下载 | `started` |
| `document_save_succeeded` | 确认保存成功 | `succeeded` |
| `document_save_cancelled` | 用户取消保存 | `cancelled` |
| `document_save_failed` | 保存失败 | `failed` |
| `guest_sample_report_download_started` | 访客下载示例周报 | `started` |

`outcome` 可省略，省略时按上表补齐。与 `eventType` 不一致时返回 400。

公共字段：

- `eventType`
- `visitorId`
- `outcome`
- `utmSource` `utmMedium` `utmCampaign` `utmContent` `utmTerm`
- `referrer`
- `page`（可选）

## 已登录上报

`POST /api/experience/events`

- 需要登录。
- 用户身份只取 JWT，请求体里的 `userId` 不能改写归属。
- 下载类事件由 Java 写入 `experience_download_event`，再转发到 Python `POST /ai/experience/events/{userId}`，并保留上表字段。
- 其他既有产品事件仍按原样转发。
- 响应包含 `firstSuccess`：该用户第一次成功保存时为 `true`。成功口径是 `document_save_succeeded`。

## 未登录上报

`POST /api/experience/public-events`

登录页匿名事件保持兼容：

- 仅接受 `page=login` 且 `eventType` 为 `auth_view_total`、`auth_submit_total`、`auth_return_to_target_total`
- 仍转发到 Python，用户键继续使用 `anonymous-auth`
- 现有登录漏斗统计不受下载事件影响

下载类事件：

- 必须带稳定 `visitorId`，格式为 8～64 位字母、数字、`.`、`_`、`-`
- 拒绝把 `anonymous-auth` 当作访客标识
- Java 按 `visitorId` 落库，并转发到 Python，用户键为 `guest:{visitorId}`
- 不再把下载事件记到同一个 `anonymous-auth`

其他未登录事件仍返回 400。

## 首次访问来源

`POST /api/experience/attribution`

无需登录。请求体可包含 `visitorId` 与 UTM / `referrer`。同一访客只保留最早一次来源。

注册 `POST /api/auth/register`、邮箱验证码登录 `POST /api/auth/email/login` 也可附带同样字段。邮箱验证码首次登录会创建账号，因此这是当前实际开户路径。若请求只带 `visitorId`，会把该访客最早来源复制到用户。

用户名密码注册接口目前仍被安全配置拒绝，字段已预留，不影响现有登录。

## 内部测试账号

统计排除：

- `app_user.role = ADMIN`
- 环境变量 `EXPERIENCE_EXCLUDED_USERNAMES`：逗号分隔用户名
- 环境变量 `EXPERIENCE_EXCLUDED_USER_IDS`：逗号分隔用户 ID

名单只放账号标识，不放密码或密钥。被排除的事件仍会落库，但 `excluded_from_stats=1`，不进入管理统计。

## 管理统计

`GET /api/admin/experience/analytics?days=7` 仍需 `ADMIN`。

在原有 Python 汇总之外增加：

- `documentDownloads`：发起下载、保存成功/取消/失败、访客示例下载、最早一次成功用户数、被排除事件数
- `acquisition.byUtmSource`：按用户首次 `utm_source` 汇总，便于区分小红书等来源

## Python 契约（待对方仓库实现）

Java 会转发下载事件。当前 Python `EVENT_TYPES` 尚未包含这些名字，未知类型会被拒绝或丢弃。Java 在 Python 未接受时仍保留本地记录，并在响应里给出 `pythonForwarded=false`。

建议 Python 后续：

1. 把上述 5 个事件名加入白名单。
2. 保存 `visitorId`、`outcome`、UTM、`referrer`、`excludedFromStats`。
3. 公开下载不要再使用 `anonymous-auth`。
4. 分析接口继续只返回聚合结果。

## 回退

1. 不合并本分支即可保持现状。
2. 若已在隔离环境执行 `V37`，回退应用版本后可保留新表；它们不被旧代码读取。
3. 如需删除新表，只能在确认无保留需求后手工处理，本迁移本身不做破坏性变更。
