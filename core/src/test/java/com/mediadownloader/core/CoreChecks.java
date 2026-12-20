package com.mediadownloader.core;
import java.util.List;
import java.util.ArrayList;
import static com.mediadownloader.core.Rules.*;

public final class CoreChecks {
    private static int checks;
    private static void yes(boolean value) { checks++; if (!value) throw new AssertionError("Check " + checks); }
    private static void bad(Runnable r) { checks++; try { r.run(); } catch (IllegalArgumentException e) { return; } throw new AssertionError("Expected rejection"); }
    public static void main(String[] args) {
        yes(validatedUrl(" https://youtu.be/a ").equals("https://youtu.be/a"));
        bad(() -> validatedUrl("file:///sdcard/foo"));
        bad(() -> validatedUrl("https://me:pass@example.com"));
        bad(() -> validatedUrl("--exec"));
        bad(() -> validatedUrl("http://example.com"));
        bad(() -> validatedUrl("https://a.test\nhttps://b.test"));
        bad(() -> height(12));
        yes(selector(Kind.VIDEO,1080).equals("bestvideo[height=1080]+bestaudio/best[height=1080]"));
        yes(selector(Kind.VIDEO,0).equals("bestvideo+bestaudio/best"));
        yes(selector(Kind.AUDIO,0).equals("bestaudio/best"));
        yes(verifiedHeight(Kind.VIDEO,1080,1080,true));
        yes(!verifiedHeight(Kind.VIDEO,1080,720,true));
        yes(!verifiedHeight(Kind.VIDEO,0,720,false));
        yes(verifiedHeight(Kind.AUDIO,0,0,true));
        yes(!verifiedHeight(Kind.AUDIO,0,0,false));
        yes(nativeLayers(false).equals(List.of(Layer.ANONYMOUS,Layer.NATIVE_RECOVERY,Layer.ALTERNATE_NATIVE)));
        yes(nativeLayers(true).equals(List.of(Layer.ANONYMOUS,Layer.COOKIES,Layer.NATIVE_RECOVERY,Layer.ALTERNATE_NATIVE)));
        yes(canTransition(State.QUEUED,State.RUNNING));
        yes(canTransition(State.RUNNING,State.STOPPING));
        yes(canTransition(State.RUNNING,State.COMPLETE));
        yes(canTransition(State.STOPPING,State.COMPLETE));
        yes(!canTransition(State.COMPLETE,State.RUNNING));
        yes(!canTransition(State.STOPPING,State.FAILED));
        yes(canTransition(State.INTERRUPTED,State.QUEUED));
        yes(active(State.QUEUED) && !active(State.FAILED));
        yes(platform("https://sub.youtube.com/v").equals("YouTube"));
        yes(platform("https://fake-youtube.com/v").equals("Web"));
        yes(platform("https://youtube.com.evil.test/v").equals("Web"));
        yes(destination(Scope.OTHER,Kind.VIDEO,"https://x.com/a").equals("Media Downloader/Other Media/X"));
        yes(platform("https://xhslink.com/a").equals("RedNote"));
        yes(platform("https://www.terabox.com/a").equals("TeraBox"));
        yes(platform("https://music.apple.com/a").equals("Apple Music"));
        yes(mediaIdentity("https://youtu.be/AbCdEf12345?si=x").equals(mediaIdentity("https://www.youtube.com/watch?v=AbCdEf12345")));
        yes(mediaIdentity("https://youtube.com/shorts/AbCdEf12345").equals(mediaIdentity("https://youtube.com/watch?v=AbCdEf12345")));
        yes(!duplicateKey("https://youtube.com/a",Scope.MAIN,Kind.VIDEO,720).equals(duplicateKey("https://youtube.com/a",Scope.MAIN,Kind.VIDEO,1080)));
        yes(!duplicateKey("https://youtube.com/a",Scope.MAIN,Kind.VIDEO,720).equals(duplicateKey("https://youtube.com/a",Scope.OTHER,Kind.VIDEO,720)));
        yes(safeName("../../bad/name.mp4").indexOf('/') == -1);
        yes(safeName("...").equals("Media"));
        yes(safeName("x".repeat(130)).length()==120);
        yes(new ArrayList<>(validHeights(List.of(720,1080,720,1,4321))).equals(List.of(1080,720)));
        var lyrics=Lyrics.parse("[offset:100]\n[00:01.20][00:02.20]Hello world\n[00:03.500]<00:03.500>Next");
        yes(lyrics.size()==3);
        yes(lyrics.get(0).atMs==1100 && lyrics.get(1).atMs==2100 && lyrics.get(2).atMs==3400);
        yes(Lyrics.active(lyrics,1099,0)==-1);
        yes(Lyrics.active(lyrics,1099,500)==0);
        yes(Lyrics.active(lyrics,2200,-500)==0);
        yes(Lyrics.active(lyrics,2200,0)==1);
        yes(Lyrics.reveal("Hello world","words",0).equals("Hello "));
        yes(Lyrics.reveal("🌸abc","typewriter",0).equals("🌸"));
        yes(Lyrics.reveal("Hello","off",0).equals("Hello"));
        var clip=ToolPlan.create(ToolPlan.Operation.CLIP,1,0,1,3,0);
        yes(clip.extension.equals("mp4")&&clip.options.contains("2.000"));
        bad(()->ToolPlan.create(ToolPlan.Operation.CLIP,1,0,10,5,0));
        bad(()->ToolPlan.create(ToolPlan.Operation.SHIFT_AUDIO,1,0,0,0,100));
        yes(ToolPlan.create(ToolPlan.Operation.SHIFT_AUDIO,1,0,0,0,-.5).options.contains("adelay=500:all=1"));
        yes(ToolPlan.create(ToolPlan.Operation.SHIFT_AUDIO,1,0,0,0,.5).options.contains("atrim=start=0.500,asetpts=PTS-STARTPTS"));
        yes(ToolPlan.create(ToolPlan.Operation.MP3,1,0,0,0,0).audioOnly);
        yes(ToolPlan.create(ToolPlan.Operation.REMUX_MP4,1,0,0,0,0).options.contains("copy"));
        yes(ToolPlan.create(ToolPlan.Operation.COMPRESS,1,720,0,0,0).options.stream().anyMatch(x->x.contains("min(720,iw)")));
        System.out.println(checks + " core checks passed");
    }
}
