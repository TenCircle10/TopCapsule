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
    /** 简洁片段语法：每行「类型:内容」，零正则门槛（推荐） */
    public static final int KIND_TOKENS = 5;

    public static final String[] KIND_NAMES = {
            "片段拼接", "包含关键词", "提取百分比", "提取多组设备电量", "提取传输速率", "原始正则"
    };
    /** 图形化片段积木可选类型（与 tokenPattern 一一对应） */
    public static final String[] TOKEN_TYPES = {
            "文字", "数字", "名字", "百分比", "分隔符", "速率", "任意"
    };

    /** 每种片段积木的输入框提示 */
    public static String tokenHint(String type) {
        if ("文字".equals(type)) return "原样文字，如：剩余电量：";
        if ("数字".equals(type)) return "字段名，如：电量";
        if ("名字".equals(type)) return "字段名，如：设备名";
        if ("百分比".equals(type)) return "字段名，如：电量";
        if ("分隔符".equals(type)) return "分隔符，如：—";
        if ("速率".equals(type)) return "字段名，如：速度";
        return "字段名，如：内容";
    }

    /** 把语法文本解析成图形化积木列表（每项 {类型, 内容}）；未带类型前缀的行按「文字」处理 */
    public static List<String[]> parseTokens(String syntax) {
        List<String[]> out = new ArrayList<>();
        if (syntax == null) return out;
        for (String raw : syntax.split("\r?\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int c = line.indexOf(':');
            if (c >= 0) {
                String type = line.substring(0, c).trim();
                String val = line.substring(c + 1).trim();
                boolean known = false;
                for (String t : TOKEN_TYPES) if (t.equals(type)) { known = true; break; }
                if (known) { out.add(new String[]{type, val}); continue; }
            }
            out.add(new String[]{"文字", line});
        }
        return out;
    }

    /** 积木列表还原成「类型:内容」语法文本（每块一行） */
    public static String joinTokens(List<String[]> frags) {
        StringBuilder sb = new StringBuilder();
        if (frags == null) return "";
        for (String[] f : frags) {
            if (f == null) continue;
            if (sb.length() > 0) sb.append("\n");
            String type = f.length > 0 && f[0] != null ? f[0] : "文字";
            String val = f.length > 1 && f[1] != null ? f[1].trim() : "";
            sb.append(type).append(":").append(val);
        }
        return sb.toString();
    }

    /** 片段语法按钮：类型名 → 插入模板 */
    public static final String[] TOKEN_BUTTONS = {
            "夹取文字", "夹取数字", "文字", "名字", "数字", "百分比", "分隔符", "速率", "任意"
    };
    public static final String[] TOKEN_HINTS = {
            "文字:前缀\n名字:目标\n文字:后缀",
            "文字:前缀\n数字:目标\n文字:后缀",
            "文字:正在运行：", "名字:设备名", "数字:设备数", "百分比:电量",
            "分隔符:—", "速率:速度", "任意:内容"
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
        /** 简洁片段语法：每行「类型:内容」，仅 KIND_TOKENS 使用 */
        public String syntax = "";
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
                o.put("syntax", syntax);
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
                r.syntax = o.optString("syntax", "");
                r.kind = clampInt(o.optInt("kind", KIND_CONTAINS), 0, KIND_TOKENS);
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
            r.pkg = "com.unibattery"; // 实机确认：UniBattery 1.0.9 包名
            r.kind = KIND_NAME_PERCENT;
            r.keyword = ""; // 兼容「联想手写笔 — 96%」单设备与「2 devices connected」多设备
            r.action = ACT_BT;
        } else if (index == 1) {
            r.id = "syncthing_transfer";
            r.label = "Syncthing 传输中";
            r.pkg = "com.github.catfriend1.syncthingandroid";
            // 实机通知「正在运行：2 台设备在线且处于最新状态」是空闲态，不命中；
            // 只有真正同步/传输时才显示
            r.kind = KIND_CUSTOM;
            r.regex = "(同步中|传输中|正在发送|正在接收|Syncing)[^\\n]*";
            r.action = ACT_SUMMARY;
        }
        return r;
    }

    public static int presetCount() { return 2; }

    /** 图形化选项 → 安全正则；KIND_CUSTOM 直接用用户正则；null 表示规则不完整 */
    public static String buildRegex(Rule r) {
        if (r == null) return null;
        if (r.kind == KIND_TOKENS) return buildTokenRegex(r.syntax);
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

    /**
     * 简洁片段语法 → 安全正则。
     * 每行格式「类型:内容」，类型见 TOKEN_BUTTONS；未写类型默认按「文字」处理。
     * 捕获组顺序与字段名由 tokenNames() 一一对应，全程不出现正则符号。
     */
    public static String buildTokenRegex(String syntax) {
        if (syntax == null || syntax.trim().isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String raw : syntax.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int c = line.indexOf(':');
            String type = c >= 0 ? line.substring(0, c).trim() : "文字";
            String val = c >= 0 ? line.substring(c + 1).trim() : line;
            String pat = tokenPattern(type, val);
            if (pat == null) return null;
            sb.append(pat);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** 单个片段 → 正则片段；捕获型片段用括号包住，顺序对应 tokenNames() */
    private static String tokenPattern(String type, String val) {
        if ("文字".equals(type) || "分隔符".equals(type)) {
            return val.isEmpty() ? null : Pattern.quote(val);
        }
        if ("名字".equals(type)) return "([^\\s·、,，;；|—–\\-:：一]+?)";
        if ("数字".equals(type)) return "(\\d[\\d,]{0,9})";
        if ("百分比".equals(type)) return "(\\d[\\d,]{0,9})\\s*%";
        if ("速率".equals(type)) return "(\\d+(?:\\.\\d+)?)\\s*(?:B|KB|MB|GB)\\s*/\\s*s";
        if ("任意".equals(type)) return "(.{1,80}?)";
        return null;
    }

    /** 按片段顺序返回捕获字段名（供实时预览展示「设备名=xxx」） */
    public static List<String> tokenNames(String syntax) {
        List<String> out = new ArrayList<>();
        if (syntax == null) return out;
        for (String raw : syntax.split("\\r?\\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            int c = line.indexOf(':');
            String type = c >= 0 ? line.substring(0, c).trim() : "文字";
            String val = c >= 0 ? line.substring(c + 1).trim() : line;
            if ("名字".equals(type) || "数字".equals(type) || "百分比".equals(type)
                    || "速率".equals(type) || "任意".equals(type)) {
                out.add(val.isEmpty() ? type : val);
            }
        }
        return out;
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
        } else if (r.kind == KIND_TOKENS) {
            if (!m.find()) return null;
            List<String> names = tokenNames(r.syntax);
            for (int i = 0; i < names.size() && i + 1 <= m.groupCount(); i++) {
                String v = m.group(i + 1);
                fields.put(names.get(i), v == null ? "" : v.trim());
            }
            StringBuilder out = new StringBuilder();
            for (java.util.Map.Entry<String, String> en : fields.entrySet()) {
                if (out.length() > 0) out.append(" · ");
                out.append(en.getKey()).append(" ").append(en.getValue());
            }
            if (out.length() == 0) out.append(m.group());
            summary.append(out);
            for (String v : fields.values()) {
                int lv = parseInt(v, -1);
                if (lv >= 0 && lv <= 100 && percent < 0) percent = lv;
            }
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
