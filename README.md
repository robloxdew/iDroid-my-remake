<p align="center">
  <img src="assets/idroid-logo.svg" alt="iDroid my remake" width="96" height="96">
</p>

<h1 align="center">iDroid · 个人修改版（my remake）</h1>

<p align="center">
  <b>非官方</b>的个人改版，fork 自 <a href="https://github.com/tiann/iDroid">tiann/iDroid</a>。<br>
  放宽内核检查 · 重画图标与启动动画 · 软件包环境可走 GitHub 镜像 · 自带 Linux 手动出包工作流<br>
  <sub>An unofficial personal remix: older kernels pass, new icon and boot animation, a GitHub mirror in the package environment, and a Linux-only APK workflow.</sub>
</p>

<p align="center">
  <a href="https://idroid.run/">上游官网</a> ·
  <a href="https://github.com/tiann/iDroid/releases/latest">上游 APK</a> ·
  <a href="docs/building.md">构建说明</a> ·
  <a href="KNOWN-ISSUES.md">已知问题</a> ·
  <a href="https://github.com/tiann/iDroid/discussions">上游 Discussions</a>
</p>

---

## 这是什么

iDroid 在 Android 手机上**原生**跑一份未修改的 iOS 系统（也支持 iPadOS、watchOS、tvOS、
visionOS、macOS 的客体系统）：不是模拟器，不做 CPU 模拟，也没有 hypervisor，而是用一个叫
`ikernel` 的小程序代替苹果的 XNU 内核，直接在你的 arm64 CPU 上运行。不用刷机、不用 root。
iDroid 本身不含任何苹果软件，固件由 App 直接从苹果服务器下载到你的设备上。

这个仓库是上面那个项目的**个人修改版**：由本仓库维护者自行改动，**与上游作者和项目无关**，
不代表上游的意见，也不被上游支持。上游的文档、架构与绝大部分代码仍然是原作者的成果。

> **仍在开发中。** 上游本身的定位就是「有毛边、有缺失功能」，这个改版不会让它更稳。

## 这个版本改了什么

