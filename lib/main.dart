// ignore_for_file: deprecated_member_use
import 'dart:async';
import 'dart:convert';
import 'package:flutter/material.dart' hide Clip;
import 'package:flutter_localizations/flutter_localizations.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:webview_flutter/webview_flutter.dart';
import 'home.dart';
import 'model.dart';
import 'player.dart';
import 'source.dart';
import 'pages.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(const Mishua());
}

class Mishua extends StatefulWidget {
  const Mishua({super.key});
  @override
  State<Mishua> createState() => _MishuaState();
}

class _MishuaState extends State<Mishua> {
  static const vault = FlutterSecureStorage();
  Store? store;
  final nav = GlobalKey<NavigatorState>();
  ThemeMode mode = ThemeMode.system;
  String? failure;
  @override
  void initState() {
    super.initState();
    boot();
  }

  Future<void> boot() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      final config =
          obj(jsonDecode(await vault.read(key: 'connection') ?? '{}'));
      mode = ThemeMode.values.firstWhere(
          (m) => m.name == prefs.getString('theme'),
          orElse: () => ThemeMode.system);
      final url = str(config['url']);
      final next = Store(
          url.isEmpty ? Device() : Server(Uri.parse(url), str(config['token'])),
          prefs,
          str(config['scope'] ?? 'device'));
      next.start();
      if (!mounted) {
        next.dispose();
        return;
      }
      final old = store;
      setState(() {
        store = next;
        failure = null;
      });
      WidgetsBinding.instance.addPostFrameCallback((_) {
        old?.dispose();
      });
    } catch (_) {
      if (mounted) setState(() => failure = '无法读取本机配置，请重试');
    }
  }

  @override
  void dispose() {
    store?.dispose();
    super.dispose();
  }

  Future<void> push(Widget child) =>
      nav.currentState!.push<void>(MaterialPageRoute(builder: (_) => child));
  Future<void> author(Clip c) =>
      push(Browse(store: store!, creator: c, play: play, author: author));
  void play(List<Clip> list, int index, Future<void> Function()? more) {
    final s = store!;
    push(Shorts(
        store: s,
        items: list,
        initial: index,
        loadMore: more,
        onAuthor: author,
        onComments: (c) => showModalBottomSheet<void>(
            context: nav.currentState!.overlay!.context,
            isScrollControlled: true,
            useSafeArea: true,
            showDragHandle: true,
            builder: (_) => Comments(store: s, clip: c))));
  }

  void settings() {
    final s = store!;
    push(Settings(
        store: s,
        mode: mode,
        onTheme: (m) {
          setState(() => mode = m);
          s.prefs.setString('theme', m.name);
        },
        onChange: (url, token) async {
          final scope = 'source-${DateTime.now().microsecondsSinceEpoch}';
          await vault.write(
              key: 'connection',
              value: jsonEncode({'url': url, 'token': token, 'scope': scope}));
          for (final key
              in s.prefs.getKeys().where((k) => k.startsWith('${s.scope}:'))) {
            await s.prefs.remove(key);
          }
          nav.currentState!.popUntil((r) => r.isFirst);
          await boot();
        }));
  }

  ThemeData theme(Brightness brightness) {
    final scheme = ColorScheme.fromSeed(
        seedColor: const Color(0xffed729c), brightness: brightness);
    return ThemeData(
        useMaterial3: true,
        colorScheme: scheme,
        scaffoldBackgroundColor: scheme.surface,
        appBarTheme: AppBarTheme(
            backgroundColor: scheme.surface,
            scrolledUnderElevation: 0,
            centerTitle: false),
        navigationBarTheme: NavigationBarThemeData(
            height: 66, backgroundColor: scheme.surfaceContainerLow));
  }

  @override
  Widget build(BuildContext context) => MaterialApp(
      navigatorKey: nav,
      title: '咪刷',
      builder: (context, navigator) {
        final device = store?.source;
        if (device is! Device) return navigator!;
        return ValueListenableBuilder(
          valueListenable: device.attached,
          child: navigator,
          builder: (context, view, child) =>
              Stack(fit: StackFit.expand, children: [
            if (view != null)
              Positioned(
                  left: 0,
                  top: 0,
                  width: 2,
                  height: 2,
                  child: ExcludeSemantics(
                      child: IgnorePointer(
                          child: WebViewWidget(
                              key: ObjectKey(view), controller: view)))),
            child!,
          ]),
        );
      },
      debugShowCheckedModeBanner: false,
      theme: theme(Brightness.light),
      darkTheme: theme(Brightness.dark),
      themeMode: mode,
      locale: const Locale('zh', 'CN'),
      supportedLocales: const [Locale('zh', 'CN')],
      localizationsDelegates: GlobalMaterialLocalizations.delegates,
      home: store == null
          ? Scaffold(
              body: Center(
                  child: failure == null
                      ? const CircularProgressIndicator()
                      : TextButton(onPressed: boot, child: Text(failure!))))
          : Home(
              key: ObjectKey(store),
              store: store!,
              play: play,
              search: (q) => push(
                  Browse(store: store!, query: q, play: play, author: author)),
              settings: settings,
              author: author));
}

