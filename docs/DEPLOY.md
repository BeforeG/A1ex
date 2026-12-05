# 部署到公网服务器（ECS）

> 适用：Ubuntu 22.04 / 24.04、JDK 21、有公网域名。目标是把 A1ex（多用户版）跑在反向代理后面，只暴露 80/443，应用本身只监听回环地址。

## 1. 准备

- ECS：2 vCPU / 2～4 GB 内存起步（嵌入式向量模型常驻约 300～500 MB）。
- 域名解析 A 记录指向 ECS 公网 IP。
- 安全组：只放行 **22（限来源 IP）、80、443**；**不要**放行 8080。
- 安装 JDK 21：

```bash
sudo apt update && sudo apt install -y openjdk-21-jre-headless
```

## 2. 放应用

```bash
sudo useradd -r -m -d /var/lib/a1ex -s /usr/sbin/nologin a1ex
sudo mkdir -p /opt/a1ex
# 把构建好的 agent-app-*.jar 传上去
sudo cp agent-app-0.0.1-SNAPSHOT.jar /opt/a1ex/a1ex.jar
sudo chown -R a1ex:a1ex /opt/a1ex /var/lib/a1ex
```

数据目录默认是 `a1ex` 用户家目录下的 `.a1ex`（`/var/lib/a1ex/.a1ex`），里面是 `agent.db`、`users/<账号id>/agent.db`、上传文件等。**备份就是备份这个目录。**

## 3. systemd

`/etc/systemd/system/a1ex.service`：

```ini
[Unit]
Description=A1ex
After=network.target

[Service]
User=a1ex
WorkingDirectory=/opt/a1ex
Environment=SERVER_ADDRESS=127.0.0.1
Environment=SERVER_PORT=8080
Environment=A1EX_SECURITY_ALLOWED_HOSTS=你的域名
Environment=A1EX_SECURITY_ALLOWED_ORIGINS=https://你的域名
Environment=A1EX_SECURITY_COOKIE_SECURE=true
Environment=A1EX_SECURITY_HSTS_ENABLED=true
# 反向代理同机时默认就信任 127.0.0.1；跨机/容器部署时写代理的内网 IP
Environment=A1EX_SECURITY_TRUSTED_PROXIES=127.0.0.1
ExecStart=/usr/bin/java -Xms256m -Xmx1g -jar /opt/a1ex/a1ex.jar
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable --now a1ex
sudo journalctl -u a1ex -f      # 看日志
```

**为什么监听 127.0.0.1**：应用直接对外会给绕过反代、伪造 Host/来源、拿不到 TLS 等一堆风险；只让 Caddy/nginx 访问它最安全。

## 4. 反向代理 + HTTPS（Caddy 最省事）

`/etc/caddy/Caddyfile`：

```caddy
你的域名 {
    encode gzip
    reverse_proxy 127.0.0.1:8080
}
```

```bash
sudo apt install -y caddy
sudo systemctl reload caddy
```

Caddy 会自动申请 Let's Encrypt 证书并把 `X-Forwarded-For` / `X-Forwarded-Proto` 传给应用。打开 `https://你的域名/` → 注册：**第一个注册的账号自动成为管理员**，之后注册的都是普通用户。

如果坚持用 nginx，至少要：

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}
```

## 5. 公网安全清单（务必逐项打勾）

- [ ] 8080 不对外（安全组 + 应用只监听 127.0.0.1 双重保证）
- [ ] 域名 HTTPS 正常，HTTP 自动跳 HTTPS
- [ ] `A1EX_SECURITY_COOKIE_SECURE=true`、`HSTS_ENABLED=true`
- [ ] SSH 只允许自己的 IP，禁用密码登录（用密钥）
- [ ] 系统与 JDK 及时打补丁；应用定期升级
- [ ] 备份数据目录（见下），并偶尔做一次恢复演练
- [ ] 观察注册量：开放注册且**没有邮箱验证**，公网可能被机器人刷号（作者已确认此取舍）。建议在反向代理/WAF/Cloudflare 层加人机验证或访问频率限制；应用内置了登录失败与注册限流（同一 IP 每小时 10 次注册、同账号+IP 5 分钟内失败 5 次锁定）
- [ ] 磁盘/内存告警（每账号一个 SQLite 库 + 上传文件会慢慢增长）
- [ ] 不要给别人 root；应用以 `a1ex` 用户运行

## 6. 备份与恢复

```bash
# 停几秒保证一致性（SQLite WAL 模式下也可以在线备份）
sudo systemctl stop a1ex
sudo tar czf /var/backups/a1ex-$(date +%F).tar.gz -C /var/lib/a1ex .a1ex
sudo systemctl start a1ex
```

恢复：停服务 → 解压覆盖 `.a1ex` → 启动（Flyway 会自动升级到最新结构）。

## 7. 升级

```bash
sudo systemctl stop a1ex
sudo cp 新版本.jar /opt/a1ex/a1ex.jar
sudo systemctl start a1ex
```

迁移脚本在启动时自动执行；升级前建议先备份。

## 8. 桌面单用户版

多用户改造不影响原来的单用户桌面版：它保留在仓库分支 `legacy/desktop-single-user`（`383f5cb`），需要时可以从该分支构建 `jpackage` 发布包单独分发。两个版本的数据目录结构不同，不要混用同一个数据目录。
