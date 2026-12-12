package com.kidtv.safe;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/** Stockage local : code secret (haché) et liste des sources autorisées. */
final class Prefs {

    /** kind = "C" (chaîne, on lit ses mises en ligne) ou "P" (playlist). */
    static final class Source {
        final String name;
        final String kind;
        final String id;

        Source(String name, String kind, String id) {
            this.name = name;
            this.kind = kind;
            this.id = id;
        }

        /** Identifiant de playlist lisible par le lecteur YouTube. */
        String playlistId() {
            return kind.equals("C") ? "UU" + id.substring(2) : id;
        }
    }

    private final SharedPreferences sp;

    Prefs(Context c) {
        sp = c.getSharedPreferences("kid", Context.MODE_PRIVATE);
    }

    boolean hasSecret() {
        return sp.getString("secret", null) != null;
    }

    void setSecret(String seq) {
        sp.edit().putString("secret", hash(seq)).apply();
    }

    boolean matches(String seq) {
        String s = sp.getString("secret", null);
        return s != null && s.equals(hash(seq));
    }

    private static String hash(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(("kidtv|" + s).getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (byte x : d) b.append(String.format("%02x", x));
            return b.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** Chaînes proposées tant que le parent n'a rien enregistré (ou a tout vidé). */
    static final String DEFAULT_SOURCES =
            "داوود للأطفال\tC\tUClzEuix0DYhYTAgb1_kONpQ\n"
            + "زاد الحروف\tC\tUCvr9YT7AwMTxKDqou3e_OUQ\n"
            + "سكر و نونا\tC\tUC5nVt3weLPFPWe7mOOAIUnA\n";

    synchronized List<Source> sources() {
        List<Source> out = new ArrayList<>();
        String raw = sp.getString("sources", "");
        if (raw.trim().isEmpty()) raw = DEFAULT_SOURCES;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t");
            if (p.length == 3 && (p[1].equals("C") || p[1].equals("P"))) {
                out.add(new Source(p[0], p[1], p[2]));
            }
        }
        return out;
    }

    synchronized void saveSources(List<Source> list) {
        StringBuilder b = new StringBuilder();
        for (Source s : list) {
            b.append(s.name).append('\t').append(s.kind).append('\t').append(s.id).append('\n');
        }
        sp.edit().putString("sources", b.toString()).apply();
    }
}