class Settings extends StatefulWidget {
  const Settings(
      {super.key,
      required this.store,
      required this.mode,
      required this.onTheme,
      required this.onChange});
  final Store store;
  final ThemeMode mode;
  final ValueChanged<ThemeMode> onTheme;
  final Future<void> Function(String, String) onChange;
  @override
  State<Settings> createState() => _SettingsState();
}

class _SettingsState extends State<Settings> {
  late final source = widget.store.source;
  late final url = TextEditingController(
      text: source is Server ? (source as Server).base.toString() : '');
  final token = TextEditingController();
  late ThemeMode mode = widget.mode;
  bool busy = false;
  String? message;
  @override
  void dispose() {
    url.dispose();
    token.dispose();
    super.dispose();
  }

  Future<void> run(Future<void> Function() fn) async {
    if (busy) return;
    setState(() {
      busy = true;
      message = null;
    });
    try {
      await fn();
    } catch (e) {
      message = e is Problem ? e.message : '连接失败，请检查网络后重试';
    } finally {
      if (mounted) setState(() => busy = false);
    }
  }

  Future<void> login() async {
    final s = source;
    if (s is Device) {
      final web = await s.browser();
      if (!mounted) return;
      s.attached.value = null;
      await WidgetsBinding.instance.endOfFrame;
      if (!mounted) return;
      final route = MaterialPageRoute<void>(
          builder: (ctx) => Scaffold(
              appBar: AppBar(title: const Text('抖音网页登录'), actions: [
                IconButton(
                    onPressed: web.reload, icon: const Icon(Icons.refresh)),
                TextButton(
                    onPressed: () => Navigator.pop(ctx),
                    child: const Text('完成'))
              ]),
              body: SafeArea(child: WebViewWidget(controller: web))));
      await Navigator.push<void>(context, route);
      await route.completed;
      if (!mounted) return;
      s.attached.value = web;
      if (!mounted) return;
      await web.runJavaScript(
          "document.querySelectorAll('video,audio').forEach(v=>v.pause())");
    } else {
      final qr = await s.request('qr');
      if (!mounted) return;
      final verified = await showDialog<bool>(
          context: context, builder: (_) => Scan(source: s, data: qr));
      if (verified != true) return;
    }
    await widget.store.identity();
    if (!mounted) return;
    message = '已登录：${widget.store.nickname}';
    await widget.store.feed('recommend').refresh();
  }

