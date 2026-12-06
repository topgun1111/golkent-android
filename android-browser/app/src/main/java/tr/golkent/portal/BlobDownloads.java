package tr.golkent.portal;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import org.json.JSONObject;
import java.io.*;
import java.util.concurrent.*;

final class BlobDownloads {
    private final Context context;
    private final SharedPreferences prefs;
    private static final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private Object owner;
    private Uri uri;
    private OutputStream stream;
    private long total,done,started;
    private String name;
    private volatile State state;
    private volatile String lastResult;
    private volatile Uri completedUri;
    record State(String name,long total,long done,long started){}
    interface Reply {void send(JSONObject result);}
    BlobDownloads(Context c){
        context=c.getApplicationContext();prefs=context.getSharedPreferences("pending_blob",0);
        io.execute(()->{
            String old=prefs.getString("uri",null);
            if(old!=null)try{
                Uri u=Uri.parse(old);
                try(android.database.Cursor cursor=context.getContentResolver().query(u,new String[]{MediaStore.Downloads.IS_PENDING},null,null,null)){
                    if(cursor!=null&&cursor.moveToFirst()&&cursor.getInt(0)==1)context.getContentResolver().delete(u,null,null);
                }
                prefs.edit().remove("uri").commit();
            }catch(Exception ignored){}
        });
    }
    State state(){return state;}
    String lastResult(){return lastResult;}
    Uri completedUri(){return completedUri;}
    void execute(Object source,JSONObject req,Reply reply){
        io.execute(()->{
            JSONObject result=new JSONObject();
            try{
                switch(req.getString("action")){
                    case "begin":
                        if(owner!=null)throw new IOException("Başka bir indirme sürüyor");
                        total=req.getLong("size");if(total<0||total>256L*1024*1024)throw new IOException("Dosya 256 MB sınırını aşıyor");
                        owner=source;lastResult=null;completedUri=null;done=0;started=SystemClock.elapsedRealtime();name=FileNames.safe(req.optString("name","dosya"));
                        String mime=req.optString("mime","application/octet-stream");
                        if(!mime.matches("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+"))mime="application/octet-stream";
                        ContentValues cv=new ContentValues();cv.put(MediaStore.Downloads.DISPLAY_NAME,name);cv.put(MediaStore.Downloads.MIME_TYPE,mime);
                        cv.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);cv.put(MediaStore.Downloads.IS_PENDING,1);
                        uri=context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv);
                        if(uri==null)throw new IOException("Dosya oluşturulamadı");
                        if(!prefs.edit().putString("uri",uri.toString()).commit())throw new IOException("İndirme kaydı oluşturulamadı");
                        stream=context.getContentResolver().openOutputStream(uri);if(stream==null)throw new IOException("Dosya açılamadı");
                        publish();break;
                    case "chunk":
                        require(source);String encoded=req.getString("data");if(encoded.length()>65536)throw new IOException("Geçersiz veri");
                        byte[] bytes=android.util.Base64.decode(encoded,android.util.Base64.DEFAULT);
                        if(done+bytes.length>total)throw new IOException("Dosya boyutu hatalı");
                        stream.write(bytes);done+=bytes.length;publish();break;
                    case "finish":
                        require(source);if(done!=total)throw new IOException("Eksik dosya");
                        stream.close();stream=null;ContentValues complete=new ContentValues();complete.put(MediaStore.Downloads.IS_PENDING,0);
                        if(context.getContentResolver().update(uri,complete,null,null)!=1)throw new IOException("Dosya tamamlanamadı");
                        completedUri=uri;uri=null;String finished=name;lastResult=finished+" — Tamamlandı";clear();ui.post(()->android.widget.Toast.makeText(context,"İndirildi: "+finished,android.widget.Toast.LENGTH_LONG).show());break;
                    case "abort":if(owner==source){lastResult=name+" — İptal edildi";abort();}break;
                    default:throw new IOException("Bilinmeyen işlem");
                }
                result.put("ok",true);
            }catch(Exception e){
                if(owner==source){lastResult=name+" — Başarısız";abort();}
                try{result.put("ok",false);result.put("error",e.getMessage()==null?"İndirme başarısız":e.getMessage());}catch(Exception ignored){}
            }
            try{result.put("id",req.optString("id"));}catch(Exception ignored){}
            ui.post(()->reply.send(result));
        });
    }
    private void require(Object source)throws IOException{if(owner!=source||stream==null)throw new IOException("İndirme iptal edildi veya açık değil");}
    private void publish(){state=new State(name,total,done,started);}
    void cancel(Object source){io.execute(()->{if(owner!=null&&(source==null||source==owner)){lastResult=name+" — İptal edildi";abort();}});}
    void close(){cancel(null);}
    private void abort(){
        if(stream!=null)try{stream.close();}catch(IOException ignored){}
        stream=null;
        if(uri!=null)try{context.getContentResolver().delete(uri,null,null);}catch(Exception ignored){}
        uri=null;clear();
    }
    private void clear(){owner=null;state=null;name=null;total=done=0;prefs.edit().remove("uri").commit();}
}
