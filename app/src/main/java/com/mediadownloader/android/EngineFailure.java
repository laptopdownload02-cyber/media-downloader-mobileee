package com.mediadownloader.android;

import java.util.Locale;

/** Whitelisted issue categories, never log raw extractor text, cookies, tokens or URLs. */
final class EngineFailure {
    private String reason="No playable media was returned";
    private int rank=0;
    void inspect(String line){
        if(line==null||line.length()>10000)return;
        String v=line.toLowerCase(Locale.ROOT);
        if(!(v.contains("error")||v.contains("warning")||v.contains("exception")||v.contains("failed")))return;
        if(v.contains("certificate verify failed")||v.contains("ssl:")||v.contains("sslerror"))set("TLS certificate validation failed",8);
        else if(v.contains("ffmpeg")&&(v.contains("not found")||v.contains("not installed")||v.contains("ffprobe")||v.contains("executable")))set("FFmpeg runtime unavailable",8);
        else if(v.contains("sign in")||v.contains("login required")||v.contains("authentication")||v.contains("not a bot"))set("Provider requires authorized sign-in or cookies",8);
        else if(v.contains("private video")||v.contains("members-only")||v.contains("age-restricted"))set("Media is private or access-restricted",8);
        else if(v.contains("timed out")||v.contains("timeout")||v.contains("name resolution")||v.contains("network is unreachable"))set("Network connection timed out or DNS failed",7);
        else if(v.contains("http error 403")||v.contains("forbidden"))set("Provider refused access (403)",7);
        else if(v.contains("http error 429")||v.contains("too many requests"))set("Provider rate limited requests (429)",7);
        else if(v.contains("requested format is not available")||v.contains("no video formats"))set("Requested media format is unavailable",6);
        else if(v.contains("unsupported url"))set("This media URL is not supported by the extractor",6);
        else if(v.contains("no space left")||v.contains("permission denied"))set("Storage or runtime permission error",8);
        else if(v.contains("md_error|desktop_policy"))set("Desktop command configuration failed",9);
    }
    private void set(String value,int priority){if(priority>=rank){reason=value;rank=priority;}}
    String message(){return reason;}
}
