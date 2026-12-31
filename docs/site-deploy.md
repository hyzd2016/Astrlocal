# 站点部署（`astrlocal.top` 原站 + GitHub Pages 镜像）

站点是**纯静态**的：`index.html` 一个文件就把样式和脚本全包了，PHP 只当 Web 服务器用，**不执行任何业务代码**。

> 源文件在仓库的 **`site/`** 目录：`index.html`、`404.html`、`robots.txt`、`sitemap.xml`，
> 外加给 GitHub Pages 用的空文件 `.nojekyll`。
> `astrlocal.top` 原站照旧：把这 4 个页面文件传到虚拟主机站点根目录；
> GitHub Pages 镜像（`https://hyzd2016.github.io/Astrlocal/`）由 `.github/workflows/pages.yml`
> 从 `site/` 自动发布 —— 见 [第七节](#七github-pages-镜像原站-astrlocal-top-保留)。

> **2026-12-19 起，APK 不再走站点本机**：页面里的下载链接统一指向 GitHub Releases
> （仓库 `hyzd2016/Astrlocal`），并套 `gh-proxy` 国内镜像（任选一条，内容完全一样）：
>
> 1. `https://gh-proxy.org/`
> 2. `https://v4.gh-proxy.org/`
> 3. `https://v6.gh-proxy.org/`
> 4. `https://cdn.gh-proxy.org/`
>
> 链接格式：`https://<镜像>/https://github.com/hyzd2016/Astrlocal/releases/download/v<版本>/AstrLocal-<版本>.apk`
>
> 两个特殊资产名：`1.9.0` 是 `AstrLocal-1.9.0-arm64-v8a.apk`，`1.0.0` 是 `AstrLocal-1.0.0-debug.apk`。
>
> **官方（香港🇭🇰）线路**：`https://astrlocal.zly.l.cd/<资产名>`（备用：`https://astrlocal.ccwu.cc/<资产名>`）
> APK 通过 FTP（`hk1.siyiyun.cn`，站点根目录）上传到香港主机；**官网页面上传在别处**，香港主机只放 APK，不放站点本体。
> 两个域名都是 CNAME 到 `hk1.siyiyun.cn`，主机面板里两个都要绑定并签 SSL，否则会 connection reset。
> **2026-12-25 起（2.0.0）**：新版本只发 GitHub Releases，**不再上传香港服务器**（空间快满）；官网 2.0.0 的下载按钮只列 GitHub 镜像，历史版本表里旧版本的 🇭🇰 香港 / 备用 链接保留。1.9.5 因「没完善好」从 GitHub 与香港服务器一并删除，官网历史表也去掉了这一行。
> 美国线路（astrlocal.top）已从页面撤掉，只保留 GitHub 镜像 + 香港服务器两条。
>
> 历史版本表的「下载」列标出每条线路：`🇭🇰 香港`（astrlocal.zly.l.cd）/ `🇭🇰 备用`（astrlocal.ccwu.cc）/ `GitHub镜像`（gh-proxy 4 条编号 1–4：gh-proxy.org / v4.gh-proxy.org / v6.gh-proxy.org / cdn.gh-proxy.org，标注「速度快」）。
>

所以站点根目录**只需要 4 个文件**（约 45 KB），APK 全部托管在 GitHub Releases（每个版本一个 tag `vX.Y.Z` + 同名 APK 资产）。
APK 在本地 `D:\DeepSeekWorker\dist\` 仍有备份；如果镜像临时抽风，可以临时把某个 APK 放回站点根目录，
并把那一行的 `href` 改回 `/AstrLocal-<版本>.apk`。

---

## 一、上传清单

全部文件放进**站点根目录**（宝塔里通常叫 `wwwroot` / `public_html`，即 `DocumentRoot`）：

| 文件 | 位置 | 说明 |
| --- | --- | --- |
| `index.html` | 站点根 | 首页（特性 / 平台 / 安装 / 历史版本 / FAQ 全在这一个文件里） |
| `404.html` | 站点根 | 兜底页，需要在服务器端配置生效（见下文） |
| `robots.txt` | 站点根 | 允许抓取 + 指向 sitemap |
| `sitemap.xml` | 站点根 | 搜索引擎用 |

上传方式：

```bash
# scp
scp -r site/* root@astrlocal.top:/var/www/html/

# 或 rsync
rsync -avz --progress site/ root@astrlocal.top:/var/www/html/
```

宝塔 / 1Panel：直接把 4 个文件拖进「网站 → 根目录」。

### 传完的目录应该长这样

```text
/var/www/html/
├── index.html
├── 404.html
├── robots.txt
├── sitemap.xml
└── .htaccess（可选）
```

> 根目录下以前的 `AstrLocal-*.apk` 可以保留，也可以删掉——页面已经不再引用它们。
> 页面里的下载链接是绝对地址（gh-proxy → GitHub Releases），换域名、换子目录、上 CDN 都不受影响。

---

## 二、MIME 类型与 `.htaccess`

现在站点不直出 APK，APK 的 MIME / 缓存 / 上传上限都可以不管；下面是精简版（html 不缓存、404 兜底、强制 HTTPS）。

### Apache / `.htaccess`（放在站点根目录）

```apache
<IfModule mod_headers.c>
  <FilesMatch "\.html$">
    Header set Cache-Control "no-cache, must-revalidate"
  </FilesMatch>
  <FilesMatch "\.(txt|xml)$">
    Header set Cache-Control "public, max-age=3600"
  </FilesMatch>
</IfModule>

<IfModule mod_rewrite.c>
  RewriteEngine On
  # 证书已经签好、确认 https 能打开之后再启用下面两行，否则会把自己锁在外面
  RewriteCond %{HTTPS} !=on
  RewriteCond %{HTTP:X-Forwarded-Proto} !https
  RewriteRule ^ https://%{HTTP_HOST}%{REQUEST_URI} [R=301,L]
</IfModule>

ErrorDocument 404 /404.html
```

如果还想把 APK 放回站点根目录做备用，再补上：

```apache
<IfModule mod_mime.c>
  AddType application/vnd.android.package-archive .apk
</IfModule>
<IfModule mod_headers.c>
  <FilesMatch "\.apk$">
    Header set Cache-Control "public, max-age=604800"
    Header set Accept-Ranges "bytes"
  </FilesMatch>
</IfModule>
```

### nginx（面板里选 nginx，或在 Apache 前面挂一层反代）

```nginx
server {
    listen 443 ssl http2;
    server_name astrlocal.top;
    root /var/www/html;
    index index.html;

    location ~ \.html$ {
        add_header Cache-Control "no-cache, must-revalidate";
    }

    error_page 404 /404.html;
}

server {
    listen 80;
    server_name astrlocal.top;
    return 301 https://$host$request_uri;
}
```

（如仍保留本地 APK：加 `types { application/vnd.android.package-archive apk; }`、`client_max_body_size 60m;`。）

---

## 三、校验

全部在**本机**跑（不是服务器）：

```bash
# 1) 首页通不通
curl -I https://astrlocal.top/
# 期望：HTTP/2 200，content-type: text/html

# 2) 最新版 apk 镜像通不通（看 content-length ≈ 76419357 = 2.1.0）
curl -I -L "https://gh-proxy.org/https://github.com/hyzd2016/Astrlocal/releases/download/v2.1.0/AstrLocal-2.1.0.apk"

# 3) 香港官方线路（与 GitHub 同名资产）
curl -I -L "https://astrlocal.zly.l.cd/AstrLocal-2.1.0.apk"   # 旧版本；2.0.0 起不再上传香港

# 4) 真下一遍，比对哈希（确认没被中间层截断/改写）
curl -L -o /tmp/a.apk "https://gh-proxy.org/https://github.com/hyzd2016/Astrlocal/releases/download/v2.1.0/AstrLocal-2.1.0.apk"
sha256sum /tmp/a.apk
# 期望：0D17554763704F34382BC2F2F6DDBFCB9B82FB22BFBB16DE8D9FDC786EFE023C
```

PowerShell 版本（Windows 上验证）：

```powershell
curl.exe -I -L "https://gh-proxy.org/https://github.com/hyzd2016/Astrlocal/releases/download/v2.1.0/AstrLocal-2.1.0.apk"
(Get-FileHash .\AstrLocal-2.1.0.apk -Algorithm SHA256).Hash
```

再抽查页面里历史版本的两条特殊链接：

- `.../v1.9.0/AstrLocal-1.9.0-arm64-v8a.apk`
- `.../v1.0.0/AstrLocal-1.0.0-debug.apk`

最后用手机浏览器打开 `https://astrlocal.top/` → 点「下载 Android 版」→ 应该直接开始下载/弹安装，而不是打开一堆乱码。
历史版本表里随便点两个旧包，确认 404 没出现。

---

## 四、HTTPS

安卓 9 以上默认禁止明文流量，浏览器也会给 http 下载挂「不安全」提示，所以**必须**上 HTTPS：

1. 面板里一键 Let's Encrypt（域名 `astrlocal.top`，DNS 已经指向这台机器就能签）；
2. 证书签好后，再启用第二节里那段 301 跳转；
3. 页面内部的资源全是内联的（CSS/JS/SVG 都在 `index.html` 里），没有外链字体或 CDN，所以**不存在混合内容问题**，不用改 HTML。

---

## 五、以后发新版

1. `D:\DeepSeekWorker\AstrLocal` 里改 `versionCode` / `versionName`，`assembleRelease`；
2. 产出的 APK 复制到 `D:\DeepSeekWorker\dist\`，文件名保持 `AstrLocal-<版本>.apk`；
3. 推送代码 + 建 Release（先提交再打）：

   ```powershell
   cd D:\DeepSeekWorker\AstrLocal
   git add -A
   git commit -m "AstrLocal X.Y.Z: 一句话变化"
   git push origin main

   gh release create vX.Y.Z ..\dist\AstrLocal-X.Y.Z.apk `
     --repo hyzd2016/Astrlocal `
     --title "AstrLocal X.Y.Z" `
     --notes-file ..\_tmp\relXXX.md
   ```

4. （2.0.0 起跳过，只发 GitHub）上传 APK 到香港官方线路（FTP：`hk1.siyiyun.cn:21`，根目录即 `https://astrlocal.zly.l.cd/`）：

   ```python
   import ftplib
   ftp = ftplib.FTP('hk1.siyiyun.cn', timeout=180)
   ftp.login('<FTP 账号>', '<FTP 密码>')
   with open(r'D:\DeepSeekWorker\dist\AstrLocal-X.Y.Z.apk', 'rb') as f:
       ftp.storbinary('STOR AstrLocal-X.Y.Z.apk', f, blocksize=1 << 20)
   ftp.quit()
   ```

   - 文件名必须和 GitHub 资产名一致（`1.9.0` 是 `AstrLocal-1.9.0-arm64-v8a.apk`，`1.0.0` 是 `AstrLocal-1.0.0-debug.apk`）；
   - **只传 APK，不传网站本体**（官网页面在另一个地方托管）；
   - 传完 `curl -I https://astrlocal.zly.l.cd/AstrLocal-X.Y.Z.apk` 看 200、大小对得上。

5. 改 `site/index.html` 几处：
   - hero 的 `<span class="tag">`（版本号 + 体积）
   - 「四步开始用」右侧按钮 `href`（香港官方链接）与按钮文字
   - 「历史版本」右侧的「直接下最新版」按钮 `href`（香港官方链接）
   - 历史表**新增一行**（`<span class="latest">最新</span>` 要挪到新行上，旧行去掉），行内「下载」列要写两条线路：`🇭🇰 香港`（`https://astrlocal.zly.l.cd/<资产名>`）+ `镜像`（gh-proxy 链接）
   - `id="mirrors"` 那段：官方（香港）+ 4 条 gh-proxy 镜像链接也换成新版本
6. 同步更新本文件第三节的验证数字，重新打 `dist\AstrLocal-site.zip`，把 4 个文件传上去（只传官网那 4 个文件）。

> 同一个签名，可以覆盖安装，聊天记录不会丢；旧版本 Release 不要删——「历史版本」板块就是靠它们撑着的。

---

## 六、排错对照

| 现象 | 大概原因 | 处理 |
| --- | --- | --- |
| 点下载跳到 404 | GitHub 上没有该 tag，或资产名不一致 | 打开 `https://github.com/hyzd2016/Astrlocal/releases` 核对资产名（1.9.0 是 `-arm64-v8a`，1.0.0 是 `-debug`） |
| 某个镜像打不开 / 很慢 | 单个 gh-proxy 节点抽风 | 换页面里的另一条镜像，或直接 `https://github.com/hyzd2016/Astrlocal/releases/latest` |
| 下载得到的是 HTML / 报错页 | 镜像返回了错误页 | 看文件头几个字节；换镜像；必要时临时改回本地 `/AstrLocal-x.apk` |
| 页面还是旧版本号 | html 被缓存了 | 强制刷新；确认 `Cache-Control: no-cache` 已生效 |
| 下载到 99% 失败 | 中间层截断 | 用 `curl -L -C -` 续传验证；换镜像 |
| `curl -I` 返回 301 到 https 但证书报错 | 证书还没签好就开了强制跳转 | 临时注释掉 RewriteRule，签完再开 |

---

## 七、GitHub Pages 镜像（原站 `astrlocal.top` 保留）

仓库的 `site/` 目录就是站点源文件。推 `main` 后由 `.github/workflows/pages.yml`
（官方 `actions/configure-pages` + `upload-pages-artifact` + `deploy-pages`）发布到
**`https://hyzd2016.github.io/Astrlocal/`**。

首次要手动开一次：仓库 **Settings → Pages → Build and deployment → Source 选「GitHub Actions」**
（有仓库权限的人点一下，之后 `site/**` 变化自动 deploy；也可在 Actions 页手动 `workflow_dispatch`）。

原站 `astrlocal.top` 不变：把 `site/` 下 `index.html` / `404.html` / `robots.txt` / `sitemap.xml`
四个文件传到虚拟主机站点根目录（`.nojekyll` 不用传）。两个地址跑的是同一份 HTML：
- `index.html` 里有 `<link rel="canonical" href="https://astrlocal.top/">` —— SEO 归原站，
  GitHub Pages 那份算镜像，避免重复收录；
- 页面内链改成相对路径（`./`），项目页子路径 `/Astrlocal/` 下也不会跑丢；
- `404.html` 的「回首页」会判断路径是否在 `/Astrlocal/` 下，选对根目录。

> 不想开 Actions 的话，也可以 `git subtree push --prefix site origin gh-pages` 把 `site/` 推到
> `gh-pages` 分支，再在 Settings → Pages 里选 `gh-pages` / root 当来源。
