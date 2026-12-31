# Flutter 版接口调研与取舍

以下是查阅的 GitHub 项目与公开文档，不代表逐一部署验收，也不作为运行时依赖。各项目报告的匿名可用性并不一致。没有复制旧 Kotlin API、移植签名算法或内置公共演示密钥。

|来源|对本项目的具体影响|
|---|---|
|[DouyinPlus](https://github.com/watermeko/douyinplus)|Flutter 竖向 PageView、站点登录与播放器分离，评论弹出时暂停。|
|[douyin_desktop](https://github.com/zhaokelei/douyin_desktop)|推荐批次可能很短；控制条订阅播放位置，封面限制解码尺寸，错误不输出地址。|
|[Doyin](https://github.com/DaBai0gh/Doyin)|将数据源和视图拆开，限制播放器数量，写入失败不能显示为成功。|
|[douyin_ui](https://github.com/aniface-satar/douyin_ui)|常驻会话与播放解耦，区分网页读写能力；不使用该项目的模拟数据。|
|[hujinhao123/douyin-api](https://github.com/hujinhao123/douyin-api/blob/c4b3e5de8fa13feea28aae0545f70dfed1f3fec2/docs/api.md)|可选服务协议：Bearer、items、游标、独立搜索和作者列表、回复需带作品 ID、写入确认与幂等键。|
|[DTK](https://github.com/Evil0ctal/Douyin_TikTok_Download_API/blob/main/src/dtk/platforms/douyin/endpoints.py)|核对作品、评论及推荐路径；区分定义过的路径与实际已注册的服务能力，不连接公共演示站。|
|[F2](https://github.com/Johnserf-Seed/f2/blob/main/f2/apps/douyin/api.py)|区分用户作品、个性化推荐和关联内容，按接口分别处理页码和游标。|
|[mafqla/douyin-api](https://github.com/mafqla/douyin-api/blob/main/docs/video-api.md)|推荐与精选不是同一请求，空响应和需要验证不等于没有作品。|
|[DouYin_Spider](https://github.com/cvv-cat/DouYin_Spider)|评论与多级回复、用户主页与视频作品分开请求；不将账号凭证写入项目。|
|[douyin-feed-app](https://github.com/ahov520/douyin-feed-app)|登录使用官方页面而非自行发短信；测试匿名话题和音乐列表均为空，不能用作可靠后备。|
|[douyin-api-capture](https://github.com/yidai2024/douyin-api-capture)|核对精选模块使用 POST 和 refresh_index，与普通推荐独立。|
|[dart_simple_live](https://github.com/xiaoyaocz/dart_simple_live/pull/904)|参考对不同响应嵌套和缺字段的处理，不把直播 API 当成视频推荐。|
|[douyin_feed_plugin](https://github.com/grantsamuel72-cmd/douyin_feed_plugin)|当前和下一条保留解码器，其余释放；不引入本地视频代理。|
|[PiliPlus](https://github.com/bggRGjQaUbCoE/PiliPlus/blob/main/lib/pages/home/view.dart)|界面参考：44 高搜索胶囊、可滑动居中标签、首页列表保活、Material 主题和账户入口。针对抖音业务调整栏目及右上角入口。|
