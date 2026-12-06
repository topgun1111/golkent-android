package tr.golkent.portal;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.webkit.WebView;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

final class FolderUpload {
    static final int REQUEST=25;
    private static final long MAX_FILE=50L*1024*1024, MAX_TOTAL=128L*1024*1024;
    private static final int MAX_FILES=256, CHUNK=49152;
    private final Activity activity;
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private Session active;
    private boolean pickerOpen;
    interface Reply{void send(JSONObject result);}
    record Entry(Uri uri,String name,String path,String mime,long size){}
    static final class Session {
        final WebView owner;final String request;final Reply choice;
        volatile boolean cancelled;
        final List<Entry> entries=new ArrayList<>();final Set<String> visited=new HashSet<>();
        long total,offset;int current;InputStream stream;
        Session(WebView owner,String request,Reply choice){this.owner=owner;this.request=request;this.choice=choice;}
    }
    FolderUpload(Activity activity){this.activity=activity;}
    void handle(WebView owner,JSONObject msg,Reply reply){
        String action=msg.optString("action"),id=msg.optString("id");
        if(action.equals("folderChoose")){
            if(active!=null||pickerOpen){reply.send(response(id,null,"Başka bir klasör seçimi açık"));return;}
            Session s=new Session(owner,id,reply);active=s;
            try{pickerOpen=true;activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),REQUEST);}
            catch(Exception e){pickerOpen=false;active=null;reply.send(response(id,null,"Klasör seçici açılamadı"));}
            return;
        }
        Session s=active;
        if(s==null||s.owner!=owner||s.cancelled){reply.send(response(id,null,"Klasör seçimi açık değil"));return;}
        if(action.equals("folderEnd")){cancel(owner);reply.send(response(id,null,null));return;}
        if(!action.equals("folderRead")){reply.send(response(id,null,"Bilinmeyen işlem"));return;}
        int index=msg.optInt("index",-1);
        io.execute(()->{
            try{
                if(s.cancelled||index!=s.current||index<0||index>=s.entries.size())throw new IOException("Geçersiz dosya sırası");
                Entry e=s.entries.get(index);
                if(s.stream==null){s.stream=activity.getContentResolver().openInputStream(e.uri());s.offset=0;if(s.stream==null)throw new IOException("Dosya açılamadı");}
                int remaining=(int)Math.min(CHUNK,e.size()-s.offset);
                byte[] buffer=new byte[remaining];int count=0;
                while(count<remaining){int n=s.stream.read(buffer,count,remaining-count);if(n<0)throw new IOException("Dosya boyutu değişti");if(n==0)throw new IOException("Dosya okunamadı");count+=n;}
                s.offset+=count;boolean eof=s.offset==e.size();
                if(eof){if(s.stream.read()!=-1)throw new IOException("Dosya boyutu değişti");closeStream(s);s.current++;}
                JSONObject payload=new JSONObject().put("chunk",android.util.Base64.encodeToString(buffer,android.util.Base64.NO_WRAP)).put("eof",eof);
                deliver(s,reply,response(id,payload,null));
            }catch(Exception e){closeStream(s);deliver(s,reply,response(id,null,"Klasör dosyası okunamadı: "+safeMessage(e)));}
        });
    }
    boolean result(int req,int result,Intent data){
        if(req!=REQUEST)return false;
        pickerOpen=false;Session s=active;
        if(s==null)return true;
        Uri tree=data==null?null:data.getData();
        if(result!=Activity.RESULT_OK||tree==null){active=null;s.choice.send(response(s.request,null,"Klasör seçimi iptal edildi"));return true;}
        if(!"content".equals(tree.getScheme())||tree.getAuthority()==null||tree.getAuthority().startsWith(activity.getPackageName())
                ||!DocumentsContract.isTreeUri(tree)||activity.checkUriPermission(tree,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            active=null;s.choice.send(response(s.request,null,"Klasöre güvenli erişim sağlanamadı"));return true;
        }
        io.execute(()->{
            try{
                String id=DocumentsContract.getTreeDocumentId(tree);
                Uri doc=DocumentsContract.buildDocumentUriUsingTree(tree,id);
                String name="Klasör";
                try(Cursor c=activity.getContentResolver().query(doc,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){
                    if(c!=null&&c.moveToFirst())name=segment(c.getString(0));
                }
                walk(s,tree,id,name,0);
                if(s.entries.isEmpty())throw new IOException("Klasörde dosya bulunamadı");
                JSONArray entries=new JSONArray();
                for(Entry e:s.entries)entries.put(new JSONObject().put("name",e.name()).put("path",e.path()).put("mime",e.mime()).put("size",e.size()));
                deliver(s,s.choice,response(s.request,entries,null));
            }catch(Exception e){
                main.post(()->{if(active==s){active=null;s.cancelled=true;s.choice.send(response(s.request,null,safeMessage(e)));}});
            }
        });
        return true;
    }
    private void walk(Session s,Uri tree,String parent,String path,int depth)throws Exception{
        if(s.cancelled)throw new IOException("İptal edildi");
        if(depth>16||s.visited.size()>1024)throw new IOException("Klasör çok büyük veya derin");
        if(!s.visited.add(parent))return;
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,parent);
        String[] cols={DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE};
        try(Cursor c=activity.getContentResolver().query(children,cols,null,null,null)){
            if(c==null)throw new IOException("Klasör okunamadı");
            while(c.moveToNext()){
                if(s.cancelled)throw new IOException("İptal edildi");
                String id=c.getString(0),name=segment(c.getString(1)),mime=c.getString(2),relative=path+"/"+name;
                if(relative.length()>1000)throw new IOException("Dosya yolu çok uzun");
                if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)){walk(s,tree,id,relative,depth+1);continue;}
                if(c.isNull(3))throw new IOException("Dosya boyutu bilinmiyor");
                long size=c.getLong(3);
                if(size<0||size>MAX_FILE||s.total+size>MAX_TOTAL||s.entries.size()>=MAX_FILES)
                    throw new IOException("Klasör sınırı: 256 dosya, dosya başına 50 MB, toplam 128 MB");
                s.total+=size;s.entries.add(new Entry(DocumentsContract.buildDocumentUriUsingTree(tree,id),name,relative,mime==null?"application/octet-stream":mime,size));
            }
        }
    }
    private static String segment(String s){return FileNames.safe(s);}
    private static String safeMessage(Exception e){String m=e.getMessage();return m==null?"İşlem başarısız":m.substring(0,Math.min(160,m.length()));}
    private static JSONObject response(String id,Object data,String error){
        JSONObject r=new JSONObject();try{r.put("id",id).put("ok",error==null);if(data!=null)r.put("data",data);if(error!=null)r.put("error",error);}catch(Exception ignored){}return r;
    }
    private void deliver(Session s,Reply reply,JSONObject result){main.post(()->{if(active==s&&!s.cancelled)reply.send(result);});}
    private static void closeStream(Session s){if(s.stream!=null)try{s.stream.close();}catch(IOException ignored){}s.stream=null;}
    void cancel(WebView owner){
        Session s=active;if(s==null||(owner!=null&&s.owner!=owner))return;
        active=null;s.cancelled=true;if(!io.isShutdown())io.execute(()->closeStream(s));
    }
    void close(){cancel(null);io.shutdown();}
}
