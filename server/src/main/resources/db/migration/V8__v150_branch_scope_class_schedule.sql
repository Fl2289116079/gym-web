-- V8：v1.5.0 需求变更（V5.0 需求文档，PRD V2.1），两组数据层变更合一。
-- 作用：
--   1) 分馆数据隔离：此前只有档案表带 branch_id，各类流水表没有。给学员归属的流水表补上 branch_id，
--      并按学员 / 账号回填；新版在数据层按登录人所属分馆自动过滤（超管不过滤，看全部）。
--   2) 班级课表：排课由「某天的一节课」改为「每周固定时间上课的班级」，据此在每天下课后自动签到。
--      schedule_class           班列（周几、起止时间、课程类型、教练、最高人数）
--      schedule_class_student   班级的固定学员
--      schedule_lesson          课次（某班某天的一节课；下课后由系统生成并自动签到，唯一索引保证只处理一次）
--      schedule_lesson_student  课次的逐人签到结果
--      schedule_leave           请假
--      schedule_booking         约课 / 候补（临时调到课表里的其它班级）
--      notification             站内通知（教练端：请假、新约课；学员端：候补补进等）
--      consumption_record 加 branch_id、schedule_lesson_id（自动签到来源 AUTO 的记录指回课次）
-- 旧排课表 course_schedule / course_schedule_student 保留但新版不再读写：存量排课不自动转成每周循环的班级
-- （旧数据是按天排的测试课，转过去会让系统按周自动扣课时），升级后在「排课」页按新方式重新排课即可。
-- 适用范围：所有库按 V1 → … → V8 顺序执行。
--   - 新装环境：deploy/release.sh --init 自动执行全部脚本；
--   - 已建库（服务器与本地开发库）：发布新版前手工执行一次本脚本。
-- 执行时机：必须在发布新版 jar 之前。新版读写上述新增列与表；对旧版 jar 向后兼容（新增列带默认值、新表独立），
-- 回滚旧版 jar 无需还原数据库。
-- 服务器执行方式（发布前）：mysql --default-character-set=utf8mb4 gym_lesson < /opt/gym/deploy/db/V8__v150_branch_scope_class_schedule.sql
-- 非幂等：重复执行会报「Duplicate column name」「Table '...' already exists」，说明已经执行过。

-- ============ 1) 分馆数据隔离 ============

ALTER TABLE renewal_record
  ADD COLUMN branch_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属分馆' AFTER student_id,
  ADD KEY idx_renewal_branch (branch_id);

ALTER TABLE consumption_record
  ADD COLUMN branch_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属分馆' AFTER student_id,
  ADD COLUMN schedule_lesson_id BIGINT NULL COMMENT '自动签到对应的课次（schedule_lesson.id）；手工消课为空' AFTER session_id,
  ADD KEY idx_record_branch (branch_id),
  ADD KEY idx_record_lesson (schedule_lesson_id);

ALTER TABLE lesson_adjust_log
  ADD COLUMN branch_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属分馆' AFTER student_id,
  ADD KEY idx_adjust_branch (branch_id);

ALTER TABLE point_log
  ADD COLUMN branch_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属分馆' AFTER student_id,
  ADD KEY idx_point_log_branch (branch_id);

ALTER TABLE student_backup_log
  ADD COLUMN branch_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属分馆' AFTER backup_month,
  ADD KEY idx_backup_branch (branch_id);

ALTER TABLE operation_log
  ADD COLUMN branch_id BIGINT NOT NULL DEFAULT 1 COMMENT '操作人所属分馆' AFTER operator_id,
  ADD KEY idx_log_branch (branch_id);

ALTER TABLE student_coach
  ADD COLUMN branch_id BIGINT NOT NULL DEFAULT 1 COMMENT '所属分馆（随学员）' AFTER student_id,
  ADD KEY idx_sc_branch (branch_id);

