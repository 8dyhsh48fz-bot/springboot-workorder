SET NAMES utf8mb4;
USE demo;

-- 用户表：3 个种子用户，密码都是 123456（学习用明文，后面再学加密）
CREATE TABLE IF NOT EXISTS sys_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE COMMENT '登录名',
  password VARCHAR(100) NOT NULL COMMENT '密码（学习阶段明文）',
  real_name VARCHAR(50) NOT NULL COMMENT '姓名',
  role VARCHAR(20) NOT NULL COMMENT 'APPLICANT 申请人 / APPROVER 审核员 / HANDLER 处理员',
  phone VARCHAR(20) COMMENT '电话',
  create_time DATETIME COMMENT '创建时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 工单表：status 存枚举的 code（10 待审核，20 待指派，30 已驳回，40 已指派，50 处理中，60 已完成）
CREATE TABLE IF NOT EXISTS work_order (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(200) NOT NULL COMMENT '标题',
  description TEXT NOT NULL COMMENT '问题描述',
  category VARCHAR(20) COMMENT '类别：水电 / 网络 / 设备 / 其他',
  location VARCHAR(100) COMMENT '地点',
  priority INT COMMENT '优先级：1 低 2 一般 3 高 4 紧急',
  status INT NOT NULL COMMENT '状态码',
  applicant_id BIGINT COMMENT '申请人 id',
  handler_id BIGINT COMMENT '处理人 id，可空',
  reject_reason VARCHAR(500) COMMENT '驳回理由',
  create_time DATETIME COMMENT '创建时间',
  update_time DATETIME COMMENT '更新时间',
  complete_time DATETIME COMMENT '完成时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 流转记录表：每次改状态记一行
CREATE TABLE IF NOT EXISTS work_order_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  work_order_id BIGINT NOT NULL COMMENT '工单 id',
  operator_id BIGINT COMMENT '操作人 id',
  from_status INT COMMENT '改之前的状态码，可空（新建时）',
  to_status INT NOT NULL COMMENT '改之后的状态码',
  remark VARCHAR(500) COMMENT '备注',
  create_time DATETIME COMMENT '创建时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

DELETE FROM sys_user;
DELETE FROM work_order;
DELETE FROM work_order_log;

INSERT INTO sys_user (username, password, real_name, role, phone, create_time) VALUES
('zhangsan', '123456', '张三', 'APPLICANT', '13800000001', NOW()),
('lisi', '123456', '李四', 'APPROVER', '13800000002', NOW()),
('wangwu', '123456', '王五', 'HANDLER', '13800000003', NOW());

-- 1 号工单：待审核；2 号工单：处理中（演示一条完整的流转记录）
INSERT INTO work_order (title, description, category, location, priority, status, applicant_id, handler_id, create_time, update_time) VALUES
('信息楼302电脑无法开机', '按电源没反应，指示灯不亮', '设备', '信息楼302', 3, 10, 1, NULL, NOW(), NOW()),
('宿舍3号楼水管漏水', '卫生间水管接头漏水，地面有积水', '水电', '宿舍3号楼201', 4, 50, 1, 3, NOW(), NOW());

INSERT INTO work_order_log (work_order_id, operator_id, from_status, to_status, remark, create_time) VALUES
(1, 1, NULL, 10, '提交工单', NOW()),
(2, 1, NULL, 10, '提交工单', NOW()),
(2, 2, 10, 20, '审核通过', NOW()),
(2, 2, 20, 40, '指派给处理人 3', NOW()),
(2, 3, 40, 50, '开始处理', NOW());
