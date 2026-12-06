-- 跆拳道馆销课签到管理系统 建库脚本（MySQL 8.0，utf8mb4）
-- 来源：docs/PRD.md 附录 B（权威）。执行方式：mysql -u用户 -p gym_lesson < V1__init.sql
-- 注意：超级管理员/演示账号由应用首次启动时通过 InitDataRunner 写入（BCrypt 哈希需代码生成），
--       此处不写死账号密码。

CREATE TABLE IF NOT EXISTS sys_user (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  username      VARCHAR(20)  NOT NULL COMMENT '登录手机号',
  password      VARCHAR(100) NOT NULL COMMENT 'BCrypt 哈希',
  real_name     VARCHAR(50)  NOT NULL COMMENT '姓名',
  role          VARCHAR(20)  NOT NULL COMMENT 'SUPER_ADMIN/BRANCH_ADMIN/COACH/STUDENT',
  branch_id     BIGINT       NOT NULL DEFAULT 1 COMMENT '所属分馆',
  coach_id      BIGINT       NULL COMMENT '教练档案ID（角色=COACH）',
  student_id    BIGINT       NULL COMMENT '学员档案ID（角色=STUDENT）',
  status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  must_change_pwd TINYINT    NOT NULL DEFAULT 1 COMMENT '首次登录强制改密',
  login_fail_cnt INT         NOT NULL DEFAULT 0,
  locked_until  DATETIME     NULL COMMENT '锁定截止时间',
  last_login_at DATETIME    NULL,
  created_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_username (username),
  KEY idx_role (role)
) COMMENT '系统账号';

CREATE TABLE IF NOT EXISTS gym_branch (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  name       VARCHAR(100) NOT NULL COMMENT '分馆名称',
  status     TINYINT NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) COMMENT '分馆';

CREATE TABLE IF NOT EXISTS coach (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id  BIGINT NOT NULL DEFAULT 1,
  name       VARCHAR(50) NOT NULL COMMENT '教练姓名',
  phone      VARCHAR(20) NOT NULL COMMENT '联系电话',
  status     TINYINT NOT NULL DEFAULT 1 COMMENT '1在职 0离职停用',
  remark     VARCHAR(255) DEFAULT '',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_branch (branch_id)
) COMMENT '教练员工';

CREATE TABLE IF NOT EXISTS student (
  id                  BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id           BIGINT       NOT NULL DEFAULT 1,
  name                VARCHAR(50)  NOT NULL,
  birth_date          DATE         NOT NULL,
  parent_phone        VARCHAR(20)  NOT NULL COMMENT '家长联系方式',
  account_phone       VARCHAR(20)  NULL COMMENT '学员端登录手机号（可开账号）',
  project             VARCHAR(20)  NOT NULL COMMENT '学习项目（字典）',
  lesson_count        INT          NOT NULL DEFAULT 0 COMMENT '剩余课时',
  expire_date        DATE         NOT NULL COMMENT '课时到期时间',
  lesson_type         VARCHAR(20)  NOT NULL COMMENT '课时类型（字典）',
  registration_price  DECIMAL(10,2) NOT NULL DEFAULT 0 COMMENT '报名价格',
  coach_id            BIGINT       NULL COMMENT '所属教练',
  remark              VARCHAR(500) DEFAULT '',
  is_archived         TINYINT      NOT NULL DEFAULT 0 COMMENT '归档（逻辑删除）',
  created_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at          DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_expire (expire_date),
  KEY idx_project (project),
  KEY idx_coach (coach_id),
  KEY idx_name (name),
  KEY idx_archived (is_archived)
) COMMENT '学员';

CREATE TABLE IF NOT EXISTS renewal_record (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id   BIGINT NOT NULL,
  price        DECIMAL(10,2) NOT NULL COMMENT '续费金额',
  lesson_count INT NOT NULL COMMENT '续费课时数',
  expire_date  DATE NULL COMMENT '新到期时间',
  remark       VARCHAR(500) DEFAULT '',
  operator_id  BIGINT NULL COMMENT '操作账号',
  renew_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_student (student_id),
  KEY idx_time (renew_time)
) COMMENT '续费记录';

