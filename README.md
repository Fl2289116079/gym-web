# 跆拳道馆销课签到管理系统（网页版）

将单机版桌面销课签到系统（PyQt5 + SQLite）升级为浏览器访问的 B/S 系统：四级角色（超管/分馆长/教练/学员）、学员课时管理（课时卡 / 不限次卡）、批量消课、排课、积分、课时预警、经营汇总与导出。界面名称「教务统一管理系统」。

## 技术栈

- 前端：React 18 + TypeScript + Ant Design 5（管理端桌面）+ antd-mobile 5（移动端形态）+ Vite
- 后端：Java 17 + Spring Boot 3.2 + MyBatis-Plus + Sa-Token
- 数据库：MySQL 8

## 文档导航

| 文档 | 用途 |
| --- | --- |
| `AGENTS.md` | 开发规范（所有开发者/开发代理必读，接手先看这个） |
| `docs/PRD.md` | 产品需求与技术方案（需求权威来源） |
| `PROGRESS.md` | 开发进度与任务清单（当前做到哪了） |
| `CHANGELOG.md` | 版本记录（每个分支版本做了什么） |
| `docs/QA-CHECKLIST.md` | 自测与验收清单 |
| `deploy/README.md` | 部署手册（首次部署、日常发布与回滚、备份恢复、域名 HTTPS） |

## 当前状态

**M1、M2 前后端均已完成并联调通过**，v1.2.0（按 v2.0 需求文档的更新）已上线：后端 76 项单测全绿，前端 `npm run build`（tsc 严格检查）通过。课堂扫码签到已按需求下线。详细进度见 `PROGRESS.md`。

## 快速开始

```bash
# ── 前端 ──
cd web
npm install        # 安装依赖
npm run dev        # 开发服务器 http://localhost:5173（/api 代理到 127.0.0.1:8080）
npm run build      # 生产构建（tsc 严格检查 + vite build → dist/）

# ── 后端（需 MySQL 8）──
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS gym_lesson DEFAULT CHARSET utf8mb4;"
cat server/src/main/resources/db/migration/V*.sql | mysql -uroot -p gym_lesson   # 新库按序执行全部迁移脚本；已建过的库只补跑未执行过的增量脚本
cd server
DB_PASSWORD=你的密码 mvn spring-boot:run   # 首启自动写入字典/阈值/初始账号

# 单元测试（H2 内存库，无需 MySQL）
cd server && mvn test

# 提示：本机（macOS）未装全局 JDK/Maven 时，用便携工具链跑（完整命令见 AGENTS.md §8.1）：
# JAVA_HOME=<便携 JDK17 目录> <便携 mvn 路径> test -Dmaven.repo.local=<本地仓库>
```

初始账号（生产环境用环境变量覆盖；系统不强制首登改密，可登录后点右上角钥匙图标自行修改）：超级管理员 `13800000000 / admin123`，演示分馆长 `13900000000 / admin123`。完整命令见 `AGENTS.md` §8。

## 页面一览

- 管理端（按角色菜单）：登录 / 工作台看板 / 学员管理 / 教练管理 / 消课签到（批量消课）/ 消课记录 / 排课 / 积分 / 汇总报表 / 数据导出 / 系统管理（账号、字典、阈值、日志——日志仅超管）
- 学员端 H5（手机竖屏，账号为学员姓名）：首页（剩余课时或半年卡不限次、积分、课程内容）/ 消课记录 / 续费记录 / 积分记录 / 约课
- 移动端（v2.1.0 起）：系统按登录设备自动分流——手机/平板上管理端为底部 TabBar + 卡片列表、学员端为底部 TabBar + 下拉刷新，电脑上保持桌面布局不变；同一账号两端功能一致。排障或在电脑上预览可在浏览器控制台执行 `localStorage.setItem('gym-device-override','mobile'|'pc')` 后刷新

> AI生成
