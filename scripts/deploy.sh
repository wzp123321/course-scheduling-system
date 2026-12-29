#!/usr/bin/env bash
# 前后端一键部署（Linux 服务器，单机单体）
#
# 必填环境变量：
#   DB_NAME / DB_USER / DB_PASSWORD         MySQL 数据库名与最小权限账号
# 可选环境变量：
#   DB_HOST=127.0.0.1  DB_PORT=3306
#   BACKEND_PORT=18080  NGINX_PORT=10097
#   DEPLOY_DIR=/opt/course-scheduling
#   NGINX_HTML_ROOT=/usr/share/nginx/html   前端整个文件夹放到其下 web/courseSchedulingWeb/
#   APP_JWT_SECRET                          未设置时自动生成 32 字节随机密钥并写入 env 文件
#   APP_AGENT_ENABLED / APP_AGENT_BASE_URL / APP_AGENT_API_KEY / APP_AGENT_MODEL / APP_AGENT_ALLOWED_BASE_URLS
# 用法：
#   DB_NAME=course_scheduling DB_USER=css DB_PASSWORD='***' bash scripts/deploy.sh
#   DB_NAME=course_scheduling DB_USER=css DB_PASSWORD='***' bash scripts/deploy.sh --dry-run
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DRY_RUN=0
SKIP_BUILD=0
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --skip-build) SKIP_BUILD=1 ;;
    *) echo "未知参数: $arg" >&2; exit 2 ;;
  esac
done

DB_HOST="${DB_HOST:-127.0.0.1}"
DB_PORT="${DB_PORT:-3306}"
BACKEND_PORT="${BACKEND_PORT:-18080}"
NGINX_PORT="${NGINX_PORT:-10097}"
DEPLOY_DIR="${DEPLOY_DIR:-/opt/course-scheduling}"
NGINX_HTML_ROOT="${NGINX_HTML_ROOT:-/usr/share/nginx/html}"
FRONTEND_DIR="$NGINX_HTML_ROOT/web/courseSchedulingWeb"
ENV_FILE="/etc/default/course-scheduling"
SERVICE_NAME="course-scheduling"
NGINX_CONF="/etc/nginx/conf.d/course-scheduling.conf"

: "${DB_NAME:?请设置 DB_NAME}"
: "${DB_USER:?请设置 DB_USER}"
: "${DB_PASSWORD:?请设置 DB_PASSWORD}"

log() { echo "[deploy] $*"; }
run() { if [ "$DRY_RUN" = "0" ]; then "$@"; else echo "[dry-run] $*"; fi; }
# 含口令/密钥的命令不在 dry-run 中展开，避免打印到终端或日志
run_quiet() {
  local label="$1"; shift
  if [ "$DRY_RUN" = "0" ]; then
    bash -c "$@"
  else
    echo "[dry-run] $label"
  fi
}

for cmd in java mvn node npm mysql nginx systemctl openssl; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    if [ "$DRY_RUN" = "0" ]; then echo "缺少命令: $cmd" >&2; exit 1; fi
    echo "[dry-run] 本机缺少命令（目标服务器需具备）: $cmd"
  fi
done

if [ "$SKIP_BUILD" = "0" ]; then
  log "构建后端 jar"
  run bash -c "cd '$ROOT/course-scheduling-server' && mvn -q -DskipTests package"
  log "构建前端 dist"
  run bash -c "cd '$ROOT/course-scheduling-web' && npm ci && npm run build"
fi

JAR="$ROOT/course-scheduling-server/target/course-scheduling-server-1.0.0.jar"
DIST="$ROOT/course-scheduling-web/dist"
[ -f "$JAR" ] || { echo "未找到后端制品: $JAR" >&2; exit 1; }
[ -d "$DIST" ] || { echo "未找到前端制品: $DIST" >&2; exit 1; }

export MYSQL_PWD="$DB_PASSWORD"
MYSQL="mysql -h$DB_HOST -P$DB_PORT -u$DB_USER --default-character-set=utf8mb4"
log "初始化数据库 $DB_NAME（仅空库导入 v1.0 建表脚本；已有库执行 upgrade 增量脚本）"
run bash -c "$MYSQL -e \"CREATE DATABASE IF NOT EXISTS \\\`$DB_NAME\\\` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci\""
if [ "$DRY_RUN" = "0" ]; then
  TABLE_COUNT="$($MYSQL -N -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='$DB_NAME'" 2>/dev/null || echo 0)"
else
  TABLE_COUNT=1
