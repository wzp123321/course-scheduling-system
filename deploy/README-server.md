# 服务器部署手册 — 47.116.35.76（youkebu.xyz）

目标：后端（Spring Boot 8080）+ HTTPS（443 反代）部署到阿里云，供小程序体验版使用。
Web 管理端可同机部署（复用 `deploy/nginx.conf` 的子路径方案）。

## 时间线：备案是长周期项，其他都能先做

| 阶段 | 能做什么 | 卡点 |
|---|---|---|
| 今天 | 服务器装环境、部署后端、导入数据 | 无 |
| 备案中（1–2 周） | 用 IP 直连过渡（开发版小程序 + 调试模式可访问 `http://47.116.35.76:8080`） | 80/443 对域名关闭（阿里云拦截未备案域名），Let's Encrypt 也无法给未备案域名签国内可用的证书（可签但会被拦截） |
| 备案通过 | DNS 解析、certbot 签证书、Nginx 443 上线、BASE_URL 切换 | 无 |

## 第 0 步：域名（阿里云控制台，你操作）

1. 域名**实名认证**（买完当天必须做，否则解析不生效——这就是 `nslookup` 查不到的原因）
2. 提交 **ICP 备案**（.xyz 支持备案）：备案类型选「新增网站」，主体个人，服务器选这台 ECS
3. 备案通过后加 DNS 解析：`A 记录`，主机记录 `@` 和 `www`，记录值 `47.116.35.76`

## 第 1 步：服务器基础环境（SSH 上去执行）

```bash
# Alibaba Cloud Linux / CentOS
sudo dnf install -y java-21-openjdk java-21-openjdk-devel nginx
# 或 Ubuntu: sudo apt install -y openjdk-21-jdk nginx

# MySQL 8（阿里云 Linux 用官方 yum 源）
sudo dnf install -y mysql-server   # Ubuntu: sudo apt install -y mysql-server-8.0
sudo systemctl enable --now mysqld

# 创建库与账号（改成你自己的强密码）
sudo mysql -e "CREATE DATABASE course_scheduling DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci; CREATE USER 'css'@'localhost' IDENTIFIED BY '换成强密码'; GRANT ALL PRIVILEGES ON course_scheduling.* TO 'css'@'localhost';"
```

## 第 2 步：上传物料并导入数据

从本机上传（Git Bash）：

```bash
scp deploy/seed/course_scheduling-seed-20261231.sql deploy/nginx.conf root@47.116.35.76:/root/
scp course-scheduling-server/target/course-scheduling-server-*.jar root@47.116.35.76:/opt/css/
```

服务器导入数据：

```bash
sudo mysql course_scheduling < /root/course_scheduling-seed-20261231.sql
mysql -e "SELECT COUNT(*) FROM course_scheduling.css_region;"   # 应为 3640
```

## 第 3 步：systemd 服务

`/etc/systemd/system/css.service`：

```ini
[Unit]
Description=Course Scheduling Server
After=network.target mysqld.service

[Service]
User=root
WorkingDirectory=/opt/css
Environment=SPRING_PROFILES_ACTIVE=prod
Environment=SPRING_DATASOURCE_URL=jdbc:mysql://localhost:3306/course_scheduling?useUnicode=true&characterEncoding=utf8mb4&serverTimezone=Asia/Shanghai
Environment=SPRING_DATASOURCE_USERNAME=css
Environment=SPRING_DATASOURCE_PASSWORD=换成强密码
Environment=APP_JWT_SECRET=运行下方 openssl 命令生成
Environment=APP_UPLOAD_DIR=/opt/css/data/uploads
Environment=APP_LOG_DIR=/opt/css/logs
Environment=APP_WECHAT_APPID=wx4453cb21d5f72c89
Environment=APP_WECHAT_SECRET=你的AppSecret
ExecStart=/usr/bin/java -jar /opt/css/course-scheduling-server-*.jar
SuccessExitStatus=143
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
```

生成 JWT 密钥：`openssl rand -base64 48`（结果填进 APP_JWT_SECRET，**不要复用本机的**）。

