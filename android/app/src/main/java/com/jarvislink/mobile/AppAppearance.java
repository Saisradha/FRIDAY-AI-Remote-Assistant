package com.jarvislink.mobile;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import java.util.ArrayList;

/** Instance-local UI bindings; applying a palette never recreates an Activity or a session. */
final class AppAppearance {
    private static final String PREFS = "friday_appearance";
    private static final String KEY = "mode";
    enum Mode {
        SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark");
        final String display;
        Mode(String display) { this.display = display; }
    }
    interface Binding { void paint(Palette palette); }
    static final class Palette {
        final boolean dark;
        Palette(boolean dark) { this.dark = dark; }
        int map(int color) {
            if(!dark) return color;
            switch(color) {
                case 0xffedf2ff: case 0xffedf0ff: return 0xff14182f;
                case 0xfffbfbff: case 0xfffafbff: return 0xff0e1627;
                case 0xffe1f8f4: case 0xffdef7f3: return 0xff102c32;
                case 0xffe7e9ff: return 0xff262a52;
                case 0xfff6f8ff: return 0xff192537;
                case 0xffd5f7f3: return 0xff1a3f43;
                case 0xfff2f6fd: case 0xfff0f6fc: return 0xff131f31;
                case 0xff142440: return 0xffedf4ff;
                case 0xff51627b: case 0xff5e6d86: return 0xffb8c8dd;
                case 0xff086e68: return 0xff8beadd;
                case 0xffab4627: return 0xffffb298;
                case 0xffecf3fa: return 0xff24324a;
                case 0xffeaf0fa: case 0xffe8effc: return 0xff263550;
                case 0xf7ffffff: case 0xfaffffff: return 0xff1d2840;
                case 0xffe1e8ff: return 0xff303e65;
                case 0xffd8e4f3: return 0xff394d69;
                case 0xffe3f5f0: case 0xffdef5f0: return 0xff193d41;
                case 0xff156860: case 0xff246676: return 0xff9aeddf;
                case 0x1c32688d: return 0x33a9d5ff;
                default: return color;
            }
        }
        int[] map(int a, int b, int c) { return new int[]{map(a),map(b),map(c)}; }
        int button() { return dark ? 0xff245850 : 0xff086e68; }
        int buttonOutline() { return dark ? 0xff283754 : 0xffe8effc; }
        int surface() { return dark ? 0xff1b2741 : 0xfff4f8ff; }
        int ink() { return dark ? 0xffedf4ff : 0xff142440; }
        int soft() { return dark ? 0xffb8c8dd : 0xff51627b; }
    }
    private AppAppearance() {}
    static Mode read(Context context) {
        try { return Mode.valueOf(context.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
            .getString(KEY,Mode.SYSTEM.name())); }
        catch (IllegalArgumentException | NullPointerException e) { return Mode.SYSTEM; }
    }
    static void save(Context context, Mode mode) {
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(KEY,mode.name()).apply();
    }
    static boolean effectiveDark(Mode mode, int uiMode) {
        return mode==Mode.DARK || (mode==Mode.SYSTEM &&
            (uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
    }
    static Palette palette(Context c) {
        return new Palette(effectiveDark(read(c),c.getResources().getConfiguration().uiMode));
    }
    static int color(Context c, int light) { return palette(c).map(light); }
    static int activityTheme(Context c) {
        return palette(c).dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar;
    }
    static void bind(View v, Binding action) {
        Object tag=v.getTag();
        ArrayList<Binding> edits;
        if(tag instanceof AppearanceBindings) edits=((AppearanceBindings)tag).edits;
        else { AppearanceBindings refs=new AppearanceBindings(); v.setTag(refs); edits=refs.edits; }
        edits.add(action);
        action.paint(palette(v.getContext()));
    }
    private static final class AppearanceBindings { final ArrayList<Binding> edits = new ArrayList<>(); }
    static void apply(Window window) {
        if(window==null)return;
        View decor=window.getDecorView();
        Palette p=palette(decor.getContext());
        visit(decor,p);
        WindowInsetsController bars=window.getInsetsController();
        if(bars!=null) {
            int light=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            bars.setSystemBarsAppearance(p.dark?0:light,light);
        }
    }
    private static void visit(View view, Palette p) {
        Object tag=view.getTag();
        if(tag instanceof AppearanceBindings)
            for(Binding binding:((AppearanceBindings)tag).edits)binding.paint(p);
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)visit(group.getChildAt(i),p);
        }
    }
}
