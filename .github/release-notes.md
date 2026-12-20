Study With Miku 非官方原生 Android 移植，支持 Android 8.0 及以上。

- 跟进上游 main 的 [12 个提交](https://github.com/shshouse/StudyWithMiku/compare/1451033...5e14821)。
- 新账号首次上传按原站协议处理。无版本号的学习资料因时长校验返回 HTTP 400 时，应用会单独补传待办和设置，并提示哪些记录仍在本机。
- 默认网络歌单遇到超时、空歌单或无效响应时，自动尝试原站备用接口。聊天歌曲封面跟随可用接口，已有缓存仍可使用。自定义接口独立使用。
- 聊天地区支持两路 IP 查询和原站最新地名表。关闭“聊天时显示地区”后停止查询，重连时待发消息也会隐藏地区。

`StudyWithMiku-Android-1.2.21-release.apk` 沿用原包名与固定证书，可覆盖升级已有正式版。附带 APK 校验值、公开证书和检查报告。

[更新记录](https://github.com/chorusfruit-233/StudyWithMiku-Android/blob/main/CHANGELOG.md) · [验证记录](https://github.com/chorusfruit-233/StudyWithMiku-Android/blob/main/android/VALIDATION.md)

Debug 和 Release 各通过 155 项单元测试，Android 15 和 17 模拟器各通过 63 项设备测试。账号写入使用模拟服务。

移植遵循 GPL-3.0。感谢原作者 [SHSHOUSE](https://github.com/shshouse/StudyWithMiku)。
