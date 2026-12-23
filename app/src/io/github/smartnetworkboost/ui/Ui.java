package io.github.smartnetworkboost.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.text.InputType;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.CompoundButton;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import io.github.smartnetworkboost.R;

/** MIUIX / HyperOS inspired component helpers built on platform views (zero external deps). */
public final class Ui {
    public static final int PAGE_HOME = 0, PAGE_SMART = 1, PAGE_APPS = 2,
            PAGE_STATS = 3, PAGE_DIAG = 4, PAGE_SETTINGS = 5;
    public static final String[] TABS = {"首页", "智能", "应用", "统计", "诊断", "设置"};

    private Ui() {}

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics());
    }

    public static int color(Context c, int id) { return c.getResources().getColor(id); }

    public static int accent(Context c) { return color(c, R.color.snb_accent); }
    public static int bg(Context c) { return color(c, R.color.snb_bg); }
    public static int surface(Context c) { return color(c, R.color.snb_surface); }
    public static int surfaceAlt(Context c) { return color(c, R.color.snb_surface_alt); }
    public static int border(Context c) { return color(c, R.color.snb_border); }
    public static int textPrimary(Context c) { return color(c, R.color.snb_text_primary); }
    public static int textSecondary(Context c) { return color(c, R.color.snb_text_secondary); }
    public static int ok(Context c) { return color(c, R.color.snb_ok); }
    public static int warn(Context c) { return color(c, R.color.snb_warn); }
    public static int error(Context c) { return color(c, R.color.snb_error); }
    public static int neutral(Context c) { return color(c, R.color.snb_neutral); }

    public static LinearLayout vert(Context c, int padDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        if (padDp > 0) l.setPadding(dp(c, padDp), dp(c, padDp), dp(c, padDp), dp(c, padDp));
        return l;
    }

    public static LinearLayout horiz(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h, int marginTopDp, int marginBottomDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = marginTopDp;
        p.bottomMargin = marginBottomDp;
        return p;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = vert(c, 16);
        l.setBackgroundResource(R.drawable.bg_card);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, 8);
        l.setLayoutParams(p);
        return l;
    }

    public static TextView text(Context c, String value, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(value == null ? "" : value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        return t;
    }

    public static TextView title(Context c, String value) {
        return text(c, value, 15, textPrimary(c), true);
    }

    public static TextView subtitle(Context c, String value) {
        TextView t = text(c, value, 12, textSecondary(c), false);
        t.setLineSpacing(dp(c, 2), 1f);
        return t;
    }

    public static TextView section(Context c, String value) {
        TextView t = text(c, value, 13, accent(c), true);
        t.setPadding(0, dp(c, 14), 0, dp(c, 4));
        return t;
    }

    public static TextView chip(Context c, String value, int fg, int bg) {
        TextView t = text(c, value, 11, fg, true);
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        t.setBackgroundResource(R.drawable.bg_chip);
        t.getBackground().setTint(bg);
        return t;
    }

    public static ImageView icon(Context c, int resId, int color, int sizeDp) {
        ImageView iv = new ImageView(c);
        Drawable d = c.getDrawable(resId).mutate();
        d.setTint(color);
        iv.setImageDrawable(d);
        int s = dp(c, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return iv;
    }

    public static ImageButton iconButton(Context c, int resId, int color, View.OnClickListener l) {
        ImageButton b = new ImageButton(c);
        b.setImageDrawable(c.getDrawable(resId).mutate());
        b.getDrawable().setTint(color);
        b.setBackground(null);
        int s = dp(c, 40);
        b.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        b.setOnClickListener(l);
        b.setContentDescription(c.getString(R.string.app_name));
        return b;
    }

    public static LinearLayout switchRow(Context c, String label, String desc, boolean checked,
                                         CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = horiz(c);
        row.setPadding(dp(c, 2), dp(c, 8), dp(c, 2), dp(c, 8));
        LinearLayout info = vert(c, 0);
        info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(title(c, label));
        if (desc != null && !desc.isEmpty()) info.addView(subtitle(c, desc));
        row.addView(info);
        Switch sw = new Switch(c);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        return row;
    }

    public static TextView actionButton(Context c, String label, boolean primary, View.OnClickListener l) {
        TextView t = text(c, label, 13,
                primary ? color(c, R.color.snb_accent_text) : accent(c), true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        t.setBackgroundResource(primary ? R.drawable.bg_pill : R.drawable.bg_chip);
        if (!primary) t.getBackground().setTint(surfaceAlt(c));
        t.setOnClickListener(l);
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(border(c));
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1)));
        return v;
    }

    public static String speed(long bps) {
        if (bps < 0) return "不可用";
        if (bps < 1024) return bps + " B/s";
        if (bps < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB/s", bps / 1024.0);
        if (bps < 1024L * 1024 * 1024)
            return String.format(java.util.Locale.US, "%.2f MB/s", bps / (1024.0 * 1024));
        return String.format(java.util.Locale.US, "%.2f GB/s", bps / (1024.0 * 1024 * 1024));
    }

    public static String bytes(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return String.format(java.util.Locale.US, "%.1f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024)
            return String.format(java.util.Locale.US, "%.1f MB", b / (1024.0 * 1024));
        return String.format(java.util.Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024));
    }

    public static String durationMs(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + " 秒";
        if (s < 3600) return (s / 60) + " 分 " + (s % 60) + " 秒";
        return (s / 3600) + " 小时 " + ((s % 3600) / 60) + " 分";
    }

    public static LinearLayout vertical(Context c) { return vert(c, 16); }

    public static EditText number(Context c, String value, int digits) {
        EditText e = new EditText(c);
        e.setText(value == null ? "" : value);
        e.setInputType(InputType.TYPE_CLASS_NUMBER |
                (digits > 0 ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        e.setSingleLine(true);
        e.setTextColor(textPrimary(c));
        e.setBackgroundResource(R.drawable.bg_field);
        e.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        e.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 110), ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    public static EditText string(Context c, String value) {
        EditText e = new EditText(c);
        e.setText(value == null ? "" : value);
        e.setSingleLine(true);
        e.setTextColor(textPrimary(c));
        e.setHintTextColor(textSecondary(c));
        e.setBackgroundResource(R.drawable.bg_field);
        e.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        return e;
    }

    public static Button button(Context c, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    public static CheckBox check(Context c, String label, boolean checked) {
        CheckBox b = new CheckBox(c);
        b.setText(label);
        b.setChecked(checked);
        b.setTextColor(textPrimary(c));
        return b;
    }

    public static LinearLayout row(Context c, String label, View control) {
        LinearLayout r = horiz(c);
        r.setPadding(0, dp(c, 6), 0, dp(c, 6));
        TextView t = text(c, label, 13, textPrimary(c), false);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(t);
        r.addView(control);
        return r;
    }

    public static View divider(LinearLayout parent, Context c) { return divider(c); }
}
