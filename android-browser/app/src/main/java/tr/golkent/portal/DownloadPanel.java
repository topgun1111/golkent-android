package tr.golkent.portal;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.os.*;
import android.net.Uri;
import android.widget.*;
import java.util.*;
final class DownloadPanel {
    private final Activity activity;
    private final DownloadManager manager;
    private final SharedPreferences prefs;
    private final BlobDownloads blobs;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private LinearLayout list;
    private final Map<Long,long[]> samples=new HashMap<>();
    private final Runnable refresh=new Runnable(){public void run(){if(dialog!=null&&dialog.isShowing()){render();handler.postDelayed(this,1000);}}};
    DownloadPanel(Activity a,BlobDownloads blobs){
        activity=a;this.blobs=blobs;manager=(DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);
        prefs=a.getSharedPreferences("download_history",0);
    }
    void register(long id){List<Long> ids=ids();ids.remove(id);ids.add(0,id);while(ids.size()>50)ids.remove(ids.size()-1);save(ids);}
    private List<Long> ids(){List<Long> result=new ArrayList<>();for(String s:prefs.getString("ids","").split(","))try{result.add(Long.parseLong(s));}catch(NumberFormatException ignored){}return result;}
    private void save(List<Long> ids){StringBuilder s=new StringBuilder();for(long id:ids)s.append(id).append(',');prefs.edit().putString("ids",s.toString()).apply();}
    void show(){
        if(dialog!=null&&dialog.isShowing())return;
        ScrollView scroll=new ScrollView(activity);list=new LinearLayout(activity);list.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(16*activity.getResources().getDisplayMetrics().density);list.setPadding(pad,pad,pad,pad);scroll.addView(list);
        dialog=new AlertDialog.Builder(activity).setTitle("İndirme yöneticisi").setView(scroll).setNegativeButton("Kapat",null)
            .setNeutralButton("Sistem indirilenleri",(d,i)->{try{activity.startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));}catch(Exception ignored){}}).create();
        dialog.setOnDismissListener(d->handler.removeCallbacks(refresh));dialog.show();refresh.run();
    }
    void close(){handler.removeCallbacks(refresh);if(dialog!=null)dialog.dismiss();}
    private String bytes(long n){if(n<0)return "?";if(n<1024)return n+" B";if(n<1024*1024)return String.format(java.util.Locale.ROOT,"%.1f KB",n/1024.0);return String.format(java.util.Locale.ROOT,"%.1f MB",n/1048576.0);}
    private String detail(long done,long total,long speed){String s=bytes(done)+" / "+bytes(total);if(speed>0){s+=" · "+bytes(speed)+"/sn";if(total>done)s+=" · "+((total-done)/speed)+" sn";}return s;}
    private void row(String title,String detail,long done,long total,Runnable cancel){
        TextView text=new TextView(activity);text.setText(title+"\n"+detail);text.setPadding(0,10,0,4);list.addView(text);
        if(cancel!=null){ProgressBar p=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);p.setMax(100);p.setIndeterminate(total<=0);if(total>0)p.setProgress((int)Math.min(100,done*100/total));list.addView(p);
            Button b=new Button(activity);b.setText("İptal et");b.setOnClickListener(v->{cancel.run();render();});list.addView(b);}
    }
    private void openButton(Runnable action) {
        Button button = new Button(activity);
        button.setText("Dosyayı aç");
        button.setOnClickListener(v -> action.run());
        list.addView(button);
    }
    private void open(Uri uri, String mime) {
        try {
            if (uri == null || !"content".equals(uri.getScheme())) throw new ActivityNotFoundException();
            activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,
                mime == null ? "application/octet-stream" : mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(activity, "Dosya açılamadı. İndirilenler klasörünü kontrol edin.", Toast.LENGTH_LONG).show();
        }
    }
    private void render(){
        list.removeAllViews();boolean any=false;BlobDownloads.State blob=blobs.state();
        if(blob!=null){any=true;long sec=Math.max(1,(SystemClock.elapsedRealtime()-blob.started())/1000);row(blob.name(),detail(blob.done(),blob.total(),blob.done()/sec),blob.done(),blob.total(),()->blobs.cancel(null));}
        if(blob==null&&blobs.lastResult()!=null){
            any=true;row(blobs.lastResult(),"Web dosyası",0,0,null);
            Uri uri = blobs.completedUri();
            if (uri != null) openButton(() -> open(uri, activity.getContentResolver().getType(uri)));
        }
        for(long id:ids())try(Cursor c=manager.query(new DownloadManager.Query().setFilterById(id))){
            if(c==null||!c.moveToFirst())continue;any=true;
            int status=c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            long done=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),total=c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            String title=c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE));
            long now=SystemClock.elapsedRealtime();long[] prev=samples.put(id,new long[]{done,now});
            long speed=prev==null||now<=prev[1]?0:Math.max(0,(done-prev[0])*1000/(now-prev[1]));
            String state=status==DownloadManager.STATUS_SUCCESSFUL?"Tamamlandı":status==DownloadManager.STATUS_FAILED?"Başarısız ("+c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))+")":status==DownloadManager.STATUS_PAUSED?"Bekliyor":status==DownloadManager.STATUS_PENDING?"Sırada":"İndiriliyor";
            boolean active=status!=DownloadManager.STATUS_SUCCESSFUL&&status!=DownloadManager.STATUS_FAILED;
            row(title,state+" · "+detail(done,total,speed),done,total,active?()->{manager.remove(id);List<Long> ids=ids();ids.remove(id);save(ids);}:null);
            if(status==DownloadManager.STATUS_SUCCESSFUL)
                openButton(() -> open(manager.getUriForDownloadedFile(id), manager.getMimeTypeForDownloadedFile(id)));
        }catch(Exception ignored){}
        if(!any)row("İndirme yok","Yeni indirmeler burada görünecek.",0,0,null);
    }
}
