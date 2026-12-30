# 伊涅更新与发布

## 在手机上更新

从 0.5.0 或更早的版本升级时，先到[最新正式版](https://github.com/Ivseznayfews/Yine/releases/latest)下载 APK，直接覆盖安装。大多数手机选文件名含 `arm64-v8a` 的版本，旧款 32 位 ARM 系统选 `armeabi-v7a`。保留原应用以免丢失本机书签、历史和密码库。

0.6.0 起可在「设置 → 软件更新」查看当前版本、最近检查时间、下载进度和安装状态。首页有新版本时也会出现入口。

1. 默认在普通模式打开应用时检查是否到期，另向 Android 申请约每 12 小时的后台检查。系统省电、联网条件、重启和强行停止应用会影响检查时间，重新打开伊涅可恢复安排。可以随时点「检查更新」。
2. 开启「Wi-Fi 自动下载」后，发现更高的正式版本就会在已验证且不计流量的 Wi-Fi 下自动下载。手动下载前会提示可能使用移动流量。取消下载或删除安装包后，同一版本不会反复自动下载，仍可手动下载。
3. 看到「更新已就绪」后点「安装更新」。首次使用时按提示在系统设置中允许伊涅安装应用。返回伊涅再点一次「安装更新」，由系统确认安装。用完可在系统设置中关闭这项权限。不同品牌的提示文字可能有差异。
4. 若网络无法连接 GitHub，保留当前版本，稍后重试。遇到包名、架构、摘要、签名或版本错误，伊涅会停止安装。不要为解决签名不一致而卸载原应用。

伊涅只读取公开的 [SHA256SUMS](https://github.com/Ivseznayfews/Yine/releases/latest/download/SHA256SUMS) 并按当前安装架构选择 APK。校验清单可检测文件损坏，信任依据是本机已装应用的签名。下载后和请求安装前均会复核。该流程没有 GitHub 登录、浏览记录上传或第三方镜像。调试版的包名不同，自动更新关闭。

## 以后自己发布新版

当前版本已发布后，手机用户无需操作 GitHub。只有将新代码作为正式版提供给现有用户时，仓库维护者才需要执行下面的步骤。仅向 main 推送代码不会触发手机更新。

### 1. 在电脑上打包

- 将 `app/build.gradle.kts` 中的 `versionName` 改为更高的三段数字版本，例如 `0.6.1`，并同步提高整数 `versionCode`。为版本提交代码，推送到对应分支。
- 在项目根目录运行以下命令。本机的 `.local-tools/env` 提供已有的 Android 工具链。在其他电脑上先按[构建说明](../README.md)配置环境，并将 Android Build Tools 放入 PATH。
- 打包工具默认从本机 `.local-tools/signing` 读取原有的 `preview.p12` 和 `preview.pass`，也支持用 `YINE_SIGNING_KEY` 和 `YINE_SIGNING_PASS_FILE` 指向这两个文件。请妥善离线备份，勿将密钥或密码文件上传到 GitHub。丢失原签名将无法沿用现有的覆盖更新流程。

```sh
source .local-tools/env
./gradlew :app:testDebugUnitTest :app:assembleRelease
python3 tools/prepare_release.py
```

打包工具核对版本、签名、架构和对齐情况，生成 `out/版本号/` 目录。已存在的版本目录会受到保护。确认各项测试通过后再发布。

### 2. 在 GitHub 上传

1. 进入 [Ivseznayfews/Yine 的新建发布页](https://github.com/Ivseznayfews/Yine/releases/new)。在标签选择器里新建与应用版本一致的标签，例如 `v0.6.1`，目标选择对应提交。
2. 填写标题和更新说明，将同一目录下的 **三个 APK 与 SHA256SUMS** 一起拖入附件区。可另附源码压缩包。先保存草稿，检查所有文件都已上传完成。
3. 保留文件原名，尤其是大写的 `SHA256SUMS`，不能加 `.txt` 后缀。以 0.6.1 为例，手机端会按下列名称匹配。

```text
Yine-0.6.1-arm64-v8a.apk
Yine-0.6.1-armeabi-v7a.apk
Yine-0.6.1-x86_64.apk
SHA256SUMS
```

4. 取消勾选「预发行版」，勾选「设置为最新版本」，然后点「发布版本」。详细选项见 [GitHub 的版本管理说明](https://docs.github.com/zh/repositories/releasing-projects-on-github/managing-releases-in-a-repository)。
5. 用未登录 GitHub 的窗口打开[最新校验清单](https://github.com/Ivseznayfews/Yine/releases/latest/download/SHA256SUMS)，确认列出的 APK 文件名和新版本号一致。在旧版伊涅里点「检查更新」，验证能显示新版。此地址使用 [GitHub 最新版本附件链接](https://docs.github.com/en/repositories/releasing-projects-on-github/linking-to-releases)。

不需要创建访问令牌、设置 GitHub Actions 密钥或把签名服务部署到服务器。
