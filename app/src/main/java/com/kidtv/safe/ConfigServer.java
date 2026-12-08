package com.kidtv.safe;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mini serveur web, actif uniquement pendant que le menu parent est ouvert.
 * Le parent saisit les chaînes depuis son téléphone (même Wi-Fi) avec le code affiché sur la télé.
 */
final class ConfigServer {

    private static final int MAX_SOURCES = 20;

    private final Context ctx;
    private final Prefs prefs;
    private final String code;
    private final Runnable onSaved;

    private ServerSocket ss;
    private volatile boolean running;
    private int fails = 0;

    ConfigServer(Context ctx, Prefs prefs, String code, Runnable onSaved) {
        this.ctx = ctx;
        this.prefs = prefs;
        this.code = code;
        this.onSaved = onSaved;
    }

    int start() throws IOException {
        for (int p = 8080; p < 8090; p++) {
            try {
                ss = new ServerSocket(p);
                break;
            } catch (IOException ignored) {
                ss = null;
            }
        }
        if (ss == null) throw new IOException("aucun port libre");
        running = true;
        Thread t = new Thread(this::loop, "cfg-server");
        t.setDaemon(true);
        t.start();
        return ss.getLocalPort();
    }

    void stop() {
        running = false;
        try {
            if (ss != null) ss.close();
        } catch (IOException ignored) {
        }
    }

    private void loop() {
        while (running) {
            try {
                final Socket s = ss.accept();
                Thread t = new Thread(() -> handle(s), "cfg-conn");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                break;
            }
        }
    }

    private synchronized boolean auth(String c) {
        if (fails >= 5) return false;
        if (c != null && c.equals(code)) return true;
        fails++;
        return false;
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(8000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String first = readLine(in);
            if (first == null) return;
            String[] rl = first.split(" ");
            if (rl.length < 2) return;
            int len = 0;
            String h;
            while ((h = readLine(in)) != null && !h.isEmpty()) {
                if (h.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    len = Integer.parseInt(h.substring(15).trim());
                }
            }
            if (len > 100000) {
                respond(s, 413, "text/plain", "trop gros");
                return;
            }
            byte[] body = new byte[len];
            int off = 0;
            while (off < len) {
                int n = in.read(body, off, len - off);
                if (n < 0) break;
                off += n;
            }
            String method = rl[0];
            String path = rl[1];
            if (method.equals("GET") && (path.equals("/") || path.startsWith("/?"))) {
                respond(s, 200, "text/html; charset=utf-8", readAsset("config.html"));
            } else if (method.equals("POST") && path.equals("/load")) {
                Map<String, String> f = form(new String(body, "UTF-8"));
                if (!auth(f.get("code"))) {
                    respond(s, 200, "application/json", "{\"ok\":false,\"error\":\"Code incorrect\"}");
                } else {
                    respond(s, 200, "application/json", "{\"ok\":true,\"text\":\"" + esc(currentText()) + "\"}");
                }
            } else if (method.equals("POST") && path.equals("/save")) {
                Map<String, String> f = form(new String(body, "UTF-8"));
                if (!auth(f.get("code"))) {
                    respond(s, 200, "application/json", "{\"ok\":false,\"error\":\"Code incorrect\"}");
                } else {
                    respond(s, 200, "application/json", save(f.get("text")));
                }
            } else {
                respond(s, 404, "text/plain", "introuvable");
            }
        } catch (Exception ignored) {
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    String currentText() {
        StringBuilder b = new StringBuilder();
        for (Prefs.Source s : prefs.sources()) {
            b.append(s.name).append(" | ").append(s.id).append('\n');
        }
        return b.toString();
    }

    private String save(String text) {
        String[] r = saveReport(text);
        return "{\"ok\":true,\"report\":\"" + esc(r[0]) + "\",\"text\":\"" + esc(r[1]) + "\"}";
    }

    /** Enregistre la liste ; renvoie {compte rendu, texte normalisé}. */
    String[] saveReport(String text) {
        if (text == null) text = "";
        List<Prefs.Source> ok = new ArrayList<>();
        StringBuilder report = new StringBuilder();
        StringBuilder normalized = new StringBuilder();
        String[] lines = text.split("\n");
        int num = 0;
        for (String raw : lines) {
            num++;
            String line = raw.trim();
            if (line.isEmpty()) continue;
            String name = null;
            String link = line;
            int bar = line.indexOf('|');
            if (bar >= 0) {
                name = line.substring(0, bar).trim();
                link = line.substring(bar + 1).trim();
            }
            if (ok.size() >= MAX_SOURCES) {
                report.append("✗ ligne ").append(num).append(" : maximum ").append(MAX_SOURCES).append(" chaînes\n");
                normalized.append(line).append('\n');
                continue;
            }
            try {
                Prefs.Source src = ChannelResolver.resolve(name, link);
                ok.add(src);
                report.append("✓ ").append(src.name).append('\n');
                normalized.append(src.name).append(" | ").append(src.id).append('\n');
            } catch (Exception e) {
                report.append("✗ ligne ").append(num).append(" : ").append(e.getMessage()).append('\n');
                normalized.append(line).append('\n');
            }
        }
        prefs.saveSources(ok);
        onSaved.run();
        report.append("\nEnregistré : ").append(ok.size()).append(" chaîne(s). Fermez le menu parent pour appliquer.");
        return new String[]{report.toString(), normalized.toString()};
    }

    private String readAsset(String name) throws IOException {
        InputStream in = ctx.getAssets().open(name);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    private static Map<String, String> form(String body) throws Exception {
        Map<String, String> m = new HashMap<>();
        for (String kv : body.split("&")) {
            int i = kv.indexOf('=');
            if (i <= 0) continue;
            m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
        }
        return m;
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                default:
                    if (c < 0x20) b.append(' ');
                    else b.append(c);
            }
        }
        return b.toString();
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') o.write(c);
            if (o.size() > 8192) break;
        }
        return any ? o.toString("UTF-8") : null;
    }

    private static void respond(Socket s, int status, String type, String body) throws IOException {
        byte[] b = body.getBytes("UTF-8");
        String head = "HTTP/1.1 " + status + (status == 200 ? " OK" : " Error") + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + b.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        OutputStream out = s.getOutputStream();
        out.write(head.getBytes("UTF-8"));
        out.write(b);
        out.flush();
    }
}
