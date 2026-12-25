package dev.nop.hongguolsp;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** A single, read-only installer URI; no directory or arbitrary-file access is exposed. */
public final class ApkProvider extends ContentProvider {
    static final String AUTHORITY = "dev.nop.hongguolsp.apk";
    static final String MIME_TYPE = "application/vnd.android.package-archive";
    static final Uri UPDATE_URI = Uri.parse("content://" + AUTHORITY + "/update.apk");
    private static final String FILE_NAME = "NoP-update.apk";

    @Override
    public boolean onCreate() {
        return getContext() != null;
    }

    @Override
    public String getType(Uri uri) {
        requireUpdateUri(uri);
        return MIME_TYPE;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
            String sortOrder) {
        requireUpdateUri(uri);
        File apk;
        try {
            apk = updateFile(providerContext());
        } catch (IOException error) {
            throw new IllegalStateException("Update package unavailable", error);
        }
        if (!apk.isFile()) {
            throw new IllegalStateException("Update package unavailable");
        }
        String[] columns = projection == null
                ? new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        Object[] values = new Object[columns.length];
        for (int index = 0; index < columns.length; index++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[index])) {
                values[index] = FILE_NAME;
            } else if (OpenableColumns.SIZE.equals(columns[index])) {
                values[index] = apk.length();
            } else {
                throw new IllegalArgumentException("Unsupported update column");
            }
        }
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        cursor.addRow(values);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        requireUpdateUri(uri);
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Update package is read only");
        }
        try {
            File apk = updateFile(providerContext());
            if (!apk.isFile()) {
                throw new FileNotFoundException("Update package unavailable");
            }
            return ParcelFileDescriptor.open(apk, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException error) {
            FileNotFoundException failure = new FileNotFoundException("Update package unavailable");
            failure.initCause(error);
            throw failure;
        }
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Update provider is read only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Update provider is read only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Update provider is read only");
    }

    static File updatesDirectory(Context context) throws IOException {
        File cache = context.getCacheDir().getCanonicalFile();
        File directory = new File(cache, "updates");
        if (!directory.getCanonicalFile().equals(directory.getAbsoluteFile())) {
            throw new IOException("Invalid update directory");
        }
        return directory;
    }

    static File updateFile(Context context) throws IOException {
        return restrictedFile(context, FILE_NAME);
    }

    static File partialFile(Context context) throws IOException {
        return restrictedFile(context, FILE_NAME + ".part");
    }

    private static File restrictedFile(Context context, String name) throws IOException {
        File file = new File(updatesDirectory(context), name);
        if (!file.getCanonicalFile().equals(file.getAbsoluteFile())) {
            throw new IOException("Invalid update package path");
        }
        return file;
    }

    private static void requireUpdateUri(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())
                || !AUTHORITY.equals(uri.getAuthority())
                || !"/update.apk".equals(uri.getEncodedPath())
                || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("Unknown update URI");
        }
    }

    private Context providerContext() {
        Context context = getContext();
        if (context == null) {
            throw new IllegalStateException("Update provider unavailable");
        }
        return context;
    }
}
