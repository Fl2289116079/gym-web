-- H2（MySQL 兼容模式）测试库结构：与 db/migration/ 下全部脚本按序执行后的表结构等价
-- （V1 建表 + V2 起的增量变更；有新脚本时同步维护本文件），
-- 去掉 MySQL 专有语法（COMMENT/ON UPDATE/KEY idx）以便 H2 解析。
-- 基础数据与初始账号由 InitDataRunner 幂等写入。

CREATE TABLE IF NOT EXISTS sys_user (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  username      VARCHAR(50)  NOT NULL,
  password      VARCHAR(100) NOT NULL,
  real_name     VARCHAR(50)  NOT NULL,
  role          VARCHAR(20)  NOT NULL,
  branch_id     BIGINT       NOT NULL DEFAULT 1,
  coach_id      BIGINT       NULL,
  student_id    BIGINT       NULL,
  status        TINYINT      NOT NULL DEFAULT 1,
  -- 超管删除账号的标记（V7）：不做物理删除，历史记录仍要按 ID 取到姓名
  is_deleted    TINYINT      NOT NULL DEFAULT 0,
  login_fail_cnt INT         NOT NULL DEFAULT 0,
  locked_until  DATETIME     NULL,
  last_login_at DATETIME    NULL,
  created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_username UNIQUE (username)
);
CREATE INDEX IF NOT EXISTS idx_user_role ON sys_user (role);

