# 电视桌面 TV Home

Apple TV tvOS 风格的安卓电视桌面（Launcher），为 TCL Q9K（国行灵控系统）等国产电视设计。纯原生 Java、无第三方依赖，APK 约 149KB。

包名：`com.linshao.tvhome` · minSdk 21 · targetSdk 34 · 版本 1.1

## 效果图

主页：玻璃 Dock + 全部应用网格，焦点弹性放大带白边阴影

![主页](docs/img/home.jpg)

焦点放大特写

![焦点放大](docs/img/focus.jpg)

航拍屏保（4K 流式播放，底部时钟 + 地点名；画面为屏保实际播放的 Pexels 素材帧，Pexels License）

![航拍屏保](docs/img/screensaver.jpg)

## 演示

焦点移动动画 → 进入航拍屏保：

![演示](docs/demo.gif)

高清版视频：[docs/demo.mp4](docs/demo.mp4)（720p，约 7 秒）

> 效果图与演示为按本应用界面规格绘制的示意图（品牌磁贴颜色与壁纸渐变取自源码），非真机截图；真机观感以 Q9K 实测为准。

## 功能

- tvOS 风格主界面：深色渐变光晕壁纸、右上角时钟/日期、底部玻璃底板 Dock 一排常用应用、往下全部应用网格（16:9 圆角磁贴）
- 应用自动读取：合并 `LEANBACK_LAUNCHER` 与 `LAUNCHER` 应用，按中文拼音排序；有 TV banner 的应用直接用 banner 图填充磁贴
- D-pad 导航：焦点弹性放大（Overshoot 缓动 230ms）+ 白色描边 + 阴影加深 + 按移动方向的轻微视差倾斜回正
- 网格滚动平滑（拦截系统跳跃滚动，改 smoothScroll）
- 开机入场：前 30 个图标依次淡入上浮
- 打开应用：从磁贴位置放大过渡（ActivityOptions scale-up）
- 长按 OK：菜单（打开 / 应用信息 / 卸载，系统应用无卸载入口）
- 应用安装/卸载后自动刷新列表；作为桌面时返回键不退出
- 性能：壁纸预渲染位图缓存，动画全部属性动画 150–250ms，弱芯片也不卡

### 图标库（1.1 新增）

给常用电视应用生成 16:9 品牌磁贴图：品牌色渐变 + 应用名大字 + 简单几何图形，运行时 Canvas 绘制并缓存位图，不打包图片、不使用任何第三方版权图标素材。按包名匹配，覆盖：爱奇艺、腾讯视频、优酷、哔哩哔哩、芒果TV、Netflix、YouTube、Disney+、Emby、Plex、Kodi、当贝市场、沙发管家、Apple TV、Prime Video、Spotify、Max、Twitch、VLC、搜狐视频、PPTV、百视通、酷狗音乐、QQ音乐、网易云音乐、小米视频、文件管理、设置、应用商店、浏览器、投屏。没有匹配的应用继续用系统 banner/图标填充。

### 航拍屏保（1.1 新增）

4K 航拍视频全屏轮播（Q9K 是 4K 面板，8K 无法解码显示，故用 4K 源），底部显示时钟和地点名，任意键退出。

- 桌面内闲置计时：默认 3 分钟无操作进入；按遥控器**菜单键**打开屏保设置，可改 1/3/5/10 分钟、关闭或立即预览
- 系统屏保服务：电视设置 → 屏保里可选「航拍屏保」（DreamService），系统闲置自动进入
- 视频流式播放，不打包进 APK；网络不可用或全部源失败时回退壁纸 + 大时钟，不黑屏
- 素材来源：[Pexels](https://www.pexels.com) 免费视频（Pexels License，可免费使用），5 段 H.264 3840×2160 直链：热带海岸（2169880）、达吉斯坦群山（9676322）、椰林（10017698）、碧海沙滩（3546903）、海浪（9806390），2026-12-18 逐个验证可达
- 注意：4K 流码率较高，网络慢时可能缓冲；Pexels CDN 在部分网络下速度不稳定，播不出来会自动切下一段或回退时钟屏保

## 安装

### TCL Q9K 打开 ADB

1. 设置 → 系统 → 关于本机 → 本机信息
2. 在该页依次按遥控器上、下、左、右各一次
3. 打开出现的「商场模式」，它下面会露出 ADB 开关，打开
4. 电脑与电视连同一网络，执行：

```bash
adb connect <电视IP>:5555
adb install -r tvhome.apk
```

电视弹窗选「允许 / 一律允许」。用完建议把商场模式关回去。

### 设为默认桌面

装好后按主页键，系统若弹窗问用哪个桌面，选「电视桌面」→「始终」。

国行灵控系统通常不弹窗、直接回原桌面，这时可用 ADB 指定：

```bash
adb shell cmd package set-home-activity com.linshao.tvhome/.MainActivity
```

注意：**不要禁用/冻结灵控桌面本体**，没设好替代桌面就冻它会开机没有界面。想还原时把默认桌面切回原桌面即可，本应用不改系统文件。

## 构建

手工构建，不依赖 Gradle。需要 JDK 17 和 Android SDK（build-tools 34、platform android-34）：

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_SDK_ROOT=/path/to/android-sdk
./build.sh
# 产物：build/tvhome-debug.apk（debug 签名，keystore 固定在仓库外层 ../debug.keystore，保证签名一致可覆盖升级）
```

图标与 banner 由 `tools/make_icons.py` 生成（需要 Pillow）。

## 已知限制

- debug 签名，正式分发需换自己的 release keystore
- Dock 固定为排序后第一排应用，暂不支持自定义收藏/排序/隐藏
- 尚未在真机验证；焦点滚动与默认桌面接管效果以 Q9K 实测为准