相对 [`tiann/iDroid`](https://github.com/tiann/iDroid) 当前的 `main`：

### 1. 放宽内核检查（对老内核更宽容）

原版在设置向导里检查宿主内核：一般要求 Linux **4.19+**，带指针认证（PAuth）的 CPU 要求
**5.13+**，不满足就直接拦住，进不了下一步。这个版本把这道门改成可跳过
（`app/src/dev/idroid/panel/Setup.java` 的 `SKIP_KERNEL_GATE`）：**4.14 这类老内核的机器也能
进入设置、下载固件、开始引导**。

代价要说清楚：

- 内核旧意味着部分系统调用、`io_uring`、PAuth 相关行为可能缺失或不同，**越往后越可能崩**，
  卡在引导、黑屏、反复重启都属正常现象；
- 真出问题时，把 `SKIP_KERNEL_GATE` 改回 `false` 重新构建，或换一台内核更新的机器；
- 内核版本只是门槛之一，GPU 是否被支持请照旧看 [KNOWN-ISSUES.md](KNOWN-ISSUES.md)。

### 2. 新图标与启动动画

- 应用图标换成「一滴露珠落在应用图标上」（矢量图，自适应图标的前景与单色层都在
  `app/res/drawable/` 里）；
- 图标内容更丰富：蓝色圆角方块改成**上浅下深的渐变**，加一层柔和的高光（渐变淡出）、
  一圈浅色描边，露珠本身也带渐变与一道高光，右下角留一颗溅起的小水珠；
- 矢量图用 `<aapt:attr>` 的渐变填充（`minSdk` 26 起原生支持），不是位图，各密度都清楚；
- 启动动画（`BootAnimation.java`）改成同一段故事：露珠下落 → 砸扁 → 溅起水珠 → 涟漪 → 沉入图标，
  循环 3.4 秒；
- 两者由 `tools/gen_logo.py` 一处生成（`assets/idroid-logo.svg`、`assets/idroid-boot.svg` 与两套
  vector drawable 同源），`scripts/test_gen_logo.py` 校验产物与仓库文件逐字节一致。

### 3. 准备（引导）页面加了一颗设置按钮

设置向导跑着的时候（内核检查、下载固件、首次启动），右上角有一颗齿轮按钮，点开就是
**设置**（`SettingsActivity`），不用退出引导再找入口。返回后向导还停在原来那一步。

### 4. 悬浮球里多了一颗「粘贴到 iOS」按钮

引导页那排出按钮的悬浮球（设置 → 导航与输入 → 悬浮按钮）里，多了一颗剪贴板形状的按钮：
点它，宿主 Android 剪贴板的文字直接发到当前 iOS 客体，客体里按一次系统粘贴就能拿到。
以前这功能藏在 **设置 → 应用与文件 → 剪贴板** 的三项菜单里，现在一步到位。

- 只走用户主动触发，不轮询、不在后台读剪贴板；外部 Intent 仍然发不起一次传输；
- 面板刚关、窗口还没拿到焦点时它会等焦点回来再读，不会读成空剪贴板；
- 长度上限与设置里那条路径一致（4087 个 UTF-8 字节），超了会提示截断不了。

### 5. 设置 → 设备 → 软件包环境：GitHub 镜像站

国内直连 GitHub 经常卡在几 KB/s，装软件包环境时最容易失败。这个版本在
**设置 → 设备 → 软件包环境** 里加了一行 **GitHub mirror**：

- 选项：`GitHub (direct)`、`gh.monlor.com`、`gh-proxy.com`；
- 形态是「前缀」，即 `https://gh.monlor.com/` + 原始 GitHub 地址；
- 只改写 GitHub 自己的域名（`github.com`、`api.github.com`、`codeload.github.com`、
  `*.githubusercontent.com` 等），其它地址原样放行；
- 镜像只是搬运工：下载下来的文件仍然按 fwprep 给出的 **大小与 SHA-256** 校验，对不上就当失败，
  自动退回直连再试一次（`PackageDownload.https(Context, String)`）；
- 覆盖范围：**iDroid 在宿主侧发起的下载**——更新检查给出的 APK、软件包环境下宿主抓取的文件。
  客体里 daemon 自己去 GitHub 拉 Irisin 的那一段在客体内部，**不受这个开关影响**。

### 6. 自带的 Actions 工作流

- `.github/workflows/apk.yml`：上游的完整构建（Linux + 一台 macOS runner），产物最全；
- `.github/workflows/apk-linux.yml`：**本改版新增**，在 GitHub 自己的 Linux runner 上手点一下就能出
  APK，不需要 Mac，也不需要自托管机器。它构建 `ikernel` 与 App 本身，**不含**只有 Xcode 才能产出的
  客体侧程序（相机、扬声器驱动、IPA 安装器、DNS 桥、Metal bundle）与 GPU 库，因此产物名带
  `-linux-only` 后缀。想要完整包，去跑 `apk.yml` 并且有一台 Mac。

### 7. 打开先到「主页」，底部两个滑块：主页 / 设置

打开 App 不再直接进 iOS，先到一页自己的 **主页**（`HomeActivity`，它是新的 LAUNCHER，
`MainActivity` 退成普通页面）。底部中央两枚药丸形滑块可以左右切页：

- **主页**：列出 `Device.listed()` 的七个系统（iPhone / iPad / Mac / Watch / TV / HomeView / Vision），
  每行是图标、名称、系统与版本、以及「已安装」或「需下载 xx」；点已安装的系统直接进
  `MainActivity`，换系统时先 `Kernel.switchTo()` 把正在跑的结束掉，再照常启动；未安装的直接进
  安装向导。当前系统那一行显示「运行中」。
- **设置**：**重新画过的一页**，不再是原来那一列系统行——九张分类卡片（设备、显示、操控、应用、
  硬件、软件包、语言、反馈、关于）两列排开，点进去仍是原来那个页面，功能与原来完全一致；
  末尾「全部」卡片进原有的 `SettingsActivity` 主页面（带搜索）。为此把
  `SettingsActivity.EXTRA_PAGE` 从 `private` 提到 `internal`，`HomeActivity` 才能按页打开。

图标、字号、卡片圆角与配色全部沿用 `dev.idroid.panel.ui` 里那套（`Tile`/`IconTile`/`Type`/
`Palette`），所以深浅色主题、语言切换、字号跟随系统都和其余页面一致。

### 8. 打开的顺序：苹果 logo → 一滴水 → 被包裹 → 主页；启动时显示步骤与百分比

**打开应用的第一眼**：先是黑屏上的**苹果 logo**，一滴水从上方落下砸在它上面（溅起水珠、荡开一圈涟漪），
接着**蓝色的圆角方块从它身后长出来把它包住**，logo 缩成方块里的白色图案——这一段讲完才淡入主页。
主页正上方就是这个图案（同一个 `BootAnimation` 保持静帧，`SplashView(context, true)`）。
只在一次进程里播一次：旋转、从系统退回来都不会重播。

**开机动画沿用同一段并循环**：进系统后等画面的那段（`PanelView` 的 splash），以前播一遍就停，
现在把同一段故事一遍一遍循环下去，直到 iOS 的画面真的出来为止，再淡出交给 iOS。

**动画下面加了「当前步骤 + 百分比」**：`BootProgress.java` 按 App 这边真能看到的四个节点算：

| 步 | 名称 | 依据 | 进度带 |
| --- | --- | --- | --- |
| 1 | 唤醒内核 | 客体侧还没连上 | 3–26% |
| 2 | 连接显示 | 已连接，等 SpringBoard 回话 | 28–58% |
| 3 | 启动 SpringBoard | 回话了，主屏幕还没画 | 60–86% |
| 4 | 绘制主屏幕 | 主屏幕开始出画面 | 87–98% |
| — | iOS 已启动 | 画面真的在了 | 100% |

显示成 `第 2/4 步 · 连接显示 · 43%`，下面一条蓝色进度条；百分比是「这一步大致要多久」的估算，
不是内核自己的计数——如实说，只在真到 100% 时才是 100%。

**关机 / 关闭所有实例后退回主页，不再退出应用**：`MainActivity` 的 `onEnd(restart=false)`（iOS 里点了
关机、或系统自己结束）与设置里的「关闭所有实例」都改成走 `MainActivity.toHome()`：先把主页以
自己的任务栈拉起（`HomeActivity.taskAffinity = dev.idroid.panel.home`），再 `finishAndRemoveTask()`
把系统那个任务清掉，于是落在主页上，而不是回到桌面。

## 怎么拿到能装的 APK

本仓库**不提供预编译 APK**，也不发布签好名的安装包。两条路：

1. **手动触发工作流（推荐）**：仓库 → Actions → `APK (Linux)` → `Run workflow`。跑完后在该次运行
   页面下载 `iDroid-<短 sha>.apk`。
2. **本地构建**：见 [docs/building.md](docs/building.md)（需要 JDK、Android SDK/NDK、以及
   `scripts/build*.sh` 里列的依赖）。

关于签名，务必知道：

- 工作流优先用仓库 secret `ANDROID_KEYSTORE`（`build/debug.keystore` 的 base64）签名，这样新包能
  **覆盖安装**在旧包上。这个 secret 里放的就是本改版一直在用的那把调试密钥：PKCS12，别名叫
  `debug`，库口令与密钥口令都是 `android`，证书 SHA-256 是
  `1E:08:A9:03:AE:F9:C3:A7:21:51:0B:64:EC:76:4D:01:D3:D0:94:EB:95:41:61:B6:25:44:EA:8F:18:7B:59:53`
  （`CN=Android Debug`，有效到 2044-03-11）——和之前交付的改版 APK 是同一把，能直接覆盖安装；
- 没有这个 secret 时，工作流会临时生成一把密钥签名，产物**只能先卸载再安装**，且装不上任何已有
  数据的包；
- 自己改包、重新签名时，务必沿用**同一把**证书，否则同样要卸载重装。

## 支持的系统（上游现状）

| 系统 | 参照设备 | 状态 |
| --- | --- | --- |
| **iOS 17.0 – iOS 27.x**（手机上已验证 27.2.1） | iPhone 系列 | 可用，仍在开发 |
| **iPadOS** | iPad | 可用 |
| **watchOS 27.3** | Apple Watch | 实验性 |
| **tvOS 27.3** ([guide](docs/tvos.md)) | Apple TV 4K | 实验性 |
| **HomeView Software 27.3** ([guide](docs/homeview.md)) | Apple HomeView | 实验性 |
| **visionOS 27.2.1** ([guide](docs/visionos.md)) | Apple Vision Pro | 实验性，单显示器 |

要求（上游口径，本改版只在「内核」这一项上放宽）：

- 设备：arm64 Android 手机，Android 11 及以上；
- 内核：**原版**要求 4.19+ / 5.13+（PAuth），**本改版可跳过**；
- GPU：需要受支持的 GPU，否则只能走 CPU 渲染（很慢），名单见
  [KNOWN-ISSUES.md](KNOWN-ISSUES.md#gpu)；
- 存储与内存：固件几 GB 到十几 GB，另需空间解压。

## 目录与文档

| 文档 | 内容 |
| --- | --- |
| [docs/building.md](docs/building.md) | 从源码构建、从电脑部署、宿主侧固件准备 |
| [docs/development.md](docs/development.md) | 跑测试、`ikernel` 参数、远程面板与音频工具、调试 |
| [docs/architecture.md](docs/architecture.md) | 系统内部结构、App 细节、仓库布局 |
| [docs/layers.md](docs/layers.md) | 分层架构与 `docs/contracts/` 里的契约 |
| [docs/settings-and-translations.md](docs/settings-and-translations.md) | Android 设置页布局与翻译规范 |
| [docs/pacga.md](docs/pacga.md) | 无 PAuth 核心上把会陷入的 `pacga` 改写为桩 |
| [docs/gpu/README.md](docs/gpu/README.md) | GPU 工程笔记与驱动 workaround |
| [KNOWN-ISSUES.md](KNOWN-ISSUES.md) | 已知问题、设备要求、GPU 支持状态 |

本改版动过的文件（如果要对照上游 diff，看这几个最直接）：

```
app/src/dev/idroid/panel/Setup.java            内核检查可跳过（SKIP_KERNEL_GATE）
app/src/dev/idroid/panel/BootAnimation.java    新的启动动画
app/src/dev/idroid/panel/GithubMirror.java     新增：GitHub 镜像前缀与候选地址
app/src/dev/idroid/panel/PackagesPage.kt       软件包环境里的镜像选择行
app/src/dev/idroid/panel/PackageDownload.java  宿主下载：镜像优先，失败退回直连
app/src/dev/idroid/panel/UpdateCheck.java      更新 APK 的地址也走镜像
app/res/drawable/ic_launcher_*.xml             新图标的矢量层
assets/idroid-logo.svg, assets/idroid-boot.svg 图标与启动动画（由 tools/gen_logo.py 生成）
tools/gen_logo.py, scripts/test_gen_logo.py    生成与校验
.github/workflows/apk-linux.yml                新增：Linux 上手动出 APK
```

## 遇到问题时

先看 [KNOWN-ISSUES.md](KNOWN-ISSUES.md)。**请不要拿这个修改版的问题去给上游报 issue 或提 PR**：
上游没有这些改动，也复现不了。要反馈本改版的问题，请在本仓库开 issue，并附上：

- 机型、Android 版本、**内核版本**（`uname -a`）；
- 目标系统版本、卡在哪一步（设置 / 下载 / 引导 / 进桌面）；
- 相关 `logcat` 或 App 内的日志。

## 法律与许可

这个改版继承了上游的许可与商标约定，原文如下（也见 [LICENSE](LICENSE)、[TRADEMARKS.md](TRADEMARKS.md)）：

- 代码以 **GPL-3.0-or-later** 发布；
- 仓库里不含任何苹果软件：固件由设备自己从苹果服务器下载；使用需遵守苹果的许可协议；
- “iDroid” 这个名称与上游图标的商标权不随代码授予，**这个改版用的是自己画的图标**，也不代表上游。

```
iDroid — run iOS natively on Android, inside an ordinary app.
This repository is an unofficial personal remix of https://github.com/tiann/iDroid,
maintained by its fork owner, not by the upstream project.
```
