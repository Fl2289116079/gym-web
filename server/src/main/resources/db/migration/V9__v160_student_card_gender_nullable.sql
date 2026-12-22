-- v1.6.0 学员导入增强（PRD 4.3）：模板改为旧单机版导出格式，卡号/性别入库，历史数据选填。
-- 前置说明：手工执行 mysql --default-character-set=utf8mb4 gym_lesson < V9__v160_student_card_gender_nullable.sql

ALTER TABLE student
  ADD COLUMN card_no VARCHAR(50) NULL COMMENT '学员卡号（旧系统迁移，选填）' AFTER parent_phone,
  ADD COLUMN gender VARCHAR(10) NULL COMMENT '性别：男/女（选填）' AFTER card_no,
  MODIFY COLUMN project VARCHAR(20) NULL COMMENT '学习项目（字典；导入历史数据可为空）',
  MODIFY COLUMN lesson_type VARCHAR(20) NULL COMMENT '课时类型（字典；导入历史数据可为空）',
  MODIFY COLUMN expire_date DATE NULL COMMENT '课时到期时间（空=未设置，不参与到期预警）';
