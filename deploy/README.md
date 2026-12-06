# 部署手册（deploy/）

> 对应 `docs/PRD.md` 第 7 章。方案：单台云服务器**原生安装** Nginx + MySQL 8.0 + JDK 17，后端 jar 由 systemd 托管、Nginx 统一入口（PRD §2 锁定选型）。
> 原则：能一条命令做完的事不写成手工步骤；密码只存在服务器 `/opt/gym/gym-server.env`（root 600），绝不进仓库、不进聊天记录。

## 1. 方案说明：为什么不用 Docker

- **内存**：2 核 2G 机型按 PRD 7.1 评估本就偏紧，Docker 守护进程还要常驻约 100–150MB。
- **国内网络**：云服务器直连 Docker Hub 拉镜像不稳定，需另行配置镜像加速，首次部署容易卡住。
- **复杂度**：单机只有 Nginx、jar、MySQL 三个进程，原生安装层级最少、排障最直接，也与 PRD 7.2 的 systemd 约定一致。

若后续确实需要 Docker（同机跑多个应用、强调环境可复现），按 AGENTS.md §2 先在 `PROGRESS.md`「阻塞与风险」登记并经确认后更新 PRD，再实施。

## 2. 文件一览

| 文件 | 在哪执行 | 作用 |
| --- | --- | --- |
| `release.sh` | 本地 | 入口：构建 → 上传 → 调用服务器端发布；`--init` 首次部署；`--rollback` 回滚 |
| `setup-server.sh` | 服务器（由 `--init` 自动调用） | 一次性环境初始化，幂等可重跑 |
| `remote-release.sh` | 服务器（由 `release.sh` 自动调用） | 备份库 → 停应用 → 换产物 → 启动 → 冒烟；失败自动回滚 |
| `gym-server.env.example` | — | 环境变量模板，初始化时生成为服务器上的 `/opt/gym/gym-server.env` |
| `gym-server.service` | — | systemd 单元（专用运行账号 `gym`、自动重启、最小权限加固） |
| `nginx-gym.conf` | — | Nginx 站点：静态资源 + `/api/` 反代 + 基础限流 + gzip |
| `mysql-gym.cnf` | — | MySQL 调优：仅本机监听、`utf8mb4_general_ci`、连接数与内存 |
| `backup-db.sh` | 服务器（cron 每日 02:00） | 业务库备份与轮转（PRD 7.4） |

## 3. 前置条件

1. 服务器：Ubuntu 22.04 / 24.04，2 核 2G 起（PRD 7.1），可 root 登录。
2. 云厂商防火墙（安全组）放行 **22 / 80 / 443** 即可；3306、8080 由应用与数据库只监听 `127.0.0.1` 保证不对公网开放，无需额外规则。
3. 本机能免密登录服务器。首次使用先装公钥，再在 `~/.ssh/config` 配别名：

   ```bash
   ssh-copy-id -i ~/.ssh/id_ed25519.pub root@<服务器公网IP>
   cat >> ~/.ssh/config <<'EOF'
   Host gym-server
     HostName <服务器公网IP>
     User root
     IdentityFile ~/.ssh/id_ed25519
   EOF
   ```

4. 本机构建环境：Node ≥ 18、JDK 17、Maven 3.9（见 AGENTS.md §8）。使用便携工具链时通过环境变量指定：

   ```bash
   JAVA_HOME=<JDK17目录> MVN=<mvn路径> MVN_ARGS=-Dmaven.repo.local=<本地仓库> deploy/release.sh
   ```

## 4. 首次部署

```bash
deploy/release.sh --init
```

脚本会依次完成：

1. 本地构建后端（含单元测试）与前端；
2. 上传 `deploy/`、迁移脚本、jar、静态资源；
3. 服务器初始化（`setup-server.sh`）：时区 Asia/Shanghai、2G swap、安装 JDK 17 / MySQL 8.0 / Nginx、MySQL 调优并建库建应用账号、**仅对空库**按版本顺序执行全部迁移脚本（`V1__init.sql` 建表 → `V2__*.sql` 起的增量变更）、生成环境变量文件（随机密码）、安装 systemd 单元与 Nginx 站点、登记每日备份并立即跑一次；
4. 启动应用并冒烟（本机健康检查 + 经 Nginx 访问接口与首页）。

完成后：

- 浏览器打开 `http://<服务器公网IP>`。
- 初始账号密码查看：`ssh gym-server cat /opt/gym/gym-server.env`（超管 `GYM_SUPER_*`、分管长 `GYM_ADMIN_*`）。系统不强制首登改密，移交时请提醒馆方登录后尽快修改（右上角钥匙图标）。密码不经过聊天工具传递。
- 初始账号只在库内没有该角色账号时创建；此后改环境变量里的这些项不再生效。

## 5. 日常发布与回滚

