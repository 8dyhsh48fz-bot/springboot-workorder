# 校园设备维修工单审批系统

![Java 17](https://img.shields.io/badge/Java-17-orange)
![Spring Boot 3.3.5](https://img.shields.io/badge/Spring%20Boot-3.3.5-brightgreen)
![MyBatis-Plus 3.5.7](https://img.shields.io/badge/MyBatis--Plus-3.5.7-blue)
[![CI](https://github.com/8dyhsh48fz-bot/springboot-workorder/actions/workflows/ci.yml/badge.svg)](https://github.com/8dyhsh48fz-bot/springboot-workorder/actions/workflows/ci.yml)

报修工单从提交到完成要经过审核、指派、处理多个环节，每个环节都有明确的角色权限和状态约束。本项目用状态机 + 原子 CAS 更新保证并发下状态不乱、同事务审计日志保证全程可追溯，并用 Spring Cache 在本地缓存与 Redis 之间无代码切换。

## 技术栈

- Java 17、Spring Boot 3.3.5、MyBatis-Plus 3.5.7、MySQL 8
- Spring Cache：默认 Caffeine 本地缓存，可切换 Redis
- springdoc-openapi 2.6.0（Swagger 接口文档）
- BCrypt 密码哈希（spring-security-crypto）
- JUnit 5 + Mockito + MockMvc 单元测试，GitHub Actions CI

## 核心设计

| 模块 | 解决的问题 | 当前实现 | 权衡与演进 |
| --- | --- | --- | --- |
| 状态机 + 原子 CAS | 非法流转（跳步/回退/终态再流转）、并发下两人同时改同一张工单 | `WorkOrderStatus.canTransitionTo` 穷举合法转移；改状态用一条带 `status = from` 条件的 `UPDATE`，更新 0 行抛 409；驳回理由/处理人/完成时间合并进同一次更新 | CAS 冲突靠调用方刷新重试；量大后可加乐观锁版本号或分布式锁 |
| 角色与归属校验 | 越权操作（申请人自己审核、处理人处理别人的工单） | Service 统一 `requireRole` 校验 APPLICANT/APPROVER/HANDLER，开始处理/完成校验处理人归属且写进 CAS 条件，无权限返回 403 | 操作人目前由请求体 `operatorId` 传入；演进为 JWT/Session 鉴权上下文后去掉该字段 |
| 审计日志 + 逻辑删除 | 工单全生命周期可追溯、删除后日志不成孤儿 | 每次流转同事务写 `work_order_log`；删除走逻辑删除（`deleted` 标记），仅申请人本人或审核员可删待审核/已驳回工单 | 日志表长期增长后可归档冷数据 |
| Spring Cache 本地/Redis 切换 | 详情与列表重复查询打库、多实例缓存不一致 | 默认 Caffeine（10 分钟 TTL、最多 1000 条）；`redis` profile 切 Redis：JSON 序列化（`JavaTimeModule` 处理时间、类型校验器限定本项目与 `java.util`）、`SCAN` 批量失效、`transactionAware`、不缓存空值；列表 key 长度前缀防碰撞；写操作失效详情并整表清列表 | 列表整表清简单但命中率低；演进为列表 key 版本号失效 |
| DTO / 参数校验 / 统一异常 | 裸 `Map` 入参无校验、客户端伪造字段、HTTP 状态码与业务码不一致 | record DTO + `@Valid` 校验，只接收允许填写的字段；`GlobalExceptionHandler` 统一映射 400/403/404/409/500，兜底异常不泄露内部细节；密码 BCrypt 哈希存储且不出现在响应中 | 后续可加接口限流与请求日志 |
| 测试 | 假测试（只断言 Mock 返回值）、核心逻辑盲区 | 状态转移 6×6 全矩阵、SQL 括号断言防 OR/AND 优先级漏洞、CAS 冲突与权限用例、缓存行为真实验证、Redis 序列化往返、MockMvc 异常映射 | 真实 MySQL 事务回滚与 Redis 联调未做集成测试，演进引入 Testcontainers |

## 状态机

```mermaid
stateDiagram-v2
    [*] --> SUBMITTED: 提交工单（申请人）
    SUBMITTED --> APPROVED: 审核通过（审核员）
    SUBMITTED --> REJECTED: 驳回（审核员，必填理由）
    APPROVED --> ASSIGNED: 指派处理人（审核员）
    ASSIGNED --> IN_PROGRESS: 开始处理（处理人本人）
    IN_PROGRESS --> DONE: 完成（处理人本人）
    REJECTED --> [*]
    DONE --> [*]
```

状态文案：`SUBMITTED` 待审核、`APPROVED` 待指派、`ASSIGNED` 已指派、`IN_PROGRESS` 处理中、`DONE` 已完成、`REJECTED` 已驳回。`DONE` 与 `REJECTED` 为终态，非法流转返回 400，并发冲突返回 409。

## 接口一览

| 方法 | 路径 | 角色权限 | 状态变化 / 说明 |
| --- | --- | --- | --- |
| POST | `/users/login` | 种子账号 | 登录校验（BCrypt），返回用户信息不含密码 |
| POST | `/work-orders` | APPLICANT | 提交工单 → `SUBMITTED`，`applicantId` 在请求体 |
| GET | `/work-orders/{id}` | — | 查详情（走缓存），不存在返回 404 |
| GET | `/work-orders` | — | 分页查询，可按 `keyword`/`status`/`applicantId` 筛选，`size` 上限 100 |
| POST | `/work-orders/{id}/approve` | APPROVER | `SUBMITTED → APPROVED`，备注可空默认“审核通过” |
| POST | `/work-orders/{id}/reject` | APPROVER | `SUBMITTED → REJECTED`，`reason` 必填 |
| POST | `/work-orders/{id}/assign` | APPROVER | `APPROVED → ASSIGNED`，`handlerId` 必须是 HANDLER |
| POST | `/work-orders/{id}/start` | 处理人本人 | `ASSIGNED → IN_PROGRESS` |
| POST | `/work-orders/{id}/finish` | 处理人本人 | `IN_PROGRESS → DONE`，备注可空默认“已完成” |
| GET | `/work-orders/{id}/logs` | — | 查流转记录（按发生顺序） |
| DELETE | `/work-orders/{id}?operatorId=` | 申请人本人或 APPROVER | 逻辑删除，仅限 `SUBMITTED`/`REJECTED` |

统一返回结构 `{code, message, data}`，`code` 与 HTTP 状态码一致：200 成功、400 参数或状态规则不合法、403 无权限、404 工单/接口不存在、409 状态并发冲突或数据重复、500 系统异常。

种子账号（密码均为 `123456`，仅演示）：`zhangsan`（id=1，申请人）、`lisi`（id=2，审核员）、`wangwu`（id=3，处理员）。

## 本地运行

1. 导入数据库（脚本会 DROP 并重建三张表，重复执行清空已有数据）：

   ```bash
   mysql -uroot -p --default-character-set=utf8mb4 demo < workorder.sql
   ```

   导入后有 3 个种子用户、2 张工单、5 条流转记录。

2. 设置环境变量（密码不写进代码仓库）：

   ```bash
   export DB_USER=root
   export DB_PASSWORD=你的MySQL密码
   ```

3. 启动（默认 Caffeine 本地缓存，不需要 Redis）：

   ```bash
   mvn spring-boot:run
   ```

4. 接口文档（Swagger）：浏览器打开 `http://localhost:8080/swagger-ui.html`，所有接口可直接试调；OpenAPI JSON 在 `http://localhost:8080/v3/api-docs`。

### 切换到 Redis 缓存

先启动本机 Redis（默认端口 6379），再用 `redis` profile 启动，代码不用改：

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=redis
```

对应配置在 `application-redis.yml`（`spring.cache.type=redis` + 连接信息，可用环境变量 `REDIS_HOST` / `REDIS_PORT` 覆盖）。Redis 里存 JSON、10 分钟 TTL，key 形如 `workOrderDetail::1`。

### 接口示例

`<id>` 换成提交工单返回的 id：

```http
POST /users/login
{"username":"zhangsan","password":"123456"}

POST /work-orders
{"applicantId":1,"title":"实验室空调不制冷","description":"开了一小时还是热风","category":"设备","location":"实验楼201","priority":"HIGH"}

POST /work-orders/<id>/approve
{"operatorId":2,"remark":"情况属实"}

POST /work-orders/<id>/assign
{"operatorId":2,"handlerId":3}

POST /work-orders/<id>/start
{"operatorId":3}

POST /work-orders/<id>/finish
{"operatorId":3,"remark":"已更换电源，已开机正常"}

GET /work-orders/<id>
GET /work-orders/<id>/logs
DELETE /work-orders/<id>?operatorId=1
```

## 运行单元测试

```bash
mvn test
```

Mapper 全部 Mock 或用最小 Spring 配置，不需要启动 MySQL / Redis：

- `WorkOrderStatusTest`：6×6=36 对状态转移矩阵穷举、`canTransitionTo(null)`、状态码映射。
- `WorkOrderServiceImplTest`：合法流转与日志全字段、非法流转、CAS 并发冲突、角色与归属权限、删除约束、分页 SQL 括号断言、缓存 key 防碰撞。
- `WorkOrderCacheBehaviorTest`：缓存命中不打库、空结果不缓存、写操作后缓存失效。
- `CacheConfigSerializationTest`：Redis JSON 序列化往返（`LocalDateTime`、枚举、`PageResult`）。
- `WorkOrderControllerTest`：DTO 校验 400、403/404 映射、非法枚举参数、兜底 500 不泄露细节。
- `UserServiceImplTest`：登录成功/失败、种子 BCrypt hash 校验。

CI 在每次 push 与 pull request 时用 JDK 17 跑 `mvn -B test`（见 `.github/workflows/ci.yml`）。

## 已知边界与演进规划

- **鉴权上下文**：当前操作人由请求体 `operatorId`/`applicantId` 传入并校验角色，尚未接 JWT/Session；接入后从 token 取操作人，去掉请求体字段。
- **列表缓存失效**：写操作整表清列表缓存，简单但命中率低；演进为给列表 key 加版本号、写时只递增版本号。
- **集成测试**：单元测试不连真实 MySQL/Redis，事务回滚与 Redis 联调未验证；演进引入 Testcontainers 做集成测试。
- **其他**：暂无接口限流、文件附件、消息通知。

## 效果截图

<!-- TODO: 补 Swagger UI 截图与 mvn test 报告截图 -->
