package com.kidtv.safe;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Transforme "@handle", lien YouTube ou identifiant en source (chaîne ou playlist). */
final class ChannelResolver {

    private static final Pattern RAW_CHANNEL = Pattern.compile("^UC[A-Za-z0-9_-]{22}$");
    private static final Pattern RAW_PLAYLIST = Pattern.compile("^(PL|UU|OL|FL)[A-Za-z0-9_-]{10,}$");
    private static final Pattern LIST_PARAM = Pattern.compile("[?&]list=([A-Za-z0-9_-]{12,})");
    private static final Pattern CHANNEL_PATH = Pattern.compile("/channel/(UC[A-Za-z0-9_-]{22})");
    private static final Pattern HANDLE = Pattern.compile("^[A-Za-z0-9._-]{3,}$");

    private static final Pattern[] PAGE_PATTERNS = {
            Pattern.compile("<link rel=\"canonical\" href=\"https://www\\.youtube\\.com/channel/(UC[A-Za-z0-9_-]{22})\""),
            Pattern.compile("\"externalId\":\"(UC[A-Za-z0-9_-]{22})\""),
            Pattern.compile("\"channelId\":\"(UC[A-Za-z0-9_-]{22})\""),
            Pattern.compile("\"browseId\":\"(UC[A-Za-z0-9_-]{22})\"")
    };

    private ChannelResolver() {
    }

    static Prefs.Source resolve(String name, String link) throws Exception {
        String s = link.trim();
        if (s.isEmpty()) throw new Exception("lien vide");

        Matcher m = LIST_PARAM.matcher(s);
        if (m.find()) return make(name, "P", m.group(1));
        if (RAW_CHANNEL.matcher(s).matches()) return make(name, "C", s);
        if (RAW_PLAYLIST.matcher(s).matches()) return make(name, "P", s);
        m = CHANNEL_PATH.matcher(s);
        if (m.find()) return make(name, "C", m.group(1));

        String url;
        if (s.startsWith("@")) {
            url = "https://www.youtube.com/" + s;
        } else if (s.toLowerCase(Locale.ROOT).contains("youtube.com/") || s.toLowerCase(Locale.ROOT).contains("youtu.be/")) {
            url = s.startsWith("http") ? s : "https://" + s;
        } else if (HANDLE.matcher(s).matches()) {
            url = "https://www.youtube.com/@" + s;
        } else {
            throw new Exception("lien non reconnu");
        }

        String host = new URL(url).getHost().toLowerCase(Locale.ROOT);
        if (!(host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be"))) {
            throw new Exception("seuls les liens YouTube sont acceptés");
        }

        String html = fetch(url);
        for (Pattern p : PAGE_PATTERNS) {
            Matcher pm = p.matcher(html);
            if (pm.find()) {
                String nm = name;
                if ((nm == null || nm.trim().isEmpty()) && !url.contains("watch?v=") && !url.contains("youtu.be/")) {
                    Matcher t = Pattern.compile("<meta property=\"og:title\" content=\"([^\"]*)\"").matcher(html);
                    if (t.find()) nm = unescape(t.group(1));
                }
                return make(nm, "C", pm.group(1));
            }
        }
        throw new Exception("chaîne introuvable (essayez le lien /channel/UC… )");
    }

    private static Prefs.Source make(String name, String kind, String id) {
        String n = name == null ? "" : name.replaceAll("[\\p{Cntrl}|]", " ").trim();
        if (n.length() > 40) n = n.substring(0, 40);
        if (n.isEmpty()) n = id;
        return new Prefs.Source(n, kind, id);
    }

    private static String unescape(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">");
    }

    private static String fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Safari/537.36");
        c.setRequestProperty("Accept-Language", "fr,en;q=0.8");
        c.setRequestProperty("Cookie", "CONSENT=YES+1; SOCS=CAI");
        int code = c.getResponseCode();
        if (code != 200) throw new Exception("YouTube a répondu " + code);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        int total = 0;
        while ((n = in.read(buf)) > 0 && total < 2500000) {
            o.write(buf, 0, n);
            total += n;
        }
        in.close();
        return o.toString("UTF-8");
    }
}
