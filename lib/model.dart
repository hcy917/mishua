import 'dart:async';
import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'source.dart';

class Clip {
  Clip(this.id, this.title, this.author, this.uid, this.avatar, this.cover,
      this.url, this.durationMs, this.likes, this.comments, this.liked);
  final String id, title, author, uid, avatar, cover, url;
  final int durationMs;
  int likes, comments;
  bool liked;
  static Clip? parse(dynamic value) {
    final raw = obj(value);
    final j = obj(raw['aweme_info'] ?? raw['aweme'] ?? raw);
    final id = str(j['aweme_id'] ?? j['id']);
    final v = obj(j['video']),
        a = obj(j['author']),
        stats = obj(j['stats'] ?? j['statistics']);
    if (!RegExp(r'^\d+$').hasMatch(id) ||
        v.isEmpty ||
        rows(j['images']).isNotEmpty ||
        yes(j['is_ads'])) {
      return null;
    }
    final url = playback(v['play_addr']);
    if (url.isEmpty && j['cache'] != true && v['duration_ms'] == null) {
      return null;
    }
    return Clip(
        id,
        str(j['desc']).trim(),
        str(a['nickname'] ?? '抖音用户'),
        str(a['sec_uid']),
        media(a['avatar'] ?? a['avatar_thumb']),
        media(v['cover'] ?? v['origin_cover']),
        url,
        number(v['duration_ms'] ?? v['duration']),
        number(stats['digg_count']),
        number(stats['comment_count']),
        yes(j['user_digged']));
  }

  // Never persist ephemeral play URLs or credentials in the recommendation snapshot.
  Json snapshot() => {
        'cache': true,
        'id': id,
        'desc': title,
        'author': {'nickname': author, 'sec_uid': uid, 'avatar': avatar},
        'video': {'cover': cover, 'duration_ms': durationMs},
        'stats': {'digg_count': likes, 'comment_count': comments},
        'user_digged': liked
      };
}

class Feed extends ChangeNotifier {
  Feed(this.source, this.op, {this.term = '', this.id = '', this.onSave});
  final Source source;
  final String op, term, id;
  final void Function()? onSave;
  List<Clip> items = [];
  String? error;
  int _cursor = 0, _page = 1;
  String _searchId = '';
  bool hasMore = true, _disposed = false;
  Future<void>? _flight;
  bool get loading => _flight != null;
  Future<void> load() => _flight ?? (hasMore ? _begin(false) : Future.value());
  Future<void> refresh() => _flight ?? _begin(true);
  Future<void> _begin(bool reset) {
    error = null;
    final task = Future.microtask(() => _fetch(reset)).whenComplete(() {
      _flight = null;
      if (!_disposed) notifyListeners();
    });
    _flight = task;
    notifyListeners();
    return task;
  }

  Future<void> _fetch(bool reset) async {
    try {
      final page = reset ? 1 : _page, cursor = reset ? 0 : _cursor;
      Json j;
      var usedFeatured = false;
      try {
        j = await source.request(op,
            id: id,
            term: term,
            cursor: cursor,
            page: page,
            searchId: reset ? '' : _searchId);
      } on Problem catch (e) {
        if (op != 'recommend' ||
            source is! Device ||
            _disposed ||
            !(e.message.contains('没有返回数据') || e.message.contains('网络超时'))) {
          rethrow;
        }
        usedFeatured = true;
        j = await source.request('featured', page: page);
      }
      if (_disposed) return;
      final raw = rows(j['items'] ?? j['aweme_list'] ?? j['data']);
      final seen = reset ? <String>{} : items.map((c) => c.id).toSet();
      final extra = raw
          .map(Clip.parse)
          .whereType<Clip>()
          .where((c) => seen.add(c.id))
          .toList();
      // Some guest recommendation batches contain just one playable item.
      // Publish that item immediately and top up once, never in a retry loop.
      var published = false;
      if (op == 'recommend' &&
          source is Device &&
          !usedFeatured &&
          extra.length < 4) {
        if (extra.isNotEmpty) {
          if (reset) items = [];
          items.addAll(extra);
          published = true;
          notifyListeners();
        }
        try {
          final other = await source.request('featured', page: page);
          if (_disposed) return;
          final additions = rows(other['items'] ?? other['aweme_list'])
              .map(Clip.parse)
              .whereType<Clip>()
              .where((c) => seen.add(c.id))
              .toList();
          if (published) {
            items.addAll(additions);
          } else {
            extra.addAll(additions);
          }
        } on Problem {
          if (!published) rethrow;
        }
      }
      if (_disposed) return;
      if (extra.isEmpty &&
          (raw.isNotEmpty || op == 'recommend' || op == 'featured')) {
        hasMore = false;
        throw Problem(
            items.isEmpty ? '没有收到可播放的作品，请检查网页登录或切换数据源' : '暂时没有新作品，请下拉刷新');
      }
      if (!published) {
        if (reset) {
          items = extra;
        } else {
          items.addAll(extra);
        }
      }
      _page = page + 1;
      _cursor = number(j['cursor'] ?? j['max_cursor'] ?? j['max_time']);
      _searchId = str(j['search_id'] ?? obj(j['log_pb'])['impr_id']);
      hasMore = extra.isNotEmpty &&
          (op == 'recommend' ||
              op == 'featured' ||
              yes(j['has_more']) && _cursor != cursor);
      onSave?.call();
    } catch (e) {
      error = e is Problem ? e.message : '获取内容失败，请检查网络后重试';
    }
  }

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }
}

