# CHANGELOG.md —— 迭代记录

> 记录「每轮迭代做了什么」。所有用户可见的新增/变更/修复都记入 `Unreleased`，里程碑验收后归档为版本号小节。格式参考 Keep a Changelog，类别：Added（新增）/ Changed（变更）/ Fixed（修复）/ Removed（移除）。规则见 `AGENTS.md` §6。

## [Unreleased]

### Added

- 2026-12-06 部署资产 `deploy/`（M0 T0.4）：原生部署方案落地并已在云服务器完成首次部署（Nginx + MySQL 8.0 + JDK 17，jar 由 systemd 托管）。`release.sh` 一条命令完成「构建 → 上传 → 服务器端备份数据库、停应用、换产物、启动、冒烟」，支持 `--init` 首次部署与 `--rollback` 回滚，新版本启动失败自动回滚上一版；`setup-server.sh` 幂等初始化服务器（时区、2G swap、软件安装、MySQL 仅本机监听与内存调优、应用账号最小权限、随机初始密码、Nginx 站点含基础限流与 gzip、每日 02:00 备份）；生产环境默认关闭接口文档；`deploy/README.md` 为部署手册（含「为什么不用 Docker」的决策记录）。
- 2026-12-06 PRD Word 交付快照入库版本化：根目录 `跆拳道馆销课签到系统网页版-技术方案与产品需求文档V1.0.docx`（与 ../原件 MD5 一致，仅作参考留档）；AGENTS.md 同步修订「仓库外文件」条款，`docs/PRD.md` 仍为唯一权威源。
- 2026-12-06 工作台后端接口（FR-02 / M2 T2.2.1）：`GET /api/v1/dashboard/summary`——今日消课人次/在册学员数/预警学员数/本月续费金额/近 30 天逐日趋势/到期预警名单（20 条封顶）；数据范围隔离（管理侧全馆、教练限所带、学员端防御置零）；日期聚合在 Java 侧完成保证 MySQL8 与 H2 测试库口径一致；新增冒烟单测 dashboardSummaryWorks（后端测试累计 20 项全绿）。
- 2026-12-06 后端工程（M0 T0.1/T0.3 + M1 全部后端）：Spring Boot 3.2 + MyBatis-Plus + Sa-Token + EasyExcel；11 表建库脚本 V1__init.sql + 幂等 InitDataRunner（分馆/字典/阈值/初始账号）；统一响应体/全局异常/401 拦截；登录认证（BCrypt、连续 5 次失败锁定 15 分钟、首登强制改密）、账号管理（建号/停用/重置，初始密码一次性下发）、学员 CRUD/归档/详情、续费事务（行锁+留痕）、课时调整（原因必填+留痕+教练限 +1）、批量消课（整批事务 + FOR UPDATE + 条件更新防超扣 + precheck 当日重复提示）、消课记录多维查询、CSV/Excel 导出（UTF-8 BOM、双 Sheet）；19 项单元与 Web 冒烟测试全绿（含 6 线程并发恰好 5 次成功不超扣、越权 403、事务整批回滚、登录锁定）。
- 2026-12-06 项目初始化：建立开发文档体系（AGENTS.md 开发总规范、PROGRESS.md 进度跟踪、CHANGELOG.md 迭代记录、docs/PRD.md 需求与技术方案、docs/QA-CHECKLIST.md 自测清单）并初始化 Git 仓库（初始提交）。
- 2026-12-06 需求基线：产品需求文档 V1.0 入库（docs/PRD.md），含 14 个功能需求（FR-01~14）、非功能需求、技术选型、数据库 DDL、接口清单、部署方案、10 周迭代计划。
- 2026-12-06 前端工程（M0 T0.2）：Vite 5 + React 18 + TypeScript(strict) + Ant Design 5 脚手架；axios 统一封装（satoken 注入、401 跳登录、4xx 中文提示、blob 下载）；Zustand 登录态（localStorage 持久化）与字典缓存；路由守卫（学员强制 /h5 分区）与按角色侧边菜单；主题对齐单机版色系。
- 2026-12-06 M1 全部前端页面：登录页（角色跳转/强制改密）、修改密码页、学员管理（筛选/预警着色/新增编辑表单/详情抽屉含续费历史消课历史调整留痕/归档确认/续费弹窗/调整弹窗）、教练管理（账号创建/停用/学员指派）、批量消课工作台（多选全选反选/选中清单/预检/当日重复提示/结果反馈）、消课记录查询（六维筛选分页）、数据导出（CSV/Excel 三项）、账号管理（建号/停用/重置密码）。
- 2026-12-06 M2 全部前端页面：工作台看板（指标卡/30 天趋势折线/到期预警名单/30 秒自动刷新）、课堂扫码签到（发起会话/二维码/10 秒轮询名单/课末补消）、汇总报表（消课/续费/活跃度/预警四 Tab）、系统管理（字典/阈值配置/操作日志）、学员端 H5 四页（首页大数字/消课记录/续费记录/扫码签到确认页，手机竖屏适配 + 失败态）。
- 2026-12-06 前端自测：TS 编译零报错、生产构建通过、dev 冒烟通过（登录页渲染/路由守卫生效/管理端布局与批量消课工作台/H5 竖屏与失败态），修复 favicon 404 与 H5 错误提示堆叠问题。

