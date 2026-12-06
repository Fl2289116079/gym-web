# 跆拳道馆销课签到管理系统（网页版）

将单机版桌面销课签到系统（PyQt5 + SQLite）升级为浏览器访问的 B/S 系统：四级角色（超管/分管长/教练/学员）、学员课时管理、批量消课、扫码签到、经营汇总与导出。

## 技术栈

- 前端：React 18 + TypeScript + Ant Design 5 + Vite
- 后端：Java 17 + Spring Boot 3.2 + MyBatis-Plus + Sa-Token
- 数据库：MySQL 8

## 文档导航

| 文档 | 用途 |
| --- | --- |
| `AGENTS.md` | 开发规范（所有开发者/开发代理必读，接手先看这个） |
| `docs/PRD.md` | 产品需求与技术方案（需求权威来源） |
| `PROGRESS.md` | 开发进度与任务清单（当前做到哪了） |
| `CHANGELOG.md` | 迭代记录（每轮做了什么） |
| `docs/QA-CHECKLIST.md` | 自测与验收清单 |

## 当前状态

**前端已完成**（M0 T0.2 + M1/M2 全部 18 个页面，TS 零报错、构建通过）；后端待启动。详细进度见 `PROGRESS.md`。

## 快速开始（前端）

```bash
cd web
npm install        # 安装依赖
npm run dev        # 开发服务器 http://localhost:5173（/api 代理到 127.0.0.1:8080）
npm run build      # 生产构建（tsc 严格检查 + vite build → dist/）
```

后端启动命令（M0 T0.1 建立 `server/` 后回填）。

## 页面一览

- 管理端（按角色菜单）：登录 / 工作台看板 / 学员管理 / 教练管理 / 消课签到（批量消课 + 课堂扫码签到）/ 消课记录 / 汇总报表 / 数据导出 / 系统管理（账号、字典、阈值、日志）
- 学员端 H5（手机竖屏）：首页（剩余课时）/ 消课记录 / 续费记录 / 扫码签到

> AI生成
