-- V2：取消「首次登录强制改密」（2026-12-06 需求变更，PRD 3.3 规则 2 / 4.1 规则 4 / 6.5.6）。
-- 作用：删除 sys_user.must_change_pwd 列。新版代码已不读写该列，删列前后都能正常运行。
-- 适用范围：所有库统一按 V1 → V2 顺序执行。
--   - 新装环境：deploy/release.sh --init 自动执行全部脚本，无需手工处理；
--   - 已按旧版（仅 V1）建好的库：本次发布后手工执行一次本脚本。
-- 执行时机：必须在发布新版 jar 之后。旧版代码登录时会读取该列，先删列会让旧版登录报错。
-- 服务器执行方式（发布成功后）：mysql gym_lesson < /opt/gym/deploy/db/V2__remove_must_change_pwd.sql
-- 非幂等：重复执行会报「列不存在」，说明已经执行过，可忽略。

ALTER TABLE sys_user DROP COLUMN must_change_pwd;
