// ignore_for_file: deprecated_member_use
import 'dart:async';
import 'dart:convert';
import 'package:flutter/material.dart' hide Clip;
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:miushua/home.dart';
import 'package:miushua/model.dart';
import 'package:miushua/source.dart';
import 'package:shared_preferences/shared_preferences.dart';

Json item(int i) => {
      'aweme_id': '$i',
      'desc': '视频$i',
      'author': {'nickname': '作者$i', 'sec_uid': 'u$i'},
      'video': {
        'duration': 5000,
        'play_addr': {
          'url_list': ['https://example.org/$i.mp4?secret=123']
        }
      }
    };

class Fake extends Source {
  int requests = 0;
  late Future<Json> Function() next;
  @override
  Future<Json> request(String op,
      {String id = '',
      String term = '',
      int cursor = 0,
      int page = 1,
      String searchId = ''}) {
    requests++;
    return next();
  }
}

class ShortBatch extends Device {
  final calls = <String>[];
  final featured = Completer<Json>();
  @override
  Future<Json> request(String op,
      {String id = '',
      String term = '',
      int cursor = 0,
      int page = 1,
      String searchId = ''}) async {
    calls.add(op);
    if (op == 'recommend') {
      return {
        'items': [item(1)]
      };
    }
    return featured.future;
  }
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  test('推荐首条先展示，精选只补一次，播放队列接收去重后的新作品', () async {
    final api = ShortBatch();
    final feed = Feed(api, 'recommend');
    final done = feed.refresh();
    await Future<void>.delayed(Duration.zero);
    final queue = feed.items;
    expect(queue.single.id, '1');
    expect(identical(done, feed.load()), isTrue);
    api.featured.complete({
      'items': [item(1), item(2), item(3)]
    });
    await done;
    expect(queue.map((v) => v.id), ['1', '2', '3']);
    expect(api.calls, ['recommend', 'featured']);
    feed.dispose();
    api.close();
  });
  setUp(() => SharedPreferences.setMockInitialValues({}));
  test('优先站点提供的播放跳转，拒绝不安全地址和图集', () {
    expect(
        playback({
          'url_list': [
            'https://cdn.test/a',
            'https://www.douyin.com/aweme/v1/play/?video_id=abc'
          ]
        }),
        'https://www.douyin.com/aweme/v1/play/?video_id=abc');
    expect(playback(['javascript:alert(1)', 'http://cdn.test/a']), isEmpty);
    expect(
        Clip.parse({
          ...item(2),
          'images': [1]
        }),
        isNull);
    expect(() => check({'status_code': 2483}), throwsA(isA<Problem>()));
    expect(() => check({'dry_run': true}), throwsA(isA<Problem>()));
  });
  test('点赞失败不改变数量，成功同步到同一个历史条目', () async {
    final api = Fake()..next = () async => throw const Problem('登录已失效');
    final s = Store(api, await SharedPreferences.getInstance(), 'like');
    final c = Clip.parse(item(3))!;
    s.watched(c);
    await expectLater(s.like(c), throwsA(isA<Problem>()));
    expect(c.likes, 0);
    api.next = () async => {'status_code': 0};
    await s.like(c);
    expect(s.history.single.likes, 1);
    expect(c.liked, isTrue);
    s.dispose();
  });
  test('推荐合并并发请求、去重、阻止重复页循环', () async {
    final c = Completer<Json>();
    final api = Fake()..next = () => c.future;
    final f = Feed(api, 'recommend');
    final first = f.load();
    expect(identical(first, f.load()), isTrue);
    c.complete({
      'aweme_list': [
        item(1),
        item(1),
        item(2),
        {'id': 4}
      ]
    });
    await first;
    expect(f.items.length, 2);
    expect(api.requests, 1);
    await f.load();
    await f.load();
    expect(api.requests, 2);
    expect(f.hasMore, isFalse);
    expect(f.items.length, 2);
    api.next = () async => throw const Problem('断网');
    await f.refresh();
    expect(f.error, '断网');
    expect(f.items.length, 2);
  });
  test('缓存命中不启动页面，切换分区仍复用历史，播放地址不落盘', () async {
    final prefs = await SharedPreferences.getInstance();
    final api = Fake()
      ..next = () async => {
            'aweme_list': [item(1)]
          };
    final s = Store(api, prefs, 'test')..start();
    await s.feed('recommend').load();
    final clip = s.feed('recommend').items.single;
    s.watched(clip);
    s.watched(clip);
    s.toggle(clip);
    expect(s.history.length, 1);
    s.dispose();
    final again = Store(api, prefs, 'test')..start();
    expect(again.feed('recommend').items.single.url, isEmpty);
    expect(api.requests, 1);
    expect(again.history.single.id, '1');
    expect(again.saved(clip), isTrue);
    expect(prefs.getString('test:home'), isNot(contains('secret')));
    again.dispose();
  });
  test('服务请求使用鉴权头、不跟随跳转，兼容归一化的作品与游标', () async {
    final api = Server(Uri.parse('https://example.org/base'), 'test-token',
        client: MockClient((r) async {
      expect(r.headers['Authorization'], 'Bearer test-token');
      expect(r.followRedirects, isFalse);
      expect(r.url.path, '/base/api/search');
      expect(r.url.queryParameters['keyword'], '猫');
      return http.Response.bytes(
          utf8.encode(jsonEncode({
            'items': [
              {
                'id': '123',
                'desc': '猫',
                'video': {'duration_ms': 100, 'play_addr': 'https://cdn.test/a'}
              }
            ],
            'has_more': true,
            'cursor': 10
          })),
          200);
    }));
    final f = Feed(api, 'search', term: '猫');
    await f.load();
    expect(f.items.single.title, '猫');
    expect(f.hasMore, isTrue);
    api.close();
    expect(Server.valid(Uri.parse('http://public.example/')), isFalse);
    expect(Server.valid(Uri.parse('https://user:pass@test.com')), isFalse);
  });
  testWidgets('窄屏首页右上角入口和卡片选择不同的起始位置', (tester) async {
    tester.view.physicalSize = const Size(360, 760);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    final api = Fake()
      ..next = () async => {
            'aweme_list': [item(1), item(2)]
          };
    final store = Store(api, await SharedPreferences.getInstance(), 'test')
      ..start();
    await store.feed('recommend').load();
    int? index;
    await tester.pumpWidget(MaterialApp(
        home: Home(
            store: store,
            play: (items, i, load) => index = i,
            search: (_) {},
            settings: () {},
            author: (_) {})));
    await tester.pumpAndSettle();
    expect(tester.getCenter(find.text('刷视频')).dx, greaterThan(285));
    await tester.tap(find.text('刷视频'));
    expect(index, 0);
    await tester.tap(find.text('视频2'));
    expect(index, 1);
    expect(api.requests, 1);
    expect(tester.takeException(), isNull);
  });
}
