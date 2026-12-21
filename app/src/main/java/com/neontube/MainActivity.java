package com.neontube;

import android.app.Activity;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.webkit.*;
import com.chaquo.python.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;

public class MainActivity extends Activity {
    private WebView web;
    private PyObject dl;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dl = Python.getInstance().getModule("downloader");
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (ActivityNotFoundException ignored) { }
                return true;
            }
            @Override public void onPageFinished(WebView v, String u) { share(getIntent()); }
        });
        web.setFitsSystemWindows(true);
        setContentView(web);
        web.getSettings().setDomStorageEnabled(true);
        // An https base address is needed so the contact form can send
        try (InputStream in = getAssets().open("index.html")) {
            byte[] page = new byte[in.available()];
            new DataInputStream(in).readFully(page);
            web.loadDataWithBaseURL("https://appassets.androidplatform.net/", new String(page, "UTF-8"), "text/html", "UTF-8", null);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); share(i); }

    private void share(Intent i) {
        String text = i.getStringExtra(Intent.EXTRA_TEXT);
        if (text != null) web.evaluateJavascript("setUrl(" + org.json.JSONObject.quote(text.trim()) + ")", null);
    }

    class Bridge {
        @JavascriptInterface public String status() { return dl.callAttr("status").toString(); }
        @JavascriptInterface public void cancel() { dl.callAttr("cancel"); }
        @JavascriptInterface public void start(String url, String kind, String quality) {
            if (!dl.callAttr("begin").toBoolean()) return;
            new Thread(() -> {
                try {
                    File dir = new File(getCacheDir(), "work");
                    dir.mkdirs();
                    for (File old : dir.listFiles()) old.delete();
                    String js = getApplicationInfo().nativeLibraryDir + "/libqjs.so";
                    String[] paths = dl.callAttr("run", url, kind, quality, dir.getPath(), js).toString().split("\n");
                    File f = new File(paths[0]);
                    if (paths.length > 1) f = merge(f, new File(paths[1]));
                    publish(f);
                    dl.callAttr("finish", "Saved to Downloads/NeonTube: " + f.getName());
                } catch (Exception e) {
                    dl.callAttr("finish", String.valueOf(e.getMessage()));
                }
            }).start();
        }
    }

    private File merge(File video, File audio) throws IOException {
        File out = new File(video.getParent(), video.getName().replaceAll("\\.f[^.]+\\.\\w+$", "") + ".mp4");
        MediaMuxer muxer = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        MediaExtractor[] src = {open(video, "video/"), open(audio, "audio/")};
        int[] track = new int[2];
        for (int i = 0; i < 2; i++) track[i] = muxer.addTrack(src[i].getTrackFormat(src[i].getSampleTrackIndex()));
        muxer.start();
        ByteBuffer buf = ByteBuffer.allocate(8 * 1024 * 1024);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        for (int i = 0; i < 2; i++) {
            int size;
            while ((size = src[i].readSampleData(buf, 0)) >= 0) {
                boolean key = (src[i].getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                info.set(0, size, src[i].getSampleTime(), key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                muxer.writeSampleData(track[i], buf, info);
                src[i].advance();
            }
            src[i].release();
        }
        muxer.stop();
        muxer.release();
        return out;
    }

    private MediaExtractor open(File f, String kind) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        ex.setDataSource(f.getPath());
        for (int i = 0; i < ex.getTrackCount(); i++) {
            if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith(kind)) {
                ex.selectTrack(i);
                return ex;
            }
        }
        throw new IOException("No " + kind + " track in " + f.getName());
    }

    private void publish(File f) throws IOException {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, f.getName());
        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NeonTube");
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new IOException("Could not create the file in Downloads");
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            Files.copy(f.toPath(), out);
        }
        f.delete();
    }
}
