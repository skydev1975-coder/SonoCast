package com.sky75.sonocast.core;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Looks at the newest GitHub release of the app and says whether it is newer than this build. */
public final class UpdateChecker {

    public static final class Result {
        public final String latest;   // e.g. "1.2.0"
        public final String pageUrl;  // release page
        public final String apkUrl;   // direct APK link, or null
        public final boolean newer;

        Result(String latest, String pageUrl, String apkUrl, boolean newer) {
            this.latest = latest;
            this.pageUrl = pageUrl;
            this.apkUrl = apkUrl;
            this.newer = newer;
        }
    }

    private UpdateChecker() { }

    /** @return null when the repo has no published release yet. */
    public static Result check(String repo, String current) throws IOException {
        return check("https://api.github.com", repo, current);
    }

    public static Result check(String apiBase, String repo, String current) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(apiBase + "/repos/" + repo + "/releases/latest").openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "SonoCast-update-check");
        int code = c.getResponseCode();
        if (code == 404) { c.disconnect(); return null; }
        if (code >= 400) { c.disconnect(); throw new IOException("GitHub answered " + code); }
        String body = SonosController.readAll(c.getInputStream());
        c.disconnect();
        return parse(body, current);
    }

    static Result parse(String json, String current) throws IOException {
        String tag = first(json, "\"tag_name\"\\s*:\\s*\"([^\"]+)\"");
        if (tag == null) throw new IOException("No version in release");
        String page = first(json, "\"html_url\"\\s*:\\s*\"([^\"]+)\"");
        String apk = first(json, "\"browser_download_url\"\\s*:\\s*\"([^\"]+\\.apk)\"");
        String latest = tag.replaceFirst("^[vV]", "");
        return new Result(latest, page == null ? null : page.replace("\\/", "/"),
                apk == null ? null : apk.replace("\\/", "/"), compare(latest, current) > 0);
    }

    private static String first(String s, String regex) {
        Matcher m = Pattern.compile(regex).matcher(s);
        return m.find() ? m.group(1) : null;
    }

    /** Numeric dotted-version compare: 1.10.0 > 1.9.3. */
    public static int compare(String a, String b) {
        int[] x = nums(a), y = nums(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? x[i] : 0, q = i < y.length ? y[i] : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static int[] nums(String v) {
        String[] parts = v.replaceFirst("^[vV]", "").split("[^0-9]+");
        int[] out = new int[parts.length];
        int n = 0;
        for (String p : parts) {
            if (p.isEmpty()) continue;
            try { out[n++] = Integer.parseInt(p); } catch (NumberFormatException e) { out[n++] = 0; }
        }
        int[] r = new int[n];
        System.arraycopy(out, 0, r, 0, n);
        return r;
    }
}
