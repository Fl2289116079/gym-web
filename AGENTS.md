# AGENTS.md —— 项目开发总规范（所有开发者/开发代理必读）

> 本文件是本仓库的「开发宪法」。无论你是人类开发者还是 AI 编程代理（TeleAgent、Claude、Cursor、Copilot 等），在写任何一行代码之前，必须先完整阅读本文档并严格遵循。项目协作以本文档为最高准则；与本文档冲突的临时口头指示，需先更新本文档再执行。

## 0. 项目是什么

**跆拳道馆销课签到管理系统（网页版）**：将旧单机版桌面软件（PyQt5 + SQLite，位于本仓库之外的 `../jiaowuxit/`，仅供迁移字段参考，不再维护）升级为浏览器访问的 B/S 架构系统。

核心业务：四级角色（超级管理员/分馆长/教练员/学员）、学员档案管理（课时卡 / 不限次卡）、充值续费、批量消课、排课、积分、课时预警、经营汇总与数据导出（课堂扫码签到已于 v1.2.0 按需求下线）。

技术栈：**React 18 + Ant Design 5 前端；Java 17 + Spring Boot 3.2 后端；MySQL 8 数据库**。

## 1. 文档体系与阅读顺序

本项目的原则是「**文档即上下文，接手零沟通**」——任何代理只靠仓库内文档即可理解、接续开发。

| 文档 | 职责 | 何时读 |
| --- | --- | --- |
| `AGENTS.md`（本文件） | 开发规范与协作规则 | 接手时通读一遍 |
| `docs/PRD.md` | 产品需求 + 技术方案**唯一权威来源**（表结构见附录 B、接口清单见附录 A、验收要点在各 FR 节） | 开发任何功能前读对应章节 |
| `PROGRESS.md` | 开发进度、任务清单、需求完成度跟踪 | 每次开工前必读（确认该做什么） |
| `CHANGELOG.md` | 版本记录：每个分支版本做了什么 | 了解历史；每次交付后在当前分支版本小节追加 |
| `docs/QA-CHECKLIST.md` | 自测与验收清单 | 每次提交前 + 里程碑完成时 |

仓库根目录的 `跆拳道馆销课签到系统网页版-技术方案与产品需求文档V1.0.docx` 是 PRD 的 Word 交付快照（2026-12-06 用户决定入库版本化留档，仅作参考），**仓库内 `docs/PRD.md` 仍为唯一权威源**；`../跆拳道馆销课签到系统需求与上线成本说明.docx` 留在仓库外，是最初的原始需求。

### 接手 SOP（五步，不可跳步）

1. 通读 `AGENTS.md`（本文件）；
2. 打开 `PROGRESS.md`，看「状态总览」与「当前迭代焦点」两节，确认当前里程碑与下一个该做的任务；
3. 按任务关联的 FR 编号，读 `docs/PRD.md` 对应章节（业务规则、接口设计、表结构、验收要点）；
4. 读将要改动模块的现有代码（`server/`、`web/` 对应目录），遵循既有代码风格，不擅自重构无关代码；
5. 开发完成 → 按 §7 自测 → 按 §6 更新文档 → 按 §5 提交 git。

## 2. 技术栈锁定（不得擅自更换）

以下选型已评审确定并写入 PRD。**任何代理不得擅自更换或升级大版本**；认为有更优方案时，先在 `PROGRESS.md`「阻塞与风险」登记并征求用户决策，不得直接实施。

| 层 | 锁定选型 |
| --- | --- |
| 前端 | React 18 + TypeScript(strict) + Ant Design 5 + Vite 5 + React Router 6 + Zustand + Axios + ECharts 5 + qrcode.react + dayjs |
| 后端 | Java 17 + Spring Boot 3.2.x + MyBatis-Plus 3.5 + Sa-Token 1.37+ + Hibernate Validator + EasyExcel + SpringDoc OpenAPI + Maven |
| 数据库 | MySQL 8.0（utf8mb4_general_ci，时区 Asia/Shanghai） |
| 部署 | 单台云服务器：Nginx（静态+反代+HTTPS）+ systemd 托管 jar + Let's Encrypt 证书 |

## 3. 目录结构约定

