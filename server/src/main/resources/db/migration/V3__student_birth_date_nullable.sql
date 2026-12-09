-- 学员「出生年月」下线（PRD V1.2 / 4.3 注）：页面不再录入、不再展示，列保留但不再必填。
-- 适用：已按旧版 V1 建库的数据库（V1 不回改，见 PRD 附录 B）；全新空库由初始化脚本按序执行全部脚本。
-- 对旧版本代码向后兼容，可先于应用发布执行；重复执行无副作用。
-- 执行：mysql --default-character-set=utf8mb4 gym_lesson < V3__student_birth_date_nullable.sql

ALTER TABLE student
  MODIFY COLUMN birth_date DATE NULL COMMENT '出生日期（已下线：页面不录入不展示，仅保留存量数据）';
