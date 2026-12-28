# 设备维修工单审批与 SLA 自动化平台

![Java 17](https://img.shields.io/badge/Java-17-orange)
![Spring Boot 3.3.5](https://img.shields.io/badge/Spring%20Boot-3.3.5-brightgreen)
![MyBatis-Plus 3.5.7](https://img.shields.io/badge/MyBatis--Plus-3.5.7-blue)
![Spring Security](https://img.shields.io/badge/Auth-JWT%20%2B%20RBAC-yellow)
![RabbitMQ](https://img.shields.io/badge/MQ-RabbitMQ%20DLX-ff6600)
[![CI](https://github.com/8dyhsh48fz-bot/springboot-workorder/actions/workflows/ci.yml/badge.svg)](https://github.com/8dyhsh48fz-bot/springboot-workorder/actions/workflows/ci.yml)

面向设备报修与运维派单场景的 Spring Boot 3 后端系统，覆盖**“提交 → 审核/驳回 → 指派 → 处理 → 完成 / 取消”**全生命周期，重点解决企业后端高频问题：**无状态 JWT + RBAC 与水平越权隔离、原子 CAS + 乐观锁并发防覆盖、事务与多级缓存一致性、基于 RabbitMQ 分级延迟死信队列的 SLA 超时自动升级与幂等消费**。

---

## 系统架构

```mermaid
flowchart LR
    Client[客户端 / Swagger UI] --> JwtFilter[JwtAuthenticationFilter]
    JwtFilter --> Controller[Controller + @PreAuthorize + @Valid]
    Controller --> Service[WorkOrderServiceImpl\n@Transactional + CAS状态机]
    Service --> CacheService[WorkOrderCacheService\n@Cacheable]
    CacheService --> Cache[(Caffeine / Redis\ntransactionAware + SCAN)]
    Service --> MySQL[(MySQL 8\nwork_order / log / mq_consumed_event)]
    Service -. AFTER_COMMIT .-> Relay[WorkOrderEventRelay]
    Relay --> NotifyQ[RabbitMQ 异步通知队列]
    Relay --> DelayQ[按优先级 4 条定长 TTL 延迟队列]
    DelayQ -->|TTL 到期| DLX[死信队列 workorder.sla.dlx.queue]
    DLX --> SlaConsumer[SlaEscalationService\n幂等去重 + CAS 升级 URGENT]
```

---

## 核心工程设计与技术取舍

| 模块 | 解决的真实痛点 | 当前方案 | 权衡与亮点 |
| --- | --- | --- | --- |
| **无状态认证与 RBAC** | 请求体伪造 `operatorId`、申请人越权审核或偷看他人单据 | Spring Security + JJWT 0.12.6 无状态鉴权；`@PreAuthorize` + Service 归属双重校验；`APPLICANT` 分页/详情自动隔离仅看本人 | 401/403 统一输出 JSON；密码使用 BCrypt 哈希存储且永不序列化返回 |
| **状态机与并发控制** | 跳步/终态重开、并发审批互相覆盖与重复写日志 | 7×7 转移矩阵校验 + 单条原子 CAS SQL（`WHERE id=? AND status=? AND version=?`），失败返回 `409 Conflict` | 将 `rejectReason` / `handlerId` / `completeTime` 合并进同一次原子 `UPDATE`，避免多次更新 |
| **事务与缓存一致性** | 事务回滚导致缓存误删/脏读、Redis 序列化 `LocalDateTime` 崩溃、`KEYS *` 阻塞 | `@EnableCaching(order = HIGHEST_PRECEDENCE)` 保证提交后失效；Redis 模式开启 `transactionAware`、`JavaTimeModule`、`SCAN`、`BasicPolymorphicTypeValidator` | 本地默认 Caffeine（10m TTL / 1000 条上限）；`WorkOrderCacheService` 独立 Bean 避免自调用绕过代理与缓存越权 |
| **SQL 过滤与防撞 key** | `LIKE ... OR ... AND` 优先级漏洞绕过过滤、缓存 key 拼接碰撞 | `wrapper.and(w -> w.like(...).or()...)` 包裹组条件；`buildPageCacheKey` 采用长度前缀编码 | 彻底隔离 `keyword=null` / `""` / `"null"` / `"a:SUBMITTED"` 等边界 |
| **SLA 超时自动升级** | 低优先级长 TTL 堵塞高优先级短 TTL（队头阻塞）、事务未提交就发 MQ、重复投递 | 按 `URGENT/HIGH/NORMAL/LOW` 拆成 4 条定长 TTL 队列共用 DLX；`@TransactionalEventListener(AFTER_COMMIT)` 投递；`mq_consumed_event` 主键 + `sla_escalated=0` 双重幂等 | 默认 `app.mq.enabled=false` 降级日志发布，无 MQ 也能本地直跑；`docker` profile 自动开启 |
| **测试与工程规范** | 假测试掩盖 SQL/事务 Bug、Docker 一键可演示性不足 | 44 个 JUnit5 + Mockito + `@WebMvcTest` + **真实 H2 MySQL 模式 `@SpringBootTest`**（含 10 线程并发 CAS、事务回滚、`OR/AND` 真 SQL、SLA 幂等） | 不依赖外部 MySQL/Redis 即可完成全套 CI 测试；另配 `docker-compose.yml` 与并发压测脚本 |

---

## 状态机流转

```mermaid
stateDiagram-v2
    [*] --> SUBMITTED: 提交工单（APPLICANT）
    SUBMITTED --> APPROVED: 审核通过（APPROVER）
    SUBMITTED --> REJECTED: 驳回并填理由（APPROVER）
    SUBMITTED --> CANCELLED: 取消（APPLICANT本人 / APPROVER）
    APPROVED --> ASSIGNED: 指派处理人（APPROVER）
    APPROVED --> CANCELLED: 取消（APPROVER）
    ASSIGNED --> IN_PROGRESS: 开始处理（指派的 HANDLER 本人）
    ASSIGNED --> CANCELLED: 取消（APPROVER）
    IN_PROGRESS --> DONE: 完成工单（指派的 HANDLER 本人）
    REJECTED --> [*]
    DONE --> [*]
    CANCELLED --> [*]
```

---

## 接口一览

> Swagger UI 支持 Bearer JWT 在线授权调试：`http://localhost:8080/swagger-ui.html`

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/users/login` | 公开 | 校验用户名与 BCrypt 密码，返回 JWT 令牌与用户信息 |
| `POST` | `/users/register` | 公开 | 注册新用户（固定 `APPLICANT` 角色，重名返回 409） |
| `GET` | `/users/me` | 已登录 | 获取当前登录用户资料 |
| `POST` | `/work-orders` | `APPLICANT` | 创建工单（`SUBMITTED`），按优先级计算 `slaDeadline` 并投递延迟队列 |
| `GET` | `/work-orders/summary` | 已登录 | 状态分布与 SLA 升级概览统计（`APPLICANT` 仅统计本人） |
| `GET` | `/work-orders` | 已登录 | 分页条件检索（`size` 1–100，`APPLICANT` 自动隔离本人） |
| `GET` | `/work-orders/{id}` | 已登录 | 查详情（走缓存 + 归属校验），不存在 404 |
| `POST` | `/work-orders/{id}/approve` | `APPROVER` | `SUBMITTED → APPROVED` |
| `POST` | `/work-orders/{id}/reject` | `APPROVER` | `SUBMITTED → REJECTED`（必填 `reason`） |
| `POST` | `/work-orders/{id}/assign` | `APPROVER` | `APPROVED → ASSIGNED`（校验 `handlerId` 必须是 `HANDLER`） |
| `POST` | `/work-orders/{id}/start` | `HANDLER`（本人） | `ASSIGNED → IN_PROGRESS` |
| `POST` | `/work-orders/{id}/finish` | `HANDLER`（本人） | `IN_PROGRESS → DONE` |
| `POST` | `/work-orders/{id}/cancel` | `APPLICANT` / `APPROVER` | 取消未进入处理阶段的工单 |
| `GET` | `/work-orders/{id}/logs` | 已登录 | 查询状态流转与 SLA 升级审计日志 |
| `DELETE` | `/work-orders/{id}` | `APPLICANT`（本人）/ `APPROVER` | 逻辑删除 `SUBMITTED` / `REJECTED` / `CANCELLED` 工单 |

演示种子账号（密码统一为 `123456`，见 `workorder.sql`）：

- `applicant`（`APPLICANT`）
- `approver`（`APPROVER`）
- `handler` / `handler2`（`HANDLER`）

---

## 快速启动

### 方式一：Docker Compose 一键启动全套环境（MySQL 8 + Redis 7 + RabbitMQ 3.13 + App）

```bash
docker compose up -d --build
```

启动后自动初始化表结构与种子数据，并开启 **Redis 缓存 + RabbitMQ SLA 延迟队列**：
- Swagger 文档：`http://localhost:8080/swagger-ui.html`
- RabbitMQ 控制台：`http://localhost:15672`（账号密码 `guest` / `guest`）
- 健康检查：`http://localhost:8080/actuator/health`

### 方式二：本地直跑（无需 Redis / RabbitMQ）

1. 导入 `workorder.sql` 到本地 MySQL 8：
   ```bash
   mysql -uroot -p --default-character-set=utf8mb4 < workorder.sql
   ```
2. 设置环境变量并启动（默认使用 Caffeine 本地缓存 + 日志事件降级）：
   ```bash
   export DB_USER=root
   export DB_PASSWORD=你的MySQL密码
   mvn spring-boot:run
   ```
3. 如需仅开启 Redis 缓存：
   ```bash
   mvn spring-boot:run -Dspring-boot.run.profiles=redis
   ```

---

## 测试与并发验证

### 运行全套自动化测试（44 个用例，无需外部中间件）

```bash
mvn test
```

测试覆盖：
- `WorkOrderStatusTest`（3 用例）：7×7=49 对全转移矩阵、`null` 边界、`fromCode` 校验
- `WorkOrderServiceImplTest`（16 用例）：合法流转全链路、非法状态跳转、CAS 409 冲突、RBAC 与水平隔离、SQL `OR/AND` 括号断言、`buildPageCacheKey` 防碰撞、`summary` 与删除约束
- `WorkOrderCacheBehaviorTest`（3 用例）：缓存命中不打库、缓存命中后仍校验申请人归属、空值不缓存、写后失效
- `CacheConfigSerializationTest`（2 用例）：Redis JSON 序列化往返（`LocalDateTime`、枚举、SLA 字段、`PageResult`）
- `WorkOrderControllerTest`（7 用例）：Spring Security 401/403、`@PreAuthorize`、`@Valid` 400、404、兜底 500 不泄露异常细节
- `UserServiceImplTest`（5 用例）：BCrypt 种子哈希校验、登录签发 JWT、注册强制 `APPLICANT` 与 409 冲突
- `SlaEscalationServiceTest`（3 用例）：SLA 升级、重复 `eventId` 幂等跳过、已处理工单跳过
- `WorkOrderIntegrationTest`（4 用例，H2 MySQL 模式）：端到端 JWT 流程、真实 SQL `OR/AND` 过滤、**10 线程并发审批 CAS 实测（1 成功 / 9 冲突）**、真实数据库 SLA 幂等升级
- `WorkOrderTransactionRollbackTest`（1 用例，H2 MySQL 模式）：写日志异常时工单状态与版本号整事务回滚

### 并发 CAS 与压测脚本

仓库 `scripts/` 目录提供了本地可复现的并发验证脚本（需先启动服务）：
- Windows PowerShell 10 线程并发抢审验证：
  ```powershell
  .\scripts\verify-concurrency.ps1 -BaseUrl http://localhost:8080 -Concurrency 10
  ```
- k6 读写压测脚本：
  ```bash
  k6 run scripts/k6-workorder.js
  ```
