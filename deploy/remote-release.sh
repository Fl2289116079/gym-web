#!/usr/bin/env bash
# 服务器端发布动作（root 执行；由本地 deploy/release.sh 上传产物后调用，一般无需手工运行）。
# 流程对应 docs/PRD.md 7.5：备份数据库 → 停应用 → 替换 jar / 静态资源 → 启动 → 冒烟验证。
#   bash /opt/gym/deploy/remote-release.sh             用已上传的 *.new 产物发布；启动失败自动回滚
#   bash /opt/gym/deploy/remote-release.sh --rollback  手工回滚到上一版产物
#   bash /opt/gym/deploy/remote-release.sh --init      发布前先执行 setup-server.sh（仅首次部署）
# 注意：登录会话存于后端进程内存（Sa-Token 默认存储），每次重启后所有用户都要重新登录，发布请选非营业时段。
set -euo pipefail

APP_DIR=/opt/gym
JAR=$APP_DIR/gym-server.jar
JAR_NEW=$APP_DIR/gym-server.jar.new
JAR_PREV=$APP_DIR/gym-server.jar.prev
WEB_DIR=/var/www/gym
WEB_NEW=/var/www/gym.new
WEB_PREV=/var/www/gym.prev
BACKUP_DIR=/data/backup
DB_NAME=gym_lesson
HEALTH_URL=http://127.0.0.1:8080/api/v1/health
MODE=release

for arg in "$@"; do
  case "$arg" in
    --init) MODE=init ;;
    --rollback) MODE=rollback ;;
    *) echo "未知参数：$arg" >&2; exit 1 ;;
  esac
done

# 等后端通过本机健康检查；JVM 冷启动约 10~30 秒，上限留到 120 秒。
# 探活成功后隔几秒再确认一次：应用在初始化数据失败（如数据库不可用）时，会先短暂可访问再自行退出
# （Spring Boot 在执行 ApplicationRunner 之前就已开始对外服务），只看一次会把「即将退出」误判为成功。
wait_healthy() {
  local _
  for _ in $(seq 1 60); do
    if curl -fsS --max-time 2 "$HEALTH_URL" >/dev/null 2>&1; then
      sleep 3
      curl -fsS --max-time 2 "$HEALTH_URL" >/dev/null 2>&1 && return 0
    fi
    sleep 2
  done
  return 1
}

backup_db() {
  install -d -m 700 "$BACKUP_DIR/prerelease"
  local file
  file=$BACKUP_DIR/prerelease/$DB_NAME-$(date +%Y%m%d-%H%M%S).sql.gz
  # root 走 auth_socket 连接，无需密码
  mysqldump --single-transaction "$DB_NAME" | gzip > "$file"
  find "$BACKUP_DIR/prerelease" -name "$DB_NAME-*.sql.gz" -mtime +30 -delete
  echo "数据库已备份：$file"
}

# 停应用 → 换产物 → 启动。jar 必须在停机后替换：JVM 运行期会按需回读 jar 内容，热替换会让进程读错数据
# $1=release：*.new 上位、旧版留作 *.prev；$1=rollback：*.prev 换回
switch() {
  systemctl stop gym-server
  if [ "$1" = release ]; then
    [ -f "$JAR" ] && mv -f "$JAR" "$JAR_PREV"
    mv -f "$JAR_NEW" "$JAR"
    rm -rf -- "$WEB_PREV"
    [ -d "$WEB_DIR" ] && mv "$WEB_DIR" "$WEB_PREV"
    mv "$WEB_NEW" "$WEB_DIR"
  else
    rm -rf -- /var/www/gym
    mv -f "$JAR_PREV" "$JAR"
    mv "$WEB_PREV" "$WEB_DIR"
  fi
  systemctl start gym-server
}

# 先取完整响应再匹配：pipefail 下 `curl | grep -q` 一旦 grep 提前退出，curl 可能因 SIGPIPE 被误判为失败。
# 失败是调用方处理的情况，curl 的报错噪声不外露
contains() {
  local body
  body=$(curl -fsS --max-time 5 "$1" 2>/dev/null) && [[ $body == *"$2"* ]]
}

# 冒烟：后端本机健康检查 + 经 Nginx 访问接口与前端入口页。登录/消课/导出等业务冒烟见 docs/QA-CHECKLIST.md §1。
# 各步必须用 && 串联：本函数在 if 条件里调用，那种语境下 bash 会关闭函数内的 set -e，
# 若写成多行独立语句，任一步失败都会被后面的语句盖掉，返回值只剩最后一行（曾导致坏包被误报为发布成功）
smoke() {
  wait_healthy \
    && [ "$(systemctl is-active gym-server)" = active ] \
    && contains "$HEALTH_URL" '"code":0' \
    && contains http://127.0.0.1/api/v1/health '"code":0' \
    && contains http://127.0.0.1/ '<div id="root">'
}

print_failure() {
  echo "后端未通过健康检查，最近日志：" >&2
  journalctl -u gym-server -n 40 --no-pager >&2 || true
}

print_status() {
  echo "服务状态：$(systemctl is-active gym-server)"
  echo "健康检查：$(curl -fsS --max-time 5 "$HEALTH_URL")"
  echo "线上版本：$(cat "$APP_DIR/RELEASE" 2>/dev/null || echo 未知)"
  free -m | awk 'NR==2 {printf "内存占用：已用 %sMB / 共 %sMB\n", $3, $2}'
}

if [ "$MODE" = init ]; then
  bash "$APP_DIR/deploy/setup-server.sh"
fi

if [ "$MODE" = rollback ]; then
  if [ ! -f "$JAR_PREV" ] || [ ! -d "$WEB_PREV" ]; then
    echo "没有上一版产物，无法回滚" >&2
    exit 1
  fi
  switch rollback
  smoke || { print_failure; exit 1; }
  echo "已回滚到上一版"
  print_status
  exit 0
fi

[ -f "$JAR_NEW" ] && [ -d "$WEB_NEW" ] || { echo "缺少待发布产物（$JAR_NEW / ${WEB_NEW}），请用本地 deploy/release.sh 上传" >&2; exit 1; }
backup_db
switch release

if smoke; then
  echo "发布成功"
  print_status
  exit 0
fi

print_failure
if [ -f "$JAR_PREV" ]; then
  echo "新版本启动失败，自动回滚上一版" >&2
  switch rollback
  smoke || { echo "回滚后仍未通过健康检查，请人工介入" >&2; exit 1; }
  echo "已回滚到上一版" >&2
else
  # 首版发布失败：没有可回滚的版本，systemd 会按 Restart=always 持续重试这个坏包
  echo "首次发布即失败，没有上一版可回滚；服务处于自动重试状态，排查后重新执行 deploy/release.sh" >&2
fi
exit 1
