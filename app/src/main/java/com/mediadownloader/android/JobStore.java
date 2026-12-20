package com.mediadownloader.android;

import android.content.Context;
import android.util.AtomicFile;
import com.mediadownloader.core.Rules;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Persist state before announcing it; progress is coalesced and only checkpointed periodically. */
final class JobStore {
    private final AtomicFile disk;
    private final Diagnostics diagnostics;
    private final ArrayList<Job> jobs=new ArrayList<>();
    private final CopyOnWriteArrayList<Runnable> listeners=new CopyOnWriteArrayList<>();
    private long lastProgressWrite;
    private boolean healthy=true;
    JobStore(Context c,Diagnostics d) {
        disk=new AtomicFile(new File(c.getFilesDir(),"queue.json")); diagnostics=d;
        load();
    }
    private synchronized void load(){
        try {
            byte[] data=disk.readFully();
            JSONArray entries=new JSONObject(new String(data,StandardCharsets.UTF_8)).getJSONArray("jobs");
            for(int i=0;i<entries.length();i++){
                Job j=Job.from(entries.getJSONObject(i));
                if(j.state==Rules.State.RUNNING || j.state==Rules.State.STOPPING) {
                    j.state=Rules.State.INTERRUPTED;j.detail="Interrupted. Review saved staging before retry.";j.updated=System.currentTimeMillis();
                }
                jobs.add(j);
            }
            // Mark interrupted jobs persistently; atomic write prevents torn state.
            persist();
        } catch(FileNotFoundException empty) {
            diagnostics.event("queue.new");
        } catch(Exception error) {
            jobs.clear(); healthy=false; diagnostics.event("queue.read_failed");
            // Refuse future writes rather than silently destroying an unreadable queue.
        }
    }
    synchronized boolean healthy(){return healthy;}
    private void persist() throws IOException {
        if(!healthy) throw new IOException("Queue storage needs recovery");
        FileOutputStream out=null;
        try{
            JSONArray entries=new JSONArray();
            for(Job job:jobs) entries.put(job.json());
            byte[] data=new JSONObject().put("schema",1).put("jobs",entries).toString().getBytes(StandardCharsets.UTF_8);
            out=disk.startWrite();out.write(data);disk.finishWrite(out);out=null;
        } catch(Exception ex) {
            if(out!=null) disk.failWrite(out);
            diagnostics.event("queue.write_failed");
            throw new IOException("Could not save queue",ex);
        }
    }
    synchronized List<Job> list(){
        ArrayList<Job> copy=new ArrayList<>();
        for(Job j:jobs)copy.add(j.copy());
        return copy;
    }
    synchronized Job get(String id) {Job j=find(id);return j==null?null:j.copy();}
    private Job find(String id){for(Job j:jobs)if(j.id.equals(id))return j;return null;}
    void subscribe(Runnable r){listeners.add(r);}
    void unsubscribe(Runnable r){listeners.remove(r);}
    private void changed(){for(Runnable r:listeners)try{r.run();}catch(RuntimeException ignored){}}
    synchronized boolean enqueue(Job j) throws IOException {
        if(!healthy)throw new IOException("Queue storage needs recovery");
        for(Job prior:jobs){
            if(!Rules.mediaIdentity(prior.url).equals(Rules.mediaIdentity(j.url))||prior.kind!=j.kind)continue;
            if(j.kind==Rules.Kind.LIVE&&Rules.active(prior.state))return false;
            if(prior.scope!=j.scope)continue;
            if(Rules.active(prior.state)&&prior.key().equals(j.key()))return false;
            if(prior.state!=Rules.State.COMPLETE)continue;
            // Match the desktop: new live sessions are allowed by default.
            if(j.kind==Rules.Kind.LIVE){if(j.options.enabled("dupLiveHistory"))return false;continue;}
            if(j.kind==Rules.Kind.VIDEO&&j.height>0&&prior.actualHeight!=j.height)continue;
            if(j.kind==Rules.Kind.AUDIO){
                String oldFormat=prior.options.enabled("musicStudio")?prior.options.string("musicFormat"):prior.options.string("audioFormat");
                String newFormat=j.options.enabled("musicStudio")?j.options.string("musicFormat"):j.options.string("audioFormat");
                if(!oldFormat.equalsIgnoreCase(newFormat))continue;
            }
            return false;
        }
        jobs.add(j.copy());
        try{persist();}catch(IOException e){jobs.remove(jobs.size()-1);throw e;}
        changed();return true;
    }
    synchronized Job claimNext() throws IOException{
        for(Job job:jobs)if(job.state==Rules.State.QUEUED){
            transition(job.id,Rules.State.RUNNING,"Starting");return job.copy();
        }
        return null;
    }
    synchronized void transition(String id,Rules.State state,String detail)throws IOException{
        Job j=find(id);
        if(j==null||!Rules.canTransition(j.state,state))return;
        Job previous=j.copy();
        j.state=state;j.detail=detail;j.updated=System.currentTimeMillis();
        if(state==Rules.State.QUEUED){j.progress=0;j.actualHeight=0;j.uri="";j.mediaUris.clear();j.sidecarUris.clear();}
        try{persist();}catch(IOException e){jobs.set(jobs.indexOf(j),previous);throw e;}
        changed();
    }
    synchronized void progress(String id,int percent,String detail){
        Job j=find(id);
        if(j==null||j.state!=Rules.State.RUNNING)return;
        int next=Math.min(99,Math.max(0,percent));
        if(j.progress==next && j.detail.equals(detail))return;
        j.progress=next;j.detail=detail;j.updated=System.currentTimeMillis();
        long now=System.currentTimeMillis();
        if(now-lastProgressWrite>=5000){
            try{persist();lastProgressWrite=now;}catch(IOException ignored){}
        }
        changed();
    }
    synchronized void complete(String id,String uri,int actualHeight)throws IOException{complete(id,uri,actualHeight,Collections.emptyList());}
    synchronized void complete(String id,String uri,int actualHeight,List<String> sidecars)throws IOException{
        Job j=find(id);
        if(j==null||!Rules.canTransition(j.state,Rules.State.COMPLETE))throw new IOException("Invalid completion");
        Job previous=j.copy();
        j.state=Rules.State.COMPLETE;j.uri=uri;j.mediaUris=new ArrayList<>(Arrays.asList(uri));j.actualHeight=actualHeight;j.progress=100;
        j.sidecarUris=new ArrayList<>(sidecars);j.detail="Saved and verified"+(sidecars.isEmpty()?"":" • "+sidecars.size()+" companion files");j.updated=System.currentTimeMillis();
        try{persist();}catch(IOException e){jobs.set(jobs.indexOf(j),previous);throw e;}
        changed();
    }
    synchronized void completeGallery(String id,List<String> uris)throws IOException{
        Job j=find(id);
        if(j==null||uris==null||uris.isEmpty()||uris.size()>500||!Rules.canTransition(j.state,Rules.State.COMPLETE))
            throw new IOException("Invalid gallery completion");
        Job previous=j.copy();
        j.mediaUris=new ArrayList<>(uris);j.uri=uris.get(0);j.state=Rules.State.COMPLETE;j.progress=100;
        j.detail=uris.size()+" images saved and verified";j.updated=System.currentTimeMillis();
        try{persist();}catch(IOException e){jobs.set(jobs.indexOf(j),previous);throw e;}
        changed();
    }
    synchronized void relink(String id,String uri,int verifiedHeight)throws IOException{
        Job j=find(id);
        if(j==null||j.state!=Rules.State.COMPLETE||j.kind==Rules.Kind.IMAGE||uri==null||!uri.startsWith("content://"))throw new IOException("Invalid relink");
        Job before=j.copy();j.uri=uri;j.mediaUris=new ArrayList<>(Arrays.asList(uri));j.actualHeight=verifiedHeight;
        j.detail="Relinked and verified";j.updated=System.currentTimeMillis();
        try{persist();}catch(IOException e){jobs.set(jobs.indexOf(j),before);throw e;}changed();
    }
    synchronized void removeRecord(String id)throws IOException{
        Job j=find(id);if(j==null||Rules.active(j.state))return;
        int idx=jobs.indexOf(j);jobs.remove(idx);
        try{persist();}catch(IOException e){jobs.add(idx,j);throw e;}
        changed();
    }
}
