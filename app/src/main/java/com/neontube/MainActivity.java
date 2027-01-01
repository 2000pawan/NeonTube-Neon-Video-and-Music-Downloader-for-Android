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
    private VideoFinder finder;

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
        finder = new VideoFinder(this, web, dl);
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
        @JavascriptInterface public void cancel() {
            dl.callAttr("cancel");
            runOnUiThread(() -> { if (finder.isOpen()) finder.cancel(); });
        }
        @JavascriptInterface public void start(String url, String kind, String quality) {
            if (!dl.callAttr("begin").toBoolean()) return;
            new Thread(() -> download(url, kind, quality, null, null)).start();
        }
    }

    /** Runs one download. found is null the first time, then the links the in-app browser caught. */
    private void download(String url, String kind, String quality, String found, String title) {
        try {
            File dir = new File(getCacheDir(), "work");
            dir.mkdirs();
            for (File old : dir.listFiles()) old.delete();
            String js = getApplicationInfo().nativeLibraryDir + "/libqjs.so";
            String result = found == null
                    ? dl.callAttr("run", url, kind, quality, dir.getPath(), js).toString()
                    : dl.callAttr("run_found", found, title, kind, quality, dir.getPath(), js).toString();
            File f = prepare(kind, result.split("\n"));
            publish(f);
            dl.callAttr("finish", "Download successful. Saved to Downloads/NeonTube: " + f.getName());
        } catch (Exception e) {
            String message = String.valueOf(e.getMessage()).replaceFirst("^[\\w.]*(Error|Exception): ", "");
            if (found == null && message.equals("NEEDS_BROWSER")) {
                String page = dl.callAttr("find_link", url).toString();
                runOnUiThread(() -> finder.open(page, (links, name) ->
                        new Thread(() -> download(url, kind, quality, links, name)).start()));
            } else {
                dl.callAttr("finish", "Download failed: " + message);
            }
        }
    }

    @Override public void onBackPressed() {
        if (finder.isOpen()) finder.cancel();
        else super.onBackPressed();
    }

    /** Turns the downloaded file(s) into the one file that is saved. */
    private File prepare(String kind, String[] paths) throws IOException {
        File first = new File(paths[0]);
        if (kind.equals("file")) return paths.length > 1 ? mux(first, new File(paths[1]), ".mp4") : rename(first);
        if (paths.length > 1) return mux(first, new File(paths[1]), ".mp4");
        try {
            // Music from a site that only offers video: keep just the sound
            if (kind.equals("audio") && hasTrack(first, "video/")) return mux(null, first, ".m4a");
            // Streamed (HLS) videos arrive as MPEG-TS: repack them as a real MP4
            if (kind.equals("video") && isTransportStream(first)) return mux(first, first, ".mp4");
        } catch (IOException | RuntimeException e) {
            // This phone cannot repack the codec, so save the file as it came
        }
        return rename(first);
    }

    private static String baseName(File f) {
        return f.getName().replaceAll("\\.neonf.*\\.\\w+$", "");
    }

    /** Removes the ".neonf<format>" part that keeps the temporary files apart. */
    private static File rename(File f) {
        String name = f.getName().replaceAll("\\.neonf.*(\\.\\w+)$", "$1");
        File out = new File(f.getParent(), name);
        return !name.equals(f.getName()) && f.renameTo(out) ? out : f;
    }

    private static boolean isTransportStream(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return in.read() == 0x47;
        }
    }

    private boolean hasTrack(File f, String kind) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(f.getPath());
            for (int i = 0; i < ex.getTrackCount(); i++) {
                if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME).startsWith(kind)) return true;
            }
            return false;
        } finally {
            ex.release();
        }
    }

    /** Copies the video track of one file (may be null) and the audio track of another into MP4. */
    private File mux(File video, File audio, String ext) throws IOException {
        File source = video != null ? video : audio;
        File out = new File(source.getParent(), baseName(source) + ext);
        if (out.equals(video) || out.equals(audio)) out = new File(source.getParent(), "neon_" + out.getName());
        java.util.List<MediaExtractor> src = new java.util.ArrayList<>();
        MediaMuxer muxer = null;
        boolean done = false;
        try {
            if (video != null) src.add(open(video, "video/"));
            // A silent video remuxed from a single file has no audio track to add
            if (video == null || !video.equals(audio) || hasTrack(audio, "audio/")) src.add(open(audio, "audio/"));
            muxer = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int[] track = new int[src.size()];
            for (int i = 0; i < src.size(); i++) {
                MediaExtractor ex = src.get(i);
                track[i] = muxer.addTrack(ex.getTrackFormat(ex.getSampleTrackIndex()));
            }
            muxer.start();
            ByteBuffer buf = ByteBuffer.allocate(8 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int i = 0; i < src.size(); i++) {
                MediaExtractor ex = src.get(i);
                int size;
                while ((size = ex.readSampleData(buf, 0)) >= 0) {
                    boolean key = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                    info.set(0, size, ex.getSampleTime(), key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0);
                    muxer.writeSampleData(track[i], buf, info);
                    ex.advance();
                }
            }
            muxer.stop();
            done = true;
        } finally {
            for (MediaExtractor ex : src) ex.release();
            if (muxer != null) muxer.release();
            if (!done) out.delete();
        }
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
        ex.release();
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
