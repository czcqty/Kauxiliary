# Kauxiliary

适配快对 AI 7.11.2（1880）和 7.13.0（1900），包名为 `com.kuaiduizuoye.scan`。需要提供 Modern Xposed API 102 或更高版本的 LSPosed。模块会校验快对的版本号和签名，匹配后才注册对应的过滤和启动规则。

## 安装与使用

1. 安装模块 APK，在 LSPosed 的「模块」页启用「Kauxiliary」，作用域选「快对AI」。从「快对广告过滤」升级时可直接覆盖安装，旧版的激励视频偏好会沿用。
2. 结束快对进程后重新打开，进入「我的」，点「设置」旁边的「Kauxiliary 设置」。两个入口随同一列表滚动。
3. 可分别切换开屏、激励视频、首页信息流、首页悬浮广告、「我的」横幅和悬浮广告、广告弹窗、答案详情广告，以及搜索和图片浏览广告。已实现的过滤项默认开启。「屏蔽会员推广」暂未实现，开关置灰。

开关会自动保存，下次请求或重新进入对应页面时生效。开屏开关同时控制冷启动和回到前台时的开屏广告。开启开屏过滤且已确认隐私政策后，从桌面冷启动时，模块在快对启动页完成创建后立即触发原有任务，让网络请求、首页布局预加载与开屏绘制并行。进入普通首页时，若快对已处理启动检查，模块允许配置刷新在后台完成。首次使用的隐私确认、引导和必要初始化仍由快对处理。

0.3.1 在 64 位快对 7.13.0 上增加了首页预加载。快对选定普通首页后，模块等启动窗口挂载，再用后台线程准备 Kotlin 主调度器和系统 WebView 提供程序。每个进程至多准备一次。快对仍负责在主线程创建 WebView、加载内容和绘制首页。关闭「过滤开屏广告」后重启快对，即可关闭这项优化。

过滤激励视频时，快对收到自己的关闭回调，并按原流程判断是否发放奖励。在 LSPosed 中停用模块并重启快对进程即可恢复原行为。模块日志可按 `Kauxiliary` 查找。

## 构建

使用 JDK 17 或更高版本、Android SDK 36 和 Gradle Wrapper。在 Windows 上执行以下命令。

```powershell
.\gradlew.bat :app:assembleDebug :app:lintDebug
```

生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。本机分析材料保存在 `.analysis/`，该目录由 Git 忽略。

## 冷启动复测

在仅原生支持 ARM64 的手机上，优先使用快对官方的 `arm64-v8a` 安装包。部分机型会为 `armeabi-v7a` 包按需启动 32 位兼容环境，这段时间发生在模块加载之前。可以用以下命令确认已安装版本和架构。

```powershell
adb shell dumpsys package com.kuaiduizuoye.scan | Select-String 'versionCode=|primaryCpuAbi='
```

手机解锁并保持亮屏，在已完成首次引导、启用模块和开屏过滤的状态下运行以下命令。若 ADB 未加入 PATH，使用 `-Adb` 指定 adb.exe 的路径。多台设备可通过 `-Serial` 指定序列号。

```powershell
.\tools\measure-cold-start.ps1 -Runs 5
```

每轮用 `am start -S -W` 强停并从桌面入口启动快对，仅接受系统报告的 `COLD`。脚本从系统记录的 `AliasActivityDefault` 启动计时，到 `MainActivity` 的 `Displayed` 结束，包含进程创建、启动页及首页绘制。单独的 `am start -W` 可能只等到开屏页。首页首帧不代表所有网络内容加载完毕。每轮都严格小于 3000 毫秒才通过，记录写入 `.analysis/cold-start-*.log`。

同名 CSV 将每次启动分成三段，分别是启动至模块确认快对版本和签名、确认至系统收到首页启动请求、首页启动请求至首帧。启动事件缺失、重复或顺序异常时，脚本会报错。

### 2026-12-13 真机结果

测试机为 2505APX7BC，Android 16，LSPosed 2.2.1。以下耗时均从桌面启动请求计至首页首帧。

| 快对 / 模块 | 测试 | 中位数 | 最慢 |
| --- | --- | ---: | ---: |
| 7.11.2 32 位 / 0.2.1 | 12 月 2 日的 5 次基线 | 7143 ms | 7237 ms |
| 7.13.0 ARM64 / 0.3.0 | 保留数据升级后的首次启动 | 1906 ms | 1906 ms |
| 7.13.0 ARM64 / 0.3.0 | 第一组 5 次强停重启 | 635 ms | 896 ms |
| 7.13.0 ARM64 / 0.3.0 | 第二组 5 次强停重启 | 690 ms | 807 ms |

新版 11 次均创建了新进程，中位数 658 ms。结果包含切换到原生 ARM64、快对升级及提前调度启动任务的共同影响。设备、网络和首次引导状态会影响实测结果。

### 0.3.1 与 0.3.0 同机对照

保持快对 7.13.0 ARM64、Android 16、LSPosed 2.2.1 和 ART `speed-profile` 编译模式。下表合并每个模块版本的两组实测，保留每组第一次启动。两组旧版中位数分别为 623 和 654 ms，两组新版为 622 和 625 ms。

| 模块 | 冷启动次数 | 首页请求至首帧中位数 | 完整冷启动中位数 | 最快 | 最慢 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 0.3.0 | 16 | 246 ms | 653.5 ms | 614 ms | 782 ms |
| 0.3.1 | 20 | 210 ms | 624 ms | 590 ms | 786 ms |

完整冷启动中位数缩短 29.5 ms（约 4.5%），最慢一次增加 4 ms。对照期间重新生成了快对的编译缓存，切回 `speed-profile` 后重新测试了旧版和新版。网络和设备状态仍会波动。实验中的全量编译与完整 WebView 引擎预热未显示稳定收益，均未采用。

参考资料包括 [Android 启动时间与 Displayed 指标](https://developer.android.com/topic/performance/issues/launch-time)、[WebView 启动优化](https://developer.android.com/develop/ui/views/layout/webapps/optimize-webview-startup)、[ART 编译模式](https://source.android.com/docs/core/runtime/configure)、[Android Zygote 与 ABI](https://source.android.com/docs/core/runtime/zygote)和[小米应用商店分包说明](https://dev.mi.com/xiaomihyperos/documentation/detail?pId=1245)。
