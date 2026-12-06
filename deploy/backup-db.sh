#!/usr/bin/env bash
# 业务库每日备份（docs/PRD.md 7.4）。由 setup-server.sh 登记为 cron，每日 02:00 以 root 运行。
# 产物：/data/backup/daily 保留最近 7 天；每周日另存一份到 weekly，保留最近 4 份。
set -euo pipefail

BACKUP_DIR=/data/backup
DB_NAME=gym_lesson
STAMP=$(date +%F)

install -d -m 700 "$BACKUP_DIR/daily" "$BACKUP_DIR/weekly"

# root 走 auth_socket 经本机 socket 连接，服务器上无需保存数据库 root 密码。
# --single-transaction：InnoDB 一致性快照，不锁表、不影响营业。
# 先写临时文件再改名，避免中途失败留下看似可用的半个备份。
DUMP=$BACKUP_DIR/daily/$DB_NAME-$STAMP.sql.gz
mysqldump --single-transaction "$DB_NAME" | gzip > "$DUMP.tmp"
mv "$DUMP.tmp" "$DUMP"

# 周日（%u 的 7）留周备
if [ "$(date +%u)" = "7" ]; then
  cp "$DUMP" "$BACKUP_DIR/weekly/"
fi

# 过期清理：日备超 7 天；周备只留最新 4 份（nullglob：首周还没有周备时不报错）
find "$BACKUP_DIR/daily" -name "$DB_NAME-*.sql.gz" -mtime +7 -delete
shopt -s nullglob
weeklies=("$BACKUP_DIR/weekly/$DB_NAME-"*.sql.gz)
if [ "${#weeklies[@]}" -gt 4 ]; then
  ls -1t "${weeklies[@]}" | tail -n +5 | xargs -r rm -f
fi

echo "$(date '+%F %T') 备份完成：${DUMP}（$(du -h "$DUMP" | cut -f1)）"
