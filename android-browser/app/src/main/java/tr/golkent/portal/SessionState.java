package tr.golkent.portal;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import java.util.Set;

/** Restore only known GET landing pages. Never persist query strings, tokens or POST bodies. */
final class SessionState {
    private static final String HOME="https://golkent.gamer.gd/portal.php";
    private static final Set<String> PATHS=new java.util.HashSet<>(java.util.Arrays.asList("/portal.php","/index.php","/homework.php","/dosyalar.php","/galeri.php","/coloring.php","/olcek.php","/sozlu_notlari.php","/disiplin.php","/panel.php","/drive.php","/chat/index.php","/ev_dosyalari.php","/repo.php","/repo_coloring.php"));
    private final SharedPreferences prefs;
    record Page(String url,int x,int y){}
    SessionState(Context context){prefs=context.getSharedPreferences("portal_navigation",Context.MODE_PRIVATE);}
    static boolean safe(String url){
        if(url==null)return false;
        try{
            Uri u=Uri.parse(url);
            return "https".equals(u.getScheme())&&"golkent.gamer.gd".equals(u.getHost())
                &&(u.getPort()==-1||u.getPort()==443)&&u.getUserInfo()==null&&u.getEncodedQuery()==null
                &&u.getEncodedFragment()==null&&PATHS.contains(u.getEncodedPath());
        }catch(Exception e){return false;}
    }
    Page read(){
        String url=prefs.getString("page",HOME);
        return safe(url)?new Page(url,Math.max(0,prefs.getInt("x",0)),Math.max(0,prefs.getInt("y",0))):new Page(HOME,0,0);
    }
    void save(String url,int x,int y){
        if(!safe(url)){prefs.edit().remove("page").remove("x").remove("y").apply();return;}
        prefs.edit().putString("page",url).putInt("x",Math.max(0,x)).putInt("y",Math.max(0,y)).apply();
    }
    int zoom(){int value=prefs.getInt("zoom",100);return value>=80&&value<=150?value:100;}
    void setZoom(int value){if(value>=80&&value<=150)prefs.edit().putInt("zoom",value).apply();}
}
