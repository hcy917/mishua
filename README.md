# 咪刷

基于 [Miuix](https://github.com/compose-miuix-ui/miuix) 的安卓抖音网页版刷视频客户端。

> 这是一个独立实现的 Android 学习项目，与抖音官方无关。请仅用于学习和个人研究，遵守平台服务条款，不要用于高频抓取、绕过访问控制或批量搬运内容。
>
> **v0.1.3（未测试）**：本版包含登录、搜索和评论相关修复，均尚未在真实登录账号下完成端到端验证；详见下方“v0.1.3 未测试修复”。

![首页](docs/feed.png)

## 功能

- 上下滑动切换推荐视频；接近底部自动加载下一页，右上角刷新按钮换一批。
- 竖屏视频铺满画面，横屏视频按比例完整显示，避免过度裁切。
- 每个 Pager 页面各自持有 ExoPlayer/PlayerView，视频、右侧操作栏和底部信息都在页面内部，随页面上移/下移；只有当前激活页播放。
- 点按视频暂停/继续，静音开关，进入后台自动暂停。
- 右侧操作栏：点头像进入作者页；点赞；打开评论面板；系统分享；静音切换。
- 设置页：匿名游客、登录新账号、在已保存账号间切换、删除账号。登录页是内嵌的抖音网页，使用桌面 UA 打开，滑块验证码和人机验证框会直接在网页中显示。
- 账号 Cookie 保存在本机（`SharedPreferences`），不发送到第三方；切换账号会清掉当前页面的 Cookie/localStorage 后重建会话；所选账号登录失效时回退匿名会话。
- 点赞、发评论和查看评论回复需要登录：未登录时点赞会进入登录流程，评论区显示“登录后参与评论”；匿名用户仍可浏览顶级评论，回复入口会显示“登录后查看 N 条回复”。
- 评论区：分页加载、关闭、发表顶级评论；展示评论作者、内容、时间、点赞数和回复数；回复线程默认折叠，登录后可展开、加载更多和收起。
- 作者页：展示头像、昵称、抖音号、简介、关注/粉丝/获赞/作品数，以及投稿视频网格。点击网格中的视频进入该作者的视频流，可继续上下滑；底部音乐行替换为「当前视频序号/作品总数」。
- 顶部“关注/朋友”仍为占位标签；加载中、加载失败、播放失败有独立提示和重试入口。
- 搜索：顶部搜索图标进入视频搜索（需登录）；结果以两列网格展示标题、作者、点赞数和时长，点击进入搜索结果视频流，继续上下滑，底部显示当前视频序号/总数。
- 暗色主题和主要控件使用 Miuix，播放使用 Media3/ExoPlayer，图片加载使用 Coil。

| 作者页 | 作者视频流 |
| --- | --- |
| ![作者页](docs/author.png) | ![作者视频流](docs/author-videos.png) |

| 设置 | 评论区 | 搜索（需登录） |
| --- | --- | --- |
| ![设置](docs/settings.png) | ![评论区](docs/comments.png) | ![搜索](docs/search.png) |

## 工作方式

### 取流与会话

抖音网页版接口需要页面安全 SDK 动态生成 `a_bogus`、`uifid`、`timestamp`、`x-secsdk-web-signature` 等参数，并且依赖同一浏览器会话里的 `localStorage` 密钥和 Cookie。

App 不移植这套签名算法，而是：

1. 在 App 内容后面放一个隐藏的 WebView，打开 `https://www.douyin.com/`；
2. 等待页面自己的 JavaScript 安全 SDK 完成会话初始化；
3. 通过 JS bridge 在页面同源上下文里执行 `fetch`，让页面运行时自动补签名；
4. 页面把响应精简成 App 需要的 JSON，经 bridge 回传；
5. Kotlin 用 `FeedJsonParser` 解析。

`DouyinWebSigner` 现在是一个通用请求层，支持同源 GET、`application/x-www-form-urlencoded` POST、超时与空响应重试，以及 Cookie 切换。当前使用的接口：

- 推荐流：`GET /aweme/v1/web/tab/feed/`
- 登录探测：`GET /aweme/v1/web/user/profile/self/`（匿名返回 `status_code=8`、`user=null`；登录以 `status_code==0 && user!=null` 判定）
- 作者资料：`GET /aweme/v1/web/user/profile/other/`
- 作者作品：`GET /aweme/v1/web/aweme/post/`
- 评论列表：`GET /aweme/v1/web/comment/list/`
- 评论回复：`GET /aweme/v1/web/comment/list/reply/`（当前需登录后使用；匿名请求实测返回空响应）
- 视频搜索：`GET /aweme/v1/web/general/search/single/`（当前需登录后使用；匿名请求返回 `status_code=2483`）
- 点赞/取消点赞：`POST /aweme/v1/web/commit/item/digg/`
- 发表评论：`POST /aweme/v1/web/comment/publish`

签名 WebView 不承担播放；视频/图片请求会被拦截，避免与播放器和图片库重复拉取。

### 播放地址

推荐/作者接口里的 `video.play_addr.url_list` 直链可能对非浏览器客户端返回 403。实测 `https://www.douyin.com/aweme/v1/play/?video_id=...` 会 302 到刷新后的播放地址并返回 MP4，因此优先选择该地址，直链只作为 fallback。ExoPlayer 使用桌面 UA、`Referer: https://www.douyin.com/` 并允许跨协议重定向。

### 账号与登录

- `AccountStore` 用 `douyin_accounts` SharedPreferences 保存账号列表和当前账号 id；每个账号包含 uid、sec_uid、昵称、头像和 Cookie。
- `LoginScreen` 创建一个可见的 WebView，使用桌面 Chrome UA 打开抖音电脑版登录页，等待用户完成网页登录/验证；检测到登录 Cookie 后用 `profile/self` 验证，并保存账号。
- `AppRoot` 负责在 Home / Search / SearchVideos / Settings / Login / Author / AuthorVideos 之间导航，以及切换账号时的清理、Cookie 注入、会话重建和匿名回退。
- 关键登录 Cookie：`sessionid`、`sessionid_ss`、`sid_tt`。

### 关键实现

| 文件 | 作用 |
| --- | --- |
| [AppRoot.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/AppRoot.kt) | 应用级会话、账号、导航，管理作者预加载与搜索路由 |
| [DouyinWebSigner.kt](app/src/main/java/com/tedangi/douyinmiuix/data/DouyinWebSigner.kt) | 隐藏 WebView、JS bridge、通用 GET/POST、Cookie 切换、超时重试 |
| [AccountStore.kt](app/src/main/java/com/tedangi/douyinmiuix/data/AccountStore.kt) | 多账号与 Cookie 本地持久化 |
| [FeedJsonParser.kt](app/src/main/java/com/tedangi/douyinmiuix/data/FeedJsonParser.kt) | 解析推荐流、搜索、作者资料/作品、评论、点赞和评论发布响应 |
| [FeedModels.kt](app/src/main/java/com/tedangi/douyinmiuix/data/FeedModels.kt) | `FeedVideo`、`FeedPage`、`SearchPage`、作者/评论模型、数量/时长格式化 |
| [FeedUiState.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/FeedUiState.kt) | 推荐流首次加载、刷新、分页、错误重试和过期结果保护 |
| [FeedContent.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/FeedContent.kt) | `VideoPager`/`VideoPage`、每页播放器、Miuix 顶部栏/右侧栏/底部信息、评论弹层入口 |
| [CommentSheet.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/CommentSheet.kt) | 评论分页、登录门槛、评论输入/发送、默认折叠的回复线程 |
| [AuthorFeedState.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/AuthorFeedState.kt) | 作者作品分页与过滤、资料加载、预加载完成状态 |
| [AuthorScreen.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/AuthorScreen.kt)、[AuthorVideosScreen.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/AuthorVideosScreen.kt) | 作者资料/作品网格与作者视频流 |
| [SearchScreen.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/SearchScreen.kt)、[SearchVideosScreen.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/SearchVideosScreen.kt)、[SearchState.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/SearchState.kt) | 视频搜索输入/结果网格、搜索视频流与登录门槛 |
| [SettingsScreen.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/SettingsScreen.kt)、[LoginScreen.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/LoginScreen.kt) | 账号管理与内嵌登录/验证网页 |
| [HomeScreen.kt](app/src/main/java/com/tedangi/douyinmiuix/ui/HomeScreen.kt) | 推荐流与顶部栏 |

## 构建

需要：

- JDK 17
- Android SDK Platform 37.2（API 37 minor 2），Build Tools 37.0.0，Platform Tools
- 支持 AGP 9.5 的 Android Studio（使用命令行则不需要 Android Studio）

Android Studio 打开仓库根目录，等待同步完成后运行 `app` 即可。

命令行：

```bash
./gradlew :app:assembleDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。工程自带 Gradle Wrapper（9.9.4），首次执行会下载 Gradle 发行包。

发行版：

```bash
./gradlew :app:assembleRelease
```

产物在 `app/build/outputs/apk/release/app-release.apk`。

本机命令行构建时，为了使用仓库内的 `.build/android-sdk` 并避开只读 HOME 缓存：

```bash
env -u ANDROID_PREFS_ROOT -u ANDROID_SDK_HOME \
  ANDROID_USER_HOME="$PWD/.build/android-home" \
  GRADLE_USER_HOME="$PWD/.build/gradle-home" \
  XDG_DATA_HOME="$PWD/.build/xdg-data" \
  XDG_CACHE_HOME="$PWD/.build/xdg-cache" \
  JAVA_HOME=/usr/lib/jvm/java-17-openjdk \
  ./gradlew --no-daemon --console=plain :app:assembleDebug
```

`ANDROID_PREFS_ROOT` 和 `ANDROID_USER_HOME` 同时存在且路径不同会导致 AGP 报 `AndroidLocationsException`，所以上面的命令会先移除已废弃的 `ANDROID_PREFS_ROOT`/`ANDROID_SDK_HOME`。

安装到设备：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
# 发行版
adb install -r app/build/outputs/apk/release/app-release.apk
```

当前 debug 与 release 都使用 `signingConfigs.local` 的本地测试 keystore（`keystore/douyin-miuix.jks`），仅供本机调试/内测；正式分发前请替换为自己的签名配置。release 当前关闭了代码优化（`optimization.enable = false`），以保持与 debug 一致的行为。

## 使用

1. 启动“咪刷”，等待“正在准备抖音会话”；首次启动需要预热抖音网页会话。
2. 上下滑动切换推荐视频；点视频暂停/继续；右上角刷新按钮换一批。
3. 右上角齿轮进入设置：可选择匿名游客、登录新账号、切换/删除账号。登录页内嵌抖音网页，验证码/人机验证会在网页中显示；出现错误时可在网页中重试。
4. 未登录时点赞、发表评论或展开评论回复会触发登录流程；顶级评论可以直接浏览，点“去登录”也能进入登录。评论回复默认折叠，登录后可展开并加载更多。
5. 点击视频右侧头像或作者名进入作者页，再点击“投稿视频”网格中的任意视频进入该作者视频流；底部显示“序号/作品总数”。
6. 顶部放大镜进入搜索（需登录）；输入关键词查看视频结果，点击结果进入搜索视频流，底部显示“序号/总数”。
7. 顶部“关注/朋友”目前仍是占位标签。

## v0.1.3 未测试修复

以下改动尚未用真实登录账号完成端到端验证，仅供测试，请以实际使用结果为准：

- 登录：补齐 `profile/self` 的网页端参数；登录成功后优先沿用登录 WebView 的 Cookie 完成会话切换，减少二次切换导致的超时回退；登录验证重试只绑定 `sessionid`、`sessionid_ss`、`sid_tt` 身份变化。
- 搜索：修正 `enable_history`、`need_filter_settings` 参数，并附带搜索页 referrer；识别抖音人机验证 `verify_check`，给出明确提示而不是返回空结果。
- 一级评论：补齐 `item_type`、`whale_cut_token`、`cut_version`、`rcFT`、`insert_ids`、`pc_img_format` 等请求字段。
- 二级回复：回复请求附带视频页 referrer；展开时先使用一级评论自带的 `reply_comment` 预览，单条回复可直接显示，多条回复仍请求接口并在失败时保留预览与重试入口。

**验证状态**：v0.1.3 release 已构建通过，并在测试设备上安装、启动无崩溃；但仅完成了构建与安装启动检查，以上修复未经真实登录账号端到端验证，搜索仍可能触发人机验证，回复接口仍可能返回空响应。

## 已做过的验证

- 在 Android 17（API 37）x86_64 设备/模拟器（Droidloom）上实测：隐藏 WebView 签名、推荐流加载、每页播放器随 Pager 切换、暂停/继续、静音、刷新、匿名点赞触发登录、匿名评论加载（真实视频评论示例：评论 2817 / 108 条）、设置页匿名状态、登录页进入与验证码网页渲染。
- 登录页桌面 UA：通过 WebView DevTools 实测，登录页 WebView 与隐藏签名 WebView 的 `navigator.userAgent` 均为 `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36`，登录页显示“抖音精选电脑版”页面。
- 评论回复：默认折叠、登录后可展开/加载更多/收起，以及加载中和失败重试 UI 已实现。匿名状态下接口 `/aweme/v1/web/comment/list/reply/` 多次返回 HTTP 200 空响应且 JS 请求挂起，因此匿名时入口显示“登录后查看 N 条回复”；已实测点击该入口会进入登录页，不再发起回复请求或等待超时。真实登录账号下的回复加载尚未验证。
- 作者页：预加载 workaround 后，点击头像直接显示作者网格；当前页大小为 100 时，作者 @简易绘画家（作品数 77）首屏加载 37 个视频，作者视频流可上下滑，底部序号从 1/77 → 2/77 递增。
- 成功登录、多账号切换、点赞成功/取消点赞、发布评论、评论点赞以及登录后的评论回复加载尚未在真机上用真实登录账号验证；测试设备上滑块验证码一度返回网络错误 `[5100]`，因此这些链路目前只能确认 UI/接口调用与登录门槛。
- 作者作品第二页在匿名页面上下文中多次返回 `200 + {"status_code":0}`（无 `aweme_list`），未验证登录后是否可分页。
- 测试设备为 Droidloom 桌面式窗口，App 默认以 freeform 打开，截图/部分帧偶尔延迟呈现；测试时通过 `am task resize` 扩到 768×1000 并 `input keyevent 224` 唤醒。不能把这种平台帧延迟当成 App 布局问题。
- 未做长时间稳定性、弱网/断网验证；录屏未能抓到上下滑中间帧，动画结论主要来自代码结构（页内播放器）和实际切页结果。
- 搜索：已实现顶部搜索入口、登录门槛、去登录导航与返回，debug/release 构建成功并安装（v0.1.2）；测试设备没有已登录账号，匿名搜索接口返回 `status_code=2483`，因此真实搜索输入、结果网格、搜索结果视频流及底部序号/总数尚未验证。

## 已知限制

- 只实现推荐流、设置/账号、评论、点赞、作者视频流和登录态视频搜索；关注流、朋友流等尚未实现。
- 视频搜索需要登录；测试设备没有已登录账号，匿名搜索请求返回 `status_code=2483`。真实登录后的搜索响应、结果总数/分页字段尚未验证；接口若没有 `total` 字段，搜索视频流的总数使用已加载视频数兜底。
- 匿名访问作者作品时第二页经常为空，且 `aweme_count` 包含图文作品；作者页会过滤图文（`media_type==4`），作者视频流的“总数”目前使用作品数，可能出现序号/总数与纯视频数量不一致，且看不到第一页之后的作品。
- 评论区支持读取顶级评论、发表顶级评论和默认折叠的回复线程展示；暂未实现发布回复和评论点赞 UI。匿名请求回复接口在测试环境中返回空响应，因此当前匿名状态只显示登录入口，登录后真正加载回复尚待验证。
- 依赖抖音网页版匿名/登录接口与 WebView 运行时签名；网页改版、风控变化或额度用尽可能导致空响应或验证失败。
- 推荐视频/作者视频的播放地址会过期；当前在播放失败时提供重试和换一批。
- 隐藏 WebView 会保留一份桌面网页的运行时内存开销；登录页为可见的独立 WebView，不共享隐藏签名 WebView 的 Cookie 权威状态，切换时由 `AccountStore` 注入。
- 仅竖屏；主题固定为深色；debug 与 release 均做过安装启动验证，但 release 使用本地测试签名，正式发布前需替换为正式签名。

## 工程说明

- AGP 9.5.3，Kotlin Compose 插件 2.5.0，compileSdk 37.2，minSdk 24，targetSdk 37
- Miuix `miuix-ui-android` 0.9.5-rc06，`miuix-icons-symbol-android` 0.9.5-rc06（图标符号包需显式声明，Miuix UI 仅以 runtime 依赖引入）
- Media3 `media3-exoplayer` / `media3-ui` 1.11.2，Coil 3.7.0
- 无账号数据上传；账号 Cookie 存在本机 SharedPreferences