CREATE TABLE IF NOT EXISTS gym_branch (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  name       VARCHAR(100) NOT NULL,
  status     TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS coach (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id  BIGINT NOT NULL DEFAULT 1,
  name       VARCHAR(50) NOT NULL,
  phone      VARCHAR(20) NOT NULL,
  status     TINYINT NOT NULL DEFAULT 1,
  -- 随教练账号删除标记（V7）
  is_deleted TINYINT NOT NULL DEFAULT 0,
  remark     VARCHAR(255) DEFAULT '',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_coach_branch ON coach (branch_id);

CREATE TABLE IF NOT EXISTS student (
  id                  BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id           BIGINT       NOT NULL DEFAULT 1,
  name                VARCHAR(50)  NOT NULL,
  birth_date          DATE         NULL,
  parent_phone        VARCHAR(20)  NOT NULL,
  card_no             VARCHAR(50)  NULL,
  gender              VARCHAR(10)  NULL,
  account_phone       VARCHAR(20)  NULL,
  project             VARCHAR(20)  NULL,
  lesson_count        DECIMAL(6,1) NOT NULL DEFAULT 0,
  unlimited           TINYINT      NOT NULL DEFAULT 0,
  point_count         INT          NOT NULL DEFAULT 0,
  last_point_reward_date DATE      NULL,
  expire_date         DATE         NULL,
  lesson_type         VARCHAR(20)  NULL,
  registration_price  DECIMAL(10,2) NOT NULL DEFAULT 0,
  coach_id            BIGINT       NULL,
  remark              VARCHAR(500) DEFAULT '',
  is_archived         TINYINT      NOT NULL DEFAULT 0,
  created_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_student_expire ON student (expire_date);
CREATE INDEX IF NOT EXISTS idx_student_project ON student (project);
CREATE INDEX IF NOT EXISTS idx_student_coach ON student (coach_id);
CREATE INDEX IF NOT EXISTS idx_student_name ON student (name);
CREATE INDEX IF NOT EXISTS idx_student_archived ON student (is_archived);

CREATE TABLE IF NOT EXISTS renewal_record (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id   BIGINT NOT NULL,
  -- 所属分馆（V8）
  branch_id    BIGINT NOT NULL DEFAULT 1,
  price        DECIMAL(10,2) NOT NULL,
  lesson_count DECIMAL(6,1) NOT NULL,
  unlimited    TINYINT NULL,
  expire_date  DATE NULL,
  remark       VARCHAR(500) DEFAULT '',
  operator_id  BIGINT NULL,
  renew_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_renewal_student ON renewal_record (student_id);
CREATE INDEX IF NOT EXISTS idx_renewal_branch ON renewal_record (branch_id);
CREATE INDEX IF NOT EXISTS idx_renewal_time ON renewal_record (renew_time);

CREATE TABLE IF NOT EXISTS consumption_record (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id   BIGINT NOT NULL,
  -- 所属分馆与自动签到对应的课次（V8）
  branch_id          BIGINT NOT NULL DEFAULT 1,
  schedule_lesson_id BIGINT NULL,
  coach_id     BIGINT NULL,
  before_count DECIMAL(6,1) NOT NULL,
  after_count  DECIMAL(6,1) NOT NULL,
  lesson_count DECIMAL(6,1) NOT NULL DEFAULT 1,
  lesson_type  VARCHAR(20) NOT NULL,
  project      VARCHAR(20) NOT NULL,
  operator_id  BIGINT NULL,
  source       VARCHAR(10) NOT NULL DEFAULT 'BATCH',
  session_id   BIGINT NULL,
  consume_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_record_student ON consumption_record (student_id);
CREATE INDEX IF NOT EXISTS idx_record_branch ON consumption_record (branch_id);
CREATE INDEX IF NOT EXISTS idx_record_lesson ON consumption_record (schedule_lesson_id);
CREATE INDEX IF NOT EXISTS idx_record_time ON consumption_record (consume_time);
CREATE INDEX IF NOT EXISTS idx_record_coach ON consumption_record (coach_id);
CREATE INDEX IF NOT EXISTS idx_record_session ON consumption_record (session_id);

CREATE TABLE IF NOT EXISTS lesson_adjust_log (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id   BIGINT NOT NULL,
  -- 所属分馆（V8）
  branch_id    BIGINT NOT NULL DEFAULT 1,
  delta        DECIMAL(6,1) NOT NULL,
  before_count DECIMAL(6,1) NOT NULL,
  after_count  DECIMAL(6,1) NOT NULL,
  reason       VARCHAR(255) NOT NULL,
  operator_id  BIGINT NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_adjust_student ON lesson_adjust_log (student_id);
CREATE INDEX IF NOT EXISTS idx_adjust_branch ON lesson_adjust_log (branch_id);

CREATE TABLE IF NOT EXISTS point_log (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id    BIGINT NOT NULL,
  -- 所属分馆（V8）
  branch_id     BIGINT NOT NULL DEFAULT 1,
  delta         INT NOT NULL,
  before_count  INT NOT NULL,
  after_count   INT NOT NULL,
  type          VARCHAR(20) NOT NULL,
  remark        VARCHAR(255) DEFAULT '',
  operator_id   BIGINT NULL,
  record_id     BIGINT NULL,
  reward_date   DATE NULL,
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_point_daily_reward UNIQUE (student_id, reward_date)
);
CREATE INDEX IF NOT EXISTS idx_point_log_student ON point_log (student_id);
CREATE INDEX IF NOT EXISTS idx_point_log_time ON point_log (created_at);
CREATE INDEX IF NOT EXISTS idx_point_log_branch ON point_log (branch_id);

-- 课堂签到会话：功能已于 v1.2.0 下线，表保留（与迁移脚本执行后的线上结构保持等价），代码不再读写
CREATE TABLE IF NOT EXISTS lesson_session (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  token      VARCHAR(64) NOT NULL,
  coach_id   BIGINT NOT NULL,
  project    VARCHAR(20) NOT NULL,
  expire_at  DATETIME NOT NULL,
  status     TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_token UNIQUE (token)
);

CREATE TABLE IF NOT EXISTS course_schedule (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id   BIGINT NOT NULL DEFAULT 1,
  coach_id    BIGINT NOT NULL,
  project     VARCHAR(20) NOT NULL,
  lesson_date DATE NOT NULL,
  start_time  TIME NOT NULL,
  end_time    TIME NULL,
  operator_id BIGINT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_schedule_date ON course_schedule (lesson_date);
CREATE INDEX IF NOT EXISTS idx_schedule_coach ON course_schedule (coach_id);

CREATE TABLE IF NOT EXISTS course_schedule_student (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  schedule_id BIGINT NOT NULL,
  student_id  BIGINT NOT NULL,
  CONSTRAINT uk_schedule_student UNIQUE (schedule_id, student_id)
);
CREATE INDEX IF NOT EXISTS idx_css_student ON course_schedule_student (student_id);

CREATE TABLE IF NOT EXISTS operation_log (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  -- 系统自动执行的动作没有登录人，操作人允许为空（V5）
  operator_id BIGINT NULL,
  -- 操作人所属分馆（V8）
  branch_id   BIGINT NOT NULL DEFAULT 1,
  real_name   VARCHAR(50) NOT NULL,
  action      VARCHAR(50) NOT NULL,
  target      VARCHAR(100) DEFAULT '',
  detail      VARCHAR(500) DEFAULT '',
  ip          VARCHAR(50) DEFAULT '',
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_log_time ON operation_log (created_at);
CREATE INDEX IF NOT EXISTS idx_log_operator ON operation_log (operator_id);
CREATE INDEX IF NOT EXISTS idx_log_branch ON operation_log (branch_id);

CREATE TABLE IF NOT EXISTS dict_item (
  id        BIGINT PRIMARY KEY AUTO_INCREMENT,
  dict_type VARCHAR(30) NOT NULL,
  label     VARCHAR(50) NOT NULL,
  sort      INT NOT NULL DEFAULT 0,
  status    TINYINT NOT NULL DEFAULT 1,
  CONSTRAINT uk_type_label UNIQUE (dict_type, label)
);

CREATE TABLE IF NOT EXISTS sys_config (
  config_key   VARCHAR(50) PRIMARY KEY,
  config_value VARCHAR(100) NOT NULL,
  remark       VARCHAR(200) DEFAULT '',
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS point_preset (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id  BIGINT      NOT NULL DEFAULT 1,
  name       VARCHAR(50) NOT NULL,
  delta      INT         NOT NULL,
  sort       INT         NOT NULL DEFAULT 0,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_point_preset_branch ON point_preset (branch_id);

CREATE TABLE IF NOT EXISTS student_backup_log (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  backup_month  CHAR(7)      NOT NULL,
  -- 所属分馆（V8）
  branch_id     BIGINT       NOT NULL DEFAULT 1,
  file_name     VARCHAR(120) NOT NULL,
  folder_name   VARCHAR(120) DEFAULT '',
  student_count INT          NOT NULL DEFAULT 0,
  operator_id   BIGINT       NULL,
  operator_name VARCHAR(50)  NOT NULL DEFAULT '',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_backup_month ON student_backup_log (backup_month);
CREATE INDEX IF NOT EXISTS idx_backup_created ON student_backup_log (created_at);
CREATE INDEX IF NOT EXISTS idx_backup_branch ON student_backup_log (branch_id);

CREATE TABLE IF NOT EXISTS data_snapshot (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  version_tag   VARCHAR(30)  NOT NULL,
  title         VARCHAR(120) NOT NULL,
  trigger_type  VARCHAR(20)  NOT NULL DEFAULT 'VERSION',
  summary_json  VARCHAR(500) DEFAULT '',
  payload_json  CLOB         NOT NULL,
  operator_name VARCHAR(50)  NOT NULL DEFAULT '系统',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_snapshot_created ON data_snapshot (created_at);

-- 学员与教练的多对多归属（V7 / v1.4.0）：一名学员可同时指派给多名教练
CREATE TABLE IF NOT EXISTS student_coach (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT   NOT NULL,
  -- 所属分馆，随学员（V8）
  branch_id  BIGINT   NOT NULL DEFAULT 1,
  coach_id   BIGINT   NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_student_coach UNIQUE (student_id, coach_id)
);
CREATE INDEX IF NOT EXISTS idx_sc_coach ON student_coach (coach_id);
CREATE INDEX IF NOT EXISTS idx_sc_branch ON student_coach (branch_id);

-- ============ V8（v1.5.0）：班级课表、课次自动签到、请假、约课候补、通知 ============
-- 时间列用 TIME，周几用 1–7（周一=1）；班级唯一索引保证同一名教练同一周几同一开始时间只有一个班

CREATE TABLE IF NOT EXISTS schedule_class (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id    BIGINT       NOT NULL DEFAULT 1,
  coach_id     BIGINT       NOT NULL,
  project      VARCHAR(20)  NOT NULL,
  weekday      TINYINT      NOT NULL,
  start_time   TIME         NOT NULL,
  end_time     TIME         NOT NULL,
  capacity     INT          NULL,
  status       TINYINT      NOT NULL DEFAULT 1,
  valid_from   DATE         NOT NULL,
  valid_until  DATE         NULL,
  remark       VARCHAR(255) DEFAULT '',
  operator_id  BIGINT       NULL,
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_class_slot UNIQUE (branch_id, coach_id, weekday, start_time)
);
CREATE INDEX IF NOT EXISTS idx_class_branch ON schedule_class (branch_id, status);
CREATE INDEX IF NOT EXISTS idx_class_coach ON schedule_class (coach_id);

CREATE TABLE IF NOT EXISTS schedule_class_student (
  id          BIGINT   PRIMARY KEY AUTO_INCREMENT,
  branch_id   BIGINT   NOT NULL DEFAULT 1,
  class_id    BIGINT   NOT NULL,
  student_id  BIGINT   NOT NULL,
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_class_student UNIQUE (class_id, student_id)
);
CREATE INDEX IF NOT EXISTS idx_cs_student ON schedule_class_student (student_id);

CREATE TABLE IF NOT EXISTS schedule_lesson (
  id           BIGINT      PRIMARY KEY AUTO_INCREMENT,
  branch_id    BIGINT      NOT NULL DEFAULT 1,
  class_id     BIGINT      NOT NULL,
  lesson_date  DATE        NOT NULL,
  start_time   TIME        NOT NULL,
  end_time     TIME        NOT NULL,
  status       VARCHAR(10) NOT NULL DEFAULT 'PENDING',
  processed_at DATETIME    NULL,
  created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_lesson UNIQUE (class_id, lesson_date)
);
CREATE INDEX IF NOT EXISTS idx_lesson_date ON schedule_lesson (lesson_date);

CREATE TABLE IF NOT EXISTS schedule_lesson_student (
  id             BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id      BIGINT       NOT NULL DEFAULT 1,
  lesson_id      BIGINT       NOT NULL,
  class_id       BIGINT       NOT NULL,
  student_id     BIGINT       NOT NULL,
  lesson_date    DATE         NOT NULL,
  source         VARCHAR(10)  NOT NULL,
  status         VARCHAR(12)  NOT NULL,
  consumption_id BIGINT       NULL,
  message        VARCHAR(100) DEFAULT '',
  created_at     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_lesson_student UNIQUE (lesson_id, student_id)
);
CREATE INDEX IF NOT EXISTS idx_ls_student_date ON schedule_lesson_student (student_id, lesson_date);

CREATE TABLE IF NOT EXISTS schedule_leave (
  id          BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id   BIGINT       NOT NULL DEFAULT 1,
  class_id    BIGINT       NOT NULL,
  student_id  BIGINT       NOT NULL,
  lesson_date DATE         NOT NULL,
  reason      VARCHAR(100) DEFAULT '',
  status      VARCHAR(10)  NOT NULL DEFAULT 'PENDING',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_leave UNIQUE (class_id, student_id, lesson_date)
);
CREATE INDEX IF NOT EXISTS idx_leave_class_date ON schedule_leave (class_id, lesson_date);

CREATE TABLE IF NOT EXISTS schedule_booking (
  id            BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id     BIGINT       NOT NULL DEFAULT 1,
  student_id    BIGINT       NOT NULL,
  to_class_id   BIGINT       NOT NULL,
  from_class_id BIGINT       NULL,
  lesson_date   DATE         NOT NULL,
  type          VARCHAR(10)  NOT NULL,
  status        VARCHAR(12)  NOT NULL,
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT uk_booking UNIQUE (student_id, to_class_id, lesson_date)
);
CREATE INDEX IF NOT EXISTS idx_booking_class_date ON schedule_booking (to_class_id, lesson_date);
CREATE INDEX IF NOT EXISTS idx_booking_student ON schedule_booking (student_id);

CREATE TABLE IF NOT EXISTS notification (
  id         BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id BIGINT       NOT NULL DEFAULT 1,
  user_id    BIGINT       NOT NULL,
  type       VARCHAR(20)  NOT NULL,
  title      VARCHAR(100) NOT NULL,
  content    VARCHAR(255) NOT NULL DEFAULT '',
  link       VARCHAR(100) DEFAULT '',
  is_read    TINYINT      NOT NULL DEFAULT 0,
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_notify_user ON notification (user_id, is_read, id);
CREATE INDEX IF NOT EXISTS idx_notify_branch ON notification (branch_id);
