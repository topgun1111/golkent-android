package tr.golkent.portal;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

final class UpdateClient {
    private static final long LIMIT = 50L * 1024 * 1024;
    private static final String REPO = "topgun1111/golkent-android";
    private static final String RELEASE_API = "https://api.github.com/repos/" + REPO + "/releases/latest";

    record Asset(String url, long size, String sha) {}
    record Patch(Asset asset, String sourceSha) {}
    record Plan(int code, String version, Asset full, Patch patch, String changelog) {}
    interface Progress { void report(long bytes, long total); }

    static Plan check(Context context) throws Exception {
        byte[] release = get(URI.create(RELEASE_API), 512 * 1024, true);
        JSONObject latest = new JSONObject(new String(release, java.nio.charset.StandardCharsets.UTF_8));
        String tag = latest.getString("tag_name");
        if (!tag.matches("v[0-9]+\\.[0-9]+\\.[0-9]+")) throw new IOException("Invalid update tag");
        String prefix = "https://github.com/" + REPO + "/releases/download/" + tag + "/";
        JSONArray published = latest.getJSONArray("assets");
        boolean manifestPresent = false;
        for (int i = 0; i < published.length(); i++) {
            JSONObject item = published.getJSONObject(i);
            if ((prefix + "update.json").equals(item.optString("browser_download_url"))) manifestPresent = true;
        }
        if (!manifestPresent) throw new IOException("Release has no update manifest");
        JSONObject manifest = new JSONObject(new String(get(URI.create(prefix + "update.json"), 128 * 1024, false),
            java.nio.charset.StandardCharsets.UTF_8));
        int code = manifest.getInt("versionCode");
        String version = manifest.getString("versionName");
        if (manifest.getInt("schema") != 1 || !version.matches("[0-9]+\\.[0-9]+\\.[0-9]+-[a-f0-9]{8}")
                || !version.startsWith(tag.substring(1) + "-") || code < 1) {
            throw new IOException("Invalid update manifest");
        }
        PackageInfo installed = installed(context);
        if (code <= installed.getLongVersionCode()) return null;
        Asset full = asset(manifest.getJSONObject("apk"), prefix, published);
        Patch chosen = null;
        File source = new File(context.getApplicationInfo().sourceDir);
        String[] splits = context.getApplicationInfo().splitSourceDirs;
        JSONArray patches = manifest.getJSONArray("patches");
        if (patches.length() > 20) throw new IOException("Too many patches");
        if ((splits == null || splits.length == 0) && patches.length() > 0 && source.length() <= LIMIT) {
            String sourceSha = sha(source);
            for (int i = 0; i < patches.length(); i++) {
                JSONObject item = patches.getJSONObject(i);
                if (item.getInt("fromVersionCode") != installed.getLongVersionCode()
                        || !sourceSha.equals(item.getString("fromSha256"))) continue;
                Asset delta = asset(item, prefix, published);
                if (delta.size() < full.size()) chosen = new Patch(delta, sourceSha);
                break;
            }
        }
        String notes = latest.optString("body", "");
        return new Plan(code, version, full, chosen, notes.substring(0, Math.min(notes.length(), 6000)));
    }

