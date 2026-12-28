DROP TABLE IF EXISTS mq_consumed_event;
DROP TABLE IF EXISTS work_order_log;
DROP TABLE IF EXISTS work_order;
DROP TABLE IF EXISTS sys_user;

CREATE TABLE sys_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(50) NOT NULL UNIQUE,
  password VARCHAR(100) NOT NULL,
  real_name VARCHAR(50) NOT NULL,
  role VARCHAR(20) NOT NULL,
  phone VARCHAR(20),
  create_time TIMESTAMP NOT NULL
);

CREATE TABLE work_order (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(200) NOT NULL,
  description CLOB NOT NULL,
  category VARCHAR(20),
  location VARCHAR(100),
  priority INT NOT NULL DEFAULT 2,
  status INT NOT NULL,
  applicant_id BIGINT NOT NULL,
  handler_id BIGINT,
  reject_reason VARCHAR(500),
  sla_deadline TIMESTAMP,
  sla_escalated BOOLEAN NOT NULL DEFAULT FALSE,
  escalated_at TIMESTAMP,
  version INT NOT NULL DEFAULT 0,
  create_time TIMESTAMP NOT NULL,
  update_time TIMESTAMP NOT NULL,
  complete_time TIMESTAMP,
  deleted INT NOT NULL DEFAULT 0
);

CREATE TABLE work_order_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  work_order_id BIGINT NOT NULL,
  operator_id BIGINT,
  from_status INT,
  to_status INT NOT NULL,
  remark VARCHAR(500),
  create_time TIMESTAMP NOT NULL
);

CREATE TABLE mq_consumed_event (
  event_id VARCHAR(64) PRIMARY KEY,
  consumer_name VARCHAR(64) NOT NULL,
  work_order_id BIGINT NOT NULL,
  consumed_time TIMESTAMP NOT NULL
);

CREATE INDEX idx_status_id ON work_order (status, id);
CREATE INDEX idx_applicant_id ON work_order (applicant_id);
CREATE INDEX idx_handler_id ON work_order (handler_id);
CREATE INDEX idx_work_order_id ON work_order_log (work_order_id);
