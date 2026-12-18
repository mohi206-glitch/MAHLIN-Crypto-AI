package com.mahlin.crypto;
import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

final class WatchSettings {
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("mahlin_settings",Context.MODE_PRIVATE);}
    static List<String> watch(Context c){
        return normalize(prefs(c).getString("watch",android.text.TextUtils.join(",",Market.WATCH)));
    }
    static List<String> normalize(String raw){
        LinkedHashSet<String> out=new LinkedHashSet<>();
        for(String v:raw.split(",")){
            String x=v.trim().toUpperCase(Locale.ROOT);
            if(x.matches("[A-Z0-9]{1,24}")&&out.size()<15)out.add(x);
        }
        return new ArrayList<>(out);
    }
    static boolean toggle(Context c,String base){
        List<String> list=watch(c);
        if(list.contains(base)){list.remove(base);}
        else if(list.size()<15){list.add(base);}
        else return false;
        prefs(c).edit().putString("watch",android.text.TextUtils.join(",",list)).apply();return true;
    }
    static int drop(Context c){return Math.max(3,Math.min(15,prefs(c).getInt("drop",5)));}
}
