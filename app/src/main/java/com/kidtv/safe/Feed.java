package com.kidtv.safe;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Récupère les dernières vidéos de chaque source via les flux RSS publics de YouTube (sans clé). */
final class Feed {

    private static final Pattern ENTRY = Pattern.compile("<entry>(.*?)</entry>", Pattern.DOTALL);
    private static final Pattern VID = Pattern.compile("<yt:videoId>([^<]+)</yt:videoId>");
    private static final Pattern TITLE = Pattern.compile("<title>([^<]*)</title>");
    private static final Pattern PUB = Pattern.compile("<published>([^<]+)</published>");

    private static final class Video {
        int c;
        String id, title, date;
    }

    private Feed() {
    }

    /** Retourne {"sources":[noms],"videos":[{c,i,t,d}], "failed":n}. */
    static String load(List<Prefs.Source> sources) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<List<Video>>> futures = new ArrayList<>();
        for (int i = 0; i < sources.size(); i++) {
            final int idx = i;
            final Prefs.Source s = sources.get(i);
            futures.add(pool.submit(new Callable<List<Video>>() {
                @Override
                public List<Video> call() throws Exception {
                    return fetchOne(idx, s);
                }
            }));
        }
        List<Video> all = new ArrayList<>();
        int failed = 0;
        for (Future<List<Video>> f : futures) {
            try {
                all.addAll(f.get());
            } catch (Exception e) {
                failed++;
            }
        }
        pool.shutdown();

        Collections.sort(all, new Comparator<Video>() {
            @Override
            public int compare(Video a, Video b) {
                return b.date.compareTo(a.date); // plus récentes d'abord
            }
        });

        JSONArray names = new JSONArray();
        for (Prefs.Source s : sources) names.put(s.name);
        JSONArray vids = new JSONArray();
        for (Video v : all) {
            JSONObject o = new JSONObject();
            o.put("c", v.c);
            o.put("i", v.id);
            o.put("t", v.title);
            o.put("d", v.date);
            vids.put(o);
        }
        JSONObject out = new JSONObject();
        out.put("sources", names);
        out.put("videos", vids);
        out.put("failed", failed);
        return out.toString();
    }

    private static List<Video> fetchOne(int idx, Prefs.Source s) throws Exception {
        String url = "https://www.youtube.com/feeds/videos.xml?"
                + (s.kind.equals("C") ? "channel_id=" : "playlist_id=") + s.id;
        String xml;
        try {
            xml = get(url);
        } catch (Exception first) {
            xml = get(url); // un seul nouvel essai
        }
        List<Video> out = new ArrayList<>();
        Matcher em = ENTRY.matcher(xml);
        while (em.find()) {
            String e = em.group(1);
            Matcher v = VID.matcher(e);
            Matcher t = TITLE.matcher(e);
            Matcher p = PUB.matcher(e);
            if (!v.find()) continue;
            Video x = new Video();
            x.c = idx;
            x.id = v.group(1);
            x.title = t.find() ? unescape(t.group(1)) : "";
            x.date = p.find() ? p.group(1) : "";
            out.add(x);
        }
        return out;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 Chrome/124.0 Safari/537.36");
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        InputStream in = c.getInputStream();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    private static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&");
    }
}
