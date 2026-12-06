#!/usr/bin/env bash
# 发布脚本（在本地仓库任意位置执行均可）。整体流程对应 docs/PRD.md 7.5：
# 本地构建 → 上传产物 → 服务器端「备份数据库 → 停应用 → 替换 → 启动 → 冒烟」，启动失败自动回滚。
# 用法：
#   deploy/release.sh                构建前后端并发布
#   deploy/release.sh --skip-build   不重新构建，发布 server/target 与 web/dist 里现有的产物
#   deploy/release.sh --init         首次部署：先在服务器执行 setup-server.sh 初始化环境，再发布
#   deploy/release.sh --rollback     回滚到上一版产物并重启
# 环境变量：
#   SSH_TARGET  服务器登录目标，默认 gym-server（~/.ssh/config 别名，要求 root 免密登录）
#   MVN         Maven 可执行文件，默认 PATH 里的 mvn；JDK 通过 JAVA_HOME 指定
#   MVN_ARGS    附加 Maven 参数，例如 -Dmaven.repo.local=指定本地仓库
# 兼容 macOS 自带的 bash 3.2，不使用 bash 4+ 特性。
set -euo pipefail
cd "$(dirname "$0")/.."

SSH_TARGET=${SSH_TARGET:-gym-server}
REMOTE=/opt/gym
MODE=release
SKIP_BUILD=0
for arg in "$@"; do
  case "$arg" in
    --init) MODE=init ;;
    --skip-build) SKIP_BUILD=1 ;;
    --rollback) MODE=rollback ;;
    *) echo "未知参数：${arg}（可用：--init / --skip-build / --rollback）" >&2; exit 1 ;;
  esac
done

if [ "$MODE" = rollback ]; then
  ssh "$SSH_TARGET" bash "$REMOTE/deploy/remote-release.sh" --rollback
  exit
fi

if [ "$SKIP_BUILD" -eq 0 ]; then
  echo "==> 构建后端（含单元测试）"
  # MVN_ARGS：透传额外 Maven 参数，例如便携工具链的 -Dmaven.repo.local=...（见 AGENTS.md §8.1）
  # shellcheck disable=SC2086  # 需要按空白拆成多个参数
  (cd server && "${MVN:-mvn}" -B package ${MVN_ARGS:-})
  echo "==> 构建前端"
  (cd web && npm run build)
fi

# target 下可能残留历史版本：按修改时间取最新的可执行 jar（.jar.original 不匹配该通配）
JAR=
for f in server/target/gym-server-*.jar; do
  if [ -z "$JAR" ] || [ "$f" -nt "$JAR" ]; then JAR=$f; fi
done
[ -f "$JAR" ] || { echo "找不到后端 jar（server/target/gym-server-*.jar），请先构建或去掉 --skip-build" >&2; exit 1; }
[ -f web/dist/index.html ] || { echo "找不到前端产物 web/dist/index.html，请先构建或去掉 --skip-build" >&2; exit 1; }

# 线上代码版本留档到服务器 /opt/gym/RELEASE，便于核对线上跑的是哪次提交
COMMIT=$(git rev-parse --short HEAD)
DIRTY=
[ -z "$(git status --porcelain)" ] || DIRTY='（含未提交改动）'
RELEASE_INFO="commit ${COMMIT}${DIRTY}，发布于 $(date '+%F %T')"

# macOS 的 tar（bsdtar）默认会把扩展属性与 AppleDouble 元数据写进包，Linux 端 GNU tar 解包时逐个告警；
# 这两个参数只有 bsdtar 认识，按实现自适应。--exclude 顺带滤掉 .DS_Store
TAR_FLAGS=
# 先取完整输出再判断：pipefail 下 `--version | grep -q` 一旦 grep 提前退出，tar 可能被误判
if [[ $(tar --version 2>/dev/null) == *bsdtar* ]]; then
  TAR_FLAGS='--no-xattrs --no-mac-metadata'
  export COPYFILE_DISABLE=1
fi

echo "==> 上传部署脚本与建表脚本"
STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT
cp -R deploy/. "$STAGE/"
mkdir "$STAGE/db"
cp server/src/main/resources/db/migration/*.sql "$STAGE/db/"
# shellcheck disable=SC2086  # TAR_FLAGS 需要按空白拆成多个参数
tar -C "$STAGE" $TAR_FLAGS --exclude=.DS_Store -cf - . \
  | ssh "$SSH_TARGET" "install -d -m 755 $REMOTE/deploy && tar -C $REMOTE/deploy -xf -"

echo "==> 上传后端 jar 与前端静态资源"
# shellcheck disable=SC2086
tar -C web/dist $TAR_FLAGS --exclude=.DS_Store -cf - . \
  | ssh "$SSH_TARGET" "rm -rf /var/www/gym.new && install -d -m 755 /var/www/gym.new && tar -C /var/www/gym.new -xf - && chmod -R a+rX /var/www/gym.new"
ssh "$SSH_TARGET" "cat > $REMOTE/gym-server.jar.new && chmod 644 $REMOTE/gym-server.jar.new" < "$JAR"
ssh "$SSH_TARGET" "cat > $REMOTE/RELEASE" <<< "$RELEASE_INFO"

echo "==> 服务器端发布"
if [ "$MODE" = init ]; then
  ssh "$SSH_TARGET" bash "$REMOTE/deploy/remote-release.sh" --init
else
  ssh "$SSH_TARGET" bash "$REMOTE/deploy/remote-release.sh"
fi
