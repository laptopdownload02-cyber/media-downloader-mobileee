package com.mediadownloader.android;

import android.content.*;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.mediadownloader.core.Rules;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class AndroidSmokeTest {
    private MediaApp app(){return (MediaApp)InstrumentationRegistry.getInstrumentation().getTargetContext().getApplicationContext();}
    @Test public void actualPackagedRuntimeStarts() throws Exception {
        StringBuilder output=new StringBuilder();
        assertEquals(0,app().runtime.selfCheck(new CancelToken(),line->output.append(line).append('\n')));
        assertTrue("yt-dlp version was missing",output.toString().matches("(?s).*\\d{4}\\.\\d{2}\\.\\d{2}.*"));
        StringBuilder ffmpeg=new StringBuilder();
        assertEquals(0,app().runtime.ffmpegCheck(new CancelToken(),line->ffmpeg.append(line).append('\n')));
        assertTrue("FFmpeg version was missing",ffmpeg.toString().toLowerCase(Locale.ROOT).contains("ffmpeg version"));
        StringBuilder gallery=new StringBuilder();
        assertEquals(0,app().runtime.gallery(java.util.Arrays.asList("--version"),app().getCacheDir(),new CancelToken(),line->gallery.append(line)));
        assertTrue("Gallery-dl version was missing",gallery.toString().contains("1.30.10"));
    }
    @Test public void actualMediaQualityAndPublicationRecovery() throws Exception {
        MediaApp app=app();
        File staging=new File(app.getCacheDir(),"android-test-"+UUID.randomUUID());
        assertTrue(staging.mkdirs());
        File sample=new File(staging,"sample.mp4");
        Job job=new Job("https://example.invalid/test-"+UUID.randomUUID(),"MD test",Rules.Scope.MAIN,Rules.Kind.VIDEO,720);
        Job wrong=new Job(job.url,job.name,job.scope,job.kind,1080);
        Uri published=null;
        try {
            try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("sample-720.mp4");
                OutputStream out=new FileOutputStream(sample)){NativeRuntime.copy(in,out);}
            MediaVerifier.Result result=MediaVerifier.verify(sample,job);
            assertEquals(720,result.height());assertTrue(result.audio());
            try{MediaVerifier.verify(sample,wrong);fail("720p must not satisfy 1080p");}catch(IOException expected){}
            MediaPublisher publisher=new MediaPublisher(app);
            MediaPublisher.Published first=publisher.publish(sample,staging,job,result);
            published=Uri.parse(first.uri());
            assertEquals(720,MediaVerifier.verify(app,published,job).height());
            assertEquals(first.uri(),publisher.recover(staging,job).uri());
            assertEquals(first.uri(),publisher.publish(sample,staging,job,result).uri());
        } finally {
            if(published!=null)app.getContentResolver().delete(published,null,null);
            DownloadEngine.deleteTree(staging);
        }
    }
    @Test public void nativeMainScreenAcceptsLinkWithoutMandatoryAnalysis() throws Exception {
        try(androidx.test.core.app.ActivityScenario<MainActivity> scenario=androidx.test.core.app.ActivityScenario.launch(MainActivity.class)){
            scenario.onActivity(activity->{
                android.view.View root=activity.findViewById(android.R.id.content);
                android.widget.EditText link=find(root,android.widget.EditText.class,null);
                assertNotNull("Native URL input",link);
                link.setText("https://example.invalid/a.mp4");
                android.widget.Button download=find(root,android.widget.Button.class,"Download");
                assertNotNull("Download action",download);assertTrue("Download must not require analyzer success",download.isEnabled());
                assertNotNull("Exact PC font",activity.getResources().getFont(com.mediadownloader.android.R.font.geist_regular));
                assertEquals(13,StudioAppearance.names().length);
            });
        }
    }
    private static <T extends android.view.View> T find(android.view.View v,Class<T> kind,String text){
        if(kind.isInstance(v)&&(text==null||(v instanceof android.widget.TextView&&text.contentEquals(((android.widget.TextView)v).getText()))))return kind.cast(v);
        if(v instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++){T result=find(group.getChildAt(i),kind,text);if(result!=null)return result;}}
        return null;
    }
    @Test public void actualHttpsPreviewDownloadAndAudioConversion() throws Exception {
        // User-owned generated fixture, frozen to a known source commit. Exercise
        // real network TLS, embedded yt-dlp, desktop policy, FFmpeg and MediaStore.
        MediaApp app=app();
        String url="https://raw.githubusercontent.com/laptopdownload02-cyber/media-downloader-mobileee/5e1992317cc70a5108a69ea39c6e2187c4fc4452/app/src/androidTest/assets/sample-720.mp4";
        File work=new File(app.getCacheDir(),"https-preview-"+UUID.randomUUID());
        assertTrue(work.mkdirs());
        try{
            MediaAnalyzer.Preview preview=new MediaAnalyzer(app).analyze(url,new CancelToken(),work);
            assertTrue("Authoritative preview must have a title",!preview.title().isEmpty());assertTrue(preview.video());
        }finally{DownloadEngine.deleteTree(work);}
        Job videoJob=new Job(url,"HTTPS test video",Rules.Scope.MAIN,Rules.Kind.VIDEO,0);
        Job audioJob=new Job(url,"HTTPS test audio",Rules.Scope.MAIN,Rules.Kind.AUDIO,0);
        audioJob.options=new DesktopOptions(new org.json.JSONObject().put("audioFormat","mp3"));
        for(Job job:new Job[]{videoJob,audioJob}){
            try{
                assertTrue(app.jobs.enqueue(job));
                Job claimed=app.jobs.claimNext();assertNotNull(claimed);assertEquals(job.id,claimed.id);
                new DownloadEngine(app).run(claimed,new CancelToken());
                Job completed=app.jobs.get(job.id);
                assertEquals("Actual HTTPS transfer failed: "+completed.detail+" / "+app.diagnostics.read(),Rules.State.COMPLETE,completed.state);
                Uri uri=Uri.parse(completed.uri);MediaVerifier.Result verified=MediaVerifier.verify(app,uri,job);
                if(job.kind==Rules.Kind.VIDEO)assertEquals(720,verified.height());
                else {assertEquals(0,verified.height());assertTrue(verified.audio());}
            }finally{
                Job current=app.jobs.get(job.id);
                if(current!=null){
                    if(!current.uri.isEmpty())app.getContentResolver().delete(Uri.parse(current.uri),null,null);
                    for(String side:current.sidecarUris)app.getContentResolver().delete(Uri.parse(side),null,null);
                    if(Rules.active(current.state))app.jobs.transition(job.id,Rules.State.FAILED,"Test cleanup");
                    app.jobs.removeRecord(job.id);
                }
                DownloadEngine.deleteTree(new File(app.getFilesDir(),"jobs/"+job.id));
            }
        }
    }
    @Test public void repeatedLiveHistoryDoesNotBlockNewRecording() throws Exception {
        MediaApp app=app();
        String url="https://example.invalid/live-"+UUID.randomUUID()+".m3u8";
        Job old=new Job(url,"Old live",Rules.Scope.MAIN,Rules.Kind.LIVE,720);
        Job next=new Job(url,"New live",Rules.Scope.MAIN,Rules.Kind.LIVE,720);
        try{
            assertTrue(app.jobs.enqueue(old));
            app.jobs.transition(old.id,Rules.State.RUNNING,"Testing");
            assertFalse(app.jobs.enqueue(next));
            app.jobs.complete(old.id,"content://media/external/downloads/0",720);
            assertTrue(app.jobs.enqueue(next));
            app.jobs.transition(next.id,Rules.State.STOPPED,"Cleanup");
        }finally{
            for(Job job:new Job[]{old,next}){
                Job current=app.jobs.get(job.id);
                if(current!=null){if(Rules.active(current.state))app.jobs.transition(job.id,Rules.State.STOPPED,"Cleanup");app.jobs.removeRecord(job.id);}
            }
        }
    }
    @Test public void durableQueueAndDeduplication() throws Exception {
        MediaApp app=app();
        Job job=new Job("https://example.invalid/test-"+UUID.randomUUID(),"Queue test",Rules.Scope.MAIN,Rules.Kind.VIDEO,720);
        try{
            assertTrue(app.jobs.enqueue(job));
            assertFalse(app.jobs.enqueue(new Job(job.url,job.name,job.scope,job.kind,job.height)));
            app.jobs.transition(job.id,Rules.State.RUNNING,"Testing");
            app.jobs.transition(job.id,Rules.State.INTERRUPTED,"Testing recovery");
            JobStore restored=new JobStore(app,app.diagnostics);
            assertEquals(Rules.State.INTERRUPTED,restored.get(job.id).state);
            app.jobs.transition(job.id,Rules.State.QUEUED,"Retry");
            assertEquals(Rules.State.QUEUED,app.jobs.get(job.id).state);
            app.jobs.transition(job.id,Rules.State.STOPPED,"Test done");
        }finally{
            Job current=app.jobs.get(job.id);
            if(current!=null&&Rules.active(current.state))app.jobs.transition(job.id,Rules.State.STOPPED,"Cleanup");
            app.jobs.removeRecord(job.id);
        }
    }
}
