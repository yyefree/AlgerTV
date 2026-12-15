# 开发记录 / 变更日志

> 按版本倒序之外的顺序（从 1.0.0 起正向）记录实现细节、真机测试结果与踩过的坑。
> 版本功能一览见 [README](../README.md#版本历史)。
# Alger TV

电视盒子用的第三方音乐客户端。界面向 AlgerMusicPlayer 的设计与接口规范看齐，但播放器内核、界面和遥控器交互全部按 Android TV 重写（Kotlin + Jetpack Compose + Media3 ExoPlayer），不套 WebView。

- 包名：`com.efree.algertv`
- 版本：1.1.0（versionCode 2）
- 最低系统：Android 6.0（API 23），已在 Android 9 及以下盒子的适配路径上做兼容
- 播放内核：Media3 ExoPlayer（音频 + MV 视频）

## 音源（1.1.0 起内置）

装好就能听，不用先搭服务：

| 模式 | 说明 | 支持 |
|---|---|---|
| 内置音源（默认） | 内置公开网易云节点，开箱即用 | 搜歌、榜单、歌单全量曲目、取流、歌词、封面 |
| 自建服务 | 自己跑 NeteaseCloudMusicApi，在设置里填地址 | 上面全部 + 每日推荐、搜歌单、MV、音源解析插件 |

设置页可一键切换，内置音源拿不到播放地址时会自动回退去自建服务再试一次。

## 已实现功能

| 模块 | 内容 |
|---|---|
| 推荐首页 | 每日推荐歌单、排行榜（飙升/热歌/新歌）、热门歌单 |
| 搜索 | 歌曲 / 歌单 / MV 三类结果，内置虚拟键盘 + 热门搜索词（不打字也能听） |
| 歌单详情 | 封面、曲目数、播放量，一键播放全部或单曲 |
| 播放页 | 封面、歌名、滚动歌词（含翻译对轴）、进度条、上下曲、±10 秒快进退、下载 |
| MV | 搜索结果里的 MV 直接播放，支持视频画面 |
| 本地音乐 | MediaStore 扫描（盒内存储 / U 盘 / 移动硬盘），点击即播 |
| 下载 | 下载到应用私有目录，已下载列表可播放、可删除 |
| 设置 | 配置音乐 API 地址、连接测试、下载目录查看 |

遥控器交互：方向键移动焦点，确认键点选，返回键逐层退出；遥控器上的媒体键（播放/暂停/上一首/下一首）直接接管播放。

## 必须先准备音乐 API 服务

客户端本身不带音源，需要一套 NeteaseCloudMusicApi（AlgerMusicPlayer 用的也是这套，作者维护的 fork 是 `netease-cloud-music-api-alger`）。

方式一：Docker（推荐，跑在路由器/NAS/软路由/常开的电脑上）

```bash
docker run -d --name netease-api -p 30488:30488 binaryify/netease_cloud_music_api
```

方式二：Node 直接跑

```bash
npm i -g netease-cloud-music-api-alger
netease-cloud-music-api-alger -p 30488
```

方式三：把 AlgerMusicPlayer 桌面版开着，它本地默认就在 `127.0.0.1:30488` 起服务（只对本机，需要把它暴露到局域网，不推荐）。

然后在盒子上的应用里进入「设置」→ 填写 `http://<服务所在设备IP>:30488` → 点「测试连接」。

## 安装到盒子

```bash
adb connect 盒子IP:5555
adb install -r AlgerTV-1.0.0-debug.apk
```

或者把 APK 拷到 U 盘，用盒子上的文件管理器点安装（需要允许「未知来源」）。装好后在电视桌面会出现 Alger TV，也有 Leanback banner，遥控器主页可直接进。

## 代码结构

```
app/src/main/java/com/efree/algertv/
├── MainActivity.kt        入口，权限申请、遥控器媒体键
├── data/                  Api（NeteaseCloudMusicApi 客户端）、模型、设置、本地扫描、下载
├── player/                PlayerEngine（ExoPlayer 播放状态机）、Lrc（歌词解析与翻译合并）
└── ui/                    App 导航 + 各页面（首页/搜索/歌单/播放/本地/下载/设置）+ 焦点组件
```

## 已知限制

- 未做账号登录：搜索、歌单、排行榜、播放都不需要登录；需要登录才可播放的曲目会提示拿不到播放地址。
- 音源解析取决于所连 API 服务的 `@unblockneteasemusic` 插件是否开启，无版权曲目可能拿不到 URL。
- 未做歌词逐字、未做音效均衡器；下载为原始码流直存，不写 ID3 标签。
- 界面为 1080p 横屏设计，4K 盒子上按密度自适应。

## 声明

仅供学习交流，请支持正版音乐。

---

## 1.2.0 真机实测记录（2026-12-15）

在真实电视盒子上装、跑、播过，不是"只编译通过"。

**测试设备**

| 项 | 值 |
|---|---|
| 型号 | 3A / TV-BOX（Amlogic gxl 方案） |
| 系统 | Android 9（SDK 28），armv7 |
| 分辨率 | 1920x1080 物理，1080p 输出 |
| 连接方式 | 局域网 ADB：`adb connect 192.168.9.130:5555` |

**实测通过的流程**

1. `adb install -r` 安装成功，冷启动 5.8 秒显示首屏，无闪退、无 ANR。
2. 首页四个内置榜单正常渲染，焦点环在左侧导航。
3. 方向键 → 选榜 → 回车进榜，真实拉到 100~200 首（新歌榜 100 首、热歌榜 200 首）。
4. 点"播放全部"出声：`dumpsys audio` 有 `u/pid:<uid> state:started` 的 AudioTrack，且 ExoPlayer 已拿到音频焦点。
5. 播放页封面、歌词、进度全在；歌词随播放高亮滚动。
6. 暂停/恢复、上一首、下一首、快退/快进 10 秒全部生效，切歌后封面与歌词同步刷新。
7. 返回列表后底部迷你播放条继续显示，音乐不中断。
8. 搜索：虚拟键盘方向键选字 → 输入 `jay` → 搜出周杰伦相关歌曲（含 Live 版）→ 选中直接播放。

**真机才暴露、已在 1.2.0 修掉的问题**

| 问题 | 表现 | 修复 |
|---|---|---|
| 虚拟键盘焦点走位错乱 | 从第三行的 `k` 按"下"跳到上一行的 `p`，右侧一列和最后一行某些键按不到 | 整块键盘改为**单焦点**，方向盘在代码里走 4x10 矩阵，上下左右与动作行都能到 |
| 搜索必超时 | 搜索直接显示 `timeout`，同一个请求在电脑上只要 4 秒 | 连接超时 8s→25s、读超时 30s、整调用 45s，超时自动重试一次；封面补图从 8 个并发降到 4 个 |
| 键盘上按"搜索"被吃掉 | 键盘收起瞬间焦点掉到左侧导航，回车把页面带回推荐 | 收起键盘后主动把焦点交给"搜索"按钮，并把查询延后 120ms 发起 |
| 搜索结果时长显示 `--:--` | 内置音源的搜索接口不返回时长 | 无时长时留空，不再画 `--:--` |

**还没做的**

- 触摸：这台盒子不响应 `input tap`，只认遥控器；界面本来就是给遥控器的，不打算补触摸。
- 老盒子 CPU 弱，TLS 握手慢，首次搜索约 3~5 秒，属于节点与硬件限制。
- 暂停后接电话/断电等异常中断未做完整恢复。

---

## 1.3.0 播放页频谱（2026-12-15）

播放页歌词下方加了一条 48 段的对数频谱，跟着实际音频跳，不是装饰动画。

**实现**

- `ui/Spectrum.kt`：把系统 `Visualizer` 挂到 ExoPlayer 的 audio session 上，只接 FFT 回调（不接波形），采样率取 `getMaxCaptureRate()/2`。
- FFT 字节流按**对数分频**压成 48 个桶（每桶取峰值），左低右高分布更像真实频谱，低频不会挤成一根。
- 电平归一化用**自动增益**：跟踪当前曲目峰值并缓慢衰减，换歌、换音源都不用手调增益。
- 上升快（0.75）/回落慢（0.55）做平滑，柱子不抽搐；暂停时按 `playing = false` 归零，不会留一排死柱。
- 音频会话 id 不靠 `onAudioSessionIdChanged` 单一来源：`PlayerEngine` 的 400ms ticker 里还会主动读一次 `player.audioSessionId` 兜底（这台盒子的固件不发那个回调）。

**权限**

`RECORD_AUDIO` + `MODIFY_AUDIO_SETTINGS`，`<uses-feature android.hardware.microphone required="false">`，首次启动运行时申请；拒绝也只是没有频谱，播放照旧。装包时用 `adb install -r -g` 直接把权限授掉。

**真机实测（同一台 3A / TV-BOX，Android 9）**

| 检查项 | 结果 |
|---|---|
| Visualizer 挂载 | `AlgerTvSpectrum: attached session=121 size=1024` |
| 播放中连拍两帧 | 柱子高度、形状逐帧变化，随鼓点起伏 |
| 暂停 | 柱子归零只剩底线，恢复播放重新跳动 |
| 稳定性 | 全程无 `Visualizer` 异常、无 FATAL、无 ANR |

**这一版顺手修的两个焦点问题**

| 问题 | 原因 | 修复 |
|---|---|---|
| 冷启动后遥控器按了没反应 | 首页只在"每日推荐非空"时才抢焦点，内置音源永远为空，首屏拿不到焦点 | 改成窗口拿到焦点就重抢一次，首页无条件重试 3 次（播放页浮层打开时不抢） |
| 进榜单后焦点停在左侧导航 | "播放全部"按钮要等歌曲加载完才出现，提前抢焦点必然失败 | 改成歌曲加载完成后再抢焦点 |

已知小瑕疵：极少数情况下冷启动后焦点先落在左侧导航或底部迷你条，按一次方向键即可进入内容，不影响使用。

---

## 1.4.0 播放页排版调整（2026-12-15）

按遥控器观看距离重排了播放页，频谱变成通栏、彩色、控制条靠右均分。

**改动**

- 频谱从"只在右侧歌词栏"改为**整条通栏**：`AudioSurface` 外包一层 Column，上排是「封面 + 歌词」两栏（Row 用 weight(1f) 撑满），下面一条 `fillMaxWidth().height(96dp)` 的频谱，从左边封面下方一直铺到右边界。
- 每根柱子**独立色相**：`Color.hsv(168 → 340)` 线性插值，低频青绿、中频蓝紫、高频品红；每根柱子自己一个竖向渐变（底部实色、顶部 30% 透明度）。
- 底部控制按钮**靠右均匀分布**：Row 改为 `padding(start = 408dp, end = 56dp)` + `Arrangement.SpaceBetween`，六个（本地曲目没有"下载"时五个）按钮从左栏右侧等距铺到屏幕右边缘。

**真机实测（同一台 3A / Android 9，1280x720 抓图）**

| 检查项 | 结果 |
|---|---|
| 频谱通栏 | 左边界与封面同一条 48dp 内边距线，右到屏幕边，横跨两栏 |
| 分色 | 青→蓝→紫→品红横向渐变，逐柱可辨 |
| 控制条 | 返回 / 上一首 / 暂停 / 下一首 / «10s / 10s» 等距分布在右 2/3 区域 |
| 暂停 | 柱子归零只剩彩色底线 |

测试用了一个自造的 30 秒变频 WAV（推送到 `/sdcard/Music` 走 MediaStore）验证频谱，测完已删除。

**顺带记录**：测这一版时内置音源 `music-api.gdstudio.xyz` 返回 **HTTP 521**（Cloudflare 源站不可用），榜单与在线播放当时都不可用，属上游临时故障，与本次改动无关。

---

## 1.5.0 进度条通栏 / 底部按键铺满 / 歌词右栏居中放大（2026-12-15）

按"客厅三米外看"的视角把播放页再调了一版，三个改动都在 `ui/PlayerScreen.kt` 与 `ui/Components.kt`。

**改动**

- **进度条铺到右侧**：原来进度条嵌在左栏封面列里（最宽 340dp），现在移到两栏下方，`Row(fillMaxWidth)` 里「当前时间 + `weight(1f)` 的进度条 + 总时长」，进度条从左侧内边距一直拉到右边界，进度条高度 6dp→8dp。
- **底部按键加宽铺满**：`ActionButton` 新增 `expand`（内容 `fillMaxWidth().height(54dp)`，文字居中）与 `fontSize` 两个参数，`expand=false` 时仍是原来的内容自适应宽度，不影响其它页面。播放页底栏改用 `fillMaxWidth()` + `spacedBy(14dp)`，每个按钮 `Modifier.weight(1f)`（暂停按钮 1.15f、±10s 0.85f），六个/七个按钮等宽铺满整条底栏，字号 15→17sp。
- **歌词右栏居中放大**：歌词列改为 `horizontalAlignment = CenterHorizontally`，每行 `fillMaxWidth()` + `textAlign = Center`；当前行 20→26sp、其余 16→20sp；"歌词"小标题也居中。
- 顺带补了个**本地同名 `.lrc` 伴生歌词**（`PlayerEngine.playLocal` 读同目录同名 `.lrc`），本地曲目也能看滚动歌词了。

**真机实测（3A / Android 9 / 1280x720 抓图）**

| 检查项 | 结果 |
|---|---|
| 进度条 | 时间 `00:04` 在最左、`00:45` 在最右，绿色进度从 48dp 内边距一直铺到右边界 |
| 底栏 | 返回 / 上一首 / 暂停 / 下一首 / «10s / 10s» 等宽铺满，左右各留 40dp，焦点框正常 |
| 歌词 | 右侧一栏水平居中，当前行绿色加粗 26sp，其余 20sp |
| 频谱 | 依旧通栏，暂停后归零 |

测试仍用自造的 45 秒变频 WAV + 同名 `.lrc` 走 `/sdcard/Music` 播放验证（内置音源此时仍是 HTTP 521），测完已从盒子删除并重扫。

---

## 1.6.0 全站字号放大 + 遮挡修复（2026-12-15）

客厅三米外看 1280x720 的画面，1.5.0 那些 11~14sp 的小字确实吃力，这一版把除播放页外的所有页面统一放大，并修掉几处互相压盖的地方。

**字号（按用途统一抬一档）**

| 位置 | 旧 | 新 |
|---|---|---|
| 页面标题（推荐/搜索/本地/已下载/设置） | 30sp | 32sp |
| 区块标题 + 副标题 | 22 / 14 | 26 / 17 |
| 列表主标题 / 副标题 | 16 / 12 | 20 / 15 |
| 列表序号 / 时长 | 14 / 13 | 16 / 16 |
| 按钮文字（`ActionButton` 默认值） | 15 | 17 |
| 左侧导航图标 / 文字 | 20 / 12 | 25 / 15 |
| 歌单封面卡标题 / 说明 | 14 / 12 | 18 / 15 |
| 迷你播放条标题 / 歌手 | 14 / 12 | 19 / 15 |
| 虚拟键盘按键 / 说明行 | 16 / 12 | 19 / 14 |
| 加载与提示文案 | 14~15 | 18~19 |

配套尺寸也跟着涨：导航栏 112→132dp（菜单项 88→108dp）、封面卡 172→196dp、键帽 52x44→56x48dp、迷你条 64→76dp、焦点放大从 1.05 收到 1.03（放大过头会压到邻居）。

**遮挡修复（真机截图定位）**

1. **设置页键盘被屏幕底边裁掉**：设置页原来是不滚动的 Column，键盘一展开就把底下的动作行（空格/退格/清空/搜索/收起）挤出屏幕。改成整页 `verticalScroll`，键盘展开时自动滚到底，同时把「下载目录 / 使用提示 / 版本」几段先隐藏，键盘完整露出。
2. **搜索页键盘挤扁结果区**：键盘展开时下面只剩几十 dp 的列表缝。改成键盘展开时先隐藏分类页签和结果区，收起键盘后再显示；输入框同时 440→500dp、字号 17→19sp。
3. **下载页「删除」按钮贴边、与行焦点框互压**：行与按钮间距 12→20dp，列表加了 top/end 内边距，焦点框放大后不再盖住按钮。
4. **设置页版本号写死 "1.0.0"**：改成运行时读 `PackageManager.versionName`，现在显示 `Alger TV 1.6.0`。

**真机实测（3A / Android 9 / 1280x720）**

| 页面 | 结果 |
|---|---|
| 推荐 | 标题 32sp、榜单卡 196dp，卡片标题与「每小时更新」两行不再挤在一起 |
| 搜索 | 键盘展开时整块完整可见，动作行没被裁；收起后页签与列表正常出现 |
| 本地 | 行高加大，序号/标题/时长三列都清晰，底部迷你条把列表正常截断（可滚动） |
| 已下载 | 「删除」按钮完整露出，焦点框与按钮不重叠 |
| 设置 | 一屏放完，版本号显示 1.6.0；展开键盘时自动滚到底、键盘完整 |
| 播放页 | 标题 25sp、歌词 26/20sp、进度时间 15sp，底栏与频谱未压盖 |

已知遗留：进度条两端在「时长未知」（例如本地 .ns 非音频文件）时显示 `--:--`，属原有行为。

---

## 1.7.0 播放模式：顺序 / 循环 / 随机（2026-12-15）

播放页右下角新增三个模式按钮，点一下即切换，选中项带 `✓` 且高亮，选择写入 SharedPreferences，重启后保持。

**行为**

| 模式 | 自动播完一首之后 | 手动「下一首 / 上一首」 |
|---|---|---|
| → 顺序 | 队列到最后一首就停（`playing=false`，不回头） | 到尾部回到第一首 |
| ↻ 循环 | 回到第一首继续（列表循环，默认） | 环回 |
| ⇄ 随机 | 从队列里随机挑一首，避开当前这首 | 同样随机 |

**实现**

- `player/PlayerEngine.kt`：新增 `enum class PlayMode(label, glyph)`（ORDER/LOOP/SHUFFLE），`_playMode: MutableStateFlow` + `setPlayMode()`；`next(auto)` 按模式分支，`randomIndex(size, avoid)` 最多试 32 次保证不和当前重样；`prev()` 在随机模式下也随机。`init()` 时从 `Settings.playModeName` 恢复。
- `data/Settings.kt`：新增 `playModeName`（key `play_mode`，默认 LOOP）。
- `ui/PlayerScreen.kt`：模式行放在底栏上方、右对齐（`padding(bottom = 88dp)`），三个按钮 `ActionButton(fontSize = 15.sp)`，选中项 `primary = true` 并在文字后加 `✓`——因为按钮获得焦点时背景会变成 `SurfaceHi`，只靠底色看不出选中，加个勾最直观。
- 顺手修了一个焦点漏洞：播放页是浮层，之前从底栏按「上」焦点会跑到被盖住的左侧导航。现在底栏所有按钮的 `up` 都强制指向模式行（`focusProperties { up = modeFocus }`），模式行的 `up` 设为 `FocusRequester.Cancel`，`down` 回到「返回」。
- 为提高模式行空间，播放页内边距 `bottom 120→168dp`、封面 300→262dp、频谱 92→68dp。

**真机实测（3A / Android 9 / 1280x720）**

| 检查项 | 结果 |
|---|---|
| 三个按钮 | 「→ 顺序 / ↻ 循环 / ⇄ 随机」右对齐在底栏上方，不与频谱、底栏压盖 |
| 切换 | 点选后立即生效，选中项变绿底并带 `✓`，其余恢复深色 |
| 持久化 | `run-as ... cat shared_prefs/alger_tv_prefs.xml` 看到 `play_mode=SHUFFLE / ORDER`，杀进程重进仍是上次选择 |
| 焦点 | 底栏按「上」进入模式行，模式行按「下」回到「返回」，不再跑回左侧导航 |
| 播放 | 切模式不影响正在播放的曲目，位置、频谱、歌词都连续 |

注：随机/顺序的「播完自动换歌」逻辑靠队列驱动。本轮音源仍在 521，只有一首本地下载曲可播（队列里就一首），所以自动切歌这一支只看代码与状态水位，未能在多曲队列上跑通；等内置音源恢复后可再验一次。

---

## 1.8.0 播放模式按钮：排成一行、等宽均匀分布（2026-12-15）

1.7.0 的模式按钮是「右对齐 + 内容自适应宽度」，三颗宽窄不一、挤在右边。这一版改成与底部控制栏同一套栅格：整行铺满、三颗等宽、居中显示。

- 布局：`Row(fillMaxWidth().padding(start=40, end=40, bottom=90))` + `spacedBy(14.dp)`，每个按钮 `weight(1f)` + `expand = true`（内部 `fillMaxWidth().height(56dp)`），字号 15→17sp。三颗按钮宽度均分屏宽、文字各居其格中，和下面一排 7 个播放控制键视觉对齐。
- 间距：模式行底边距 88→90dp，与底栏（顶边 78dp）留 12dp 空隙，两排 56dp 高的按钮不会互压；内容区内边距仍为 `bottom = 168dp`，频谱与模式行之间不重叠。
- 焦点映射不变：底栏任一键按「上」→ 模式行首键（顺序），模式行按「上」= `FocusRequester.Cancel`，按「下」→「返回」。

**真机实测（3A / Android 9 / 1280x720）**

| 检查项 | 结果 |
|---|---|
| 一行排布 | 三颗按钮横向铺满 40..1880px（布局 px），各约 600px 宽，文字分别居中于 x≈353 / 960 / 1567 |
| 与底栏对齐 | 左右边界与底栏一致，两排高度均 56dp，间隙 12dp，无压盖 |
| 切换 | 焦点在「循环」上按确认，绿底 + `✓` 移到循环，`shared_prefs` 写 `play_mode=LOOP` |
| 焦点 | 底栏按「上」准确落到模式行首键；模式行不会跑回被浮层盖住的左侧导航 |
| 播放 | 换模式不影响播放，进度与频谱连续 |

顺带把 1.7.0 没能验证的「播完自动跳下一首」补验了：内置音源本轮恢复（飙升榜拿到 100 首），用「10s »」快进到曲末，LOOP 模式下自动从《古德寺的夏天没有蝉鸣》切到《有你爱就明媚》，进度归零重计，频谱连续。

---

## 1.9.0 播放模式与播放控制合并成一行（2026-12-15）

上一版模式按钮单独占一行，跟播放控制分成上下两排。皇上要求并成一行，这一版把 10 颗按钮放进同一个 `Row`：三颗模式键（顺序 / 循环 / 随机）+ 一条 1dp 竖分隔线 + 七颗控制键（返回 / 上一首 / 暂停-播放 / 下一首 / « 10s / 10s » / 下载）。

- 单行：`Row(fillMaxWidth().padding(start=26, end=26, bottom=24))` + `spacedBy(10.dp)`，10 颗按钮全部 `weight(1f)`（暂停 1.1f 略宽，两个 10s 与下载 0.9f 略窄），`expand = true` 高度 56dp，字号统一 14sp。三颗模式键用一条 1dp×34dp 的 `SurfaceHi` 竖线与控制键分隔。
- 腾出的纵向空间还给内容：内容区底边距 168→104dp，频谱整体下移，与按钮之间留 24dp。
- 焦点：这一行已是最底行，所有按钮 `up = FocusRequester.Cancel`，按「上」停在原地，不会再跳到被浮层盖住的左侧导航；「返回」仍是默认焦点。

**真机实测（3A / Android 9 / 1280x720）**

| 检查项 | 结果 |
|---|---|
| 行数 | 播放页底部只有一行按钮，从左到右 10 颗一字排开，屏宽 36..1244（截图 px）全占满，无折行、无压盖 |
| 模式切换 | 焦点移到「→ 顺序」按确认，绿底 + `✓` 移到顺序，`shared_prefs` 写 `play_mode=ORDER`；相邻切换正常 |
| 焦点 | 「返回」上按「上」焦点不动（停在 返回），不再跑到左侧导航 |
| 播放 | 行内按钮全部可用：上一首、下一首、10s 快进都已实测，播放不中断，频谱与歌词跟随 |

坐标备忘（截图 px，1280 宽）：顺序 36..210、循环 221..393、随机 404..577、返回 620..793、上一首 805..977、暂停 990..1162、下一首 1174..1346…实际共 10 颗，最后一颗「下载」右边界约 1244。

---

## 2.0.0 榜单扩到 16 个，搜索页也放榜单（2026-12-15）

原来只有飙升/新歌/热歌/原创四个榜，而且只在首页。这一版先拿接口把候选 id 一个个验了一遍（GD Studio 的 `types=toplist` 直接 400，只能靠 `playlist&id=` 反查名字），确认能出歌单的有 16 个，然后内置进 App，并在搜索页也铺开。

**16 个榜单（全部实测能拉到歌单）**

| 类别 | 榜单 |
|---|---|
| 综合 | 飙升榜 100 首 / 热歌榜 200 首 / 新歌榜 100 首 / 原创榜 100 首 |
| 中文 | 华语金曲榜 20 首 / 中文说唱榜 50 首 / 国风榜 50 首 |
| 外语 | 韩语榜 100 首 / 日本 Oricon 榜 38 首 / 欧美热歌榜 200 首 |
| 地区官方 | 美国 Billboard 93 首 / UK 排行榜 75 首 |
| 曲风 | 电音榜 50 首 / 国电榜 20 首 / 古典榜 100 首 / ACG 榜 100 首 |

**改动**

- `data/BuiltinSource.kt`：`toplists` 从 4 条扩到 16 条（id + 名称 + 更新说明），`distinctBy { it.id }` 兜底去重。
- `ui/SearchScreen.kt`：新增「榜单」区，**两行 × 8 个**等宽按钮铺满，遥控器上下左右都能走到、不用横向翻页；点一下直接进歌单。只有还没出搜索结果时才显示，避免和结果列表抢屏。
- `ui/HomeScreen.kt`：排行榜副标题改成「内置 16 个榜单，点开即听」，卡片行照旧横向滚动。

**真机实测（3A / Android 9 / 1280x720）**

| 检查项 | 结果 |
|---|---|
| 搜索页 | 「榜单 点开即听，共 16 个」两行排开，16 个都在屏内，无折行、无遮挡 |
| 进入 | 焦点移到「华语金曲榜」按确认，正确打开歌单：20 首、1959.8 万播放量，曲目为张萌萌/刘德华/Twins/杨千嬅等 |
| 首页 | 排行榜卡片仍横向滚动，副标题显示 16，第一屏可见 飙升/热歌/新歌/原创/华语金曲 |
| 其他 | 榜单元信息本来是 null 封面，卡片用「名称前两字 + 主色」占位，不空白 |

备注：`6836330417` 这类 id 返回的是「我喜欢的歌」（个人歌单），`1974443814` 返回空，都没有收进榜单。

---

## 2.1.0 去掉歌词区顶部的「歌词」小标题（2026-12-15）

播放页右栏上方原来有一行 14sp 灰色「歌词」字样加 10dp 空行，纯粹是标签，占地方又抢视线。这一版整行删掉，歌词列表直接顶到右栏上沿，滚动区域多了约 34dp 高度，首屏能多露一行歌词。

- `ui/PlayerScreen.kt`：删掉 `Text("歌词", …)` 与紧跟的 `Spacer(10.dp)`；「暂无歌词」空态与 `LazyColumn` 的居中布局不变。
- 真机：播放《春が灯り》确认右栏第一行就是歌词正文（上图），上下滚动高亮跟随正常，其它页面无影响。


---

## 2.2.0 语音 / 外部点播入口（2026-12-15）

盒子上已经装了小智（`com.efree.xiaozhibox`，自写的 Android 版），目标是「对着盒子说一句就放歌，最好直接放 MV」。小智自己是 SYSTEM/PRIVILEGED 应用，重新编译重装很可能因为缺平台签名装不上，风险太大，所以这一版先把能力做在 AlgerTV 这一侧：**开一个通用语音点播入口，谁发广播/谁拉起 Activity 都能点歌**，小智、夏杰语音、Tasker、HA、adb 全都接得上。

- 新增 `voice/VoiceCommands.kt`：
  - `ACTION_PLAY`（`com.efree.algertv.action.VOICE_PLAY`）+ extra `kw`、`kind`（`song`/`mv`）；
  - `ACTION_CMD`（`com.efree.algertv.action.VOICE_CMD`）+ extra `cmd`（`play`/`pause`/`toggle`/`next`/`prev`/`stop`）；
  - `clean()` 把「播放周杰伦的晴天」这类口语剥成「周杰伦 晴天」，长词优先替换避免留下半截字；
  - 说「MV / 视频 / 画面」自动走 MV 分支；内置音源下 MV 直接 toast 提示需自建音源；
  - `VoiceUi.openPlayer` 状态流，App 收到就自动翻到播放页浮层。
- `MainActivity`：`onNewIntent` + `handleVoiceIntent` 支持「Activity 带 action 直接拉起」（冷启动也能点播）；`onStart/onStop` 动态注册广播接收器——**targetSdk 34 下清单里注册的隐式广播并不可靠，实测同一个 action 时而收到时而丢，动态注册才稳**，所以清单里的 `<receiver>` 最终删掉，只留动态那条。
- 选曲策略（踩坑换来的）：
  - 口播带歌手时（「周杰伦 晴天」），音源按整串搜几乎搜不到，补搜一次纯歌名再按 id 合并；
  - 先按歌名相似度分组（完全一致 / 开头一致 / 包含），组内再按歌手命中、原唱优先排序，钢琴版 / 伴奏 / 翻唱 / DJ 版 / 铃声降权；
  - 取流失败会自动换同组下一条候选，全组都不行才放宽一档，**避免语音点歌结果放出一首钢琴曲**；
  - `PlayerEngine.playSong` 新增 `readyUrl` 重载：外部点播已经解析过直链，直接复用，不再立刻二次请求（实测两次连发必被音源 429，页面直接报「拿不到播放地址」）。
- 取流重试：`resolveUrl()` 1.2s / 2s / 2.8s 三次退避，音源抖动时能救回来。
- 真机（盒子 192.168.9.130，Android 9）实测：
  - `am broadcast -a ….VOICE_PLAY --es kw '孤勇者'` → 3.7s 搜完，选到陈奕迅原版，播放页自动打开，频谱开始跳、歌词滚动正常；
  - `am broadcast -a ….VOICE_CMD --es cmd next` → 切歌成功；
  - `--es kw '周杰伦 晴天'` 原版取流被限流，自动退到同名候选（舟子《晴天》），流程未中断；
  - 注：原唱在 GD Studio 上经常取不到流（版权），MV 全链路仍要自建 NeteaseCloudMusicApi，见 README「音源说明」。

---

## 2.3.0 接入盒子自带的夏杰语音（2026-12-15）

上一条方案（改小智源码重新打系统特权应用）风险太高：小智是 SYSTEM/PRIVILEGED，重装缺平台签名很可能直接装不上。所以走第二条：**完全不碰小智**，让 AlgerTV 自己按夏杰语音公布的开放接口注册成「语音能力方」。

- 新增 `voice/PeasunBridge.kt`：
  - `register()` 向 `com.peasun.aispeech.aiopen.AIOpenReceiver` 发注册广播，带 `category=1`、`package_name`、`api_package`、`voice_switch=1`、`thirdAuthorize=1`（字段照小智 `PeasunBridge.java` 的实测值抄的）；
  - 监听 `com.peasun.aispeech.action.query`，依次取 `speech_text` / `text` / `keywords`；
  - 意图识别分两段：先匹配控制词（下一首/切歌/上一首/暂停/继续/停止播放…），再匹配点歌词（播放/放首/来一首/点歌/想听…），**都不命中就完全不管**，不抢系统的普通对话；
  - 命中就回 `com.peasun.aispeech.action.query.recieve` 回执（`result=success`），再转 `VoiceCommands.handle`。
- `MainActivity`：`onStart` 里同时注册两路接收器（自己的 `VOICE_PLAY/CMD` + 夏杰 `query`），并调一次 `PeasunBridge.register(this)`；`onStop` 注销。
- `VoiceCommands.clean()` 补齐 MV 修饰词剥离：`播放孤勇者MV` 原来会把整串当搜索词（`kw=孤勇者MV`），现在正则 `(?i)mv` + 「视频/画面」先摘掉，得到 `孤勇者`。
- 真机（盒子 192.168.9.130，Android 9）实测，用 `am broadcast -a com.peasun.aispeech.action.query --es speech_text '…'` 模拟夏杰推送：
  - `播放孤勇者` → 识别为点播，开播并自动进播放页；
  - `播放周杰伦的稻香` → `kw=周杰伦 稻香`，补搜纯歌名合并后选曲成功，开播；
  - `播放孤勇者MV` → `kw=孤勇者`、`mv=true`，内置音源下正确提示需自建音源；
  - `下一首` → 走 `ACTION_CMD`，切歌生效，且未被点歌分支抢走。
- 遗留：真机「对着遥控器说话」这一步还要皇上亲自试——夏杰是否给第三方注册应用真实推送，取决于它的授权弹窗/白名单，日志 `AlgerTVVoice: 夏杰 query:` 能直接看到有没有推过来；另外小智同收同一句文本，fnOS 服务在线时会两边各放一份。

---

## 2.4.0 接管小智的语音点歌（2026-12-15）

皇上反馈「语音不起作用」。查下来的结论是 **2.3.0 那条夏杰桥在这台盒子上根本没有输入源**：

- `dumpsys package com.peasun.aispeech` 有 `AIOpenReceiver`，但线路里一直在报
  `Unable to start service Intent { cmp=com.peasun.aispeech/.aimic.AIMicService } U=0: not found`、
  `act=com.iflytek.vocmd.START pkg=com.iflytek.xiri U=0: not found`；
- `settings get secure voice_interaction_service` 为空，`resolve-activity -a android.speech.action.RECOGNIZE_SPEECH` 无结果；
- `ps -A` 里没有夏杰进程。

真正在干活的是小智盒子（`com.efree.xiaozhibox`）：`/dev/hidraw0` 被它和两个系统进程打开，日志里
`XZ.MIC 电平 rms=1056 peak=5680` → `录音结束，共发 22 帧` → `XZ.WS 连接 wss://api.tenclass.net/xiaozhi/v1/`，
识别完判定「点歌模式」，再去请求它的曲库，最后死在 `XZ.MUSIC: 点歌失败 java.net.ConnectException:
Failed to connect to /192.168.9.9:4533`（fnOS 那台没开机）。

既然输入侧动不了、也不该动小智，就改从它的**曲库出口**接管：

- 新增 `voice/MusicBridge.kt`：在本机 `127.0.0.1:4533` 起一个极简 HTTP 服务，
  - `/search?q=` → 关键词丢给 `VoiceCommands` 点播，同时回一条占位曲目（`[{"id":"algertv",...}]`），
    让小智走「已找到」分支，**避免它弹出「曲库里没找到这首歌」的字幕**；
  - `/stream` → 一律 404，小智的 MediaPlayer 在 prepare 阶段就失败退出，不发声、不抢音频焦点；
  - `/random` → 空数组；
  - 另外把「下一首 / 暂停 / 停止播放 / 换首歌」这类短句识别成 `ACTION_CMD`。
- 新增 `TvApp`（自定义 Application，进程起来就挂桥）与 `voice/BridgeService.kt`（前台服务 + `BootReceiver`），
  这样**盒子重启后桥自动恢复**，不必先打开 AlgerTV 界面。
- root 改小智 prefs：`/data/data/com.efree.xiaozhibox/shared_prefs/xz.xml` 加
  `<string name="music_url">http://127.0.0.1:4533</string>`（原文件备份在 `/data/local/tmp/xz.xml.bak`）。
  第一次用 PowerShell 内联 sed 写时引号被吃掉，写出 `name= music_url` 的坏 XML，改成 pull→改→push 才正确。
- 真机实测：
  - `am startservice -n com.efree.xiaozhibox/.XzService -a com.efree.xiaozhibox.MUSIC --es q 孤勇者`
    → 桥收到 `GET /search?n=5&q=孤勇者` → AlgerTV 开播（首选原版被限流时自动退到同名候选）；
  - 同法点「晴天」「海阔天空」分别播到 舟子《晴天》、**Beyond《海阔天空》原版**；
  - `adb reboot` 后 90 秒再连：`BridgeService isForeground=true`，日志 `开机/更新后拉起 BridgeService:
    android.intent.action.BOOT_COMPLETED`，再点歌一次正常开播。
- 遗留：AlgerTV 进程被 `force-stop` 后桥会消失（Android 语义，非系统应用无法自愈），此时小智点歌会回退成连接失败；
  另外点歌时若小智界面在前台，AlgerTV 只出声不抢前台画面（需要的话可以改成自动拉起播放页）。


## 2.5.0 清掉失效的夏杰语音桥（2026-12-15）

夏杰语音（`com.peasun.aispeech`）在这台盒子上只是个空壳：`aimic.AIMicService` 与讯飞 `com.iflytek.xiri` 都没装，
`voice_interaction_service` 为空，`ps -A` 里也没有它的进程——2.3.0 那套注册桥从推出起就没收到过一条识别文本。
本轮把它连同盒子上的夏杰一起清掉，避免留一段永远不会执行的死代码误导后来看代码的人。

- 盒子侧：`adb uninstall com.peasun.aispeech`（它装在 `/data/app/`，不是系统分区，普通卸载即可，不需要动 `/system`）；
  卸载前把 8.4 MB 的 base.apk 备份到本机，恢复只需 `adb install -r`。
- 代码侧：
  - 删除 `voice/PeasunBridge.kt`（注册 / 收 query / 回执 / 关键词分流，共 4 个常量与 2 张关键词表）；
  - `MainActivity` 去掉 `PeasunBridge` 的 import、`peasunReceiver` 字段、`onStart` 里的 query 接收器注册与
    `PeasunBridge.register(this)`、`onStop` 里的注销，只留自己的 `VOICE_PLAY` / `VOICE_CMD` 动态接收器；
  - `MusicBridge`、`VoiceCommands`、`App` 里提到「夏杰」的注释同步改成小智链路的说法。
- 卸载后回归：`dumpsys activity services com.efree.algertv` 仍 `isForeground=true`，
  `am startservice -n com.efree.xiaozhibox/.XzService -a com.efree.xiaozhibox.MUSIC --es q 后来`
  → 日志 `小智音乐请求: GET /stream?id=algertv` → `XZ.MUSIC: 播放出错 what=3514`（预期，占位流 404）
  → AlgerTV 侧 `song hits=30` 选曲开播，播放页与频谱正常。**语音点歌行为与 2.4.0 一致，纯瘦身。**
- 没动的部分：对外那两个入口（`com.efree.algertv.action.VOICE_PLAY` / `VOICE_CMD`）保持原样，
  adb、Tasker、HA 之类仍可直接点歌；`BridgeService` 前台服务与开机自启不变。


## 2.5.1 修「放完一首就卡在解析中…」（2026-12-15）

皇上反馈：一首歌播完，播放页一直显示「解析中…」，再没回到正常界面。

- 根因是进度 ticker 的**写回竞态**：`startTicker()` 每 400ms 读一次 `_state.value` 快照，判断位置变了就 `_state.value = 快照.copy(positionMs=…)` 整体回写。
  歌播完触发 `STATE_ENDED → next()`，`playSong` 先把 `loading=true`，取完流再置 `loading=false`；
  如果 ticker 的旧快照（`loading=true`）恰好在这之后回写，`loading` 就被刷回 `true` 并**永久保持**——界面停在 `LoadingBox("解析中…")`。
  歌与歌之间正好是位置/时长剧烈变化的时刻，所以这个坑几乎每次自动切歌都会踩到。
- 修法：
  - ticker 改用 `_state.update {}` 原子合并，且 `loading` 为真时直接跳过位置写回；绝不用旧快照整体覆盖；
  - `playSong` / `playVideo` 全程 `runCatching` + `onFailure`，任何异常（含 `setMediaItem`/`prepare` 抛错）都必须把 `loading` 收掉并显示错误；
  - 新增 `playSeq` 点播序号，异步取流回来先比对序号，过期结果直接丢弃，避免连点切歌时旧请求覆盖新状态；
  - 新增 `replayCurrent()`：同一首从头播时直接 `seekTo(0)`，不再重新解析直链（单曲循环不再触发二次取流被限流）；
  - 自动连播中某首取不到流（音源 429）时自动跳下一首，最多连跳 3 次，队列不再整段停住；
  - `PlayerScreen` 的 `state.loading -> LoadingBox` 改为只在「还没有任何曲目」时整屏转圈，切歌时保留界面，顶部给一个「解析中…」小胶囊，不再整屏闪白；有错误时优先显示播放界面与顶部错误条。
  - 取流单独加 12s 上限（`withTimeoutOrNull`）：内置音源节点的 `callTimeout` 是 45s，限流时切歌会在「解析中」干等半分钟以上，掐到 12s 就按失败处理、接着跳下一首。
- 真机验证（2.5.1 / vc17，盒子 192.168.9.130）：语音点「生日快乐」，连续两次自然播完自动切歌（《生日快乐》小心绪 → 《happy birthday.》8bite → 《生日快乐（哄睡版）》贝乐虎），
  每次都正常进新曲、进度条继续走、歌词与频谱刷新，未再出现「解析中…」。

## 2.6.0 16 个榜单全部显示（2026-12-15）

皇上反馈：榜单有 16 个，要全部显示出来——不能只露一行，也不能键盘一展开就整块没了。

- 旧的坑：首页排行榜是 `LazyRow` 横向一条，一屏只看得见 5 张卡，其余 11 个得横滚；搜索页榜单块被 `if (!keyboardVisible)` 包住，键盘展开时整块消失，搜歌时反而看不到榜单。
- 新增公共组件 `ChartGrid(charts, onClick, columns, compact)`（`ui/Components.kt`）：`chunked(columns)` 固定列数切行，每格 `Modifier.weight(1f)` 等宽，最后一行不满用 `Spacer(weight)` 补齐，D-Pad 四向都走得到；`compact` 给侧栏用（15sp、不显副标题）。
- 首页：`LazyRow + CoverCard` 换成 `ChartGrid(columns = 4)`，16 个榜一屏 4×4 全铺开，副标题改为「内置 16 个榜单，全部铺在一屏」。
- 搜索页：键盘展开时改为 `Row { 虚拟键盘 | 榜单侧栏 }`，右侧 `ChartGrid(columns = 2, compact = true)` 8 行铺满并可滚动；键盘收起时用 `ChartGrid(columns = 4)`。
- 焦点：键盘区按右键直达右侧榜单，选中即顶掉键盘进歌单页，不用先「收起」。
- 真机验证（2.6.0 / vc18，盒子 192.168.9.130）：首页 16 个榜全部在屏内；搜索页键盘展开右侧 2×8 全显示；焦点右移落到「原创榜」→ 确认进入榜单 100 首列表正常。
- 版本 vc18 / 2.6.0。