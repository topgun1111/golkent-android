package tr.golkent.portal;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class PortalRuntimeTest {
    private static final String BASE = "https://golkent.gamer.gd/__android_fixture__/";
    private static final String PAYLOAD = "Golkent emulator export test";
    private static WebView findWebView(View v) {
        if (v instanceof WebView) return (WebView) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i=0;i<g.getChildCount();i++) {
                WebView found = findWebView(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
    private static String eval(ActivityScenario<MainActivity> scenario, String js) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        scenario.onActivity(a -> {
            WebView web = findWebView(a.getWindow().getDecorView());
            assertNotNull(web);
            web.evaluateJavascript(js, value -> {result.set(value);latch.countDown();});
        });
        assertTrue("WebView JavaScript callback timed out", latch.await(10, TimeUnit.SECONDS));
        return result.get();
    }
    private static void awaitJs(ActivityScenario<MainActivity> scenario,String js) throws Exception {
        long until = android.os.SystemClock.elapsedRealtime()+30000;
        String last = "";
        do {
            last = eval(scenario,js);
            if ("true".equals(last)) return;
            Thread.sleep(300);
        } while(android.os.SystemClock.elapsedRealtime()<until);
        fail("WebView assertion failed: "+js+" (last="+last+")");
    }
    private static Uri findDownload(Context c,String name) {
        Uri collection=MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        try(Cursor cursor=c.getContentResolver().query(collection,new String[]{"_id"},
            MediaStore.Downloads.DISPLAY_NAME+"=? AND "+MediaStore.Downloads.IS_PENDING+"=0",
            new String[]{name},null)) {
            if(cursor!=null&&cursor.moveToFirst())return android.content.ContentUris.withAppendedId(collection,cursor.getLong(0));
        }
        return null;
    }
    @Test public void patchReconstructsBytesAndRejectsInvalidOffsets() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory(context.getCacheDir().toPath(), "patch-test");
        java.io.File base = dir.resolve("base.apk").toFile();
        java.io.File patch = dir.resolve("update.crp").toFile();
        java.io.File target = dir.resolve("target.apk").toFile();
        try {
            java.nio.file.Files.write(base.toPath(), new byte[]{1, 2, 3, 4});
            for (int offset : new int[]{1, 3}) {
                try (java.io.DataOutputStream recipe = new java.io.DataOutputStream(
                        new java.util.zip.GZIPOutputStream(new java.io.FileOutputStream(patch)))) {
                    recipe.writeInt(0x43525031);
                    recipe.writeInt(3);
                    recipe.writeInt(2);
                    recipe.writeInt(offset);
                    recipe.writeInt(-1);
                    recipe.writeByte(9);
                }
                if (offset == 1) {
                    ApkPatch.apply(base, patch, target, 3);
                    assertArrayEquals(new byte[]{2, 3, 9}, java.nio.file.Files.readAllBytes(target.toPath()));
                } else {
                    try {
                        ApkPatch.apply(base, patch, target, 3);
                        fail("Out-of-range source offset was accepted");
                    } catch (java.io.IOException expected) {
                        assertEquals("Invalid source range", expected.getMessage());
                    }
                }
            }
        } finally {
            java.nio.file.Files.deleteIfExists(target.toPath());
            java.nio.file.Files.deleteIfExists(patch.toPath());
            java.nio.file.Files.deleteIfExists(base.toPath());
            java.nio.file.Files.deleteIfExists(dir);
        }
    }

    @Test public void launchRenderAndExportBlob() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="golkent-test-"+UUID.randomUUID()+".txt";
        Uri downloaded=null;
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                WebView web=findWebView(a.getWindow().getDecorView());
                assertNotNull("Application must render a WebView",web);
                assertTrue(web.getSettings().getJavaScriptEnabled());
                assertTrue(web.getSettings().getDomStorageEnabled());
                assertFalse(web.getSettings().getAllowFileAccess());
                web.stopLoading();
                // No network fetches, accounts or production form submissions in this fixture.
                web.loadDataWithBaseURL(BASE,"<!doctype html><meta charset=utf-8><title>Golkent CI</title><input id=field value=fixture><p id=ready>ok</p>",
                    "text/html","UTF-8",BASE);
            });
            awaitJs(scenario,"document.title==='Golkent CI' && document.getElementById('ready')?.textContent==='ok' && window.__golkentInstalled===true");
            assertEquals("true",eval(scenario,"(()=>{localStorage.setItem('ci-fixture','ok');return localStorage.getItem('ci-fixture')==='ok' && document.getElementById('field').value==='fixture'})()"));
            eval(scenario,"(()=>{const a=document.createElement('a');a.download='"+name+"';a.href=URL.createObjectURL(new Blob(['"+PAYLOAD+"'],{type:'text/plain'}));document.body.appendChild(a);a.click();return true})()");
            long until=android.os.SystemClock.elapsedRealtime()+30000;
            do {
                downloaded=findDownload(c,name);
                if(downloaded!=null)break;
                Thread.sleep(300);
            }while(android.os.SystemClock.elapsedRealtime()<until);
            assertNotNull("Generated download did not reach Downloads",downloaded);
            try(InputStream in=c.getContentResolver().openInputStream(downloaded)) {
                assertNotNull(in);
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                byte[] buffer=new byte[1024];int n;
                while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                assertArrayEquals(PAYLOAD.getBytes(StandardCharsets.UTF_8),out.toByteArray());
            }
            scenario.onActivity(a -> {
                WebView web=findWebView(a.getWindow().getDecorView());
                web.loadDataWithBaseURL("https://example.invalid/","<!doctype html><title>External CI</title>fixture","text/html","UTF-8",null);
            });
            awaitJs(scenario,"document.title==='External CI' && typeof window.GolkentNative==='undefined'");
        } finally {
            if(downloaded!=null)c.getContentResolver().delete(downloaded,null,null);
        }
    }

    @Test public void safeSessionStorageAndUploadMimeTypes() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SessionState sessions=new SessionState(c);
        String safe="https://golkent.gamer.gd/homework.php";
        assertTrue(SessionState.safe(safe));
        for(String unsafe:new String[]{safe+"?token=secret",safe+"#private","http://golkent.gamer.gd/homework.php","https://golkent.gamer.gd.evil.example/homework.php","https://golkent.gamer.gd/portal.php?logout=1","https://golkent.gamer.gd/unknown.php"})assertFalse(SessionState.safe(unsafe));
        sessions.save(safe,12,345);
        assertEquals(safe,sessions.read().url());
        assertEquals(345,sessions.read().y());
        sessions.save(safe+"?token=secret",99,99);
        assertEquals("https://golkent.gamer.gd/portal.php",sessions.read().url());
        sessions.setZoom(125);assertEquals(125,sessions.zoom());sessions.setZoom(100);
        assertArrayEquals(new String[]{"image/jpeg","application/pdf"},UploadPicker.normalize(new String[]{".jpg, application/pdf","image/jpeg"}));
        assertArrayEquals(new String[]{"*/*"},UploadPicker.normalize(new String[]{"","bad"}));
        assertEquals("a_b_c",FileNames.safe("a/b\\c"));
    }
    @Test public void fullscreenBackAndBackgroundKeepWebView() throws Exception {
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            AtomicReference<WebView> original=new AtomicReference<>();
            scenario.onActivity(a->{
                WebView web=findWebView(a.getWindow().getDecorView());original.set(web);
                web.stopLoading();web.loadDataWithBaseURL(BASE,"<!doctype html><title>Lifecycle CI</title><input id=field value=fixture>","text/html","UTF-8",BASE);
            });
            awaitJs(scenario,"document.title==='Lifecycle CI'");
            eval(scenario,"document.getElementById('field').value='unsaved text'");
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED);
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED);
            scenario.onActivity(a->assertSame(original.get(),findWebView(a.getWindow().getDecorView())));
            assertEquals("\"unsaved text\"",eval(scenario,"document.getElementById('field').value"));
            scenario.onActivity(a->{
                WebView web=original.get();View overlay=new View(a);
                java.util.concurrent.atomic.AtomicBoolean hidden=new java.util.concurrent.atomic.AtomicBoolean(false);
                web.getWebChromeClient().onShowCustomView(overlay,()->hidden.set(true));
                assertNotNull(overlay.getParent());
                a.onBackPressed();
                assertNull(overlay.getParent());assertTrue(hidden.get());
            });
        }
    }
    @Test public void folderBridgeReconstructsFileAndRelativePath() throws Exception {
        String bridge;
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try(InputStream in=context.getAssets().open("bridge.js")){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            byte[] buf=new byte[2048];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
            bridge=out.toString("UTF-8");
        }
        try(ActivityScenario<MainActivity> scenario=ActivityScenario.launch(MainActivity.class)){
            // Use an isolated non-portal origin. Stub only native picker replies, exercising actual browser File construction.
            scenario.onActivity(a->{
                WebView web=findWebView(a.getWindow().getDecorView());web.stopLoading();
                web.loadDataWithBaseURL("https://fixture.invalid/","<!doctype html><title>Folder CI</title><input id=f type=file webkitdirectory multiple>","text/html","UTF-8",null);
            });
            awaitJs(scenario,"document.title==='Folder CI' && typeof window.GolkentNative==='undefined'");
            eval(scenario,"window.GolkentNative={onmessage:null,postMessage(raw){const m=JSON.parse(raw);let data=null;if(m.action==='folderChoose')data=[{name:'a.txt',path:'folder/sub/a.txt',mime:'text/plain',size:3}];if(m.action==='folderRead')data={chunk:'YWJj',eof:true};queueMicrotask(()=>this.onmessage({data:JSON.stringify({id:m.id,ok:true,data})}));}};window.alert=m=>{window.fixtureError=m};document.getElementById('f').addEventListener('change',async e=>{let f=e.target.files[0];window.fixtureResult=f.webkitRelativePath+':'+await f.text()});");
            eval(scenario,bridge);
            eval(scenario,"document.getElementById('f').click()");
            awaitJs(scenario,"window.fixtureResult==='folder/sub/a.txt:abc'");
        }
    }
}
