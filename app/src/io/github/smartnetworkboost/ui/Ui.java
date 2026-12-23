package io.github.smartnetworkboost.ui;

import android.content.Context;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small programmatic view helpers (no complex XML layouts required). */
public final class Ui {
    public static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(28, 24, 28, 48);
        return l;
    }

    public static TextView title(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(18);
        t.setTextColor(Color.parseColor("#FF1A73E8"));
        t.setPadding(0, 24, 0, 10);
        return t;
    }

    public static TextView text(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(14);
        t.setTextIsSelectable(true);
        t.setPadding(0, 6, 0, 6);
        return t;
    }

    public static EditText number(Context c, String value, int digits) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | (digits > 0 ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        e.setSingleLine(true);
        e.setMinWidth(180);
        return e;
    }

    public static EditText string(Context c, String value) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setSingleLine(true);
        return e;
    }

    public static Button button(Context c, String label, View.OnClickListener l) {
        Button b = new Button(c);
        b.setText(label);
        b.setOnClickListener(l);
        return b;
    }

    public static CheckBox check(Context c, String label, boolean checked) {
        CheckBox b = new CheckBox(c);
        b.setText(label);
        b.setChecked(checked);
        return b;
    }

    public static LinearLayout row(Context c, String label, android.view.View control) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, 4, 0, 4);
        TextView t = text(c, label);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(t);
        r.addView(control);
        return r;
    }

    public static android.view.View divider(LinearLayout parent, Context c) {
        android.view.View v = new android.view.View(c);
        v.setBackgroundColor(Color.parseColor("#FFDDDDDD"));
        v.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 2));
        return v;
    }
}
