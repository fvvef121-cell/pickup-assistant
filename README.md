# 取件助手

一款在 Android 手机上离线整理快递取件码的应用。到驿站时按地点查看待取件，点一下复制取件码，拿齐后批量标记已取。遇到一条短信有多个码，应用会留给你核对。

## 两种使用方式

| 我想做什么 | 从这里开始 |
| --- | --- |
| **直接安装** | [下载取件助手 1.0.0 APK](https://github.com/fvvef121-cell/pickup-assistant/releases/download/v1.0.0/pickup-assistant-1.0.0.apk)，在 Android 8.0 及以上的手机上打开安装。[查看版本说明与校验值](https://github.com/fvvef121-cell/pickup-assistant/releases/tag/v1.0.0) |
| **让自己的 Agent 开发** | [复制完整提示词](PROMPT.md)，交给自己的编程 Agent 在空目录从零实现。无需下载本项目或提供真实短信。 |

[查看数据怎么处理](PRIVACY.md) · [核对应用权限](app/src/main/AndroidManifest.xml) · [从源码构建](#自行构建)

## 先不用短信权限试一遍

1. 打开「粘贴解析」，选择内置「到件」，点「本地解析」。应看到取件码 **A8-1-007**、地点「松林校区东侧自助区」和尾号 **00072**。
2. 点「保存包裹」。回到首页即可复制、搜索或标记已取。再粘贴同一条，短时间内不会重复新增。进「已领取」可以撤销。
3. 试试「多码」和「验证码」。前者需要你核对，后者会跳过。也可以直接点「手动添加」。

这些操作在飞行模式下也能用。**自动添加默认关闭，通知使用权可以一直关着。**

## 选一种适合你的录入方式

| 想做什么 | 怎么做 | 需要什么 |
| --- | --- | --- |
| 偶尔记一个码 | 手动添加、粘贴解析 | 无需短信权限 |
| 找回以前的快递 | 扫描短信 → 选 1、7 或 30 天 → 开始扫描 | 读取短信 |
| 新短信到了就添加 | 设置 → 自动添加取件码 | 接收新短信 |
| 回到应用时检查漏件 | 开启自动添加并选择检查天数 | 读取短信 |
| 看不懂某种固定格式 | 短信模板 → 新建模板 → 标注字段 → 试跑 → 确认保存 | 手动粘贴无需权限，从历史选取需读取权限 |
| 过滤外卖取餐提醒 | 短信模板 → 管理屏蔽模板 | 管理规则无需权限，重扫历史需读取权限 |

读取和接收权限覆盖的内容可能包括验证码、私人消息等非快递短信。应用在本机做分类，未声明联网权限。数据库保存取件码、地址等结构化信息和来源摘要，没有独立的数据库加密层。通知使用权仅供设置中的获取测试。授权前建议先看 [隐私说明和源码索引](PRIVACY.md)。

## 自行构建

版本 1.0.0，应用 ID 为 `local.pickup.assistant`。最低 API 26，编译与目标 API 37。使用 JDK 17、Android SDK Platform 37.0、Build Tools 36.0.0 和仓库中的 Gradle Wrapper。请在开发电脑上设置 `JAVA_HOME` 和 `ANDROID_HOME`，首次构建和运行测试可能需要下载依赖。

在项目根目录执行以下命令。Windows PowerShell 用 `.\gradlew.bat` 替换 `./gradlew`。

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

- 试用包在 `app/build/outputs/apk/debug/app-debug.apk`，使用本机调试签名。
- 未签名正式包在 `app/build/outputs/apk/release/app-release-unsigned.apk`。长期使用请在 Android Studio 为 Release 生成自己的签名 APK，妥善备份密钥。作者签名的安装包可在 [Releases](https://github.com/fvvef121-cell/pickup-assistant/releases) 下载。
- 同一应用 ID、不同签名可能无法覆盖安装。已有重要记录时请勿为解决冲突而卸载或清空数据。
- 测试只用 [模拟数据](fixtures) 和程序生成的输入。已有离线 Gradle 缓存时，可额外传入 `--offline -ProbolectricDir=/path/to/jars`，目录内需有 `android-all-instrumented-9-robolectric-4913185-2-i7.jar`。常规联网构建无需这个参数。

### 核对构建结果

Windows PowerShell 7 下，先完成上面的构建，再运行以下命令。可用 `-Sdk` 指定 SDK 目录。

```powershell
.\verify.ps1
.\verify.ps1 -Release
```

脚本检查本地 APK 和合并清单的权限、广播接收器、通知服务、备份排除、规则资源和测试样本，输出 SHA-256。第一条还会检查调试签名。第二条检查本地未签名 Release 包。

预期仅有 `READ_SMS`、`RECEIVE_SMS` 及应用自己的 `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`。也可以用 SDK 中的 `aapt2 dump badging <APK路径>` 独立查看权限。

## 验证范围与已知限制

- 公开版在 Windows 上使用离线依赖完成 Debug 和未签名 Release 构建，72 项 JVM 测试通过，Release Lint 未报告问题。源码见 [测试目录](app/src/test/java/local/pickup/assistant)。
- [万条模拟收件箱测试](app/src/test/java/local/pickup/assistant/storage/LoadTest.kt) 覆盖 500 条待领取、500 条待确认、500 条屏蔽和 8500 条跳过。中途撤权再重扫，重开数据库后仍为 1000 条记录。
- 解析依赖规则。比如地点末尾的「领取区」可能被截断，地点可手动改正。48 小时内的跨消息去重也可能误判。换码、多码及旧短信的领取状态请自行核对。
- 真机锁屏、重启后接收、厂商后台限制、不同字号和耗电仍需实测。返回应用会触发补扫，回到首页才看到包裹不能单独证明后台收件成功。部分手机无法确认通知测试来源，跳过即可。

## 参与开发

- [内置规则](app/src/main/res/raw/pickup_rules.json) 和 [解析模块](app/src/main/java/local/pickup/assistant/parsing) 负责分类、字段提取和模板冲突判断。
- [存储模块](app/src/main/java/local/pickup/assistant/storage) 负责 Room、去重、原文回查与增量扫描。[数据库结构](app/schemas) 保留版本 1 至 4。
- 反馈识别问题时，请编一条同格式的虚构消息，写明预期与实际结果。请勿提交真实短信、地址、取件码、截图、数据库、密钥或完整日志。

项目代码采用 [MIT 许可](LICENSE)。Gradle Wrapper 及第三方依赖保留各自许可，参见 Gradle 发行版的 [LICENSE](gradle/licenses/LICENSE) 和 [NOTICE](gradle/licenses/NOTICE)。
