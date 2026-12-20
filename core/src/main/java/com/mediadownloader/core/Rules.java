package com.mediadownloader.core;

import java.net.URI;
import java.util.Locale;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.Objects;

/** Deterministic, platform-independent policy. No network, filesystem or UI. */
public final class Rules {
    private Rules() {}
    public enum Kind { VIDEO, AUDIO, LIVE, IMAGE }
    public enum State { QUEUED, RUNNING, STOPPING, COMPLETE, FAILED, STOPPED, INTERRUPTED }
    public enum Layer { ANONYMOUS, COOKIES, NATIVE_RECOVERY, ALTERNATE_NATIVE }
    public enum Scope { MAIN, OTHER }

    public static String validatedUrl(String value) {
        String text = Objects.requireNonNull(value, "url").trim();
        if (text.length() > 8192 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)
            throw new IllegalArgumentException("Invalid URL");
        URI uri;
        try { uri = URI.create(text); } catch (RuntimeException ex) {
            throw new IllegalArgumentException("Paste one valid HTTPS link");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null ||
                uri.getHost().isEmpty() || uri.getRawUserInfo() != null)
            throw new IllegalArgumentException("Paste one valid HTTPS link");
        return uri.toASCIIString();
    }

    public static int height(int value) {
        if (value == 0 || value >= 144 && value <= 4320) return value;
        throw new IllegalArgumentException("Unsupported resolution");
    }

    /** Exact-height constraint is present in both fallback alternatives. */
    public static String selector(Kind kind, int requested) {
        Objects.requireNonNull(kind);
        height(requested);
        if (kind == Kind.AUDIO) return "bestaudio/best";
        if (kind == Kind.IMAGE) throw new IllegalArgumentException("Gallery engine required");
        String filter = requested == 0 ? "" : "[height=" + requested + "]";
        return "bestvideo" + filter + "+bestaudio/best" + filter;
    }

    public static boolean verifiedHeight(Kind kind, int requested, int actual, boolean hasAudio) {
        if (kind == Kind.AUDIO) return hasAudio;
        if (kind == Kind.IMAGE) return false;
        return actual > 0 && hasAudio && (requested == 0 || actual == requested);
    }

    public static List<Layer> nativeLayers(boolean hasCookies) {
        List<Layer> plan = new ArrayList<>();
        plan.add(Layer.ANONYMOUS);
        if (hasCookies) plan.add(Layer.COOKIES);
        plan.add(Layer.NATIVE_RECOVERY);
        plan.add(Layer.ALTERNATE_NATIVE);
        return Collections.unmodifiableList(plan);
    }

    public static boolean canTransition(State from, State to) {
        if (from == to) return false;
        switch (from) {
            case QUEUED: return to == State.RUNNING || to == State.STOPPED;
            case RUNNING: return to == State.STOPPING || to == State.COMPLETE || to == State.FAILED
                    || to == State.STOPPED || to == State.INTERRUPTED;
            case STOPPING: return to == State.STOPPED || to == State.COMPLETE || to == State.INTERRUPTED;
            case FAILED: case STOPPED: case INTERRUPTED: return to == State.QUEUED;
            default: return false;
        }
    }

    public static boolean active(State state) {
        return state == State.QUEUED || state == State.RUNNING || state == State.STOPPING;
    }

    public static Set<Integer> validHeights(Iterable<Integer> values) {
        Set<Integer> out = new TreeSet<>(Collections.reverseOrder());
        for (Integer x : values) if (x != null && x >= 144 && x <= 4320) out.add(x);
        return out;
    }

    public static String safeName(String title) {
        String safe = title == null ? "" : title.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]", " ")
                .replaceAll("\\s+", " ").trim().replaceAll("^[ .]+|[ .]+$", "");
        if (safe.isEmpty()) safe = "Media";
        if (safe.length() > 120) {
            int end = 120;
            if (Character.isHighSurrogate(safe.charAt(end - 1))) end--;
            safe = safe.substring(0, end).trim();
        }
        if (safe.isEmpty()) safe = "Media";
        return safe;
    }

    public static String platform(String url) {
        String host = URI.create(validatedUrl(url)).getHost().toLowerCase(Locale.ROOT);
        if (domain(host,"youtube.com") || domain(host,"youtu.be")) return "YouTube";
        if (domain(host,"tiktok.com")) return "TikTok";
        if (domain(host,"instagram.com")) return "Instagram";
        if (domain(host,"facebook.com") || domain(host,"fb.watch")) return "Facebook";
        if (domain(host,"x.com") || domain(host,"twitter.com")) return "X";
        if (domain(host,"showroom-live.com")) return "SHOWROOM";
        if (domain(host,"idn.app") || domain(host,"idntimes.com")) return "IDN";
        if (domain(host,"bilibili.com") || domain(host,"b23.tv")) return "Bilibili";
        if (domain(host,"soundcloud.com")) return "SoundCloud";
        if (domain(host,"reddit.com") || domain(host,"redd.it")) return "Reddit";
        if (domain(host,"pinterest.com") || domain(host,"pin.it")) return "Pinterest";
        return "Web";
    }
    private static boolean domain(String host,String suffix) { return host.equals(suffix) || host.endsWith("." + suffix); }

    public static String destination(Scope scope, Kind kind, String url) {
        if(scope == Scope.OTHER) return "Media Downloader/Other Media/" + platform(url);
        return destination(scope,kind,url,true);
    }

    public static String destination(Scope scope,Kind kind,String url,boolean platformFolders){
        if(scope==Scope.OTHER)return "Media Downloader/Other Media/"+platform(url);
        String base="Media Downloader/"+(kind==Kind.AUDIO?"Audio":kind==Kind.LIVE?"Live":kind==Kind.IMAGE?"Images":"Video");
        return platformFolders?base+"/"+platform(url):base;
    }

    public static String duplicateKey(String url, Scope scope, Kind kind, int height) {
        return validatedUrl(url) + "\n" + scope + "\n" + kind + "\n" + height(height);
    }
}
