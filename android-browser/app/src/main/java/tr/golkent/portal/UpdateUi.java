package tr.golkent.portal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.concurrent.Executors;

final class UpdateUi {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final java.util.concurrent.Executor IO = Executors.newSingleThreadExecutor();
    private static boolean busy;
    private static UpdateClient.Plan plan;
    private static File ready;
    private static String message = "";
    private static int percent = -1;
    private static UpdateUi visible;
    private final Activity activity;
    private AlertDialog dialog;
    private TextView status;
    private ProgressBar progress;
    UpdateUi(Activity activity) { this.activity = activity; }
    void open() {
        if (dialog != null && dialog.isShowing()) return;
        visible = this;
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(20 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(pad,pad,pad,pad);
        status = new TextView(activity); content.addView(status);
        progress = new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100); content.addView(progress);
        dialog = new AlertDialog.Builder(activity).setTitle("Uygulama güncellemesi")
            .setView(content).setNegativeButton("Kapat",null)
            .setNeutralButton("Sürümler",null).setPositiveButton("Kontrol et",null).create();
        dialog.setOnDismissListener(d -> { if(visible==this)visible=null; });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            try { activity.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/topgun1111/golkent-android/releases"))); }
            catch(Exception e) { status.setText("Tarayıcı açılamadı."); }
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (busy) return;
            if (ready!=null) install(); else if (plan!=null) download(); else check();
        });
        render();
        if(!busy && plan==null && ready==null) check();
    }
    void close() { if(dialog!=null)dialog.dismiss(); if(visible==this)visible=null; }
    private static void notifyUi(){if(visible!=null)visible.render();}
    private void render(){
        if(dialog==null||!dialog.isShowing())return;
        String notes = plan==null?"":"\n\n"+plan.version()+"\n"+plan.changelog();
        status.setText(message+notes);
        progress.setVisibility(busy?android.view.View.VISIBLE:android.view.View.GONE);
        progress.setIndeterminate(percent<0);
        if(percent>=0)progress.setProgress(percent);
        android.widget.Button action=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        action.setEnabled(!busy);
        action.setText(ready!=null?"Yükle":plan!=null?"İndir":"Kontrol et");
    }
    private void check(){
        busy=true; plan=null; ready=null; percent=-1; message="Güncelleme kontrol ediliyor…"; notifyUi();
        android.content.Context context=activity.getApplicationContext();
        IO.execute(()->{
            try {
                UpdateClient.Plan p=UpdateClient.check(context);
                MAIN.post(()->{plan=p;busy=false;message=p==null?"Uygulama güncel.":p.patch()!=null?
                    "Kısmi güncelleme hazır: "+p.patch().asset().size()+" bayt":"Tam APK hazır: "+p.full().size()+" bayt";notifyUi();});
            } catch(Exception e) {
                MAIN.post(()->{busy=false;message="Güncelleme bulunamadı veya kontrol başarısız. "+safe(e);notifyUi();});
            }
        });
    }
    private void download(){
        UpdateClient.Plan selected=plan;
        busy=true;percent=0;message=selected.patch()!=null?"Kısmi güncelleme indiriliyor…":"Tam APK indiriliyor…";notifyUi();
        android.content.Context context=activity.getApplicationContext();
        IO.execute(()->{
            UpdateClient.Progress callback=(bytes,total)->{
                int value=(int)Math.min(100,bytes*100/Math.max(1,total));
                MAIN.post(()->{if(percent!=value){percent=value;notifyUi();}});
            };
            try {
                File result;
                try { result=UpdateClient.download(context,selected,selected.patch()!=null,callback); }
                catch(Exception e){
                    if(selected.patch()==null)throw e;
                    MAIN.post(()->{percent=0;message="Kısmi güncelleme başarısız. Tam APK indiriliyor…";notifyUi();});
                    result=UpdateClient.download(context,selected,false,callback);
                }
                final File verified=result;
                MAIN.post(()->{ready=verified;busy=false;message="İmza ve dosya doğrulandı. Yüklemeye hazır.";notifyUi();});
            }catch(Exception e){MAIN.post(()->{busy=false;message="İndirme başarısız: "+safe(e);notifyUi();});}
        });
    }
    private void install(){
        try {
            if(!activity.getPackageManager().canRequestPackageInstalls()){
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+activity.getPackageName())));
                status.setText("Yükleme izni verin, geri dönüp Yükle düğmesine tekrar dokunun.");return;
            }
            Uri uri=FileProvider.getUriForFile(activity,activity.getPackageName()+".updates",ready);
            Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(intent);
        }catch(Exception e){status.setText("Yükleme açılamadı: "+safe(e));}
    }
    private static String safe(Exception e){String m=e.getMessage();return m==null?"Bilinmeyen hata":m.substring(0,Math.min(240,m.length()));}
}
