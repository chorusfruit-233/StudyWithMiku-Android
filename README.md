# Study With Miku · Android

[![Release](https://img.shields.io/github/v/release/chorusfruit-233/StudyWithMiku-Android)](https://github.com/chorusfruit-233/StudyWithMiku-Android/releases/latest)
[![Android CI](https://github.com/chorusfruit-233/StudyWithMiku-Android/actions/workflows/android-offline.yml/badge.svg)](https://github.com/chorusfruit-233/StudyWithMiku-Android/actions/workflows/android-offline.yml)
[![GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE)

和 Miku 一起学习、听歌，记录每一天的专注时间。

基于 [shshouse/StudyWithMiku](https://github.com/shshouse/StudyWithMiku) 的非官方原生 Android 移植，使用 Kotlin、Jetpack Compose、Media3 和 Material 3 Expressive。保留原项目的网络播放器、推荐歌单、账号同步与聊天室，同时提供离线计时、内置音乐和本地计划。网络功能沿用原站服务。

## 功能

| 页面 | 功能 |
| --- | --- |
| 专注 | 番茄钟、倒计时、正计时、短休息与长休息、三段 Miku 场景、静态模式、沉浸全屏和完成语音 |
| 音乐 | 网易云／QQ 网络播放、Spotify 公开歌单与 B 站公开收藏夹匹配、原作 10 个推荐歌单、自定义歌单链接、封面与歌词、队列与循环、手动切歌淡出淡入／自动交叉渐变、11 首内置音乐、本地导入与收藏；“我的网络歌单”、整张网络歌单缓存与离线播放 |
| 计划与记录 | 待办、日期计划、倒数日、每日专注统计、月度热力日历和可保存的年度回顾海报 |
| 社区与账号 | MikuMod 官方网页登录、学习资料与日历云同步、在线人数、管理员状态、实时聊天与历史分页、头像、表情及歌曲／倒数日分享；引用回复、待发送消息与失败草稿 |
| 外观与系统集成 | Material 3 Expressive、深浅主题、壁纸取色、横屏侧边导航与内容分栏、分屏宽度适配、自适应与单色主题图标、通知栏／锁屏媒体控制 |

番茄钟、计划、记录、三段场景和内置音乐可离线使用。在音乐页选择歌单后点击“缓存当前歌单”，完整下载的音频可离线播放。进入“离线歌单”后只播放已完成缓存的曲目；支持进度查看、暂停／继续和确认清除全部缓存。未缓存歌曲、刷新歌单、账号与社区功能需要联网。

在 **音乐 → 添加网络歌单** 粘贴 Spotify 公开歌单链接或 B 站公开收藏夹完整链接。原站服务会按标题、歌手等信息匹配网易云曲目。Spotify 最多读取前 100 首，B 站最多读取前 300 项。匹配结果可能缺曲或版本不同。选择“同步曲目”可更新列表并复用已有匹配，选择“重新匹配”会重新查询整张列表。

默认网络歌单使用原站的两个 Meting 接口。单个接口最多等待 6 秒，失败时尝试另一个接口。手动指定的自定义接口不会自动切换。

在 **记录 → 年度回顾** 可预览最近 365 天的学习海报，保存 PNG 或通过系统分享。海报使用本机记录生成。登录后，原站接口可用时会附上本人聊天统计。

在 **设置 → 功能模块 → 音乐模块** 可完全关闭本机音乐功能：隐藏音乐入口与播放器，停止播放和缓存下载，并停用聊天歌曲卡片的播放。歌单、收藏和缓存会保留；重新开启后由你手动播放或继续下载。此开关不参与云端同步，也不影响专注计时和单独设置的完成语音。

## 后台计时

开始计时后会自动获取 CPU WakeLock，暂停或结束后释放。首次开始计时时，应用会自动打开系统的后台运行授权页面；拒绝后不会反复自动弹出，可在 **设置 → 后台运行 → 获取后台运行权限** 中重新申请。

按提示打开系统的应用信息，在 **电池 / 后台耗电管理** 中将 Study With Miku 设为 **无限制**（部分手机称“不限制”或“允许后台运行”）。这项设置需要在系统界面确认；电池优化豁免状态不等同于厂商的全部后台限制都已关闭。设置中的“打开应用系统设置”按钮可随时进入。

## 账号与同步

在 **社区 → 账号** 打开 MikuMod 官方登录页，完成认证后返回应用。登录沿用原站流程，应用不读取账号密码。

首次关联有差异的本地与云端资料时，选择“使用云端资料”“保留本地并上传”或“合并并同步”，再点击确认。合并按原作规则保留每天较大的学习值，并对待办、计划等按 ID 去重。

读取成功并保存后才关闭同步窗口；失败会保留本地资料与选择框。合并支持只在一端存在的日期及缺失计数字段，保留有效的较大值；上传失败会明确标明“学习资料”或“日历”，本地资料及待上传状态保留，可重试。已接受且没有变化的资料不会重复要求选择，云端更新与本地修改同时出现时会再次核对。切换账号时，账号与访客资料分别保存。同步范围沿用原作；本地导入音乐、收藏、播放队列与主题等 Android 扩展保存在本机。

支持新协议的账号服务会校验资料版本，并在上传发生并发修改时合并本地增量、待办和设置。新旧日期格式按同一个本地日历日对齐，今日统计与日历记录一起核对。退出登录会请求服务端注销当前凭据，失败时保留登录状态。

跨设备同步时，日历只上传发生变化的日期。首次合并取每天较大的学习记录，之后以上次同步为基准叠加新增进度。倒数日按 ID 合并，完成提示音量仅在本机保存。

累计、今日和每日学习时长按整秒上传，本机记录保留毫秒。上传学习资料遇到 HTTP 500 时，应用会回读云端核对。未能确认保存时，请保留本地资料，稍后在“社区 → 账号与同步”重试。反馈问题时可附上错误步骤和请求编号，请勿提供登录凭据。

无版本号的资料上传因学习时长校验返回 HTTP 400 时，应用会单独补传待办和设置。学习记录和日历留在本机待上传，账号页会显示结果。

聊天室消息先保存到本机，连接恢复后发送；支持确认与去重的服务器会自动重试未确认消息。聊天室按账号记住已读位置，最多显示最近 500 条消息。失败草稿可直接重试或恢复到空输入框，超过 24 小时的消息不再自动发送。

开启“聊天时显示地区”会通过 IPIP 查询粗略地区，必要时再查询 ipwho.is。地区缓存 30 分钟，无需手机定位权限。关闭后停止查询，发言、歌曲分享、倒数日分享和待发消息都不附带地区。

## 开发与构建

使用 Android Studio 打开 [android](android/) 目录，准备 JDK 17、Android SDK 37.0 和 Build Tools 37.0.0：

```bash
git clone https://github.com/chorusfruit-233/StudyWithMiku-Android.git
cd StudyWithMiku-Android/android
./gradlew assembleDebug testDebugUnitTest lintDebug
```

Debug APK 输出到 `android/app/build/outputs/apk/debug/app-debug.apk`，构建 Debug 无需正式签名密钥。

当前使用 AGP 9.4.1、Gradle 9.6.0 与 Kotlin／Compose Compiler 2.4.21，compileSdk 和 targetSdk 均为 37，最低支持 API 26。依赖版本及 Android 17 适配说明见 [构建依赖](android/DEPENDENCIES.md)。

正式发行见 [Release 构建与发布指南](android/RELEASING.md)。`Android app` 工作流负责 Debug 构建和 Android 模拟器回归；`Android signed release` 负责固定签名的 Release 构建。两项检查通过后，`Publish verified release` 可将已验证的产物公开发布。历史 Debug 草稿仍仅供有仓库写入权限的维护者查看。

1.2.23 跟进上游 `482e84b`，新增跨平台歌单匹配、日历增量同步和聊天未读定位。详见 [上游适配记录](android/UPSTREAM.md) 和 [验证记录](android/VALIDATION.md)。

安装包体积主要来自 11 首音乐（约 65 MB）与 3 段视频（约 44 MB）。当前尚未启用 R8 代码裁剪及资源裁剪，音视频沿用原始编码。

## 文档与反馈

- [工程说明与原作功能映射](android/README.md)
- [签名、构建与发布流程](android/RELEASING.md)
- [更新记录](CHANGELOG.md)
- [测试结果与验证范围](android/VALIDATION.md)
- [提交问题或建议](https://github.com/chorusfruit-233/StudyWithMiku-Android/issues)

报告问题时，请说明应用版本、手机与 Android 版本、复现步骤，以及预期和实际结果。

## 致谢与许可

原项目由 **SHSHOUSE** 创作：[StudyWithMiku](https://github.com/shshouse/StudyWithMiku)。Android 移植保留原作署名，遵循 [GNU GPL v3](LICENSE)。

场景、音乐、完成语音、贴图、表情与推荐歌单沿用原项目。音乐来源包括和未来一起喝茶、Alice In Cradle 与 Snail’s House；资源与角色权利归各自权利人。依赖与资源说明见 [工程文档](android/README.md#资源与许可)。
