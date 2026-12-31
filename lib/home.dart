import 'package:cached_network_image/cached_network_image.dart';
// ignore: deprecated_member_use
import 'package:flutter/material.dart' hide Clip;

import 'dart:ui' as ui show Clip;

import 'model.dart';

class Home extends StatefulWidget {
  const Home({
    super.key,
    required this.store,
    required this.play,
    required this.search,
    required this.settings,
    required this.author,
  });
  final Store store;
  final void Function(List<Clip>, int, Future<void> Function()?) play;
  final void Function(String) search;
  final VoidCallback settings;
  final void Function(Clip) author;

  @override
  State<Home> createState() => _HomeState();
}

class _HomeState extends State<Home> with SingleTickerProviderStateMixin {
  late final TabController tabs = TabController(length: 4, vsync: this)
    ..addListener(_selectTab);
  int section = 0;
  int selected = 0;
  String? library;
  final visited = <String>{'recommend'};
  Store get store => widget.store;

  @override
  void dispose() {
    tabs.dispose();
    super.dispose();
  }

  void _open(String key) {
    if (!store.configured || !visited.add(key)) return;
    if (key == 'trends') {
      if (store.trends.isEmpty) store.loadTrends();
    } else {
      final feed = store.feed(key);
      if (feed.items.isEmpty && !feed.loading) feed.load();
    }
  }

  void _selectTab() {
    if (selected == tabs.index) return;
    setState(() => selected = tabs.index);
    if (selected == 1) _open('featured');
    if (selected == 2) _open('trends');
  }

  void _navigate(int index) {
    setState(() {
      section = index;
      library = null;
    });
    if (index == 1) _open('following');
  }

  void _watch() {
    final key = section == 1
        ? 'following'
        : section == 0 && selected == 1
            ? 'featured'
            : 'recommend';
    final feed = store.feed(key);
    final local = library ?? (section == 0 && selected == 3 ? '稍后看' : null);
    final list = local == null
        ? feed.items
        : local == '历史记录'
            ? store.history
            : store.later;
    if (list.isNotEmpty) {
      widget.play(
        local == null ? list : List.of(list),
        0,
        local == null ? feed.load : null,
      );
    } else if (!store.configured) {
      widget.settings();
    } else {
      ScaffoldMessenger.of(context)
        ..hideCurrentSnackBar()
        ..showSnackBar(const SnackBar(content: Text('暂无可播放的视频')));
    }
  }

