package com.szy.topcapsule;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 歌词：多源匹配 + 本地评分 + 磁盘缓存。
 *
 * 为什么不是「一个接口走到底」：
 *  - lrclib 的 /api/get 要求 歌名 + 歌手 + 时长 完全对齐，第三方播放器给的
 *    metadata 里带 "(feat. xxx)"、"- Remastered"、时长偏差一两秒都会 404；
 *  - 有些歌（尤其华语）只在网易云有，有些只在 lrclib 有。
 * 所以改成：拿纯歌名去各源「宽搜」，再在本地按 标题/歌手/时长 打分挑最像的一条。
 */
public class Lyrics {

    private static final String TAG = "TopCapsuleLyrics";

    /** 当前歌曲的歌词（null = 无） */
    public static volatile String[] lines = null;
    public static volatile long[] times = null;
    /** 逐字高亮时间戳：与 lines 平行，每行每个字符的开始时间（ms） */
    public static volatile long[][] wordTimes = null;
    /** 与 lines 平行的译文（仅展开卡片显示；无译文时为 null） */
    public static volatile String[] translations = null;
    private static final String TRANS_MARK = "\n<<<TOP_CAPSULE_TRANS>>>\n";
    /** 当前歌曲标识，用于判断是否需要重新拉取 */
    public static volatile String key = null;
    /** 0=空闲 1=匹配中 2=已拿到 3=确认没有 */
    public static volatile int status = 0;

