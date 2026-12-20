package com.mediadownloader.core;
import java.util.*;

/** Explicitly invoked local operations. Output is always a new file. */
public final class ToolPlan {
    public enum Operation { MP4, MKV, WEBM, AVI, COMPRESS, REMUX_MP4, REMUX_MKV, MP3, M4A, FLAC, WAV, CLIP, SYNC_REPAIR, SHIFT_AUDIO, NORMALIZE }
    public final String extension;
    public final boolean audioOnly;
    public final List<String> options;
    private ToolPlan(String ext,boolean audio,List<String> args){extension=ext;audioOnly=audio;options=Collections.unmodifiableList(args);}
    private static void add(List<String> out,String... a){Collections.addAll(out,a);}
    public static ToolPlan create(Operation operation,int quality,int maxSide,double start,double end,double shift){
        Objects.requireNonNull(operation);
        if(quality<0||quality>2)throw new IllegalArgumentException("Invalid quality");
        if(!Arrays.asList(0,480,720,1080,1440,1920).contains(maxSide))throw new IllegalArgumentException("Invalid maximum dimension");
        int crf=new int[]{19,23,29}[quality];String ext;boolean audio=false;ArrayList<String> a=new ArrayList<>();
        switch(operation){
            case MP3: ext="mp3";audio=true;add(a,"-map","0:a:0","-vn","-sn","-dn","-c:a","libmp3lame","-q:a",new String[]{"2","4","6"}[quality]);break;
            case M4A: ext="m4a";audio=true;add(a,"-map","0:a:0","-vn","-sn","-dn","-c:a","aac","-b:a",new String[]{"256k","192k","96k"}[quality]);break;
            case FLAC: ext="flac";audio=true;add(a,"-map","0:a:0","-vn","-sn","-dn","-c:a","flac");break;
            case WAV: ext="wav";audio=true;add(a,"-map","0:a:0","-vn","-sn","-dn","-c:a","pcm_s16le");break;
            case NORMALIZE: ext="m4a";audio=true;add(a,"-map","0:a:0","-vn","-sn","-dn","-af","loudnorm=I=-16:TP=-1.5:LRA=11","-c:a","aac","-b:a","192k");break;
            case REMUX_MP4: case REMUX_MKV:
                ext=operation==Operation.REMUX_MP4?"mp4":"mkv";add(a,"-map","0:V:0","-map","0:a:0?","-c","copy");break;
            case CLIP:
                if(!Double.isFinite(start)||!Double.isFinite(end)||start<0||end<=start||end-start>86400)throw new IllegalArgumentException("Invalid clip time range");
                ext="mp4";add(a,"-ss",String.format(Locale.ROOT,"%.3f",start),"-t",String.format(Locale.ROOT,"%.3f",end-start),
                        "-map","0:V:0","-map","0:a:0?","-c:v","libx264","-preset","veryfast","-crf",String.valueOf(crf),"-pix_fmt","yuv420p","-c:a","aac");break;
            case SYNC_REPAIR:
                ext="mp4";add(a,"-map","0:V:0","-map","0:a:0","-c:v","copy","-c:a","aac","-b:a","192k","-af","aresample=async=1000:first_pts=0","-avoid_negative_ts","make_zero");break;
            case SHIFT_AUDIO:
                if(!Double.isFinite(shift)||Math.abs(shift)>30||Math.abs(shift)<.005)throw new IllegalArgumentException("Shift must be between -30 and +30 seconds");
                ext="mp4";
                String filter=shift>0?String.format(Locale.ROOT,"atrim=start=%.3f,asetpts=PTS-STARTPTS",shift):"adelay="+Math.round(-shift*1000)+":all=1";
                add(a,"-map","0:V:0","-map","0:a:0","-c:v","copy","-c:a","aac","-b:a","192k","-af",filter);break;
            default:
                ext=operation==Operation.COMPRESS?"mp4":operation.name().toLowerCase(Locale.ROOT);
                add(a,"-map","0:V:0","-map","0:a:0?","-sn","-dn");
                int side=operation==Operation.COMPRESS&&maxSide==0?1080:maxSide;
                if(side>0)add(a,"-vf","scale='min("+side+",iw)':'min("+side+",ih)':force_original_aspect_ratio=decrease:force_divisible_by=2");
                else add(a,"-vf","pad=ceil(iw/2)*2:ceil(ih/2)*2");
                if(operation==Operation.WEBM)add(a,"-c:v","libvpx-vp9","-crf",String.valueOf(crf+8),"-b:v","0","-deadline","realtime","-cpu-used","5","-c:a","libopus","-b:a","96k");
                else if(operation==Operation.AVI)add(a,"-c:v","mpeg4","-q:v",new String[]{"3","5","8"}[quality],"-c:a","libmp3lame","-b:a","128k");
                else add(a,"-c:v","libx264","-preset","veryfast","-crf",String.valueOf(operation==Operation.COMPRESS?Math.max(27,crf):crf),"-pix_fmt","yuv420p","-c:a","aac","-b:a","128k");
        }
        if(ext.equals("mp4"))add(a,"-movflags","+faststart");
        return new ToolPlan(ext,audio,a);
    }
}