  Future<void> apply() async {
    final entered = url.text.trim();
    final uri = Uri.tryParse(entered);
    if (entered.isNotEmpty && (uri == null || !Server.valid(uri))) {
      throw const Problem('请输入完整 HTTPS 地址，不要包含令牌、查询参数或片段');
    }
    final secret = token.text.trim();
    if (entered.isNotEmpty && secret.isEmpty) throw const Problem('请输入自托管服务令牌');
    final ok = await showDialog<bool>(
        context: context,
        builder: (ctx) => AlertDialog(
                title: const Text('切换连接？'),
                content: const Text('切换后会清除此连接在本机的推荐、历史记录与稍后看。'),
                actions: [
                  TextButton(
                      onPressed: () => Navigator.pop(ctx),
                      child: const Text('取消')),
                  FilledButton(
                      onPressed: () => Navigator.pop(ctx, true),
                      child: const Text('切换'))
                ]));
    if (ok == true) {
      await widget.onChange(entered, entered.isEmpty ? '' : secret);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
      appBar: AppBar(title: const Text('设置')),
      body: SafeArea(
          child: ListView(padding: const EdgeInsets.all(16), children: [
        ListTile(
            leading: const Icon(Icons.account_circle_outlined),
            title: Text(widget.store.nickname),
            subtitle:
                Text(source is Device ? '本机抖音网页 · 登录状态由站点保留' : '自托管服务 · 扫码登录'),
            trailing: FilledButton.tonal(
                onPressed: busy ? null : () => run(login),
                child: const Text('登录'))),
        if (source is Device)
          ListTile(
              title: const Text('退出本机登录'),
              leading: const Icon(Icons.logout),
              onTap: busy
                  ? null
                  : () => run(() async {
                        final ok = await showDialog<bool>(
                            context: context,
                            builder: (ctx) => AlertDialog(
                                    title: const Text('退出登录并清除本机记录？'),
                                    actions: [
                                      TextButton(
                                          onPressed: () => Navigator.pop(ctx),
                                          child: const Text('取消')),
                                      TextButton(
                                          onPressed: () =>
                                              Navigator.pop(ctx, true),
                                          child: const Text('退出'))
                                    ]));
                        if (ok == true) {
                          await (source as Device).logout();
                          await widget.onChange('', '');
                        }
                      })),
        if (busy) const LinearProgressIndicator(),
        if (message != null)
          Padding(padding: const EdgeInsets.all(12), child: Text(message!)),
        const Divider(),
        ListTile(
            leading: const Icon(Icons.palette_outlined),
            title: const Text('主题'),
            trailing: DropdownButton<ThemeMode>(
                value: mode,
                items: const [
                  DropdownMenuItem(
                      value: ThemeMode.system, child: Text('跟随系统')),
                  DropdownMenuItem(value: ThemeMode.light, child: Text('浅色')),
                  DropdownMenuItem(value: ThemeMode.dark, child: Text('深色'))
                ],
                onChanged: (v) {
                  if (v != null) {
                    setState(() => mode = v);
                    widget.onTheme(v);
                  }
                })),
        ListTile(
            leading: const Icon(Icons.history),
            title: const Text('清空观看历史'),
            onTap: () {
              widget.store.clearHistory();
              setState(() => message = '观看历史已清空');
            }),
        const Divider(),
        ExpansionTile(
            title: const Text('数据源'),
            subtitle: Text(source is Device ? '本机直连' : '已连接自托管服务'),
            children: [
              const Text(
                  '默认使用本机抖音网页。可选填自己部署的 hujinhao123/douyin-api 服务地址和令牌。请勿填写抖音 Cookie。清空地址可切回本机。'),
              TextField(
                  controller: url,
                  decoration: const InputDecoration(
                      labelText: '服务地址', hintText: 'https://example.com')),
              TextField(
                  controller: token,
                  obscureText: true,
                  enableSuggestions: false,
                  autocorrect: false,
                  decoration: const InputDecoration(labelText: '服务令牌')),
              const SizedBox(height: 12),
              FilledButton(
                  onPressed: busy ? null : () => run(apply),
                  child: const Text('保存并切换'))
            ]),
      ])));
}

class Scan extends StatefulWidget {
  const Scan({super.key, required this.source, required this.data});
  final Source source;
  final Json data;
  @override
  State<Scan> createState() => _ScanState();
}

class _ScanState extends State<Scan> {
  String status = '使用抖音扫码登录';
  @override
  void initState() {
    super.initState();
    poll();
  }

  Future<void> poll() async {
    final end = DateTime.now().add(const Duration(minutes: 5));
    while (mounted && DateTime.now().isBefore(end)) {
      await Future<void>.delayed(const Duration(seconds: 3));
      if (!mounted) return;
      try {
        final j =
            await widget.source.request('poll', id: str(widget.data['qr_id']));
        if (!mounted) return;
        if (j['status'] == 'confirmed') {
          Navigator.pop(context, true);
          return;
        }
        if (j['status'] == 'scanned') setState(() => status = '请在抖音确认登录');
        if (['failed', 'expired', 'cancelled'].contains(j['status'])) break;
      } catch (_) {
        break;
      }
    }
    if (mounted) setState(() => status = '二维码已失效，请重新登录');
  }

  @override
  Widget build(BuildContext context) {
    try {
      return AlertDialog(
          title: Text(status),
          content: Image.memory(
              base64Decode(str(widget.data['image_base64']).split(',').last),
              width: 230,
              height: 230));
    } catch (_) {
      return const AlertDialog(title: Text('二维码加载失败'));
    }
  }
}
