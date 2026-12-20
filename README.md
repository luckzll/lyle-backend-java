<h1 align="center">
  <img src="docs/project-overview/assets/lyle-backend.webp" width="100%" alt="Lyle Backend">
</h1>

<p align="center">
  <strong>Lyle 的 Java 业务后端</strong><br>
  基于 Spring Boot，为客户端提供登录、对话、知识库权限管理和用量结算接口。
</p>

<p align="center">
  <a href="#快速开始">快速开始</a> ·
  <a href="#核心模块">核心模块</a> ·
  <a href="#接入文档">接入文档</a> ·
  <a href="https://github.com/luckzll/lyle-frontend-vue#readme">用户端</a> ·
  <a href="https://github.com/luckzll/lyle-ai-service-python#readme">AI 服务</a>
</p>

## 对话中途刷新，回复还能找回来吗？

可以。浏览器断开连接时，Java 服务会停止向这条连接推送消息，后台仍可继续生成回答。重新打开会话后，客户端能读到已经保存的内容。

<p>
  <img src="docs/project-overview/assets/backend-flow.gif" width="100%" alt="对话恢复示意。浏览器断开后，Java 继续保存 AI 服务返回的内容。重新进入会话后，客户端读取消息历史。">
  <br><sub>对话恢复示意 · 页面断开后，后台仍可保存生成进度</sub>
</p>

1. **发起对话**　客户端请求 `POST /api/chat/stream`。[ChatServiceImpl](src/main/java/com/example/aiapp/service/impl/ChatServiceImpl.java) 校验会话、知识库和附件的访问权限，按配置预留用量，并记录本轮对话的 `turnId`。
2. **生成回答**　[AiServiceClient](src/main/java/com/example/aiapp/infrastructure/client/AiServiceClient.java) 调用 Python 服务的 `POST /ai/chat/stream`。Java 保存回答进度，通过 SSE 向前端推送状态事件 `turn.status` 和正文片段 `delta`。
3. **恢复会话**　客户端通过 `GET /api/chat/messages/{conversationId}` 读取历史。用同一组 `conversationId` 和 `turnId` 再次发起普通请求，若已有回答记录，服务会回放已保存的内容。

用户也可以[主动停止生成](src/main/java/com/example/aiapp/controller/ChatController.java)。重试失败或已停止的轮次时，服务会复用原始消息及其附件。

## 核心模块

<table>
  <thead>
    <tr><th width="104">源码入口</th><th>业务职责</th></tr>
  </thead>
  <tbody>
    <tr>
      <td><a href="src/main/java/com/example/aiapp/security/AuthSessionService.java">登录会话</a></td>
      <td>管理会话有效期、刷新凭据轮换与会话撤销。</td>
    </tr>
    <tr>
      <td><a href="src/main/java/com/example/aiapp/service/impl/KnowledgeRetrievalScopeService.java">知识检索范围</a></td>
      <td>按用户与所选知识库确定可供 AI 服务检索的资料。</td>
    </tr>
    <tr>
      <td><a href="src/main/java/com/example/aiapp/controller/ExperienceController.java">工作流与确认</a></td>
      <td>从登录态获取用户身份，代理工作流草稿、执行记录和待确认操作。</td>
    </tr>
    <tr>
      <td><a href="src/main/java/com/example/aiapp/usage/UsageService.java">模型用量</a></td>
      <td>接收模型用量事件，按任务、时间和对话轮次汇总用量。</td>
    </tr>
    <tr>
      <td><a href="src/main/java/com/example/aiapp/billing/">订单与支付</a></td>
      <td>处理套餐订单、支付回调、退款与对账。</td>
    </tr>
  </tbody>
</table>

## 快速开始

使用 [JDK 17 和 Maven 3.9](Dockerfile)。在仓库根目录运行对话模块测试，验证断连、重放和权限检查。该组测试无需启动 MySQL 或 Python 服务。

```bash
mvn "-Dtest=ChatControllerTest,ChatServiceImplTest" test
```

### 本地运行

在本地 MySQL 8 中创建空库 `ai_app`，为开发账号授予该库的建表与读写权限。启动时 Flyway 默认执行[数据库迁移](src/main/resources/db/migration/)，业务数据通过 MyBatis-Plus 和 [Mapper SQL](src/main/resources/mapper/) 读写。

在仓库根目录的 `.env` 或进程环境中设置以下变量。完整配置见 [application.yml](src/main/resources/application.yml)。

| 变量 | 本地配置 |
| --- | --- |
| `MYSQL_URL`、`MYSQL_USERNAME`、`MYSQL_PASSWORD` | 本地数据库的 JDBC 地址、用户名和密码。默认连接 `localhost:3306/ai_app`。 |
| `JWT_SECRET` | 使用至少 32 字节的随机密钥。 |
| `AI_SERVICE_INTERNAL_TOKEN` | 启动时必须提供。联调时与 Python 的 `INTERNAL_API_TOKEN` 一致。 |
| `AI_SERVICE_BASE_URL` | Python 服务地址，默认 `http://localhost:8000`。 |
| `AI_USAGE_INTERNAL_TOKEN` | 用量上报使用独立随机令牌，Java 与 Python 两端保持一致。 |

```bash
mvn spring-boot:run
```

在另一个终端检查服务。返回的 `status` 为 `ok` 表示 Java 接口已启动。验证完整对话还需要启动 Python 服务并配置模型。

```bash
curl http://localhost:8080/api/health
```

## 接入文档

[邮件登录](docs/EMAIL_LOGIN.md) · [后台知识库](docs/ADMIN_KNOWLEDGE_API.md) · [用户与额度](docs/ADMIN_USERS_CREDITS_API.md) · [支付接入](docs/PAYMENT_PROVIDER_INTEGRATION.md)
