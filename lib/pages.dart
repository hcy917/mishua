// ignore_for_file: deprecated_member_use
import 'package:flutter/material.dart' hide Clip;
import 'home.dart';
import 'model.dart';
import 'source.dart';

class Browse extends StatefulWidget {
  const Browse(
      {super.key,
      required this.store,
      required this.play,
      required this.author,
      this.query = '',
      this.creator});
  final Store store;
  final Clip? creator;
  final String query;
  final void Function(List<Clip>, int, Future<void> Function()?) play;
  final ValueChanged<Clip> author;
  @override
  State<Browse> createState() => _BrowseState();
}

class _BrowseState extends State<Browse> {
  late final input = TextEditingController(text: widget.query);
  Feed? feed;
  Json profile = {};
  @override
  void initState() {
    super.initState();
    if (widget.creator != null) {
      loadCreator(widget.creator!);
    } else if (widget.query.isNotEmpty) {
      search(widget.query);
    }
  }

  Future<void> loadCreator(Clip c) async {
    if (c.uid.isEmpty) return;
    feed = Feed(widget.store.source, 'posts', id: c.uid)..load();
    try {
      final j = await widget.store.source.request('user', id: c.uid);
      if (mounted) setState(() => profile = obj(j['user']));
    } catch (_) {/* The grid remains usable without a profile. */}
  }

  void search(String term) {
    if (term.trim().isEmpty) return;
    feed?.dispose();
    setState(() =>
        feed = Feed(widget.store.source, 'search', term: term.trim())..load());
  }

  @override
  void dispose() {
    input.dispose();
    feed?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final c = widget.creator, f = feed;
    return Scaffold(
        appBar: AppBar(
            title: c != null
                ? Text(c.author)
                : TextField(
                    controller: input,
                    autofocus: widget.query.isEmpty,
                    decoration: const InputDecoration(
                        hintText: '搜索抖音视频', border: InputBorder.none),
                    textInputAction: TextInputAction.search,
                    onSubmitted: search),
            actions: [
              if (c == null)
                TextButton(
                    onPressed: () => search(input.text),
                    child: const Text('搜索'))
            ]),
        body: SafeArea(
            child: Column(children: [
          if (c != null && profile.isNotEmpty)
            ListTile(
                title: Text(
                    '${number(profile['follower_count'])} 粉丝   ${number(profile['following_count'])} 关注   ${number(profile['aweme_count'])} 作品'),
                subtitle: Text(str(profile['signature']),
                    maxLines: 3, overflow: TextOverflow.ellipsis)),
          Expanded(
              child: f == null
                  ? Center(child: Text(c == null ? '输入关键词搜索视频' : '此作品没有提供作者标识'))
                  : ListenableBuilder(
                      listenable: f,
                      builder: (_, child) {
                        if (f.items.isEmpty) {
                          if (f.loading) {
                            return const Center(
                                child: CircularProgressIndicator());
                          }
                          return Center(
                              child: Padding(
                                  padding: const EdgeInsets.all(24),
                                  child: Column(
                                      mainAxisSize: MainAxisSize.min,
                                      children: [
                                        Text(f.error ?? '没有找到作品'),
                                        TextButton(
                                            onPressed: f.refresh,
                                            child: const Text('重试'))
                                      ])));
                        }
                        return VideoGrid(
                            key: ObjectKey(f),
                            store: widget.store,
                            items: f.items,
                            onTap: (i) => widget.play(f.items, i, f.load),
                            onAuthor: widget.author,
                            more: f.hasMore ? f.load : null,
                            refresh: f.refresh,
                            loading: f.loading,
                            error: f.error);
                      })),
        ])));
  }
}

class Comments extends StatefulWidget {
  const Comments(
      {super.key, required this.store, required this.clip, this.parent});
  final Store store;
  final Clip clip;
  final String? parent;
  @override
  State<Comments> createState() => _CommentsState();
}

class _CommentsState extends State<Comments> {
  final input = TextEditingController();
  final messages = <String, Json>{};
  String? error;
  int cursor = 0;
  bool loading = false, sending = false, more = true;
  @override
  void initState() {
    super.initState();
    load();
  }

