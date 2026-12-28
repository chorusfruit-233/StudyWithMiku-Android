Study With Miku 非官方原生 Android 移植，支持 Android 8.0 及以上。

- 支持导入 Spotify 公开歌单和 B 站公开收藏夹，自动匹配网易云曲目。可同步曲目、重新匹配或取消导入。
- 日历按日期增量同步，合并跨设备学习进度和倒数日，保护首次合并时的云端设置。完成提示音量仅在本机保存。
- 聊天室记住已读位置，重新进入时补查未读消息。失败草稿可直接重试，沿用原消息 ID。
- 更新地区名称、一言和原站更新记录。连续播放失败时自动暂停。

在「音乐 → 添加网络歌单」粘贴公开链接。Spotify 最多读取前 100 首，B 站最多读取前 300 项。播放来源为网易云，匹配结果可能缺曲或版本不同。

**服务状态**　发布前 Spotify 公开歌单读取和匹配成功。原站 B 站收藏夹接口返回 `HTTP 502 / bili_http_412`，目前可能无法导入。已有歌单和离线缓存可继续使用。

`StudyWithMiku-Android-1.2.23-release.apk` 沿用原包名与固定证书，可覆盖升级已有正式版。附带 APK 校验值、公开证书和检查报告。

[更新记录](https://github.com/chorusfruit-233/StudyWithMiku-Android/blob/main/CHANGELOG.md) · [验证记录](https://github.com/chorusfruit-233/StudyWithMiku-Android/blob/main/android/VALIDATION.md)

Debug 和 Release 各通过 177 项单元测试，Android 15 和 17 模拟器各通过 66 项设备测试。账号写入使用模拟服务。

移植遵循 GPL-3.0。感谢原作者 [SHSHOUSE](https://github.com/shshouse/StudyWithMiku)。
