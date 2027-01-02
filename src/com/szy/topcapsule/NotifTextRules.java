package com.szy.topcapsule;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通知文本结构化解析规则（解耦第 5 步：图形化规则引擎，纯逻辑、不依赖任何 View）。
 *
 * 设计：
 *  - 用户在设置页只用按钮选择「匹配方式 / 命中动作 / 应用范围」，底层自动生成安全正则；
 *  - 高级用户可切换「原始正则」，仍走 NotifyRules.safeCompile 的安全口径；
 *  - 按包名自动分派：包名为空表示对全部应用生效，非空支持 "*" 通配；
 *  - 预置规则按 id 合并，不覆盖用户已修改的字段；
 *  - 解析结果只留在内存与本机 SharedPreferences，不联网、不上传通知正文。
 */
public final class NotifTextRules {

    // ---------- 匹配方式（图形化按钮选项） ----------
    /** 包含指定关键词 */
    public static final int KIND_CONTAINS = 0;
    /** 提取第一个 N% 作为进度 */
    public static final int KIND_PERCENT = 1;
    /** 提取多组「名称 — 电量%」（如 UniBattery 的设备电量行） */
    public static final int KIND_NAME_PERCENT = 2;
    /** 提取传输速率（如 1.2 MB/s） */
    public static final int KIND_SPEED = 3;
    /** 高级：原始正则，取第 1 捕获组为摘要 */
    public static final int KIND_CUSTOM = 4;

    public static final String[] KIND_NAMES = {
            "包含关键词", "提取百分比", "提取多组设备电量", "提取传输速率", "原始正则"
    };

    // ---------- 命中动作（图形化按钮选项） ----------
    /** 在通知卡显示解析摘要 */
    public static final int ACT_SUMMARY = 0;
    /** 写入通知卡进度条 */
    public static final int ACT_PROGRESS = 1;
    /** 作为蓝牙设备电量来源（覆盖系统电量缓存） */
    public static final int ACT_BT = 2;
    /** 仅记录命中次数，不改变胶囊显示 */
    public static final int ACT_IGNORE = 3;

    public static final String[] ACT_NAMES = {
            "显示解析摘要", "写入进度条", "蓝牙电量来源", "仅记录"
    };

    /** 一条设备电量：名称 + 0~100 电量 */
    public static final class Pair {
        public final String name;
        public final int level;
        public Pair(String name, int level) {
            this.name = name;
            this.level = level;
        }
        @Override public String toString() {
            return name + " " + level + "%";
        }
    }

    /** 一条规则 */
    public static final class Rule {
        public String id = "";
        public String label = "";
        /** 包名："" = 所有应用；支持 * 通配 */
        public String pkg = "";
        /** 关键词：可作为前置门控；KIND_CONTAINS 时即要包含的文本 */
        public String keyword = "";
        /** 原始正则：仅 KIND_CUSTOM 使用 */
        public String regex = "";
        public int kind = KIND_CONTAINS;
        public int action = ACT_SUMMARY;
        public boolean enabled = true;
        public boolean builtin = false;
        public int hitCount = 0;

