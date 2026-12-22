package com.olexweb.meet;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Hands the downloaded update (and nothing else) to Android's installer, read-only. Direct build only. */
public final class ApkProvider extends ContentProvider {
    private static final String TYPE = "application/vnd.android.package-archive";

    @Override public boolean onCreate() { return true; }

    private File file(Uri u) throws FileNotFoundException {
        if (!Updater.FILE.equals(u.getLastPathSegment()) || getContext() == null) throw new FileNotFoundException();
        File f = Updater.file(getContext());
        if (!f.isFile()) throw new FileNotFoundException();
        return f;
    }

    @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (mode == null || !mode.equals("r")) throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri u, String[] cols, String sel, String[] args, String order) {
        MatrixCursor c = new MatrixCursor(new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE });
        try { File f = file(u); c.addRow(new Object[] { Updater.FILE, f.length() }); } catch (FileNotFoundException ignored) { }
        return c;
    }

    @Override public String getType(Uri u) { return TYPE; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