```
gym-web/                     # 项目根（git 仓库）
├── AGENTS.md                # 开发总规范（本文件）
├── PROGRESS.md              # 进度与任务跟踪
├── CHANGELOG.md             # 版本记录（按分支版本分节）
├── README.md                # 项目简介（人类入口）
├── .gitignore
├── docs/
│   ├── PRD.md               # 产品需求与技术方案（权威）
│   └── QA-CHECKLIST.md      # 自测清单
├── server/                  # 后端（M0 建立）
│   └── src/main/java/com/gym/lesson/
│       ├── controller/       # REST 接口（薄层）
│       ├── service/         # 业务逻辑与事务边界
│       ├── mapper/          # MyBatis-Plus 数据访问
│       ├── entity/          # 数据库实体
│       ├── dto/  vo/        # 请求/响应对象
│       ├── config/          # Sa-Token、MyBatis-Plus 等配置
│       ├── common/          # 统一响应、错误码、工具
│       └── security/        # 数据范围上下文、拦截器
├── web/                     # 前端（M0 建立）
│   └── src/
│       ├── api/             # 接口封装（按模块分文件）
│       ├── pages/           # 页面（按 PRD 附录 C 路由组织）
│       ├── components/      # 通用组件
│       ├── stores/          # Zustand（登录态、字典）
│       ├── router/          # 路由与角色守卫
│       └── utils/           # 请求拦截、格式化
└── deploy/                  # 部署资产（M0 T0.4 建立；手册 deploy/README.md）
    ├── release.sh           # 本地入口：构建 → 上传 → 服务器端发布（--init / --rollback）
    ├── setup-server.sh      # 服务器一次性环境初始化（幂等）
    ├── remote-release.sh    # 服务器端发布：备份库 → 换产物 → 启动 → 冒烟，失败自动回滚
    ├── backup-db.sh         # 业务库每日备份（cron 02:00）
    ├── gym-server.env.example  # 环境变量模板（生成服务器 /opt/gym/gym-server.env）
    ├── gym-server.service   # systemd 单元
    ├── nginx-gym.conf       # Nginx 站点
    ├── mysql-gym.cnf        # MySQL 调优
    └── README.md            # 部署手册
```

> 服务器公网 IP、数据库密码、初始账号密码一律不得写入仓库（见 `deploy/README.md`）。

## 4. 编码规范

### 4.1 后端（Java / Spring Boot）

1. **分层纪律**：`controller → service → mapper` 三层；Controller 只做参数接收与响应，禁止 Controller 直接调 Mapper；事务一律在 Service 层（`@Transactional`）。
2. **统一响应体**：所有接口返回 `{ "code": 0, "msg": "ok", "data": {} }`；错误码遵循 PRD 6.4（0 成功 / 401 未登录 / 403 越权 / 4xx 业务错误 / 500 系统异常），业务异常 msg 必须是可直接展示给用户的中文。
3. **参数校验**：Bean Validation 注解（`@NotBlank`、`@Min` 等）+ Controller `@Validated`；校验规则与 PRD 字段必填表一致。
4. **并发与事务红线**：消课扣减必须使用条件更新（`UPDATE student SET lesson_count = lesson_count - 1 WHERE id = ? AND lesson_count > 0`）或行锁，并校验影响行数；批量消课整批一个事务，任一失败整体回滚（语义见 PRD 6.5.1，继承单机版）。
5. **SQL 安全**：一律参数化（MyBatis 预编译），禁止字符串拼接 SQL；禁止 `SELECT *` 进生产代码。
6. **数据范围隔离**：所有按 ID 访问资源接口必须在 Service 层校验归属（教练只能访问所带学员、学员只能访问本人），越权返回 403——前端不显示按钮不等于权限，服务端才是权威。
7. **金额**：`DECIMAL(10,2)` + Java `BigDecimal`；禁止 float/double 存金额。
8. **时间**：统一 `LocalDateTime` + `Asia/Shanghai`；接口输出格式 `yyyy-MM-dd HH:mm:ss`。
9. **命名**：REST 资源复数名词（`/api/v1/students`）；动作类用动词子路径（`POST /students/{id}/renew`）；类名 UpperCamelCase，常量 UPPER_SNAKE_CASE。

### 4.2 前端（React + TypeScript + Antd）

1. TS `strict` 模式；组件 PascalCase，hooks `use` 前缀。
2. **API 调用统一走 `src/api/` 封装**，禁止组件内裸 axios；401 统一跳登录、4xx 统一 message 提示（axios 拦截器实现，PRD 6.4 错误码约定）。
3. 路由与菜单按角色生成（PRD 附录 C）；路由守卫只做体验优化，权限以服务端校验为准。
4. 页面布局遵循 PRD：管理端桌面优先 + 响应式；学员端 `/h5/` 手机竖屏优先。
5. 预警着色规则遵循 PRD 4.3（课时少浅橙 / 临到期浅红 / 已到期红字 / 无课时灰），与旧单机版视觉一致。
6. 状态管理：登录态/字典用 Zustand；页面数据用组件局部状态，不引入额外全局状态库。

