import 'dart:async';
import 'dart:convert';
import 'package:flutter/foundation.dart';
import 'package:http/http.dart' as http;
import 'package:webview_flutter/webview_flutter.dart';

typedef Json = Map<String, dynamic>;
Json obj(dynamic v) => v is Json ? v : {};
List rows(dynamic v) => v is List ? v : [];
String str(dynamic v) => v?.toString() ?? '';
int number(dynamic v) => int.tryParse(str(v)) ?? 0;
bool yes(dynamic v) => v == true || v == 1 || v == '1';
String media(dynamic v) {
  if (v is Map) return media(v['url_list']);
  if (v is List) {
    return v.map(media).firstWhere((s) => s.isNotEmpty, orElse: () => '');
  }
  final u = Uri.tryParse(str(v));
  return u != null &&
          u.scheme == 'https' &&
          u.host.isNotEmpty &&
          u.userInfo.isEmpty
      ? u.toString()
      : '';
}

// The API often returns CDN URLs first that fail outside a browser. Prefer
// the site's own playback redirect when it is among the supplied candidates.
String playback(dynamic value) {
  final candidates = rows(value is Map ? value['url_list'] : value);
  for (final candidate in candidates) {
    final uri = Uri.tryParse(media(candidate));
    if (uri != null &&
        uri.host == 'www.douyin.com' &&
        uri.path == '/aweme/v1/play/') {
      return uri.toString();
    }
  }
  return media(value);
}

class Problem implements Exception {
  const Problem(this.message);
  final String message;
  @override
  String toString() => message;
}

Json check(dynamic data) {
  final j = obj(data);
  if (j.isEmpty) throw const Problem('站点没有返回数据，请稍后重试或在「我的」打开抖音网页检查登录');
  final status = number(j['status_code']);
  if (status == 8 ||
      status == 2483 ||
      obj(j['search_nil_info'])['search_nil_type'] == 'verify_check') {
    throw const Problem('请在「我的」打开抖音网页登录或完成验证');
  }
  if (status != 0 ||
      j['success'] == false ||
      j['dry_run'] == true ||
      j['error'] != null) {
    throw Problem('请求未成功（$status），请稍后重试');
  }
  return j;
}

abstract class Source {
  Future<Json> request(String op,
      {String id = '',
      String term = '',
      int cursor = 0,
      int page = 1,
      String searchId = ''});
  void close() {}
}

/// No bearer credentials are ever attached to image or video requests.
class Server extends Source {
  Server(this.base, this.token, {http.Client? client})
      : client = client ?? http.Client() {
    if (!valid(base)) throw const Problem('请输入 HTTPS 地址或本机回环地址');
  }
  final Uri base;
  final String token;
  final http.Client client;
  static bool valid(Uri url) =>
      url.host.isNotEmpty &&
      url.userInfo.isEmpty &&
      !url.hasQuery &&
      !url.hasFragment &&
      (url.scheme == 'https' ||
          url.scheme == 'http' &&
              {'127.0.0.1', 'localhost'}.contains(url.host));
  Uri endpoint(String path, Map<String, String> query) => base.replace(
      path: '${base.path.replaceFirst(RegExp(r'/+$'), '')}$path',
      queryParameters: query.isEmpty ? null : query);
  Future<Json> send(String path,
      {Map<String, String> query = const {},
      String method = 'GET',
      Json? body}) async {
    final r = http.Request(method, endpoint(path, query))
      ..followRedirects = false;
    if (token.isNotEmpty) r.headers['Authorization'] = 'Bearer $token';
    if (body != null) {
      r.headers['Content-Type'] = 'application/json';
      r.body = jsonEncode(body);
    }
    try {
      final res = await client.send(r).timeout(const Duration(seconds: 25));
      final text =
          await res.stream.bytesToString().timeout(const Duration(seconds: 15));
      if (res.statusCode == 401) throw const Problem('服务令牌或登录已过期，请检查连接与登录');
      if (res.statusCode == 403) throw const Problem('没有查看权限，请检查账号和隐私设置');
      if (res.statusCode < 200 || res.statusCode >= 300) {
        throw Problem('服务请求失败（HTTP ${res.statusCode}）');
      }
      return check(jsonDecode(text));
    } on Problem {
      rethrow;
    } catch (_) {
      throw const Problem('服务超时或返回格式错误，请检查连接地址');
    }
  }

