# Spindrift

Spindrift 是一个小型的米游信息聚合查看工具，支持查看中国区《原神》《崩坏：星穹铁道》和《绝区零》账号的实时便笺，提供米游社每日签到和原神祈愿记录统计功能。

应用主要分为 `资源总览`、`签到明细` 和 `祈愿记录` 三个页面。通过上方导航栏登录通行证账号后，即可查看已绑定的角色。已有原神祈愿记录文件的用户也可以直接导入，无需登录。

在 `资源总览` 页面，可以查看各角色的实时便笺，筛选需要显示的角色。点击通行证旁的勾选按钮，可以为单个角色或整个账号开启、关闭自动签到，也可以勾选角色进行本次手动签到。

在 `签到明细` 页面，可以查看今日签到状态、本月签到奖励，手动查询、签到或补签。主动联网刷新资源总览时，会一并检查已开启自动签到的角色。刷新签到明细仅查询状态。

在 `祈愿记录` 页面，可以通过祈愿历史链接、UIGF 文件或已获得祈愿授权的米游社账号导入原神记录，按 UID 和卡池查看出金历史、UP 占比、平均出金间隔及最长连歪记录。支持导入 UIGF v2.2 至 v4.2 的原神记录，按编号去重并补全已知物品，导出为 UIGF v4.2。

在 `设置 → 本地头像` 中，可以为通行证及角色选择内置头像，或恢复自动匹配。

## 安装与构建

Android Main 1.1.0（versionCode 21）。Main 包名为 `io.github.peterfu.hoyoreminder`，最低支持 Android 9（API 28）。在 Android 上覆盖安装要求包名和签名相同，升级包的版本码须更高。Debug 与 Preview 使用独立应用 ID。版本记录见 [CHANGELOG.md](CHANGELOG.md)。

源码构建使用 JDK 17、Android SDK API 35、Build Tools 35.0.0 和仓库自带的 Gradle Wrapper。设置 `ANDROID_HOME`，或在本地 `local.properties` 中配置 SDK 路径。运行 Web 和 Python 校验另需 Node.js 22、Python 3.12 和 Pillow 13.0.0。

```sh
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease
python tools/verify_apk_ui.py app/build/outputs/apk/release/app-release-unsigned.apk
```

在 Windows 上使用 `gradlew.bat`。具备本地环境时优先本地构建。普通 Gradle Release 与 CI 的 Main 构建输出未签名包。正式 Main 使用本机受保护的签名流程。[Main 发布工具](tools/MAIN_RELEASE.md)

Android 模块位于 `app/`，正式 Web 界面位于 `web/`，Web 测试位于 `tests/web/`。[浏览器界面预览](tools/ui-preview/README.md)

## 数据与许可

应用在本地保存账号、设置及祈愿档案，登录凭据通过 Android Keystore 保护。登录、实时便笺、签到、验证、在线祈愿同步和字典更新会访问相应服务。接口及风控规则可能随服务更新而变化。反馈问题时请使用脱敏信息。

自有代码采用 [MIT](LICENSE)。
参考项目和第三方内容见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
