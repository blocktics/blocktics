package io.blocktics.apps.cms.widget;

import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Motor seguro de plantillas ADT (Application Display Templates) sin SpEL ni reflexión Java.
 *
 * Previene completamente SSTI/RCE operando únicamente sobre Maps, Lists y primitivos.
 *
 * Sintaxis soportada:
 *   - {{ruta.variable}}                         → valor escapado HTML
 *   - {{{ruta.variable}}}                       → valor sin escapar (solo HTML confiable)
 *   - {{formatNumber ruta.valor [decimales]}}   → número formateado según locale del sitio (defecto es-CO)
 *   - {{formatCurrency ruta.valor [símbolo] [decimales]}} → monto con símbolo monetario (defecto "$", 0 decimales)
 *   - {{#if ruta.condicion}}...{{else}}...{{/if}}
 *   - {{#unless ruta.condicion}}...{{/unless}}
 *   - {{#each ruta.lista}}...{{/each}}          → expone campos del ítem + @index, @first, @last
 */
@Component
public class AdtTemplateEngine {

    private static final int MAX_DEPTH = 16;
    private static final int MAX_ITERATIONS = 200;

    public String render(String template, Map<String, Object> context) {
        if (template == null || template.isEmpty()) {
            return "";
        }
        Map<String, Object> safeCtx = context != null ? context : Map.of();
        return renderBlock(template, safeCtx, 0);
    }

    private String renderBlock(String template, Map<String, Object> ctx, int depth) {
        if (depth > MAX_DEPTH) {
            return "";
        }
        StringBuilder out = new StringBuilder(template.length());
        int pos = 0;
        int len = template.length();

        while (pos < len) {
            int open = template.indexOf("{{", pos);
            if (open < 0) {
                out.append(template, pos, len);
                break;
            }
            out.append(template, pos, open);

            // Triple llave {{{raw}}}
            if (open + 2 < len && template.charAt(open + 2) == '{') {
                int close = template.indexOf("}}}", open + 3);
                if (close < 0) {
                    out.append(template, open, len);
                    break;
                }
                String expr = template.substring(open + 3, close).trim();
                Object val = resolveValue(expr, ctx);
                if (val != null) {
                    out.append(val);
                }
                pos = close + 3;
                continue;
            }

            int close = template.indexOf("}}", open + 2);
            if (close < 0) {
                out.append(template, open, len);
                break;
            }

            String tag = template.substring(open + 2, close).trim();
            pos = close + 2;

            if (tag.startsWith("#if ")) {
                String expr = tag.substring(4).trim();
                BlockMatch match = findMatchingClose(template, pos, "if");
                if (match == null) {
                    continue;
                }
                String inner = template.substring(pos, match.closeStart);
                pos = match.afterClose;
                String[] parts = splitTopLevelElse(inner);
                if (isTruthy(resolveValue(expr, ctx))) {
                    out.append(renderBlock(parts[0], ctx, depth + 1));
                } else if (parts[1] != null) {
                    out.append(renderBlock(parts[1], ctx, depth + 1));
                }
            } else if (tag.startsWith("#unless ")) {
                String expr = tag.substring(8).trim();
                BlockMatch match = findMatchingClose(template, pos, "unless");
                if (match == null) {
                    continue;
                }
                String inner = template.substring(pos, match.closeStart);
                pos = match.afterClose;
                if (!isTruthy(resolveValue(expr, ctx))) {
                    out.append(renderBlock(inner, ctx, depth + 1));
                }
            } else if (tag.startsWith("#each ")) {
                String expr = tag.substring(6).trim();
                BlockMatch match = findMatchingClose(template, pos, "each");
                if (match == null) {
                    continue;
                }
                String inner = template.substring(pos, match.closeStart);
                pos = match.afterClose;
                Object val = resolveValue(expr, ctx);
                if (val instanceof Collection<?> col && !col.isEmpty()) {
                    List<?> list = List.copyOf(col);
                    int limit = Math.min(list.size(), MAX_ITERATIONS);
                    for (int i = 0; i < limit; i++) {
                        Object item = list.get(i);
                        Map<String, Object> childCtx = new HashMap<>(ctx);
                        childCtx.put("this", item);
                        childCtx.put("item", item);
                        childCtx.put("@index", i);
                        childCtx.put("@first", i == 0);
                        childCtx.put("@last", i == limit - 1);
                        if (item instanceof Map<?, ?> itemMap) {
                            for (Map.Entry<?, ?> entry : itemMap.entrySet()) {
                                if (entry.getKey() != null) {
                                    childCtx.put(entry.getKey().toString(), entry.getValue());
                                }
                            }
                        }
                        out.append(renderBlock(inner, childCtx, depth + 1));
                    }
                }
            } else if (!tag.startsWith("!") && !tag.startsWith("/")) {
                String formatted = evaluateHelper(tag, ctx);
                if (formatted != null) {
                    out.append(HtmlUtils.htmlEscape(formatted, "UTF-8"));
                } else {
                    Object val = resolveValue(tag, ctx);
                    if (val != null) {
                        out.append(HtmlUtils.htmlEscape(val.toString(), "UTF-8"));
                    }
                }
            }
        }
        return out.toString();
    }

    private String evaluateHelper(String tag, Map<String, Object> ctx) {
        if (tag.startsWith("formatNumber ") || tag.startsWith("formatCurrency ")) {
            List<String> tokens = tokenizeHelperArgs(tag);
            if (tokens.size() < 2) {
                return "";
            }
            String helper = tokens.get(0);
            Object rawVal = resolveValue(tokens.get(1), ctx);
            if (rawVal == null) {
                return "";
            }
            String rawText = rawVal.toString().trim();
            if (rawText.isEmpty()) {
                return "";
            }
            BigDecimal number;
            try {
                number = new BigDecimal(rawText);
            } catch (NumberFormatException e) {
                return rawText;
            }
            Locale locale = resolveSiteLocale(ctx);
            if ("formatNumber".equals(helper)) {
                Integer decimals = tokens.size() >= 3 ? parseDecimals(tokens.get(2)) : null;
                return formatDecimal(number, locale, decimals);
            }
            // formatCurrency <path> [symbol] [decimals]
            String symbol = "$";
            Integer decimals = 0;
            if (tokens.size() >= 3) {
                String arg2 = tokens.get(2);
                Integer maybeDec = parseDecimals(arg2);
                if (maybeDec != null && tokens.size() == 3) {
                    decimals = maybeDec;
                } else {
                    symbol = arg2;
                    if (tokens.size() >= 4) {
                        Integer arg3Dec = parseDecimals(tokens.get(3));
                        if (arg3Dec != null) {
                            decimals = arg3Dec;
                        }
                    }
                }
            }
            String formattedNum = formatDecimal(number, locale, decimals);
            boolean separateWithSpace = symbol.length() > 1 && Character.isLetter(symbol.charAt(symbol.length() - 1));
            return separateWithSpace ? symbol + " " + formattedNum : symbol + formattedNum;
        }
        return null;
    }

    private Locale resolveSiteLocale(Map<String, Object> ctx) {
        Object loc = resolveValue("site.locale", ctx);
        if (loc != null) {
            String tag = loc.toString().trim().replace('_', '-');
            if (!tag.isEmpty()) {
                Locale parsed = Locale.forLanguageTag(tag);
                if (!parsed.getLanguage().isEmpty()) {
                    return parsed;
                }
            }
        }
        return Locale.forLanguageTag("es-CO");
    }

    private String formatDecimal(BigDecimal number, Locale locale, Integer fixedDecimals) {
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(locale);
        DecimalFormat df = new DecimalFormat();
        df.setDecimalFormatSymbols(symbols);
        df.setGroupingUsed(true);
        df.setGroupingSize(3);
        df.setRoundingMode(RoundingMode.HALF_UP);
        if (fixedDecimals != null) {
            df.setMinimumFractionDigits(fixedDecimals);
            df.setMaximumFractionDigits(fixedDecimals);
        } else {
            BigDecimal stripped = number.stripTrailingZeros();
            int scale = Math.max(0, stripped.scale());
            df.setMinimumFractionDigits(0);
            df.setMaximumFractionDigits(Math.min(scale, 6));
        }
        return df.format(number);
    }

    private Integer parseDecimals(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            int d = Integer.parseInt(raw.trim());
            return (d >= 0 && d <= 6) ? d : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private List<String> tokenizeHelperArgs(String tag) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        char quote = 0;
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                } else {
                    current.append(c);
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (Character.isWhitespace(c)) {
                if (!current.isEmpty()) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (!current.isEmpty()) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    private Object resolveValue(String path, Map<String, Object> ctx) {
        if (path == null || path.isBlank()) {
            return null;
        }
        if (ctx.containsKey(path)) {
            return ctx.get(path);
        }
        String[] segments = path.split("\\.");
        Object current = ctx;
        for (String segment : segments) {
            if (current instanceof Map<?, ?> map) {
                current = map.get(segment);
            } else {
                return null;
            }
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    private boolean isTruthy(Object val) {
        if (val == null) return false;
        if (val instanceof Boolean b) return b;
        if (val instanceof String s) return !s.isBlank() && !"false".equalsIgnoreCase(s.trim());
        if (val instanceof Collection<?> c) return !c.isEmpty();
        if (val instanceof Map<?, ?> m) return !m.isEmpty();
        if (val instanceof Number n) return n.doubleValue() != 0;
        return true;
    }

    private BlockMatch findMatchingClose(String template, int startPos, String blockType) {
        String openPrefix = "{{#" + blockType + " ";
        String closeTag = "{{/" + blockType + "}}";
        int depth = 1;
        int pos = startPos;
        while (pos < template.length()) {
            int nextOpen = template.indexOf(openPrefix, pos);
            int nextClose = template.indexOf(closeTag, pos);
            if (nextClose < 0) {
                return null;
            }
            if (nextOpen >= 0 && nextOpen < nextClose) {
                depth++;
                pos = nextOpen + openPrefix.length();
            } else {
                depth--;
                if (depth == 0) {
                    return new BlockMatch(nextClose, nextClose + closeTag.length());
                }
                pos = nextClose + closeTag.length();
            }
        }
        return null;
    }

    private String[] splitTopLevelElse(String body) {
        int depth = 0;
        int pos = 0;
        while (pos < body.length()) {
            int open = body.indexOf("{{", pos);
            if (open < 0) break;
            int close = body.indexOf("}}", open + 2);
            if (close < 0) break;
            String tag = body.substring(open + 2, close).trim();
            if (tag.startsWith("#if ") || tag.startsWith("#unless ") || tag.startsWith("#each ")) {
                depth++;
            } else if (tag.equals("/if") || tag.equals("/unless") || tag.equals("/each")) {
                depth = Math.max(0, depth - 1);
            } else if (tag.equals("else") && depth == 0) {
                return new String[]{body.substring(0, open), body.substring(close + 2)};
            }
            pos = close + 2;
        }
        return new String[]{body, null};
    }

    private record BlockMatch(int closeStart, int afterClose) {}
}
