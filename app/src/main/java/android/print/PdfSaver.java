package android.print;

import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import java.io.File;

/** Writes a WebView print adapter straight to a PDF file (no print dialog). */
public class PdfSaver {
    public interface Done { void ok(File f); void fail(Throwable e); }

    public static void save(final PrintDocumentAdapter adapter, final PrintAttributes attrs,
                            final File file, final Done cb) {
        try {
            adapter.onStart();
            adapter.onLayout(null, attrs, null, new PrintDocumentAdapter.LayoutResultCallback() {
                @Override public void onLayoutFinished(PrintDocumentInfo info, boolean changed) {
                    try {
                        final ParcelFileDescriptor pfd = ParcelFileDescriptor.open(file,
                                ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE
                                        | ParcelFileDescriptor.MODE_READ_WRITE);
                        adapter.onWrite(new PageRange[]{PageRange.ALL_PAGES}, pfd, new CancellationSignal(),
                                new PrintDocumentAdapter.WriteResultCallback() {
                                    @Override public void onWriteFinished(PageRange[] pages) {
                                        try { pfd.close(); } catch (Exception ignored) {}
                                        try { adapter.onFinish(); } catch (Exception ignored) {}
                                        cb.ok(file);
                                    }
                                    @Override public void onWriteFailed(CharSequence error) {
                                        try { pfd.close(); } catch (Exception ignored) {}
                                        cb.fail(new Exception(String.valueOf(error)));
                                    }
                                });
                    } catch (Throwable e) { cb.fail(e); }
                }
                @Override public void onLayoutFailed(CharSequence error) {
                    cb.fail(new Exception(String.valueOf(error)));
                }
            }, null);
        } catch (Throwable e) { cb.fail(e); }
    }
}
