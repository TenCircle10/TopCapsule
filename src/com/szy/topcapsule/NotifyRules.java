package com.szy.topcapsule;

import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * 通知文本规则工具（参考 One UI 灵动岛模块 LiveBridge 的安全经验）。
 *
 * 设计要点：
 *  - 拒绝可能无限回溯的正则：量词嵌套量词（如 (.+)* 、([a-z]+)+ ）一律编译失败；
 *  - 匹配前把通知文本截断到 500 字符，避免超长通知拖垮匹配；
 *  - 目前供后续「文本通知变卡片」使用，先落地安全口径。
 */
public final class NotifyRules {

    /** 匹配前对通知文本的截断上限 */
    public static final int MAX_INPUT = 500;

    private static final String[] DANGEROUS = {
            "+)*", "*)*", "+)+", "*)+", "*)?", "+*?", "*+?", "){1,}?", "}{0,}+",
    };

    private NotifyRules() {}

    /** 安全编译：语法错误或疑似回溯陷阱时返回 null（调用方按“规则不命中”处理） */
    public static Pattern safeCompile(String regex) {
        if (regex == null || regex.length() > 200) return null;
        for (String bad : DANGEROUS) {
            if (regex.contains(bad)) return null;
        }
        // 量词紧跟在「含通配的分组」之后：(.+)* 、([a-z]+)+ 、(\w*){2,} 等
        if (regex.matches(".*\\([^()]*[+*][^()]*\\)\\s*([+*?]|\\{\\d+,?\\d*\\}).*")) return null;
        // 分组里再嵌分组且都带通配：((a+)+) 一类
        if (regex.matches(".*\\([^()]*\\([^()]*[+*][^()]*\\)[+*][^()]*\\).*")) return null;
        try {
            return Pattern.compile(regex);
        } catch (PatternSyntaxException e) {
            return null;
        }
    }

    /** 匹配前统一截断输入 */
    public static CharSequence clamp(CharSequence text) {
        if (text == null) return "";
        return text.length() <= MAX_INPUT ? text : text.subSequence(0, MAX_INPUT);
    }

    /** 便捷匹配：null 规则视为不命中 */
    public static boolean hits(Pattern p, CharSequence text) {
        if (p == null) return false;
        try {
            return p.matcher(clamp(text)).find();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
