-- V4：积分功能（PRD V1.4 / 4.13 FR-15）。
-- 作用：student 增加积分余额列 point_count 与每日上课积分发放日列 last_point_reward_date；新建积分流水表 point_log。
-- 适用范围：所有库统一按 V1 → V2 → V3 → V4 顺序执行。
--   - 新装环境：deploy/release.sh --init 自动执行全部脚本，无需手工处理；
--   - 已建库（服务器与本地开发库）：发布新版前手工执行一次本脚本。
-- 执行时机：必须在发布新版 jar 之前。新版代码读写 student.point_count 等列，列不存在时学员查询会报错；
--   反过来，新增列带默认值、新表相互独立，旧版 jar 不读这些列，提前执行不影响正在运行的旧版。
-- 服务器执行方式（发布前）：mysql --default-character-set=utf8mb4 gym_lesson < /opt/gym/deploy/db/V4__add_points.sql
-- 对旧版本代码向后兼容，回滚旧版 jar 无需还原数据库。
-- 非幂等：重复执行会报「Duplicate column name」「Table 'point_log' already exists」，说明已经执行过，可忽略。

ALTER TABLE student
  ADD COLUMN point_count INT NOT NULL DEFAULT 0 COMMENT '积分余额（实时）' AFTER lesson_count,
  ADD COLUMN last_point_reward_date DATE NULL COMMENT '最近一次发放每日上课积分的日期（同一天只发一次）' AFTER point_count;

CREATE TABLE point_log (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id    BIGINT NOT NULL,
  delta         INT NOT NULL COMMENT '积分变动（正=增加，负=消耗）',
  before_count  INT NOT NULL COMMENT '变动前积分',
  after_count   INT NOT NULL COMMENT '变动后积分',
  type          VARCHAR(20) NOT NULL COMMENT 'DAILY_REWARD 每日上课奖励 / MANUAL 手工增加',
  remark        VARCHAR(255) DEFAULT '',
  operator_id   BIGINT NULL COMMENT '操作账号（为空=系统）',
  record_id     BIGINT NULL COMMENT '关联的消课记录ID（上课奖励）',
  reward_date   DATE NULL COMMENT '上课奖励对应的自然日（手工增加为空）',
  created_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_student (student_id),
  KEY idx_time (created_at),
  UNIQUE KEY uk_point_daily_reward (student_id, reward_date)
) COMMENT '积分流水';
