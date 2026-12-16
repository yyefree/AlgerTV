# Alger TV

![license](https://img.shields.io/badge/license-MIT-green)
![platform](https://img.shields.io/badge/platform-Android%20TV-3DDC84)
![minSdk](https://img.shields.io/badge/minSdk-23%20(Android%206.0)-blue)
![version](https://img.shields.io/badge/version-2.30.4-orange)
![kotlin](https://img.shields.io/badge/Kotlin-2.1%20%2B%20Compose-7F52FF)

一个给**电视盒子**用的网易云音乐客户端。界面取材于 [AlgerMusicPlayer](https://github.com/algerkong/AlgerMusicPlayer) 的信息结构与交互习惯，但**没有套 WebView 壳**：播放内核、界面、遥控器焦点全部用 Kotlin + Jetpack Compose + Media3 ExoPlayer 原生重写，专为国产老盒子（Android 9 及以下、armv7、1080p 或 720p）适配。

内置免配置音源，装完就能搜歌听歌，不需要自己搭服务。

## 截图

| 首页（16 个榜单） | 搜索页（含榜单区） |
|---|---|
| ![home](docs/screenshots/home.png) | ![search](docs/screenshots/search.png) |

| 播放页（频谱 + 歌词 + 十键控制条） | 歌单详情 |
|---|---|
| ![player](docs/screenshots/player.png) | ![playlist](docs/screenshots/playlist.png) |

| 发现：Audius | 发现：ccMixter | 发现：网络电台 |
|---|---|---|
| ![open](docs/screenshots/open-audius-2.12.0.png) | ![ccmixter](docs/screenshots/open-ccmixter-2.12.0.png) | ![radio](docs/screenshots/open-radio-2.12.0.png) |

| 本地音乐 | 下载 | 设置 |
|---|---|---|
| ![local](docs/screenshots/local.png) | ![downloads](docs/screenshots/downloads.png) | ![settings](docs/screenshots/settings.png) |

## 特性

| 模块 | 内容 |
|---|---|
| 推荐首页 | 内置 16 个榜单（飙升 / 热歌 / 新歌 / 原创 / 华语金曲 / 中文说唱 / 国风 / 韩语 / 日本 Oricon / 欧美热歌 / 美国 Billboard / UK / 电音 / 国电 / 古典 / ACG），卡片横向滚动 |
| 搜索 | 歌曲 / 歌单 / MV 三类结果；**虚拟键盘**（单焦点 + 4×10 矩阵，遥控器不打字也能搜）+ 热门搜索词 + 榜单快捷入口 |
| 播放页 | 封面、滚动歌词（含翻译对轴、当前行高亮居中）、通栏**实时频谱**（FFT 48 柱逐柱分色）、进度条铺满、十键控制条（模式 + 播放控制），支持边播边下载 |
| 播放模式 | 顺序 / 循环 / 随机，选择持久化，随机换歌避开当前曲 |
| 歌单详情 | 封面、曲目数、播放量，一键播放全部或单曲 |
| 本地音乐 | MediaStore 扫描（盒内存储 / U 盘 / 移动硬盘），同目录同名 `.lrc` 自动挂歌词；1 分钟以内的语音录音片段自动隐藏 |
| 下载 | 下载到应用私有目录，已下载列表可播放、可删除 |
| MV | 搜索结果里的 MV 直接播放（需自建音源） |
| 语音点播 | 广播 / Activity 拉起即点歌、点 MV、控播放；小智识别完直接放。2.30.0 起自带离线识别，小智在前台时自动让位 |
| 发现 | 国外免费音源：**Audius**（去中心化独立音乐库，trending/搜索）、**ccMixter**（CC 授权混音器乐）、**网络电台**（Radio Browser 全球公开流，点开即播）；免注册免 key，直链直接进播放器 |
| 设置 | 音源模式切换、自建 API 地址、连接测试、版本信息 |

**遥控器交互**：方向键移动焦点，确认键点选，返回键逐层退出；遥控器媒体键（播放 / 暂停 / 上一首 / 下一首）直接接管播放。所有页面都有明确的初始焦点与越界保护，焦点不会跑到被浮层遮住的导航栏上。

## 安装

从 [Releases](https://github.com/yyefree/AlgerTV/releases) 下载 `AlgerTV-<版本>-debug.apk`，U 盘拷进盒子安装，或走 ADB：

```bash
adb connect <盒子IP>:5555
adb install -r -g AlgerTV-2.1.0-debug.apk
```

`-g` 会把运行时权限一并授予（频谱需要 `RECORD_AUDIO`，仅用于读取音频输出波形，不录音、不上传）。

## 从源码构建

需要 JDK 17 与 Android SDK（compileSdk 35）。

```bash
git clone https://github.com/yyefree/AlgerTV.git
cd AlgerTV
./gradlew assembleDebug          # Windows: gradlew.bat assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk
```

首次构建需要在 `local.properties` 里写 `sdk.dir=<Android SDK 路径>`。`settings.gradle.kts` 已把依赖源指向阿里云镜像 + 官方源，国内外网络都能拉。

## 音源说明

| 模式 | 说明 | 覆盖 |
|---|---|---|
| 直连音源（默认，搜索优先走） | App 内置四家直连源，请求直发上游、不经过任何中转：**酷我**（搜索 + 320/128 取流 + 歌词）、**5sing**（原创/翻唱）、**Jamendo**、**Audius** | 搜歌、取流、歌词（酷我）、封面 |
| 内置音源（聚合） | 内置公开网易云节点（GD Studio），开箱即用 | 16 个榜单、歌单全量曲目、取流（320→192→128 三级降级）、歌词、封面 |
| 自建服务 | 自己跑 [NeteaseCloudMusicApi](https://github.com/Binaryify/NeteaseCloudMusicApi)，在设置里填 `http://<IP>:30488` | 上面全部 + 每日推荐、搜歌单、MV、音源解析插件 |

**搜索优先级**：四家直连源并行（单源 9 秒上限）→ 直连全空才回聚合接口。榜单、歌单固定走聚合接口。

**取流顺序**：直连源的歌直接向对应平台取流；其余先走聚合接口，聚合失败（429/521/超时）时用「歌名 + 歌手」回直连源兜底，所以聚合接口挂掉也不至于完全点不出歌。

**踩过的源（实测不可用，勿再试）**：网易云未登录取流恒 `code=-110`、外链 302 到 `/404`；酷狗 `getSongInfo.php` 返回空 `url`；QQ 音乐未登录 vkey 为 null；FMA 接口 404。

内置音源拿不到播放地址时会自动回退去自建服务再试一次；部分曲目因版权或需登录仍会失败，属上游曲库限制。

## 技术栈

- Kotlin 2.1.0 / Jetpack Compose（BOM 2024.12.01），无 XML 布局
- Media3 ExoPlayer 1.5.1（音频 + 视频），`Visualizer` 取 FFT 做频谱
- OkHttp 4.12.0 + kotlinx-serialization 1.7.3
- Coil 2.7.0（封面）
- AGP 8.7.3 / Gradle 8.14.3 / compileSdk 35 / targetSdk 34 / minSdk 23

## 项目结构

```
app/src/main/java/com/efree/algertv/
├── MainActivity.kt          # 入口、全局焦点信号、媒体键接管、运行时权限
├── data/
│   ├── Api.kt               # 音源门面：内置 / 自建双路径
│   ├── BuiltinSource.kt     # 内置音源（榜单 id、取流降级、超时重试）
│   ├── Downloads.kt         # 下载与已下载清单
│   ├── LocalMusic.kt        # MediaStore 本地扫描
│   ├── Models.kt            # 数据模型
│   └── Settings.kt          # SharedPreferences 配置
├── voice/
│   ├── VoiceAssistant.kt     # 浮层展示与指令分发
│   ├── VoiceCommands.kt     # 点播入口：关键词清洗、选曲打分、取流重试
│   ├── MusicBridge.kt       # 本地冒充 xz-music 服务，接小智的点歌请求
│   └── BridgeService.kt     # 前台常驻服务 + 开机自启，保证桥一直在
├── player/
│   ├── PlayerEngine.kt      # 播放队列、播放模式、进度 ticker、audioSessionId 兜底
│   └── Lrc.kt               # LRC 解析（含翻译对轴）
└── ui/
    ├── App.kt               # 导航骨架、迷你播放条、播放页浮层
    ├── HomeScreen.kt        # 首页与榜单
    ├── SearchScreen.kt      # 搜索、虚拟键盘、榜单区
    ├── PlaylistScreen.kt    # 歌单详情
    ├── PlayerScreen.kt      # 播放页（频谱 / 歌词 / 十键控制条）
    ├── Spectrum.kt          # Visualizer FFT 频谱
    ├── LocalScreen.kt / DownloadsScreen.kt / SettingsScreen.kt
    ├── Components.kt        # FocusTile / ActionButton / SongRow / VirtualKeyboard …
    └── Theme.kt / Format.kt
```

## 语音 / 外部点播

**2.30.0 起恢复本地离线识别，并和小智按前后台分时让位。** 链路仍是「按住话筒键 → UDP 127.0.0.1:50860 收 16 kHz PCM → sherpa-onnx 流式中文模型（14 M int8 + 282 条热词）」，全程在盒子本机跑、不联网。为了不和同一个遥控器的语音键打架，端口按状态取舍：

| 状态 | 行为 |
|---|---|
| 小智在前台 | 不绑 50860，语音流整段让给小智，等它退下去再接管 |
| 小智在后台 / 未运行 / 看不到进程表 | 常驻监听，按下语音键即可收，不留空窗 |

外部入口仍是三条，小智的在线识别也照旧可用：

| 入口 | 用途 |
|---|---|
| HTTP `127.0.0.1:4533`（冒充 xz-music） | 小智识别完直接 GET `/search?q=…`，说完就放 |
| 广播 `com.efree.algertv.action.VOICE_PLAY --es kw "周杰伦 晴天"` | Tasker / 自动化 / 第三方语音：浮层显示文字并点播 |
| 广播 `com.efree.algertv.action.VOICE_TEXT --es text "…"` | 只显示文字，不动播放，调试用 |

歌名会自动清洗（「播放周杰伦的晴天」→ 搜「周杰伦 晴天」），命中后自动跳到播放页；`--es cmd pause|play|next|prev|stop` 走 `VOICE_CMD` 控制播放。

> 前提：`com.android.cmremote` 与 `xirisvc` 必须在跑（它们负责把蓝牙麦克风音频解出来），小智 App 本身可以停用。

除此之外，App 对外还开了两个入口，第三方语音助手（天猫/小米自动化、Tasker）不用改造成本就能点歌：一条广播或一条 `startActivity` 即可让它「张嘴就唱」，歌名会自动清洗（「播放周杰伦的晴天」→ 搜「周杰伦 晴天」），命中后自动跳到播放页。

```bash
# 点歌（应用在前台时用广播最省事）
adb shell am broadcast -a com.efree.algertv.action.VOICE_PLAY --es kw '周杰伦 晴天' --es kind song

# 点 MV（需要自建音源；内置音源没有 MV 接口）
adb shell am start -n com.efree.algertv/.MainActivity \
  -a com.efree.algertv.action.VOICE_PLAY --es kw '孤勇者' --es kind mv

# 播放控制
adb shell am broadcast -a com.efree.algertv.action.VOICE_CMD --es cmd next   # play/pause/toggle/next/prev/stop
```

| 参数 | 作用 |
|---|---|
| `kw` | 关键词，歌名或「歌手 歌名」都行 |
| `kind` | `song`（默认）/ `mv`；说「放个 MV」「视频」也会走 MV 分支 |
| `cmd` | 仅 `VOICE_CMD` 用：`play` `pause` `toggle` `next` `prev` `stop` |

选曲不是简单取第一条：先按歌名相似度分组，组内再按原唱优先排序（钢琴版 / 伴奏 / 翻唱 / DJ 版降权），某一条取流失败会自动换下一条同名候选，避免语音点了半天放出一首钢琴曲。

### 夏杰语音桥（2.3.0 引入，2.5.0 已移除）

2.3.0 曾按夏杰语音（`com.peasun.aispeech`）的开放接口把自己注册成「语音能力方」，监听 `com.peasun.aispeech.action.query` 收识别文本。实测这台盒子上夏杰**只是个空壳**（`aimic.AIMicService` 与讯飞 `com.iflytek.xiri` 都没装，语音交互服务为空），永远不会推来任何文本；2.5.0 已把夏杰从盒子上卸载，对应的 `PeasunBridge` 及其动态接收器一并删掉，语音走下面的小智链路。历史实现留在 `docs/CHANGELOG.md` 的 2.3.0 一节。

### 真正能用的那条路：借小智的语音链路（2.4.0 起）

实测这台盒子（Amlogic gxl / Android 9）：

- 遥控器语音键 → `/dev/hidraw0` → audio HAL 解成 16k PCM → **小智盒子**（`com.efree.xiaozhibox`）→ `api.tenclass.net` 云端识别；
- 预装夏杰语音在本机没有 ASR 能力（2.5.0 起已卸载），指望它广播识别文本行不通。

于是改成接管小智的「曲库」。小智识别出「播放 XX」后，会把关键词 GET 给它配置里的音乐服务（默认 `http://192.168.9.9:4533`，fnOS 上的 xz-music）。AlgerTV 在本机 `127.0.0.1:4533` 上冒充这个服务：

| 小智请求 | AlgerTV 的回应 |
|---|---|
| `/search?n=5&q=歌名` | 用 `q` 让 AlgerTV 自己的引擎点播（音源、歌词、频谱全都在），HTTP 回一个占位曲目让小智走「已找到」分支 |
| `/stream?id=` | 404，小智的 MediaPlayer 直接失败退出，不会出声也不会抢音频焦点 |
| `/random` | 空数组 |

配合改一条小智配置（不改它一行代码，root 直接改 prefs）：

```bash
adb shell "am force-stop com.efree.xiaozhibox"
adb shell "cp /data/data/com.efree.xiaozhibox/shared_prefs/xz.xml /data/local/tmp/xz.xml.bak"   # 先备份
# 在 xz.xml 的 </map> 前加一行：
#   <string name="music_url">http://127.0.0.1:4533</string>
adb shell "am start -n com.efree.xiaozhibox/.MainActivity"
```

`BridgeService` 是常驻前台服务并注册了 `BOOT_COMPLETED`，所以**重启盒子后语音点歌依旧有效**（实测重启后 `dumpsys activity services` 里仍是 `isForeground=true`，说「放首海阔天空」直接播出 Beyond 原版）。

想还原：把小智的 `music_url` 改回 `http://192.168.9.9:4533`（备份在 `/data/local/tmp/xz.xml.bak`）。

## 版本历史

| 版本 | 内容 |
|---|---|
| 2.30.4 | **第三轮审查（UI 层）**：内置「测试连接」原来恒真（ping 打一首从没搜过的歌，返回 null 也算成功），改为真发一次搜索请求；频谱接上会话后仍显示「不可用（已接入会话 N）」，改为直接 ok；下载完成只报文件名；下载进度按整数百分比节流；同一首重复点下载加互斥；侧栏 7 个键接成竖向焦点链，底部迷你条按左键能回侧栏 |
| 2.30.3 | **第二轮审查（数据层）**：音源请求从阻塞 execute() 改为可取消的 enqueue，超时真的能掐断 socket（原来超时后线程还占着到 readTimeout）；idSource / audiusIds / urlCache 三张只增不删的内存表加水位线，长期运行不再持续涨；播放量格式化固定 Locale.CHINA；UA 改为读 BuildConfig 真实版本号 |
| 2.30.2 | **代码审查修复**：dumpCapture 清理逻辑反了（一直删最新的 5 个、旧的全留）改为只留最近 5 条并挪到独立线程；socket/decoder 补 @Volatile；nsureModel 校验三个 onnx；模型加载失败可重试；ctx.mainLooper（API 28+）改为 Looper.getMainLooper()，符合 minSdk 23；PlayerEngine 的 pause/seek 加主线程投递；MusicBridge 404 状态行修正 |
| 2.30.1 | **让位判定真机跑通**：换成进程 importance 判定（前台 100 / 后台 125），状态变化才打日志；去掉「后台空闲 3 秒释放端口」，改为小智不在前台就常驻监听，避免每 3.6 秒出现 600 ms 收包空窗 |
| 2.30.0 | **恢复本地离线识别 + 与小智分时让位**：LocalVoice 重新接回语音管线（14 M 中文模型 + 282 条热词），小智在前台时不占 50860、在后台时空闲 3 秒释放端口、不在时常驻监听；真机验证识别到点播全链路正常 |
| 2.29.0 | **播放器剥离离线语音识别**：删掉 LocalVoice、 sherpa-onnx 中文模型与 so 库、录音权限，识别能力整体取消、不再单做独立语音助手 App；播放器只保留 HTTP 4533 / VOICE_PLAY / VOICE_TEXT 三个外部入口，APK 94 MB → 13.6 MB |
| 2.28.2 | 离线识别准确率专项：加 282 条热词表（22 条指令 + 84 位歌手 + 176 首歌名）、解码换 modified_beam_search、解码前加滑动峰值自动增益、每句话 PCM 落盘供诊断；干净语音 CER 20.1%→5.5%，加噪 24.4%→9.1%，小音量 63%→14.6% |
| 2.28.0 | 离线语音识别独立成「语音助手」：`LocalVoice`（识别）→ `VoiceAssistant`（会话/展示/分发）→ `VoiceCommands`（执行）三层解耦，说话时半透明浮层实时显示识别文字，说完 2.6 秒自动收起；小智的文本也走同一块浮层 |
| 2.27.0 | 一轮代码审查：直连搜索结果按源轮转（Audius 不再被挤掉）、直链缓存加 30 分钟 TTL 并支持失效、Audius 重启后自动找回 base58 id、取流各段各带预算（兜底不再被 45s 的聚合超时吃掉）、修掉语音取词把「后来」削成「后」的单字误删、歌词空行过滤、下载覆盖改为可回滚 |
| 2.26.0 | 梦幻曲线改成纯装饰动画（10 fps，不再读音频电平，也不再占 Visualizer），播放页每秒重绘从约 37 帧降到约 20 帧；顺带把频谱采样降到 10 Hz、修掉「LRC 全空行」时摆满一屏「♪」占位的问题 |
| 2.25.0 | 没歌词的歌不再干瞪眼「暂无歌词」：右侧改放梦幻可视化——四条彩色波线 + 闪烁星点 + 中心光晕，振幅与亮度实时跟着这首歌的低/中/高频能量走；频谱与曲线共用同一个 Visualizer（系统只让挂一个） |
| 2.24.0 | 音源不再只吊在一棵树上（→ [RuiC-MusicDock](https://github.com/HRuiCcc/RuiC-MusicDock) 的实现思路）：新增酷我 / 5sing / Jamendo / Audius 四家**直连源**，搜索四源并行、直连优先，聚合接口 429/521/超时也能取流；酷我顺带补上歌词；过滤酷我 10 秒试听片与 5sing 伴奏 |
| 2.23.0 | 不用小智了：App 自己绑 `UDP 50860` 收遥控器语音流，sherpa-onnx 流式 Zipformer 离线识别（松手到出字约 0.76 秒，上一版 Vosk 要 5.66 秒），结果直接进语音点播管线；小智已停用，APK 93.9 MB |
| 2.21.0 | 命中音源 429 就整体冷却 45 秒，不再每首歌重试 3 次、一次语音点播连打几十个请求把限流窗口越拖越长；语音点播遇限流立刻收手并提示「音源限流，请 N 秒后再点」，播放页错误也区分限流与无版权 |
| 2.20.0 | 接入系统媒体会话：歌名 / 歌手 / 封面进 MediaMetadata，屏保与系统媒体面板终于能看到「正在播什么」，媒体键有会话可挂；取流读超时 20→8 秒、整体 22→12 秒，超时不再重试、一个码率失败即换源，切歌不再空转 40 秒「解析中」 |
| 2.19.0 | 首屏焦点落到真实存在的卡片（内置模式没有推荐位时落榜单第一项，不再指向空气）；首页/歌单页/播放页的重复 requestFocus 改为焦点落下即停，不再把用户刚挪走的焦点拽回；播放页「⬇ 下载」按钮常驻，切歌不再让底部按钮行宽度跳动
| 2.18.0 | 直链缓存满 600 条时改为淘汰最旧的四分之一（不再整体清空，保住刚取到的有效直链）；国外免费音源（发现页）4xx 不再盲目重试，5xx/429/网络异常才退避重试
| 2.17.0 | 歌词栏可用遥控器 ↑↓ 手动翻词（翻动后 8 秒内不自动跟随，翻到头按 ↓ 回到底部按钮行）；下载改为写 .part 后改名，失败不再误删此前同名成功文件；MV 浮层收起时解绑 PlayerView
| 2.16.0 | 搜索改为可取消 + 25 秒总时限（切 tab、点热词不再叠任务，超时给明确提示而不是无限「搜索中」）；修内置模式下热门搜索词永远空白的问题（10 个内置热词现在开箱可用）
| 2.15.0 | 第二轮代码审查：备用实例的合成 id 不再拿去做注定失败的取流请求（原来要白等三个码率 × 四轮重试），直链缓存加 30 分钟有效期并在播放出错时主动失效，播放页全屏浮层给下层加焦点隔离（方向键不再跑进看不见的按钮），顶部提示合并成一条且 4 秒自动消失
| 2.14.0 | 代码审查后的线程与续播修复：小智的 6 条语音控制指令（上一首/下一首/暂停/继续/停止/播放）改为投回主线程执行，修掉 `wrong thread` 导致的「说了没反应」；频谱与下载进度不再跨线程写界面状态；播放出错自动连续跳过（最多 3 次）、播放结束加防重入；下载补 HTTP 状态与文件长度校验，失败不留半截文件
| 2.13.0 | 修「发现」页遥控器死路：左右键原来在音源标签上一步跳进列表，现在先在标签行内循环（focusGroup），选源不用绕道搜索框
| 2.12.0 | 新增「发现」页：接 Audius / ccMixter / 全球网络电台三家国外免费音源（免注册免 key），电台按浏览器 UA 取流、ccMixter 直链自动带 Referer；发现页焦点默认落在音源标签上
| 2.11.0 | 搜索页返回键先收虚拟键盘，键盘收起后焦点落到「搜索」按钮
| 2.10.0 | 本地音乐过滤短片段：1 分钟以内的语音录音/提示音不进歌单，页头显示隐藏条数
| 2.9.1 | 老盒子补 TLS 1.3（内置 Conscrypt）：强制 1.3 的音源站也能用；换源改为优先网易云同款；搜索无果给明确提示
| 2.9.0 | 内置音乐库可切（网易云/酷狗/QQ音乐/酷我/咪咕），跨库搜索自动换库 + 跨库换源兜底
| 2.8.0 | 内置音源容错：4 次重试 + Meting 备用实例，503 不再一轮就死
| 2.7.3 | 首页双击返回退出；改用 release 包摆脱 Android 9 的兼容性弹窗
| 2.7.2 | 侧栏按钮尺寸与外观完全统一：单色图标、固定图标行高、焦点不再放大
| 2.7.1 | 侧栏键位尺寸与选中态对齐：随便听听与导航键同尺寸，选中色不被焦点灰底盖住
| 2.7.0 | 侧栏新增「随便听听」：随机挑榜 + 随机挑歌开播并切随机模式，取不到歌给提示
| 2.6.1 | 修频谱「音柱一样高」：按频带取平均幅度转 dB、每柱独立包络、只取到 7.5 kHz
| 2.6.0 | 16 个榜单全部显示：首页 4×4 榜单网格，搜索页键盘旁 2 列榜单侧栏
| 2.5.1 | 修「放完一首就卡在解析中…」：进度 ticker 写回竞态、取流 12s 上限与异常兜底、切歌不再整屏转圈、单曲循环原地重播、限流自动跳曲 |
| 2.5.0 | 清掉已失效的夏杰语音桥（盒子侧夏杰已卸载），代码瘦身，语音点歌行为不变 |
| 2.4.0 | 接管小智语音链路：本地冒充 xz-music 服务，语音点歌直达 AlgerTV，开机自启 |
| 2.3.0 | 接入夏杰语音开放接口（本机夏杰缺 ASR 服务，实际不生效） |
| 2.2.0 | 语音 / 外部点播入口（广播 + Activity），智能选曲与取流重试 |
| 2.1.0 | 去掉播放页歌词区顶部的小标题 |
| 2.0.0 | 内置榜单扩到 16 个，搜索页新增榜单区 |
| 1.9.0 | 播放模式与播放控制合并成单行十键 |
| 1.8.0 | 模式按钮改为一行等宽均匀分布 |
| 1.7.0 | 播放模式（顺序 / 循环 / 随机）+ 播放页焦点修复 |
| 1.6.0 | 全站字号放大，修设置页键盘裁切等 4 处遮挡 |
| 1.5.0 | 进度条铺满、按键铺满底栏、歌词右栏居中放大 |
| 1.4.0 | 频谱通栏 + 逐柱分色，布局分左右两栏 |
| 1.3.0 | 播放页实时频谱（FFT） |
| 1.2.0 | 真机适配：虚拟键盘焦点、超时调优、焦点修复 |
| 1.1.0 | 内置免配置音源 |
| 1.0.0 | 首个可用版本 |

逐版本的实现细节、真机测试记录与踩坑，见 [docs/CHANGELOG.md](docs/CHANGELOG.md)。

## 致谢与许可

- 交互与信息结构取材于 [AlgerMusicPlayer](https://github.com/algerkong/AlgerMusicPlayer)（MIT）。
- 接口形态参考 [NeteaseCloudMusicApi](https://github.com/Binaryify/NeteaseCloudMusicApi)。
- 本项目以 MIT 许可发布，详见 [LICENSE](LICENSE)。

## 免责声明

本项目仅用于个人学习与自用设备的界面 / 播放技术验证，不提供、不存储任何音频内容；所有曲目数据来自第三方公开接口，版权归各唱片公司与权利人所有。请勿用于商业用途，下载内容请于 24 小时内删除。







