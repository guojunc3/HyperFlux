package org.json;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal test-only org.json.JSONObject implementation (Android provides the real one). */
public final class JSONObject {
    private final Map<String, Object> map = new LinkedHashMap<>();

    public JSONObject() {}
    public JSONObject(String json) {
        Parser p = new Parser(json);
        Object o = p.parseValue();
        if (!(o instanceof JSONObject)) throw new JSONException("not an object");
        map.putAll(((JSONObject) o).map);
    }

    public JSONObject put(String key, Object value) { map.put(key, value); return this; }
    public boolean has(String key) { return map.containsKey(key); }
    public Object get(String key) {
        Object v = map.get(key);
        if (v == null) throw new JSONException("missing " + key);
        return v;
    }
    public String optString(String key, String fallback) {
        Object v = map.get(key);
        return v == null ? fallback : String.valueOf(v);
    }
    public String optString(String key) { return optString(key, ""); }
    public boolean optBoolean(String key, boolean fallback) {
        Object v = map.get(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }
    public long optLong(String key, long fallback) {
        Object v = map.get(key);
        return v instanceof Number ? ((Number) v).longValue() : fallback;
    }
    public int optInt(String key, int fallback) {
        Object v = map.get(key);
        return v instanceof Number ? ((Number) v).intValue() : fallback;
    }
    public JSONObject optJSONObject(String key) {
        Object v = map.get(key);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }
    public Iterator<String> keys() { return map.keySet().iterator(); }

    public String toString() {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            sb.append(quote(e.getKey())).append(':').append(encode(e.getValue()));
        }
        return sb.append('}').toString();
    }

    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c == '\n') sb.append("\\n");
            else if (c == '\r') sb.append("\\r");
            else if (c == '\t') sb.append("\\t");
            else sb.append(c);
        }
        return sb.append('"').toString();
    }

    static String encode(Object v) {
        if (v == null) return "null";
        if (v instanceof Boolean || v instanceof Number) return String.valueOf(v);
        if (v instanceof JSONObject || v instanceof JSONArray) return v.toString();
        return quote(String.valueOf(v));
    }

    static final class Parser {
        private final String s;
        private int i = 0;
        Parser(String s) { this.s = s; }
        Object parseValue() {
            skip();
            if (i >= s.length()) throw new JSONException("eof");
            char c = s.charAt(i);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't') { i += 4; return Boolean.TRUE; }
            if (c == 'f') { i += 5; return Boolean.FALSE; }
            if (c == 'n') { i += 4; return null; }
            return parseNumber();
        }
        JSONObject parseObject() {
            JSONObject o = new JSONObject();
            i++; skip();
            if (i < s.length() && s.charAt(i) == '}') { i++; return o; }
            while (true) {
                skip();
                String k = parseString();
                skip();
                if (i >= s.length() || s.charAt(i) != ':') throw new JSONException("expected :");
                i++;
                o.put(k, parseValue());
                skip();
                if (i >= s.length()) throw new JSONException("unterminated object");
                char c = s.charAt(i++);
                if (c == '}') return o;
                if (c != ',') throw new JSONException("expected , or }");
            }
        }
        JSONArray parseArray() {
            JSONArray a = new JSONArray();
            i++; skip();
            if (i < s.length() && s.charAt(i) == ']') { i++; return a; }
            while (true) {
                a.put(parseValue());
                skip();
                if (i >= s.length()) throw new JSONException("unterminated array");
                char c = s.charAt(i++);
                if (c == ']') return a;
                if (c != ',') throw new JSONException("expected , or ]");
            }
        }
        String parseString() {
            if (i >= s.length() || s.charAt(i++) != '"') throw new JSONException("expected \"");
            StringBuilder sb = new StringBuilder();
            while (i < s.length()) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c == '\\') {
                    char e = s.charAt(i++);
                    switch (e) {
                        case 'n': sb.append('\n'); break;
                        case 't': sb.append('\t'); break;
                        case 'r': sb.append('\r'); break;
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case 'u': sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; break;
                        default: sb.append(e);
                    }
                } else sb.append(c);
            }
            throw new JSONException("unterminated string");
        }
        Number parseNumber() {
            int start = i;
            while (i < s.length() && "-+.eE0123456789".indexOf(s.charAt(i)) >= 0) i++;
            String n = s.substring(start, i);
            if (n.isEmpty()) throw new JSONException("bad number at " + start);
            return n.contains(".") || n.contains("e") || n.contains("E")
                    ? (Number) Double.valueOf(n) : (Number) Long.valueOf(n);
        }
        void skip() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
    }
}
