package com.realdex.desktop;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import moe.shizuku.api.BinderContainer;

/**
 * Stellar's server calls this provider ("com.realdex.desktop.shizuku", method "sendBinder") whenever
 * realDeX starts, to hand over its binder. Only the shell user may call it (see the manifest).
 */
public class StellarProvider extends ContentProvider {

    static final String EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER";

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if ("sendBinder".equals(method) && extras != null) {
            extras.setClassLoader(BinderContainer.class.getClassLoader());
            BinderContainer c = extras.getParcelable(EXTRA_BINDER);
            if (c != null && c.binder != null) Shell.onBinderReceived(getContext(), c.binder);
        }
        return new Bundle();   // Stellar retries if it gets null back
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
