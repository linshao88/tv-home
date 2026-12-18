# 电视桌面 TV Home

Apple TV tvOS 风格的安卓电视桌面（Launcher），为 TCL Q9K（国行灵控系统）等国产电视设计。纯原生 Java、无第三方依赖，APK 约 161KB。

包名：`com.linshao.tvhome` · minSdk 21 · targetSdk 34 · 版本 1.2.1

## 效果图

主页：照片壁纸 + 大时钟 + 底部玻璃 Dock，焦点弹性放大带白边阴影

![主页](docs/img/home.jpg)

全部应用网格：壁纸虚化打底，焦点磁贴放大并显示名称

![焦点放大](docs/img/focus.jpg)

航拍屏保（4K 流式播放，底部时钟 + 地点名；画面为屏保实际播放的 Pexels 素材帧，Pexels License）

![航拍屏保](docs/img/screensaver.jpg)

## 演示

焦点移动动画 → 进入航拍屏保：

![演示](docs/demo.gif)

高清版视频：[docs/demo.mp4](docs/demo.mp4)（720p，约 7 秒）

> 效果图为按本应用界面规格用 HTML/CSS 真实渲染的示意图（`tools/mockup.html`，壁纸为 Pexels 免费照片 417074，Pexels License），非真机截图；演示 GIF/MP4 为旧版界面。真机观感以 Q9K 实测为准。

## 功能

- tvOS 风格主界面：右上角时钟/日期、底部玻璃底板 Dock 一排常用应用、往下全部应用网格（16:9 圆角磁贴）
- 应用自动读取：合并 `LEANBACK_LAUNCHER` 与 `LAUNCHER` 应用，按中文拼音排序；有 TV banner 的应用直接用 banner 图填充磁贴
- D-pad 导航：焦点弹性放大（Overshoot 缓动 230ms）+ 白色描边 + 阴影加深 + 按移动方向的轻微视差倾斜回正
- 网格滚动平滑（拦截系统跳跃滚动，改 smoothScroll）
- 开机入场：前 30 个图标依次淡入上浮
- 打开应用：从磁贴位置放大过渡（ActivityOptions scale-up）
- 长按 OK：菜单（打开 / 应用信息 / 卸载，系统应用无卸载入口）
- 应用安装/卸载后自动刷新列表；作为桌面时返回键不退出
- 性能：壁纸预渲染位图缓存，动画全部属性动画 150–250ms，弱芯片也不卡

### 图标库（1.2 重做）

给常用电视应用生成 tvOS 式 16:9 品牌磁贴：深邃多层渐变底（对角三段 + 径向高光 + 超大标志水印）+ 居中品牌标志图形（B站电视机小脸、Netflix N 形丝带、YouTube 播放键、芒果形、Emby 双色切面、Plex 人字形、VLC 路锥等，均为 Canvas 路径画的神似抽象图形）+ 克制的字标排版（中文名 + 字距拉开的英文小字）+ 顶部玻璃高光 + 底部暗角。运行时 Canvas 绘制并缓存位图，不打包图片、不描摹任何商标图文件。按包名匹配，覆盖：爱奇艺、腾讯视频、优酷、哔哩哔哩、芒果TV、Netflix、YouTube、Disney+、Emby、Plex、Kodi、当贝市场、沙发管家、Apple TV、Prime Video、Spotify、Max、Twitch、VLC、搜狐视频、PPTV、百视通、酷狗音乐、QQ音乐、网易云音乐、小米视频、文件管理、设置、应用商店、浏览器、投屏。没有匹配的应用继续用系统 banner/图标填充。

### 壁纸（1.2 新增）

按遥控器**菜单键** →「壁纸」切换，选择持久化保存：

- 内置 6 张代码生成壁纸：深空、极光、落日、山峦、星空、海浪（运行时绘制缓存，不占 APK 体积）
- 星空粒子（动态）：Canvas 星尘粒子 + 流动光晕动画，低功耗（约 30fps，失焦自动停）
- 必应每日壁纸：联网下载 UHD 大图缓存到本地，每天更新一次；没网或下载失败自动回退内置壁纸
- 动态壁纸开关：开启后停留在桌面 10 秒，航拍视频会在磁贴后播放（复用屏保视频源，带压暗层保可读性），任意键停止
- 系统动态壁纸：见下面「壁纸引擎对接」

### 壁纸引擎对接（1.2 新增）

参考 HaloTV 等桌面的壁纸引擎功能，诚实可行的对接方式：

1. 菜单键 →「壁纸引擎」：自动检测是否装了 Wallpaper Engine 安卓版（`io.wallpaperengine.weclient`），装了就一键打开它选动态壁纸并设为系统壁纸；没装会提示去官网下载
2. 回到本桌面，菜单键 →「壁纸」→ 切到「系统动态壁纸」：桌面窗口变为透明（showWallpaper 模式），背景直接透出系统当前动态壁纸，磁贴和时钟浮在上面
3. 限制：**不能内嵌 Wallpaper Engine 的壁纸库**，选壁纸必须在 Wallpaper Engine 应用里完成；国行灵控系统对动态壁纸的支持程度以真机实测为准，若系统不渲染动态壁纸，背景会是纯色，此时切回内置壁纸即可

### 航拍屏保（1.1 新增）

4K 航拍视频全屏轮播（Q9K 是 4K 面板，8K 无法解码显示，故用 4K 源），底部显示时钟和地点名，任意键退出。

- 桌面内闲置计时：默认 3 分钟无操作进入；按遥控器**菜单键**打开设置（壁纸 / 动态壁纸 / 壁纸引擎 / 航拍屏保），屏保可改 1/3/5/10 分钟、关闭或立即预览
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

图标与 banner 由 `tools/make_icons.py` 生成（需要 Pillow）；效果图由 `tools/mockup.html` 用无头 Chromium 截图生成。

## 已知限制

- debug 签名，正式分发需换自己的 release keystore
- Dock 固定为排序后第一排应用，暂不支持自定义收藏/排序/隐藏
- 尚未在真机验证；焦点滚动与默认桌面接管效果以 Q9K 实测为准