  @override
  Future<Json> request(String op,
      {String id = '',
      String term = '',
      int cursor = 0,
      int page = 1,
      String searchId = ''}) {
    final key = Uri.encodeComponent(id);
    final paging = {'cursor': '$cursor', 'count': '15'};
    return switch (op) {
      'recommend' ||
      'featured' ||
      'following' =>
        send('/api/feed/$op', query: {'count': '12'}),
      'hot' => send('/api/feed/hot-search'),
      'search' => send('/api/search', query: {
          ...paging,
          'keyword': term,
          if (searchId.isNotEmpty) 'search_id': searchId
        }),
      'user' => send('/api/user/$key'),
      'posts' => send('/api/user/$key/videos', query: paging),
      'comments' => send('/api/video/$key/comments', query: paging),
      'replies' =>
        send('/api/comment/$key/replies', query: {...paging, 'item_id': term}),
      'media' => send('/api/video/$key/media'),
      'session' => send('/auth/session'),
      'qr' => send('/auth/qr/start', method: 'POST'),
      'poll' => send('/auth/qr/$key/status'),
      'like' || 'unlike' || 'comment' => send(
            '/api/video/$key/${op == 'comment' ? 'comment' : 'like'}',
            method: op == 'unlike' ? 'DELETE' : 'POST',
            query: op == 'comment' ? {'text': term} : {},
            body: {
              'dry_run': false,
              'confirm': true,
              'idempotency_key':
                  '$op-$key-${DateTime.now().microsecondsSinceEpoch}'
            }),
      _ => throw const Problem('服务不支持该操作'),
    };
  }

  @override
  void close() => client.close();
}

/// The same site controller is used for user-visible sign-in and subsequent reads.
/// Native WebView storage persists between launches. No cookies cross the Dart boundary.
class Device extends Source {
  static final home = Uri.https('www.douyin.com', '/');
  final attached = ValueNotifier<WebViewController?>(null);
  WebViewController? _view;
  Future<WebViewController>? _starting;
  bool _closed = false;
  int _serial = 0;
  Future<WebViewController> browser() async {
    if (_closed) throw const Problem('连接已切换');
    final task = _starting ??= _init();
    try {
      return await task;
    } catch (_) {
      if (_starting == task) _starting = null;
      rethrow;
    }
  }

  Future<WebViewController> _init() async {
    final view = _view ??= WebViewController();

    await view.setJavaScriptMode(JavaScriptMode.unrestricted);
    await view.setUserAgent(
        'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36');
    await view
        .setNavigationDelegate(NavigationDelegate(onNavigationRequest: (n) {
      final u = Uri.tryParse(n.url);
      return u != null &&
              u.scheme == 'https' &&
              (u.host == 'douyin.com' || u.host.endsWith('.douyin.com'))
          ? NavigationDecision.navigate
          : NavigationDecision.prevent;
    }));
    if (_closed) throw const Problem('连接已关闭');
    attached.value = view;
    await view.loadRequest(home);
    // Android may report the destination URL while still running about:blank.
    // Wait for a real document, not for every image on the homepage to load.
    final until = DateTime.now().add(const Duration(seconds: 45));
    while (!_closed && DateTime.now().isBefore(until)) {
      await Future<void>.delayed(const Duration(milliseconds: 300));
      final live = await view.runJavaScriptReturningResult(
        "location.origin === 'https://www.douyin.com' && document.scripts.length > 3 && !!document.body",
      );
      if (live == true) {
        await view.runJavaScript(
            "document.addEventListener('play',e=>{if(e.target instanceof HTMLMediaElement)e.target.pause()},true);document.querySelectorAll('video,audio').forEach(v=>v.pause())");
        return view;
      }
    }
    throw const Problem('抖音网页未加载完成，请检查网络并重试');
  }

  Future<void> logout() async {
    await WebViewCookieManager().clearCookies();
    await _view?.clearLocalStorage();
    _starting = null;
  }

  @override
  void close() {
    _closed = true;
    attached.dispose();
    _view?.loadHtmlString('<html></html>');
    _view = null;
  }