  @override
  void dispose() {
    input.dispose();
    super.dispose();
  }

  Future<void> load({bool reset = false}) async {
    if (loading) return;
    setState(() {
      loading = true;
      error = null;
    });
    final before = reset ? 0 : cursor;
    try {
      final j = await widget.store.source.request(
          widget.parent == null ? 'comments' : 'replies',
          id: widget.parent ?? widget.clip.id,
          term: widget.clip.id,
          cursor: before);
      if (!mounted) return;
      final list = rows(j['items'] ?? j['comments']);
      if (reset) messages.clear();
      for (final row in list) {
        final m = obj(row);
        final id = str(m['cid'] ?? m['id']);
        if (id.isNotEmpty) messages[id] = m;
      }
      cursor = number(j['cursor']);
      more = yes(j['has_more']) && cursor != before && list.isNotEmpty;
    } catch (e) {
      error = e is Problem ? e.message : '评论加载失败';
    } finally {
      if (mounted) setState(() => loading = false);
    }
  }

  Future<void> send() async {
    if (sending || input.text.trim().isEmpty) return;
    setState(() => sending = true);
    try {
      await widget.store.source
          .request('comment', id: widget.clip.id, term: input.text.trim());
      if (!mounted) return;
      input.clear();
      widget.clip.comments++;
      FocusScope.of(context).unfocus();
      await load(reset: true);
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text(e is Problem ? e.message : '发布失败，已保留输入')));
      }
    } finally {
      if (mounted) setState(() => sending = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final entries = messages.entries.toList();
    return Padding(
        padding:
            EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(context).bottom),
        child: FractionallySizedBox(
            heightFactor: .82,
            child: SafeArea(
                top: false,
                child: Column(children: [
                  Text(
                      widget.parent == null
                          ? '评论 ${widget.clip.comments}'
                          : '查看回复',
                      style: Theme.of(context).textTheme.titleMedium),
                  Expanded(
                      child: ListView.builder(
                          itemCount: entries.length + 1,
                          itemBuilder: (context, i) {
                            if (i == entries.length) {
                              return Center(
                                  child: Padding(
                                      padding: const EdgeInsets.all(16),
                                      child: loading
                                          ? const CircularProgressIndicator()
                                          : more || error != null
                                              ? TextButton(
                                                  onPressed: load,
                                                  child: Text(error == null
                                                      ? '加载更多'
                                                      : '$error · 重试'))
                                              : Text(entries.isEmpty
                                                  ? '暂无评论'
                                                  : '没有更多了')));
                            }
                            final m = entries[i].value;
                            final replies = number(m['reply_comment_total']);
                            return ListTile(
                                title: Text(
                                    str(obj(m['user'])['nickname'] ?? '抖音用户'),
                                    style: Theme.of(context)
                                        .textTheme
                                        .labelMedium),
                                subtitle: Column(
                                    crossAxisAlignment:
                                        CrossAxisAlignment.start,
                                    children: [
                                      Text(str(m['text']),
                                          style: Theme.of(context)
                                              .textTheme
                                              .bodyLarge),
                                      if (replies > 0 && widget.parent == null)
                                        TextButton(
                                            onPressed: () =>
                                                showModalBottomSheet<void>(
                                                    context: context,
                                                    isScrollControlled: true,
                                                    showDragHandle: true,
                                                    builder: (_) => Comments(
                                                        store: widget.store,
                                                        clip: widget.clip,
                                                        parent:
                                                            entries[i].key)),
                                            child: Text('查看 $replies 条回复'))
                                    ]),
                                trailing: Text('♡ ${number(m['digg_count'])}'));
                          })),
                  if (widget.parent == null)
                    Padding(
                        padding: const EdgeInsets.symmetric(
                            horizontal: 16, vertical: 6),
                        child: Row(children: [
                          Expanded(
                              child: TextField(
                                  controller: input,
                                  enabled: !sending,
                                  decoration: const InputDecoration(
                                      hintText: '发一条评论…',
                                      border: InputBorder.none))),
                          TextButton(
                              onPressed: sending ? null : send,
                              child: Text(sending ? '发送中' : '发送'))
                        ])),
                ]))));
  }
}