fi
if [ "$TABLE_COUNT" = "0" ]; then
  for f in "$ROOT"/course-scheduling-server/src/main/resources/db/v1.0/*.sql; do
    run bash -c "$MYSQL '$DB_NAME' < '$f'"
  done
fi
for f in "$ROOT"/course-scheduling-server/src/main/resources/db/upgrade/*.sql; do
  [ -f "$f" ] || continue
  run bash -c "$MYSQL '$DB_NAME' < '$f'"
done

log "部署制品到 $DEPLOY_DIR"
run mkdir -p "$DEPLOY_DIR/server" "$DEPLOY_DIR/data/uploads" "$NGINX_HTML_ROOT/web"
run cp "$JAR" "$DEPLOY_DIR/server/course-scheduling-server-1.0.0.jar"
run rm -rf "$FRONTEND_DIR"
run cp -r "$DIST" "$FRONTEND_DIR"

if [ -z "${APP_JWT_SECRET:-}" ]; then
  APP_JWT_SECRET="$(openssl rand -hex 32)"
  log "未注入 APP_JWT_SECRET，已生成随机密钥写入 $ENV_FILE"
fi

log "写入 systemd 环境文件 $ENV_FILE"
run_quiet "写入 systemd 环境文件 $ENV_FILE（内容已省略）" "umask 077; cat > '$ENV_FILE' <<EOF
SPRING_PROFILES_ACTIVE=prod
SERVER_PORT=$BACKEND_PORT
SPRING_DATASOURCE_URL=jdbc:mysql://$DB_HOST:$DB_PORT/$DB_NAME?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true
SPRING_DATASOURCE_USERNAME=$DB_USER
SPRING_DATASOURCE_PASSWORD=$DB_PASSWORD
APP_JWT_SECRET=$APP_JWT_SECRET
APP_UPLOAD_DIR=$DEPLOY_DIR/data/uploads
APP_AGENT_ENABLED=\${APP_AGENT_ENABLED:-false}
APP_AGENT_BASE_URL=\${APP_AGENT_BASE_URL:-}
APP_AGENT_API_KEY=\${APP_AGENT_API_KEY:-}
APP_AGENT_MODEL=\${APP_AGENT_MODEL:-}
APP_AGENT_ALLOWED_BASE_URLS=\${APP_AGENT_ALLOWED_BASE_URLS:-}
EOF"

log "安装 systemd 服务 $SERVICE_NAME"
run_quiet "写入 systemd 服务文件 /etc/systemd/system/$SERVICE_NAME.service" "cat > '/etc/systemd/system/$SERVICE_NAME.service' <<EOF
[Unit]
Description=Course Scheduling Server
After=network.target mysql.service mysqld.service
[Service]
Type=simple
EnvironmentFile=$ENV_FILE
WorkingDirectory=$DEPLOY_DIR/server
ExecStart=/usr/bin/java -jar $DEPLOY_DIR/server/course-scheduling-server-1.0.0.jar
Restart=on-failure
RestartSec=5
[Install]
WantedBy=multi-user.target
EOF"
run systemctl daemon-reload
run systemctl enable "$SERVICE_NAME"
run systemctl restart "$SERVICE_NAME"

log "安装 Nginx 配置 $NGINX_CONF"
run bash -c "sed -e 's|__FRONTEND_ROOT__|$NGINX_HTML_ROOT|g' -e 's|listen 8081;|listen $NGINX_PORT;|g' \
  -e 's|listen \[::\]:8081;|listen [::]:$NGINX_PORT;|g' -e 's|127.0.0.1:8080|127.0.0.1:$BACKEND_PORT|g' \
  '$ROOT/deploy/nginx.conf' > '$NGINX_CONF'"
run nginx -t
run systemctl reload nginx

if [ "$DRY_RUN" = "0" ]; then
  log "等待后端就绪"
  for _ in $(seq 1 30); do
    CODE="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$BACKEND_PORT/api/meta/enums" || true)"
    [ "$CODE" = "401" ] && break
    sleep 2
  done
  [ "$CODE" = "401" ] || { echo "后端健康检查失败（/api/meta/enums 期望 401，实得 $CODE）" >&2; exit 1; }
  FRONT_CODE="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$NGINX_PORT/web/courseSchedulingWeb/about.json" || true)"
  [ "$FRONT_CODE" = "200" ] || { echo "前端健康检查失败（about.json 期望 200，实得 $FRONT_CODE）" >&2; exit 1; }
  log "部署完成：http://<服务器IP>:$NGINX_PORT/web/courseSchedulingWeb/"
else
  log "dry-run 完成，未执行任何变更"
fi
