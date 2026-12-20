package com.mediadownloader.android;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;

final class CancelToken {
    private final AtomicBoolean stopped=new AtomicBoolean();
    private final AtomicBoolean aborted=new AtomicBoolean();
    private File marker;
    private CancelToken finalizer;
    boolean stopped(){return stopped.get();}
    synchronized void attach(File path)throws IOException{
        marker=path;if(stopped())touch(path);
    }
    synchronized void detach(File path){if(path.equals(marker))marker=null;}
    synchronized void stop(){stopped.set(true); if(marker!=null)try{touch(marker);}catch(IOException ignored){}}
    synchronized void abort(){aborted.set(true);stop();if(finalizer!=null)finalizer.stop();}
    synchronized CancelToken finalization(){
        finalizer=new CancelToken();if(aborted.get())finalizer.stop();return finalizer;
    }
    private static void touch(File f)throws IOException{if(!f.exists()&&!f.createNewFile())throw new IOException("Cancellation marker unavailable");}
}
