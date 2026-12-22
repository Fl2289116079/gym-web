-- V7：v1.4.0 需求变更（PRD V2.0），三项数据层变更合一。
-- 作用：
--   1) 新增 student_coach 表（学员与教练的多对多归属：一名学员可同时指派给多名教练），
--      并把现有 student.coach_id 回填进去。student.coach_id 列保留，由新版本同步为「主教练」
--      （教练集合里的第一位；没有教练时为空），回滚旧版 jar 时旧版仍按它显示与隔离数据；
--   2) 新增参数 DAILY_POINT_REWARD（每日上课积分：每名学员每自然日首次签到消课获得的积分，默认 300）；
--   3) sys_user、coach 各增加 is_deleted 列（超管删除账号的标记）。删除不做物理删除：
--      历史消课/续费/积分记录靠 operator_id、coach_id 关联取姓名，物理删除会让历史记录的经办人变成空白。
-- 适用范围：所有库按 V1 → … → V7 顺序执行。
--   - 新装环境：deploy/release.sh --init 自动执行全部脚本，无需手工处理；
--   - 已建库（服务器与本地开发库）：发布新版前手工执行一次本脚本。
-- 执行时机：必须在发布新版 jar 之前。新版读写 student_coach、sys_user.is_deleted、coach.is_deleted，
--   表或列不存在时登录、学员与教练查询会报错。对旧版 jar 向后兼容（新表独立、新列带默认值、
--   student.coach_id 照常维护），回滚旧版无需还原数据库；只是已删除的账号在旧版里会以「停用」状态重新出现在列表中（仍不能登录）。
-- 服务器执行方式（发布前）：mysql --default-character-set=utf8mb4 gym_lesson < /opt/gym/deploy/db/V7__v140_multi_coach_points_soft_delete.sql
-- 非幂等：重复执行会报「Table 'student_coach' already exists」「Duplicate column name」，说明已经执行过。
--   （第 2 段插入参数可重复执行；第 1 段的回填 INSERT ... SELECT 有唯一索引兜底，但整段重复执行会先在建表处失败。）

-- 1) 学员归属多名教练（v1.4.0：指派时可在原所属教练基础上增加/更换，不再独占）
CREATE TABLE student_coach (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  student_id BIGINT   NOT NULL COMMENT '学员档案 ID',
  coach_id   BIGINT   NOT NULL COMMENT '教练档案 ID',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '指派时间（集合内按它排序，最早的为主教练）',
  UNIQUE KEY uk_student_coach (student_id, coach_id),
  KEY idx_sc_coach (coach_id)
) COMMENT '学员-教练归属（一名学员可同时归属多名教练）';

-- 回填：现有学员的所属教练原样搬进关系表（已归档学员一并回填，保证历史归属可查）
INSERT INTO student_coach (student_id, coach_id, created_at)
SELECT id, coach_id, created_at
FROM student
WHERE coach_id IS NOT NULL;

-- 2) 每日上课积分改为可配置（此前是代码里的固定值 300）
INSERT INTO sys_config (config_key, config_value, remark)
SELECT 'DAILY_POINT_REWARD', '300', '每日上课积分（每名学员每自然日首次签到消课获得的积分，0 表示不发）'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM sys_config WHERE config_key = 'DAILY_POINT_REWARD');

-- 3) 账号删除标记
ALTER TABLE sys_user
  ADD COLUMN is_deleted TINYINT NOT NULL DEFAULT 0 COMMENT '已删除：1=已删除（登录拒绝、列表隐藏；历史记录仍显示姓名）' AFTER status;

ALTER TABLE coach
  ADD COLUMN is_deleted TINYINT NOT NULL DEFAULT 0 COMMENT '已删除：1=已删除（随账号删除；名下学员全部释放）' AFTER status;
