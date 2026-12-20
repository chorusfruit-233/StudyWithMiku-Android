Study With Miku 非官方原生 Android 移植，支持 Android 8.0 及以上。

- 修复聊天室反复重连，切换到原站正在使用的服务地址。年度回顾聊天统计和自定义歌单名称也使用新地址。
- 修正学习时长上传格式。累计、今日和每日学习时长按原站的整秒格式上传，手机上仍保留毫秒。
- 上传学习资料遇到 HTTP 500 时自动回读核对，确认保存后继续同步日历。无法确认时保留本机资料和失败提示，服务提供请求编号时一并显示。

升级后可直接在「社区 → 账号与同步」点击「上传本地资料」重试。若弹出资料选择框，请先核对两边的记录，选择“使用云端资料”会替换本地学习资料。

`StudyWithMiku-Android-1.2.22-release.apk` 沿用原包名与固定证书，可覆盖升级已有正式版。附带 APK 校验值、公开证书和检查报告。

[更新记录](https://github.com/chorusfruit-233/StudyWithMiku-Android/blob/main/CHANGELOG.md) · [验证记录](https://github.com/chorusfruit-233/StudyWithMiku-Android/blob/main/android/VALIDATION.md)

Debug 和 Release 各通过 163 项单元测试，Android 15 和 17 模拟器各通过 64 项设备测试。已实测原站匿名聊天连接及历史分页，账号写入使用模拟服务。

移植遵循 GPL-3.0。感谢原作者 [SHSHOUSE](https://github.com/shshouse/StudyWithMiku)。
