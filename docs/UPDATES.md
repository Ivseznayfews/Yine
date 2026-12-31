# 伊涅更新与发布

## 在手机上更新

0.6.3 默认从伊涅的 AtomGit 仓库获取签名清单和安装包，无需填写地址或登录。旧版可打开「设置 → 软件更新」点「检查更新」。如果旧版遇到接口限流或没有检查更新功能，请先从[国内发行页](https://atomgit.com/Ivseznayfews/Yine/releases)或[GitHub](https://github.com/Ivseznayfews/Yine/releases/latest)取得同架构的签名 APK，手动覆盖安装。大多数手机选 `arm64-v8a`，32 位 ARM 系统选 `armeabi-v7a`。**不要卸载原应用或清除数据，避免丢失本机书签、历史和密码库。**

1. 正式版默认在普通模式打开应用时按需检查，也向 Android 申请约每 12 小时的后台检查。系统省电、网络、重启和强行停止应用会影响实际检查时间。可随时手动检查。
2. 开启「Wi-Fi 自动下载」后，发现更高版本时会在不计流量的 Wi-Fi 下自动下载。手动下载可能使用移动流量。「暂停下载」会保留已收取的部分，点「继续下载」可尝试续传。若服务器返回整个文件，伊涅会重新写入。清除进度或删除安装包后，同一版本不会反复自动下载。
3. 显示「更新已就绪」后点「安装更新」。首次使用时按提示在系统设置中允许伊涅安装应用。返回伊涅再点一次「安装更新」，由 Android 确认安装。用完可在系统设置中关闭该权限。不同品牌的提示文字可能有差异。

## 0.6.3 起的更新线路

| 设置 | 检查时依次尝试 | 适用情况 |
| --- | --- | --- |
| 自动（默认） | AtomGit 发行版直链 → AtomGit 接口 → GitHub | 首选国内仓库，失败后换线 |
| 镜像优先 | gh-proxy.com → ghproxy.net → GitHub | 手机直连 GitHub 困难 |
| 仅 GitHub | GitHub 及其附件服务 | 不想让第三方镜像接收请求 |
| 仅 AtomGit | AtomGit 发行版直链 → AtomGit 接口 | 只使用国内仓库 |

国内直链使用 [AtomGit 最新签名清单](https://atomgit.com/Ivseznayfews/Yine/releases/download/latest/SHA256SUMS)，不占用匿名接口的请求配额。校验清单签名后再按指定版本下载对应架构的安装包。0.6.2 的国内线路只有接口方式。

自动模式下载 APK 时优先使用成功取得清单的线路。镜像优先模式先尝试镜像。下载失败时会在选定范围内换线，用户暂停或手机空间不足时停止。两个第三方服务要从 GitHub 取文件，镜像也可能遇到缓存、限流或连接失败。它们不是伊涅自营服务，不能保证所有地区可用。详情见[隐私说明](PRIVACY.md)。

「自动」和「仅 AtomGit」已内置[伊涅国内发行仓库](https://atomgit.com/Ivseznayfews/Yine)。在「仅 AtomGit」模式中再次点击该项可以修改仓库，切回其他线路后清除自定义地址。无需登录或输入令牌。升级会保留手动设置过的线路。

伊涅先使用已安装应用的证书核对清单签名，再按当前架构选取 APK。遇到签名错误、低于当前版本或比已知更新更旧的清单时不会据此安装。下载后和打开系统安装器前还会复核整个文件的 SHA-256、包名、版本、SDK、CPU 架构和签名。签名可检出被改写的安装包，不能解决服务不可达或服务端一直返回当前版本的问题。调试版不提供自动更新。

## 以后自己发布新版

当前版本已发布后，手机用户无需操作 GitHub。只有将新代码作为正式版提供给现有用户时，仓库维护者才需要执行下面的步骤。仅向 main 推送代码不会触发手机更新。

### 1. 在电脑上打包

- 将 `app/build.gradle.kts` 中的 `versionName` 改为更高的三段数字版本，例如 `0.6.4`，并同步提高整数 `versionCode`。为版本提交代码，推送到对应分支。
- 在项目根目录运行以下命令。本机的 `.local-tools/env` 提供已有的 Android 工具链。在其他电脑上先按[构建说明](../README.md)配置环境，并将 Android Build Tools 放入 PATH。
- 打包工具默认从本机 `.local-tools/signing` 读取原有的 `preview.p12` 和 `preview.pass`，也支持用 `YINE_SIGNING_KEY` 和 `YINE_SIGNING_PASS_FILE` 指向这两个文件。请妥善离线备份，勿将密钥或密码文件上传到 GitHub。丢失原签名将无法沿用现有的覆盖更新流程。

```sh
source .local-tools/env
./gradlew :app:testDebugUnitTest :app:assembleRelease
python3 tools/prepare_release.py
```

打包工具核对版本、签名、架构和对齐情况，调用 JDK 17 使用本机原签名密钥签署三行 APK 摘要，生成 `out/版本号/` 目录。请保留 `SHA256SUMS` 中的 `# Yine-RSA-v1` 行。它不会影响旧版读取摘要。可以在文件末尾另加源码压缩包的摘要，该行不参与 APK 清单签名。已存在的版本目录会受到保护。确认各项测试通过后再发布。

### 2. 在 GitHub 上传

1. 进入 [Ivseznayfews/Yine 的新建发布页](https://github.com/Ivseznayfews/Yine/releases/new)。在标签选择器里新建与应用版本一致的标签，例如 `v0.6.4`，目标选择对应提交。
2. 填写标题和更新说明，将同一目录下的 **三个 APK 与 SHA256SUMS** 一起拖入附件区。可另附源码压缩包。先保存草稿，检查所有文件都已上传完成。
3. 保留文件原名，尤其是大写的 `SHA256SUMS`，不能加 `.txt` 后缀。以 0.6.4 为例，手机端会按下列名称匹配。

```text
Yine-0.6.4-arm64-v8a.apk
Yine-0.6.4-armeabi-v7a.apk
Yine-0.6.4-x86_64.apk
SHA256SUMS
```

4. 取消勾选「预发行版」，勾选「设置为最新版本」，然后点「发布版本」。详细选项见 [GitHub 的版本管理说明](https://docs.github.com/zh/repositories/releasing-projects-on-github/managing-releases-in-a-repository)。
5. 用未登录 GitHub 的窗口打开[最新校验清单](https://github.com/Ivseznayfews/Yine/releases/latest/download/SHA256SUMS)，确认列出的 APK 文件名和新版本号一致。在旧版伊涅里点「检查更新」，验证能显示新版。此地址使用 [GitHub 最新版本附件链接](https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases)。

不需要创建访问令牌、设置 GitHub Actions 密钥或把签名服务部署到服务器。

### 3. 在 AtomGit 发布同一版本

伊涅默认先检查 AtomGit。发布时请确保两边的正式版标签及文件一致，只推送源码或只发布 GitHub 可能导致国内用户仍看到旧版。

1. 打开[伊涅国内仓库新建发行版](https://atomgit.com/Ivseznayfews/Yine/releases/create)，在 main 上建立同名标签，例如 `v0.6.4`。保留原项目链接和许可说明，不需要同步私人仓库。
2. 上传同一批三个签名 APK 和原名 `SHA256SUMS`，检查均为「已上传」，勾选「设置为最新版本」并关闭预发标记。请勿上传签名密钥、密码文件或设备数据。
3. 发布后，免登录核对[最新签名清单](https://atomgit.com/Ivseznayfews/Yine/releases/download/latest/SHA256SUMS)和[备用接口](https://api.atomgit.com/api/v5/repos/Ivseznayfews/Yine/releases/latest?type=latest)。确认标签和架构正确，检查[发行版附件](https://atomgit.com/Ivseznayfews/Yine/releases)与本地文件的 SHA-256 一致。
4. 在旧版手机上用「仅 AtomGit」测试检查、下载和覆盖安装。GitHub 与 AtomGit 的发行附件需要分别发布。平台操作详见 [AtomGit 发行版说明](https://docs.atomgit.com/docs/help/home/org_project/project_manage/release_management/release_operations/)。