        public JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("id", id);
                o.put("label", label);
                o.put("pkg", pkg);
                o.put("keyword", keyword);
                o.put("regex", regex);
                o.put("kind", kind);
                o.put("action", action);
                o.put("enabled", enabled);
                o.put("builtin", builtin);
                o.put("hitCount", hitCount);
                return o;
            } catch (Throwable t) {
                return new JSONObject();
            }
        }

        public static Rule fromJson(JSONObject o) {
            Rule r = new Rule();
            try {
                r.id = o.optString("id", "");
                r.label = o.optString("label", "");
                r.pkg = o.optString("pkg", "");
                r.keyword = o.optString("keyword", "");
                r.regex = o.optString("regex", "");
                r.kind = clampInt(o.optInt("kind", KIND_CONTAINS), 0, KIND_CUSTOM);
                r.action = clampInt(o.optInt("action", ACT_SUMMARY), 0, ACT_IGNORE);
                r.enabled = o.optBoolean("enabled", true);
                r.builtin = o.optBoolean("builtin", false);
                r.hitCount = Math.max(0, o.optInt("hitCount", 0));
            } catch (Throwable ignored) {}
            return r;
        }
    }

    /** 解析结果 */
    public static final class Result {
        public final Rule rule;
        public final String summary;
        public final int percent;
        public final String speed;
        public final List<Pair> pairs;
        public final Map<String, String> fields;

        Result(Rule rule, String summary, int percent, String speed,
               List<Pair> pairs, Map<String, String> fields) {
            this.rule = rule;
            this.summary = summary;
            this.percent = percent;
            this.speed = speed;
            this.pairs = pairs;
            this.fields = fields;
        }
    }

    private NotifTextRules() {}

    private static int clampInt(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 仅构造预置规则，不入库 */
    public static Rule preset(int index) {
        Rule r = new Rule();
        r.builtin = true;
        r.enabled = false; // 预置默认关闭，由用户核对后开启，避免误改系统行为
        if (index == 0) {
            r.id = "unibattery_devices";
            r.label = "UniBattery 设备电量";
            r.pkg = ""; // 通知来源包名因 ROM 而异，按文本自动识别更稳
            r.kind = KIND_NAME_PERCENT;
            r.keyword = "devices connected";
            r.action = ACT_BT;
        } else if (index == 1) {
            r.id = "syncthing_transfer";
            r.label = "Syncthing 传输";
            r.pkg = "com.github.catfriend1.syncthingandroid";
            r.kind = KIND_CONTAINS;
            r.keyword = ""; // 等真实通知样例：粘贴到实时预览后点选关键词
            r.action = ACT_SUMMARY;
        }
        return r;
    }

    public static int presetCount() { return 2; }

    /** 图形化选项 → 安全正则；KIND_CUSTOM 直接用用户正则；null 表示规则不完整 */
    public static String buildRegex(Rule r) {
        if (r == null) return null;
        if (r.kind == KIND_CUSTOM) {
            String raw = r.regex == null ? "" : r.regex.trim();
            return NotifyRules.safeCompile(raw) != null ? raw : null;
        }
        if (r.kind == KIND_CONTAINS) {
            String kw = r.keyword == null ? "" : r.keyword.trim();
            return kw.isEmpty() ? null : Pattern.quote(kw);
        }
        if (r.kind == KIND_PERCENT) {
            return "(\\d{1,3})\\s*%";
        }
        if (r.kind == KIND_SPEED) {
            return "(\\d+(?:\\.\\d+)?)\\s*(B|KB|MB|GB)\\s*/\\s*s";
        }
        if (r.kind == KIND_NAME_PERCENT) {
            // 兼容 "— / – / - / : / ： / 一" 分隔，名称允许空格，条目以 · 、 , ， ; ； | 分隔
            return "([^\\s·、,，;；|—–\\-:：一][^·、,，;；|—–\\-:：一]*?)"
                    + "\\s*[—–\\-:：一]\\s*(\\d{1,3})\\s*%";
        }
        return null;
    }

    /** 校验规则是否可用于匹配（不修改规则） */
    public static String validate(Rule r) {
        if (r == null) return "规则为空";
        String regex = buildRegex(r);
        if (regex == null) {
            if (r.kind == KIND_CUSTOM) return "原始正则语法不合法或含回溯风险";
            if (r.kind == KIND_CONTAINS) return "请先填写关键词";
            return "无法生成正则";
        }
        if (NotifyRules.safeCompile(regex) == null) return "正则被安全策略拒绝";
        return null;
    }

    /** 包名是否命中：空 = 全部；支持 * 通配（大小写不敏感） */
    public static boolean pkgMatches(String pattern, String pkg) {
        if (pattern == null || pattern.trim().isEmpty()) return true;
        if (pkg == null) return false;
        String p = pattern.trim().toLowerCase(Locale.ROOT);
        String q = pkg.toLowerCase(Locale.ROOT);
        if (p.contains("*")) {
            StringBuilder sb = new StringBuilder();
            for (String part : p.split("\\*", -1)) sb.append(Pattern.quote(part)).append(".*");
            return Pattern.compile("^" + sb.toString() + "$").matcher(q).matches();
        }
        return q.equals(p) || q.startsWith(p + ".");
    }

    /** 单条规则匹配（非线程敏感，按调用方串行执行） */
    public static Result match(Rule r, String pkg, CharSequence title, CharSequence text) {
        if (r == null || !r.enabled) return null;
        if (!pkgMatches(r.pkg, pkg)) return null;
        String err = validate(r);
        if (err != null) return null;
        String combined = (title == null ? "" : title.toString())
                + "\n" + (text == null ? "" : text.toString());
        combined = NotifyRules.clamp(combined).toString();
        String kw = r.keyword == null ? "" : r.keyword.trim();
        // 非「包含关键词」模式下，关键词作为前置门控
        if (r.kind != KIND_CONTAINS && !kw.isEmpty()
                && !combined.toLowerCase(Locale.ROOT).contains(kw.toLowerCase(Locale.ROOT))) return null;

        Pattern p = NotifyRules.safeCompile(buildRegex(r));
        if (p == null) return null;
        Matcher m = p.matcher(combined);
        Map<String, String> fields = new LinkedHashMap<>();
        List<Pair> pairs = new ArrayList<>();
        int percent = -1;
        String speed = "";
        StringBuilder summary = new StringBuilder();

        if (r.kind == KIND_NAME_PERCENT) {
            while (m.find()) {
                String name = m.group(1) == null ? "" : m.group(1).trim();
                int lv = parseInt(m.group(2), -1);
                if (name.isEmpty() || lv < 0 || lv > 100) continue;
                pairs.add(new Pair(name, lv));
                if (summary.length() > 0) summary.append(" · ");
                summary.append(name).append(" ").append(lv).append("%");
            }
            if (pairs.isEmpty()) return null;
            fields.put("devices", String.valueOf(pairs.size()));
        } else if (r.kind == KIND_SPEED) {
            if (!m.find()) return null;
            speed = (m.group(1) == null ? "" : m.group(1)) + " " + (m.group(2) == null ? "" : m.group(2)) + "/s";
            summary.append(speed);
            fields.put("speed", speed);
        } else if (r.kind == KIND_PERCENT) {
            if (!m.find()) return null;
            percent = parseInt(m.group(1), -1);
            if (percent < 0 || percent > 100) return null;
            summary.append(percent).append("%");
            fields.put("percent", String.valueOf(percent));
        } else if (r.kind == KIND_CONTAINS) {
            if (!m.find()) return null;
            summary.append(kw);
            fields.put("matched", kw);
        } else {
            if (!m.find()) return null;
            String g1 = m.groupCount() >= 1 ? m.group(1) : m.group();
            summary.append(g1 == null ? "" : g1.trim());
            fields.put("group1", summary.toString());
        }
        return new Result(r, summary.toString(), percent, speed, pairs, fields);
    }

    private static int parseInt(String s, int def) {
        try {
            return s == null ? def : Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    /** 设置页实时预览：同一条文本可命中多条规则，按列表顺序返回 */
    public static List<Result> matchAll(List<Rule> rules, String pkg,
                                        CharSequence title, CharSequence text) {
        List<Result> out = new ArrayList<>();
        if (rules == null) return out;
        for (Rule r : rules) {
            Result res = match(r, pkg, title, text);
            if (res != null) out.add(res);
        }
        return out;
    }

    /** 读规则（首次自动注入预置规则；用户编辑过的预置按 id 保留） */
    public static List<Rule> load(Context c) {
        List<Rule> out = new ArrayList<>();
        SettingsStore st = new SettingsStore(c);
        String raw = st.sp.getString("notif_rules", "");
        try {
            if (raw != null && !raw.isEmpty()) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) out.add(Rule.fromJson(arr.optJSONObject(i)));
            }
        } catch (Throwable ignored) {}
        boolean changed = false;
        for (int i = 0; i < presetCount(); i++) {
            Rule pre = preset(i);
            boolean found = false;
            for (Rule r : out) if (pre.id.equals(r.id)) { found = true; break; }
            if (!found) { out.add(pre); changed = true; }
        }
        if (changed) save(c, out);
        return out;
    }

    public static void save(Context c, List<Rule> rules) {
        JSONArray arr = new JSONArray();
        if (rules != null) {
            for (Rule r : rules) arr.put(r.toJson());
        }
        new SettingsStore(c).sp.edit().putString("notif_rules", arr.toString()).apply();
    }

    public static void resetBuiltins(Context c) {
        List<Rule> rules = load(c);
        List<Rule> next = new ArrayList<>();
        for (Rule r : rules) if (!r.builtin) next.add(r);
        for (int i = 0; i < presetCount(); i++) next.add(0, preset(i));
        save(c, next);
    }

    /** 通知到达时自动分派：取第一条命中的规则并累加命中次数 */
    public static Result dispatch(Context c, String pkg, CharSequence title, CharSequence text) {
        List<Rule> rules = load(c);
        for (Rule r : rules) {
            Result res = match(r, pkg, title, text);
            if (res != null) {
                r.hitCount++;
                save(c, rules);
                return res;
            }
        }
        return null;
    }
}