    private static final Handler h = new Handler(Looper.getMainLooper());
    private static final Pattern TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?\\]");
    /** 增强歌词逐字标签：<mm:ss.xx,mm:ss.yy>字 */
    private static final Pattern WORD = Pattern.compile(
            "<(\\d{1,3}):(\\d{1,2})[.:](\\d{1,3})\\s*,\\s*(\\d{1,3}):(\\d{1,2})[.:](\\d{1,3})>");

    private static Context app;
    private static SettingsStore prefs;
    private static File dir;
    private static Runnable pending;
    private static String pendingKey;
    /** 失败的歌 60 秒内不再重试，避免播放器每次状态回调都发一遍请求 */
    private static String failKey;
    private static long failAt;
    /** 解析结果的内存缓存：同一首歌来回切换时直接上屏，不再出现「匹配中」 */
    private static final java.util.LinkedHashMap<String, Parsed> mem =
            new java.util.LinkedHashMap<String, Parsed>(8, 0.75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Parsed> e) {
                    return size() > 6;
                }
            };

    public static void attach(Context c) {
        if (app == null) {
            app = c.getApplicationContext();
            prefs = new SettingsStore(app);
            dir = new File(app.getFilesDir(), "lrc");
            if (!dir.exists()) dir.mkdirs();
        }
    }

    /**
     * 切歌时调用；相同歌曲忽略。
     * 先同步查内存 / 磁盘缓存 —— 命中就立刻上屏，不闪「正在匹配」；
     * 只有真的没有缓存时，才防抖 350ms 后走网络。
     */
    public static void request(final String title, final String artist, final String album,
                               final long durationMs) {
        if (title == null || title.trim().isEmpty()) return;
        if (prefs != null && !prefs.lyricsEnabled()) return;
        final String k = (title + "\u0001" + (artist == null ? "" : artist)).toLowerCase();
        if (k.equals(key)) return;
        if (k.equals(pendingKey) && pending != null) return;
        if (k.equals(failKey) && System.currentTimeMillis() - failAt < 60000) return;

        Parsed hit = cached(k, durationMs);
        if (hit != null) {
            if (pending != null) { h.removeCallbacks(pending); pending = null; pendingKey = null; }
            key = k;
            lines = hit.lines;
            times = hit.times;
            wordTimes = hit.words;
            translations = hit.trans;
            status = 2;
            IslandController.get().notifyChanged();
            return;
        }

        if (pending != null) h.removeCallbacks(pending);
        pendingKey = k;
        pending = new Runnable() {
            @Override public void run() {
                pending = null;
                pendingKey = null;
                if (k.equals(key) && status == 2) return;
                if (prefs == null || !prefs.lyricsEnabled()) return;
                key = k;
                Lyrics.lines = null;
                Lyrics.times = null;
                status = 1;
                IslandController.get().notifyChanged();
                background(k, title, artist, album, durationMs);
            }
        };
        h.postDelayed(pending, 150);
    }

    /** 同步取缓存：内存 → 磁盘，命中即解析 */
    private static Parsed cached(String k, long durationMs) {
        synchronized (mem) {
            Parsed p = mem.get(k);
            if (p != null && p.lines != null && p.lines.length > 0) return p;
        }
        String lrc = readCache(k);
        if (lrc == null || lrc.isEmpty()) return null;
        Parsed p = parse(lrc, durationMs);
        if (p == null || p.lines == null || p.lines.length == 0) return null;
        synchronized (mem) { mem.put(k, p); }
        return p;
    }

    /** 无歌可播时清空 */
    public static void clear() {
        if (pending != null) {
            h.removeCallbacks(pending);
            pending = null;
            pendingKey = null;
        }
        key = null;
        lines = null;
        times = null;
        wordTimes = null;
        translations = null;
        status = 0;
        failKey = null;
        failAt = 0;
    }

    /** 演示模式：内置一段原创短句，方便在没有任何播放器时看到完整效果 */
    public static void useDemo(long durationMs) {
        String[] ls;
        if (Loc.isEn(app)) {
            ls = new String[]{
                    "Wind slips through my fingers",
                    "Turning clouds into a river",
                    "I write today into a song",
                    "Sing it to the slowly brightening window",
                    "If you happen to look up too",
                    "Let us watch this moment of starlight"
            };
        } else {
            ls = new String[]{
                    "风从指缝穿过",
                    "把云吹成一条河",
                    "我把今天写成歌",
                    "唱给慢慢亮起的窗",
                    "如果你也恰好抬头",
                    "就一起看这片刻星光"
            };
        }
        long start = 6000, step = 9000;
        long[] tm = new long[ls.length];
        for (int i = 0; i < ls.length; i++) tm[i] = start + i * step;
        key = "\u0000demo";
        lines = ls;
        times = tm;
        wordTimes = synthesizeWords(ls, tm);
        translations = null;
        status = 2;
        failKey = null;
        failAt = 0;
    }

    private static void background(final String k, final String title, final String artist,
                                   final String album, final long durationMs) {
        new Thread(new Runnable() {
            @Override public void run() {
                String lrc = readCache(k);
                if (lrc == null && prefs.onlineLyrics()) lrc = fetch(k, title, artist, album, durationMs);
                if (lrc == null) {
                    publish(k, null, null, null, null);
                    scheduleRetry(k, title, artist, album, durationMs);
                    return;
                }
                final Parsed p = parse(lrc, durationMs);
                if (p == null || p.lines.length == 0) {
                    publish(k, null, null, null, null);
                    scheduleRetry(k, title, artist, album, durationMs);
                    return;
                }
                publish(k, p.lines, p.times, p.words, p.trans);
            }
        }, "lyrics").start();
    }

    /** 失败后 45 秒静默重试一次：不把状态改回「加载中」，界面就不会闪 */
    private static void scheduleRetry(final String k, final String title, final String artist,
                                      final String album, final long durationMs) {
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!k.equals(key) || status != 3) return;
                if (prefs == null || !prefs.onlineLyrics()) return;
                failKey = null;
                failAt = 0;
                background(k, title, artist, album, durationMs);
            }
        }, 45000);
    }

    private static void publish(final String k, final String[] ls, final long[] ts,
                                final long[][] wts, final String[] tls) {
        // 先写状态字段（volatile），再通知重绘：即使主线程一时间忙，
        // 下一帧绘制也能直接拿到歌词，不会出现「已经拿到却还显示暂无歌词」。
        if (!k.equals(key)) return;
        lines = ls;
        times = ts;
        wordTimes = wts != null ? wts : synthesizeWords(ls, ts);
        translations = tls;
        if (ls == null) {
            status = 3;
            // 关键：不清 key。清了的话播放器下一次状态回调会重新走一遍
            // 「加载中 → 失败」，表现就是歌词动不动闪一下「加载」。
            failKey = k;
            failAt = System.currentTimeMillis();
        } else {
            status = 2;
            failKey = null;
            failAt = 0;
            Parsed p = new Parsed();
            p.lines = ls;
            p.times = ts;
            p.words = wts;
            p.trans = tls;
            synchronized (mem) { mem.put(k, p); }
        }
        h.post(new Runnable() {
            @Override public void run() {
                IslandController.get().notifyChanged();
            }
        });
    }

    // ================= 网络 =================

    /** 三源并发 + 短超时：lrclib / 网易云 / 哔哩哔哩 AI 字幕，谁先拿到合格结果就先上屏 */
    private static String fetch(String k, String title, String artist, String album, long durationMs) {
        final String[] res = new String[3];
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(3);
        Thread t1 = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    res[0] = fromLrclib(title, artist, durationMs);
                    if (res[0] != null) Log.i(TAG, "hit lrclib: " + title);
                } catch (Throwable t) {
                    Log.w(TAG, "lrclib " + t.getClass().getSimpleName());
                } finally { latch.countDown(); }
            }
        }, "lyrics-lrclib");
        Thread t2 = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    res[1] = fromNetease(title, artist, durationMs);
                    if (res[1] != null) Log.i(TAG, "hit netease: " + title);
                } catch (Throwable t) {
                    Log.w(TAG, "netease " + t.getClass().getSimpleName());
                } finally { latch.countDown(); }
            }
        }, "lyrics-netease");
        Thread t3 = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    res[2] = fromBilibili(title, artist, durationMs);
                    if (res[2] != null) Log.i(TAG, "hit bilibili subtitle: " + title);
                } catch (Throwable t) {
                    Log.w(TAG, "bilibili " + t.getClass().getSimpleName());
                } finally { latch.countDown(); }
            }
        }, "lyrics-bilibili");
        t1.setDaemon(true); t2.setDaemon(true); t3.setDaemon(true);
        t1.start(); t2.start(); t3.start();
        try { latch.await(3600L, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Throwable ignored) {}
        String lrc = res[0] != null ? res[0] : (res[1] != null ? res[1] : res[2]);
        if (lrc != null) writeCache(k, lrc);
        return lrc;
    }

    /** 多人合唱 / 多艺术家时只取第一位用于检索，避免整串把搜索结果带空 */
    private static String firstArtist(String artist) {
        if (artist == null) return "";
        String a = artist.split("[/&,、|｜]", 2)[0].trim();
        return a.isEmpty() ? artist.trim() : a;
    }

    /** lrclib：宽搜纯歌名 → 本地打分挑最像的一条 */
    private static String fromLrclib(String title, String artist, long durationMs) {
        String q = queryTitle(title);
        String fa = firstArtist(artist);
        JSONArray arr = lrclibSearch(q + (fa.isEmpty() ? "" : " " + fa));
        if (arr == null || arr.length() == 0) arr = lrclibSearch(q);
        if (arr == null) return null;

        String best = null;
        double bestScore = 0;
        for (int i = 0; i < arr.length() && i < 20; i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String s = o.optString("syncedLyrics", "");
            if (s == null || s.trim().isEmpty() || "null".equals(s)) continue;
            double sc = score(o.optString("trackName", ""), o.optString("artistName", ""),
                    (long) o.optDouble("duration", 0), title, artist, durationMs);
            if (sc > bestScore) { bestScore = sc; best = s; }
        }
        Log.i(TAG, "lrclib q=" + q + " n=" + arr.length() + " best=" + bestScore);
        return bestScore >= 58 ? best : null;
    }

    private static JSONArray lrclibSearch(String q) {
        try {
            String body = http("https://lrclib.net/api/search?q=" + enc(q), null);
            if (body == null || body.isEmpty()) return null;
            return new JSONArray(body);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 网易云：中文歌覆盖最好；搜索接口对部分无版权歌仍能给出 id */
    private static String fromNetease(String title, String artist, long durationMs)
            throws Exception {
        String t = queryTitle(title);
        String fa = firstArtist(artist);
        String q = t + (fa.isEmpty() ? "" : " " + fa);
        String body = http("https://music.163.com/api/search/get?s=" + enc(q)
                + "&type=1&limit=10", "https://music.163.com/");
        // 第一次没结果时退化为只搜主歌名，再用完整 artist 打分筛选
        if (body == null || body.isEmpty()) {
            body = http("https://music.163.com/api/search/get?s=" + enc(t)
                    + "&type=1&limit=20", "https://music.163.com/");
        }
        if (body == null || body.isEmpty()) return null;
        JSONObject root = new JSONObject(body);
        JSONObject r = root.optJSONObject("result");
        if (r == null) return null;
        JSONArray songs = r.optJSONArray("songs");
        if (songs == null || songs.length() == 0) return null;

        long bestId = 0;
        double bestScore = 0;
        for (int i = 0; i < songs.length(); i++) {
            JSONObject o = songs.optJSONObject(i);
            if (o == null) continue;
            StringBuilder ar = new StringBuilder();
            JSONArray artists = o.optJSONArray("artists");
            if (artists != null) {
                for (int j = 0; j < artists.length(); j++) {
                    JSONObject a = artists.optJSONObject(j);
                    if (a == null) continue;
                    if (ar.length() > 0) ar.append('/');
                    ar.append(a.optString("name", ""));
                }
            }
            double sc = score(o.optString("name", ""), ar.toString(),
                    o.optLong("duration", 0) / 1000L, title, artist, durationMs);
            if (sc > bestScore) { bestScore = sc; bestId = o.optLong("id", 0); }
        }
        Log.i(TAG, "netease n=" + songs.length() + " best=" + bestScore + " id=" + bestId);
        // 标题完全相同即视为命中（多人合唱的 artist 字段常与搜索结果顺序不同）
        if (bestId == 0 || bestScore < 40) return null;

        String lb = http("https://music.163.com/api/song/lyric?id=" + bestId
                + "&lv=-1&kv=-1&tv=-1", "https://music.163.com/");
        if (lb == null || lb.isEmpty()) return null;
        JSONObject lo = new JSONObject(lb);
        JSONObject lrcObj = lo.optJSONObject("lrc");
        String s = lrcObj == null ? null : lrcObj.optString("lyric", null);
        if (s == null || s.trim().isEmpty() || "null".equals(s)) return null;
        JSONObject tObj = lo.optJSONObject("tlyric");
        String tr = tObj == null ? null : tObj.optString("lyric", null);
        if (tr != null && !tr.trim().isEmpty() && !"null".equals(tr)) return s + TRANS_MARK + tr;
        return s;
    }

    // ================= 匹配打分 =================

    /**
     * 标题 0~100 + 歌手 0~42 + 时长 0~32，60 分以上才认为「是这首歌」。
     * 时长差太远会倒扣，用来排除同名翻唱 / 现场版。
     */
    private static double score(String candTitle, String candArtist, long candDurS,
                                String wantTitle, String wantArtist, long wantDurMs) {
        String a = norm(candTitle), b = norm(wantTitle);
        if (a.isEmpty() || b.isEmpty()) return 0;

        double s;
        if (a.equals(b)) s = 100;
        else if (a.contains(b) || b.contains(a)) s = 70;
        else s = 48.0 * lcs(a, b) / Math.max(1, Math.max(a.length(), b.length()));

        if (wantArtist != null && !wantArtist.trim().isEmpty()) {
            String x = norm(candArtist), y = norm(wantArtist);
            if (!x.isEmpty() && (x.contains(y) || y.contains(x))) s += 42;
            else s += 14 * overlap(x, y);
        } else {
            s += 20;
        }

        if (wantDurMs > 20000 && candDurS > 0) {
            long d = Math.abs(candDurS - wantDurMs / 1000L);
            if (d <= 3) s += 32;
            else if (d <= 8) s += 18;
            else if (d <= 20) s += 5;
            else if (d > 60) s -= 25;
        }
        return s;
    }

    /** 归一化：去括号内容、去 feat/remaster 等尾巴、去标点、小写 */
    private static String norm(String s) {
        if (s == null) return "";
        String t = s.toLowerCase();
        // 副标题用 | 分隔（如「空 | 怎么越看越中庸」），比对时以主标题为准
        t = t.replaceAll("[|｜].*$", " ");
        t = t.replaceAll("[\\(\\)\\[\\]\\{\\}（）【】]", " ");
        t = t.replaceAll("(?i)\\b(feat|ft|featuring|prod|remaster(ed)?|live|version|edit|mix|acoustic|demo)\\b.*$", " ");
        t = t.replaceAll("[\\p{Punct}\\s·•・、，。！？：；“”‘’…—-]+", "");
        return t.trim();
    }

    /** 送去搜索的歌名：只去掉括号与破折号尾巴，保留原始大小写与空格 */
    private static String queryTitle(String title) {
        if (title == null) return "";
        // 去掉 | / ｜ 后的副标题，避免整串拿去搜索命中不到原曲（如陈粒「空 | 怎么越看越中庸」）
        String t = title.split("[|｜]", 2)[0];
        t = t.replaceAll("[\\(\\)\\[\\]（）【】]", " ");
        t = t.replaceAll("(?i)\\s*[-–—]\\s*(remaster(ed)?|live|acoustic|demo|version|edit).*$", " ");
        t = t.replaceAll("(?i)\\b(feat\\.?|ft\\.?|featuring)\\s+.*$", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    private static int lcs(String a, String b) {
        int n = a.length(), m = b.length();
        if (n == 0 || m == 0) return 0;
        if (n * m > 40000) {   // 太长就退化成前缀比较，避免卡线程
            int i = 0;
            while (i < n && i < m && a.charAt(i) == b.charAt(i)) i++;
            return i;
        }
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        int best = 0;
        for (int i = 1; i <= n; i++) {
            for (int j = 1; j <= m; j++) {
                cur[j] = a.charAt(i - 1) == b.charAt(j - 1) ? prev[j - 1] + 1 : 0;
                if (cur[j] > best) best = cur[j];
            }
            int[] tmp = prev; prev = cur; cur = tmp;
            java.util.Arrays.fill(cur, 0);
        }
        return best;
    }

    private static double overlap(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        String[] ta = a.split("[/&,]");
        String[] tb = b.split("[/&,]");
        int hit = 0;
        for (String x : ta) {
            for (String y : tb) {
                if (x.isEmpty() || y.isEmpty()) continue;
                if (x.contains(y) || y.contains(x)) { hit++; break; }
            }
        }
        return ta.length == 0 ? 0 : Math.min(1.0, hit / (double) ta.length);
    }

    /**
     * 哔哩哔哩 AI 字幕：视频没有歌词时，按标题检索公开视频并拉取官方/AI 字幕。
     * 仅作第三顺位兜底，失败时静默返回 null，不影响音乐歌词。
     */
    private static String fromBilibili(String title, String artist, long durationMs) throws Exception {
        String q = queryTitle(title);
        if (q.isEmpty()) return null;
        String search = http("https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword="
                + enc(q) + "&page=1", "https://www.bilibili.com/");
        if (search == null || search.isEmpty()) return null;
        JSONObject data = new JSONObject(search).optJSONObject("data");
        JSONArray vids = data == null ? null : data.optJSONArray("result");
        if (vids == null || vids.length() == 0) return null;

        String bestBvid = null;
        double bestScore = 0;
        for (int i = 0; i < vids.length() && i < 10; i++) {
            JSONObject o = vids.optJSONObject(i);
            if (o == null) continue;
            String bvid = o.optString("bvid", "");
            if (bvid.isEmpty()) continue;
            String vt = o.optString("title", "").replaceAll("<[^>]+>", "");
            String va = o.optString("author", "");
            String dur = o.optString("duration", "");
            long dsec = 0;
            try {
                String[] pp = dur.split(":");
                if (pp.length == 2) dsec = Long.parseLong(pp[0]) * 60 + Long.parseLong(pp[1]);
                else if (pp.length == 3) dsec = Long.parseLong(pp[0]) * 3600
                        + Long.parseLong(pp[1]) * 60 + Long.parseLong(pp[2]);
            } catch (Throwable ignored) {}
            double sc = score(vt, va, dsec, title, artist, durationMs);
            if (sc > bestScore) { bestScore = sc; bestBvid = bvid; }
        }
        if (bestBvid == null || bestScore < 55) return null;

        String pv = http("https://api.bilibili.com/x/player/v2?bvid=" + enc(bestBvid),
                "https://www.bilibili.com/video/" + bestBvid);
        if (pv == null || pv.isEmpty()) return null;
        JSONObject pd = new JSONObject(pv).optJSONObject("data");
        JSONObject sub = pd == null ? null : pd.optJSONObject("subtitle");
        JSONArray subs = sub == null ? null : sub.optJSONArray("subtitles");
        if (subs == null || subs.length() == 0) return null;

        String url = null;
        for (int i = 0; i < subs.length(); i++) {
            JSONObject o = subs.optJSONObject(i);
            if (o == null) continue;
            String u = o.optString("subtitle_url", "");
            if (u.isEmpty()) continue;
            if (url == null) url = u;
            if (o.optString("lan", "").startsWith("zh")) { url = u; break; }
        }
        if (url == null) return null;
        if (url.startsWith("//")) url = "https:" + url;
        String body = http(url, "https://www.bilibili.com/");
        if (body == null || body.isEmpty()) return null;
        JSONArray lines = new JSONObject(body).optJSONArray("body");
        if (lines == null || lines.length() == 0) return null;

        StringBuilder lrc = new StringBuilder();
        for (int i = 0; i < lines.length(); i++) {
            JSONObject b = lines.optJSONObject(i);
            if (b == null) continue;
            String c = b.optString("content", "").trim();
            if (c.isEmpty()) continue;
            long ms = (long) (b.optDouble("from", 0) * 1000);
            lrc.append('[').append(String.format(java.util.Locale.ROOT, "%02d:%06.3f",
                    ms / 60000, (ms % 60000) / 1000.0)).append(']').append(c).append('\n');
        }
        return lrc.length() > 0 ? lrc.toString() : null;
    }

    private static String http(String url, String referer) throws Exception {
        HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(1800);
        cn.setReadTimeout(2500);
        cn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile");
        cn.setRequestProperty("Accept", "application/json, text/plain, */*");
        if (referer != null) cn.setRequestProperty("Referer", referer);
        try {
            int code = cn.getResponseCode();
            if (code != 200) return "";
            InputStream in = cn.getInputStream();
            BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String s;
            while ((s = r.readLine()) != null) sb.append(s).append('\n');
            r.close();
            return sb.toString();
        } finally {
            try { cn.disconnect(); } catch (Throwable ignored) {}
        }
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Throwable t) { return s; }
    }

    // ================= 解析 =================

    public static class Parsed {
        public String[] lines;
        public long[] times;
        public long[][] words;
        public String[] trans;
    }

    public static Parsed parse(String raw, long durationMs) {
        String transRaw = null;
        if (raw != null && raw.contains(TRANS_MARK.trim())) {
            int cut = raw.indexOf(TRANS_MARK.trim());
            transRaw = raw.substring(cut + TRANS_MARK.trim().length());
            raw = raw.substring(0, cut);
        }
        Parsed p = parseLrc(raw, durationMs);
        if (p == null) return null;
        if (transRaw != null) {
            Parsed tp = parseLrc(transRaw, durationMs);
            if (tp != null && tp.lines != null) p.trans = alignTranslation(p.times, tp.times, tp.lines);
        }
        return p;
    }

    /** 按时间戳把译文对齐到原歌词行 */
    private static String[] alignTranslation(long[] base, long[] tTimes, String[] tLines) {
        String[] out = new String[base.length];
        int j = 0;
        for (int i = 0; i < base.length; i++) {
            while (j < tTimes.length && tTimes[j] <= base[i] + 150) j++;
            if (j > 0 && j - 1 < tLines.length) {
                String v = tLines[j - 1];
                out[i] = v == null || v.isEmpty() ? null : v;
            }
        }
        return out;
    }

    private static Parsed parseLrc(String raw, long durationMs) {
        List<long[]> ts = new ArrayList<>();
        List<String> tx = new ArrayList<>();
        List<long[]> wordsByLine = new ArrayList<>();
        String[] rows = raw.replace("\r", "").split("\n");
        for (String row : rows) {
            if (row == null) continue;
            String line = row.trim();
            if (line.isEmpty()) continue;
            Matcher m = TIME.matcher(line);
            int lastEnd = -1;
            long t = -1;
            while (m.find()) {
                t = toMs(m);
                lastEnd = m.end();
            }
            if (lastEnd < 0) continue;         // 没有时间标签 → 认为是纯文本歌词，走下面兜底
            String text = line.substring(lastEnd).trim();
            if (text.isEmpty()) continue;
            String[] out = stripWordTags(text);
            ts.add(new long[]{t});
            tx.add(out[0]);
            wordsByLine.add(out[1] == null ? null : parseWordTimes(out[1], out[0].length()));
        }

        if (tx.size() >= 2 && ts.size() == tx.size()) {
            List<Integer> idx = new ArrayList<>();
            for (int i = 0; i < ts.size(); i++) idx.add(i);
            Collections.sort(idx, new Comparator<Integer>() {
                @Override public int compare(Integer a, Integer b) {
                    return Long.compare(ts.get(a)[0], ts.get(b)[0]);
                }
            });
            String[] ls = new String[idx.size()];
            long[] tm = new long[idx.size()];
            long[][] wt = new long[idx.size()][];
            for (int i = 0; i < idx.size(); i++) {
                int src = idx.get(i);
                ls[i] = tx.get(src);
                tm[i] = ts.get(src)[0];
                wt[i] = wordsByLine.get(src);
            }
            Parsed p = new Parsed();
            p.lines = ls;
            p.times = tm;
            p.words = fillMissingWords(ls, tm, wt);
            return p;
        }

        // 纯文本歌词：按总时长平均分配，仍然能滚动
        List<String> plain = new ArrayList<>();
        for (String row : rows) {
            String line = row == null ? "" : row.trim();
            if (line.isEmpty()) continue;
            if (TIME.matcher(line).find()) continue;
            plain.add(line);
        }
        if (plain.size() < 2) return null;
        long dur = durationMs > 30000 ? durationMs : Math.max(60000, plain.size() * 4000L);
        String[] ls = plain.toArray(new String[0]);
        long[] tm = new long[ls.length];
        for (int i = 0; i < ls.length; i++) tm[i] = (long) (dur * (i / (double) ls.length));
        Parsed p = new Parsed();
        p.lines = ls;
        p.times = tm;
        p.words = synthesizeWords(ls, tm);
        return p;
    }

    /** 去掉行内 <start,end> 逐字标签，返回 [纯文本, 逐字标签串] */
    private static String[] stripWordTags(String s) {
        Matcher m = WORD.matcher(s);
        StringBuilder plain = new StringBuilder();
        StringBuilder tags = new StringBuilder();
        int last = 0;
        while (m.find()) {
            plain.append(s, last, m.start());
            tags.append(s, m.start(), m.end());
            last = m.end();
        }
        plain.append(s, last, s.length());
        return new String[]{plain.toString().trim(), tags.length() > 0 ? tags.toString() : null};
    }

    /** 把增强歌词标签里的起始时间对齐到每个字符 */
    private static long[] parseWordTimes(String tagText, int len) {
        long[] wt = new long[len];
        Matcher m = WORD.matcher(tagText);
        int ci = 0;
        long last = 0;
        while (m.find()) {
            long st = wordMs(m.group(1), m.group(2), m.group(3));
            while (ci < len && Character.isWhitespace(tagText.charAt(Math.min(tagText.length() - 1, ci)))) ci++;
            if (ci >= len) break;
            // 一个标签可能覆盖多个字符（连续相同时间的字共享一个起始时间）
            int end = tagText.indexOf('<', m.end());
            int cnt = Math.max(1, (end < 0 ? tagText.length() : end) - m.end());
            for (int k = 0; k < cnt && ci < len; k++, ci++) wt[ci] = st;
            last = st;
        }
        while (ci < len) wt[ci++] = last;
        return wt;
    }

    private static long wordMs(String a, String b, String c) {
        try {
            long min = Long.parseLong(a), sec = Long.parseLong(b);
            long ms = c.length() == 1 ? Long.parseLong(c) * 100
                    : c.length() == 2 ? Long.parseLong(c) * 10 : Long.parseLong(c);
            return min * 60000 + sec * 1000 + ms;
        } catch (Throwable t) { return 0; }
    }

    /** 没有真实逐字时间戳时，按行时长为每字分配起始时间，仍有逐字高亮动效 */
    private static long[][] synthesizeWords(String[] ls, long[] tm) {
        if (ls == null || tm == null) return null;
        long[][] out = new long[ls.length][];
        for (int i = 0; i < ls.length; i++) {
            String line = ls[i] == null ? "" : ls[i];
            int n = line.length();
            long[] w = new long[n];
            long t0 = tm[i];
            long t1 = i + 1 < tm.length ? tm[i + 1] : t0 + 4000L;
            long span = Math.max(600L, Math.min(12000L, t1 - t0));
            for (int j = 0; j < n; j++) {
                w[j] = t0 + (long) (span * (j / (double) Math.max(1, n)));
            }
            out[i] = w;
        }
        return out;
    }

    private static long[][] fillMissingWords(String[] ls, long[] tm, long[][] src) {
        long[][] out = synthesizeWords(ls, tm);
        if (src != null) {
            for (int i = 0; i < src.length && i < out.length; i++) {
                if (src[i] != null && src[i].length == out[i].length) out[i] = src[i];
            }
        }
        return out;
    }

    private static long toMs(Matcher m) {
        try {
            long min = Long.parseLong(m.group(1));
            long sec = Long.parseLong(m.group(2));
            String f = m.group(3);
            long ms = 0;
            if (f != null) {
                if (f.length() == 1) ms = Long.parseLong(f) * 100;
                else if (f.length() == 2) ms = Long.parseLong(f) * 10;
                else ms = Long.parseLong(f);
            }
            return min * 60000 + sec * 1000 + ms;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 与 {@link #indexAt} 相同，但不做 120ms 预判：滚动动画需要严格的换句时刻 */
    public static int indexAtExact(long posMs) {
        long[] tm = times;
        if (tm == null || tm.length == 0) return -1;
        int lo = 0, hi = tm.length - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (tm[mid] <= posMs) { ans = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        return ans;
    }

    /** 当前应高亮的行；返回 -1 表示还没到第一句 */
    public static int indexAt(long posMs) {
        long[] tm = times;
        if (tm == null || tm.length == 0) return -1;
        int lo = 0, hi = tm.length - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (tm[mid] <= posMs + 120) { ans = mid; lo = mid + 1; }
            else hi = mid - 1;
        }
        return ans;
    }

    /** 行间插值：0~1，用于让歌词平滑上移而不是硬跳 */
    public static float progressToNext(long posMs) {
        long[] tm = times;
        int i = indexAt(posMs);
        if (tm == null || i < 0 || i + 1 >= tm.length) return 1f;
        long a = tm[i], b = tm[i + 1];
        if (b <= a) return 1f;
        float f = (posMs - a) / (float) (b - a);
        return f < 0f ? 0f : (f > 1f ? 1f : f);
    }

    // ================= 缓存 =================

    private static File cacheFile(String k) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(k.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return new File(dir, sb.toString() + ".lrc");
        } catch (Throwable t) {
            return new File(dir, "last.lrc");
        }
    }

    private static String readCache(String k) {
        try {
            File f = cacheFile(k);
            if (!f.exists() || f.length() == 0 || f.length() > 200 * 1024) return null;
            byte[] buf = new byte[(int) f.length()];
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            int n = in.read(buf);
            in.close();
            return n <= 0 ? null : new String(buf, 0, n, "UTF-8");
        } catch (Throwable t) { return null; }
    }

    private static void writeCache(String k, String lrc) {
        try {
            File f = cacheFile(k);
            FileOutputStream out = new FileOutputStream(f);
            out.write(lrc.getBytes("UTF-8"));
            out.close();
        } catch (Throwable ignored) {}
    }
}
