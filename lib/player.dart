import 'dart:async';

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:video_player/video_player.dart';

import 'model.dart';

class Shorts extends StatefulWidget {
  const Shorts({
    super.key,
    required this.store,
    required this.items,
    required this.initial,
    required this.onAuthor,
    required this.onComments,
    this.loadMore,
  });

  final Store store;
  final List<Clip> items;
  final int initial;
  final Future<void> Function(Clip) onAuthor, onComments;
  final Future<void> Function()? loadMore;

  @override
  State<Shorts> createState() => _ShortsState();
}

class _Slot {
  VideoPlayerController? controller;
  bool ready = false;
  String? error;

  void release() {
    final old = controller;
    controller = null;
    ready = false;
    if (old != null) unawaited(old.dispose());
  }
}

class _ShortsState extends State<Shorts> with WidgetsBindingObserver {
  late int _index;
  late final PageController _pages;
  final _slots = <int, _Slot>{};
  bool _visible = false, _foreground = true, _covered = false;
  bool _paused = false, _muted = false, _fast = false, _loading = false;
  double? _drag;
  int? _watched;
  bool get _active => _visible && _foreground && !_covered;

  @override
  void initState() {
    super.initState();
    _index = widget.items.isEmpty
        ? 0
        : widget.initial.clamp(0, widget.items.length - 1).toInt();
    _pages = PageController(initialPage: _index);
    final binding = WidgetsBinding.instance;
    binding.addObserver(this);
    _foreground = binding.lifecycleState == null ||
        binding.lifecycleState == AppLifecycleState.resumed;
    binding.addPostFrameCallback((_) {
      if (mounted) _populate();
    });
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _visible = (ModalRoute.isCurrentOf(context) ?? true) &&
        TickerMode.valuesOf(context).enabled;
    scheduleMicrotask(() {
      if (mounted) _sync();
    });
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _foreground = state == AppLifecycleState.resumed;
    _sync();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _pages.dispose();
    for (final s in _slots.values) {
      s.release();
    }
    _slots.clear();
    super.dispose();
  }

  void _populate() {
    _slots.removeWhere((i, s) {
      if (i == _index || i == _index + 1) return false;
      s.release();
      return true;
    });
    for (var i = _index; i <= _index + 1 && i < widget.items.length; i++) {
      if (!_slots.containsKey(i)) _start(i);
    }
    _sync();
    if (_index + 3 >= widget.items.length &&
        !_loading &&
        widget.loadMore != null) {
      unawaited(_more());
    }
  }

  Future<void> _more() async {
    _loading = true;
    final before = widget.items.length;
    try {
      await widget.loadMore!();
    } catch (e) {
      _message(_text(e));
    } finally {
      if (mounted && widget.items.length > before) {
        setState(() {});
        _populate();
      }
      _loading = false;
    }
  }

  void _start(int i, {bool refresh = false}) {
    if (i == _index) {
      _drag = null;
      _fast = false;
    }
    _slots[i]?.release();
    final slot = _slots[i] = _Slot();
    unawaited(_prepare(i, slot, refresh));
  }

  Future<void> _prepare(int i, _Slot slot, bool refresh) async {
    bool valid() => mounted && _slots[i] == slot;
    var resolving = true;
    void failed(String message) {
      if (!valid()) return;
      if (!refresh) {
        _start(i, refresh: true);
      } else {
        slot.release();
        slot.error = message;
      }
      setState(() {});
    }

    try {
      final url = await widget.store.resolve(widget.items[i], refresh: refresh);
      if (!valid()) return;
      resolving = false;
      final c = VideoPlayerController.networkUrl(Uri.parse(url),
          httpHeaders: const {'Referer': 'https://www.douyin.com/'});
      slot.controller = c;
      await c.initialize().timeout(const Duration(seconds: 20));
      if (!valid()) return;
      await c.setLooping(true);
      if (!valid()) return;
      await c.setVolume(_muted ? 0 : 1);
      if (!valid()) return;
      if (c.value.hasError) {
        failed('视频播放失败');
        return;
      }
      c.addListener(() {
        if (c.value.hasError && slot.controller == c) {
          scheduleMicrotask(() {
            if (slot.controller == c) failed('视频播放失败');
          });
        }
      });
      setState(() => slot.ready = true);
      _sync();
    } catch (e) {
      failed(resolving ? _text(e) : '视频暂时无法播放，请检查网络');
    }
  }

