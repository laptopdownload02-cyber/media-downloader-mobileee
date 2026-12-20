package com.mediadownloader.android;

import com.mediadownloader.core.Rules;
import org.json.JSONObject;
import org.json.JSONArray;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import java.util.UUID;

final class Job {
    final String id, url, name;
    final Rules.Scope scope;
    final Rules.Kind kind;
    final int height;
    final long created;
    Rules.State state;
    int progress;
    int actualHeight;
    String uri, detail;
    List<String> mediaUris=new ArrayList<>(),sidecarUris=new ArrayList<>();
    long updated;
    DesktopOptions options=new DesktopOptions();
    boolean requiresAudio=true;

    Job(String url, String name, Rules.Scope scope, Rules.Kind kind, int height) {
        this(UUID.randomUUID().toString(), Rules.validatedUrl(url), Rules.safeName(name),scope,kind,Rules.height(height),
             System.currentTimeMillis(),Rules.State.QUEUED,0,0,"","Waiting",System.currentTimeMillis());
    }
    private Job(String id,String url,String name,Rules.Scope scope,Rules.Kind kind,int height,long created,
                Rules.State state,int progress,int actualHeight,String uri,String detail,long updated) {
        this.id=id; this.url=url; this.name=name; this.scope=scope; this.kind=kind; this.height=height;
        this.created=created; this.state=state; this.progress=progress; this.actualHeight=actualHeight;
        this.uri=uri; this.detail=detail; this.updated=updated;
        if(!uri.isEmpty())mediaUris.add(uri);
    }
    Job copy() {
        Job copy=new Job(id,url,name,scope,kind,height,created,state,progress,actualHeight,uri,detail,updated);
        copy.mediaUris=new ArrayList<>(mediaUris);copy.sidecarUris=new ArrayList<>(sidecarUris);copy.options=new DesktopOptions(options.data);copy.requiresAudio=requiresAudio;return copy;
    }
    String key() { return Rules.duplicateKey(url,scope,kind,height); }
    JSONObject json() throws JSONException {
        return new JSONObject().put("id",id).put("url",url).put("name",name).put("scope",scope.name())
                .put("kind",kind.name()).put("height",height).put("created",created).put("state",state.name())
                .put("progress",progress).put("actualHeight",actualHeight).put("uri",uri)
                .put("detail",detail).put("updated",updated).put("mediaUris",new JSONArray(mediaUris)).put("desktopOptions",options.data).put("requiresAudio",requiresAudio).put("sidecarUris",new JSONArray(sidecarUris));
    }
    static Job from(JSONObject o) throws JSONException {
        String id=UUID.fromString(o.getString("id")).toString();
        Job job=new Job(id,Rules.validatedUrl(o.getString("url")),Rules.safeName(o.getString("name")),
                Rules.Scope.valueOf(o.getString("scope")),Rules.Kind.valueOf(o.getString("kind")),
                Rules.height(o.getInt("height")),o.getLong("created"),Rules.State.valueOf(o.getString("state")),
                Math.min(100,Math.max(0,o.optInt("progress"))),o.optInt("actualHeight"),
                o.optString("uri"),o.optString("detail"),o.optLong("updated"));
        job.options=new DesktopOptions(o.optJSONObject("desktopOptions"));job.requiresAudio=o.optBoolean("requiresAudio",true);
        JSONArray list=o.optJSONArray("mediaUris");
        if(list!=null){job.mediaUris.clear();for(int i=0;i<Math.min(500,list.length());i++){
            String uri=list.optString(i);if(uri.startsWith("content://media/"))job.mediaUris.add(uri);
        }}
        JSONArray sidecars=o.optJSONArray("sidecarUris");if(sidecars!=null)for(int i=0;i<Math.min(40,sidecars.length());i++){String uri=sidecars.optString(i);if(uri.startsWith("content://media/"))job.sidecarUris.add(uri);}
        return job;
    }
}
