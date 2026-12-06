#!/usr/bin/env bash
# 服务器环境初始化（在服务器上以 root 执行；幂等，可重复运行）。
# 通常无需手工执行：本地 deploy/release.sh --init 会先把 deploy/ 上传到 /opt/gym/deploy/ 再调用本脚本。
# 内容对应 docs/PRD.md 7.1 / 7.2 / 7.4：时区、JDK 17 + MySQL 8.0 + Nginx、MySQL 仅本机监听与内存调优、
# 应用运行账号与目录、环境变量文件（首次运行生成随机密码）、systemd 单元、Nginx 站点、每日备份。
set -euo pipefail

APP_USER=gym
APP_DIR=/opt/gym
DEPLOY_DIR=$APP_DIR/deploy
ENV_FILE=$APP_DIR/gym-server.env
WEB_DIR=/var/www/gym
LOG_DIR=/var/log/gym
BACKUP_DIR=/data/backup
DB_NAME=gym_lesson
DB_USER=gym_app

[ "$(id -u)" -eq 0 ] || { echo "必须以 root 执行" >&2; exit 1; }
[ -f "$DEPLOY_DIR/gym-server.service" ] || { echo "缺少 ${DEPLOY_DIR}，请先在本地执行 deploy/release.sh --init" >&2; exit 1; }

# 12 位字母数字随机密码：不含 + / = 等符号，免去 shell、systemd EnvironmentFile、SQL 三处的转义问题
gen_password() { head -c 64 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | cut -c1-12; }

echo "==> 系统时区"
timedatectl set-timezone Asia/Shanghai

# DPkg::Lock::Timeout：等自动更新释放 apt 锁，而不是直接失败
echo "==> 安装 JDK 17 / MySQL 8.0 / Nginx"
export DEBIAN_FRONTEND=noninteractive
apt-get -o DPkg::Lock::Timeout=300 update -qq
# curl / openssl 是后续冒烟与随机密码生成的前置依赖，不假设镜像自带
apt-get -o DPkg::Lock::Timeout=300 install -y -qq openjdk-17-jre-headless mysql-server-8.0 nginx curl openssl >/dev/null

# 2G 机型内存偏紧（PRD 7.1），用 swap 兜住偶发内存尖峰，避免 OOM 直接杀掉 MySQL 或应用
echo "==> 交换分区"
# 直接读 /proc/swaps 而不是解析 swapon --show：不走管道，避免 pipefail 下 grep 提前退出造成误判
swap_active() { awk '$1 == "/swapfile" { found = 1 } END { exit !found }' /proc/swaps; }
if ! swap_active; then
  if [ ! -f /swapfile ]; then
    # fallocate 瞬间完成；个别文件系统不支持时退回 dd
    fallocate -l 2G /swapfile 2>/dev/null || dd if=/dev/zero of=/swapfile bs=1M count=2048 status=none
    chmod 600 /swapfile
    mkswap /swapfile >/dev/null
  fi
  if ! swapon /swapfile 2>/dev/null; then
    # 启用失败必须清理且绝不写 fstab：无效的 swap 项会拖慢甚至卡住开机
    rm -f /swapfile
    echo "警告：交换分区启用失败，已跳过（不影响部署）"
  fi
fi
if swap_active; then
  grep -q '^/swapfile ' /etc/fstab || echo '/swapfile none swap sw 0 0' >> /etc/fstab
  # 尽量少换出常驻内存，swap 只作兜底；该项调优失败不影响 swap 本身生效
  echo 'vm.swappiness = 10' > /etc/sysctl.d/90-gym.conf
  sysctl -q -p /etc/sysctl.d/90-gym.conf || echo "警告：vm.swappiness 设置失败，已跳过（不影响部署）"
fi

echo "==> MySQL：调优参数、建库、应用账号"
if ! cmp -s "$DEPLOY_DIR/mysql-gym.cnf" /etc/mysql/mysql.conf.d/zz-gym.cnf; then
  install -m 644 "$DEPLOY_DIR/mysql-gym.cnf" /etc/mysql/mysql.conf.d/zz-gym.cnf
  systemctl restart mysql
fi
systemctl is-enabled mysql >/dev/null 2>&1 || systemctl enable mysql
# 等 MySQL 就绪；root 走 auth_socket 经本机 socket 连接，服务器上不需要保存数据库 root 密码
mysql_ready=
for _ in $(seq 1 30); do
  if mysql -e 'SELECT 1' >/dev/null 2>&1; then mysql_ready=1; break; fi
  sleep 1
done
[ -n "$mysql_ready" ] || { echo "MySQL 30 秒内未就绪，请查看 journalctl -u mysql" >&2; exit 1; }

if [ -f "$ENV_FILE" ]; then
  DB_PASSWORD=$(sed -n 's/^DB_PASSWORD=//p' "$ENV_FILE")
  [ -n "$DB_PASSWORD" ] || { echo "$ENV_FILE 缺少 DB_PASSWORD" >&2; exit 1; }