  @override
  Future<Json> request(String op,
      {String id = '',
      String term = '',
      int cursor = 0,
      int page = 1,
      String searchId = ''}) async {
    final params = {
      'device_platform': 'webapp',
      'aid': '6383',
      'channel': 'channel_pc_web',
      'count': '12'
    };
    final body = <String, String>{};
    String route;
    switch (op) {
      case 'recommend':
        route = 'tab/feed/';
        params['refresh_index'] = '$page';
        params['video_type_select'] = '1';
        break;
      case 'featured':
        route = 'module/feed/';
        params.addAll({
          'module_id': '3003101',
          'refresh_index': '$page',
          'pull_type': page == 1 ? '0' : '2',
          'refer_type': '10',
          'use_lite_type': '2'
        });
        body['encoded_pre_item_ids'] = '';
        break;
      case 'following':
        route = 'follow/feed/';
        params['max_time'] = '$cursor';
        break;
      case 'hot':
        route = 'hot/search/list/';
        break;
      case 'session':
        route = 'user/profile/self/';
        break;
      case 'user':
        route = 'user/profile/other/';
        params['sec_user_id'] = id;
        break;
      case 'posts':
        route = 'aweme/post/';
        params.addAll({'sec_user_id': id, 'max_cursor': '$cursor'});
        break;
      case 'search':
        route = 'general/search/single/';
        params.addAll({
          'keyword': term,
          'offset': '$cursor',
          'search_channel': 'aweme_general',
          'search_source': 'normal_search',
          'enable_history': '1',
          'query_correct_type': '1',
          'is_filter_search': '0',
          if (searchId.isNotEmpty) 'search_id': searchId
        });
        break;
      case 'media':
        route = 'aweme/detail/';
        params['aweme_id'] = id;
        break;
      case 'comments':
        route = 'comment/list/';
        params.addAll({
          'aweme_id': id,
          'cursor': '$cursor',
          'item_type': '0',
          'cut_version': '1'
        });
        break;
      case 'replies':
        route = 'comment/list/reply/';
        params.addAll({
          'item_id': term,
          'comment_id': id,
          'cursor': '$cursor',
          'cut_version': '1'
        });
        break;
      case 'like':
      case 'unlike':
        route = 'commit/item/digg/';
        body.addAll({
          'aweme_id': id,
          'type': op == 'like' ? '1' : '0',
          'item_type': '0'
        });
        break;
      case 'comment':
        route = 'comment/publish';
        body.addAll({'aweme_id': id, 'text': term});
        break;
      default:
        throw const Problem('不支持该操作');
    }
    final path = Uri(
            path: '/aweme/${op == 'featured' ? 'v2' : 'v1'}/web/$route',
            queryParameters: params)
        .toString();
    final options = {
      'method': body.isEmpty ? 'GET' : 'POST',
      if (body.isNotEmpty) ...{
        'headers': {'Content-Type': 'application/x-www-form-urlencoded'},
        'body': Uri(queryParameters: body).query
      }
    };
    final view = await browser();
    final key = '__miu${++_serial}';
    try {
      if (Uri.tryParse(await view.currentUrl() ?? '')?.origin != home.origin) {
        throw const Problem('请先在抖音网页完成登录或验证');
      }
      await view.runJavaScript('''(() => {
        if (location.origin !== 'https://www.douyin.com') return;
        const ctrl=new AbortController(), timer=setTimeout(()=>ctrl.abort(),15000);
        fetch(${jsonEncode(path)}, {...${jsonEncode(options)},signal:ctrl.signal,redirect:'error'})
          .then(r=>r.ok ? r.json() : Promise.reject()).then(data=>{
            // Strip large bitrate tables, tracking metadata and image variants before
            // transferring a feed across the Android platform channel.
            function compact(row) {
              const item=row?.aweme_info || row?.aweme || row;
              if (!item?.video || item.images?.length || item.is_ads) return null;
              const {aweme_id,desc,user_digged,video,author={},statistics={}}=item;
              const {nickname,sec_uid,avatar_thumb}=author || {};
              const {digg_count,comment_count}=statistics || {};
              return {aweme_id,desc,user_digged,author:{nickname,sec_uid,avatar_thumb},
                statistics:{digg_count,comment_count},video:{duration:video.duration,
                cover:video.cover || video.origin_cover,play_addr:video.play_addr}};
            }
            const list=data.aweme_list || (Array.isArray(data.data) ? data.data : null);
            if (Array.isArray(list)) {
              data.items=list.map(compact).filter(Boolean);
              delete data.aweme_list; delete data.data;
            }
            if (data.aweme_detail) data.aweme_detail=compact(data.aweme_detail);
            window.$key=JSON.stringify(data);
          })
          .catch(()=>{window.$key='{}';}).finally(()=>clearTimeout(timer));
      })()''');
      final stop = DateTime.now().add(const Duration(seconds: 17));
      while (!_closed && DateTime.now().isBefore(stop)) {
        await Future<void>.delayed(const Duration(milliseconds: 160));
        final value =
            await view.runJavaScriptReturningResult("window.$key || ''");
        if (value == '' || value == '""') continue;
        dynamic parsed = jsonDecode(value.toString());
        if (parsed is String) parsed = jsonDecode(parsed);
        return check(parsed);
      }
      throw const Problem('网络超时，请重试');
    } on Problem {
      rethrow;
    } catch (_) {
      throw const Problem('网页暂时不可用，请在「我的」中检查登录状态');
    } finally {
      try {
        await view.runJavaScript('delete window.$key');
      } catch (_) {}
    }
  }
}
