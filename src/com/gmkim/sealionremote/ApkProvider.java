package com.gmkim.sealionremote;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/** Serves the downloaded update APK to the package installer via a content URI. */
public class ApkProvider extends ContentProvider {

    private File apkFile() {
        return new File(getContext().getCacheDir(), "update.apk");
    }

    static final String DIAG_PATH = "/sealion7-diag.txt";

    private static boolean isDiag(Uri uri) {
        return uri != null && DIAG_PATH.equals(uri.getPath());
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        if (projection == null) projection = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        String[] cols = new String[projection.length];
        Object[] values = new Object[projection.length];
        File f = isDiag(uri) ? DiagLog.file(getContext()) : apkFile();
        for (int i = 0; i < projection.length; i++) {
            String col = projection[i];
            if (OpenableColumns.DISPLAY_NAME.equals(col)) {
                cols[i] = col;
                values[i] = isDiag(uri) ? "sealion7-diag.txt" : "Sealion7-Key.apk";
            } else if (OpenableColumns.SIZE.equals(col)) {
                cols[i] = col;
                values[i] = f.length();
            } else {
                cols[i] = col;
                values[i] = null;
            }
        }
        MatrixCursor c = new MatrixCursor(cols, 1);
        c.addRow(values);
        return c;
    }

    @Override
    public String getType(Uri uri) {
        return isDiag(uri) ? "text/plain" : "application/vnd.android.package-archive";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(isDiag(uri) ? DiagLog.file(getContext()) : apkFile(),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }
}