  void _sync() {
    for (final entry in _slots.entries) {
      if (!entry.value.ready) continue;
      final c = entry.value.controller!;
      final play = entry.key == _index && _active && !_paused && _drag == null;
      if (!play && c.value.isPlaying) unawaited(c.pause());
      final speed = play && _fast ? 2.0 : 1.0;
      if (c.value.playbackSpeed != speed) unawaited(c.setPlaybackSpeed(speed));
      final volume = _muted ? 0.0 : 1.0;
      if (c.value.volume != volume) unawaited(c.setVolume(volume));
      if (play) {
        if (!c.value.isPlaying) unawaited(c.play());
        if (_watched != _index) {
          _watched = _index;
          widget.store.watched(widget.items[_index]);
        }
      }
    }
  }

  void _change(VoidCallback update) {
    setState(update);
    _sync();
  }

  String _text(Object e) =>
      e.toString().replaceFirst(RegExp(r'^Exception:\s*'), '');
  void _message(String text) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(text),
          duration: const Duration(seconds: 2),
          behavior: SnackBarBehavior.floating,
        ),
      );
  }

  Future<void> _open(Clip clip, Future<void> Function(Clip) callback) async {
    if (_covered) return;
    _covered = true;
    _sync();
    try {
      await callback(clip);
    } catch (e) {
      _message(_text(e));
    } finally {
      _covered = false;
      if (mounted) _sync();
    }
  }

  Future<void> _like(Clip clip) async {
    try {
      await widget.store.like(clip);
    } catch (e) {
      _message(_text(e));
    }
  }

  Future<void> _share(Clip clip) async {
    try {
      await Clipboard.setData(
        ClipboardData(text: 'https://www.douyin.com/video/${clip.id}'),
      );
      _message('视频链接已复制');
    } catch (_) {
      _message('复制失败，请重试');
    }
  }

  @override
  Widget build(BuildContext context) => AnnotatedRegion<SystemUiOverlayStyle>(
        value: SystemUiOverlayStyle.light,
        child: Scaffold(
          backgroundColor: Colors.black,
          body: Stack(
            children: [
              if (widget.items.isEmpty)
                const Center(
                  child: Text('暂无视频', style: TextStyle(color: Colors.white70)),
                )
              else
                PageView.builder(
                  controller: _pages,
                  scrollDirection: Axis.vertical,
                  itemCount: widget.items.length,
                  onPageChanged: (i) {
                    setState(() {
                      _index = i;
                      _paused = _fast = false;
                      _drag = null;
                    });
                    _populate();
                  },
                  itemBuilder: (context, i) => _page(i, widget.items[i]),
                ),
              SafeArea(
                bottom: false,
                child: Padding(
                  padding:
                      const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
                  child: Row(
                    children: [
                      IconButton(
                        tooltip: '返回',
                        icon: const Icon(
                          Icons.arrow_back_ios_new_rounded,
                          color: Colors.white,
                          shadows: _shadow,
                        ),
                        onPressed: () => Navigator.maybePop(context),
                      ),
                      const Spacer(),
                      IconButton(
                        tooltip: _muted ? '开启声音' : '静音',
                        icon: Icon(
                          _muted
                              ? Icons.volume_off_rounded
                              : Icons.volume_up_rounded,
                          color: Colors.white,
                          shadows: _shadow,
                        ),
                        onPressed: () => _change(() => _muted = !_muted),
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
        ),
      );

  static const _shadow = [
    Shadow(color: Colors.black54, blurRadius: 6, offset: Offset(0, 1)),
  ];
  static const _white = TextStyle(color: Colors.white, shadows: _shadow);
  Widget _image(String src, Widget fallback) => src.isEmpty
      ? fallback
      : Image.network(
          src,
          fit: BoxFit.cover,
          errorBuilder: (_, __, ___) => fallback,
        );

  Widget _page(int i, Clip clip) {
    final slot = _slots[i];
    final c = slot?.ready == true ? slot!.controller : null;
    final current = i == _index;
    return Stack(
      fit: StackFit.expand,
      children: [
        if (c == null)
          _image(clip.cover, const ColoredBox(color: Color(0xff111217)))
        else
          Center(
            child: AspectRatio(
              aspectRatio: c.value.aspectRatio,
              child: VideoPlayer(c),
            ),
          ),
        const DecoratedBox(
          decoration: BoxDecoration(
            gradient: LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: [
                Colors.black38,
                Colors.transparent,
                Colors.transparent,
                Colors.black87,
              ],
              stops: [0, .18, .58, 1],
            ),
          ),
        ),
        GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: () {
            if (current && c != null) _change(() => _paused = !_paused);
          },
          onDoubleTap: () {
            if (!clip.liked) _like(clip);
          },
          onLongPressStart: (_) {
            if (current && c != null && !_paused) _change(() => _fast = true);
          },
          onLongPressEnd: (_) {
            if (_fast) _change(() => _fast = false);
          },
          onLongPressCancel: () {
            if (_fast) _change(() => _fast = false);
          },
          child: Center(
            child: slot?.error != null
                ? Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Text(
                        slot!.error!,
                        style: _white,
                        textAlign: TextAlign.center,
                      ),
                      OutlinedButton.icon(
                        onPressed: () =>
                            setState(() => _start(i, refresh: true)),
                        icon: const Icon(Icons.refresh),
                        label: const Text('重新加载'),
                        style: OutlinedButton.styleFrom(
                          foregroundColor: Colors.white,
                        ),
                      ),
                    ],
                  )
                : c == null
                    ? _spinner
                    : current && _paused
                        ? const Icon(
                            Icons.play_arrow_rounded,
                            color: Colors.white70,
                            size: 88,
                            shadows: _shadow,
                          )
                        : ValueListenableBuilder<VideoPlayerValue>(
                            valueListenable: c,
                            builder: (_, v, __) => v.isBuffering
                                ? _spinner
                                : const SizedBox.shrink(),
                          ),
          ),
        ),
        if (current && _fast)
          const SafeArea(
            child: Align(
              alignment: Alignment(0, -.78),
              child: Chip(
                backgroundColor: Colors.black54,
                side: BorderSide.none,
                label: Text('▶▶  2 倍速播放中', style: _white),
              ),
            ),
          ),
        SafeArea(
          top: false,
          child: Column(
            mainAxisAlignment: MainAxisAlignment.end,
            children: [
              Flexible(
                child: ListenableBuilder(
                  listenable: widget.store,
                  builder: (_, __) => _details(clip),
                ),
              ),
              if (c != null)
                _timeline(c, current, clip)
              else
                const SizedBox(height: 44),
            ],
          ),
        ),
      ],
    );
  }

  static const _spinner = SizedBox.square(
    dimension: 26,
    child: CircularProgressIndicator(color: Colors.white, strokeWidth: 2),
  );
  String _count(int n) =>
      n >= 10000 ? '${(n / 10000).toStringAsFixed(1)}万' : '$n';

  Widget _details(Clip clip) {
    final saved = widget.store.saved(clip);
    void author() => _open(clip, widget.onAuthor);
    return Row(
      crossAxisAlignment: CrossAxisAlignment.end,
      children: [
        Expanded(
          child: Padding(
            padding: const EdgeInsets.fromLTRB(16, 0, 12, 6),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                GestureDetector(
                  onTap: author,
                  child: Padding(
                    padding: const EdgeInsets.symmetric(vertical: 8),
                    child: Text(
                      '@${clip.author}',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: _white.copyWith(
                        fontSize: 18,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ),
                ),
                if (clip.title.isNotEmpty)
                  Text(
                    clip.title,
                    maxLines: 3,
                    overflow: TextOverflow.ellipsis,
                    style: _white.copyWith(height: 1.45, fontSize: 15),
                  ),
              ],
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.only(right: 4),
          child: FittedBox(
            fit: BoxFit.scaleDown,
            alignment: Alignment.bottomCenter,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                GestureDetector(
                  onTap: author,
                  child: Container(
                    width: 48,
                    height: 48,
                    margin: const EdgeInsets.only(bottom: 10),
                    padding: const EdgeInsets.all(2),
                    decoration: const BoxDecoration(
                      color: Colors.white,
                      shape: BoxShape.circle,
                    ),
                    child: ClipOval(
                      child: _image(
                        clip.avatar,
                        const ColoredBox(
                          color: Colors.blueGrey,
                          child: Icon(Icons.person, color: Colors.white),
                        ),
                      ),
                    ),
                  ),
                ),
                _action(
                  Icons.favorite_rounded,
                  _count(clip.likes),
                  () => _like(clip),
                  color: clip.liked ? const Color(0xffff2855) : Colors.white,
                ),
                _action(
                  Icons.chat_bubble_rounded,
                  _count(clip.comments),
                  () => _open(clip, widget.onComments),
                ),
                _action(
                  Icons.star_rounded,
                  saved ? '已收藏' : '收藏',
                  () => widget.store.toggle(clip),
                  color: saved ? const Color(0xffffce32) : Colors.white,
                ),
                _action(Icons.reply_rounded, '分享', () => _share(clip)),
              ],
            ),
          ),
        ),
      ],
    );
  }

  Widget _action(
    IconData icon,
    String label,
    VoidCallback tap, {
    Color color = Colors.white,
  }) =>
      GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: tap,
        child: SizedBox(
          width: 64,
          height: 72,
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(icon, size: 35, color: color, shadows: _shadow),
              Text(
                label,
                style:
                    _white.copyWith(fontSize: 12, fontWeight: FontWeight.w600),
              ),
            ],
          ),
        ),
      );

  String _time(int ms) =>
      '${(ms ~/ 60000).toString().padLeft(2, '0')}:${(ms ~/ 1000 % 60).toString().padLeft(2, '0')}';
  Widget _timeline(VideoPlayerController c, bool current, Clip clip) =>
      ValueListenableBuilder<VideoPlayerValue>(
        valueListenable: c,
        builder: (context, v, _) {
          final total = v.duration.inMilliseconds > 0
              ? v.duration.inMilliseconds
              : clip.durationMs;
          final pos =
              (current ? _drag : null) ?? v.position.inMilliseconds.toDouble();
          final dragging = current && _drag != null;
          return Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Row(
              children: [
                Text(_time(pos.round()), style: _white.copyWith(fontSize: 11)),
                Expanded(
                  child: SliderTheme(
                    data: SliderTheme.of(context).copyWith(
                      trackHeight: dragging ? 4 : 2,
                      thumbShape: RoundSliderThumbShape(
                        enabledThumbRadius: dragging ? 7 : 3,
                      ),
                      overlayShape: const RoundSliderOverlayShape(
                        overlayRadius: 12,
                      ),
                    ),
                    child: Slider(
                      activeColor: Colors.white,
                      inactiveColor: Colors.white30,
                      min: 0,
                      max: total > 0 ? total.toDouble() : 1.0,
                      value: pos.clamp(0, total > 0 ? total : 1).toDouble(),
                      onChanged: !current || total <= 0
                          ? null
                          : (p) => _change(() => _drag = p),
                      onChangeEnd: (p) async {
                        try {
                          await c.seekTo(Duration(milliseconds: p.round()));
                        } catch (_) {
                          _message('无法跳转到该位置');
                        } finally {
                          if (mounted && _slots[_index]?.controller == c) {
                            _change(() => _drag = null);
                          }
                        }
                      },
                    ),
                  ),
                ),
                Text(_time(total), style: _white.copyWith(fontSize: 11)),
              ],
            ),
          );
        },
      );
}