### 4.3 通用

1. 注释写「为什么」而非「是什么」；不留被注释掉的死代码。
2. 不引入 PRD §2 技术栈表之外的新依赖；确需引入，先记 `PROGRESS.md`「阻塞与风险」征求用户确认。
3. 提交前必须通过本地编译/构建（后端 `mvn compile`、前端 `npm run build`）。
4. 涉及用户可见文案一律中文，遵循 PRD 术语表（附录 D）。

## 5. Git 工作流

1. **分支**：`main`（始终保持可运行）+ 版本分支 `vX.Y.Z`（如 `v1.0.0`、`v1.1.0`，一个版本一条）+ 功能分支 `feature/FR编号-简述`（如 `feature/FR-03-students`）；修 bug 用 `fix/描述`。
2. **当前分支版本**（版本号的唯一来源）：分支名就是版本号——在版本分支上即其分支名；在 `main`、`feature/*`、`fix/*` 等名字不含版本号的分支上，取其所属版本分支的版本号（从哪个 `vX.Y.Z` 切出、要合回哪个）。判断不了时先在 `PROGRESS.md` 登记并向用户确认（§9 第 6 条），不得臆测。
3. **提交信息**：Conventional Commits 格式 `type(scope): [分支版本] 中文描述`，**必须带当前分支版本**，type 取 `feat/fix/docs/test/chore/refactor`。示例：`feat(server): [v1.1.0] 学员分页查询接口`、`docs: [v1.1.0] 更新进度与版本记录`。已推送的历史提交不为补版本号而改写。
4. **版本记录**：`CHANGELOG.md` 按分支版本分节，条目只记在当前分支版本的小节下（细则见 §6 第 2 条）。
5. **tag**：版本/里程碑验收后在 main 打 tag，tag 名 = 验收时的分支版本（`v1.0.0`、`v1.1.0`…），不再使用 `v0.1.0-m1` 这类里程碑式命名。git 中分支与 tag 同名会报 refname 歧义告警，打 tag 前先与用户确认同名版本分支的去留。
6. **禁止**：force push main；提交 `.env`、密钥、`node_modules/`、构建产物（`dist/`、`target/`）；一次提交混入多个不相关功能。
7. 数据库结构变更：版本化 SQL 脚本入库（`server/src/main/resources/db/migration/` 或明确命名 `Vxx__desc.sql`），禁止线上手工改表；发布流程见 PRD 7.5。

## 6. 文档维护闭环（最重要的规则）

**代码改动必须同步文档；文档不同步 = 任务未完成。** 这是本仓库区别于普通项目的核心纪律：

1. **完成任务** → `PROGRESS.md`：勾选任务 checkbox、更新「当前迭代焦点」、更新需求完成度表状态、在「进度更新日志」加一行。
2. **用户可见变化**（新功能/修复/行为变更）→ `CHANGELOG.md` **当前分支版本**的小节（如 `## [v1.1.0]`）追加条目（Added/Changed/Fixed/Removed 分类）；不设 `Unreleased`。开新版本分支时，在该文件顶部新建版本小节，并把上一版本小节标为归档（细则见 CHANGELOG 末尾「维护约定」）。
3. **需求变更**（用户口头改需求）→ 先更新 `docs/PRD.md` 对应章节并在 CHANGELOG 记录，再写代码；PRD 与实现永不许脱节。
4. **决策与坑**：开发中做出的技术决策、踩到的坑 → 记入 `PROGRESS.md`「阻塞与风险」，让下一个代理看懂来龙去脉。
5. 版本/里程碑交付：QA-CHECKLIST 全量跑完、结果回填，才能打 tag（§5 第 5 条）声明完成，并在 CHANGELOG 对应版本小节写明验收日期与结论。

## 7. 测试与自测

1. **每次提交前**（约 5 分钟）：执行 `docs/QA-CHECKLIST.md` §1 提交前冒烟——编译/构建通过、应用启动无报错、登录登出正常、核心页面无白屏无控制台红错。
2. **每完成一个 FR**：跑 QA-CHECKLIST §2/§3 对应条目，把实际结果填进清单留痕。
3. **里程碑完成**：全量清单 + 缺陷清零 → 打 tag。
4. **后端单测**：消课事务回滚、并发扣减、续费事务、越权访问四类必须有 JUnit 测试；用例来源即 PRD 各 FR 的「验收要点」。
5. 前端允许以自测清单手测为主，不强制引入 E2E 框架（P2 之前不做）。

## 8. 环境要求