else
  DB_PASSWORD=$(openssl rand -hex 16)
  # 子 shell 里收紧 umask：文件创建即 600，密码不经过宽权限的中间状态
  (umask 077; sed \
    -e "s|^DB_PASSWORD=.*|DB_PASSWORD=$DB_PASSWORD|" \
    -e "s|^GYM_SUPER_PASSWORD=.*|GYM_SUPER_PASSWORD=$(gen_password)|" \
    -e "s|^GYM_ADMIN_PASSWORD=.*|GYM_ADMIN_PASSWORD=$(gen_password)|" \
    "$DEPLOY_DIR/gym-server.env.example" > "$ENV_FILE")
  # 自检：三个密码必须是完整的随机值。随机源异常时宁可初始化失败，也绝不能带着空密码对外上线
  if ! grep -Eq '^DB_PASSWORD=[0-9a-f]{32}$' "$ENV_FILE" \
    || [[ $(grep -Ec '^GYM_(SUPER|ADMIN)_PASSWORD=[A-Za-z0-9]{12}$' "$ENV_FILE") != 2 ]]; then
    rm -f "$ENV_FILE"
    echo "生成 ${ENV_FILE} 失败：密码为空或格式不符，请重新执行" >&2
    exit 1
  fi
  echo "已生成 ${ENV_FILE}：数据库密码与初始账号密码均为随机值，仅 root 可读"
fi

mysql --default-character-set=utf8mb4 <<SQL
CREATE DATABASE IF NOT EXISTS \`$DB_NAME\` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
CREATE USER IF NOT EXISTS '$DB_USER'@'localhost' IDENTIFIED BY '$DB_PASSWORD';
CREATE USER IF NOT EXISTS '$DB_USER'@'127.0.0.1' IDENTIFIED BY '$DB_PASSWORD';
-- 以环境变量文件为准同步密码：改过 env 后重跑本脚本即可生效
ALTER USER '$DB_USER'@'localhost' IDENTIFIED BY '$DB_PASSWORD';
ALTER USER '$DB_USER'@'127.0.0.1' IDENTIFIED BY '$DB_PASSWORD';
-- 最小权限：应用运行期只做增删改查；建表与变更脚本由 root 执行
GRANT SELECT, INSERT, UPDATE, DELETE ON \`$DB_NAME\`.* TO '$DB_USER'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON \`$DB_NAME\`.* TO '$DB_USER'@'127.0.0.1';
SQL

# 迁移脚本按版本顺序执行：V1 建表，V2 起为增量变更。
# V1 末尾带非幂等的初始数据（分馆/字典/阈值），所以整组脚本只能对空库执行
table_count=$(mysql -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = '$DB_NAME'")
if [ "$table_count" -eq 0 ]; then
  for sql in "$DEPLOY_DIR"/db/V*.sql; do
    mysql --default-character-set=utf8mb4 "$DB_NAME" < "$sql"
    echo "空库：已执行 $(basename "$sql")"
  done
else
  echo "库内已有 $table_count 张表：跳过建表（后续增量脚本按 PRD 7.5 在发布时手工执行）"
fi

echo "==> 应用运行账号与目录"
id -u "$APP_USER" >/dev/null 2>&1 || useradd --system --user-group --home-dir "$APP_DIR" --shell /usr/sbin/nologin "$APP_USER"
# 程序与配置归 root，运行账号只读（进程被攻破也改不了自身程序）；仅日志目录归运行账号
install -d -m 755 -o root -g root "$APP_DIR" "$DEPLOY_DIR" "$WEB_DIR"
install -d -m 750 -o "$APP_USER" -g "$APP_USER" "$LOG_DIR"
install -d -m 700 "$BACKUP_DIR"

# 只安装并设为开机自启；启动交给发布脚本（首次初始化时还没有 jar）
echo "==> systemd 单元"
install -m 644 "$DEPLOY_DIR/gym-server.service" /etc/systemd/system/gym-server.service
systemctl daemon-reload
systemctl is-enabled gym-server >/dev/null 2>&1 || systemctl enable gym-server >/dev/null 2>&1

echo "==> Nginx 站点"
install -m 644 "$DEPLOY_DIR/nginx-gym.conf" /etc/nginx/sites-available/gym
ln -sfn /etc/nginx/sites-available/gym /etc/nginx/sites-enabled/gym
# 发行版默认站点占用同一个 80 default_server，与本项目冲突
rm -f /etc/nginx/sites-enabled/default
nginx -t -q
systemctl is-enabled nginx >/dev/null 2>&1 || systemctl enable nginx >/dev/null 2>&1
systemctl reload nginx 2>/dev/null || systemctl restart nginx

echo "==> 每日备份（02:00）"
cat > /etc/cron.d/gym-backup <<'CRON'
# 业务库每日备份（docs/PRD.md 7.4）
0 2 * * * root /opt/gym/deploy/backup-db.sh >> /var/log/gym/backup.log 2>&1
CRON
chmod 644 /etc/cron.d/gym-backup
# 立即跑一次，确认备份链路可用
"$DEPLOY_DIR/backup-db.sh"

echo "==> 初始化完成"
echo "Java:  $(java -version 2>&1 | sed -n 1p)"
echo "MySQL: $(mysql -N -e 'SELECT VERSION()')"
echo "Nginx: $(nginx -v 2>&1)"
echo "初始账号与数据库密码保存在 ${ENV_FILE}（仅 root 可读）"
echo "下一步：本地执行 deploy/release.sh 发布应用"