### Changed

- 2026-12-06 云服务器部署验收（M0 T0.4）：系统以公网 IP + HTTP 上线可访问（HTTPS 待域名 ICP 备案后启用）。服务器侧核查、外网端口探测（8080/3306 公网不可达）、真实浏览器渲染均通过；QA-CHECKLIST §4 的端口项已验证并留注。
- 2026-12-06 AGENTS.md：目录结构新增 `deploy/`，§8 新增「发布到服务器」小节并注明生产默认关闭接口文档；README 文档导航补充 `deploy/README.md`；PRD 7.1 补充 Ubuntu 24.04 与 2G 机型实测内存结论（JVM 堆上限相应降为 512m），7.3 补充域名 ICP 备案前置要求。
- 2026-12-06 前后端整体联调（T0.5）：本地 MySQL(Docker gym-mysql) + 后端（须显式 SERVER_PORT=8080）+ 前端 dev(5173) 同机运行，浏览器实测核心链路：登录 → 工作台指标 → 学员管理（列表/编辑/归档）→ 批量消课 20→19 → 消课记录时间戳北京时间；QA-CHECKLIST §1 冒烟 S1–S6 回填。

### Fixed

- 2026-12-06 联调修复约 15 处前后端契约/缺陷：① 后端补 GET /students/{id}/consumptions、账号列表改分页+keyword、重置密码改 POST /admin/users/{id}/reset-password（含 targetUserId）、today 返回数字（删 TodayVO）、config 聚合 VO {lowLessonThreshold, nearExpireDays}（删 ConfigUpsertDTO）、改密补 confirmPassword、ConsumeResultVO 用 studentId、AccountVO 用 userId、StudentVO 用 accountStatus、toVOs 修 Map.of().get(null) NPE；② JDBC 时区（url 加 connectionTimeZone=%2B08:00&forceConnectionTimeZoneToSession，修复新数据时间戳偏 8 小时）；③ 会话过期 401（HTTP 200 + body code 401）走 axios 成功分支不跳登录页——响应拦截成功分支补 401 判定并抽 forceLogout；④ 学员列表「学员账号」列因 non_null 省略字段拿到 undefined 误显「停用」——改 `== null` 宽松判空显示「未开通」；⑤ 学员行操作按钮点击冒泡误开详情抽屉——操作列 onClick stopPropagation；⑥ 工作台 /dashboard/summary 后端缺失导致前端静默吞 500 显示全 0——补齐接口（见 Added）。
- 2026-12-06 修复 H5 首页在 dev 模式 StrictMode 双挂载下错误提示堆叠的问题（改为静默轮询 + 友好失败态页面）。

## [v0.1.0-m1] —— M1 MVP（规划中）

> 验收标准：单机版功能基线全部在网页可用并替代日常操作；QA-CHECKLIST §2 全量通过。（完成后在此填写实际条目）

## [v0.2.0-m2] —— M2 体验与自助化（规划中）

> 验收标准：扫码签到、看板、学员端 H5、报表上线；QA §3 全量通过。

## [v1.0.0] —— M3 正式版（规划中）

> 验收标准：压测与安全自查通过、备份恢复演练完成、正式验收。

---

### 维护约定

1. 完成任何用户可见的工作（新功能、修复、行为变更）→ 在 `Unreleased` 对应类别下追加一行：`- 日期 模块：描述`。
2. 里程碑验收打 tag 时：把 `Unreleased` 内容剪切归档到对应版本小节，写明验收日期。
3. 只记用户可见变化；纯内部重构如无行为变化记 `Changed` 一行即可。

> AI生成