公开注册默认关闭（`40301`）。首次初始化教师账号时临时加 `Environment=APP_AUTH_REGISTRATION_ENABLED=true`，注册完成后移除该行并重启；日常生产保持关闭。

生产日志落盘到 `APP_LOG_DIR`：`application.log`（30 天 / 2GB）与 `security-audit.log`（90 天 / 2GB），按日与 50MB 滚动压缩；每行含 traceId，可通过响应头 `X-Request-Id` 或请求头透传关联。

```bash
sudo systemctl daemon-reload && sudo systemctl enable --now css
curl -s -X POST http://127.0.0.1:8080/api/auth/login -H 'Content-Type: application/json' -d '{"phone":"13800000000","password":"x"}'
# 期望返回 errcode 40102（密码错误）= 服务正常
```

注意：备案前过渡期才临时放行 8080；**HTTPS 上线后必须在安全组删除 8080 公网入站规则**，只保留 80/443，避免绕过 Nginx 明文直连后端。阿里云控制台 → ECS → 安全组规则。

## 第 4 步：备案通过后上 HTTPS

```bash
# certbot 签发（域名已解析、备案通过后）
sudo dnf install -y certbot python3-certbot-nginx   # Ubuntu: apt install certbot python3-certbot-nginx
sudo certbot --nginx -d youkebu.xyz -d www.youkebu.xyz
```

Nginx 站点配置 `/etc/nginx/conf.d/course-scheduling.conf`（certbot 会自动改写 80→443，先写 80 版本）：

```nginx
server {
    listen 80;
    listen [::]:80;
    server_name youkebu.xyz www.youkebu.xyz;

    client_max_body_size 20m;   # 与后端 multipart 上限一致

    # HTTPS 上线后启用 HSTS（仅 HTTPS 响应生效）
    add_header Strict-Transport-Security "max-age=31536000; includeSubDomains" always;

    # 小程序 + Web 共用的 API 反代（保留 X-Forwarded-For/Proto，后端仅信任本机回环代理还原真实 IP）
    location /api/ { proxy_pass http://127.0.0.1:8080; proxy_set_header Host $host; proxy_set_header X-Real-IP $remote_addr; proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for; proxy_set_header X-Forwarded-Proto $scheme; }
    location /uploads/ { proxy_pass http://127.0.0.1:8080; proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for; proxy_set_header X-Forwarded-Proto $scheme; }

    # （可选）Web 管理端：部署 dist 后放开
    # location /web/courseSchedulingWeb/ { alias /usr/share/nginx/html/web/courseSchedulingWeb/; try_files $uri $uri/ /web/courseSchedulingWeb/index.html; }
}
```

```bash
sudo nginx -t && sudo systemctl reload nginx
curl -s -X POST https://youkebu.xyz/api/auth/login -H 'Content-Type: application/json' -d '{"phone":"13800000000","password":"x"}'   # 40102 = 全链路通
```

证书续期：certbot 默认装 systemd timer 自动续，`certbot renew --dry-run` 验证。

## 第 5 步：小程序切正式域名

1. 公众平台 → 开发管理 → 开发设置 → **服务器域名** → request 合法域名填 `https://youkebu.xyz`
2. 改 `course-scheduling-miniapp/utils/request.ts` 的 `BASE_URL = 'https://youkebu.xyz'`（HTTPS 后不需要端口）
3. 开发者工具重新构建 → 上传 → 版本管理设为体验版

## 数据安全注意

- seed 是**本地 dev 库全量快照**（含教师口令哈希 / 手机号 / openid / 学生家长信息）：仓库已忽略 `deploy/seed/` 与 `.workbuddy/backups/`，仅通过本地/服务器临时文件传输，导入后 `rm` 掉 sql 文件，禁止再次提交
- 若敏感 SQL 曾被推送到远端：执行 `scripts/purge-sensitive-git-history.sh` 清理历史并强推，同时立即重置已暴露教师密码、轮换 `APP_JWT_SECRET`、微信解绑重绑
- 服务器 MySQL 只监听 localhost，不要开 3306 对公网；如需远程管理走 SSH 隧道
- AppSecret 只放在服务器环境变量里，不入 Git（当前 .env 未提交，保持这样）