    private static Asset asset(JSONObject item, String prefix, JSONArray published) throws Exception {
        String name = item.getString("name");
        String sha = item.getString("sha256");
        long size = item.getLong("size");
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,100}") || !sha.matches("[0-9a-f]{64}")
                || size <= 0 || size > LIMIT) throw new IOException("Invalid update asset");
        String url = prefix + name;
        for (int i = 0; i < published.length(); i++) {
            JSONObject file = published.getJSONObject(i);
            if (url.equals(file.optString("browser_download_url")) && size == file.optLong("size")) {
                String digest = file.optString("digest");
                if (digest.startsWith("sha256:") && !digest.equals("sha256:" + sha)) {
                    throw new IOException("Asset digest mismatch");
                }
                return new Asset(url, size, sha);
            }
        }
        throw new IOException("Missing update asset");
    }

    static File download(Context context, Plan plan, boolean partial, Progress progress) throws Exception {
        File directory = new File(context.getCacheDir(), "updates");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Update folder unavailable");
        File ready = new File(directory, "Golkent.apk");
        if (ready.isFile()) {
            try {
                verify(context, plan, ready);
                return ready;
            } catch (Exception ignored) {
                if (!ready.delete()) throw new IOException("Couldn't replace the cached update");
            }
        }
        File output = new File(directory, "download.apk");
        File delta = new File(directory, "download.patch");
        try {
            if (partial) {
                Patch patch = plan.patch();
                File source = new File(context.getApplicationInfo().sourceDir);
                if (patch == null || !patch.sourceSha().equals(sha(source))) {
                    throw new IOException("Installed APK changed");
                }
                downloadAsset(patch.asset(), delta, progress);
                ApkPatch.apply(source, delta, output, plan.full().size());
            } else {
                downloadAsset(plan.full(), output, progress);
            }
            verify(context, plan, output);
            if (!output.renameTo(ready)) throw new IOException("Couldn't stage the update");
            return ready;
        } finally {
            output.delete();
            delta.delete();
        }
    }

    private static void verify(Context context, Plan plan, File output) throws Exception {
        verifyBytes(plan.full(), output);
        PackageManager manager = context.getPackageManager();
        PackageInfo candidate = manager.getPackageArchiveInfo(output.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo installed = installed(context);
        if (candidate == null || candidate.signingInfo == null || installed.signingInfo == null
                || !context.getPackageName().equals(candidate.packageName)
                || candidate.getLongVersionCode() != plan.code()
                || !plan.version().equals(candidate.versionName)
                || candidate.getLongVersionCode() <= installed.getLongVersionCode()) {
            throw new IOException("Unexpected APK identity");
        }
        Signature[] expected = installed.signingInfo.getApkContentsSigners();
        Signature[] actual = candidate.signingInfo.getApkContentsSigners();
        if (expected.length == 0 || expected.length != actual.length
                || !Arrays.asList(expected).containsAll(Arrays.asList(actual))) {
            throw new IOException("APK signing certificate mismatch");
        }
    }

    private static PackageInfo installed(Context context) throws Exception {
        return context.getPackageManager().getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
    }

    private static byte[] get(URI url, long limit, boolean api) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        transfer(url, output, limit, api, null);
        return output.toByteArray();
    }

    private static void downloadAsset(Asset asset, File file, Progress progress) throws Exception {
        try (FileOutputStream target = new FileOutputStream(file)) {
            transfer(URI.create(asset.url()), target, asset.size(), false, progress);
        }
        verifyBytes(asset, file);
    }

    private static void transfer(URI url, java.io.OutputStream output, long limit, boolean api, Progress progress) throws Exception {
        for (int redirects = 0; redirects < 5; redirects++) {
            String host = url.getHost();
            boolean allowed = api ? "api.github.com".equals(host) :
                "github.com".equals(host) || "release-assets.githubusercontent.com".equals(host)
                    || "objects.githubusercontent.com".equals(host);
            if (!"https".equals(url.getScheme()) || !allowed || url.getUserInfo() != null || url.getPort() != -1) {
                throw new IOException("Unexpected update address");
            }
            HttpsURLConnection connection = (HttpsURLConnection) url.toURL().openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("User-Agent", "Golkent-Android");
            try {
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("Missing redirect");
                    url = url.resolve(location);
                    continue;
                }
                if (status != 200) throw new IOException("GitHub returned HTTP " + status);
                try (InputStream input = connection.getInputStream()) {
                    byte[] buffer = new byte[32768];
                    long total = 0;
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        total += count;
                        if (total > limit) throw new IOException("Download exceeds expected size");
                        output.write(buffer, 0, count);
                        if (progress != null) progress.report(total, limit);
                    }
                }
                return;
            } finally {
                connection.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    private static void verifyBytes(Asset asset, File file) throws Exception {
        if (asset.size() != file.length() || !asset.sha().equals(sha(file))) {
            throw new IOException("Download integrity check failed");
        }
    }

    private static String sha(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte value : digest.digest()) {
            hex.append(Character.forDigit((value & 255) >>> 4, 16));
            hex.append(Character.forDigit(value & 15, 16));
        }
        return hex.toString();
    }
}
