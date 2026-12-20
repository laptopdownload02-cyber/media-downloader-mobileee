package com.mediadownloader.android;

import android.content.Context;
import java.util.*;
/** Exact theme constants from user-owned PC v8.44.66; Android applies the palette natively. */
final class StudioAppearance {
    final boolean dark;final int background,surface,panel,raised,outline,ink,muted,accent;
    private StudioAppearance(boolean dark,int background,int surface,int panel,int raised,int outline,int ink,int muted,int accent){
        this.dark=dark;this.background=background;this.surface=surface;this.panel=panel;this.raised=raised;this.outline=outline;this.ink=ink;this.muted=muted;this.accent=accent;
    }
    private static final Map<String,StudioAppearance> THEMES=new LinkedHashMap<>();
    static {
        THEMES.put("Studio Paper",new StudioAppearance(false,0xfff5f3ee,0xfffffdfa,0xfffffdfa,0xfff0eae6,0xffded7d1,0xff25232a,0xff6c646b,0xffc92e4b));
        THEMES.put("Studio Carbon",new StudioAppearance(true,0xff14161c,0xff1e2028,0xff22242e,0xff2d303c,0xff3b3e4a,0xfff4f2f3,0xffb0acb9,0xffe85a72));
        THEMES.put("Midnight",new StudioAppearance(true,0xff0b1020,0xff10172b,0xff151d36,0xff1e2848,0xff26325a,0xffeef2ff,0xff9fb0d6,0xff5b8cff));
        THEMES.put("Nord",new StudioAppearance(true,0xff232831,0xff2a303b,0xff2f3643,0xff3b4252,0xff3f485a,0xffeceff4,0xffb4bfd2,0xff88c0d0));
        THEMES.put("Dracula",new StudioAppearance(true,0xff1b1c26,0xff21222f,0xff272936,0xff323445,0xff363850,0xfff8f8f2,0xffb5b9d6,0xffbd93f9));
        THEMES.put("Mocha",new StudioAppearance(true,0xff1a1512,0xff211b17,0xff28211c,0xff342b24,0xff3b3028,0xfff5ece4,0xffc2b2a3,0xffe0a370));
        THEMES.put("Forest",new StudioAppearance(true,0xff0e1612,0xff131d18,0xff18241d,0xff213028,0xff27382e,0xffe9f5ee,0xff9db8a8,0xff3fd08f));
        THEMES.put("Sunset",new StudioAppearance(true,0xff1a1118,0xff21151f,0xff291a27,0xff352232,0xff3d2738,0xfffdeff3,0xffcba6b6,0xffff8f66));
        THEMES.put("Night Sky",new StudioAppearance(true,0xff070b1a,0xff0c1226,0xff111a33,0xff1a2547,0xff223058,0xffeaf0ff,0xff9db0d8,0xff8aa4ff));
        THEMES.put("Galaxy",new StudioAppearance(true,0xff0d0818,0xff130c24,0xff1a1131,0xff251a45,0xff2f2255,0xfff5eeff,0xffb8a6dc,0xffc77dff));
        THEMES.put("Aurora",new StudioAppearance(true,0xff06141a,0xff0a1d25,0xff0e2630,0xff15353f,0xff1b414d,0xffe8fbff,0xff8fc0cc,0xff2ee6b6));
        THEMES.put("Sakura",new StudioAppearance(false,0xfffdf3f6,0xffffffff,0xffffffff,0xfffbe8ee,0xfff1d3de,0xff2a1820,0xff8a6674,0xffe0457b));
        THEMES.put("Mint",new StudioAppearance(false,0xffeef8f4,0xffffffff,0xffffffff,0xffe0f1ea,0xffcfe6dc,0xff10231c,0xff5c7a6d,0xff169c6c));
    }
    static String[] names(){return THEMES.keySet().toArray(new String[0]);}
    static StudioAppearance get(String key){return THEMES.getOrDefault(key,THEMES.get("Studio Carbon"));}
    static StudioAppearance of(Context context){return get(((MediaApp)context.getApplicationContext()).settings.theme());}
    static boolean known(String key){return THEMES.containsKey(key);}
}
