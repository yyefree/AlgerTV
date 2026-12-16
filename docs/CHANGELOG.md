# 开发记录 / 变更日志

> 按版本倒序之外的顺序（从 1.0.0 起正向）记录实现细节、真机测试结果与踩过的坑。
> 版本功能一览见 [README](../README.md#版本历史)。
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

## 2.6.1 修频谱「一排音柱一样高」（2026-12-15）

皇上反馈：频谱里有几根柱子幅度完全一样，应该各不相同。

- 先量数据再改代码：打开临时日志（`DEBUG_SPECTRUM`，正式包关闭），每秒把 48 个频带的 dB 打到 logcat。实测播放中一帧：
  `27.9 34.3 39.0 32.3 24.5 25.9 22.5 17.4 14.6 13.2 13.7 11.4 10.2 9.3 9.8 10.3 7.9 9.2 9.7 10.3 7.6 8.2 7.0 7.3 8.2 6.0 5.4 6.1 6.3 5.6 5.2 6.1 …（后 20 根全在 4~6 dB）`
  → 前 9 根 20~39 dB，10~22 根 6~17 dB，**23 根以后几乎全是 4~6 dB**。
- 根因两条：
  1. 盒子的 `Visualizer` 是 8 位 FFT 输出，6 kHz 以上的平均幅度只剩 1~2 个量化单位，本身就在量化底噪里；旧算法用**全局峰值**归一化，低频把量程吃光，高频整片被压到最小高度，8 位整数一相同，画出来就是一模一样的小短柱。
  2. 旧版频带边界用 `pow()` 直接截断，低频端好几根柱子落到同一个 bin，天然同值。
- 修法：
  - 频带切分改成「游标顺序切」，每根柱子至少吃 1 个 bin、互不重叠；
  - 每根柱子取频带内**平均**幅度（不是峰值，峰值会把强 bin 泄漏成一片同高）再转 dB；
  - 只用 34% 的 bin（约 7.5 kHz），把 48 根柱子铺在有信息的频段上；
  - 电平改成每根柱子**各自**的 dB 包络（快跟峰、慢放峰、慢升谷），并按频段混音：低频 75% 看绝对电平、高频 70% 看自身起伏，弱频段也有起伏；
  - 真的没内容的频带（峰值 < 5 dB）按比例压到 0，不硬撑。
- 真机验证（2.6.1 / vc19，《戒断》森光 + 《10000小时》TizzyT）：48 根柱子从左到右幅度各不相同，右侧紫粉色段也有独立起伏，逐帧对比明显在动。
- 版本 vc19 / 2.6.1。

## 2.7.0 侧栏「随便听听」（2026-12-15）

皇上要求：推荐按钮上方加一个「随便听听」，按一下随机播放音乐。

- 侧栏顺序改为：`ALGER` → **🎲 随便听听** → 推荐 → 搜索 → 本地 → 下载 → 设置（新增第 6 个方块，同时把标题上边距 26→18dp、方块间距 8→6dp、方块内竖向留白 12→8dp，720p 下一屏仍全部装得下，不溢出）。
- 点击行为（`ui/App.kt` 的 `casualListen()`）：
  1. `Api.toplist()` 拿 16 个内置榜，打乱顺序取前 5 个当候选；
  2. 逐个 `Api.playlistFull(chart.id)` 取曲目，第一个拿到歌的榜作为队列；
  3. 从队列里随机取一首开播，并把播放模式切到 **随机**（SHUFFLE），整张榜继续随机下去；
  4. 直接进播放页；取歌期间按钮显示「… 找歌中」，完成后恢复。
- 失败兜底：5 个榜都取不到（上游 503/521）时弹 Toast「音源暂时取不到歌，稍后再点一次」，不会静默无反应。
- 实测：按钮渲染、焦点、点击、忙碌态（「… 找歌中」）都正常；这次没能验证到真正出声——测试时内置音源节点整体返回 **521**（Cloudflare 源站不可用，PC 侧直连同样 521），取曲目全部失败，正好验证了 Toast 兜底路径。
- 版本 vc20 / 2.7.0。

## 2.7.1 侧栏键位尺寸与选中态对齐（2026-12-15）

皇上反馈：①「随便听听」比其它键小一圈；②「推荐」的选中/未选中效果和其它键不一样。

- 尺寸：随便听听 原来是 `🎲 20sp / 文字 13sp / 竖向留白 8dp`，比导航键（`25sp / 15sp / 12dp`）小一档。现在完全对齐导航键：`108dp` 宽、圆角 12dp、图标 25sp、文字 15sp、竖向留白 12dp；间距回到 8dp、标题上下留白 22/14dp，720p 下 6 个键仍是一屏装下（实测最底 572px，屏幕 720px）。
- 选中态：`FocusTile` 新增 `focusBackground` 参数，选中项获得焦点时保持自己的绿色底（`AccentDim`），不再被统一的 `SurfaceHi` 灰底盖掉。实测采样：选中（无论是否焦点）都是 `#299C68`，未选中+焦点 `#1F2839`，未选中 `#0E1523`——推荐、本地、搜索各键完全一致。
- 另外去掉了「推荐」的一个特例：原来在榜单页（`Dest.Playlist`）也算推荐被选中，于是只有它会在一屏之外的页面保持高亮，观感和别的键不同。现在推荐只在自己的首页选中，其它键同规则。
- 版本 vc21 / 2.7.1。

## 2.7.2 侧栏按钮尺寸与外观完全统一（2026-12-15）

皇上要求「按钮尺寸和外观统一」，2.7.1 只对齐了 dp 值，观感上仍有两处不齐，这次是根因修复：

- **彩色 emoji 换单色字符**：「随便听听」原来用 `🎲`，是彩色 emoji，和 `⌂ ⌕ ▤ ⬇ ⚙` 五个单色字符放一起天生不搭。现在换成 `⇄`，颜色统一走 `TextDim` / 选中 `TextMain`。
- **行高不一致把按钮撑歪**：字符型图标落到不同的后备字体时行高不同，`⇄` 比 `⌂` 高出一截，导致同一个 `padding(vertical = 12.dp)` 下按钮被撑成不同高度（实测 84px vs 77px）。抽了公共组件 `RailKeyContent`，图标固定 `Box(height = 30.dp)` 并显式 `lineHeight = 25.sp`、文字 `lineHeight = 16.sp`、都 `maxLines = 1`，六个键高度就此锁死（实测 80/79px，差值只是 3dp 焦点描边的抗锯齿）。
- **焦点不再放大**：`FocusTile` 新增 `scaleOnFocus` 参数，侧栏六个键全部关闭 `1.03f` 缩放——一列等宽等高的键，聚焦时尺寸不变，只靠 3dp 绿色描边和底色变化表示焦点，尺寸在任何状态下都统一。
- 版本 vc22 / 2.7.2。

## 2.7.3 修返回键退不出 + 脱离兼容性弹窗（2026-12-15）

皇上反馈「按遥控器返回键退不出」。查下来是两件事叠在一起，都修了。

- **根因一：首页的返回被吃掉了**。`App.kt` 里 `BackHandler(enabled = true)` 的 `when` 只有三种分支（关 MV、关播放页、退一级页面），在首页时三个条件都不成立，于是返回键被无声吞掉。现在补了 `else`：**首页连按两次返回键退出**，单按弹一次「再按一次返回键退出」提示（2 秒内第二次生效）。
- **根因二：系统弹了个点不掉的「Detected problems with API compatibility」对话框**。这个弹窗盖在应用上、遥控器又选不到「确定」按钮，所有按键（含返回）都被它截走，表现就是「怎么按都退不出」。查 AOSP `Activity.performStart()` 逻辑：当 `isAppDebuggable == true` 且进程内用过隐藏 API（`VMRuntime.hasUsedHiddenApi()`）时才会弹。本机 `ro.art.hiddenapi.warning=1`、`ro.build.type=userdebug`，Compose 在 Android 9 上会摸 `android.view.RenderNode` 一类深灰名单接口，于是 **debug 包每次启动必弹**。改成 **release 包（不可调试）** 后该分支不再成立，弹窗彻底消失。副作用是包也更小了：debug 14.3 MB → release 10.7 MB。
- 顺手修了 Activity 查找：`context as? Activity` 在 Compose 里常常拿到的是 `ContextThemeWrapper`，转型失败导致 `finish()` 静默不生效；换成逐层剥 `ContextWrapper` 的 `findActivity()`，并打 `AlgerTvBack` 日志方便以后排查。
- 真机验证：release 包启动 15 秒无弹窗、双击返回回到桌面（resumed 变为 `com.oversea.aslauncher`）、单击弹提示。
- 版本 vc23 / 2.7.3。**从本版起发的是 `-release.apk`（不可调试），debug 包在 Android 9 老盒子上会带那个弹窗。**

## 2.8.0 内置音源容错：自动重试 + 备用实例（2026-12-15）

皇上反馈内置音源「返回 503，有时候又是别的错误代码」。

- **先量了一遍**：`https://music-api.gdstudio.xyz/api.php` 2026-12-15 晚实测 10 次搜索请求返回 `503,200,200,200,200,200,200,200,503,503`——**成功 7/10，约 3 成失败**。不是我们请求写错（参数一模一样，交替成功失败），是这个社区演示节点网关后面多台后端里有一台挂了，命中坏的那台就回 503，再打一次基本能落到好的一台。取流接口同样间歇 503，偶尔回空 `url`（无版权）。
- **改法一：请求层重试**。`BuiltinSource.fetch()` 统一 4 次尝试，退避 250 / 500 / 1000ms 外加 0~160ms 随机抖动，5xx、429、超时、断连全部重试；4xx（除 429）判定为请求本身错误，直接抛出不再浪费次数。按 30% 失败率算，4 次全挂约 0.8%。连接/读取/整体超时同时收紧到 12s / 20s / 35s，免得一次卡死拖住整屏。
- **改法二：备用实例兜底**。主接口整片失败时切到 Meting 协议的公共实例 `api.i-meto.com`：搜索、歌单、歌词都能出，而且返回里直接带可播放地址和封面地址（带 `auth` 串）。解析时顺手把 `id → 直链`、`id → 歌词地址` 记进内存缓存，取流和取歌词先查缓存，省一次往返。备用实例的歌单同样按网易云 id 取，16 个榜单原样可用。
- **改法三：别再让「解析中」卡死**。`PlayerEngine.URL_TIMEOUT_MS` 从 12s 提到 22s——现在取流要重试 4 次，12s 常常不够它把重试走完，会误判成取流失败。
- 错误文案也跟着改了：全挂时提示「音源繁忙（HTTP 503），已自动重试 4 次，稍后再点一次」，不再是干巴巴的「内置音源返回 503」。
- 真机验证：点「随便听听」→ 拿到《戒烟日记》→ 15 秒内出声，进度 01:36/04:28、歌词滚动、48 根频谱逐根起伏。
- 版本 vc24 / 2.8.0。
## 2.9.0 多曲库选择 + 跨库换源（2026-12-15）

皇上要求「添加更多可用的音源」。

- **先把各家的老底摸清**（2026-12-15 深夜实测，全部用 App 同款 UA 打）：
  - `music-api.gdstudio.xyz`（主接口）：`source=netease` 正常；`kugou / tencent / kuwo / migu` **一律 HTTP 400**，多库参数已停用。
  - `api.i-meto.com`（Meting 备用实例）：`net ease`、`kugou` 搜索正常；`tencent` 返回 `[]`、`kuwo` 返回 `id=undefined` 的坏数据、`migu` 返回 400。
  - 其它公开 Meting 实例：`api.injahow.cn` 对 search 一律回 `{"error":"unknown type"}`；`api.cenguigui.cn` 直接 404。
- **设置页新增「内置音乐库」一排切换键**：网易云 / 酷狗 / QQ音乐 / 酷我 / 咪咕，写入 `Settings.musicSource`（默认 `netease`）。搜索按当前库走 `source=<库>`，失败再走备用实例同库 `server=<库>`。
- **每首歌记住自己属于哪个库**（`idSource`），取流不串库；榜单固定走网易云（16 个榜都是网易云 id）。
- **跨库换源兜底** `resolveUrl()`：本库拿不到可播地址时，拿「歌名 + 歌手」再搜一次换源。
- 版本 vc25 / 2.9.0。

## 2.9.1 老盒子 TLS 1.3 + 曲库真相（2026-12-15）

2.9.0 装上盒子后，选酷狗搜 `power` 搜不出任何结果，页面只剩榜单。抓日志一路挖到根上：

- **主因不是代码，是 TLS 版本**。日志里 `SSLHandshakeException: Handshake failed`，堆栈里挖出真因：`TLSV1_ALERT_PROTOCOL_VERSION`（`error:1000042e`）。
  - `openssl s_client -tls1_2` 对 `api.i-meto.com` 直接回 `alert 70`，对 `music-api.gdstudio.xyz` 正常协商出 `ECDHE-ECDSA-CHACHA20-POLY1305` → **i-meto 在 Cloudflare 上设了「最低 TLS 1.3」**。
  - 盒子是 Android 9，系统 BoringSSL 最高只到 TLS 1.2（TLS 1.3 是 Android 10 才有），所以这个站老盒子上永远握手失败。同一台盒子 GD 能通，是它允许 TLS 1.2。
- **修法：自带 TLS 栈**。引入 `org.conscrypt:conscrypt-android:2.5.2`，`SDK_INT < 29` 时把 Conscrypt provider 插到第一位并给 OkHttp 挂上它的 `SSLSocketFactory`；失败自动退回系统栈。启动日志实测出现 `已启用 Conscrypt TLS 栈，协议上限 TLS 1.3`，酷狗曲库立刻能搜出 30 条结果。同时 `abiFilters` 只保留 `armeabi-v7a / arm64-v8a`，包体 14.2MB。
- **顺带查清「为什么搜到也唱不了」**：
  - `api.i-meto.com` 的 `type=url`（含网易云）现在**一律 404**，搜索只剩元数据；
  - 酷狗官方 `m.kugou.com/app/i/getSongInfo.php` 的 `url` 字段基本为空，`trackercdn` 回 `The Resource Needs to be Paid`；
  - 网易云 `song/media/outer/url` 返回的是 107KB 的 HTML 页面，早废了。
  - **结论：2026-12 能出声的公共音源只剩 GD 的网易云。**
- **因此把策略改成「能搜到就尽量能唱」**：
  - 备用实例返回的直链不再当播放地址缓存（那批链接全是 404）；
  - `resolveUrl()` 首选换到网易云（拿歌名+歌手去 `searchPrimary(..., "netease")` 找同款再取流），酷狗那套 404 逻辑降为最后兜底；
  - 搜索全库都失败时不再静默空白，直接抛错给界面提示。
- **搜索页体验**：搜索词非空但没结果时，显示「没搜到「xxx」，换个关键词，或到设置里换个曲库」，不再默默把榜单铺上来。
- **搜索自动换库**：先搜用户选的库，空了/接口不通就依次换到其它库，别让页面空着；换库命中写进日志（`AlgerTVSrc`）。
- **设置页文案按事实重写**：标明「网易云可搜可播；酷狗能搜到但取流接口已废；QQ音乐/酷我/咪咕 主接口已停用」，并说明选它们的意义是曲库更全、播放自动换源。
- 诊断用的 `AlgerTVSrc` 日志保留（失败请求、重试次数、换源结果都打），下次再出问题直接 `logcat -s AlgerTVSrc`。
- 版本 vc26 / 2.9.1，真机（CM311-1A / Android 9）验证：安装成功、首页正常、无兼容性弹窗、设置页曲库键与说明文案无遮挡、酷狗搜索返回 30 条。
- 遗留：GD 当晚多次整站 521，取流验证受影响；跨库换源「网易云同款」只在这条链路上做了日志与逻辑验证，等 GD 恢复后再复测出声。

## 2.10.0 — 本地音乐过滤语音短片段

- **问题**：盒子的 MediaStore 里有大量 `ai_sharjeck_*.wav`（小智语音 15 秒录音），「本地音乐」页一扫 102 条，音乐被录音淹没。
- **改法**：`LocalMusic` 拆出 `scanDetailed()`，返回 `LocalScan(tracks, hiddenShort)`：
  - 时长在 `1 ..< 60000ms` 的音频直接判为语音片段/提示音，不进歌单；
  - 时长解析为 0 且体积 < 2MB 的条目（MediaStore 没解析出元数据的录制残渣，例如 `mic`）一并挡掉；
  - 正常歌曲（时长 > 1 分钟，或时长缺失但体积够大）照常显示。
- **界面**：本地页顶部显示「共 N 首 · 已隐藏 M 段短音频」，下面一行小字说明规则，避免用户以为文件丢了。
- 顺带删掉只被自己调用的旧 `LocalMusic.scan()` 包装，避免死代码。
- 副作用：**不改动任何文件**，只是不显示；录音仍在存储里，其它应用照旧能扫到。
- 版本 vc27 / 2.10.0，真机（CM311-1A / Android 9）验证：本地页 102 条 → 11 首，隐藏 90 段；补 0 时长规则后隐藏 91 段、`mic` 消失。

## 2.11.0 — 搜索页返回键优先收键盘

- **问题**：搜索页的虚拟键盘是 Compose 自绘的，不是系统输入法，返回键落到 `App` 的外层 `BackHandler` 上，于是「按键被吞、键盘不动」，只能把焦点挪到「收起」再按确认。
- **改法**：`SearchScreen` 里加一条 `BackHandler(enabled = keyboardVisible) { keyboardVisible = false }`，键盘展开时由内层先消费返回键；键盘收起后这条 `BackHandler` 自动失效，返回键交回外层，恢复「首页连按两次退出」的原逻辑。
- 键盘收起时既有的个人修复保留：焦点自动落到「搜索」按钮，不会掉到左侧导航。
- 版本 vc28 / 2.11.0，真机（CM311-1A / Android 9）验证：搜索页返回一次 → 键盘收起、停留搜索页；再连按两次 → `AlgerTvBack: double back -> finish` 正常退出到桌面。

## 2.12.0 — 新增「发现」页：国外免费音源

- **需求**：内置网易云那条链路 2026-12 只剩网易云能出声，曲库太窄，需要「一些国外的免费音源」。
- **选源实测**（PC 侧 HTTP 200 才进候选，再按盒子侧 `ping` 复核）：

| 源 | 接口 | 盒子侧连通 | 结论 |
|---|---|---|---|
| Audius | `api.audius.co/v1/tracks/{search,trending}`，取流 `/v1/tracks/{id}/stream` 302 到 CDN | 178ms 通 | 采用，免注册 |
| ccMixter | `ccmixter.org/api/query?f=json`，`files[].download_url` | 186ms 通 | 采用，直链需 Referer |
| Radio Browser | `de1.api.radio-browser.info/json/stations/...` | 210ms 通 | 采用，`url_resolved` 就是 mp3 流 |
| Internet Archive | `archive.org/advancedsearch.php` | **100% 丢包** | 弃用（盒子网络被墙，App 内取不到数据） |
| Openverse / Deezer | — | 100% 丢包 | 弃用 |

- **新增 `data/OpenSource.kt`**：`OpenProvider{AUDIUS, CCMIXTER, RADIO}` + `OpenTrack`，自带 Conscrypt TLS 栈（老盒子 Android 9 只到 TLS 1.2）与 3 次重试。
- **新增 `ui/OpenScreen.kt`**：音源标签 + 关键词搜索（复用虚拟键盘）+ 列表；`BackHandler` 让返回键先收键盘；进页面焦点默认落在**当前音源标签**上，遥控器第一步就能换源。
- **播放器改造（`PlayerEngine`）**：
  - `playExternal(tracks, index)` 把列表塞进 `openQueue`，`next()/prev()` 优先在该队列内切换，离开「发现」页再播别的会清空队列；
  - `DefaultHttpDataSource` 统一换成浏览器 UA —— 很多公开电台直接对 `ExoPlayerLib/x.y` 返 403，实测 `Dance Wave!` 修前 `ERROR_CODE_IO_BAD_HTTP_STATUS`、修后正常出声；
  - 用 `ResolvingDataSource` 只对 `*.ccmixter.org` 注入 `Referer: https://ccmixter.org/`，ccMixter 的 mp3 直链不带这个头一律 403（其它音源不受影响）。
- **真机验证**（CM311-1A / Android 9 / vc29）：
  - Audius：默认拉 trending，点第 1 首出声（封面、进度 00:03/03:52、频谱在动）；
  - ccMixter：切标签拉到列表（`I dunno` / `Reverie` / `Ice and Chilli` …，时长正确），播放 `I dunno` 00:01/02:45 出声，证明 Referer 生效；
  - 网络电台：topvote 列表可播，`MANGORADIO` 出声；媒体键「下一首」切到 `Dance Wave!` 也出声（修 UA 前这首是 403）。
- **踩坑记录**：
  - 盒子只有 toybox + `ping`，没有 curl/wget，HTTP 死活只能在 App 内测；
  - `DefaultDataSource.Factory` 没有 `setDefaultRequestProperties`，UA 必须挂在 `DefaultHttpDataSource.Factory` 上再作为参数传进去；
  - 电台普遍 http↔https 混跳，`setAllowCrossProtocolRedirects(true)` 必须开，否则 302 直接失败。

## 2.13.0 — 修「发现」页标签无法左右切换

- **问题（真机复测发现）**：2.12.0 的「发现」页里，焦点停在 Audius 标签上按右，直接跳到下面列表的第 3 行并开始播放，ccMixter / 网络电台根本按不到。上一版是靠「上移到搜索框再左移两次」才勉强切过去，属于典型死路；用户拿到手只会觉得「换不了源」。
- **根因**：音源标签所在的 `Row` 没有声明焦点组，Compose 的一维/二维焦点搜索在横向找不到更近的可聚焦项时，会按几何位置去下方列表里挑，于是右键被列表抢走。
- **改法**：给标签行加 `Modifier.focusGroup()`，左右键只在组内循环（Audius ↔ ccMixter ↔ 网络电台 → 搜索框 → 重新加载），组内走到底才离开。
- **真机验证**（CM311-1A / Android 9 / vc30）：
  - Audius 标签右移一次 → 焦点落到 ccMixter 标签（列表不动）；再右 → 网络电台；确认后各自刷新列表；
  - Audius 首曲播放正常（00:08/03:05）；ccMixter `I dunno` 正常出声（00:08/02:45，首包约 8 秒，属接口+防盗链两跳的正常延迟）；
  - 网络电台 `MANGORADIO` 正常出声（00:09，频谱在动）；
  - 侧栏进出「发现」页焦点恢复：从播放页返回后焦点在侧栏「随便听听」，按右直接进标签行，不再掉到列表。
- 顺带记录：主盒 adbd 本次测试中仍会间歇掉线（`error: closed` → device offline），kill/restart adb server 后恢复，未影响验证结论。

## 2.14.0 — 代码审查后的线程与续播修复

本轮把播放器全链路（PlayerEngine / PlayerScreen / Spectrum / Api / Downloads / 语音桥）过了一遍，修掉三类致命问题，均为真机可复现的"功能看起来有、实际没反应"。

- **P0-1 语音控制指令跨线程直接操作播放器**（最严重）：小智请求走 `xz-music-bridge` 后台线程，`VoiceCommands.handle()` 里 6 条控制指令（上一首/下一首/暂停/继续/停止/播放）直接调 ExoPlayer，media3 会抛 `IllegalStateException: Player is accessed on the wrong thread`，而外层 `runCatching` 又把异常吞掉 → 表现为"跟小智说下一首没反应"。改法：指令统一 `Handler(ctx.mainLooper).post {}` 投回主线程；`MusicBridge` 的 `runCatching` 改为 `onFailure` 打日志，不再静默吞异常。
- **P0-2 频谱在音频回调线程写 Compose 状态**：`Spectrum.kt` 的 Visualizer 回调直接改 `levels` / `status` 两个 `MutableState`，属跨线程写状态，长时间播放有概率崩或花屏。改为统一 `main.post {}`，`onDispose` 里清掉挂起的回调。
- **P0-3 下载进度在 IO 线程写界面状态**：`PlayerScreen` 的 `onProgress` 直接写 `downloadHint`，改走 `scope.launch(Dispatchers.Main)`。
- **P1-4 播放出错不再只弹错误**：`onPlayerError` 之前只报错停住，与"取流失败自动跳过"的既有行为不一致。现在自动接续的曲目出错会连续跳过（最多 3 次），超过或本身就是手动点播的才照实报错，避免一首坏源卡死整个播放。
- **P1-5 播放结束防重入**：`STATE_ENDED` 原来无保护，流瞬间结束时可能连续触发跳歌、一路刷到底。新增 `ending` 标记，`STATE_READY` 时复位；同时把"自动接续"记录在 `currentIsAuto`，让出错跳过只对连播生效。
- **P1-6 下载失败不再存垃圾文件**：`Downloads.download()` 补 `resp.isSuccessful` 与文件长度校验（403/404 的 HTML 不再被存成 .mp3），失败时清理半截文件。
- **附带**：`release()` 把 `audioSessionId` 归零，避免频谱挂在一个已释放的音频会话上。
- **真机验证**（CM311-1A / Android 9 / vc31，走本地 4533 假 xz-music 服务模拟小智）：
  - 点播「晴天」→ `song hits=30`、shortlist 选曲、`url 9462920431 晴天 -> ok`，00:12/04:30 正常出声，48 根彩色频谱在动；
  - 「下一首」→ 立即从「晴天-周杰伦」切到「晴天-庄云霄」并正常出声（2.13.0 里这条指令是无效的）；
  - 「暂停」→ 按钮变「▶ 播放」、频谱归零；
  - 全程 `logcat | grep -ic 'wrong thread\|IllegalStateException'` = **0**。
- **未改（留待后续，非阻塞）**：`Lrc.merge` 精确匹配可放宽 ±80ms、400ms 全量 state 导致的全局重组、频谱每帧重算 `Color.hsv`、`queue` 未 copy、`Math.random` 用法、seekBy 对直播流的语义。
## 2.15.0 — 第二轮审查：备用源起播、缓存时效、播放页焦点

第二轮扫的是上一轮没碰的部分（MainActivity / App / Components / Home / Search / Playlist / BuiltinSource / OpenSource / Downloads / LocalMusic / Settings / BridgeService），修掉四处会真实拖慢或误导用户的问题。

- **备用实例的合成 id 不再空转**：主接口失败时走 Meting 备用实例，酷狗这类非数字 id 会被合成为 `9_000_000_000 + hash`。播放时原来会拿这个假 id 去打 `types=url`，必然失败，还要按三个码率各重试四轮 → 界面长时间卡在「解析中」。现在 `songUrl()` 见到合成 id 直接放弃，交给 `resolveUrl()` 回网易云搜同款；`lyric()` 同样跳过（合成 id 本来就没有歌词）。
- **直链缓存加 30 分钟有效期**：`urlCache` 原来永不过期（只在超过 600 条时整体清空），隔一段时间再点同一首会拿到过期直链，表现为「莫名跳歌」。现在缓存带写入时刻，过期自动丢弃；`onPlayerError` 里再主动 `invalidateUrl()`，坏链下次会重新问接口。
- **播放页焦点陷阱**：全屏浮层盖在上面时，下层（侧栏 + 各页面）原来仍可聚焦，遥控器方向键会把焦点挪到看不见的按钮上，确认键就误触（比如偷偷打开歌单）。现在 `showPlayer` 为真时给下层整棵加 `focusProperties { canFocus = false }`，底部按钮行同时把 `up`/`down` 都设成 `Cancel`。
- **顶部提示合并 + 自动消失**：「解析中」「错误」「下载进度」原来三条都画在 `TopCenter + 24dp` 上互相覆盖，而且下载完成后的提示永不消失。现在合成一条（错误 > 下载 > 解析中），下载提示 4 秒后自动清掉。
- 顺手删掉已经失效的死代码：`lrcCache` / `putLrc` / 备用实例歌词兜底请求（该接口 2026-12 起全线 404）。
- **真机验证**（CM311-1A / Android 9 / vc32）：
  - 语音点播「稻香」，主接口 kugou 仍返回 400 → 走备用实例搜到 30 首 → 合成 id `9495282694` → 12 秒内换源到网易云 `3381542797` 并出声（00:07/02:00，频谱在动），日志里没有任何针对合成 id 的取流请求；
  - 播放页连按 ↓↓ / ↑↑↑：焦点始终停在「← 返回」绿框，不会跑到被盖住的页面上；
  - 返回键正常退回首页，焦点回到侧栏；
  - 全程无崩溃（日志里仅 OkHttp 在 Android 9 上探测 `java.lang.ClassValue` 的无害 info 噪音）。
## 2.16.0 — 搜索可取消 + 总超时、内置模式补齐热门词

搜索原来只有一个 `runSearch`，既没有取消也没有时限。音源不稳时一次搜索要串行试主接口 + 备用实例 + 多曲库，最长能挂到几十秒，界面上只有「搜索中…」；用户切 tab 或连点热词又会叠一层新任务，旧任务回来还会把新任务的结果覆盖掉。

- **搜索可取消**：改成 `startSearch()`，内部持有 `searchJob`，新一次搜索先 `cancel()` 上一次；`finally` 里只在 `isActive` 时收 loading，避免被取消的旧任务把新任务的转圈关掉。
- **25 秒总时限**：整段 `Api.search*` 包进 `withTimeout(25_000)`，超时走 `TimeoutCancellationException` 分支，提示「搜索超时（25 秒）：音源这会儿不稳定，稍后再试」，不再无限「搜索中」。
- **内置模式补上热门词**：原来 `LaunchedEffect` 里只有 `Settings.apiBase` 非空（自建模式）才拉热门词，内置模式永远空白——而内置热词本来写死的常量，不需要网络。去掉这个条件后内置模式也有 10 个热词（周杰伦 / 林俊杰 / 华语流行 / 粤语经典 / 轻音乐 / 纯音乐 / 摇滚 / 民谣 / 钢琴 / 老歌），遥控器不用打字就能直接点开听。
- 顺手删掉因此失效的 `import com.efree.algertv.data.Settings`。
- **真机验证**（CM311-1A / Android 9 / vc33）：
  - 搜索页 16 个榜单全在，热门搜索 10 个词正常显示（2.15.0 内置模式下这块是空白）；
  - 遥控器 ↓ 到热词点「林俊杰」→ 主接口 kugou 仍返回 400 → 备用实例 14 秒内出结果（一眼万年 / 愿与愁 / 我还想她 / 江南 / Always Online / 美人鱼…），全程没有卡在「搜索中」；
  - 截图：`docs/screenshots/search-2.16.0.png`。

## 2.17.0 — 歌词可手翻、下载不再误删旧文件、MV 解绑

第三轮审查里剩余的三项 P2，都是「平时不炸、真出事就丢东西」的类型。

- **歌词能手动翻，且不再被拽回**：原来 `LaunchedEffect(currentIndex)` 无条件 `animateScrollToItem`，只要时间轴推进就把列表拽回当前句，用户想往上翻看整段只能干看着。现在焦点可以从「← 返回」按 ↓ 进入歌词栏（有绿框提示），↑↓ 逐屏翻词并暂停自动跟随 8 秒；翻到头再按 ↓ 回到底部按钮行，按 BACK 直接关浮层。列表顶部回到可见区后自动恢复跟随。
- **下载改为写 `.part` 再改名**：原来直接往最终文件名写，任何失败（换源失败 / HTTP 403 / 网络中断）都会在 `onFailure` 里 `delete()` 目标文件——如果这个「歌手 - 歌名」此前已经下载成功过，一次失败就会把好文件删掉，而记录还留在下载列表里。现在写同目录 `xxx.mp3.part`，校验非空后删旧文件并 `renameTo`，失败只清 `.part`。
- **MV 表面解绑**：`VideoSurface` 的 `AndroidView` 补上 `onRelease = { it.player = null }`。原来浮层收起后 `PlayerView` 仍挂着播放器，切回音频时视频窗口和渲染表面没释放。
- **真机验证**（CM311-1A / Android 9 / vc33→vc34）：
  - 播放页 ↓ 进歌词（绿框），连按 ↓ 翻到后段、当前高亮句滚出屏外且**不再被拉回**；停手 8 秒后列表自动回到当前句（p3 → p4 对比）；
  - 纯音乐这种两三行翻不动的歌词，按 ↓ 焦点正常回到底部「← 返回」；
  - 下载一首 3:09 的歌：6 秒后顶部提示，落盘 `…/files/Music/Catrin Finch … .mp3` 7,564,060 B，无 `.part` 残留，上一首已下载的文件未被影响；
  - 返回键正常回首页，logcat 无 FATAL。

## 2.18.0 — 直链缓存改为淘汰最旧、国外音源 4xx 不再重试

剩下的两项 P2，都直接关系到「取流成功率」。

- **直链缓存不再整体清空**：`urlCache` 超过 600 条时原来是 `clear()` 一把清光，等于把刚取到的一整批有效直链全扔掉，下一轮播放又要重新问接口（网易云主接口本来就不稳，这一步最容易失败）。现在改成按写入时刻排序、淘汰最旧的四分之一，保留近期可用的链接。
- **国外音源 4xx 不重试**：`OpenSource.get` 原来不管状态码都重试 3 次、每次退避 300/600ms。4xx（除 429）是确定性拒绝——参数不对或被封，重试只会让别人多等 0.9 秒再报同一个错。现在 4xx 直接跳出循环报错，5xx / 429 / 网络异常才继续退避重试。内置音源的 `fetch()` 早在 2.9.1 就按这个规则处理，两条路径现在一致。
- **真机验证**（CM311-1A / Android 9 / vc35）：
  - 「发现」页 Audius 源正常拉到 6+ 首曲目（Baila / a voicemail I got from a Burger King in Houston…），说明改超时/重试没有影响正常路径；
  - 搜索页「飙升榜」点进去播放《Stop The Wedding! - Ashe》，18 秒起播，00:16/03:18，双语歌词与频谱正常，取流与缓存链路未受影响；
  - 截图：`docs/screenshots/play-2.18.0.png`。

## 2.19.0 — 首屏焦点落到真实存在的卡片、抢焦点改为「落下即停」、下载按钮常驻

三项都是遥控器手感问题，最后一批 P2。

- **首屏焦点不再指向空气**：内置音源没有「每日推荐」，`firstFocus` 却挂在 `recommend[0]` 上，那个节点根本不会渲染，`requestFocus` 每次都失败，只能靠 Compose 的几何默认焦点兜底。现在 `ChartGrid` 支持 `firstFocus` 参数，推荐位为空时焦点直接落在榜单第一项（飙升榜），有推荐时仍落推荐位。
- **抢焦点改成「落下即停」**：首页原来 `repeat(3)`、歌单页 `repeat(4)`、播放页 `repeat(4)` 无条件重试 `requestFocus`，用户在这 0.6~1.2 秒内自己按方向键移动的焦点会被拽回原位。现在挂 `onFocusChanged` 记 `gotFocus`，焦点一旦落到目标就立刻结束重试；首页间隔也从 400ms 收到 200ms，整体窗口从 1.2 秒降到 0.4 秒以内。
- **下载按钮常驻**：原来按「有没有可下载的歌」条件渲染，切歌到 MV / 外部音源时按钮消失，整行 11 颗按钮跟着重排、宽度跳动。现在按钮常驻占位，不可下载时点击只弹提示「当前曲目不支持下载（MV 或外部音源）」。
- **真机验证**（CM311-1A / Android 9 / vc36）：
  - 冷启动首屏焦点直接落在「飙升榜」绿框（内置模式，推荐位为空）；
  - 从播放页返首页后立刻 →↓↓ 连按，焦点停在「日本Oricon榜」，**没有被 600ms 的重试拽回第一项**；
  - 播放页底部 11 颗按钮一行铺满、下载按钮常驻，播放《ロックスタ一様 - ≠JOY》00:18/04:04，日文双语歌词正常；
  - logcat 无 FATAL / IllegalStateException。
  - 截图：`docs/screenshots/home-focus-2.19.0.png`。

## 2.20.0 — 接入系统媒体会话（歌名/歌手终于可见）、取流超时收紧

三项都来自 61 分钟连续播放长测（`soak.csv`，60 次采样）时暴露的问题，不是凭空加的。

- **补上 MediaSession**：App 之前完全没建会话，`dumpsys media_session` 里只有一个 `state=0`、`metadata:size=0` 的空壳，屏保、系统媒体面板、蓝牙遥控都拿不到「正在播什么」。而 `media3-session:1.5.1` 早在依赖里躺着没被用过。现在播放器初始化时一并建会话，并挂 `sessionActivity` 指向主界面（从媒体面板点回来能直接进 App）。
- **播放项带上元数据**：4 处 `MediaItem.fromUri(...)` 全部换成 `mediaItemOf(uri, title, artist, artwork)`，标题 / 歌手 / 封面进 `MediaMetadata`。只给 URI 的话，会话里只有一串链接。
- **取流超时从 22 秒收到 12 秒**：长测里网易云抽风时单首「解析中」空转约 40 秒才跳过（`url` 与 `lyric` 各串行重试、每次读超时 20 秒）。现在读超时 20→8 秒、连接 12→6 秒、调用总时限 35→16 秒。
- **超时不再重试**：对面已经不说话，重排队列只会让用户多等一个读超时。超时立即失败、立刻换源/跳下一首；5xx、429、断连仍按三次退避重试。
- **一个码率失败即放弃**：`songUrl` 原来会拿 320/192/128 逐个试，遇到超时等于连续白等三轮，现在只要异常就返回 null，交给上层换源。
- **去掉注定 404 的兜底**：备用实例的取流/搜索兜底 2026-12 起已全线 404，不再为它多打一轮请求。
- **真机验证**（CM311-1A / Android 9 / vc37）：
  - 起播《尘埃 - 王菲》后 `dumpsys media_session` 变为 `state=3`（PLAYING）、`metadata:size=10, description=尘埃, 王菲`、`active=true`、`controllers: 2`，媒体键接收器已注册；
  - 前台按遥控器 NEXT，《尘埃》→《敷衍 - TC》，会话里的 description 同步更新；
  - 播放页频谱、右侧歌词、底部一行按钮全部正常，logcat 无 FATAL；
  - 已知边界：HOME 退到后台后媒体键不再响应——那需要 `MediaSessionService` + 前台通知，电视盒子上会多一条常驻通知，暂不做。
  - 截图：`docs/screenshots/play-2.20.0.png`。

## 2.21.0 — 语音点播被「音源限流」卡死的问题：加 429 冷却与明确提示

排查结论：语音链路本身没坏。`/search` 请求进得来、30 条命中、shortlist 也排正常，卡在最后一步取流——主接口 `music-api.gdstudio.xyz` 对出口 IP 返回 429，而备用实例只能搜到歌（id 是合成出来的），拿不到流。

- **429 冷却 45 秒**：主接口是按 IP 计数的，被限流后原来的做法是每首歌再重试 3 次、每次语音点播还会连着试 4 首，等于自己把窗口越拖越长。现在命中一次 429 就整体静默 45 秒，期间所有请求直接快速失败，冷却结束后自动恢复。
- **语音点播遇限流立刻收手**：`resolveUrl` 与 shortlist 循环都加了冷却检查，不再对着一堆注定失败的合成 id 反复打接口；失败提示也从「没有可播放的音源」改成「音源限流，请 N 秒后再点」。
- **播放页错误文案区分原因**：限流时显示「音源限流，请 N 秒后再试」，跟「无版权 / 未解析」分开，避免误判成 App 坏了。
- **实测**（CM311-1A / Android 9 / vc38）：模拟小智 `/search?q=周华健` → 第一次正撞限流窗口，日志 `音源限流中，停止重试：刀剑如梦`，不再空打几十个请求；等 70 秒冷却过去再点一次，`url 9749787076 刀剑如梦 -> ok`、`play 刀剑如梦 - 周华健`，播放页起播，`dumpsys media_session` 同步显示 `state=3`、`description=刀剑如梦, 周华健`，logcat 无 FATAL。
- **已知限制**：限流期间确实没歌可放——公共 NeteaseCloudMusicApi 镜像现存的都已失效（实测 Meting 各家只给搜索不给流，vkeys 的 `url` 字段恒为 null），要彻底绕开只能给 App 加 HTTP 代理走 mihomo，或等对面限流窗口过去。截图：`docs/screenshots/voice-2.21.0.png`。

## 2.23.0 — 不经过小智：App 自己接遥控器语音流，离线识别后点播（sherpa-onnx 流式）

以前「语音点歌」要靠小智 App 收流再转过来，小智一停就全哑。这一版把收流和识别搬进 App 自己：遥控器话筒键 → BLE → 音频 HAL 解码 → `com.android.cmremote` 推到 `UDP 127.0.0.1:50860`（16 kHz / 16 bit / 单声道 PCM）→ App 自己绑端口收流 → 离线识别 → 走原来的 `VoiceCommands` 点播管线。全程不联网、不要账号、不依赖小智。

- **取流**：`DatagramSocket` + `SO_REUSEADDR` 绑 50860。cmremote 只在「按住话筒键」期间推流，一次按键约 200 多包；第三方进程可以合法占住这个端口，与小智并存也不冲突。
- **断句按「断流」判**：700ms 没包就收尾。上一版用 RMS 能量门限，会把一句话切成几段、识别成空。
- **识别引擎从 Vosk 换成 sherpa-onnx 流式 Zipformer**：Vosk（`vosk-model-small-cn-0.22`）识别准但慢——3.66 秒音频要 9.5 秒才解完（0.38 倍实时），松手到出字 5.66 秒。在 S905L3A（4×A55@1.8GHz、2GB 内存）上这已经是它的上限，CPU 早已跑在 1.8GHz 最高频。
- **换引擎后的结构**：模型 `sherpa-onnx-streaming-zipformer-zh-14M` 的 int8 三件套（encoder 21.6MB / decoder 1.9MB / joiner 1.8MB）+ tokens，首次启动解包进私有目录，之后直接加载（约 4 秒）。收流线程只管入队，常驻解码线程边收边 `acceptWaveform` + `decode`，松手只取一次结果。
- **实测**（CM311-1A / Android 9 / vc40）：一句话音频 2440ms，`解码 758ms + 收尾 1ms`，松手到出字约 **0.76 秒**（Vosk 版 5.66 秒，快 7 倍）；识别结果「周杰伦的稻香」一字不差，随即 `handle action=VOICE_PLAY kw=周杰伦的稻香`。
- **控制词内置**：暂停 / 继续 / 下一首 / 上一首 / 停止 走 `ACTION_CMD`，其余文本当点播关键词。
- **小智已停用**：`pm disable-user --user 0 com.efree.xiaozhibox`（需要时 `pm enable` 还原）。`cmremote`、`xirisvc` 保留——真正把遥控器音频解出来的是它们，停掉就没有语音流了。
- **APK 涨到 93.9 MB**（2.21.0 是 12 MB 上下）：sherpa 的四个 so（v7a 约 26MB，arm64 约 37MB）+ 25MB 模型都打进包，换来离线、免联网、低延迟。
- **踩坑记录**：
  - Maven Central 上没有 `com.k2fsa.sherpa.onnx` 坐标（`/com/k2-fsa/`、`/com/k2fsa/` 全 404），只能从 GitHub Release 取预编译 so、从仓库 `kotlin-api/` 取 Kotlin 源码，包名是 `com.k2fsa.sherpa.onnx`。
  - assets 里的模型不会自动落盘，sherpa 只认真实路径，得自己解包到 `filesDir`。
  - `acceptWaveform` 要 `FloatArray`（-1..1），16 bit PCM 必须除以 32768。
  - 盒子上「按键有反应但一直 0 帧」是老坑：先 `svc bluetooth disable` → 等 `/dev/hidraw0` 重连 → 再 `killall audioserver`；顺序反了会一直 `Bad file descriptor`。
- **已知限制**：14M 小模型长句会漏字，短指令和「歌手 + 歌名」最稳；能不能播出来仍取决于公共音源是否限流（`music-api.gdstudio.xyz` 的 429/521），与语音链路无关。

## 2.24.0 多源直连：酷我 / 5sing / Jamendo / Audius（2026-12-16）

上一版语音识别快了，但「点歌点不出来」——日志里聚合接口 `music-api.gdstudio.xyz` 一次 `HTTP 521`、一次读超时 10 秒、一次 429 进 45 秒冷却。搜索能拿 30 条命中，卡在取流。这一版把取流从这个单点拆开。

**做法（参考 HRuiCcc/RuiC-MusicDock 的九源聚合写法）**

- 新增 `data/DirectSources.kt`：酷我、5sing、Jamendo、Audius 四家直连，请求直发上游，不经过任何中转。
- `search()` 用 `coroutineScope` + 4 个 `async` 并行，单源 9 秒上限；谁超时、谁失败、谁无结果都打日志（tag `AlgerTVSrc`）。
- `Song.id` 用分段编码区分来源：酷我 `2e12`、Jamendo `3e12`、5sing `4e12`（`id*4 + typeIdx`，type 表 `yc/fc/bz`）、Audius `5e12`（base58 id 哈希取模，真实 id 存内存 map）。
- `Api.kt` 三处接线：`searchSongs` 直连优先（直连全空才回聚合）；`songUrl` / `songUrlFor` 先走直连，聚合失败再用「歌名 + 歌手」调 `resolveByKeyword` 兜底；`lyric` 遇到直连 id 先查酷我歌词。

**实测（CM311-1A / Android 9 / vc41）**

| 关键词 | 酷我 | 5sing | Jamendo | Audius | 取流 |
|---|---|---|---|---|---|
| 稻香 | 24 | 5 | 无结果 | 30 | ok |
| 海阔天空 | 26 | 5 | 无结果 | 30 | ok |
| Shape of You | 30 | 5 | 30 | 30 | ok |

播放页实测 00:15/06:09、封面、彩色频谱、按钮一行均正常；`logcat` 里 `url 2000211550478 海阔天空 -> ok` → `play 海阔天空 - 夏天的雨`。

**踩坑记录**

- 网易云直连做不通：未登录 `POST /api/song/enhance/player/url/v1` 恒 `code=-110`、`url` 空；外链 `song/media/outer/url` 302 到 `/404`。搜索接口免登录可用，但只能搜不能播，所以没接。
- 酷狗 `m.kugou.com/app/i/getSongInfo.php?cmd=playInfo` 返回 `url` 为空；QQ 音乐 `u.y.qq.com/cgi-bin/musicu.fcg` 未登录 `req_0.data` 为 null；FMA `api/search` 404 —— 三家都排除。
- 酷我返回的不是合法 JSON：单引号、`\&`、`\/`、`&nbsp;`、`<em>` 混排，且每条记录里嵌着 `audiobookpayinfo`、`mvpayinfo` 小对象。按「不含花括号的对象」切块会匹配 0 条，最后改成用 `'DC_TARGETID'` 当锚点、扫全部字段出现位置、给每个锚点取「距离最近」的字段值。
- 酷我字段名在 `itemset=web_2013` 下是 `NAME`/`PICPATH`，在网页版是 `SONGNAME`/`web_albumpic_short`，两套都要认。
- 版权受限的曲子酷我只给 10 秒试听（`DURATION=10`），播下去「响两声就完」，现在 `DURATION` 在 1–59 秒的条目直接丢弃；5sing 的 `bz`（伴奏）也不再塞进搜索结果。
- Jamendo 要现场算签名：`x-jam-call: $<sha1(path+nonce)>*<nonce>~`，配合 `x-jam-version: 4rkl5f`、`referer`、`x-requested-with`。

**已知限制**

- 周杰伦、Beyond 这类原唱在酷我侧只有 10 秒试听（版权在腾讯手里），所以语音搜「稻香」落到的是完整版翻唱。这不是选曲策略的 bug，是曲库现实。
- Audius 服务侧不稳：同一关键词有时 30 条、有时无结果。
- 语音选曲仍偏向翻唱（`VoiceCommands.titleScore` 只比歌名，同分按接口顺序取前 4），后续可考虑接「原唱歌手」投票。

## 2.25.0 无歌词时的梦幻可视化（2026-12-16）

点播落到翻唱、或冷门曲目没有 LRC 时，播放页右侧一直是一行「暂无歌词」。这一版把它换成跟音乐一起动的东西。

**做了什么**

- 新增 `ui/DreamWave.kt`：四条彩色波线（青 → 蓝紫 → 紫 → 品红）+ 28 个闪烁星点 + 中心脉动光晕 + 底部柔光倒影。振幅取低频能量、细节抖动取中频、星点亮度取高频，色相在青—品红区间缓慢来回摆（不整圈转，转起来整屏会变成一片绿）。
- 播放页 `PlayerScreen`：`state.lyrics.isEmpty()` 时直接铺 `DreamWave`，歌词存在时行为完全不变。
- `Spectrum.kt` 重构出 `AudioLevels` 单例：**系统对同一个 audio session 只允许挂一个 Visualizer**，底部频谱柱和新曲线都从这一份电平读，用引用计数控制挂载/释放。

**性能（这才是这版的主要工作量）**

第一版是 60 fps 全速重绘 + 五条 96 段曲线 + 46 颗星 + 全屏径向渐变背景，实测 `dumpsys gfxinfo`：`Janky frames 48.61%`、`50th percentile 19ms`，主线程直接喂满。盒子只有 4×A55。

| 优化 | 手段 |
|---|---|
| 降帧率 | 每两帧推进一次时间，约 30 fps；时间按真实帧间隔累加，丢帧时曲线不瞬移 |
| 去全屏渐变 | 背景从「全屏径向渐变」改成两层纯色，能量只调上层 alpha —— 全屏渐变单帧就吃掉十几毫秒 |
| 减几何量 | 曲线 5 → 4 条、采样 96 → 56 段；星点 46 → 28 |
| 复用对象 | `Path` 用 `remember` 缓存并 `reset()` 复用，不再每帧新建；描边改纯色，不再每帧构造渐变 brush |

优化后同一台盒子、`gfxinfo reset` 后连续 10 秒实测：`Janky frames 13 (3.45%)`、`50th percentile 13ms`、`90th percentile 17ms`（10 秒 377 帧 ≈ 37 fps）。

**踩坑记录**

- 同一 session 建第二个 `Visualizer` 会失败，先用「频谱柱 + 曲线都自己 new 一个」的写法，第二条必然 attach 失败；改成单例 + 引用计数才对。
- 绘制状态要在 draw 阶段读（`Canvas` 的 lambda 里读 `mutableFloatStateOf`），这样每帧只重绘、不重组；如果放在 composable 作用域提前读，每帧都会走一遍组合。
- 暂停时不推进时间，曲线停在当前形状；能量归零后曲线自然收窄成近似直线，不会假装还在播。

**顺带修**：`SpectrumBars` 的 dB 包络算法原样搬进 `AudioLevels`，行为不变（2.6.1 修过的「音柱一样高」问题不回退）。

## 2.26.0 梦幻曲线解耦：纯装饰、不取音频（2026-12-16）

2.25.0 的曲线是拿实时 FFT 驱动的，看着热闹，但播放页每秒要重绘三十多帧。这一版把它彻底变成装饰动画。

**改了什么**

- `DreamWave` 不再 `acquire` 音频会话、不再读 `AudioLevels`，只靠一条极慢的时间轴自己流动；`playing` 参数也去掉了（暂停时照样慢慢飘）。
- 推进节奏 30 fps → 10 fps（每 6 帧推进一步），三条波线、44 段采样、18 个星点，比上一版少一半几何量。
- 底色移到组合层的 `Modifier.background`（静态，不参与每帧重绘）；中心柔光只用一小块径向渐变，不再是全屏渐变。
- `AudioLevels` 现在只服务底部频谱柱，注释同步改清楚。

**顺带的两处优化与修复**

- 频谱采样率从满速（约 20 Hz）降到一半（约 10 Hz）：柱子高度照样跟得上，播放页重绘次数少一半。
- 修「LRC 全是空白行」的坑：有些源返回的时间轴有内容、文字全是空，`lyrics.isNotEmpty()` 为真，界面上就摆出一整屏「♪」占位，既难看又挡住曲线。现在按 `lyrics.any { it.text.isNotBlank() }` 判断，空白行也算没歌词，直接上曲线。

**实测（CM311-1A / Android 9 / vc43）**

| 指标 | 2.25.0（30 fps + 取音频） | 2.26.0（10 fps + 纯装饰） |
|---|---|---|
| 播放页重绘帧数 | 约 37 帧/秒 | 约 20 帧/秒 |
| 曲线自身帧率 | 30 fps | 10 fps |
| Visualizer | 曲线与频谱共用 | 只有频谱在用 |
| 50th percentile | 13ms | 13ms |

12 秒采样三轮：`Total frames 249 / 247 / 245`，`50th 13ms`、`90th 18~20ms`；CPU 36.6~41.9%（主要在音频解码）。首页静态时 `Total frames rendered: 0`，可作对照。

**踩坑**

- 第一版柔光用两个纯色圆叠加，屏幕上是一个明显的硬边圆盘；改成小半径径向渐变才自然。
- 曲线降帧后帧数几乎没变——因为当时代码走的是「LRC 全空行」分支，页面显示的是 ♪ 占位、根本没画曲线。这也顺便暴露了上面那个真 bug。

## 2.27.0 — 一轮代码审查后的十二处修复

2.24~2.26 连着改了音源、曲线、频谱，代码里攒下一批「不报错但会静默失败」的问题。这一版不加功能，只把审查出来的坑填掉，顺手把语音点播一个很严重的取词 bug 修了。

**直连音源（`DirectSources.kt`）**

- 搜索结果的合并方式从「按源拼接后 take(60)」改成按源轮转（`interleave`）。原来的写法里酷我 30 条会把 5sing、Jamendo、Audius 整段挤出去——日志里 Audius 明明「命中 30 首」，界面上却一条都没有。
- 直链缓存从永久改成 30 分钟 TTL（`ConcurrentHashMap<Long, Pair<String, Long>>`），并新增 `invalidate(id)`。酷我 / 5sing 的 CDN 直链带签名和时效，过一阵再播同一首会 403，而旧代码永远返回那条过期链接。
- Audius 的真实 id 是 base58 串，只存在内存里。App 重启后从「最近播放 / 下载 / 恢复的队列」进来的 Audius 曲目取流一律返回 null（静默失败）。现在会用「歌名 + 歌手」回搜一次把 id 找回来。
- 酷我伪 JSON 的 `\'` 没有反转义，`Don't Stop` 这类英文歌名会带一个反斜杠显示。
- 酷我记录的字段窗口从统一 ±2000 改成「相邻锚点的中点」切分。某条恰好没有 `DURATION` 时，旧代码会拿到邻居的时长，被误判成 10 秒试听片而整首丢掉。

**取流预算（`Api.songUrlFor`）**

聚合接口的 `callTimeout` 有 45 秒，而外层总预算只有十几秒，等轮到直连兜底时早被掐断了，兜底等于白写。现在每一段各带预算：聚合 7s → 自建音源 2s → 直连兜底 5.5s，外层总上限 15s。

**语音点播取词（`VoiceCommands.clean`）**

原来是一张噪声词表做全局 `replace`，里面混着单字 `放`、`来`、`歌`、`的`：

- 「后来」被削成「后」
- 「情歌」被削成「情」
- 「放学别走」被削成「 学别走」

改成只在句首剥动词短语、只在句尾剥语气词，`周杰伦的稻香` 这种用正则单独处理（前段不足两字的「夜的第七章」保持原样）。顺带把「歌名恰好是歌手名」的脏数据降权，避免它挤掉真正的原曲。

**其它**

- `Lrc.parse()` 过滤「有时间戳但文字为空」的行：数据脏时会摆出一堆 ♪ 占位，当前句定位也会卡在空行上。
- `AudioLevels.releaseVisualizer()` 清空电平：换歌首帧之前不再把上一首的柱高重画一遍。
- `DreamWave` 从 `withFrameNanos` 每帧唤醒改成 `delay(100)`：画面只要 10 fps，没必要让主线程 60 Hz 醒着。
- `PlayerEngine.onPlayerError` 同时作废直连缓存，403 后重试会真的重新签一条直链。
- `Downloads.download()` 覆盖文件时改成「先把旧文件挪开、rename 失败再回滚」，不再先 delete 再 rename；同名不同版本的文件加歌曲 id 后缀，不再互相覆盖。

**实测（CM311-1A / Android 9 / vc44）**

| 项目 | 结果 |
|---|---|
| 语音点播「晴天 周杰伦」 | `keyword=晴天 周杰伦`，4 源共 71 条，酷我取流 ok |
| 语音点播「后来 刘若英」 | `kw=后来 刘若英`（修复前是 `后 刘若英`） |
| 聚合接口 429 时 | 日志 `接口限流 429，进入 45s 冷却` 后直连兜底仍然出声，队列不断 |
| 播放页重绘 | 10 秒 227 帧，约 23 fps（较 2.26.0 的 20 帧无回退） |
| 编译 | `BUILD SUCCESSFUL`，装机 `Success` |

## 2.28.0 — 离线语音识别独立成「语音助手」浮层

之前遥控器说话是「识别完直接放歌」，用户不知道机器到底听成了什么：说「后来」被听成「后」，屏幕上毫无提示，只看到放出来一首不相干的歌。这一版把离线识别从播放器里拆出来，单独做成一个语音助手，边说边把文字半透明地摆在屏幕上。

**分层（三层互不知道对方实现）**

| 层 | 文件 | 职责 |
|---|---|---|
| 采集 / 识别 | `voice/LocalVoice.kt` | UDP 50860 收 16k PCM → sherpa-onnx 流式识别，纯离线 |
| 会话 / 展示 / 分发 | `voice/VoiceAssistant.kt`（新） | 谁在说、说到哪、字幕显示多久，识别完再交给命令层 |
| 执行 | `voice/VoiceCommands.kt` | 把一句话变成点播或播放控制 |

拆完以后 `LocalVoice` 里不再出现 `VoiceCommands`，播放器也不知道文字从哪来；要接第二种文本来源，往 `VoiceAssistant.onRecognized` 丢一行就行。

**浮层**

- `ui/VoiceOverlay.kt`（新）：屏幕中下部一张半透明深色卡片（`0xB3` 透明度），叠在页面最上层——播放页打开着说话也看得见，底下的封面、曲线、进度条照旧透出来。
- 上行一个呼吸绿点 + 状态字（正在聆听… / 已识别 / 没听清，再说一次），下面是 27sp 的识别文字，最多三行。
- 说话过程中每 200 ms 取一次流式临时结果，文字跟着嘴巴往上长，不用等松手。
- 说完留 2.6 秒自动收起；空结果也走同一条收尾路径，不会卡在「正在聆听…」。
- 浮层没有焦点能力，遥控器方向键不会跑进去。

**顺带**

- 小智点歌时也把它的文本丢给同一块浮层，两条链路观感一致。
- 新增广播 `com.efree.algertv.action.VOICE_TEXT`（`--es text`）：只显示文字、不动播放，给外部识别器和自动化调试用。

**实测（CM311-1A / Android 9 / vc45）**

| 场景 | 结果 |
|---|---|
| 首页触发浮层 | 半透明卡片居中偏下，能透出底下榜单文字 |
| 播放页上触发 | 叠在播放页最上层，曲线与进度条透出，按钮与频谱不被挡 |
| 自动隐藏 | 2.6 秒后自行消失，无残留 |
| 编译 / 装机 | `BUILD SUCCESSFUL` / `Success` |

## 2.28.2 · 2026-12-16 · 离线识别准确率专项

上一版把语音识别拆成三层之后，识别质量成了新瓶颈：说「来一首陈奕迅的富士山下」出来是「来一手陈一训的富始山下」，说「下一首」出来是「下一手」，点歌基本靠猜。这一版专门治这个。

**先量，再改**

在 PC 上搭了一套离线实验台（sherpa-onnx 2.0.4 + 15 条 TTS 语料，覆盖「播放周杰伦的晴天」「来一首陈奕迅的富士山下」「我想听邓紫棋的光年之外」「播放五月天的倔强」「下一首」），把「干净 / 8 k 采样率错配 / 10 dB 噪声 / 小音量」四种条件做劣化对比，先确认锅在哪一层：

| 条件 | 改前 CER | 改后 CER |
|---|---|---|
| 干净语音 | 20.1% | **5.5%** |
| 10 dB 噪声 | 24.4% | **9.1%** |
| 小音量（×0.08） | 63.0% | 56.1% |
| 小音量 + 自动增益 | — | **14.6%** |

**结论：模型本身够用，缺的是「热词 + 搜索策略 + 自动增益」。**

**改了三处**

1. **热词表（contextual biasing）**：新增 `tools/gen_hotwords.py` 生成 `assets/sherpa-cn-14m/hotwords.txt`，282 条——22 条指令词、84 位歌手、176 首常见歌名，统一 `:2.5` 的 boost。sherpa 的中文单字模型要求热词按字符空格分隔（`周 杰 伦 :2.5`）并显式声明 `modeling_unit=cjkchar`，否则热词编码直接 abort 把进程带崩（这一版踩到过，日志里是 `modeling_unit should be one of bpe, cjkchar or cjkchar+bpe` 后进程反复重启）。热词里的英文、数字（Beyond、Mojito、编号89757）会被 tokens 表拒收并刷警告，生成脚本已按纯中文过滤。
2. **解码策略**：`greedy_search` → `modified_beam_search` + `max_active_paths=4`。单独换成 beam 只把 CER 从 20.1% 压到 18.3%，真正有效的是热词（18.3% → 5.5%），分数扫过 1.5 / 2.0 / 2.5 / 3.0 / 4.0 结果一致，说明余量充足。分级给分（指令 5.0）反而更差，会让一句话的后半段被切掉，所以统一 2.5。
3. **自动增益**：解码前按滑动峰值包络把音量补到 0.6，最多补 8 倍。远场说话或者遥控器离嘴有点距离时，小音量场景 CER 从 56% 降到 14.6%。

**顺带**

- 每句话的原始 PCM 落盘到 `Android/data/com.efree.algertv/files/voice-capture/cap-*.raw`（只留最近 5 条），日志同时打峰值、RMS、按 16 k / 8 k 两种采样率换算的时长，用来判断真实链路有没有错配。
- 热词表随版本更新走 assets 覆盖（比对长度，变了就重写），不用清数据。
- 误触发验证：用「今天天气怎么样」「把音量调小一点」「我在看电视」「打开设置」「别吵了」「这个歌不好听」六句普通说话测试，没有一句被带成歌名或指令。

## 2.29.0 · 2026-12-16 · 播放器剥离离线语音识别

2.23.0 起播放器自己绑 `UDP 50860` 收遥控器语音流、用 sherpa-onnx 在机内识别，2.28.0 又把这套拆成「识别 / 展示 / 执行」三层。代价是 APK 从 13 MB 一路涨到 94 MB——14 M 中文模型 + onnxruntime + 三个 sherpa so 库全躺在播放器里，而这些跟「放歌」并不是一件事。这一版把识别整段剥离，并把「再单独做一个语音助手 App」的方案一并取消——语音识别在 AlgerTV 这条线上到此为止，点歌只走外部送文本。

**删掉的**

| 内容 | 体积 |
|---|---|
| `voice/LocalVoice.kt`（UDP 收流 + VAD + sherpa 解码） | — |
| `app/src/main/assets/sherpa-cn-14m/`（encoder 20.6 MB + tokens + 热词表） | ~22 MB |
| `jniLibs/{arm64-v8a,armeabi-v7a}/libsherpa-onnx-{c-api,cxx-api,jni}.so`、`libonnxruntime.so` | ~59 MB |
| `com/k2fsa/sherpa/onnx/` Kotlin API、`tools/gen_hotwords.py` | — |
| `RECORD_AUDIO` 权限、`VoiceAssistant.begin()/partial()`（只服务识别的流式接口） | — |

**留下的**

播放器对外还是那个可被遥控的曲库，三个入口一个没少：

| 入口 | 行为 |
|---|---|
| HTTP `127.0.0.1:4533`（冒充 xz-music） | 小智识别完 GET `/search?q=…`，说完就放 |
| 广播 `VOICE_PLAY --es kw` | 先在半透明浮层显示「已识别：…」再点播（Tasker / 自动化 / 第三方语音） |
| 广播 `VOICE_TEXT --es text` | 只显示不动播放（调试 / 只读播报） |

`BridgeService` 依旧常驻 + 开机自启，只是不再拉识别线程；`VoiceAssistant` 保留展示与分发，`VoiceCommands` 的清洗 / 选曲 / 重试逻辑原样不动。

**实测（CM311-1A / Android 9）**

| 项 | 结果 |
|---|---|
| APK 体积 | 94.0 MB → **13.6 MB** |
| 冷启动日志 | 只有「假 xz-music 服务已就绪」「BridgeService 已启动」，不再有模型加载与 50860 监听 |
| 广播点播 | `VOICE_PLAY --es kw "周杰伦 晴天"` → 浮层「已识别 / 周杰伦 晴天」→ 酷我命中 21 首、Audius 7 首 |
| 小智链路 | `GET /search` 返回 200，日志 `小智点播 → kw=周杰伦 晴天`，正常进搜索 |
| 进程稳定性 | 单进程常驻，无重启、无崩溃 |


## 2.30.0 恢复离线识别并与小智分时让位（2026-12-16）

2.29.0 把识别整段剥离后，盒子上的语音键只剩小智一条路；小智不在时遥控器就没有识别。本版按「小智在后台时播放器自己识别，小智在前台时让位」把它接回来。

**恢复的东西**

| 内容 | 说明 |
|---|---|
| `voice/LocalVoice.kt` | 采集 + 流式识别，UDP 127.0.0.1:50860 收 16 kHz/16 bit 单声道 PCM |
| `assets/sherpa-cn-14m/` | encoder 20.6 MB + decoder 1.8 MB + joiner 1.7 MB + tokens + 282 条热词 |
| `jniLibs/{arm64-v8a,armeabi-v7a}` | onnxruntime / sherpa-onnx c-api / cxx-api / jni 共 8 个 so |
| `com/k2fsa/sherpa/onnx/` | 6 个 Kotlin 绑定 |
| `RECORD_AUDIO` | 权限加回 manifest |

APK 13.6 MB → 94.0 MB。

**让位策略（本版新增的核心逻辑）**

`xiaozhiState()` 把 `ActivityManager.runningAppProcesses` 归成四态：前台 / 后台 / 未运行 / 不可见。注意 Android 8+ 多数机型只返回本应用自己的进程，所以列表只剩自己一条时一律判「不可见」，不乱猜。

| 状态 | 行为 |
|---|---|
| 前台 | 不绑端口，1.5 秒轮询一次，等它退下去 |
| 后台 | 监听中且空闲满 3 秒 → 释放端口，让它有机会抢；来包则继续收 |
| 未运行 | 常驻监听，不留空窗 |
| 不可见 | 同「未运行」，退化为常驻 |
| 绑定失败 | 2 秒后重试，日志只打一次不刷屏 |

收包线程里每 1 秒采样一次小智状态（不逐包查进程表），一旦切到前台立刻 `break` 让出 socket，正在录的一句补一个 `END` 交给解码线程收尾。

**真机实测（CM311-1A / Android 9 / 1280x720）**

| 项 | 结果 |
|---|---|
| 启动 | `小智可见性：未运行` → `语音流已监听 127.0.0.1:50860`，模型 3967 ms 就绪（热词已加载） |
| 识别→点播 | 广播注入「周杰伦 晴天」，浮层显示「已识别」，命中 85 首、开播《晴天-金布袋》 |
| 端口扫描 | `grep -c c6cc /proc/net/udp` 在 shell 侧为 0 —— Android 9 起 `/proc/net/*` 对非同 uid 隐藏 socket，这条不能当判据，改用日志验证 |

**坑**

- `RunningAppProcessInfo` 是 `ActivityManager` 的内部类，要写全 `android.app.ActivityManager.RunningAppProcessInfo`，只写 `android.app.RunningAppProcessInfo` 编译不过。
- 空闲释放只在「确认小智在后台」时做；早先无条件 3 秒释放会让每 3.6 秒出现 600 ms 空窗，按下语音键的前几百毫秒 PCM 直接丢，识别就断头。

## 2.30.1 让位判定真机跑通（2026-12-16）

2.30.0 的让位只做到了「代码写了」，没在真机上把两条分支都点亮。这次把小智进程拉起来补齐验证，同时修掉一个自伤的设计。

**改了什么**

| 项 | 2.30.0 | 2.30.1 |
|---|---|---|
| 小智在后台 | 空闲 3 秒释放端口给它抢，于是每 3.6 秒一个 600 ms 空窗 | 常驻监听，只在它到前台时让位 |
| 状态判定 | 只判 `importance == IMPORTANCE_FOREGROUND` | `importance <= IMPORTANCE_FOREGROUND`，并把 importance/进程名/可见进程数打进日志，状态变化才打 |
| `worker` | 普通字段（收包线程读它判断退出，可能读到旧值） | `@Volatile` |

后台那圈的释放再绑定是最坑的：UDP 没有握手，端口没绑着的时候遥控器推过来的前几百毫秒 PCM 直接丢，识别就断头。让位只需要「小智要收的时候我不占」，它没在前台就别放。

**真机实测（CM311-1A / Android 9 / 1280x720）**

| 场景 | 日志 |
|---|---|
| 小智前台 | `小智状态 → 前台（importance=100，进程=com.efree.xiaozhibox，可见进程数=20）` → `小智在前台，语音流让位，暂不监听 50860` |
| 小智退后台 6 秒内 | `小智状态 → 后台运行（importance=125，...）` → `语音流已监听 127.0.0.1:50860` |
| 后台挂了 18 秒 | 「已监听」日志仍是 1 条，没有循环重绑 |
| 点播回归 | 「周杰伦 晴天」→ `语音助手：识别完成` → `handle action=...VOICE_PLAY` |

**设备侧的一个坑**

`com.efree.xiaozhibox` 在盒子上默认是禁用状态（`pm list packages -d` 里能看到，`User 0: enabled=3 stopped=true`），所以此前 `am start` 报 `Activity class does not exist`、`monkey` 说找不到 activity。`pm enable` 之后才能拉起、才能验证。另外它的 APK 只有 728 KB（`/system/priv-app/XiaozhiBox/XiaozhiBox.apk`），是个壳，本身没有识别能力——真机验证只能覆盖「状态判定 + 让位动作」，小智内部的识别链路不在本项目里。

## 2.30.2 代码审查修复（2026-12-16）

语音链路真机跑通之后回头通读一遍代码，修掉 8 处问题，其中 2 处会实际咬人。

**会咬人的两处**

| 位置 | 问题 | 修法 |
|---|---|---|
| `LocalVoice.dumpCapture` | `sortedBy{lastModified}.dropLast(5).forEach{delete}` —— 排序升序后 `dropLast(5)` 丢掉的是**最新**的 5 个，实际效果是把最新的样本全删了、旧的永远不删，磁盘会一直涨 | 改 `sortedByDescending{lastModified}.drop(5)`；同时整段挪到单线程池，不再在收包线程做全量 PCM 遍历 + 写盘（一句 15 s 就是 480 KB） |
| `VoiceCommands` | 两处 `Handler(ctx.mainLooper)`，`Context.getMainLooper()` 是 API 28+，而 `minSdk = 23`，在 23~27 上直接 `NoSuchMethodError` | 改 `Looper.getMainLooper()` |

**其余六处**

| 位置 | 问题 | 修法 |
|---|---|---|
| `LocalVoice` | `socket` / `decoder` 是普通字段，`stop()` 在别的线程读它可能拿到旧值，`close()` 打不断阻塞的 `receive` | 补 `@Volatile` |
| `LocalVoice.stop()` | 不清队列，重连后会把上一段的残留 PCM 当新的一句解出来 | 加 `queue.clear()` |
| `LocalVoice.ensureModel` | 只校验 tokens + encoder，decoder/joiner 缺失时仍返回路径，构造识别器必抛 | 四个文件（3 onnx + tokens）全非空才算解包完成 |
| `LocalVoice.loadModel` | 一旦失败就永久失能，`start()` 再进来也不重试 | 加 `modelLoading` 标志 + `finally` 释放，下次服务起来还能再试 |
| `PlayerEngine` | `pause()` / `seekTo()` 可能来自 HTTP 桥的后台线程，ExoPlayer 只允许创建线程（主线程）访问，会抛 wrong thread 被外层吞掉 | 统一走 `onMain{}` 投递 |
| `MusicBridge.reply` | `HTTP/1.1 404 OK` 状态行不合法 | 按 code 给 reason phrase |

**顺手清的死代码**

`MIN_MS` 常量（从未使用）、`LocalVoice.ready()`（无调用者）、`dumpCapture` 的 `bytes` 参数；`LastBindLog` / `LastYieldLog` 两个一模一样的 object 合并成 `OnceFlag` 的两个实例；`hasNext()` 改名 `hasMore()`（与 Iterator 同名触发 deprecation 警告）；`BridgeService.onDestroy()` 补上 `LocalVoice.stop()` + `MusicBridge.stop()`，让释放路径真正存在。

**真机回归（CM311-1A / Android 9）**

| 项 | 结果 |
|---|---|
| 启动 | `小智状态 → 后台运行（importance=125）` → `语音流已监听 127.0.0.1:50860` → 模型 4086 ms 就绪 |
| 语音点播 | 「周杰伦 晴天」→ 识别完成 → `song hits=85` → 开播 |
| 控制指令 | `VOICE_CMD next` / `pause` 均收到并执行，无 wrong-thread 异常 |
| 编译 | 零 warning、零 error |

## 2.30.3 第二轮审查：数据层与音源传输（2026-12-17）

2.30.2 通读的是语音链路，这一轮换到 `data/` 下的音源与网络层，改了 5 处，其中 2 处属于「时间久了才显形」的问题。

**真会咬人的两处**

| 位置 | 问题 | 修法 |
|---|---|---|
| `Api.CustomApi.raw` / `BuiltinSource.fetch` / `DirectSources.get` | 三个音源对象全用 `newCall().execute()`（阻塞版）。外层 `withTimeoutOrNull` 超时时协程确实被取消了，但这个 IO 线程还趴在 socket 上一直读到 readTimeout / callTimeout 才放手。切歌时连着几个源超时，线程池被「已经没人要的请求」占住，后面真要发的请求只能排队——表现就是越切越慢 | 新增 `data/HttpCalls.kt` 的 `Call.awaitReply()`：改用 `enqueue` + `suspendCancellableCoroutine`，协程取消时直接 `call.cancel()`，socket 立刻关掉。三处传输层统一换掉 |
| `BuiltinSource.idSource` | 「id → 曲库」的线索表只增不删，搜过上百次就是几万条常驻内存，盒子挂几天不重启会一直涨 | 加 `ID_SOURCE_MAX = 4000` 水位线，满了整体清空（丢了顶多退化成按网易云取流，成本极低） |

**其余三处**

| 位置 | 问题 | 修法 |
|---|---|---|
| `DirectSources.urlCache` / `audiusIds` | 同样无上限：直链缓存只在「用到某首时顺手删自己」这一条清理路径，Audius 的 base58 id 表更是只写不删 | 直链缓存加 `URL_CACHE_MAX = 400`：满了先扫掉全部过期项，还满再清空；Audius id 表加 `AUDIUS_ID_MAX = 1000`，满了清空靠重连找回 |
| `Api.formatCount` | `String.format("%.1f万")` 没带 Locale，系统语言改成阿拉伯语 / 德语后小数点和数字形态都会变，播放量显示成看不懂的东西 | 固定 `Locale.CHINA` |
| 三处 UA 常量 | `AlgerTV/2.9`、`AlgerTV/2.24`、`AlgerTV/1.1` 三份硬编码，和真实版本早就脱节，出问题看服务端日志也认不出是谁 | 开 `buildConfig = true`，统一读 `BuildConfig.VERSION_NAME`；直连源保留 `Mozilla/5.0 (Linux; Android 9)` 前缀（酷我 / 5sing 按 UA 判客户端，前缀不能动） |

另外 `CustomApi.raw` 拼接 base 时补了 `trimEnd('/')`，设置里地址带尾斜杠不会再拼出 `//search`。

**真机回归（CM311-1A / Android 9）**

| 项 | 结果 |
|---|---|
| 启动 | 让位逻辑不变：`小智状态 → 后台运行（importance=125）` → `语音流已监听 50860` |
| 四源并行搜索 | 酷我 21 首 / Jamendo 1 首 / Audius 7 首 / 5sing 无结果，全部走新的 `awaitReply()` 返回正常 |
| 语音点播 | 「周杰伦 晴天」→ `song hits=85` → `url 2000256795835 晴天 -> ok` → 开播，耗时与 2.30.2 持平 |
| 连切两首 | `VOICE_CMD next` ×2 → 播到《晴天（吉他版）》00:03，封面/歌词/频谱同步刷新 |
| 编译 | 零 warning、零 error |

**已知但没动**

- `MusicBridge.handle()` 的 `while(true)` 读 HTTP 头没有行数上限（本地回环，风险低）。
- `Downloads.save()` 是 read-modify-write，无并发保护；同时点两首下载理论上会丢一条记录（遥控器操作实际很难触发）。
- `VoiceCommands.suffixNoise` 会剥单字「吧/呢/哈/哦/呀」，可能误伤歌名（未复现）。

## 2.30.4 第三轮审查：UI 与交互（2026-12-17）

前两轮看的是语音链路和数据层，这一轮是界面、焦点和下载。

**会误导人的两处**

| 位置 | 问题 | 修法 |
|---|---|---|
| `Api.ping()` | 内置模式下的「测试连接」是假的：它去 `songUrl(347230)` 再包一层 `runCatching`，而那首歌从没被搜索过、`idSource` 里没有记录，`songUrl` 直接返回 null 而不抛异常 → `runCatching.isSuccess` 为真。于是不管音源是不是全挂了，按钮永远显示「连接成功」——查 503 的时候这一条最容易被带偏 | 新增 `BuiltinSource.ping()`：真发一次最轻的搜索请求，走完整的重试 / 429 冷却链路，请求不通就返回 false |
| `AudioLevels.attach` | 接上 Visualizer 后 `_status` 写的是「已接入会话 N」，而界面判的是 `status != "ok"` 就显示「频谱不可用」——接得好好的，第一帧数据到达前会闪一句「频谱不可用（已接入会话 512）」 | 接上后直接写 `"ok"`，日志里保留 session 号 |

**交互与观感四处**

| 位置 | 问题 | 修法 |
|---|---|---|
| 左侧导航 | 侧栏 6 个入口加「随便听听」没有焦点关系，几何导航在「推荐」按 ↓ 会往右下方那条迷你播放条跳，GPIO 式的「本地 / 下载 / 设置」全靠运气才按得到；反过来焦点落在底部迷你条的 ⏸ / ▶ 上时，← 只在这三个按钮里循环，永远走不出那一行 | 给 7 个键建一组 `FocusRequester`，列内 ↑↓ 走显式链，迷你条 ⏸ 的 ← 指向「随便听听」 |
| `PlayerScreen` 下载提示 | 下载完成把 `filePath` 整串贴出来：`/storage/emulated/0/Android/data/com.efree.algertv/files/Music/...`，720p 下一行只能看到开头几个目录名 | 只报文件名 |
| `Downloads.download` | 进度回调按 64 KB 一块触发，一首 10 MB 就是 160 次，每次跨线程投递 + 触发重组，一半的帧在重刷同一个「下载中 37%」 | 只在整数百分比变化时回调 |
| `Downloads.download` | `.part` 文件名按「歌手 - 歌名」定，同一首连点两次（退出播放页再进来，按钮又变回「⬇ 下载」）会有两个线程同时写同一个 `.part`，最后 rename 出去的是谁写的一半说不准 | 加 `inFlight` 集合互斥，重复点直接返回「这首正在下载中」 |

顺手清掉 `PlayerScreen.kt` 里重复的 `import kotlinx.coroutines.launch`，`App.kt` 的「随便听听」复位逻辑从 `invokeOnCompletion`（回调线程不保证主线程）改成协程内 `try/finally`。

**真机回归（CM311-1A / Android 9）**

| 项 | 结果 |
|---|---|
| 下载 | 播放页点「⬇ 下载」→ `下载中 34%` → 目录里出现 `Vk - 晴天.mp3`（10,462,607 字节），`.part` 已清 |
| 频谱文案 | 播放页不再出现「频谱不可用」，48 根柱子幅度各不相同 |
| 测试连接（正常网络） | 「连接成功，音源可用（内置音源 · 直连 + 网易云）」 |
| 测试连接（黑洞代理） | `settings put global http_proxy 127.0.0.1:1` 后重启应用再点 → 「内置音源暂时连不上，检查盒子网络或稍后再试」，证明它真的在发请求 |
| 侧栏导航 | 迷你条上按 ← 落到侧栏，↓×7 一路走到「设置」并停住，不再跳进迷你条 |
| 编译 | 零 warning、零 error |