class Store extends ChangeNotifier {
  Store(this.source, this.prefs, this.scope);
  final Source source;
  final SharedPreferences prefs;
  final String scope;
  final _feeds = <String, Feed>{};
  bool _closed = false;
  bool get configured => true;
  String nickname = '访客', avatar = '';
  final later = <Clip>[], history = <Clip>[];
  List<String> trends = [];
  String? trendError;
  final _likes = <String>{};
  bool _trending = false;
  Feed feed(String key) => _feeds.putIfAbsent(
      key, () => Feed(source, key, onSave: key == 'recommend' ? _cache : null));
  List<Clip> _restore(String key) {
    try {
      return rows(jsonDecode(prefs.getString('$scope:$key') ?? '[]'))
          .map(Clip.parse)
          .whereType<Clip>()
          .toList();
    } catch (_) {
      return [];
    }
  }

  void _save(String key, Iterable<Clip> values) {
    if (!_closed) {
      prefs.setString(
          '$scope:$key', jsonEncode(values.map((c) => c.snapshot()).toList()));
    }
  }

  void _cache() {
    _save('home', feed('recommend').items.take(20));
    prefs.setInt('$scope:time', DateTime.now().millisecondsSinceEpoch);
  }

  void start() {
    later.addAll(_restore('later'));
    history.addAll(_restore('history'));
    nickname = prefs.getString('$scope:name') ?? '访客';
    avatar = prefs.getString('$scope:avatar') ?? '';
    final f = feed('recommend');
    f.items = _restore('home');
    if (f.items.isEmpty ||
        DateTime.now().millisecondsSinceEpoch -
                (prefs.getInt('$scope:time') ?? 0) >
            600000) {
      unawaited(f.refresh());
    }
  }

  Future<void> identity() async {
    final j = await source.request('session');
    if (_closed) return;
    final a = obj(j['user']);
    if (a.isEmpty && j['status'] != 'active') {
      throw const Problem('未检测到有效登录，请在网页完成登录');
    }
    nickname = str(a['nickname'] ?? '已登录');
    avatar = media(a['avatar'] ?? a['avatar_thumb']);
    await prefs.setString('$scope:name', nickname);
    await prefs.setString('$scope:avatar', avatar);
    if (!_closed) notifyListeners();
  }

  Future<void> loadTrends() async {
    if (_trending) return;
    _trending = true;
    trendError = null;
    notifyListeners();
    try {
      final j = await source.request('hot');
      trends = rows(j['items'] ?? obj(j['data'])['word_list'])
          .map((e) => str(obj(e)['word']))
          .where((e) => e.isNotEmpty)
          .toList();
      if (trends.isEmpty) throw const Problem('暂无热榜数据');
    } catch (e) {
      trendError = e is Problem ? e.message : '热榜加载失败';
    } finally {
      _trending = false;
      if (!_closed) notifyListeners();
    }
  }

  bool saved(Clip c) => later.any((v) => v.id == c.id);
  void toggle(Clip c) {
    if (saved(c)) {
      later.removeWhere((v) => v.id == c.id);
    } else {
      later.insert(0, c);
    }
    _save('later', later);
    notifyListeners();
  }

  void watched(Clip c) {
    history.removeWhere((v) => v.id == c.id);
    history.insert(0, c);
    if (history.length > 100) history.removeLast();
    _save('history', history);
    notifyListeners();
  }

  void clearHistory() {
    history.clear();
    _save('history', history);
    notifyListeners();
  }

  Future<void> like(Clip c) async {
    if (!_likes.add(c.id)) return;
    try {
      final next = !c.liked;
      await source.request(next ? 'like' : 'unlike', id: c.id);
      if (_closed) return;
      for (final v in {
        c,
        ...later,
        ...history,
        ..._feeds.values.expand((f) => f.items)
      }) {
        if (v.id == c.id && v.liked != next) {
          v.liked = next;
          v.likes = (v.likes + (next ? 1 : -1)).clamp(0, 1 << 52);
        }
      }
      _save('history', history);
      _save('later', later);
      notifyListeners();
    } finally {
      _likes.remove(c.id);
    }
  }

  Future<String> resolve(Clip c, {bool refresh = false}) async {
    if (!refresh && c.url.isNotEmpty) return c.url;
    final j = await source.request('media', id: c.id);
    final video = obj(j['media'] ?? obj(j['aweme_detail'])['video']);
    final url = playback(video['play_addr']);
    if (url.isEmpty) throw const Problem('作品地址不可用，请重新加载');
    return url;
  }

  @override
  void dispose() {
    _closed = true;
    for (final f in _feeds.values) {
      f.dispose();
    }
    source.close();
    super.dispose();
  }
}
