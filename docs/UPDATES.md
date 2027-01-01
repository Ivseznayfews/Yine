# 伊涅更新与发布

## 在手机上更新

伊涅默认从伊涅的 AtomGit 仓库获取签名清单和安装包，无需填写地址或登录。旧版可打开「设置 → 软件更新」点「检查更新」。如果旧版遇到接口限流或没有检查更新功能，请先从[国内发行页](https://atomgit.com/Ivseznayfews/Yine/releases)或[GitHub](https://github.com/Ivseznayfews/Yine/releases/latest)取得同架构的签名 APK，手动覆盖安装。大多数手机选 `arm64-v8a`，32 位 ARM 系统选 `armeabi-v7a`。**不要卸载原应用或清除数据，避免丢失本机书签、历史和密码库。**

1. 正式版默认在普通模式打开应用时按需检查，也向 Android 申请约每 12 小时的后台检查。系统省电、网络、重启和强行停止应用会影响实际检查时间。可随时手动检查。
2. 开启「Wi-Fi 自动下载」后，发现更高版本时会在不计流量的 Wi-Fi 下自动下载。手动下载可能使用移动流量。「暂停下载」会保留已收取的部分，点「继续下载」可尝试续传。若服务器返回整个文件，伊涅会重新写入。清除进度或删除安装包后，同一版本不会反复自动下载。
3. 显示「更新已就绪」后点「安装更新」。首次使用时按提示在系统设置中允许伊涅安装应用。返回伊涅再点一次「安装更新」，由 Android 确认安装。用完可在系统设置中关闭该权限。不同品牌的提示文字可能有差异。

## 0.6.4 的更新线路

在「设置 → 软件更新」的[同一组选项](screenshots/update-routes.png)中切换。检查、下载和续传均从所选线路的第一项开始，之前一次成功的备用线路不会改变排序。

| 设置 | 依次尝试 | 适用情况 |
| --- | --- | --- |
| 自动（默认） | AtomGit 发行版直链 → AtomGit 备用接口 → GitHub | 优先国内仓库，国内线路均失败后换到 GitHub |
| AtomGit | AtomGit 发行版直链 → AtomGit 备用接口 | 只使用国内仓库 |
| GitHub | GitHub 及其附件服务 | 只连接 GitHub |
| 镜像优先 | gh-proxy.com → ghproxy.net → GitHub | 允许第三方镜像代取 GitHub 文件 |

「自动」和「AtomGit」都内置[伊涅国内仓库](https://atomgit.com/Ivseznayfews/Yine)。升级保留原来的线路选择，清除旧的自定义仓库地址。无需注册、登录或填写地址。默认使用[国内最新签名清单](https://atomgit.com/Ivseznayfews/Yine/releases/download/latest/SHA256SUMS)，能避开匿名 API 的请求配额。用户暂停或手机存储空间不足时停止下载。第三方镜像可能遇到缓存、限流和连接失败，详情见[隐私说明](PRIVACY.md)。

伊涅先使用已安装应用的证书核对清单签名，再按当前架构选取 APK。遇到签名错误、低于当前版本或比已知更新更旧的清单时不会据此安装。下载后和打开系统安装器前还会复核整个文件的 SHA-256、包名、版本、SDK、CPU 架构和签名。签名可检出被改写的安装包，不能解决服务不可达或服务端一直返回当前版本的问题。调试版不提供自动更新。

## 以后自己发布新版

手机用户无需操作 GitHub 或 AtomGit。仓库维护者首次设置好发布密钥后，之后每个版本只需要上传到 GitHub 一次。

### 只需设置一次

1. 在 [AtomGit 令牌页面](https://atomgit.com/setting/token-classic/create)给发布令牌命名，例如 `Yine-GitHub-Release`。生效范围选个人空间 → 指定项目 → `Ivseznayfews/Yine`。经典令牌页面未提供独立的发行版权限。先只给「查看、创建、更新你的项目」读写权限，其余全部选「禁止」，包括删除项目、Repository 客户端上传下载和 Action。留意到期时间。[AtomGit 认证说明](https://docs.atomgit.com/docs/apis/)
2. 登录维护者账号后进入 [GitHub 新增仓库密钥](https://github.com/Ivseznayfews/Yine/settings/secrets/actions/new)，Name 填 `ATOMGIT_TOKEN`，Secret 粘贴令牌，点「Add secret」。如果已登录 GitHub CLI，也可以在个人终端运行 `gh secret set ATOMGIT_TOKEN --repo Ivseznayfews/Yine`，等待输入提示再粘贴令牌。两种方式只需选择一种。请勿将令牌放在命令参数、聊天、仓库、发布说明或手机应用中。[GitHub 密钥说明](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/use-secrets)
3. 在 [GitHub Actions](https://github.com/Ivseznayfews/Yine/actions/workflows/sync-atomgit.yml) 可选「Run workflow」→ `main`，勾选「仅检查」演练已发布的最新正式版。只读模式无需令牌，不验证写权限。**保存密钥本身不会触发发布**。如果新版还在草稿中，正常发布该草稿即可。如果已发布，请按文末步骤补同步。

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
2. 填写标题和更新说明，将同一目录下的 **三个 APK 与 SHA256SUMS** 一起拖入附件区。可另附 `Yine-版本号-source.zip`，同时在清单末尾加上源码包的 SHA-256 行。先保存草稿，检查所有文件都已上传完成。
3. 保留文件原名，尤其是大写的 `SHA256SUMS`，不能加 `.txt` 后缀。以 0.6.4 为例，手机端会按下列名称匹配。

```text
Yine-0.6.4-arm64-v8a.apk
Yine-0.6.4-armeabi-v7a.apk
Yine-0.6.4-x86_64.apk
SHA256SUMS
```

4. 取消勾选「预发行版」，勾选「设置为最新版本」，然后点「发布版本」。详细选项见 [GitHub 的版本管理说明](https://docs.github.com/zh/repositories/releasing-projects-on-github/managing-releases-in-a-repository)。
5. 打开[同步记录](https://github.com/Ivseznayfews/Yine/actions/workflows/sync-atomgit.yml)，确认该次运行成功。核对[国内最新清单](https://atomgit.com/Ivseznayfews/Yine/releases/download/latest/SHA256SUMS)、[GitHub 最新清单](https://github.com/Ivseznayfews/Yine/releases/latest/download/SHA256SUMS)，在旧版手机上选择「AtomGit」验证检查、下载和覆盖升级。

### 3. 如何自动同步与补发

[发布工作流](../.github/workflows/sync-atomgit.yml)只处理本仓库[正式发布事件](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#release)和维护者在 main 上的手动触发。推送代码、保存草稿、预发布或重发旧版本均不会触发国内最新版替换。用另一个工作流的默认 `GITHUB_TOKEN` 发布时，GitHub [可能不会触发后续流程](https://docs.github.com/en/actions/how-tos/write-workflows/choose-when-workflows-run/trigger-a-workflow)，请手动补发。

1. 如果 GitHub 最新正式版暂时落后于发布通知，[同步程序](../tools/sync_atomgit.py)会短暂等待并重新检查。若已经出现更高版本，跳过旧通知。程序只下载最新正式版，按文件名、大小和摘要核对附件，用[伊涅公钥](../tools/yine-release.pub)验证三个 APK 的清单签名。私钥和密码始终保存在本机。
2. 在 AtomGit 以同名标签[创建预发布版](https://docs.atomgit.com/docs/apis/post-api-v-5-repos-owner-repo-releases/)，复制标题、说明，依次[上传附件](https://docs.atomgit.com/docs/apis/get-api-v-5-repos-owner-repo-releases-tag-upload-url/)。签名清单最后上传。国内仓库使用自己的默认分支创建标签，流程只同步发行版和附件，不改写国内仓库的代码历史。
3. 如果服务器接收文件后连接中断，流程会先查询入库结果，避免重复提交。核对国内每份附件的大小与摘要，确认 GitHub 最新正式版及其附件未变，才[设为国内最新版](https://docs.atomgit.com/docs/apis/patch-api-v-5-repos-owner-repo-releases-tag/)。最后用手机同一条免登录直链核对最新清单。同步期间国内可能仍返回上一正式版。
4. 若未配置密钥、令牌过期或网络中断，修复后进入[同步工作流](https://github.com/Ivseznayfews/Yine/actions/workflows/sync-atomgit.yml)，点「Run workflow」，选择 `main`，**不勾选「仅检查」**，再点运行。它会补齐当前 GitHub 最新正式版，跳过已核对的同名文件。遇到同名文件内容不同、签名错误或国内版本更新时会停止，不会删除或覆盖现有文件。若只有公开清单暂未刷新，等缓存更新后可先运行只读检查。
