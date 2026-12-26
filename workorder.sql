-- 工单审批系统建表 + 种子数据
-- 警告：本脚本会 DROP 并重建三张表，重复执行会清空已有数据，只用于本地初始化/演示。
-- 用法：mysql -uroot -p --default-character-set=utf8mb4 demo < workorder.sql
SET NAMES utf8mb4;
USE demo;

DROP TABLE IF EXISTS work_order_log;
DROP TABLE IF EXISTS work_order;
DROP TABLE IF EXISTS sys_user;

-- 用户表：3 个种子用户，密码均为 123456 的 BCrypt 哈希（仅演示账号，勿用于生产）
CREATE TABLE sys_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE COMMENT '登录名',
  password VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希',
  real_name VARCHAR(50) NOT NULL COMMENT '姓名',
  role VARCHAR(20) NOT NULL COMMENT 'APPLICANT 申请人 / APPROVER 审核员 / HANDLER 处理员',
  phone VARCHAR(20) COMMENT '电话',
  create_time DATETIME COMMENT '创建时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 工单表：status 存枚举的 code（10 待审核，20 待指派，30 已驳回，40 已指派，50 处理中，60 已完成）
-- deleted 为逻辑删除标记：0 未删除，1 已删除，查询自动过滤已删除行
CREATE TABLE work_order (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(200) NOT NULL COMMENT '标题',
  description TEXT NOT NULL COMMENT '问题描述',
  category VARCHAR(20) COMMENT '类别：水电 / 网络 / 设备 / 其他',
  location VARCHAR(100) COMMENT '地点',
  priority INT COMMENT '优先级：1 低 2 一般 3 高 4 紧急',
  status INT NOT NULL COMMENT '状态码',
  applicant_id BIGINT NOT NULL COMMENT '申请人 id',
  handler_id BIGINT COMMENT '处理人 id，可空',
  reject_reason VARCHAR(500) COMMENT '驳回理由',
  create_time DATETIME COMMENT '创建时间',
  update_time DATETIME COMMENT '更新时间',
  complete_time DATETIME COMMENT '完成时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0 未删除 1 已删除',
  KEY idx_status_id (status, id),
  KEY idx_applicant_id (applicant_id),
  KEY idx_handler_id (handler_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 流转记录表：每次改状态记一行，审计追溯用
CREATE TABLE work_order_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  work_order_id BIGINT NOT NULL COMMENT '工单 id',
  operator_id BIGINT COMMENT '操作人 id',
  from_status INT COMMENT '改之前的状态码，可空（新建时）',
  to_status INT NOT NULL COMMENT '改之后的状态码',
  remark VARCHAR(500) COMMENT '备注',
  create_time DATETIME COMMENT '创建时间',
  KEY idx_work_order_id (work_order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 种子用户（显式指定 id，重复导入结果一致）：1 申请人 / 2 审核员 / 3 处理员
INSERT INTO sys_user (id, username, password, real_name, role, phone, create_time) VALUES
(1, 'zhangsan', '$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW', '张三', 'APPLICANT', '13800000001', NOW()),
(2, 'lisi',     '$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW', '李四', 'APPROVER',  '13800000002', NOW()),
(3, 'wangwu',   '$2b$10$RAoPHOCe6QkEjnDQspajc.YHBvAAeIr6hGpJqLtHIN9GX/Sz0hWDW', '王五', 'HANDLER',   '13800000003', NOW());

-- 1 号工单：待审核；2 号工单：处理中（演示一条完整的流转记录）
INSERT INTO work_order (id, title, description, category, location, priority, status, applicant_id, handler_id, create_time, update_time, deleted) VALUES
(1, '信息楼302电脑无法开机', '按电源没反应，指示灯不亮', '设备', '信息楼302', 3, 10, 1, NULL, NOW(), NOW(), 0),
(2, '宿舍3号楼水管漏水', '卫生间水管接头漏水，地面有积水', '水电', '宿舍3号楼201', 4, 50, 1, 3, NOW(), NOW(), 0);

INSERT INTO work_order_log (id, work_order_id, operator_id, from_status, to_status, remark, create_time) VALUES
(1, 1, 1, NULL, 10, '提交工单', NOW()),
(2, 2, 1, NULL, 10, '提交工单', NOW()),
(3, 2, 2, 10, 20, '审核通过', NOW()),
(4, 2, 2, 20, 40, '指派给处理人 3', NOW()),
(5, 2, 3, 40, 50, '开始处理', NOW());
