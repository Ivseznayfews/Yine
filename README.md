# 伊涅 Yine

伊涅是一款中文 Android 浏览器，使用 Kotlin 和 Jetpack Compose 开发。预览版在本地签名，支持 Android 8.0 及以上系统。首页的快捷访问初始为空，添加、修改和删除都由你决定。

<p>
  <img src="docs/screenshots/home.png" width="220" alt="晨湖首页">
  <img src="docs/screenshots/night.png" width="220" alt="月湖首页">
  <img src="docs/screenshots/engines.png" width="220" alt="内核切换面板">
</p>

[工具箱](docs/screenshots/tools.png) · [广告过滤](docs/screenshots/filters.png) · [测试与复现](docs/TESTING.md) · [隐私和密码库](docs/PRIVACY.md) · [首页插画与生成提示词](docs/ARTWORK.md)

## 安装

从 [AtomGit 国内发行页](https://atomgit.com/Ivseznayfews/Yine/releases) 或 [GitHub 最新正式版](https://github.com/Ivseznayfews/Yine/releases/latest) 选择对应的安装包。沿用同一签名证书和包名时，可直接覆盖升级。请保留原应用和本地数据。

以下是 [0.6.4 正式版](https://github.com/Ivseznayfews/Yine/releases/tag/v0.6.4)的安装包。大多数手机选第一行，或用手机扫描[国内下载二维码](docs/screenshots/arm64-0.6.4-qr.png)。

| 设备 | 文件 |
| --- | --- |
| 大多数 Android 手机 | [Yine-0.6.4-arm64-v8a.apk](https://atomgit.com/Ivseznayfews/Yine/releases/download/v0.6.4/Yine-0.6.4-arm64-v8a.apk) · [GitHub](https://github.com/Ivseznayfews/Yine/releases/download/v0.6.4/Yine-0.6.4-arm64-v8a.apk) |
| 使用 32 位 ARM 系统的旧手机 | [Yine-0.6.4-armeabi-v7a.apk](https://atomgit.com/Ivseznayfews/Yine/releases/download/v0.6.4/Yine-0.6.4-armeabi-v7a.apk) · [GitHub](https://github.com/Ivseznayfews/Yine/releases/download/v0.6.4/Yine-0.6.4-armeabi-v7a.apk) |
| x86_64 模拟器 | [Yine-0.6.4-x86_64.apk](https://atomgit.com/Ivseznayfews/Yine/releases/download/v0.6.4/Yine-0.6.4-x86_64.apk) · [GitHub](https://github.com/Ivseznayfews/Yine/releases/download/v0.6.4/Yine-0.6.4-x86_64.apk) |

在安装包所在目录执行以下命令，先查看设备支持的首选架构，再选择对应文件。

```sh
adb shell getprop ro.product.cpu.abi
adb install -r Yine-0.6.4-arm64-v8a.apk
```

预览版包名为 `org.yine.browser`，签名证书 SHA-256 为 `91fb6d6411e4b5214d96598c7fc8358f0e445298ee08f752050006b70fa7da7e`。覆盖更新须使用相同的签名。自行开发可先安装包名带 `.debug` 的调试版，两份数据互相独立。**卸载、清除应用数据或系统密钥失效可能导致密码库永久丢失。** 请先使用测试账号。

## 自动更新

0.6.4 在「设置 → 软件更新」中并列显示「自动」「AtomGit」「GitHub」「镜像优先」四个选项，不用填写地址或登录。升级时保留手动选择的线路。

- 「自动」在检查、下载和续传时都优先使用 AtomGit 发行版直链。直链不可用时尝试 AtomGit 备用接口，两条国内路径都失败时再尝试 GitHub。
- 单选「AtomGit」或「GitHub」时只使用对应平台。「镜像优先」使用两个第三方代理访问 GitHub，详情见[隐私说明](docs/PRIVACY.md)。
- 旧版若因接口限流无法检查更新，直接下载上面的国内安装包覆盖安装一次即可，无需手填仓库。
- 默认定期检查，在不计流量的 Wi-Fi 下自动下载，可暂停和续传。安装前核对清单签名、文件摘要、包名、签名证书、版本和架构，最后由 Android 请求确认。可分别关闭自动下载和自动检查。

0.6.4 已通过 [GitHub Actions 自动同步](https://github.com/Ivseznayfews/Yine/actions/runs/53150647172)到 [AtomGit](https://atomgit.com/Ivseznayfews/Yine/releases/v0.6.4)。维护者后续只需在 GitHub 发布最新正式版。签名私钥始终保存在本机。

[更新线路截图](docs/screenshots/update-routes.png) · [查看自动下载实测截图](docs/screenshots/update.png) · [一次性设置与发布步骤](docs/UPDATES.md) · [检查同步结果](https://github.com/Ivseznayfews/Yine/actions/workflows/sync-atomgit.yml)

## 标签预览与广告过滤

<p>
  <img src="docs/screenshots/tabs.png" width="220" alt="多列标签预览">
  <img src="docs/screenshots/tab-selection.png" width="220" alt="选择重复页与批量整理标签">
  <img src="docs/screenshots/picker.png" width="220" alt="点选网页元素">
</p>

- 点底部标签按钮，按网页缩略图找回打开的页面。点卡片切换，长按可整理标签，右上角可切回列表。普通网页预览只留在内存中，重启后重新访问才生成。可在「浏览偏好」关闭「网页缩略预览」。图中的页面为本地测试页。
- 点「选择」可多选标签、批量分组、固定和关闭。全选只作用于筛选后可见的标签。「选重复页」按完整网址、分组、内核、桌面模式和脚本设置匹配，保留当前页和固定页，确认后再关闭。普通标签开启历史记录时，在卡片或列表直接关闭后可在面板内撤销，限 8 秒。撤销不恢复表单或滚动位置。
- 「广告过滤」默认开启加强拦截，处理可识别的信息流推广、下载条、红包浮窗、章节广告、广告跳转和反复出现的推广。若图片或播放器加载异常，可在[拦截明细](docs/screenshots/block-log.png)对本站单独放行所需资源域名，或将「本网站」调为「标准」。
- 在普通网页打开「广告过滤 → 点选屏蔽」，点广告后检查高亮范围，再确认屏蔽。可立即撤销或在「已屏蔽」里移除。原生搜索需先切到「原网页」。
- 「自定义过滤」支持导入、导出纯文本，接受域名、路径、按站点放行和有限的元素选择器，例如 `||ads.example.org^`、`@@||cdn.example.org^$domain=example.net`、`example.net##.promo-box`。不执行第三方脚本。

## 小说和离线阅读

<p>
  <img src="docs/screenshots/novel.png" width="225" alt="网页小说的原生排版和翻章">
  <img src="docs/screenshots/novel-contents.png" width="225" alt="网站目录">
</p>

- 打开小说正文，在工具箱点「小说模式」。从网站提供的同源链接识别上下章，点「目录」可读取网站目录、查找章节或倒序。部分网站的图片、画布、登录限制或动态加载会影响识别。
- 点屏幕两侧翻页，点中间隐藏或显示工具栏。点「排版」调整字号、行距、缩进、纸色、自动滚动速度、语速和可选的音量键翻页。点本章进度可以跳转。听书需要设备已安装对应的离线语音。
- 普通标签中点右上角的书签图标加入小说书架。网页小说在本机保留最近阅读的一章和进度，翻章会访问网站。无痕阅读不保存章节或位置。
- 首页工具箱 → 小说书架 → 导入本地 TXT。支持 16 MB 以内的 UTF-8、GB18030 和带字节序标记的 UTF-16。可识别中文章节和英文章节标题。未分章的长文按长度拆分。导入副本留在应用内，移除书籍不删除原始文件。
- 在普通网页点「阅读模式」可提取正文、朗读、保存本地离线文章或导出文本。「更多工具」提供沉浸浏览、可见区域截图、打印和桌面快捷方式。网页翻译取决于 Gecko 运行环境和可用的语言包。

## 网页搜索和可选的原生搜索

必应、百度、Google 和 DuckDuckGo 默认显示搜索引擎原网页，广告过滤继续生效。升级时保留手动设置过的偏好。

打开「设置 → 原生搜索」后，伊涅在本机提取标题、链接和摘要，使用 Android 原生组件绘制列表。列表不嵌入网页的悬浮条、下载按钮、弹窗或脚本。在原生视图等待结果时也不会因为超时自动露出原网页。

<p>
  <img src="docs/screenshots/bing-native-map.png" width="235" alt="必应的 AI 总结、来源和地图">
  <img src="docs/screenshots/bing-native-expanded.png" width="235" alt="展开总结">
</p>

- 点击顶部搜索词可以修改。点引擎名称可用同一搜索词切换引擎。右上角的条数只统计普通结果，列表底部可翻页。
- 每页以 20 条为目标，先显示已有结果，再从当前引擎补充并去重。为限制流量，每页最多追加 3 个普通结果页。DuckDuckGo 使用网页的「更多结果」按钮和本机分页。实际数量取决于引擎返回内容、重复项、过滤和网络情况。
- 必应返回 AI 总结时，列表顶部会显示摘要、来源和展开按钮。地点搜索如有可用地图，可点预览进入完整地图，长按预览可保存或分享。没有相应内容时不会另找服务补写。
- 点卡片即可打开网址。长按卡片或点右上角的三个点可操作链接。菜单里的「筛选结果」只查本页标题、域名和摘要。选择「保存 PDF」会用本页原生结果生成文档。
- 需要图片搜索、视频搜索、其他交互内容或网站验证时，点右上角「原网页」。点地址栏里的「原生」回到列表。想长期使用原网页，可关闭「设置 → 原生搜索」。
- 两个内核都支持这套界面。原网页的底部下载条、红包浮窗和可识别的赞助位由「广告过滤」控制，加入网站例外或关闭过滤后不再主动隐藏。原生视图仍按普通结果排版。
- 这项功能需要能识别网页结构。网站改版、网络故障、验证页、禁用脚本都可能导致缺少结果。广告主如果把推广伪装成普通结果，仍有可能漏判。页面与其网络资源仍由浏览内核加载，结果整理在本机进行。

## 扫码与图片

<p>
  <img src="docs/screenshots/qr-scan.png" width="220" alt="扫码后确认网址">
  <img src="docs/screenshots/image-actions.png" width="220" alt="长按图片的操作菜单">
</p>

- 点首页搜索框右侧的「扫一扫」，允许使用相机后对准二维码。也可以从相册选择。识别在本机完成，网址需要确认才会打开。
- 长按网页图片，可下载原图、分享图片或识别图中二维码。带链接的图片还可以单独操作它指向的链接。保存时由系统文件选择器询问位置，分享时由你选择接收应用。
- 支持设备可解码的常用位图，远程图片最多 24 MiB，Base64 内嵌地址最长 12 MiB。图片单独请求，不带登录 Cookie。需要登录或防盗链的资源、Blob 地址、画布、背景图、部分由网页接管长按的图片可能无法处理。

## 使用

- **切换内核**　点右下角菜单，选择「切换内核」。默认使用 GeckoView 162，普通标签可按需改用系统 WebView 的 Blink。地址栏出现 Blink 标记后，点标记就能切回。两个内核独立保存网站数据，切换会重新打开网址，清空本标签的前进后退记录，并丢弃未提交内容。可设置新普通标签的默认内核。恢复标签时保留内核选择。
- **管理标签**　首页底部的加号新建标签，网页底部的房子返回首页。长按中央按钮新建无痕标签。在网页地址栏左右滑动可以切换标签。最多打开 32 个标签。支持分组、固定、搜索和重新打开最近关闭的普通标签。书签支持文件夹和 HTML 导入导出。
- **自定义首页**　点「添加快捷访问」添加网站，也可在网页菜单里点「固定首页」。长按图标可编辑或删除，最多 12 个。删除最后一个后恢复空白。设置提供跟随系统、浅色和深色三种外观。
- **本地工具**　菜单提供书签、历史、下载、页内查找、电脑模式、PDF、二维码生成与图片识码、分享和链接净化。搜索建议来自本地书签和历史。默认搜索引擎为必应，可切换为百度、Google 或 DuckDuckGo。
- **广告过滤**　默认开启。若网页异常，可在该网页的「广告过滤」面板中把「本网站」改为「标准」或「关闭」，稍后恢复为「跟随」。Gecko 的严格跟踪保护可独立调整。
- **密码保管器**　先设置系统安全锁屏或强生物识别。在菜单中创建本地密码库，手动添加账号或生成 24 位随机密码。每次解锁和写入均需系统验证。密码库最长解锁 60 秒。详见[安全边界](docs/PRIVACY.md)。

## 两个内核的适用范围

| 功能 | GeckoView | Android 系统 WebView |
| --- | --- | --- |
| 内核来源 | 应用内置 Mozilla Gecko 162 | 设备提供的 Chromium / Blink，版本随系统组件而定 |
| 无痕标签、手动密码填入 | 支持，填入只适用于符合条件的普通标签 | 关闭 |
| 过滤 | 本地扩展拦截请求和隐藏广告位，另有严格跟踪保护 | 本地请求过滤，开启 JavaScript 时隐藏常见广告位 |
| 下载 | 直接保存网页响应，经文件选择器确认，可在应用内管理 | 需确认后交给系统下载，不向系统下载器转交登录 Cookie |
| PDF | 导出至本机文件 | 通过系统打印服务保存 |

系统 WebView 缺失时继续使用 Gecko。建议在输入网站凭据前更新系统 WebView。需要登录的下载建议使用 Gecko。两个内核支持文件选择和网页全屏。网页请求相机、麦克风和大致位置的功能默认关闭，按需在隐私设置中开启。广告过滤不会覆盖所有视频内嵌广告、原生推广和动态内容。

## 构建与测试

环境为 JDK 17、Android SDK Platform 37.2、Build Tools 36.0.0 和 Gradle Wrapper 9.4.1。设置 `ANDROID_HOME` 或在本机的 `local.properties` 中设置 `sdk.dir`。首次构建需要访问 Google Maven、Maven Central、Gradle 和 Mozilla Maven。浏览引擎较大，请预留足够空间。

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:assembleRelease :app:lintRelease
./gradlew :app:connectedDebugAndroidTest
```

调试包输出在 `app/build/outputs/apk/debug/`。项目默认生成未签名的发布包，位于 `app/build/outputs/apk/release/`。独立发布时请使用自己的签名密钥，在 Android Studio 中选择 Generate Signed App Bundle or APK。源码包不含任何签名密钥、构建缓存或设备数据。更多信息见[复测步骤](docs/TESTING.md)。

## 代码与第三方材料

- 伊涅新增应用代码使用 [Apache License 2.0](LICENSE)。启动脚本和 Gradle Wrapper 依其原始许可分发。
- GeckoView `162.0.20261218144139` 使用 [MPL 2.0](app/src/main/assets/licenses/mpl.txt)。[对应的 Mozilla 源码版本](https://hg.mozilla.org/releases/mozilla-release/rev/b9752a64d66f3a56ba7c6ae2811da23650f41a50)与 Maven 元数据一致。
- 本地导入 HTML 书签使用 [jsoup 1.21.2 · MIT](app/src/main/assets/licenses/jsoup.txt)。
- 图标见 [Lucide 许可](app/src/main/assets/licenses/lucide.txt)。AndroidX、Kotlin、ZXing 等依赖保留各自的许可。
- [过滤数据及其来源](app/src/main/assets/licenses/filters.txt)单独按 CC BY-SA 3.0 分发。内置数据基于 EasyList、EasyPrivacy、EasyList China 的可用子集，加入本地规则并去重。应用不会在线订阅或下载脚本。
- 更新规则时，将来源文件命名为 `easylist.txt`、`easyprivacy.txt`、`easylistchina.txt` 放入同一目录，执行 `python3 tools/compile_filters.py 目录`，更新来源日期、文件摘要和扩展版本，重新测试并构建。源码已含生成好的规则，正常构建无需执行这一步。
