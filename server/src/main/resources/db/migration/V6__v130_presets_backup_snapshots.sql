-- V6：v1.3.0 需求变更（PRD V1.9），四项数据层变更合一。
-- 作用：
--   1) renewal_record 增加 unlimited 列（记录该笔续费选择的卡类型：0=限次 1=不限次，旧记录为空）；
--   2) 新增 point_preset 表（积分自定义快捷设置：名称 + 增/减分值）；
--   3) 新增 student_backup_log 表（每月一次学员数据本地备份确认记录）；
--   4) 新增 data_snapshot 表（超管版本数据快照，最多保留 3 个版本，用于密码确认后回档；
--      该功能的口径待用户确认，确认前不随版本发布）。
-- 适用范围：所有库按 V1 → … → V6 顺序执行。
--   - 新装环境：deploy/release.sh --init 自动执行全部脚本；
--   - 已建库（服务器与本地开发库）：发布新版前手工执行一次本脚本。
-- 执行时机：必须在发布新版 jar 之前。新版读写上述新增列与表；对旧版 jar 向后兼容
--   （新增列可空、新表独立），回滚旧版 jar 无需还原数据库。
-- 服务器执行方式（发布前）：mysql --default-character-set=utf8mb4 gym_lesson < /opt/gym/deploy/db/V6__v130_presets_backup_snapshots.sql
-- 非幂等：重复执行会报「Duplicate column name」「Table '...' already exists」，说明已经执行过。

-- 1) 续费记录补充本次续费的卡类型（续费时可切换限次 / 不限次）
ALTER TABLE renewal_record
  ADD COLUMN unlimited TINYINT NULL COMMENT '续费后卡类型：1=不限次 0=限次，旧记录为空' AFTER lesson_count;

-- 2) 积分自定义快捷设置
CREATE TABLE point_preset (
  id         BIGINT PRIMARY KEY AUTO_INCREMENT,
  branch_id  BIGINT      NOT NULL DEFAULT 1,
  name       VARCHAR(50) NOT NULL COMMENT '快捷项名称（如 全勤奖励、迟到扣分）',
  delta      INT         NOT NULL COMMENT '积分变动（正数=增加，负数=扣减，不可为 0）',
  sort       INT         NOT NULL DEFAULT 0 COMMENT '排序号',
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  KEY idx_point_preset_branch (branch_id)
) COMMENT '积分自定义快捷设置';

-- 3) 每月学员数据本地备份确认记录
CREATE TABLE student_backup_log (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  backup_month  CHAR(7)      NOT NULL COMMENT '备份月份（yyyy-MM）',
  file_name     VARCHAR(120) NOT NULL COMMENT '备份文件名',
  folder_name   VARCHAR(120) DEFAULT '' COMMENT '保存到的本地建档文件夹名（仅作登记，文件由浏览器保存到用户电脑）',
  student_count INT          NOT NULL DEFAULT 0 COMMENT '备份时的在册学员数',
  operator_id   BIGINT       NULL COMMENT '确认人账号 ID',
  operator_name VARCHAR(50)  NOT NULL DEFAULT '' COMMENT '确认人姓名',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_backup_month (backup_month),
  KEY idx_backup_created (created_at)
) COMMENT '月度学员数据本地备份确认记录';

-- 4) 版本数据快照（最多保留 3 个版本，供超管回档）
CREATE TABLE data_snapshot (
  id            BIGINT PRIMARY KEY AUTO_INCREMENT,
  version_tag   VARCHAR(30)  NOT NULL COMMENT '版本号（如 v1.3.0）',
  title         VARCHAR(120) NOT NULL COMMENT '存档说明',
  trigger_type  VARCHAR(20)  NOT NULL DEFAULT 'VERSION' COMMENT 'VERSION=版本自动存档 / MANUAL=手工存档',
  summary_json  VARCHAR(500) DEFAULT '' COMMENT '摘要统计 JSON',
  payload_json  LONGTEXT     NOT NULL COMMENT '业务数据 JSON 快照',
  operator_name VARCHAR(50)  NOT NULL DEFAULT '系统' COMMENT '存档操作人',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_snapshot_created (created_at)
) COMMENT '版本数据快照（最多保留 3 个版本）';
