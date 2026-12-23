package io.github.smartnetworkboost.core;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Pure-Java representation of the JSON served to LSPosed hooks.
 *
 * Tri-state category fields are mandatory:
 *  - JSON key absent   -> legacy compatibility: fall back to {@code packages}
 *  - JSON key present, empty -> stays empty (no cross-category leakage)
 *  - JSON key present, non-empty -> only the listed packages
 */
public final class HookConfig {
    public boolean enabled = false;
    public boolean lspEnabled = false;
    public boolean wifi = false;
    public boolean data = false;
    public Set<String> packages = new LinkedHashSet<>();
    public Set<String> wifiPackages = new LinkedHashSet<>();
    public Set<String> dataPackages = new LinkedHashSet<>();
    public String configVersion = "";

    public static HookConfig disabled() {
        return new HookConfig();
    }

    public static HookConfig parse(String json) {
        HookConfig c = disabled();
        if (json == null || json.isEmpty()) return c;
        try {
            java.util.Map<String, String> fields = parseFlatObject(json);
            c.enabled = bool(fields.get("enabled"), false);
            c.lspEnabled = bool(fields.get("lspEnabled"), true);
            c.wifi = bool(fields.get("doubleWifiEnabled"), true);
            c.data = bool(fields.get("doubleDataEnabled"), true);
            c.configVersion = fields.containsKey("version") ? fields.get("version") : "";
            c.packages = splitPackages(fields.get("packages"));
            // Legacy configs (v1.0.0) lack the category keys; they used all packages for both.
            c.wifiPackages = fields.containsKey("wifiPackages")
                    ? splitPackages(fields.get("wifiPackages")) : new LinkedHashSet<>(c.packages);
            c.dataPackages = fields.containsKey("dataPackages")
                    ? splitPackages(fields.get("dataPackages")) : new LinkedHashSet<>(c.packages);
            if (!c.wifi) c.wifiPackages = Collections.emptySet();
            if (!c.data) c.dataPackages = Collections.emptySet();
        } catch (Throwable ignored) {
            return disabled();
        }
        return c;
    }

    private static boolean bool(String v, boolean def) {
        return v == null ? def : "true".equalsIgnoreCase(v.trim()) || "1".equals(v.trim());
    }

    /** Only valid dotted package names are ever injected; never "*" or numeric UIDs. */
    public static boolean validPackage(String p) {
        if (p == null || p.length() < 3 || p.indexOf('.') < 0) return false;
        for (int i = 0; i < p.length(); i++) {
            char ch = p.charAt(i);
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                    || (ch >= '0' && ch <= '9') || ch == '.' || ch == '_';
            if (!ok) return false;
        }
        return true;
    }

    public static Set<String> splitPackages(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (raw == null) return out;
        for (String p : raw.split("[,\\s;:]+")) {
            String clean = p.trim();
            if (validPackage(clean)) out.add(clean);
        }
        return out;
    }

    public static String join(Set<String> values) {
        StringBuilder sb = new StringBuilder();
        if (values == null) return "";
        for (String v : values) {
            if (sb.length() > 0) sb.append(',');
            sb.append(v);
        }
        return sb.toString();
    }

    public String toJson() {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"enabled\":").append(enabled)
                .append(",\"lspEnabled\":").append(lspEnabled)
                .append(",\"doubleWifiEnabled\":").append(wifi)
                .append(",\"doubleDataEnabled\":").append(data)
                .append(",\"version\":\"").append(escape(configVersion)).append('"')
                .append(",\"packages\":\"").append(escape(join(packages))).append('"')
                .append(",\"wifiPackages\":\"").append(escape(join(wifiPackages))).append('"')
                .append(",\"dataPackages\":\"").append(escape(join(dataPackages))).append('"')
                .append('}');
        return sb.toString();
    }

    private static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** Minimal flat JSON object parser (no nested structures in our config schema). */
    private static java.util.Map<String, String> parseFlatObject(String json) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        int i = json.indexOf('{');
        if (i < 0) return out;
        i++;
        while (i < json.length()) {
            while (i < json.length() && (Character.isWhitespace(json.charAt(i)) || json.charAt(i) == ',')) i++;
            if (i >= json.length() || json.charAt(i) == '}') break;
            if (json.charAt(i) != '"') return out;
            Object[] key = parseString(json, i);
            i = (Integer) key[1];
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            if (i >= json.length() || json.charAt(i) != ':') return out;
            i++;
            while (i < json.length() && Character.isWhitespace(json.charAt(i))) i++;
            if (i >= json.length()) break;
            if (json.charAt(i) == '"') {
                Object[] val = parseString(json, i);
                out.put((String) key[0], (String) val[0]);
                i = (Integer) val[1];
            } else if (json.charAt(i) == '{' || json.charAt(i) == '[') {
                // Skip nested objects/arrays (e.g. full_config) safely.
                int depth = 0;
                boolean inStr = false;
                while (i < json.length()) {
                    char ch = json.charAt(i++);
                    if (ch == '\\' && inStr && i < json.length()) { i++; continue; }
                    if (ch == '"') inStr = !inStr;
                    else if (!inStr) {
                        if (ch == '{' || ch == '[') depth++;
                        else if (ch == '}' || ch == ']') {
                            depth--;
                            if (depth <= 0) break;
                        }
                    }
                }
            } else {
                int start = i;
                while (i < json.length() && json.charAt(i) != ',' && json.charAt(i) != '}') i++;
                out.put((String) key[0], json.substring(start, i).trim());
            }
        }
        return out;
    }

    private static Object[] parseString(String json, int start) {
        StringBuilder sb = new StringBuilder();
        int i = start + 1;
        while (i < json.length()) {
            char c = json.charAt(i++);
            if (c == '"') break;
            if (c == '\\' && i < json.length()) c = json.charAt(i++);
            sb.append(c);
        }
        return new Object[]{sb.toString(), i};
    }
}
