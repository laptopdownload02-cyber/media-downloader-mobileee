package com.mediadownloader.core;
import java.util.*;
import java.util.regex.*;

/** Timestamp parsing/lookup separated from presentation animations and playback clock. */
public final class Lyrics {
    private static final Pattern STAMP=Pattern.compile("\\[(\\d{1,4}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET=Pattern.compile("(?im)^\\[offset:\\s*([+-]?\\d+)\\]");
    private static final Pattern INLINE=Pattern.compile("<\\d{1,4}:\\d{2}(?:[.:]\\d{1,3})?>");
    public static final class Row {
        public final long atMs; public final String text;
        Row(long atMs,String text){this.atMs=atMs;this.text=text;}
    }
    private Lyrics(){}
    public static List<Row> parse(String value){
        if(value==null||value.length()>1000000)throw new IllegalArgumentException("Lyric file too large");
        long shift=0;
        Matcher off=OFFSET.matcher(value);if(off.find())try{shift=-Math.max(-600000,Math.min(600000,Long.parseLong(off.group(1))));}catch(NumberFormatException ignored){}
        ArrayList<Row> out=new ArrayList<>();
        String[] lines=value.split("\\r?\\n",15001);
        for(int i=0;i<Math.min(lines.length,15000);i++){
            String line=lines[i].replaceFirst("^\\ufeff","").replaceFirst("^\\s+","");
            Matcher stamp=STAMP.matcher(line);int pos=0;ArrayList<Long> timestamps=new ArrayList<>();
            while(stamp.find(pos)&&stamp.start()==pos){
                int minutes=Integer.parseInt(stamp.group(1)),sec=Integer.parseInt(stamp.group(2));
                String frac=stamp.group(3)==null?"":stamp.group(3);
                long ms=minutes*60000L+sec*1000L+Integer.parseInt((frac+"000").substring(0,3));
                if(sec<60)timestamps.add(Math.max(0,ms+shift));pos=stamp.end();
            }
            String text=INLINE.matcher(line.substring(pos)).replaceAll("").trim();
            for(long at:timestamps)out.add(new Row(at,text));
        }
        out.sort(Comparator.comparingLong(row->row.atMs));return Collections.unmodifiableList(out);
    }
    /** Positive manual offset shows lyric earlier; signed value is applied on every frame. */
    public static int active(List<Row> rows,long playbackMs,long offsetMs){
        long at=Math.max(0,playbackMs+Math.max(-600000,Math.min(600000,offsetMs)));
        int lo=0,hi=rows.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(rows.get(mid).atMs<=at)lo=mid+1;else hi=mid;}
        return lo-1;
    }
    public static String reveal(String text,String style,float progress){
        if(text==null||text.isEmpty())return "";
        float p=Math.max(0,Math.min(1,progress));
        if("off".equals(style)||"smooth".equals(style)||p>=1)return text;
        if("words".equals(style)){
            Matcher m=Pattern.compile("\\s*\\S+\\s*").matcher(text);List<String> parts=new ArrayList<>();
            while(m.find())parts.add(m.group());
            if(parts.isEmpty())return text;
            StringBuilder result=new StringBuilder();int n=Math.max(1,Math.min(parts.size(),(int)(p*parts.size())+1));
            for(int i=0;i<n;i++)result.append(parts.get(i));return result.toString();
        }
        int count=text.codePointCount(0,text.length());
        int n=Math.max(1,Math.min(count,(int)(count*p)+1));
        return text.substring(0,text.offsetByCodePoints(0,n));
    }
}
