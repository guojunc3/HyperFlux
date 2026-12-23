package org.json;

import java.util.ArrayList;
import java.util.List;

/** Minimal test-only org.json.JSONArray implementation. */
public final class JSONArray {
    private final List<Object> list = new ArrayList<>();
    public JSONArray() {}
    public JSONArray(String json) {
        JSONObject.Parser p = new JSONObject.Parser(json);
        Object o = p.parseValue();
        if (!(o instanceof JSONArray)) throw new JSONException("not an array");
        list.addAll(((JSONArray) o).list);
    }
    public JSONArray put(Object v) { list.add(v); return this; }
    public int length() { return list.size(); }
    public Object opt(int i) { return i >= 0 && i < list.size() ? list.get(i) : null; }
    public JSONObject optJSONObject(int i) { Object o = opt(i); return o instanceof JSONObject ? (JSONObject) o : null; }
    public String optString(int i, String fallback) { Object o = opt(i); return o == null ? fallback : String.valueOf(o); }
    public long optLong(int i, long fallback) { Object o = opt(i); return o instanceof Number ? ((Number) o).longValue() : fallback; }
    public String toString() {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(JSONObject.encode(list.get(i)));
        }
        return sb.append(']').toString();
    }
}
