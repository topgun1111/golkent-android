package tr.golkent.portal;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import androidx.webkit.*;
import org.json.JSONObject;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {
    private static final String ORIGIN="https://golkent.gamer.gd";
    private static final String HOME=ORIGIN+"/portal.php";
    private static final int PICK=21, CAMERA=22;
    private static final long MAX_EXPORT=256L*1024*1024;
    private FrameLayout frame;
    private LinearLayout browserRoot;
    private View fullScreen;
    private WebChromeClient.CustomViewCallback fullScreenCallback;
    private SessionState sessions;
    private String restoringUrl;
    private int restoringX, restoringY;
    private UpdateUi updateUi;
    private ProgressBar progress;
    private TextView status;
    private final ArrayDeque<WebView> pages=new ArrayDeque<>();
    private ValueCallback<Uri[]> chooser;
    private PermissionRequest camera;
    private String bridgeScript;
    private boolean documentStart;
    private Uri pendingUri;
    private OutputStream pendingStream;
    private WebView pendingOwner;
    private long expected, written;
    private String pendingName;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        updateUi=new UpdateUi(this);
        sessions=new SessionState(this);
        getWindow().setStatusBarColor(Color.rgb(23,58,89));
        getWindow().setNavigationBarColor(Color.rgb(23,58,89));
        try(InputStream in=getAssets().open("bridge.js")) {
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] b=new byte[4096]; int n; while((n=in.read(b))!=-1) out.write(b,0,n);
            bridgeScript=out.toString("UTF-8");
        } catch(IOException e){ bridgeScript=""; }
        LinearLayout root=new LinearLayout(this); browserRoot=root; root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        LinearLayout bar=new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.rgb(23,58,89)); bar.setPadding(dp(4),0,dp(4),0);
        addButton(bar,"‹","Geri",v->goBack());
        addButton(bar,"⌂","Ana sayfa",v->current().loadUrl(HOME));
        status=new TextView(this); status.setText("Gölkent"); status.setTextColor(Color.WHITE);
        status.setTextSize(16); status.setSingleLine(true); status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(status,new LinearLayout.LayoutParams(0,dp(46),1)); status.setGravity(Gravity.CENTER_VERTICAL);
        addButton(bar,"↻","Yenile",v->current().reload());
        addButton(bar,"⋮","Diğer",v->menu(v));
        root.addView(bar);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); progress.setMax(100);
        root.addView(progress,new LinearLayout.LayoutParams(-1,dp(3)));
        frame=new FrameLayout(this); root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        WebView w=makeWebView(); show(w);
        SessionState.Page page=sessions.read();
        restoringUrl=page.url(); restoringX=page.x(); restoringY=page.y();
        if(saved!=null){
            String candidate=saved.getString("portal.safe.url");
            if(SessionState.safe(candidate)){restoringUrl=candidate;restoringX=saved.getInt("portal.scroll.x");restoringY=saved.getInt("portal.scroll.y");}
        }
        w.loadUrl(restoringUrl==null?HOME:restoringUrl);
    }
    private int dp(float n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private void addButton(LinearLayout bar,String text,String desc,View.OnClickListener click){
        TextView b=new TextView(this); b.setText(text); b.setTextSize(24); b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER); b.setContentDescription(desc); b.setOnClickListener(click);
        bar.addView(b,new LinearLayout.LayoutParams(dp(44),dp(48)));
    }
    private WebView current(){return pages.peekLast();}
    private boolean trusted(Uri u){return u!=null && "https".equalsIgnoreCase(u.getScheme()) && "golkent.gamer.gd".equalsIgnoreCase(u.getHost()) && (u.getPort()==-1||u.getPort()==443) && u.getUserInfo()==null;}
    private boolean trusted(String s){try{return trusted(Uri.parse(s));}catch(Exception e){return false;}}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void external(Uri u){
        if(u==null)return;
        String scheme=u.getScheme();
        if(!Arrays.asList("https","http","mailto","tel","geo").contains(scheme)) {toast("Bağlantı türü desteklenmiyor");return;}
        try{startActivity(new Intent(Intent.ACTION_VIEW,u));}catch(ActivityNotFoundException e){toast("Bağlantıyı açacak uygulama yok");}
    }
    private void menu(View anchor){
        PopupMenu p=new PopupMenu(this,anchor);
        p.getMenu().add("İleri").setEnabled(current().canGoForward()).setOnMenuItemClickListener(i->{current().goForward();return true;});
        p.getMenu().add("Metin boyutu").setOnMenuItemClickListener(i->{chooseTextZoom();return true;});
        p.getMenu().add("Güncellemeleri kontrol et").setOnMenuItemClickListener(i->{updateUi.open();return true;});
        p.getMenu().add("Tarayıcıda aç").setOnMenuItemClickListener(i->{external(Uri.parse(current().getUrl()==null?HOME:current().getUrl()));return true;});
        p.getMenu().add("Bağlantıyı paylaş").setOnMenuItemClickListener(i->{String url=current().getUrl(); if(url!=null){Intent s=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url);startActivity(Intent.createChooser(s,"Paylaş"));}return true;});
        p.getMenu().add("Yazdır / PDF").setOnMenuItemClickListener(i->{print(current());return true;});
        p.getMenu().add("İndirilenler").setOnMenuItemClickListener(i->{try{startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));}catch(Exception e){toast("Dosyalar uygulamasından İndirilenler klasörünü açın");}return true;});
        p.show();
    }
    private void chooseTextZoom(){
        int[] values={80,90,100,110,125,150};
        String[] labels={"%80","%90","%100","%110","%125","%150"};
        int selected=2;for(int i=0;i<values.length;i++)if(values[i]==sessions.zoom())selected=i;
        new android.app.AlertDialog.Builder(this).setTitle("Metin boyutu").setSingleChoiceItems(labels,selected,(d,i)->{
            sessions.setZoom(values[i]);for(WebView w:pages)w.getSettings().setTextZoom(values[i]);d.dismiss();
        }).setNegativeButton("Kapat",null).show();
    }
    private void showFullScreen(View v,WebChromeClient.CustomViewCallback callback){
        if(fullScreen!=null){callback.onCustomViewHidden();return;}
        fullScreen=v;fullScreenCallback=callback;
        frame.addView(v,new FrameLayout.LayoutParams(-1,-1));v.setBackgroundColor(Color.BLACK);
        browserRoot.getChildAt(0).setVisibility(View.GONE);progress.setVisibility(View.GONE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    private void hideFullScreen(){
        if(fullScreen==null)return;
        frame.removeView(fullScreen);fullScreen=null;
        browserRoot.getChildAt(0).setVisibility(View.VISIBLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(0);
        WebChromeClient.CustomViewCallback cb=fullScreenCallback;fullScreenCallback=null;if(cb!=null)cb.onCustomViewHidden();
    }
    private void rememberPage(){
        WebView w=current();if(w!=null)sessions.save(w.getUrl(),w.getScrollX(),w.getScrollY());
    }
    private void restoreScroll(WebView w,String url){
        if(w!=current()||restoringUrl==null)return;
        String target=restoringUrl;int x=restoringX,y=restoringY;restoringUrl=null;
        if(!target.equals(url))return;
        w.postDelayed(()->{if(w==current()&&target.equals(w.getUrl()))w.scrollTo(x,y);},300);
    }
    private void show(WebView w){
        if(current()!=null)current().setVisibility(View.GONE);
        pages.add(w); frame.addView(w,new FrameLayout.LayoutParams(-1,-1)); w.setVisibility(View.VISIBLE);
    }
    private void close(WebView w){
        if(w==null||pages.size()<=1)return;
        if(pendingOwner==w)abortExport();
        if(w==current())hideFullScreen();
        pages.remove(w);frame.removeView(w);w.destroy();
        if(current()!=null){current().setVisibility(View.VISIBLE);status.setText(current().getTitle());}
    }
    private void goBack(){if(fullScreen!=null){hideFullScreen();return;}WebView w=current();if(w==null)return; if(w.canGoBack())w.goBack();else if(pages.size()>1)close(w);else new android.app.AlertDialog.Builder(this).setMessage("Uygulamadan çıkılsın mı?").setNegativeButton("Hayır",null).setPositiveButton("Evet",(d,i)->finish()).show();}
    @Override public void onBackPressed(){goBack();}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);WebView w=current();if(w!=null&&SessionState.safe(w.getUrl())){out.putString("portal.safe.url",w.getUrl());out.putInt("portal.scroll.x",w.getScrollX());out.putInt("portal.scroll.y",w.getScrollY());}rememberPage();}
    @Override protected void onPause(){super.onPause();rememberPage();for(WebView w:pages)w.onPause();CookieManager.getInstance().flush();}
    @Override protected void onResume(){super.onResume();for(WebView w:pages)w.onResume();}
    @Override protected void onDestroy(){hideFullScreen();if(updateUi!=null)updateUi.close();if(chooser!=null){chooser.onReceiveValue(null);chooser=null;}if(camera!=null){camera.deny();camera=null;}abortExport();for(WebView w:pages){frame.removeView(w);w.destroy();}pages.clear();super.onDestroy();}

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private WebView makeWebView(){
        WebView w=new WebView(this); WebSettings s=w.getSettings();
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);s.setMediaPlaybackRequiresUserGesture(true);
        s.setSupportZoom(true);s.setBuiltInZoomControls(true);s.setDisplayZoomControls(false);s.setTextZoom(sessions.zoom());
        s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);s.setSafeBrowsingEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(w,false);
        if(WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)){
            WebViewCompat.addWebMessageListener(w,"GolkentNative",Collections.singleton(ORIGIN),
                (view,msg,origin,main,reply)->{
                    if(!main||!trusted(origin)||!trusted(view.getUrl()))return;
                    handle(view,msg.getData(),reply);
                });
            documentStart=WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
            if(documentStart)WebViewCompat.addDocumentStartJavaScript(w,bridgeScript,Collections.singleton(ORIGIN));
        } else {documentStart=false;}
        w.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){
                Uri u=r.getUrl(); if(!r.isForMainFrame())return false;
                if(trusted(u)||"about:blank".equals(u.toString()))return false;
                external(u); if(v!=pages.peekFirst())v.post(()->close(v));return true;
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){if(v==current())progress.setVisibility(View.VISIBLE);if(pendingOwner==v)abortExport();}
            @Override public void onPageFinished(WebView v,String url){
                if(trusted(url)&&!documentStart&&!bridgeScript.isEmpty())v.evaluateJavascript(bridgeScript,null);
                if(v==current()){status.setText(v.getTitle()==null?"Gölkent":v.getTitle());progress.setVisibility(View.GONE);restoreScroll(v,url);}
                CookieManager.getInstance().flush();
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest r,WebResourceError e){if(r.isForMainFrame())toast("Sayfa yüklenemedi. Bağlantıyı kontrol edip yenileyin.");}
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail detail){
                if(pendingOwner==v)abortExport();
                boolean active=v==current();if(active)hideFullScreen();
                pages.remove(v);frame.removeView(v);v.destroy();
                if(pages.isEmpty()){WebView replacement=makeWebView();show(replacement);SessionState.Page page=sessions.read();restoringUrl=page.url();restoringX=page.x();restoringY=page.y();replacement.loadUrl(page.url());}
                else if(active){current().setVisibility(View.VISIBLE);status.setText(current().getTitle());}
                toast("Sayfa işlemi yeniden başlatıldı. Kaydedilmemiş girişleri kontrol edin.");
                return true;
            }
            @Override public void onReceivedSslError(WebView v,SslErrorHandler h,android.net.http.SslError e){h.cancel();toast("Güvenli bağlantı doğrulanamadı.");}
        });
        w.setWebChromeClient(new WebChromeClient(){
            @Override public void onShowCustomView(View view,CustomViewCallback callback){if(w==current()&&trusted(w.getUrl()))showFullScreen(view,callback);else callback.onCustomViewHidden();}
            @Override public void onHideCustomView(){if(w==current())hideFullScreen();}
            @Override public void onProgressChanged(WebView v,int value){if(v==current()){progress.setProgress(value);progress.setVisibility(value>=100||fullScreen!=null?View.GONE:View.VISIBLE);}}
            @Override public void onReceivedTitle(WebView v,String title){if(v==current())status.setText(title);}
            @Override public boolean onCreateWindow(WebView parent,boolean dialog,boolean gesture,Message result){
                if(!gesture||!trusted(parent.getUrl())||pages.size()>=5)return false;
                WebView child=makeWebView();show(child);
                ((WebView.WebViewTransport)result.obj).setWebView(child);result.sendToTarget();return true;
            }
            @Override public void onCloseWindow(WebView v){close(v);}
            @Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> cb,FileChooserParams params){
                if(!trusted(v.getUrl())){cb.onReceiveValue(null);return true;}
                if(chooser!=null)chooser.onReceiveValue(null);chooser=cb;
                try{
                    Intent i=params.createIntent();i.addCategory(Intent.CATEGORY_OPENABLE);
                    if(params.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
                    startActivityForResult(i,PICK);
                }catch(Exception e){chooser=null;cb.onReceiveValue(null);toast("Dosya seçici açılamadı");}return true;
            }
            @Override public void onPermissionRequest(PermissionRequest r){runOnUiThread(()->{
                if(!trusted(r.getOrigin())||!trusted(w.getUrl())||!Arrays.asList(r.getResources()).contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)||camera!=null){r.deny();return;}
                new android.app.AlertDialog.Builder(MainActivity.this).setMessage("Gölkent sitesinin kamerayı kullanmasına izin verilsin mi?")
                    .setNegativeButton("Hayır",(d,i)->r.deny()).setOnCancelListener(d->r.deny()).setPositiveButton("İzin ver",(d,i)->{
                    if(!trusted(w.getUrl())){r.deny();return;}
                    if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                    else{camera=r;requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);}
                }).show();
            });}
            @Override public void onPermissionRequestCanceled(PermissionRequest r){if(camera==r)camera=null;}
        });
        w.setDownloadListener((url,ua,disposition,mime,length)->{
            if(!trusted(url)){toast("Bu dosya uygulama içinde indirilemiyor; tarayıcıda açın.");return;}
            try{
                DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url));String name=safeName(URLUtil.guessFileName(url,disposition,mime));
                String cookies=CookieManager.getInstance().getCookie(url);if(cookies!=null&&!cookies.isEmpty())r.addRequestHeader("Cookie",cookies);
                if(ua!=null)r.addRequestHeader("User-Agent",ua);
                if(trusted(w.getUrl()))r.addRequestHeader("Referer",w.getUrl());
                if(mime!=null)r.setMimeType(mime);
                r.setTitle(name).setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                  .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name);
                ((DownloadManager)getSystemService(DOWNLOAD_SERVICE)).enqueue(r);toast("İndirme başladı: "+name);
            }catch(Exception e){toast("İndirme başlatılamadı: "+e.getMessage());}
        });
        return w;
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==PICK&&chooser!=null){ValueCallback<Uri[]> cb=chooser;chooser=null;cb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result,data));}
    }
    @Override public void onRequestPermissionsResult(int req,String[] permissions,int[] results){
        super.onRequestPermissionsResult(req,permissions,results);
        if(req==CAMERA&&camera!=null){PermissionRequest r=camera;camera=null;if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED&&trusted(current().getUrl()))r.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});else r.deny();}
    }
    private String safeName(String name){
        String n=(name==null?"dosya":name).replaceAll("[\\\\/\\p{Cntrl}]","_").trim();
        if(n.isEmpty()||n.equals(".")||n.equals(".."))n="dosya";
        if(n.length()>180)n=n.substring(0,180);return n;
    }
    private void print(WebView w){
        if(!trusted(w.getUrl()))return;
        PrintManager pm=(PrintManager)getSystemService(PRINT_SERVICE);
        if(pm!=null)pm.print("Gölkent",w.createPrintDocumentAdapter("Gölkent"),null);
    }
    private void handle(WebView w,String json,JavaScriptReplyProxy reply){
        String id="";JSONObject result=new JSONObject();
        try{
            JSONObject m=new JSONObject(json);id=m.getString("id");String action=m.getString("action");
            switch(action){
                case "begin":
                    if(pendingStream!=null)throw new IOException("Başka bir indirme sürüyor");
                    expected=m.getLong("size");if(expected<0||expected>MAX_EXPORT)throw new IOException("Dosya 256 MB sınırını aşıyor");
                    pendingName=safeName(m.optString("name","dosya"));String mime=m.optString("mime","application/octet-stream");
                    if(!mime.matches("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_-]+"))mime="application/octet-stream";
                    ContentValues cv=new ContentValues();cv.put(MediaStore.Downloads.DISPLAY_NAME,pendingName);cv.put(MediaStore.Downloads.MIME_TYPE,mime);
                    cv.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS);cv.put(MediaStore.Downloads.IS_PENDING,1);
                    pendingOwner=w;pendingUri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv);
                    if(pendingUri==null)throw new IOException("Dosya oluşturulamadı");pendingStream=getContentResolver().openOutputStream(pendingUri);
                    if(pendingStream==null)throw new IOException("Dosya açılamadı");written=0;break;
                case "chunk":
                    if(pendingOwner!=w||pendingStream==null)throw new IOException("İndirme açık değil");
                    String encoded=m.getString("data");if(encoded.length()>65536)throw new IOException("Geçersiz veri");
                    byte[] bytes=android.util.Base64.decode(encoded,android.util.Base64.DEFAULT);
                    if(written+bytes.length>expected)throw new IOException("Dosya boyutu hatalı");pendingStream.write(bytes);written+=bytes.length;break;
                case "finish":
                    if(pendingOwner!=w||pendingStream==null||written!=expected)throw new IOException("Eksik dosya");
                    pendingStream.close();pendingStream=null;ContentValues done=new ContentValues();done.put(MediaStore.Downloads.IS_PENDING,0);
                    if(getContentResolver().update(pendingUri,done,null,null)!=1)throw new IOException("Dosya tamamlanamadı");
                    pendingUri=null;pendingOwner=null;toast("İndirildi: "+pendingName);break;
                case "abort": if(pendingOwner==w)abortExport();break;
                case "copy": String text=m.getString("text");if(text.length()>65536)throw new IOException("Metin çok uzun");
                    ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Gölkent",text));break;
                case "print": print(w);break;
                default: throw new IOException("Bilinmeyen işlem");
            }
            result.put("ok",true);
        }catch(Exception e){
            if(pendingOwner==w && pendingStream==null)abortExport();
            try{result.put("ok",false);result.put("error",e.getMessage()==null?"İşlem başarısız":e.getMessage());}catch(Exception ignored){}
        }
        try{result.put("id",id);reply.postMessage(result.toString());}catch(Exception ignored){}
    }
    private void abortExport(){
        if(pendingStream!=null)try{pendingStream.close();}catch(IOException ignored){}
        if(pendingUri!=null)try{getContentResolver().delete(pendingUri,null,null);}catch(Exception ignored){}
        pendingStream=null;pendingUri=null;pendingOwner=null;written=0;expected=0;
    }
}
