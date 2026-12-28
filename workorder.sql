-- 工单审批与 SLA 自动化平台建表 + 种子数据
-- 警告：本脚本会 DROP 并重建四张表，重复执行会清空已有数据，仅用于本地/Docker 初始化演示。
SET NAMES utf8mb4;
CREATE DATABASE IF NOT EXISTS demo DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE demo;

DROP TABLE IF EXISTS mq_consumed_event;
DROP TABLE IF EXISTS work_order_log;
DROP TABLE IF EXISTS work_order;
DROP TABLE IF EXISTS sys_user;

-- 用户表：3 个种子用户，密码均为 123456 的 BCrypt 哈希（仅演示账号，勿用于生产）
CREATE TABLE sys_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE COMMENT '登录名',
  password VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
  real_name VARCHAR(50) NOT NULL COMMENT '显示名称',
  role VARCHAR(20) NOT NULL COMMENT 'APPLICANT 申请人 / APPROVER 审核员 / HANDLER 处理员',
  phone VARCHAR(20) COMMENT '联系电话',
  create_time DATETIME NOT NULL COMMENT '创建时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 工单表：
-- status：10 待审核 / 20 待指派 / 30 已驳回 / 40 已指派 / 50 处理中 / 60 已完成 / 70 已取消
-- version：乐观锁版本号，配合 status CAS 条件更新双重防并发覆盖
-- sla_escalated / sla_deadline / escalated_at：SLA 超时自动升级状态与截止时间
-- deleted：逻辑删除标记，保证审计日志可追溯
CREATE TABLE work_order (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(200) NOT NULL COMMENT '标题',
  description TEXT NOT NULL COMMENT '问题描述',
  category VARCHAR(20) COMMENT '类别：水电 / 网络 / 设备 / 其他',
  location VARCHAR(100) COMMENT '地点',
  priority INT NOT NULL DEFAULT 2 COMMENT '优先级：1 低 2 一般 3 高 4 紧急',
  status INT NOT NULL COMMENT '状态码',
  applicant_id BIGINT NOT NULL COMMENT '申请人 id',
  handler_id BIGINT COMMENT '处理人 id，可空',
  reject_reason VARCHAR(500) COMMENT '驳回或取消理由',
  sla_deadline DATETIME COMMENT 'SLA 响应截止时间',
  sla_escalated TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否已触发 SLA 超时升级：0 否 1 是',
  escalated_at DATETIME COMMENT 'SLA 升级触发时间',
  version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  create_time DATETIME NOT NULL COMMENT '创建时间',
  update_time DATETIME NOT NULL COMMENT '更新时间',
  complete_time DATETIME COMMENT '完成时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 未删除 1 已删除',
  KEY idx_status_id (status, id),
  KEY idx_applicant_id (applicant_id),
  KEY idx_handler_id (handler_id),
  KEY idx_sla_deadline (sla_deadline, sla_escalated)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 流转审计日志表：每次状态变化或 SLA 升级写一行
CREATE TABLE work_order_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  work_order_id BIGINT NOT NULL COMMENT '工单 id',
  operator_id BIGINT COMMENT '操作人 id（系统自动 SLA 升级时为 NULL）',
  from_status INT COMMENT '原状态码，新建时可空',
  to_status INT NOT NULL COMMENT '新状态码',
  remark VARCHAR(500) COMMENT '备注',
  create_time DATETIME NOT NULL COMMENT '创建时间',
  KEY idx_work_order_id (work_order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- MQ 消费幂等去重表：以 event_id 主键约束防止 RabbitMQ 重复投递导致重复升级/重复通知
CREATE TABLE mq_consumed_event (
  event_id VARCHAR(64) PRIMARY KEY COMMENT '事件唯一 ID',
  consumer_name VARCHAR(64) NOT NULL COMMENT '消费者标识',
  work_order_id BIGINT NOT NULL COMMENT '关联工单 id',
  consumed_time DATETIME NOT NULL COMMENT '消费时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 种子用户（显式指定 id，重复导入结果一致）
INSERT INTO sys_user (id, username, password, real_name, role, phone, create_time) VALUES
(1, 'applicant', '$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW', '报修用户A', 'APPLICANT', '13800000001', NOW()),
(2, 'approver',  '$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW', '审核专员B', 'APPROVER',  '13800000002', NOW()),
(3, 'handler',   '$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW', '维修工程师C', 'HANDLER', '13800000003', NOW()),
(4, 'handler2',  '$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW', '维修工程师D', 'HANDLER', '13800000004', NOW());

-- 演示工单
INSERT INTO work_order (id, title, description, category, location, priority, status, applicant_id, handler_id, sla_deadline, sla_escalated, version, create_time, update_time, deleted) VALUES
(1, '信息楼302设备无法开机', '按电源没反应，指示灯不亮', '设备', '信息楼302', 3, 10, 1, NULL, DATE_ADD(NOW(), INTERVAL 30 MINUTE), 0, 0, NOW(), NOW(), 0),
(2, '综合楼201水管接头渗水', '卫生间水管接头漏水，地面有积水', '水电', '综合楼201', 4, 50, 1, 3, DATE_ADD(NOW(), INTERVAL 15 MINUTE), 0, 3, NOW(), NOW(), 0);

INSERT INTO work_order_log (id, work_order_id, operator_id, from_status, to_status, remark, create_time) VALUES
(1, 1, 1, NULL, 10, '提交工单', NOW()),
(2, 2, 1, NULL, 10, '提交工单', NOW()),
(3, 2, 2, 10, 20, '审核通过', NOW()),
(4, 2, 2, 20, 40, '指派给处理人 3', NOW()),
(5, 2, 3, 40, 50, '开始处理', NOW());