-- 回填：流水表的分馆取学员（或操作账号）的分馆。此前所有数据都在同一分馆，回填不改变归属
UPDATE renewal_record r JOIN student s ON s.id = r.student_id
SET r.branch_id = s.branch_id WHERE r.branch_id <> s.branch_id;
UPDATE consumption_record r JOIN student s ON s.id = r.student_id
SET r.branch_id = s.branch_id WHERE r.branch_id <> s.branch_id;
UPDATE lesson_adjust_log r JOIN student s ON s.id = r.student_id
SET r.branch_id = s.branch_id WHERE r.branch_id <> s.branch_id;
UPDATE point_log r JOIN student s ON s.id = r.student_id
SET r.branch_id = s.branch_id WHERE r.branch_id <> s.branch_id;
UPDATE student_coach r JOIN student s ON s.id = r.student_id
SET r.branch_id = s.branch_id WHERE r.branch_id <> s.branch_id;
UPDATE operation_log l JOIN sys_user u ON u.id = l.operator_id
SET l.branch_id = u.branch_id WHERE l.branch_id <> u.branch_id;
-- 账号的分馆与其档案对齐（此前建号时取的是操作人的分馆，跨馆代建会错位）
UPDATE sys_user u JOIN coach c ON c.id = u.coach_id
SET u.branch_id = c.branch_id WHERE u.branch_id <> c.branch_id;
UPDATE sys_user u JOIN student s ON s.id = u.student_id
SET u.branch_id = s.branch_id WHERE u.branch_id <> s.branch_id;

-- ============ 2) 班级课表 ============

-- 班级：每周 weekday 那天 start_time–end_time 上课。学员报课（加入班级）即为开始时间，课时消耗完自动签到会失败并提醒，
-- 所以不设结束日期；唯一索引保证同一名教练同一周几同一开始时间只有一个班
CREATE TABLE schedule_class (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id    BIGINT       NOT NULL DEFAULT 1 COMMENT '所属分馆',
  coach_id     BIGINT       NOT NULL COMMENT '上课教练',
  project      VARCHAR(20)  NOT NULL COMMENT '课程类型（学习项目字典）',
  weekday      TINYINT      NOT NULL COMMENT '周几：1=周一 … 7=周日',
  start_time   TIME         NOT NULL COMMENT '开始时间',
  end_time     TIME         NOT NULL COMMENT '结束时间',
  capacity     INT          NULL COMMENT '最高人数（空=不限人数）',
  status       TINYINT      NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  valid_from   DATE         NOT NULL COMMENT '生效日期（含）：从这天起每周上课；之前的日子不补课次',
  valid_until  DATE         NULL COMMENT '停用日期（含）：停用后不再产生新的课次',
  remark       VARCHAR(255) DEFAULT '',
  operator_id  BIGINT       NULL COMMENT '排课操作账号',
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_class_slot (branch_id, coach_id, weekday, start_time),
  KEY idx_class_branch (branch_id, status),
  KEY idx_class_coach (coach_id)
) COMMENT '班级（每周固定时间上课）';

CREATE TABLE schedule_class_student (
  id         BIGINT   PRIMARY KEY AUTO_INCREMENT,
  branch_id  BIGINT   NOT NULL DEFAULT 1 COMMENT '所属分馆（随班级）',
  class_id   BIGINT   NOT NULL COMMENT '班级 ID',
  student_id BIGINT   NOT NULL COMMENT '学员档案 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入时间；加入时间晚于下课时间的，那节课不算这个学员',
  UNIQUE KEY uk_class_student (class_id, student_id),
  KEY idx_cs_student (student_id)
) COMMENT '班级的固定学员';

CREATE TABLE schedule_lesson (
  id           BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id    BIGINT      NOT NULL DEFAULT 1 COMMENT '所属分馆',
  class_id     BIGINT      NOT NULL COMMENT '班级 ID',
  lesson_date  DATE        NOT NULL COMMENT '上课日期',
  start_time   TIME        NOT NULL COMMENT '开始时间（课次快照）',
  end_time     TIME        NOT NULL COMMENT '结束时间（课次快照）',
  status       VARCHAR(10) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 待处理 / DONE 已处理',
  processed_at DATETIME    NULL COMMENT '自动签到处理时间',
  created_at   DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_lesson (class_id, lesson_date),
  KEY idx_lesson_date (lesson_date)
) COMMENT '课次（某班某天的一节课）';

