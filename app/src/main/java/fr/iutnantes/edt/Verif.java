package fr.iutnantes.edt;

import android.app.*;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.*;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.json.*;
import org.w3c.dom.*;

public class Verif extends JobService {
    @Override public boolean onStartJob(JobParameters p) {
        new Thread(() -> jobFinished(p, !controler(getApplicationContext()))).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return true; }

    static String lire(String chemin) throws IOException {
        if (!chemin.matches("iut_nantes(_pers)?/[a-z]+\\d*\\.xml")) throw new IOException("chemin");
        HttpURLConnection c = (HttpURLConnection) new URL("https://edt.univ-nantes.fr/" + chemin).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setUseCaches(false);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] tampon = new byte[8192];
            for (int n; (n = in.read(tampon)) > 0; ) out.write(tampon, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8).replace("\uFEFF", "");
        }
    }

    private static String texte(Element e, String nom) {
        NodeList l = e.getElementsByTagName(nom);
        return l.getLength() == 0 ? "" : l.item(0).getTextContent().trim();
    }

    /** Empreinte des cours de la semaine affichée et des 2 suivantes. */
    private static JSONObject empreinte(String xml) throws Exception {
        Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        Calendar c = Calendar.getInstance();
        int jour = c.get(Calendar.DAY_OF_WEEK);
        c.add(Calendar.DATE, jour == Calendar.SATURDAY ? 2 : jour == Calendar.SUNDAY ? 1 : Calendar.MONDAY - jour);
        JSONObject res = new JSONObject();
        SimpleDateFormat f = new SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE);
        NodeList semaines = d.getElementsByTagName("span"), cours = d.getElementsByTagName("event");
        for (int s = 0; s < 3; s++, c.add(Calendar.DATE, 7)) {
            String date = f.format(c.getTime());
            for (int i = 0; i < semaines.getLength(); i++) {
                Element sem = (Element) semaines.item(i);
                if (!sem.getAttribute("date").equals(date)) continue;
                int rang = texte(sem, "alleventweeks").indexOf('Y');
                List<String> liste = new ArrayList<>();
                for (int k = 0; k < cours.getLength(); k++) {
                    Element e = (Element) cours.item(k);
                    String masque = texte(e, "rawweeks");
                    if (rang < 0 || rang >= masque.length() || masque.charAt(rang) != 'Y') continue;
                    StringBuilder b = new StringBuilder();
                    for (String n : new String[]{"day", "starttime", "endtime", "category", "resources", "notes"})
                        b.append(texte(e, n).replaceAll("\\s+", " ")).append('|');
                    liste.add(b.toString());
                }
                Collections.sort(liste);
                res.put(date, liste.toString());
            }
        }
        return res;
    }

    /** Télécharge les favoris et notifie les changements. Retourne false en cas d'échec. */
    static synchronized boolean controler(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences("edt", MODE_PRIVATE);
        boolean ok = true;
        try {
            JSONArray favs = new JSONArray(p.getString("favs", "[]"));
            for (int i = 0; i < favs.length(); i++) {
                JSONObject fav = favs.getJSONObject(i);
                String id = fav.getString("id"), cle = "sig:" + id;
                try {
                    String xml = lire(id);
                    JSONObject neuf = empreinte(xml), ancien = new JSONObject(p.getString(cle, "{}"));
                    boolean change = false;
                    for (Iterator<String> it = neuf.keys(); it.hasNext(); ) {
                        String s = it.next();
                        if (ancien.has(s) && !ancien.getString(s).equals(neuf.getString(s))) change = true;
                    }
                    // le nouveau fichier remplace l'ancien
                    try (OutputStream out = ctx.openFileOutput(id.replace('/', '_'), MODE_PRIVATE)) {
                        out.write(xml.getBytes(StandardCharsets.UTF_8));
                    }
                    p.edit().putString(cle, neuf.toString()).apply();
                    if (change && p.getBoolean("notif", true)) notifier(ctx, id.hashCode(), fav.getString("nom"));
                } catch (Exception e) { ok = false; }
            }
        } catch (JSONException e) { ok = false; }
        return ok;
    }

    private static void notifier(Context ctx, int id, String nom) {
        NotificationManager m = ctx.getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("edt", "Changements", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent ouvrir = PendingIntent.getActivity(ctx, 0, new Intent(ctx, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        m.notify(id, new Notification.Builder(ctx, "edt").setSmallIcon(R.drawable.icone)
                .setContentTitle(nom).setContentText("Emploi du temps modifié")
                .setContentIntent(ouvrir).setAutoCancel(true).build());
    }
}
