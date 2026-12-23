package io.github.smartnetworkboost.data;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;

import io.github.smartnetworkboost.core.StateManager;

/**
 * Read-only config feed for the LSPosed hook running inside com.android.settings (UID 1000).
 * Protected by WRITE_SECURE_SETTINGS so ordinary third-party apps cannot read it.
 */
public final class ConfigProvider extends ContentProvider {
    public static final String AUTHORITY = "io.github.smartnetworkboost.config";

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        MatrixCursor cur = new MatrixCursor(new String[]{"config_json", "state", "version"});
        try {
            StateManager sm = StateManager.get(getContext());
            cur.addRow(new Object[]{sm.hookConfigJson(), sm.state().name(), "1.0.0"});
        } catch (Throwable ignored) {
            cur.addRow(new Object[]{"{}", "OFF", "1.0.0"});
        }
        return cur;
    }

    @Override public String getType(Uri uri) { return "application/json"; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
    @Override public Bundle call(String method, String arg, Bundle extras) { return super.call(method, arg, extras); }
}
