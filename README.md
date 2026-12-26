# 校园设备维修工单审批系统

新疆大学软件工程大三学生郭增涛的 Java 后端练习项目。做的是企业 OA 里真实在用的工单逻辑，不是图书借阅类练手项目：报修提交后，要经过审核、指派、处理、完成，每一步都校验状态、记录流转日志，非法流转直接返回 400。

## 技术栈

- Spring Boot 3.3.5
- MyBatis-Plus 3.5.7
- MySQL 8
- Java 17+（本机 Java 25 可运行）

## 核心流程

```
SUBMITTED（待审核）→ APPROVED（已审核）→ ASSIGNED（已指派）→ IN_PROGRESS（处理中）→ DONE（已完成）
                  ↘ REJECTED（已驳回，需填写理由）
```

- 状态机校验：比如待审核的工单不能直接指派，会返回 `状态不允许流转：待审核 -> 已指派`
- 流转日志：每次状态变化写入 `work_order_log`，可查完整轨迹
- 事务：改状态和写日志在同一个事务里，要么都成功要么都回滚
- 角色：申请人（zhangsan）/ 审核员（lisi）/ 处理员（wangwu），种子数据在 `workorder.sql`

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

## 接口示例（Postman）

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

GET /work-orders/3/logs
```

完整流程已在本地验证通过：SUBMITTED → APPROVED → ASSIGNED → IN_PROGRESS → DONE。
