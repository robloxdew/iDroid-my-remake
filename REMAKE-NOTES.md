<!-- What this fork changed since it was made, as the release notes carry it (apk-linux.yml).
     One section per change, in the order they were made. Keep it plain: it is read on GitHub. -->

## 这是什么

`robloxdew/iDroid-my-remake` 是 [`tiann/iDroid`](https://github.com/tiann/iDroid) 的个人修改分支：
在同一台安卓手机上原生跑 iOS（宿主侧内核 `ikernel` + 客体侧 iOS 用户态）。改版只做两件事——
**让老设备、国内网络能用起来**，以及**把应用自己的界面重画一遍**。代码仍以 GPL-3.0-or-later 发布，
不含任何苹果软件，图标也是自己画的。

客体侧那些只有 Mac + Xcode 才能产出的部件（daemon、相机、音频、IPA 安装器、GPU 驱动、
`libadrenotools` hooks 等）**直接取上游同一版本的发布包**，宿主侧由本仓库自己构建。

---

## 0. 建仓与出包：不依赖 Mac 的 GitHub Actions

上游的 `apk.yml` 要一台 macOS runner 才出得全。这个分支加了第二份工作流
`.github/workflows/apk-linux.yml`：Ubuntu 24.04 runner，手点一下 ~4 分钟出 APK 并发 Release，
不需要 Mac、不需要自托管机器。

它一路踩过的坑（现在都修好了，写在这里免得再犯）：

- 制品和 Release 一度取的是**签名与合包之前**的旧副本 → 加了 Collect 步骤，只收集签名后的结果；
- 合并客体部件时用了 `ZIP_STORED`，包体一度 95 MB → 改 `ZIP_DEFLATED`；
- 合并步骤曾带 `continue-on-error`，失败被吞掉 → 改硬失败，并断言关键文件都在；
- `grep '^build-apk.sh: no'` 误命中 `no git tag`，产物被错标成 `-linux-only` → 删掉该判断；
- 版本号规则：原来跟着 run number 走，现在由仓库根的 `remake-version.txt` 说了算（见第 9 节）。

## 1. 放宽内核门槛：4.14 的老机器也能进

上游在引导向导里检查宿主内核：一般要求 **4.19+**，带指针认证（PAuth）的 CPU 要求 **5.13+**，
不满足直接拦住。这个分支把这道门改成可跳过（`app/src/dev/idroid/panel/Setup.java` 的
`SKIP_KERNEL_GATE`）：**4.14 内核的机器也能进设置、下载固件、开始引导**。

代价说清楚：内核旧意味着部分系统调用、`io_uring`、PAuth 行为可能缺失或不同，越往后越可能崩；
真要复现问题就把 `SKIP_KERNEL_GATE` 改回 `false` 重构建，或换台新内核机器。

## 2. 图标与启动动画（自己画的「露珠」）

- 应用图标换成「一滴露珠落在图标上」，矢量绘制，自适应图标的前景/单色层齐全；
- 蓝色圆角方块改成**上浅下深渐变**，加渐变淡出的光泽、浅色描边，露珠本身也带渐变与高光，
  右下留一颗溅起的小水珠；
- 启动动画（`BootAnimation.java`）讲同一段故事：露珠下落 → 砸扁 → 溅水珠 → 涟漪 → 沉入图标；
- 图标与 SVG 由 `tools/gen_logo.py` 一处生成，`scripts/test_gen_logo.py` 逐字节校验产物。

## 3. 引导页右上角多了设置齿轮

向导跑着的时候（内核检查、下载固件、首次启动），右上角一颗齿轮，点开就是设置
（`SettingsActivity`），不用退出引导再找入口；返回后向导仍停在原步骤。

## 4. 悬浮球里多了「粘贴到 iOS」

设置 → 导航与输入 → 悬浮按钮那排按钮里多了一颗剪贴板形状的按钮：点它，宿主剪贴板的文字
直接发到当前 iOS 客体，客体里按一次系统粘贴就能拿到。以前藏在
**设置 → 应用与文件 → 剪贴板** 的三项菜单里，现在一步到位。

- 只由用户主动触发，不轮询、不在后台读剪贴板；外部 Intent 仍发不起一次传输；
- 面板刚关、窗口还没拿回焦点时会等焦点回来再读，不会读成空剪贴板；
- 长度上限与设置里那条路径一致（4087 个 UTF-8 字节），超了会提示。

## 5. 软件包环境里的 GitHub 镜像站

国内直连 GitHub 常卡在几 KB/s，装软件包环境最容易失败。设置 → 设备 → 软件包环境 多了一行
**GitHub mirror**：`GitHub (direct)` / `gh.monlor.com` / `gh-proxy.com`。

- 形态是「前缀」，即 `https://gh.monlor.com/` + 原始 GitHub 地址；
- 只改写 GitHub 自己的域名，其它地址原样放行；
- 下载下来仍按 fwprep 给出的大小与 SHA-256 校验，对不上就当失败并回退直连再试；
- 只管**宿主侧发起的下载**（更新检查的 APK、软件包环境下抓的文件）；客体里 daemon 自己
  去拉 Irisin 的那段在客体内部，不受这个开关影响。

## 6. 客体部件的合并规则：官方有、本构建没造的，一律补上

一开始只按目录白名单补，结果包比官方**少 18 个条目**：`assets/share/Payload/Install.app/**`
（IPA 安装器整套）与 4 个 `libadrenotools` hooks（`libmain_hook` / `libhook_impl` /
`libfile_redirect_hook` / `libgsl_alloc_hook`）。缺 hooks 的表现是
`libidroid_vulkan: no driver … libvulkan_panfrost.so`。

现在规则是**「上游有、本构建没造的全部补上」（只排除 `META-INF/`）**，并对关键文件做断言：
GPU 库、hooks、daemon、安装器一个都不能少，少了就让构建失败，而不是出一个能装不能跑的包。

## 7. GPU 这件事的结论（Mali-G57 MC2）

- system 驱动与 metal2vulkan 的 1.3 adapter 都过不了 Vulkan 特性下限
  （缺 `shaderInt64`、`shaderDemoteToHelperInvocation`、`pipelineCreationCacheControl`）；
- Turnip 只服务 Adreno/KGSL，与 Mali 无关；
- 唯一可行的是 **PanVK（实验性）**，它依赖 mali_kbase 与包内那 4 个 hooks + `libvulkan_panfrost.so`。
  引导页「图形」一栏显示「实验性 GPU 支持（PanVK）」绿灯时，这条路是通的。

## 8. 主页：打开应用先到一页自己的主页，底部两个滑块

- `HomeActivity` 是新的 LAUNCHER，`MainActivity` 退成普通页面；
- 底部两枚药丸切换 **主页 / 设置**；
- **主页**：七个系统（iPhone / iPad / Mac / Watch / TV / HomeView / Vision）逐行列图标、名称、
  系统版本与「已安装 / 需下载 xx」，点已装的直接进 iOS；换系统先 `Kernel.switchTo()` 结束当前
  系统再启动；没装过的进安装向导；当前系统显示「运行中」；
- **设置**：重新画过的一页——九张分类卡片两列（设备 / 显示 / 操控 / 应用 / 硬件 / 软件包 /
  语言 / 反馈 / 关于），点进去仍是原来那页，**功能与原设置完全一致**，末尾「全部」进原设置主页（带搜索）。

## 9. 启动画面：苹果 logo → 一滴水 → 被包裹 → 主页，动画循环，并显示步骤与百分比

- **打开应用**：黑屏上的苹果 logo，一滴水落下砸上去（溅水珠、荡涟漪），蓝色渐变圆角方块
  从它身后长出来把它包住，logo 缩成方块里的白色图案，然后淡入主页；主页正上方就是这个图案；
  一个进程只播一次。
- **开机动画**沿用同一段并**循环**，直到 iOS 画面真出来再淡出。
- 动画下面多一行 `第 2/4 步 · 连接显示 · 43%` 与一条进度条，按 App 真能看到的四个节点推进：
  唤醒内核 → 连接显示 → 启动 SpringBoard → 绘制主屏幕 → 100%（iOS 已启动）。
  百分比是「这一步大致要多久」的估算，不是内核计数。
- 版本号从此由仓库根的 `remake-version.txt` 决定（工作流优先读它），不再跟着 run number 变。

## 10. 关机 / 关闭所有实例后回到主页

iOS 里点关机、系统自己结束，或设置里的「关闭所有实例」，以前是把这个任务整个清掉、回到桌面。
现在先以**独立任务栈**把主页拉起来（`HomeActivity.taskAffinity = dev.idroid.panel.home`），
再 `finishAndRemoveTask()` 清掉系统任务，于是落在主页上；回主页这一路不重播开场动画。

---

## 10.5 0.15.3——图标画正了，更新检测回到本仓库

- **图标（本轮的主要修正）**：开场动画与主页顶部那块「苹果在蓝方块里」，
  以前是拿两块手画的路径拼的（`Path.op` 减一个圆当咬口、叶子另画），
  所以叶子歪在右上、果身左右不对称、咬口位置也不对。
  现在直接用 Apple 标志的原始轮廓（`apple.moveTo/cubicTo`，同一条路径里就带叶子），
  按 512 高的原点缩到 0.215、以原点为中心，与方块同心；
  收口后的大小从 0.60 调到 0.76，苹果约占方块宽度的五成，和参考图一致。
- **主页顶部的静帧**：静帧模式下方块铺满视图（不再留 0.86 的缩进），小尺寸下也清楚。
- **版本更新检测**：`UpdateSite.REPO` 由上游 `tiann/iDroid` 改为 `robloxdew/iDroid-my-remake`，
  「检查更新」查的是本仓库的 latest release；
  资产名改用 `versionOfTag(tag)` 拼（`iDroid-` + 去掉 `v` 的版本），
  才对应得上本仓库工作流产出的 `iDroid-0.15.3-remake.apk`。
  `UpdateCheck.SITE`（`https://idroid.run` 的文档页链接）保持不变。

---

## 11. 0.15.4-remake——图标换成启动画面、开机时间记在本地、启动右上角可选运行信息

- **应用图标＝启动图标**：桌面图标以前还是旧的水滴 logo，现在就是开机动画最后那一帧——
  蓝渐变方块 + 白色苹果。自适应图标的前景与单色层都由 `tools/gen_boot_icon.py` 从
  `BootAnimation` 里那条苹果轮廓生成（同一份几何，不会两边走样），背景是 `LIGHT → DEEP` 的
  同色渐变；安卓 13 的图标主题、各家的圆形/方形遮罩都不用另做图。
- **每次启动都记时间**：新增 `BootTimes`，每次 iOS 启动真正走完（`up` 那一刻），把内核、
  连接、SpringBoard、主屏四段和总时长写进 `boot-times`，只留最近 8 次。
  `BootProgress` 改成读这份记录的中位数：四段在进度条上的分界、以及每段「正常有多长」，
  都按这台机器自己的速度来，所以慢机器不会卡在 87% 不动、快机器也不会一闪而过。
  没有历史时用一组保守默认值（28% / 60% / 87%，8s / 6s / 15s / 5s）。
- **启动画面右上角**：设置 → 显示 → 「启动时显示运行信息」，默认关。打开后启动画面右上角
  多三行：本应用占用的内存（PSS）、这次启动已经走了多久、距上一次画面信号多久；
  还没有画面时写「尚未有画面」，不会凭空编一个数。每秒读一次开关和内存，不影响帧率。

---

## 12. 0.15.4.x——包管理器一开始就有我的源、设置里能翻客体系统文件、版本号带构建次数

- **包管理器的默认源**：引导和 Irisin 装完只有 Procursus 自带的几个源，其余（OwnGoal、iauth、
  ElleKit、Chariz、Havoc、repo.co.kr、jjolano、Twickd、Dynastic）过去得在 Irisin 里一个 URL
  一个 URL 地敲。现在由宿主直接写进客体的 `etc/apt/sources.list.d/idroid-extra.list`
  （`GuestSources`，全是 flat 且未签名，因此 `trusted=yes`）：装完立刻写一次，之后每次启动
  （`--packages`）发现丢了就再写；设置 → 包管理 → 软件源 也能手动重写，并显示当前状态。
  文件独立于引导自己的 `sources.list`，所以升级引导不会把它盖掉；和独立的
  `com.robloxdew.idroid-sources` deb 写的是同一份内容。
- **设置 → 系统文件**：直接读宿主这边那棵客体根（`files/root`），可以一级一级往下翻，显示
  目录/文件数、每个文件的大小与修改时间，小文本文件点开能看开头几十行。0.15.4.x 时这一页只读
  （`GuestTreePage`）；从 0.15.6 起换成可写的安卓/iOS 双栏（`FilesPage`，见 §14）。
- **版本号带构建次数**：`remake-version.txt` 只写这条线（`0.15.4`），工作流在后面接上构建次数
  （`GITHUB_RUN_NUMBER`，只增不减），于是 `0.15.4.16`、`0.15.4.17`…… 都排在 `0.15.3` 之后，
  更新检查按数字段比较照样认得出新的。Release 里同时放一份固定名字的
  `iDroid-latest.apk`，网站和任何链接都能指 `/releases/latest/download/iDroid-latest.apk`，
  不必每次改版本号。

---

## 13. 0.15.5.x——设置里直接把 deb 投进客体，并读出它要的依赖

- **入口**：设置 → 本地包（主页的第二页也有「包文件」）。选一个 Android 这边的 `.deb`，文件就
  原样复制进客体的 Media 目录 `/var/mobile/Media/iDroidDeb`（宿主上的 `files/root/private/var/mobile/Media/iDroidDeb`），
  客体里用文件浏览器点开即可安装，Irisin 也认这个位置。
- **只放不装**：dpkg 的数据库归客体，装到一半的插件会让开机都成问题；这里只把文件送达，
  装不装由客体里决定。已放进去的包按时间列在页面上，点一个看详情。
- **读出控制信息**：宿主侧把 deb 当 ar 归档解析，`control.tar.{gz,xz,zst}` 解压后读控制文件，
  显示包名、版本、架构（`iphoneos-arm64` 标为本机能装，其余标注装不了）、简介与安装后大小。
  解压用的是 `org.tukaani:xz`（xz/lzma）与 `io.airlift:aircompressor`（纯 Java 的 zstd），
  都不带本地库；读不出压缩方式时仍会照样投递，只是提示控制信息读不出来。
- **依赖对照**：读客体自己的 `var/lib/dpkg/status`，把 `Depends` 逐条标成 `✓ 已装 版本` 或
  `· 缺`（`a | b` 的备选按「任一已装即满足」，版本下限只显示不比较）。

## 14. 0.15.6.x——设置里的系统文件变成安卓 / iOS 双栏，能改能搬

- **一页两栏**：设置 → 系统文件 现在是上下两段，上段是安卓这边（有「所有文件」权限时是整台
  手机的内部存储，没权限时退回本应用自己的目录并给一行授权入口），下段是客体那棵树
  （`files/root`，也就是内核启动的那棵）。两栏各自记住自己翻到了哪，各自 header 写真实路径。
- **每一行都能动**：点文件夹进去；点文件弹出动作单——预览（图片按屏幕抽样解码，文本看前 64 KB）、
  用其他应用打开、分享、复制到另一栏、移动到另一栏、重命名、压缩成 .zip、解压到这儿、属性、删除。
  目录末尾还有一行「这个目录…」，能新建文件夹、整目录搬走/压走/改名/删掉/看属性。
- **搬的是真实文件**：客体根本来就是本机存储上的一个目录（`files/root`），所以复制、移动、压缩、
  解压都在 `FileOps` 里用 java.io/java.nio 直接做，不需要 shell，也不需要客体在跑。复制出来的
  符号链接还是链接（不跟进去），失败时把半截的副本删掉而不是留着；解压会拒绝越出目标目录的
  zip/tar 条目；tar 的数字字段按「NUL 结尾、八进制」读，ar 头按十进制读。
- **分享不复制**：分享/打开走 `FilesProvider`（`dev.idroid.panel.share`，不导出、只给拿到那个
  Intent 的应用一次读权限），一个 1 GB 的文件不必为了打开它复制两遍。
- **权限**：清单里加了 `MANAGE_EXTERNAL_STORAGE`（安卓 11 起）与
  `READ/WRITE_EXTERNAL_STORAGE`（上限 32），授权走系统的「所有文件访问」，一次授予，之后
  两栏都是真的。

## 15. 0.15.6.x——两栏各滚各的，以及一颗天玑 700 的实验

- **两栏各滚各的**：系统文件页的安卓栏与 iOS 栏现在各是一张自己的列表，各自滚、各自记住
  位置（换目录时回到顶部）。在一个栏里滑，另一个栏不动；整页仍可上下滚，用来把两栏一起
  推出屏幕外。栏高最多 320dp，内容不够就自然缩短。
- **天玑 700 实验（默认关）**：设置 → 硬件 → 「把客体锁在大核上」。MT6833 是两颗 A76
  （2.2 GHz）加六颗 A55（2.0 GHz），调度器很容易把 iOS 的线程放到小核上、让大核空着。
  打开后：ikernel 和它启动的一切用 **`taskset`** 锁在 A76 上，显示宿主与视频宿主放在 A55
  上，把大核留给客体。机制就是修 Exynos 990 那件事用的同一个 `/system/bin/taskset`
  （`Pin.wrap`），没有改安卓调度器、没有改内核；已经在跑的系统要重启一次才换掩码。
- **只在这颗 SoC 上出现**：`Cores` 从 `Build.SOC_MODEL`/`HARDWARE`/`BOARD` 认出 mt6833，
  再从 `/proc/cpuinfo` 的 MIDR 认出 A76（0xd0b）与 A55（0xd05）、按在线核算出两个掩码；
  不是 mt6833、缺一档、或者没有 taskset，都显示成「不是天玑 700，保持原样」，开关不出现。
  行下方会写出算出来的掩码（如 `A76 6,7 / A55 0,1,2,3,4,5`）。

## 16. 0.15.6.x——iOS 18 默认 rootless，悬浮球换成电源菜单，设置变成浮窗

- **iOS 18 的软件包与环境默认选 rootless**：RootHide 的支持范围里没有 iOS 18，
  以前这一页默认停在 RootHide，还写着「Rootless（已弃用）」。现在按客体系统判定：
  iOS 18 进来就是 **Rootless（推荐）**，行也排在最前，脚注说明 RootHide 不支持这套系统；
  iOS 27 那边维持原样（RootHide 推荐）。
- **悬浮球最后那颗按钮点一下出电源菜单**：以前要按住 1.5 秒才重启，失败率高也不好发现。
  现在轻点弹出四项——**重启 / 注销主屏幕 / 关机 / 重建图标缓存**：
  - 重启：`Kernel.restartPhone`，还是整台客体重开；
  - 注销主屏幕：走客体 daemon 的 `processes.spawn` 让引导环境的 `launchctl`
    执行 `kickstart -k system/com.apple.SpringBoard`，它的 shim 会转成 `sbreload`；
    没有引导环境时退到 `processes.list` 找到 SpringBoard 再 `processes.kill`，
    launchd 同样会把它拉起来；
  - 关机：`Kernel.switchTo` 停掉客体，回到 iDroid 主页，数据保留；
  - 重建图标缓存：往客体安装器的 `.wake` FIFO 写一个字节，让它重扫 inbox、
    重新登记应用——就是这里的 `uicache` 做的事。
  四项都有失败提示（`nav_action_failed`），不会静默失败。
- **设置不再另开一整页**：`FloatingSettingsActivity` 用悬浮窗主题盖在 iOS 上，
  宽 92%、高 86%、居中、背后压暗、28dp 圆角，内容还是原来那套设置页，
  从里面点进的分页也是一层层浮窗，返回就关掉一层。功能一个没少，只是不再是整屏页面。

## 安装与签名

- 与以往改版**同一把调试证书**：
  `1E:08:A9:03:AE:F9:C3:A7:21:51:0B:64:EC:76:4D:01:D3:D0:94:EB:95:41:61:B6:25:44:EA:8F:18:7B:59:53`
  （CN=Android Debug），可直接覆盖安装更早的改版包；
- versionCode 由仓库提交数决定且高于 1900，比早期手工改的包（1884）新，能往上覆盖；
- 客体固件仍由设备自己从苹果服务器下载，仓库里不含任何苹果软件。

## 反馈

问题请开在本仓库的 issue，**不要拿本改版的问题去上游报**：上游没有这些改动，也复现不了。
附上机型、Android 版本、`uname -a` 的内核版本、目标系统版本、卡在哪一步，以及 `logcat`。