CREATE TABLE IF NOT EXISTS consumption_record (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id   BIGINT NOT NULL,
  coach_id     BIGINT NULL COMMENT '任课教练',
  before_count INT NOT NULL COMMENT '消课前课时',
  after_count  INT NOT NULL COMMENT '消课后课时',
  lesson_type  VARCHAR(20) NOT NULL,
  project      VARCHAR(20) NOT NULL,
  operator_id  BIGINT NULL COMMENT '操作账号（批量消课）',
  source       VARCHAR(10) NOT NULL DEFAULT 'BATCH' COMMENT 'BATCH批量/SCAN扫码/IMPORT导入',
  session_id   BIGINT NULL COMMENT '课堂签到会话ID（扫码来源）',
  consume_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_student (student_id),
  KEY idx_time (consume_time),
  KEY idx_coach (coach_id),
  KEY idx_session (session_id)
) COMMENT '消课记录';

CREATE TABLE IF NOT EXISTS lesson_adjust_log (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id   BIGINT NOT NULL,
  delta        INT NOT NULL COMMENT '调整量（正负）',
  before_count INT NOT NULL,
  after_count  INT NOT NULL,
  reason       VARCHAR(255) NOT NULL COMMENT '调整原因',
  operator_id  BIGINT NULL,
  created_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_student (student_id)
) COMMENT '课时调整留痕';

CREATE TABLE IF NOT EXISTS lesson_session (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  token      VARCHAR(64) NOT NULL COMMENT '二维码令牌',
  coach_id   BIGINT NOT NULL COMMENT '发起教练',
  project    VARCHAR(20) NOT NULL,
  expire_at  DATETIME NOT NULL COMMENT '会话有效期',
  status     TINYINT NOT NULL DEFAULT 1 COMMENT '1进行中 0已结束',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_token (token)
) COMMENT '课堂签到会话';

CREATE TABLE IF NOT EXISTS operation_log (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  operator_id BIGINT NOT NULL,
  real_name   VARCHAR(50) NOT NULL,
  action      VARCHAR(50) NOT NULL COMMENT '动作标识',
  target      VARCHAR(100) DEFAULT '' COMMENT '操作对象摘要',
  detail      VARCHAR(500) DEFAULT '',
  ip          VARCHAR(50) DEFAULT '',
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_time (created_at),
  KEY idx_operator (operator_id)
) COMMENT '操作日志';

CREATE TABLE IF NOT EXISTS dict_item (
  id        BIGINT PRIMARY KEY AUTO_INCREMENT,
  dict_type VARCHAR(30) NOT NULL COMMENT 'PROJECT/LESSON_TYPE',
  label     VARCHAR(50) NOT NULL,
  sort      INT NOT NULL DEFAULT 0,
  status    TINYINT NOT NULL DEFAULT 1,
  UNIQUE KEY uk_type_label (dict_type, label)
) COMMENT '数据字典';

CREATE TABLE IF NOT EXISTS sys_config (
  config_key   VARCHAR(50) PRIMARY KEY,
  config_value VARCHAR(100) NOT NULL,
  remark       VARCHAR(200) DEFAULT '',
  updated_at   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) COMMENT '参数配置（预警阈值等）';

-- 初始基础数据（分馆/字典/阈值）。账号类初始数据由应用启动时 InitDataRunner 写入。
INSERT INTO gym_branch (id, name) VALUES (1, '默认总馆');
INSERT INTO dict_item (dict_type, label, sort) VALUES
  ('PROJECT','跆拳道',1),('PROJECT','跳绳',2),('PROJECT','中考体育',3),
  ('PROJECT','体适能',4),('PROJECT','篮球',5),('PROJECT','足球',6),
  ('PROJECT','羽毛球',7),('PROJECT','舞蹈',8),('PROJECT','美术',9),('PROJECT','音乐',10),
  ('LESSON_TYPE','1小时/次',1),('LESSON_TYPE','1.5小时/次',2);
INSERT INTO sys_config (config_key, config_value, remark) VALUES
  ('LOW_LESSON_THRESHOLD','3','课时预警阈值'),
  ('NEAR_EXPIRE_DAYS','7','临到期预警天数');
