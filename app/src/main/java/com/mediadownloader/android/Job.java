package com.mediadownloader.android;

import com.mediadownloader.core.Rules;
import org.json.JSONObject;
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
    long updated;

    Job(String url, String name, Rules.Scope scope, Rules.Kind kind, int height) {
        this(UUID.randomUUID().toString(), Rules.validatedUrl(url), Rules.safeName(name),scope,kind,Rules.height(height),
             System.currentTimeMillis(),Rules.State.QUEUED,0,0,"","Waiting",System.currentTimeMillis());
    }
    private Job(String id,String url,String name,Rules.Scope scope,Rules.Kind kind,int height,long created,
                Rules.State state,int progress,int actualHeight,String uri,String detail,long updated) {
        this.id=id; this.url=url; this.name=name; this.scope=scope; this.kind=kind; this.height=height;
        this.created=created; this.state=state; this.progress=progress; this.actualHeight=actualHeight;
        this.uri=uri; this.detail=detail; this.updated=updated;
    }
    Job copy() {
        return new Job(id,url,name,scope,kind,height,created,state,progress,actualHeight,uri,detail,updated);
    }
    String key() { return Rules.duplicateKey(url,scope,kind,height); }
    JSONObject json() throws JSONException {
        return new JSONObject().put("id",id).put("url",url).put("name",name).put("scope",scope.name())
                .put("kind",kind.name()).put("height",height).put("created",created).put("state",state.name())
                .put("progress",progress).put("actualHeight",actualHeight).put("uri",uri)
                .put("detail",detail).put("updated",updated);
    }
    static Job from(JSONObject o) throws JSONException {
        String id=UUID.fromString(o.getString("id")).toString();
        return new Job(id,Rules.validatedUrl(o.getString("url")),Rules.safeName(o.getString("name")),
                Rules.Scope.valueOf(o.getString("scope")),Rules.Kind.valueOf(o.getString("kind")),
                Rules.height(o.getInt("height")),o.getLong("created"),Rules.State.valueOf(o.getString("state")),
                Math.min(100,Math.max(0,o.optInt("progress"))),o.optInt("actualHeight"),
                o.optString("uri"),o.optString("detail"),o.optLong("updated"));
    }
}
