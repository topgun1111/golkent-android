package tr.golkent.portal;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.webkit.*;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.*;

final class UploadPicker {
    static final int PICK=21, CAPTURE=23, CAMERA_PERMISSION=24;
    private final Activity activity;
    private WebView owner;
    private ValueCallback<Uri[]> callback;
    private File cameraFile;
    private Uri cameraUri;
    private boolean pending;
    UploadPicker(Activity a){
        activity=a;
        File dir=new File(a.getCacheDir(),"camera");
        File[] old=dir.listFiles();
        if(old!=null)for(File f:old)if(f.isFile()&&System.currentTimeMillis()-f.lastModified()>86400000L)f.delete();
    }
    boolean choose(WebView w,ValueCallback<Uri[]> cb,WebChromeClient.FileChooserParams params){
        if(pending||callback!=null){cb.onReceiveValue(null);toast("Başka bir dosya seçimi açık.");return true;}
        owner=w;callback=cb;
        int mode=params.getMode();
        if(mode==3){finish(null);toast("Bu dosya seçimi desteklenmiyor.");return true;}
        if(mode==2){finish(null);toast("Klasör seçimi için sayfadaki Klasör Seç düğmesini kullanın.");return true;}
        boolean multiple=mode==WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;
        String[] types=normalize(params.getAcceptTypes());
        boolean image=!multiple&&Arrays.stream(types).anyMatch(t->t.startsWith("image/")||t.equals("*/*"));
        if(image){
            new AlertDialog.Builder(activity).setTitle("Dosya seçimi")
                .setItems(new String[]{"Dosyalar / Galeri","Kamera"},(d,i)->{if(callback==null)return;if(i==0)files(types,multiple);else camera();})
                .setOnCancelListener(d->finish(null)).show();
        }else files(types,multiple);
        return true;
    }
    static String[] normalize(String[] raw){
        LinkedHashSet<String> values=new LinkedHashSet<>();
        if(raw!=null)for(String item:raw)if(item!=null)for(String part:item.split(",")){
            String value=part.trim().toLowerCase(Locale.ROOT);
            if(value.startsWith(".")){
                String resolved=MimeTypeMap.getSingleton().getMimeTypeFromExtension(value.substring(1));
                value=resolved==null?"*/*":resolved;
            }
            if(value.matches("[a-z0-9.+_*-]+/[a-z0-9.+_*-]+"))values.add(value);
        }
        if(values.isEmpty()||values.contains("*/*"))return new String[]{"*/*"};
        return values.toArray(new String[0]);
    }
    private void files(String[] types,boolean multiple){
        try{
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setType(types.length==1?types[0]:"*/*");
            if(types.length>1)intent.putExtra(Intent.EXTRA_MIME_TYPES,types);
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple);
            pending=true;activity.startActivityForResult(intent,PICK);
        }catch(Exception e){pending=false;finish(null);toast("Dosya seçici açılamadı.");}
    }
    private void camera(){
        if(activity.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            pending=true;activity.requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA_PERMISSION);return;
        }
        launchCamera();
    }
    private void launchCamera(){
        try{
            File dir=new File(activity.getCacheDir(),"camera");if(!dir.isDirectory()&&!dir.mkdirs())throw new java.io.IOException();
            cameraFile=File.createTempFile("photo-",".jpg",dir);
            cameraUri=FileProvider.getUriForFile(activity,activity.getPackageName()+".updates",cameraFile);
            Intent intent=new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,cameraUri);
            intent.setClipData(ClipData.newRawUri("photo",cameraUri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            pending=true;activity.startActivityForResult(intent,CAPTURE);
        }catch(Exception e){pending=false;deleteCamera();finish(null);toast("Kamera açılamadı.");}
    }
    boolean permission(int req,int[] results){
        if(req!=CAMERA_PERMISSION)return false;
        pending=false;
        if(callback!=null&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)launchCamera();
        else{finish(null);toast("Kamera izni verilmedi.");}
        return true;
    }
    boolean result(int req,int result,Intent data){
        if(req!=PICK&&req!=CAPTURE)return false;
        pending=false;
        if(req==CAPTURE){
            Uri uri=cameraUri;File file=cameraFile;
            if(uri!=null)activity.revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if(callback!=null&&result==Activity.RESULT_OK&&file!=null&&file.length()>0){
                cameraUri=null;cameraFile=null;finish(new Uri[]{uri});
            }else{deleteCamera();finish(null);}
            return true;
        }
        if(callback==null)return true;
        Uri[] selected=WebChromeClient.FileChooserParams.parseResult(result,data);
        if(selected==null||selected.length==0){finish(null);return true;}
        if(selected.length>512){toast("En fazla 512 dosya seçilebilir.");finish(null);return true;}
        for(Uri uri:selected)if(!allowed(uri)){toast("Seçilen dosyaya güvenli erişim sağlanamadı.");finish(null);return true;}
        finish(selected);return true;
    }
    private boolean allowed(Uri u){
        if(u==null||!"content".equals(u.getScheme())||u.getAuthority()==null||u.getAuthority().startsWith(activity.getPackageName()))return false;
        return activity.checkUriPermission(u,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)==PackageManager.PERMISSION_GRANTED;
    }
    private void finish(Uri[] uris){ValueCallback<Uri[]> cb=callback;callback=null;owner=null;if(cb!=null)cb.onReceiveValue(uris);}
    void cancel(WebView w){if(owner==w||w==null)finish(null);}
    private void deleteCamera(){if(cameraFile!=null)cameraFile.delete();cameraFile=null;cameraUri=null;}
    void close(){cancel(null);deleteCamera();}
    private void toast(String s){android.widget.Toast.makeText(activity,s,android.widget.Toast.LENGTH_LONG).show();}
}
