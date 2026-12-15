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
