package com.kymath.common;

import java.util.regex.Pattern;

/**
 * LaTeX 规范化与等价比对。
 *
 * 契约（§3.5.3 / §4.3.6）：只比对人工预标的 keyExpression，不接受整段自由推导；
 * keyExpr 解析失败不判错，仅记 verified=null。文档提到的 SymPy simplify 由 Python 侧承担，
 * Java 侧采用「规范化严格比对」，等价能力有限，已在交付声明中如实说明。
 */
public final class LatexUtils {

    private static final Pattern DOLLAR_WRAP = Pattern.compile("^\\$+(.*)\\$+$", Pattern.DOTALL);
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final String[] NOISE_COMMANDS = {
            "\\left", "\\right", "\\,", "\\;", "\\!", "\\quad", "\\qquad", "\\displaystyle",
            "\\limits", "\\nolimits", "\\big", "\\Big", "\\bigg", "\\Bigg", "\\dfrac", "\\tfrac"
    };

    private LatexUtils() {
    }

    /**
     * 客观题答案规范化：剥外层 $...$、去掉全部空白、统一全角字符，供规则判分比对。
     * 例：$2$ → 2； B → B
     */
    public static String normalizeAnswer(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        var m = DOLLAR_WRAP.matcher(s);
        while (m.matches()) {
            s = m.group(1).trim();
            m = DOLLAR_WRAP.matcher(s);
        }
        s = s.replace('（', '(').replace('）', ')').replace('．', '.');
        s = SPACES.matcher(s).replaceAll("");
        return s;
    }

    /**
     * 关键表达式规范化：在 normalizeAnswer 基础上再抹平排版差异。
     */
    public static String normalizeExpression(String raw) {
        String s = normalizeAnswer(raw);
        if (s.isEmpty()) {
            return s;
        }
        s = s.replace("\\dfrac", "\\frac").replace("\\tfrac", "\\frac");
        for (String noise : NOISE_COMMANDS) {
            if ("\\dfrac".equals(noise) || "\\tfrac".equals(noise)) {
                continue;
            }
            s = s.replace(noise, "");
        }
        s = s.replace("\\cdot", "*").replace("\\times", "*").replace("\\div", "/");
        s = s.replace("，", ",").replace("。", ".");
        return s;
    }

    /**
     * 关键结论等价判定：
     *  - 任一侧为空 → null（不判错，记录未校验）
     *  - 规范化后严格相等 → true
     *  - 其余 → false（不做自由推导等价）
     */
    public static Boolean equivalent(String userExpr, String expectedExpr) {
        String a = normalizeExpression(userExpr);
        String b = normalizeExpression(expectedExpr);
        if (a.isEmpty() || b.isEmpty()) {
            return null;
        }
        return a.equals(b);
    }

    /**
     * 粗判 LaTeX 是否明显非法（括号/花括号不配对、$ 数量为奇数）。
     * 仅用于 4002 的明显错误拦截，不做完整语法解析。
     */
    public static boolean isObviouslyInvalid(String latex) {
        if (latex == null || latex.isBlank()) {
            return true;
        }
        int braces = 0;
        int dollars = 0;
        for (char c : latex.toCharArray()) {
            if (c == '{') {
                braces++;
            } else if (c == '}') {
                braces--;
                if (braces < 0) {
                    return true;
                }
            } else if (c == '$') {
                dollars++;
            }
        }
        return braces != 0 || dollars % 2 != 0;
    }
}