```bash
deploy/release.sh                # 构建并发布
deploy/release.sh --skip-build   # 发布已有产物
deploy/release.sh --rollback     # 回滚到上一版（服务器上也可执行：bash /opt/gym/deploy/remote-release.sh --rollback）
```

- 流程对应 PRD 7.5：备份数据库 → 停应用 → 替换 → 启动 → 冒烟。新版本启动失败会自动回滚上一版并以非零码退出。
- **重启后端会让所有在线用户掉线重登**（登录会话存于进程内存），发布请选非营业时段；停机窗口约为 JVM 启动的 10–30 秒。
- 只保留最近一版产物作回滚用；发布前的库备份在 `/data/backup/prerelease/`（保留 30 天）。
- 数据库结构变更一律追加新的 `Vxx__desc.sql`（已执行过的旧脚本不回改），在服务器手工执行，禁止线上无脚本改表（AGENTS.md §5）。`release.sh` 每次都会把 `server/src/main/resources/db/migration/*.sql` 上传到 `/opt/gym/deploy/db/`。**默认先执行脚本、再发布**（新版本代码通常依赖新结构）：`mysql gym_lesson < /opt/gym/deploy/db/Vxx__desc.sql`。例外：脚本删除或改名了**旧版代码仍在使用的列/表**时顺序相反——先发布、再执行脚本，否则旧版会报错；以脚本头部注释为准（首个此类脚本：`V2__remove_must_change_pwd.sql`）。新装环境由 `--init` 自动执行全部脚本，无需手工处理。执行过这类「删旧列」脚本后，`--rollback` 回到旧版 jar 前要先把该列加回，否则旧版登录会报错（V2 对应 `ALTER TABLE sys_user ADD COLUMN must_change_pwd TINYINT NOT NULL DEFAULT 1;`）。
- 发布请从已提交的工作区进行，脚本会把 commit 写入服务器 `/opt/gym/RELEASE`；有未提交改动时会标注「含未提交改动」。

## 6. 运维速查（服务器上执行）

```bash
systemctl status gym-server            # 运行状态
journalctl -u gym-server -n 100 -f     # 启动/崩溃日志（实时）
tail -f /var/log/gym/server.log        # 应用日志（按天滚动，保留 30 天）
systemctl restart gym-server           # 重启后端（改完 gym-server.env 后执行）
cat /opt/gym/RELEASE                   # 线上版本对应的 commit
nginx -t && systemctl reload nginx     # 改 Nginx 配置后
```

临时开启接口文档排查问题：把 `/opt/gym/gym-server.env` 里 `SPRINGDOC_*` 两项改为 `true` 并重启，用完改回。

## 7. 备份与恢复（PRD 7.4）

- 每日 02:00 自动备份：`/data/backup/daily/`（保留 7 天），每周日另存 `/data/backup/weekly/`（保留 4 份）；执行记录在 `/var/log/gym/backup.log`。
- 手动备份：`/opt/gym/deploy/backup-db.sh`。
- 恢复（先停应用，避免恢复期间有新写入）：

  ```bash
  systemctl stop gym-server
  zcat /data/backup/daily/gym_lesson-YYYY-MM-DD.sql.gz | mysql gym_lesson
  systemctl start gym-server
  ```

- 建议每月把一份周备下载到馆方电脑或网盘，防服务器整机故障。

## 8. 域名与 HTTPS（PRD 7.3）

当前按公网 IP 走 HTTP 访问。切换域名前需确认：

1. 域名的 **ICP 备案**已完成——大陆节点服务器未备案的域名无法通过 80/443 访问（馆方为经营主体，通常以企业/个体工商户名义备案）；
2. A 记录已解析到服务器公网 IP；
3. 在服务器执行 `apt install certbot python3-certbot-nginx && certbot --nginx -d 域名`，certbot 会自动在 `/etc/nginx/sites-available/gym` 追加 443 段与 80→443 跳转，证书 90 天自动续期。

## 9. 已知注意事项

- **服务器实际可用内存约 1.6G**：阿里云 2G 轻量机 `MemTotal` 实测 1613MB（低于 PRD 7.1 评估假设的 2GB），且默认无交换分区。因此 JVM 堆上限取 512m 而非 PRD 的 768m（见 `gym-server.env.example` 注释），初始化脚本会建 2G swapfile 兜底。若高峰期吃紧，优先升配 2核4G 再调回 768m。
- **健康检查不查数据库**：`/api/v1/health` 是进程存活探针。应用在初始化数据失败（如数据库未就绪）时会先短暂可访问再自行退出，因此发布脚本在探活成功后会隔 3 秒再确认一次；监控告警接入时（PRD 7.6）同样不要只看单次探测。
- **本地与生产的 MySQL 版本**：生产为发行版自带的 8.0；本地若用 `mysql:8` 镜像实际是 8.4，建议本地改用 `mysql:8.0` 保持一致。
