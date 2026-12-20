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
        if (domain(host,"tiktok.com") || domain(host,"tt.site")) return "TikTok";
        if (domain(host,"instagram.com") || domain(host,"instagr.am")) return "Instagram";
        if (domain(host,"facebook.com") || domain(host,"fb.watch") || domain(host,"fb.com") || domain(host,"fb.me")) return "Facebook";
        if (domain(host,"x.com") || domain(host,"twitter.com") || domain(host,"t.co")) return "X";
        if (domain(host,"showroom-live.com")) return "SHOWROOM";
        if (domain(host,"idn.app") || domain(host,"idntimes.com")) return "IDN";
        if (domain(host,"bilibili.com") || domain(host,"b23.tv") || domain(host,"bilibili.tv") || domain(host,"bili2233.cn")) return "Bilibili";
        if (domain(host,"soundcloud.com")) return "SoundCloud";
        if (domain(host,"reddit.com") || domain(host,"redd.it") || domain(host,"redditmedia.com")) return "Reddit";
        if (domain(host,"pinterest.com") || domain(host,"pin.it") || domain(host,"pinterest.co.uk") || domain(host,"pinterest.de") || domain(host,"pinterest.fr") || domain(host,"pinterest.jp") || domain(host,"pinterest.ca") || domain(host,"pinterest.com.au")) return "Pinterest";
        if (domain(host,"spotify.com")||domain(host,"spotify.link")||domain(host,"spoti.fi"))return "Spotify";
        if (domain(host,"douyin.com")||domain(host,"iesdouyin.com"))return "Douyin";
        if (domain(host,"xiaohongshu.com")||domain(host,"rednote.com")||domain(host,"xhslink.com")||domain(host,"xhslink.cn"))return "RedNote";
        if (domain(host,"threads.net")||domain(host,"threads.com"))return "Threads";
        if (domain(host,"music.apple.com")||domain(host,"itunes.apple.com"))return "Apple Music";
        if (domain(host,"bandcamp.com"))return "Bandcamp";
        if (domain(host,"pixiv.net")||domain(host,"pixiv.me"))return "Pixiv";
        if (domain(host,"weibo.com")||domain(host,"weibo.cn")||domain(host,"t.cn"))return "Weibo";
        for(String suffix:new String[]{"terabox.com","terabox.app","terabox.net","teraboxlink.com","1024tera.com","1024terabox.com","nephobox.com","4funbox.com","mirrobox.com","momerybox.com","tibibox.com","freeterabox.com","terasharelink.com"})
            if(domain(host,suffix))return "TeraBox";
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

    public static String mediaIdentity(String url){
        String normalized=validatedUrl(url);URI uri=URI.create(normalized);
        String host=uri.getHost().toLowerCase(Locale.ROOT),id="";
        if(domain(host,"youtu.be"))id=uri.getPath().replaceFirst("^/","").split("/",2)[0];
        else if(domain(host,"youtube.com")){
            String path=uri.getPath();
            if(path.matches("/(?:shorts|live)/[A-Za-z0-9_-]{11}/?"))id=path.split("/")[2];
            else if("/watch".equals(path)&&uri.getRawQuery()!=null)for(String param:uri.getRawQuery().split("&"))if(param.startsWith("v=")){id=param.substring(2);break;}
        }
        if(id.matches("[A-Za-z0-9_-]{11}"))return "yt:"+id;
        return normalized;
    }
    public static String duplicateKey(String url, Scope scope, Kind kind, int height) {
        return mediaIdentity(url) + "\n" + scope + "\n" + kind + "\n" + height(height);
    }
}