CREATE TABLE schedule_lesson_student (
  id              BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id       BIGINT       NOT NULL DEFAULT 1 COMMENT '所属分馆',
  lesson_id       BIGINT       NOT NULL COMMENT '课次 ID',
  class_id        BIGINT       NOT NULL COMMENT '班级 ID',
  student_id      BIGINT       NOT NULL COMMENT '学员档案 ID',
  lesson_date     DATE         NOT NULL COMMENT '上课日期',
  source          VARCHAR(10)  NOT NULL COMMENT 'FIXED 固定班级 / BOOKED 约课 / WAITLIST 候补补进',
  status          VARCHAR(12)  NOT NULL COMMENT 'SIGNED 已自动签到 / LEAVE 请假 / SKIPPED 未签到（课时不足、已约课调走、已归档）',
  consumption_id  BIGINT       NULL COMMENT 'SIGNED 时对应的消课记录',
  message         VARCHAR(100) DEFAULT '' COMMENT '未签到的原因',
  created_at      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_lesson_student (lesson_id, student_id),
  KEY idx_ls_student_date (student_id, lesson_date)
) COMMENT '课次的逐人签到结果';

CREATE TABLE schedule_leave (
  id          BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id   BIGINT       NOT NULL DEFAULT 1 COMMENT '所属分馆',
  class_id    BIGINT       NOT NULL COMMENT '班级 ID',
  student_id  BIGINT       NOT NULL COMMENT '学员档案 ID',
  lesson_date DATE         NOT NULL COMMENT '请假的上课日期',
  reason      VARCHAR(100) DEFAULT '' COMMENT '请假原因（选填）',
  status      VARCHAR(10)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING 待上课 / DONE 已处理（未扣课时）',
  created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_leave (class_id, student_id, lesson_date),
  KEY idx_leave_class_date (class_id, lesson_date)
) COMMENT '请假';

CREATE TABLE schedule_booking (
  id            BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id     BIGINT       NOT NULL DEFAULT 1 COMMENT '所属分馆',
  student_id    BIGINT       NOT NULL COMMENT '学员档案 ID',
  to_class_id   BIGINT       NOT NULL COMMENT '要去的班级',
  from_class_id BIGINT       NULL COMMENT '被调换的原班级：这一周原班级的课不自动签到',
  lesson_date   DATE         NOT NULL COMMENT '上课日期',
  type          VARCHAR(10)  NOT NULL COMMENT 'BOOKING 约课 / WAITLIST 候补',
  status        VARCHAR(12)  NOT NULL COMMENT 'BOOKED 已约 / WAITING 候补中 / DONE 已上课 / CANCELLED 已取消',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_booking (student_id, to_class_id, lesson_date),
  KEY idx_booking_class_date (to_class_id, lesson_date),
  KEY idx_booking_student (student_id)
) COMMENT '约课 / 候补（临时调到课表里的其它班级，只改当次）';

CREATE TABLE notification (
  id         BIGINT       PRIMARY KEY AUTO_INCREMENT,
  branch_id BIGINT       NOT NULL DEFAULT 1 COMMENT '所属分馆',
  user_id    BIGINT       NOT NULL COMMENT '接收人账号（sys_user.id）',
  type       VARCHAR(20)  NOT NULL COMMENT 'LEAVE 学员请假 / BOOKING 新约课 / BOOKING_CANCEL 取消约课 / WAITLIST_OK 候补成功 / AUTO_SIGNED 自动签到 / AUTO_SIGN_FAILED 未能自动签到',
  title      VARCHAR(100) NOT NULL,
  content    VARCHAR(255) NOT NULL DEFAULT '',
  link       VARCHAR(100) DEFAULT '' COMMENT '点击跳转的页面路径',
  is_read    TINYINT      NOT NULL DEFAULT 0 COMMENT '0 未读 1 已读',
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_notify_user (user_id, is_read, id),
  KEY idx_notify_branch (branch_id)
) COMMENT '站内通知';
