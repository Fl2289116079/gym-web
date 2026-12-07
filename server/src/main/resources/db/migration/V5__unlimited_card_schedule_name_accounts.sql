-- V5：v1.2.0 需求变更（PRD V1.8），七项变更合一。
-- 作用：
--   1) student 增加 unlimited（不限次卡：签到不扣课时）；
--   2) consumption_record 增加 lesson_count（一次签到消了几节课；此前一行只代表 1 节）；
--   3) sys_user.username 放宽到 50 位（学员账号改用姓名，不再限于 11 位手机号）；
--   4) 学习项目字典改为 跆拳道 / 跆拳道私教 / 空手道 / 空手道私教（旧项目停用不删除，历史学员的项目值不受影响）；
--   5) 新增排课表 course_schedule、course_schedule_student（教练工作台「今日/明日上课提醒」的数据来源）；
--   6) operation_log.operator_id 允许为空：系统自动执行的动作没有登录人（见下一条）。
-- 不在本脚本内、由新版首次启动自动完成的一次性动作：
--   存量学员账号对齐新规则（登录名=姓名、密码 123；没开通的补开），执行后会写入
--   sys_config 的 STUDENT_ACCOUNT_NAME_RULE_ALIGNED 标记，之后不再执行（InitDataRunner）。
-- 适用范围：所有库统一按 V1 → … → V5 顺序执行。
--   - 新装环境：deploy/release.sh --init 自动执行全部脚本，无需手工处理；
--   - 已建库（服务器与本地开发库）：发布新版前手工执行一次本脚本。
-- 执行时机：必须在发布新版 jar 之前。新版读写 student.unlimited、consumption_record.lesson_count 等列，
--   列不存在时学员与消课查询会报错。对旧版 jar 向后兼容（新增列带默认值、新表独立、旧版不读），
--   回滚旧版无需还原数据库。
-- 服务器执行方式（发布前）：mysql --default-character-set=utf8mb4 gym_lesson < /opt/gym/deploy/db/V5__unlimited_card_schedule_name_accounts.sql
-- 非幂等：第 1、2、5 段重复执行会报「Duplicate column name」「Table 'course_schedule' already exists」，说明已经执行过，可忽略。

-- 1) 不限次卡（半年卡）：这类学员签到只记出勤、不扣课时，课时处只看到期时间
ALTER TABLE student
  ADD COLUMN unlimited TINYINT NOT NULL DEFAULT 0 COMMENT '不限次卡（半年卡）：1=不限次，签到不扣课时' AFTER lesson_count;

-- 2) 一次签到消几节课：一行消课记录 = 一次签到，「消课人次」按行数计，「消课总课时」按本列求和
ALTER TABLE consumption_record
  ADD COLUMN lesson_count INT NOT NULL DEFAULT 1 COMMENT '本次消课数（该次签到扣减的课时；不限次学员为 0）' AFTER after_count;

-- 3) 学员账号改用姓名：登录名不再限定为手机号
ALTER TABLE sys_user
  MODIFY COLUMN username VARCHAR(50) NOT NULL COMMENT '登录账号（教练/分馆长为手机号，学员为姓名）';

-- 4) 学习项目字典（可重复执行）
UPDATE dict_item SET status = 0
WHERE dict_type = 'PROJECT'
  AND label NOT IN ('跆拳道', '跆拳道私教', '空手道', '空手道私教');

INSERT INTO dict_item (dict_type, label, sort, status)
SELECT 'PROJECT', t.label, t.sort, 1
FROM (
  SELECT '跆拳道' AS label, 1 AS sort
  UNION ALL SELECT '跆拳道私教', 2
  UNION ALL SELECT '空手道', 3
  UNION ALL SELECT '空手道私教', 4
) t
WHERE NOT EXISTS (
  SELECT 1 FROM dict_item d WHERE d.dict_type = 'PROJECT' AND d.label = t.label
);

UPDATE dict_item
SET status = 1,
    sort = CASE label WHEN '跆拳道' THEN 1 WHEN '跆拳道私教' THEN 2 WHEN '空手道' THEN 3 ELSE 4 END
WHERE dict_type = 'PROJECT'
  AND label IN ('跆拳道', '跆拳道私教', '空手道', '空手道私教');

-- 停用的旧项目排到在用四项之后：字典页勾选「显示已停用项」时顺序不打架
UPDATE dict_item SET sort = sort + 10 WHERE dict_type = 'PROJECT' AND status = 0;

-- 5) 排课（教练工作台「今日/明日上课提醒」：课程类型、时间、学员数）
CREATE TABLE course_schedule (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id   BIGINT NOT NULL DEFAULT 1,
  coach_id    BIGINT NOT NULL COMMENT '上课教练',
  project     VARCHAR(20) NOT NULL COMMENT '课程类型（学习项目）',
  lesson_date DATE NOT NULL COMMENT '上课日期',
  start_time  TIME NOT NULL COMMENT '开始时间',
  end_time    TIME NULL COMMENT '结束时间',
  operator_id BIGINT NULL COMMENT '排课操作账号',
  created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_schedule_date (lesson_date),
  KEY idx_schedule_coach (coach_id)
) COMMENT '排课';

CREATE TABLE course_schedule_student (
  id          BIGINT PRIMARY KEY AUTO_INCREMENT,
  schedule_id BIGINT NOT NULL COMMENT '排课 ID',
  student_id  BIGINT NOT NULL COMMENT '上课学员',
  UNIQUE KEY uk_schedule_student (schedule_id, student_id),
  KEY idx_css_student (student_id)
) COMMENT '排课学员';

-- 6) 操作日志的操作人允许为空：系统自动执行的动作（如新版首次启动时对齐存量学员账号）没有登录人
ALTER TABLE operation_log
  MODIFY COLUMN operator_id BIGINT NULL;
