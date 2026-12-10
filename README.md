# hongguo-ad-skip（红果广告自动跳过）

红果免费短剧剧间广告自动跳过工具：Android 无障碍服务实现，原生 Java，无 Gradle、无第三方依赖、无任何权限。

规则是白名单——只认正片、不认广告：屏幕上有正片文字就不动，有倒计时提示就等，有上滑提示或整屏无字才上滑。v0.1.4 已在 ColorOS 17 真机验证。

- 设计与证据：[docs/设计文档.md](docs/设计文档.md)
- 需求跟踪：[docs/需求状态.md](docs/需求状态.md)
- 原始需求：[storys/storys.md](storys/storys.md)

## 运行环境（已验证）

- **构建工具链**：JDK 17、Android build-tools 35、platform 36、platform-tools；`build\setup_toolchain.cmd` 一键下载便携工具链（位置可用环境变量 `ANDROID_BUILD_TOOLS` 覆盖，已装则跳过）。
- **目标系统**：ColorOS 17（OPPO）。v0.1.4 已真机验证。
- 无 Gradle、无第三方依赖、无任何 Android 权限。

## 构建与打包

```bat
build\setup_toolchain.cmd   :: 首次：下载便携工具链
build\build.cmd             :: 单测 + 编译 + 签名，产出 release\hongguo-ad-skip-v<版本>.apk

:: 真机安装与日志
adb install -r release\hongguo-ad-skip-v0.1.4.apk
adb logcat -v time -s HongguoAdSkip:V
```

- 发新版本只改 `src\AndroidManifest.xml` 的 `versionCode` 与 `versionName`，产物名随之变化。

## 发布与签名

- `release/` 下的发布包由维护者使用**自己的签名密钥**构建并发布。签名密钥由两个本地文件组成：`build/keystore/release.jks`（密钥库）与 `build/keystore/password.txt`（密钥口令），均已被 `.gitignore` 排除，不随本项目分发。
- Android 仅允许相同签名的包覆盖安装：因此**若你要修改代码自行构建安装，请生成并使用自己的签名密钥**；自构建的包与本项目发布包签名不同，无法互相覆盖安装。
- 上述两个密钥文件一旦丢失，无法以原签名继续发版（需换新密钥、卸载后重装），请自行妥善备份。

## 使用说明

（待补充）

## License

本项目基于 [GPL-3.0](LICENSE) 发布。任何人引用、修改或二次分发本项目（全部或部分）代码，新项目必须同样以 GPL-3.0 协议开源。