- JDK 17（OpenJDK）、Maven 3.9+、Node ≥ 18、MySQL 8（本地开发可 Docker 或本机实例）。
- 前端启动：`cd web && npm install && npm run dev`（http://localhost:5173；dev 代理 `/api` → 127.0.0.1:8080）；生产构建 `npm run build`（tsc 严格检查 + vite build）。
- 后端启动：`server/` 工程建立后回填（M0 T0.1）。
- 本地配置不入库：`application-local.yml`、`.env` 均已被 `.gitignore` 忽略；数据库连接等敏感信息绝不硬编码进代码。

### 8.1 当前开发机实际可用命令（2026-12-06 回填）

本机（macOS arm64）未全局安装 JDK/Maven，使用 `taiquandao/.temp/` 下便携版工具链（`.temp/` 不入库，仅本机开发用）：

```bash
# 编译 / 单元测试（单测用 H2 内存库，无需本机 MySQL）
cd gym-web/server
JAVA_HOME=/Users/anhe/Desktop/taiquandao/.temp/jdk/jdk-17.0.21.1+2/Contents/Home \
  /Users/anhe/Desktop/taiquandao/.temp/maven/apache-maven-3.9.9/bin/mvn test \
  -Dmaven.repo.local=/Users/anhe/Desktop/taiquandao/.temp/m2repo

# 本地启动（需先准备 MySQL，见下）
JAVA_HOME=<同上> .../mvn spring-boot:run -Dmaven.repo.local=<同上>
```

### 8.2 本地 MySQL 准备（运行应用时需要；跑单测不需要）

```bash
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS gym_lesson DEFAULT CHARSET utf8mb4;"
cat src/main/resources/db/migration/V*.sql | mysql -uroot -p gym_lesson   # 新库按序执行全部迁移脚本；已建过的库只补跑未执行过的增量脚本

# 启动（连接信息走环境变量，默认 127.0.0.1:3306 / root / root123 / gym_lesson）
DB_PASSWORD=你的密码 JAVA_HOME=... mvn spring-boot:run ...
```

首次启动时 `InitDataRunner` 幂等写入分馆/字典/阈值与初始账号（生产环境务必用环境变量覆盖默认值，并提醒馆方登录后尽快修改密码；系统不强制首登改密）：

| 账号 | 用户名 | 默认密码 | 说明 |
| --- | --- | --- | --- |
| 超级管理员 | `GYM_SUPER_USERNAME`（默认 13800000000） | `GYM_SUPER_PASSWORD`（默认 admin123） | 不强制改密，可登录后自行修改 |
| 演示分馆长 | `GYM_ADMIN_USERNAME`（默认 13900000000） | `GYM_ADMIN_PASSWORD`（默认 admin123） | 不强制改密，可登录后自行修改 |

### 8.3 接口自测（Swagger）

启动后访问 `http://127.0.0.1:8080/swagger-ui/index.html` 在线调试；或看 PROGRESS.md 中 curl 示例。生产环境默认关闭接口文档（`gym-server.env` 中 `SPRINGDOC_*`）。

### 8.4 发布到服务器

方案与手册见 `deploy/README.md`。服务器通过 `~/.ssh/config` 别名 `gym-server` 免密登录；使用便携工具链时把 JDK/Maven 通过环境变量传给脚本：

```bash
# 首次部署 / 日常发布 / 回滚
JAVA_HOME=<JDK17目录> MVN=<mvn路径> MVN_ARGS=-Dmaven.repo.local=<本地仓库> deploy/release.sh --init
JAVA_HOME=<JDK17目录> MVN=<mvn路径> MVN_ARGS=-Dmaven.repo.local=<本地仓库> deploy/release.sh
deploy/release.sh --rollback
```

发布流程为「备份数据库 → 停应用 → 替换 → 启动 → 冒烟」，重启会使全部用户掉线，须在非营业时段执行。

## 9. 禁止事项（红线）

1. 禁止更换技术栈或升级锁定选型的大版本。
2. 禁止跳过文档更新（§6）直接声称任务完成。
3. 禁止提交密钥、密码、`.env`、`node_modules/`、构建产物。
4. 禁止未经用户确认的破坏性操作（删库、force push、线上改表不备份、删除用户数据）。
5. 禁止绕过自测（§7）宣称功能完成；「能跑」不等于「验收通过」。
6. 需求不清晰时禁止自行脑补实现——先在 `PROGRESS.md` 登记疑问，向用户确认后再动工。
7. 禁止在 main 上直接做大型改动；功能一律走分支。

## 10. 状态速览指针

当前进度**永远**看 `PROGRESS.md`；本文件不记录状态（避免双份维护过期）。本文件只在规范变化时更新，并须在 `CHANGELOG.md` 记录。

> AI生成
