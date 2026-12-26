# 校园设备维修工单审批系统

一个 Java 后端练习项目。做的是企业 OA 里真实在用的工单逻辑，不是图书借阅类练手项目：报修提交后，要经过审核、指派、处理、完成，每一步都校验状态、记录流转日志，非法流转直接返回 400。

## 技术栈

- Spring Boot 3.3.5
- MyBatis-Plus 3.5.7
- MySQL 8
- Java 17+
- Spring Cache + Redis（缓存：默认本地内存缓存，可切换 Redis，见下文）
- springdoc-openapi 2.6.0（Swagger 接口文档）
- JUnit 5 + Mockito（单元测试）

## 核心流程

```
SUBMITTED（待审核）→ APPROVED（已审核）→ ASSIGNED（已指派）→ IN_PROGRESS（处理中）→ DONE（已完成）
                  ↘ REJECTED（已驳回，需填写理由）
```

- 状态机校验：比如待审核的工单不能直接指派，会返回 `状态不允许流转：待审核 -> 已指派`
- 流转日志：每次状态变化写入 `work_order_log`，可查完整轨迹
- 事务：改状态和写日志在同一个事务里，要么都成功要么都回滚
- 角色：申请人（zhangsan）/ 审核员（lisi）/ 处理员（wangwu），种子数据在 `workorder.sql`
- 缓存：工单详情和分页列表走 Spring Cache，写操作（创建/流转/删除）时失效相关缓存

## 本地运行

1. 导入数据库：

   ```bash
   mysql -uroot -p --default-character-set=utf8mb4 demo < workorder.sql
   ```

   导入成功后有 3 个用户、2 张工单、5 条流转记录。

2. 设置环境变量（密码不写进代码）：

   ```bash
   export DB_USER=root
   export DB_PASSWORD=你的MySQL密码
   ```

3. 启动：

   ```bash
   mvn spring-boot:run
   ```

## 接口文档（Swagger）

启动后浏览器打开：

```
http://localhost:8080/swagger-ui.html
```

所有接口都能在页面上直接试调。OpenAPI JSON 原始地址：`http://localhost:8080/v3/api-docs`。

## 缓存：本地缓存与 Redis 切换

业务代码只写 Spring Cache 注解（`@Cacheable` / `@CacheEvict`），底层用哪种缓存由配置决定，代码不用改：

- **默认（不用装 Redis）**：`application.yml` 里 `spring.cache.type=simple`，用本地内存缓存（ConcurrentMapCache），直接 `mvn spring-boot:run` 就能跑通。
- **切到 Redis**：先在本机启动 Redis（默认端口 6379），再用 `redis` profile 启动：

  ```bash
  mvn spring-boot:run -Dspring-boot.run.profiles=redis
  ```

  对应配置在 `application-redis.yml`（`spring.cache.type=redis` + Redis 连接信息，可用环境变量 `REDIS_HOST` / `REDIS_PORT` 覆盖）。Redis 里存的是 JSON（带 10 分钟 TTL），可以用 `redis-cli keys "*"` 看到 `workOrderDetail::1` 这类 key。

缓存设计说明：

- 详情缓存 `workOrderDetail`：key 是工单 id，一条工单一份缓存；工单流转/删除时只失效这一条。
- 列表缓存 `workOrderList`：key 由页码、页大小和筛选条件（keyword/status/applicantId）拼成。一张工单改了状态，可能出现在很多个不同的列表 key 里，没法精确算出要删哪几个，所以写操作时把列表缓存整表清空（`allEntries=true`）。工单量不大时这样最简单、不会留脏数据，代价是写后列表要重新查一次才再命中缓存。
- 内部状态流转判断不走缓存、直查数据库，保证状态机判断用的是最新状态。

## 运行单元测试

```bash
mvn test
```

测试在 `src/test/java` 下，用 JUnit 5 + Mockito，Mapper 全部 Mock，不需要启动 MySQL / Redis：

- `WorkOrderServiceImplTest`：状态机合法流转（创建/审核/驳回/指派/处理/完成/全流程）、非法流转被拦（跳步、终态再流转等，抛 `BusinessException` 且不写库不写日志）、参数校验、查询与删除。
- `WorkOrderStatusTest`：状态流转规则本身（每步能去哪、终态、状态码映射）。

## 接口示例（Postman / Swagger 均可）

```http
POST /users/login
{"username":"zhangsan","password":"123456"}

POST /work-orders?applicantId=1
{"title":"实验室空调不制冷","description":"开了一小时还是热风","category":"设备","location":"实验楼201","priority":"HIGH"}

POST /work-orders/3/approve
{"operatorId":2,"remark":"情况属实"}

POST /work-orders/3/assign
{"operatorId":2,"handlerId":3}

POST /work-orders/3/start
{"operatorId":3}

POST /work-orders/3/finish
{"operatorId":3,"remark":"已更换电源，已开机正常"}

GET /work-orders/3
GET /work-orders/3/logs
DELETE /work-orders/3
```