  Widget _header(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.fromLTRB(14, 8, 10, 4),
      child: Row(
        children: [
          Semantics(
            label: '我的',
            button: true,
            child: InkWell(
              customBorder: const CircleBorder(),
              onTap: () => _navigate(2),
              child: _avatar(store.avatar, 38),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Material(
              color: colors.surfaceContainerHighest,
              borderRadius: BorderRadius.circular(24),
              clipBehavior: ui.Clip.antiAlias,
              child: InkWell(
                onTap: () => widget.search(''),
                child: SizedBox(
                  height: 44,
                  child: Row(
                    children: [
                      const SizedBox(width: 14),
                      Icon(
                        Icons.search_rounded,
                        size: 22,
                        color: colors.onSurfaceVariant,
                      ),
                      const SizedBox(width: 8),
                      Expanded(
                        child: Text(
                          '搜索抖音视频',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(color: colors.onSurfaceVariant),
                        ),
                      ),
                      const SizedBox(width: 10),
                    ],
                  ),
                ),
              ),
            ),
          ),
          const SizedBox(width: 8),
          InkWell(
            onTap: _watch,
            borderRadius: BorderRadius.circular(14),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(
                    Icons.smart_display_rounded,
                    size: 26,
                    color: colors.primary,
                  ),
                  Text(
                    '刷视频',
                    style: TextStyle(
                      fontSize: 11,
                      fontWeight: FontWeight.w600,
                      color: colors.primary,
                    ),
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _connection() => _Notice(
        icon: Icons.link_off_rounded,
        title: '尚未连接',
        message: '在设置中配置连接后，就能浏览视频了',
        action: '前往设置',
        onTap: widget.settings,
      );

  Widget _feed(String key) {
    if (!store.configured) return _connection();
    if (!visited.contains(key)) return const SizedBox.shrink();
    final feed = store.feed(key);
    return ListenableBuilder(
      listenable: feed,
      builder: (context, _) {
        if (feed.items.isEmpty) {
          if (feed.loading) {
            return const Center(child: CircularProgressIndicator());
          }
          return _Notice(
            icon: feed.error == null
                ? Icons.video_library_outlined
                : Icons.cloud_off_rounded,
            title: feed.error == null
                ? (key == 'following' ? '暂无关注动态' : '暂无视频')
                : '加载失败',
            message: feed.error,
            action: '重新加载',
            onTap: feed.refresh,
            settings: feed.error == null ? null : widget.settings,
          );
        }
        return VideoGrid(
          key: PageStorageKey(key),
          store: store,
          items: feed.items,
          onTap: (index) => widget.play(feed.items, index, feed.load),
          onAuthor: widget.author,
          refresh: feed.refresh,
          more: feed.hasMore ? feed.load : null,
          loading: feed.loading,
          error: feed.error,
        );
      },
    );
  }

  Widget _local(String name) {
    final history = name == '历史记录';
    final items = history ? store.history : store.later;
    if (items.isEmpty) {
      return _Notice(
        icon: history ? Icons.history_rounded : Icons.watch_later_outlined,
        title: history ? '还没有观看记录' : '稍后看还是空的',
        message: history ? '看过的视频会出现在这里' : '点击视频卡片上的「⋮」添加视频',
      );
    }
    return VideoGrid(
      key: PageStorageKey(name),
      store: store,
      items: items,
      onTap: (index) => widget.play(List.of(items), index, null),
      onAuthor: widget.author,
    );
  }

  Widget _hot(BuildContext context) {
    if (!store.configured) return _connection();
    if (store.trends.isEmpty) {
      if (store.trendError == null) {
        return const Center(child: CircularProgressIndicator());
      }
      return _Notice(
        icon: Icons.cloud_off_outlined,
        title: '热榜加载失败',
        message: store.trendError,
        action: '重试',
        onTap: store.loadTrends,
        settings: widget.settings,
      );
    }
    final colors = Theme.of(context).colorScheme;
    return RefreshIndicator(
      onRefresh: store.loadTrends,
      child: ListView.builder(
        key: const PageStorageKey('trends'),
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(12, 8, 12, 24),
        itemCount: store.trends.length + 1,
        itemBuilder: (context, i) {
          if (i == 0) {
            return ListTile(
              leading: Icon(
                Icons.local_fire_department_rounded,
                color: colors.error,
              ),
              title: const Text(
                '实时热榜',
                style: TextStyle(fontWeight: FontWeight.bold),
              ),
              trailing: IconButton(
                onPressed: store.loadTrends,
                tooltip: '刷新',
                icon: const Icon(Icons.refresh_rounded),
              ),
            );
          }
          final word = store.trends[i - 1];
          return ListTile(
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(16),
            ),
            leading: SizedBox(
              width: 26,
              child: Text(
                '$i',
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 18,
                  fontStyle: FontStyle.italic,
                  fontWeight: FontWeight.w800,
                  color: i <= 3
                      ? const [
                          Color(0xfff44962),
                          Color(0xffff793f),
                          Color(0xffe8a320),
                        ][i - 1]
                      : colors.outline,
                ),
              ),
            ),
            title: Text(word),
            trailing: Icon(
              Icons.north_west_rounded,
              size: 17,
              color: colors.outline,
            ),
            onTap: () => widget.search(word),
          );
        },
      ),
    );
  }

  Widget _profile(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    if (library != null) {
      return Column(
        children: [
          ListTile(
            leading: BackButton(
              onPressed: () => setState(() => library = null),
            ),
            title: Text(library!),
          ),
          Expanded(child: _local(library!)),
        ],
      );
    }
    Widget entry(IconData icon, String title, VoidCallback tap, [int? count]) =>
        ListTile(
          leading: Icon(icon, color: colors.primary),
          title: Text(title),
          trailing: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (count != null) Text('$count'),
              const SizedBox(width: 6),
              const Icon(Icons.chevron_right_rounded),
            ],
          ),
          onTap: tap,
        );
    return ListView(
      padding: const EdgeInsets.all(16),
      children: [
        Container(
          padding: const EdgeInsets.all(20),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(24),
            gradient: LinearGradient(
              colors: [colors.primaryContainer, colors.secondaryContainer],
            ),
          ),
          child: Row(
            children: [
              _avatar(store.avatar, 64),
              const SizedBox(width: 16),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      store.nickname.isEmpty ? '咪刷用户' : store.nickname,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: Theme.of(context).textTheme.titleLarge?.copyWith(
                            fontWeight: FontWeight.bold,
                            color: colors.onPrimaryContainer,
                          ),
                    ),
                    if (!store.configured)
                      TextButton(
                        onPressed: widget.settings,
                        child: const Text('配置连接'),
                      ),
                  ],
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 16),
        Card(
          elevation: 0,
          clipBehavior: ui.Clip.antiAlias,
          color: colors.surfaceContainerLow,
          child: Column(
            children: [
              entry(
                Icons.history_rounded,
                '历史记录',
                () => setState(() => library = '历史记录'),
                store.history.length,
              ),
              entry(
                Icons.watch_later_outlined,
                '稍后看',
                () => setState(() => library = '稍后看'),
                store.later.length,
              ),
              const Divider(height: 1, indent: 16, endIndent: 16),
              entry(Icons.settings_outlined, '设置', widget.settings),
            ],
          ),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
        listenable: store,
        builder: (context, _) {
          final active = section == 1
              ? 'following'
              : section == 0
                  ? const ['recommend', 'featured', 'trends', 'later'][selected]
                  : 'later';
          if (store.configured &&
              active != 'later' &&
              !visited.contains(active)) {
            WidgetsBinding.instance.addPostFrameCallback((_) {
              if (mounted) {
                _open(active);
                setState(() {});
              }
            });
          }
          return PopScope(
            canPop: library == null,
            onPopInvokedWithResult: (didPop, result) {
              if (!didPop && library != null) setState(() => library = null);
            },
            child: Scaffold(
              body: SafeArea(
                bottom: false,
                child: Column(
                  children: [
                    _header(context),
                    Expanded(
                      child: IndexedStack(
                        index: section,
                        children: [
                          Column(
                            children: [
                              TabBar(
                                controller: tabs,
                                isScrollable: true,
                                tabAlignment: TabAlignment.center,
                                dividerColor: Colors.transparent,
                                indicatorSize: TabBarIndicatorSize.label,
                                indicatorWeight: 3,
                                labelStyle: const TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.bold,
                                ),
                                unselectedLabelStyle: const TextStyle(
                                  fontSize: 15,
                                  fontWeight: FontWeight.w500,
                                ),
                                tabs: const [
                                  Tab(text: '推荐'),
                                  Tab(text: '精选'),
                                  Tab(text: '热门'),
                                  Tab(text: '稍后看'),
                                ],
                              ),
                              Expanded(
                                child: TabBarView(
                                  controller: tabs,
                                  children: [
                                    _feed('recommend'),
                                    _feed('featured'),
                                    _hot(context),
                                    _local('稍后看'),
                                  ],
                                ),
                              ),
                            ],
                          ),
                          _feed('following'),
                          _profile(context),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              bottomNavigationBar: NavigationBar(
                height: 68,
                selectedIndex: section,
                onDestinationSelected: _navigate,
                destinations: const [
                  NavigationDestination(
                    icon: Icon(Icons.home_outlined),
                    selectedIcon: Icon(Icons.home_rounded),
                    label: '首页',
                  ),
                  NavigationDestination(
                    icon: Icon(Icons.subscriptions_outlined),
                    selectedIcon: Icon(Icons.subscriptions_rounded),
                    label: '动态',
                  ),
                  NavigationDestination(
                    icon: Icon(Icons.person_outline_rounded),
                    selectedIcon: Icon(Icons.person_rounded),
                    label: '我的',
                  ),
                ],
              ),
            ),
          );
        },
      );
}

class _Notice extends StatelessWidget {
  const _Notice({
    required this.icon,
    required this.title,
    this.message,
    this.action,
    this.onTap,
    this.settings,
  });
  final IconData icon;
  final String title;
  final String? message, action;
  final VoidCallback? onTap, settings;
  @override
  Widget build(BuildContext context) => Center(
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(30),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon,
                  size: 54, color: Theme.of(context).colorScheme.outline),
              const SizedBox(height: 16),
              Text(title, style: Theme.of(context).textTheme.titleMedium),
              if (message != null)
                Padding(
                  padding: const EdgeInsets.only(top: 6),
                  child: Text(
                    message!,
                    maxLines: 4,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.center,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ),
              if (action != null)
                Padding(
                  padding: const EdgeInsets.only(top: 18),
                  child: FilledButton.tonal(
                      onPressed: onTap, child: Text(action!)),
                ),
              if (settings != null)
                TextButton(onPressed: settings, child: const Text('连接设置')),
            ],
          ),
        ),
      );
}

Widget _avatar(String url, double size) {
  final fallback = ColoredBox(
    color: const Color(0xff8a95a7),
    child: Icon(Icons.person_rounded, color: Colors.white, size: size * .68),
  );
  return ClipOval(
    child: SizedBox.square(
      dimension: size,
      child: url.isEmpty
          ? fallback
          : CachedNetworkImage(
              imageUrl: url,
              fit: BoxFit.cover,
              memCacheWidth: (size * 3).round(),
              placeholder: (_, url) => fallback,
              errorWidget: (_, url, error) => fallback,
            ),
    ),
  );
}

class VideoGrid extends StatefulWidget {
  const VideoGrid({
    super.key,
    required this.store,
    required this.items,
    required this.onTap,
    required this.onAuthor,
    this.more,
    this.refresh,
    this.loading = false,
    this.error,
  });
  final Store store;
  final List<Clip> items;
  final ValueChanged<int> onTap;
  final ValueChanged<Clip> onAuthor;
  final Future<void> Function()? more, refresh;
  final bool loading;
  final String? error;
  @override
  State<VideoGrid> createState() => _VideoGridState();
}

class _VideoGridState extends State<VideoGrid> {
  bool fetching = false;
  Future<void> _next() async {
    if (fetching || widget.loading || widget.more == null) return;
    setState(() => fetching = true);
    try {
      await widget.more!();
    } finally {
      if (mounted) setState(() => fetching = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final scale = MediaQuery.textScalerOf(context);
    final grid = LayoutBuilder(
      builder: (context, bounds) {
        final columns = (bounds.maxWidth / 206)
            .round()
            .clamp(bounds.maxWidth < 320 ? 1 : 2, 8)
            .toInt();
        final width = (bounds.maxWidth - 20 - 10 * (columns - 1)) / columns;
        final extent = width * 10 / 16 +
            scale.scale(14) * 2.7 +
            scale.scale(12) * 1.4 +
            28;
        return NotificationListener<ScrollNotification>(
          onNotification: (event) {
            if (event.depth == 0 &&
                event is ScrollUpdateNotification &&
                event.metrics.extentAfter < extent * 2 &&
                widget.error == null &&
                (event.scrollDelta ?? 0) > 0) {
              _next();
            }
            return false;
          },
          child: CustomScrollView(
            physics: const AlwaysScrollableScrollPhysics(),
            slivers: [
              SliverPadding(
                padding: const EdgeInsets.fromLTRB(10, 6, 10, 0),
                sliver: SliverGrid(
                  delegate: SliverChildBuilderDelegate((context, index) {
                    final clip = widget.items[index];
                    return _VideoCard(
                      clip: clip,
                      store: widget.store,
                      tap: () => widget.onTap(index),
                      author: () => widget.onAuthor(clip),
                    );
                  }, childCount: widget.items.length),
                  gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                    crossAxisCount: columns,
                    crossAxisSpacing: 10,
                    mainAxisSpacing: 12,
                    mainAxisExtent: extent,
                  ),
                ),
              ),
              SliverToBoxAdapter(
                child: Padding(
                  padding: const EdgeInsets.symmetric(vertical: 12),
                  child: Center(
                    child: fetching || widget.loading
                        ? const SizedBox.square(
                            dimension: 22,
                            child: CircularProgressIndicator(strokeWidth: 2),
                          )
                        : widget.more != null
                            ? TextButton(
                                onPressed: _next,
                                child: Text(
                                  widget.error == null ? '加载更多' : '加载失败，点此重试',
                                ),
                              )
                            : widget.refresh != null
                                ? Text(
                                    '已经到底啦',
                                    style:
                                        Theme.of(context).textTheme.bodySmall,
                                  )
                                : null,
                  ),
                ),
              ),
            ],
          ),
        );
      },
    );
    return widget.refresh == null
        ? grid
        : RefreshIndicator(onRefresh: widget.refresh!, child: grid);
  }
}

String _count(int n) => n >= 100000000
    ? '${(n / 100000000).toStringAsFixed(1)}亿'
    : n >= 10000
        ? '${(n / 10000).toStringAsFixed(1)}万'
        : '$n';
String _time(int ms) {
  final d = Duration(milliseconds: ms);
  String two(int n) => n.toString().padLeft(2, '0');
  return '${d.inHours > 0 ? '${d.inHours}:' : ''}${two(d.inMinutes % 60)}:${two(d.inSeconds % 60)}';
}

class _VideoCard extends StatelessWidget {
  const _VideoCard({
    required this.clip,
    required this.store,
    required this.tap,
    required this.author,
  });
  final Clip clip;
  final Store store;
  final VoidCallback tap, author;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).colorScheme;
    final placeholder = ColoredBox(
      color: colors.surfaceContainerHighest,
      child: Center(
        child: Icon(
          Icons.play_circle_outline_rounded,
          color: colors.outline,
          size: 34,
        ),
      ),
    );
    return Material(
      color: colors.surfaceContainerLow,
      clipBehavior: ui.Clip.antiAlias,
      borderRadius: BorderRadius.circular(14),
      child: InkWell(
        onTap: tap,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            AspectRatio(
              aspectRatio: 16 / 10,
              child: Stack(
                fit: StackFit.expand,
                children: [
                  clip.cover.isEmpty
                      ? placeholder
                      : CachedNetworkImage(
                          imageUrl: clip.cover,
                          fit: BoxFit.cover,
                          memCacheWidth: 720,
                          placeholder: (_, url) => placeholder,
                          errorWidget: (_, url, error) => placeholder,
                        ),
                  const DecoratedBox(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        colors: [
                          Colors.transparent,
                          Color(0x05000000),
                          Color(0xb8000000),
                        ],
                        stops: [0, .55, 1],
                      ),
                    ),
                  ),
                  Positioned(
                    left: 7,
                    right: clip.durationMs > 0
                        ? 14 +
                            MediaQuery.textScalerOf(context).scale(11.5) *
                                _time(clip.durationMs).length *
                                .6
                        : 7,
                    bottom: 6,
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      alignment: Alignment.bottomLeft,
                      child: DefaultTextStyle(
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 11.5,
                          fontWeight: FontWeight.w500,
                        ),
                        child: IconTheme(
                          data: const IconThemeData(
                            color: Colors.white,
                            size: 14,
                          ),
                          child: Row(
                            children: [
                              Icon(
                                clip.liked
                                    ? Icons.favorite_rounded
                                    : Icons.favorite_border_rounded,
                                color: clip.liked ? Colors.pinkAccent : null,
                              ),
                              const SizedBox(width: 3),
                              Text(_count(clip.likes)),
                              const SizedBox(width: 10),
                              const Icon(Icons.chat_bubble_outline_rounded),
                              const SizedBox(width: 3),
                              Text(_count(clip.comments)),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ),
                  if (clip.durationMs > 0)
                    Positioned(
                      right: 7,
                      bottom: 6,
                      child: Text(
                        _time(clip.durationMs),
                        style: const TextStyle(
                          fontSize: 11.5,
                          color: Colors.white,
                          fontWeight: FontWeight.w500,
                        ),
                      ),
                    ),
                ],
              ),
            ),
            Expanded(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(9, 8, 9, 0),
                child: Text(
                  clip.title,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: const TextStyle(
                    fontSize: 14,
                    height: 1.35,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ),
            ),
            Row(
              children: [
                Expanded(
                  child: InkWell(
                    onTap: author,
                    child: Padding(
                      padding: const EdgeInsets.fromLTRB(9, 7, 0, 9),
                      child: Row(
                        children: [
                          Container(
                            padding: const EdgeInsets.symmetric(horizontal: 2),
                            decoration: BoxDecoration(
                              border: Border.all(color: colors.outline),
                              borderRadius: BorderRadius.circular(4),
                            ),
                            child: Text(
                              'UP',
                              style: TextStyle(
                                fontSize: 9,
                                fontWeight: FontWeight.bold,
                                color: colors.onSurfaceVariant,
                              ),
                            ),
                          ),
                          const SizedBox(width: 5),
                          Expanded(
                            child: Text(
                              clip.author,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                fontSize: 12,
                                height: 1.4,
                                color: colors.onSurfaceVariant,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
                PopupMenuButton<int>(
                  tooltip: '更多',
                  padding: EdgeInsets.zero,
                  iconSize: 19,
                  child: Padding(
                    padding: const EdgeInsets.all(7),
                    child: Icon(
                      Icons.more_vert_rounded,
                      size: 19,
                      color: colors.onSurfaceVariant,
                    ),
                  ),
                  onSelected: (value) {
                    if (value == 0) {
                      store.toggle(clip);
                    } else {
                      author();
                    }
                  },
                  itemBuilder: (context) {
                    final saved = store.saved(clip);
                    return [
                      PopupMenuItem(
                        value: 0,
                        child: Row(
                          children: [
                            Icon(
                              saved
                                  ? Icons.watch_later_rounded
                                  : Icons.watch_later_outlined,
                            ),
                            const SizedBox(width: 12),
                            Text(saved ? '移出稍后看' : '添加到稍后看'),
                          ],
                        ),
                      ),
                      const PopupMenuItem(
                        value: 1,
                        child: Row(
                          children: [
                            Icon(Icons.person_outline_rounded),
                            SizedBox(width: 12),
                            Text('查看作者'),
                          ],
                        ),
                      ),
                    ];
                  },
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}
