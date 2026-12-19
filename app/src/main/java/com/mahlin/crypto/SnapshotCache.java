package com.mahlin.crypto;
import android.content.Context;
import android.util.AtomicFile;
import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class SnapshotCache {
    private static AtomicFile file(Context c){return new AtomicFile(new File(c.getFilesDir(),"market-toobit-v271.json"));}
    static Market.Snapshot load(Context c){
        try(FileInputStream in=file(c).openRead()){
            if(in.available()>2*1024*1024)return null;
            Market.Snapshot s=new Gson().fromJson(new InputStreamReader(in,StandardCharsets.UTF_8),Market.Snapshot.class);
            if(s==null||s.rows==null||s.rows.isEmpty()||s.byBase==null||s.received<=0)return null;
            return s;
        }catch(Exception e){return null;}
    }
    static void save(Context c,Market.Snapshot s){
        AtomicFile f=file(c);FileOutputStream out=null;
        try{
            out=f.startWrite();out.write(new Gson().toJson(s).getBytes(StandardCharsets.UTF_8));f.finishWrite(out);
        }catch(Exception e){if(out!=null)f.failWrite(out);}
    }
}
