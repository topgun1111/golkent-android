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
}
