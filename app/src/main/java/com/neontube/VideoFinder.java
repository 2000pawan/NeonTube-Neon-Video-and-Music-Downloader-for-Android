package com.neontube;

import android.app.Activity;
import android.graphics.Color;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import com.chaquo.python.PyObject;
import java.util.*;
import org.json.*;

/** Shows a web page, lets the user play the video, and notes the media links the page loads. */
class VideoFinder {
    interface Done { void found(String linksJson, String title); }

    private final Activity activity;
    private final View home;
    private final PyObject dl;
    private final LinkedHashMap<String, Map<String, String>> links = new LinkedHashMap<>();
    private LinearLayout screen;
    private WebView page;
    private Button save;

    VideoFinder(Activity activity, View home, PyObject dl) {
        this.activity = activity;
        this.home = home;
        this.dl = dl;
    }

    boolean isOpen() { return screen != null; }

    void open(String url, Done done) {
        synchronized (links) { links.clear(); }
        CookieManager.getInstance().removeAllCookies(null);
        dl.callAttr("waiting", "Play the video, then tap Download this video");

        screen = new LinearLayout(activity);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(Color.BLACK);
        screen.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(activity);
        Button close = new Button(activity);
        close.setText("Close");
        close.setOnClickListener(v -> cancel());
        save = new Button(activity);
        save.setText("Play the video first");
        save.setEnabled(false);
        bar.addView(close);
        bar.addView(save, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        screen.addView(bar);

        // This page must never get the Android bridge: it is an outside website
        page = new WebView(activity);
        page.getSettings().setJavaScriptEnabled(true);
        page.getSettings().setDomStorageEnabled(true);
        page.getSettings().setMediaPlaybackRequiresUserGesture(false);
        String agent = page.getSettings().getUserAgentString();
        page.setWebViewClient(new WebViewClient() {
            private boolean loaded;

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String scheme = String.valueOf(r.getUrl().getScheme());
                if (!scheme.startsWith("http")) return true;
                // Stops adverts from taking the user to another site after the page has loaded
                return loaded && r.isForMainFrame()
                        && !String.valueOf(r.getUrl().getHost()).equals(android.net.Uri.parse(url).getHost());
            }

            @Override public void onPageFinished(WebView v, String u) { loaded = true; }

            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String link = r.getUrl().toString();
                Map<String, String> sent = r.getRequestHeaders();
                if (isMedia(link, sent)) note(link, sent, agent);
                return null;
            }
        });
        screen.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        save.setOnClickListener(v -> {
            String title = page.getTitle() == null ? "" : page.getTitle();
            // Also ask the player itself which file it is playing
            page.evaluateJavascript(
                    "Array.from(document.querySelectorAll('video')).map(v=>v.currentSrc).filter(s=>s.startsWith('http'))",
                    result -> {
                        try {
                            JSONArray playing = new JSONArray(result);
                            for (int i = 0; i < playing.length(); i++) {
                                note(playing.getString(i), Collections.singletonMap("Referer", url), agent);
                            }
                        } catch (JSONException ignored) { }
                        String json = asJson();
                        close();
                        done.found(json, title);
                    });
        });

        home.setVisibility(View.GONE);
        activity.addContentView(screen, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        page.loadUrl(url);
    }

    void cancel() {
        close();
        dl.callAttr("finish", "Download failed: cancelled");
    }

    private void close() {
        if (screen == null) return;
        ((ViewGroup) screen.getParent()).removeView(screen);
        page.destroy();
        screen = null;
        home.setVisibility(View.VISIBLE);
    }

    private static boolean isMedia(String link, Map<String, String> headers) {
        if (!link.startsWith("http")) return false;
        String path = link.split("[?#]")[0].toLowerCase(Locale.ROOT);
        if (path.endsWith(".ts") || path.endsWith(".m4s")) return false;  // small pieces of a stream
        // A "Range" header means a player is reading a media file, whatever its name
        return path.matches(".*\\.(m3u8|mpd|mp4|webm|m4v|mov)$") || headers.containsKey("Range");
    }

    private void note(String link, Map<String, String> sent, String agent) {
        Map<String, String> headers = new HashMap<>();
        headers.put("User-Agent", agent);
        if (sent.get("Referer") != null) headers.put("Referer", sent.get("Referer"));
        String cookie = CookieManager.getInstance().getCookie(link);
        if (cookie != null) headers.put("Cookie", cookie);
        synchronized (links) {
            links.remove(link);  // keeps the newest last: the real video usually follows the advert
            links.put(link, headers);
        }
        activity.runOnUiThread(() -> {
            if (screen == null) return;
            save.setEnabled(true);
            save.setText("Download this video");
        });
    }

    private String asJson() {
        JSONArray all = new JSONArray();
        synchronized (links) {
            List<String> names = new ArrayList<>(links.keySet());
            Collections.reverse(names);
            for (String link : names) {
                try {
                    all.put(new JSONObject().put("url", link).put("headers", new JSONObject(links.get(link))));
                } catch (JSONException ignored) { }
            }
        }
        return all.toString();
    }
}
