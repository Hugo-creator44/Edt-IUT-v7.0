package fr.iutnantes.edt;

import android.app.Activity;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private static final String CLE = "AIzaSyCFmg6CGIZS7KVFiYSJISTt8FcsMwdbR6o";
    private WebView web;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(this, "Android");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        JobScheduler s = getSystemService(JobScheduler.class);
        if (s.getPendingJob(1) == null)
            s.schedule(new JobInfo.Builder(1, new ComponentName(this, Verif.class))
                    .setPeriodic(12 * 60 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true).build());
    }

    @JavascriptInterface public void get(final int id, final String chemin) {
        new Thread(() -> {
            String texte;
            try { texte = JSONObject.quote(Verif.lire(chemin)); } catch (Exception e) { texte = "null"; }
            final String js = "rep(" + id + "," + texte + ")";
            web.post(() -> web.evaluateJavascript(js, null));
        }).start();
    }

    @JavascriptInterface public void firebase(final int id, final String action, final String corps) {
        new Thread(() -> {
            String texte = "null";
            if (action.matches("signUp|signInWithPassword|sendOobCode|lookup")) {
                try {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                            "https://identitytoolkit.googleapis.com/v1/accounts:" + action + "?key=" + CLE).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(20000);
                    c.setDoOutput(true);
                    c.setRequestProperty("Content-Type", "application/json");
                    c.setRequestProperty("X-Firebase-Locale", "fr");
                    try (java.io.OutputStream out = c.getOutputStream()) { out.write(corps.getBytes("UTF-8")); }
                    try (java.util.Scanner sc = new java.util.Scanner(
                            c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream(), "UTF-8")) {
                        texte = JSONObject.quote(sc.useDelimiter("\\A").next());
                    }
                } catch (Exception e) { texte = "null"; }
            }
            final String js = "rep(" + id + "," + texte + ")";
            web.post(() -> web.evaluateJavascript(js, null));
        }).start();
    }

    /** Seules ces adresses (gardées sous forme d'empreintes) peuvent ouvrir le mode admin. */
    @JavascriptInterface public boolean estAdmin(String mail) {
        try {
            byte[] h = java.security.MessageDigest.getInstance("SHA-256").digest(mail.getBytes("UTF-8"));
            return java.util.Arrays.asList("6e4c1312891682e9b48aaeb0ec66de0ebd68061defca9734848a88f9faa60c90", "3bebdf3ea41ffa487a19950916884bd2c928889edf0afa51452dbba2aa69412f")
                    .contains(String.format("%064x", new java.math.BigInteger(1, h)));
        } catch (Exception e) { return false; }
    }

    @JavascriptInterface public void listeAdmin(final int id, final String projet, final String mail, final String jeton) {
        new Thread(() -> {
            String code = "null";
            try {
                if (projet.matches("[a-z0-9-]+")) {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                            "https://firestore.googleapis.com/v1/projects/" + projet + "/databases/(default)/documents/admins/"
                            + java.net.URLEncoder.encode(mail, "UTF-8")).openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(20000);
                    c.setRequestProperty("Authorization", "Bearer " + jeton);
                    code = JSONObject.quote(String.valueOf(c.getResponseCode()));
                }
            } catch (Exception e) { code = "null"; }
            final String js = "rep(" + id + "," + code + ")";
            web.post(() -> web.evaluateJavascript(js, null));
        }).start();
    }

    @JavascriptInterface public void suivi(String favoris, boolean notif) {
        getSharedPreferences("edt", MODE_PRIVATE).edit().putString("favs", favoris).putBoolean("notif", notif).apply();
        new Thread(() -> Verif.controler(getApplicationContext())).start();
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("retour()", r -> { if (!"true".equals(r)) finish(); });
    }
}
