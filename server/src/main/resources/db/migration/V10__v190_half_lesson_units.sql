-- v1.9.0 课时按小时计（V9.0 需求文档）：
--   1) 课时数量列 INT → DECIMAL(6,1)：课时可以按 0.5 步进显示与扣减（如 10.5 课时），
--      自动签到按排课时长扣课时（2 小时扣 2、1.5 小时扣 1.5）后余额会出现小数；
--   2) 课时类型字典补「2小时/次」（新增学员处可选 2 课时/次）。
-- 前置说明：手工执行 mysql --default-character-set=utf8mb4 gym_lesson < V10__v190_half_lesson_units.sql
-- 执行时机：发布新版 jar 之前。对旧版向后兼容（旧版把 DECIMAL 列按整数读不受影响），回滚旧版 jar 无需还原列类型。

ALTER TABLE student
  MODIFY COLUMN lesson_count DECIMAL(6,1) NOT NULL DEFAULT 0 COMMENT '剩余课时（0.5 步进，如 10.5）';
ALTER TABLE renewal_record
  MODIFY COLUMN lesson_count DECIMAL(6,1) NOT NULL COMMENT '续费课时数（0.5 步进）';
ALTER TABLE consumption_record
  MODIFY COLUMN lesson_count DECIMAL(6,1) NOT NULL DEFAULT 1 COMMENT '本次消课数（该次签到扣减的课时；不限次学员为 0）',
  MODIFY COLUMN before_count DECIMAL(6,1) NOT NULL DEFAULT 0 COMMENT '消课前剩余课时快照',
  MODIFY COLUMN after_count DECIMAL(6,1) NOT NULL DEFAULT 0 COMMENT '消课后剩余课时快照';
ALTER TABLE lesson_adjust_log
  MODIFY COLUMN delta DECIMAL(6,1) NOT NULL COMMENT '调整量（正负，0.5 步进）',
  MODIFY COLUMN before_count DECIMAL(6,1) NOT NULL COMMENT '调整前剩余课时快照',
  MODIFY COLUMN after_count DECIMAL(6,1) NOT NULL COMMENT '调整后剩余课时快照';

-- 课时类型字典补「2小时/次」（幂等：已有则不重复插入）
INSERT INTO dict_item (dict_type, label, sort, status)
SELECT 'LESSON_TYPE', '2小时/次', 3, 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM dict_item WHERE dict_type = 'LESSON_TYPE' AND label = '2小时/次');
