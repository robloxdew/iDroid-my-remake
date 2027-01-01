// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The GitHub mirror a download may go through where GitHub itself is slow. A mirror is a prefix
 * put before GitHub's own address: {@code https://gh.monlor.com/} makes
 * {@code https://gh.monlor.com/https://github.com/...} of {@code https://github.com/...}.
 *
 * Only GitHub's hosts are rewritten, and only https is ever opened. A mirror serves GitHub's
 * own bytes, so nothing trusts the mirror as such: what the package environment downloads is
 * checked against the size and SHA-256 fwprep names (PackageDownload), and where a mirror
 * answers something else, the next candidate (GitHub itself) is tried instead.
 */
final class GithubMirror {
    /** The setting: the prefix in use, empty for GitHub itself. */
    static final String KEY = "github_mirror";

    /** What the settings offer, GitHub itself first. */
    static final String[] PRESETS = {"", "https://gh.monlor.com/", "https://gh-proxy.com/"};

    /** The hosts whose addresses a mirror is asked for; anything else is left as it is. */
    private static final String[] HOSTS = {
            "github.com",
            "api.github.com",
            "codeload.github.com",
            "raw.githubusercontent.com",
            "objects.githubusercontent.com",
            "gist.githubusercontent.com",
            "release-assets.githubusercontent.com",
    };

    private GithubMirror() { }

    /** What the settings' panel holds: a prefix, or empty for GitHub itself. */
    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("panel", Context.MODE_PRIVATE);
    }

    /** The prefix in use, checked, with its https:// and its trailing slash, or empty. */
    static String get(SharedPreferences p) {
        String prefix = p.getString(KEY, "");
        if (prefix == null) return "";
        prefix = prefix.trim();
        if (prefix.isEmpty()) return "";
        if (!prefix.startsWith("https://")) prefix = "https://" + prefix;  // typed as a bare host
        if (!prefix.endsWith("/")) prefix = prefix + "/";
        return valid(prefix) ? prefix : "";
    }

    static void set(SharedPreferences p, String prefix) {
        p.edit().putString(KEY, prefix == null ? "" : prefix.trim()).apply();
    }

    /** The address to open: GitHub's through the mirror, or as it is where it is not GitHub's. */
    static String url(Context c, String url) {
        List<String> all = candidates(c, url);
        return all.isEmpty() ? url : all.get(0);
    }

    /** What to try, in order: the mirror's address, then GitHub's own. */
    static List<String> candidates(Context c, String url) {
        List<String> all = new ArrayList<>();
        if (url == null || url.isEmpty()) return all;
        String prefix = get(prefs(c));
        if (!prefix.isEmpty() && proxied(url)) all.add(prefix + url);
        all.add(url);
        return all;
    }

    /** Whether the address is one of GitHub's, and so one a mirror answers for. */
    static boolean proxied(String url) {
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme())) return false;
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase(Locale.ROOT);
            for (String h : HOSTS) if (h.equals(host)) return true;
            return false;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean valid(String prefix) {
        try {
            URI uri = URI.create(prefix);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
