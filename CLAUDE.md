# CLAUDE.md — hongguo

红果免费短剧剧间广告自动跳过工具：Android 无障碍服务（原生 Java，无 Gradle，无第三方依赖，无任何权限）。规则是白名单——只认正片、不认广告：屏幕上有正片文字就不动，有倒计时提示就等，有上滑提示或整屏无字就上滑。v0.1.4 已在 ColorOS 17 真机验证。设计与证据见 [docs/设计文档.md](docs/设计文档.md)，需求跟踪见 [docs/需求状态.md](docs/需求状态.md)。

## 常用命令
```bat
build\setup_toolchain.cmd   :: 首次：下载便携工具链到 F:\Programs\android-build-tools（已装则跳过）
build\build.cmd             :: 单测 + 编译 + 签名，产出 release\hongguo-ad-skip-v<版本>.apk
:: 真机调试（adb 在 F:\Programs\android-build-tools\android-sdk\platform-tools）
adb install -r release\hongguo-ad-skip-v0.1.4.apk
adb logcat -v time -s HongguoAdSkip:V
```
- 发新版本只改 `src\AndroidManifest.xml` 的 `versionCode` 和 `versionName`，产物名随之变化。
- 工具链根目录可用环境变量 `ANDROID_BUILD_TOOLS` 覆盖；`build.cmd` 的第一个参数同理。
- 构建先跑纯逻辑单测（不依赖 JUnit），失败即中止，不出包。
- 从 Git Bash 调 adb 时先 `export MSYS_NO_PATHCONV=1`，否则 `/sdcard` 这类参数会被改写成 Windows 路径。

## 文件职责
| 文件 | 职责 |
|---|---|
| `src/java/local/hongguo/adskip/core/AdDetector.java` | 纯逻辑：把屏幕上的可读文字判为 `BLOCKED` / `LOCKED` / `READY` / `BLANK` / `NONE` |
| `src/java/local/hongguo/adskip/core/SwipeGate.java` | 纯逻辑：同一指纹连续 N 拍不变才放行 |
| `src/java/local/hongguo/adskip/AdSkipService.java` | 无障碍服务：轮询与节流、作用域校验、遍历界面树、两道静止判定、注入上滑、诊断导出 |
| `src/java/local/hongguo/adskip/MainActivity.java` | 设置页：总开关、无障碍服务状态、诊断开关、跳转系统设置 |
| `src/res/xml/ad_skip_service.xml` | 服务声明：`packageNames="com.phoenix.read"`、手势与读窗口能力 |
| `src/test/.../core/*Test.java` | 纯 Java `main` 形式的单测，`build.ps1` 直接运行 |
| `build/setup_toolchain.ps1` | 下载并校验 JDK 17、build-tools 35、platform 36、platform-tools |
| `build/build.ps1` | javac → d8 → aapt2 → zipalign → apksigner 全流程 |

## 设计决策（改动前先读）
- **白名单规则是罗大锅定的方向**：不去枚举广告，只识别正片和倒计时，其余上滑。新增广告形态不需要改规则；反过来说，规则的安全完全押在「正片的每种状态都至少留一个可读控件」上，改判定前先想清楚有没有正片状态会变成无字。
- **无字页面（`BLANK`）靠缺少证据判断，必须保留三道保险**：页面指纹静止 7 拍、同一页面最多出手 4 次、界面树截断时不出手。实测菜单关闭时出现过 0.4 秒的无字瞬间。
- **「是否在屏幕上」必须自己按坐标算**：ColorOS 17 把窗口外的节点也标成可见，只信 `isVisibleToUser()` 会让游戏广告页永远像「有文字」。
- **游戏试玩广告读不到不是 bug**：整页是 Lynx 卡片，不向无障碍登记任何内容。不要试图去读它的提示文字或箭头图标。
- **`BLOCKED` 否决不能删**：「试看结束 → 看广告解锁」卡上上滑等于进入全屏广告。
- **防连划有两道**：静止判定和 2500ms 冷却缺一不可。手势持续 400ms，期间页面还没开始移动，只有冷却挡得住。
- **Activity 限定为 `.ShortSeriesActivity`**：红果的直播间、激励视频与播放器同包。类名变更会导致不动作（安全失效），排查时看日志里的 `activity=`。
- **`packageNames` 是系统层的隔离**：不要改成运行时判断，否则服务会收到所有 App 的事件。
- **不引入前台服务**：已实测 ColorOS 的冻结管理器把已启用的无障碍服务判为不可冻结。
- **只在播放页动作，其它页面直接跳过。**
- **正片不读整棵界面树**：先查屏幕上有没有「上滑」提示，再查有没有带「集」字的正片文字，是「无提示、有正片文字」就直接判不动。成立的理由是只有「有提示」和「无字」两种情况会出手，与「有正片文字」互斥；查找没命中只是多读一次树，不会误出手。诊断开关打开时不走这条捷径。
- **构建脚本里 `curl`、`tar` 写死 System32 路径**：从 Git Bash 启动时 PATH 会把它们换成 MSYS 版本，GNU tar 会把 `F:\...` 当远程主机。
- **JDK 取自微软 CDN 而非 GitHub**：本机对 GitHub 的大文件下载会被重置。
- **`build\keystore\` 不入库但要备份**：换签名后无法覆盖安装。

## 真机调试要点
- **对罗大锅的手机只做只读操作**（截图、读日志、`dumpsys`）。安装、点击、按键、打开页面、改设置，每一项都先征得同意，说好的范围不扩大。
- 本机日志缓冲区只有 256KB，约保留 1 分钟：必须提前挂着 `adb logcat -s HongguoAdSkip:V` 抓到文件，事后回看没用。
- 日志行：`state=… texts=N nodes=可见/总数 tries=N`；`hint=null` 的出手来自无字页面；状态只在变化时写。
- `uiautomator dump` 在红果页面必然超时，还会临时挤掉本服务，不要用。需要看界面树时请罗大锅打开应用里的「诊断日志」开关。
- 覆盖安装不会关掉无障碍开关，但服务重连后不知道当前页面，需要切出红果再切回才开始工作。
- 日志里 `state=NONE texts=1+ nodes=unread` 表示正片由两次按词查找判定、没有读界面树。这时的轮询开销约 1.5% 单核，读整棵树时是 6%。
