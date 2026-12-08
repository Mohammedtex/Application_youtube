package com.kidtv.safe;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Lecteur YouTube verrouillé : ne joue que les chaînes choisies par le parent.
 * Toutes les touches de la télécommande sont ignorées, sauf le volume.
 * Le parent ouvre le menu en tapant son code secret (suite de touches, sans rien afficher à l'écran).
 */
public class MainActivity extends Activity {

    private static final int PLAY = 0, SETUP = 1, MENU = 2;
    private static final int CODE_MIN = 6, CODE_MAX = 8;

    private int mode = PLAY;
    private Prefs prefs;

    private WebView web;
    private TextView banner;
    private TextView setupView;
    private LinearLayout menu;
    private TextView menuInfo;
    private Button closeBtn;
    private Button homeBtn;

    private ConfigServer server;
    private volatile boolean dirty = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder keyBuf = new StringBuilder();
    private long lastKey = 0;

    private int setupStage = 0;
    private String firstSeq = null;
    private final StringBuilder setupBuf = new StringBuilder();
    private final Runnable setupIdle = new Runnable() {
        @Override
        public void run() {
            setupStep();
        }
    };

    // ------------------------------------------------------------------ cycle de vie

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        web = new WebView(this);
        configureWeb();
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        banner = new TextView(this);
        banner.setTextColor(Color.WHITE);
        banner.setTextSize(24);
        banner.setGravity(Gravity.CENTER);
        banner.setBackgroundColor(0xCC000000);
        banner.setPadding(dp(32), dp(20), dp(32), dp(20));
        banner.setVisibility(View.GONE);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                touch() ? Gravity.TOP : Gravity.BOTTOM);
        root.addView(banner, bl);
        banner.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mode == PLAY) showKeypad("Code secret parent");
            }
        });

        setupView = new TextView(this);
        setupView.setTextColor(Color.WHITE);
        setupView.setTextSize(28);
        setupView.setGravity(Gravity.CENTER);
        setupView.setBackgroundColor(0xFF102027);
        setupView.setPadding(dp(64), dp(32), dp(64), dp(32));
        setupView.setVisibility(View.GONE);
        root.addView(setupView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildMenu(root);
        buildKeypad(root);
        setContentView(root);

        if (!prefs.hasSecret()) startSetup();
        else startPlayer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (mode == MENU) closeMenu();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        stopServer();
        ui.removeCallbacksAndMessages(null);
        web.destroy();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        // Le retour ne quitte jamais l'application.
    }

    // ------------------------------------------------------------------ WebView

    private void configureWeb() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        web.setFocusable(false);
        web.setFocusableInTouchMode(false);
        web.setBackgroundColor(Color.BLACK);
        web.addJavascriptInterface(new Bridge(), "Bridge");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // Aucune navigation de la page principale : on ne quitte jamais le lecteur.
                return r.isForMainFrame();
            }

            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        recreate();
                    }
                });
                return true;
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public Bitmap getDefaultVideoPoster() {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            }
        });
    }

    private final class Bridge {
        @JavascriptInterface
        public void status(final int errors, final int code) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (errors >= 8) {
                        showBanner("Lecture impossible (erreur " + code + ").");
                    } else if (mode == PLAY) {
                        hideBanner();
                    }
                }
            });
        }

        /** Bouton cadenas (écran tactile) : ouvre le clavier du code secret. */
        @JavascriptInterface
        public void lock() {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (mode == PLAY) showKeypad("Code secret parent");
                }
            });
        }
    }

    private String origin() {
        return "https://mohammedtex.github.io";
    }

    private int loadGen = 0;

    private void startPlayer() {
        mode = PLAY;
        hideKeypad();
        setupView.setVisibility(View.GONE);
        final List<Prefs.Source> src = prefs.sources();
        final int gen = ++loadGen;
        if (src.isEmpty()) {
            web.loadDataWithBaseURL(null, "<html><body style='background:#000'></body></html>",
                    "text/html", "utf-8", null);
            if (touch()) {
                showBanner("Aucune chaîne configurée.\nTapez votre code secret ci-dessous pour en ajouter.");
                showKeypad("Code secret parent");
            } else {
                showBanner("Aucune chaîne configurée.\nTapez votre code secret pour en ajouter.");
            }
            return;
        }
        web.loadDataWithBaseURL(null, "<html><body style='background:#0f0f0f'></body></html>",
                "text/html", "utf-8", null);
        showBanner("Chargement des vidéos…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                String json;
                try {
                    json = Feed.load(src);
                } catch (Exception e) {
                    json = "{\"sources\":[],\"videos\":[],\"failed\":1}";
                }
                final String data = json;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen != loadGen || mode == SETUP) return;
                        showFeed(data);
                    }
                });
            }
        }, "feed-load").start();
    }

    private void showFeed(String data) {
        try {
            JSONObject o = new JSONObject(data);
            if (o.getJSONArray("videos").length() == 0) {
                showBanner("Impossible de charger les vidéos.\nVérifiez Internet. Nouvelle tentative dans 20 s…");
                final int gen = loadGen;
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (gen == loadGen && mode == PLAY) startPlayer();
                    }
                }, 20000);
                return;
            }
            hideBanner();
            String html = readAsset("player.html")
                    .replace("__DATA__", data.replace("</", "<\\/"))
                    .replace("__ORIGIN__", origin());
            web.loadDataWithBaseURL(origin() + "/", html, "text/html", "utf-8", null);
        } catch (Exception e) {
            showBanner("Erreur : " + e.getMessage());
        }
    }

    private String readAsset(String name) throws Exception {
        InputStream in = getAssets().open(name);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    private void showBanner(String t) {
        banner.setText(t);
        banner.setVisibility(View.VISIBLE);
    }

    private void hideBanner() {
        banner.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------ touches

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int kc = e.getKeyCode();
        if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN
                || kc == KeyEvent.KEYCODE_VOLUME_MUTE) {
            return super.dispatchKeyEvent(e);
        }
        if (mode == MENU) {
            if (kc == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) closeMenu();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (mode == PLAY && kc == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) sendToPage("B");
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && (e.getRepeatCount() == 0 || isArrow(kc))) {
            if (mode == SETUP) setupKey(kc);
            else playKey(kc, e.getRepeatCount() == 0);
        }
        return true; // tout est consommé : l'enfant ne peut rien déclencher
    }

    private static String token(int kc) {
        switch (kc) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return "U";
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return "D";
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return "L";
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return "R";
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return "O";
            default:
                if (kc >= KeyEvent.KEYCODE_0 && kc <= KeyEvent.KEYCODE_9) {
                    return String.valueOf(kc - KeyEvent.KEYCODE_0);
                }
                return null;
        }
    }

    private static boolean isArrow(int kc) {
        return kc == KeyEvent.KEYCODE_DPAD_UP || kc == KeyEvent.KEYCODE_DPAD_DOWN
                || kc == KeyEvent.KEYCODE_DPAD_LEFT || kc == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    private void sendToPage(String k) {
        web.evaluateJavascript("try{K('" + k + "')}catch(e){}", null);
    }

    private void playKey(int kc, boolean first) {
        String t = token(kc);
        if (t == null) return;
        sendToPage(t);
        if (!first) return; // touche maintenue : on navigue, mais ça ne compte pas pour le code secret
        codeToken(t);
    }

    private void codeToken(String t) {
        long now = SystemClock.uptimeMillis();
        if (now - lastKey > 6000) keyBuf.setLength(0);
        lastKey = now;
        keyBuf.append(t);
        if (keyBuf.length() > CODE_MAX) keyBuf.delete(0, keyBuf.length() - CODE_MAX);
        for (int n = CODE_MIN; n <= CODE_MAX; n++) {
            if (keyBuf.length() >= n && prefs.matches(keyBuf.substring(keyBuf.length() - n))) {
                keyBuf.setLength(0);
                hideKeypad();
                openMenu();
                return;
            }
        }
    }

    // ------------------------------------------------------------------ création du code secret

    private void startSetup() {
        stopServer();
        if (menuBox != null) menuBox.setVisibility(View.GONE);
        mode = SETUP;
        setupStage = 0;
        firstSeq = null;
        setupBuf.setLength(0);
        hideBanner();
        web.evaluateJavascript("try{pauseAll()}catch(e){}", null);
        renderSetup("Créez votre code secret.\n\nAppuyez sur " + CODE_MIN + " à " + CODE_MAX
                + " touches\n(haut, bas, gauche, droite, OK ou chiffres),\npuis attendez quelques secondes.");
        setupView.setVisibility(View.VISIBLE);
        setupView.bringToFront();
        if (touch()) {
            setupView.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.TOP);
            setupView.setTextSize(15);
            setupView.setPadding(dp(8), dp(6), dp(8), dp(6));
            showKeypad(null);
        }
    }

    private void renderSetup(String msg) {
        setupView.setText(msg);
    }

    private void setupKey(int kc) {
        String t = token(kc);
        if (t == null) return;
        setupToken(t);
    }

    private void setupToken(String t) {
        setupBuf.append(t);
        StringBuilder dots = new StringBuilder();
        for (int i = 0; i < setupBuf.length(); i++) dots.append("● ");
        renderSetup((setupStage == 0 ? "Créez votre code secret." : "Répétez le même code pour confirmer.")
                + "\n\n" + dots);
        ui.removeCallbacks(setupIdle);
        if (setupBuf.length() >= CODE_MAX) setupStep();
        else ui.postDelayed(setupIdle, touch() ? 4000 : 2500);
    }

    private void setupStep() {
        ui.removeCallbacks(setupIdle);
        String seq = setupBuf.toString();
        setupBuf.setLength(0);
        if (seq.length() < CODE_MIN) {
            setupStage = 0;
            firstSeq = null;
            renderSetup("Trop court : au moins " + CODE_MIN + " touches.\nRecommencez.");
            return;
        }
        if (setupStage == 0) {
            firstSeq = seq;
            setupStage = 1;
            renderSetup("Répétez le même code pour confirmer.");
        } else if (seq.equals(firstSeq)) {
            prefs.setSecret(seq);
            startPlayer();
        } else {
            setupStage = 0;
            firstSeq = null;
            renderSetup("Les deux codes sont différents.\nRecommencez.");
        }
    }

    // ------------------------------------------------------------------ menu parent

    private void buildMenu(FrameLayout root) {
        menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setGravity(Gravity.CENTER);
        menu.setBackgroundColor(0xF2102027);
        if (touch()) menu.setPadding(dp(24), dp(12), dp(24), dp(12));
        else menu.setPadding(dp(96), dp(32), dp(96), dp(32));
        menu.setVisibility(View.GONE);

        TextView title = new TextView(this);
        title.setText("MODE PARENT");
        title.setTextColor(Color.WHITE);
        title.setTextSize(30);
        title.setGravity(Gravity.CENTER);
        menu.addView(title);

        menuInfo = new TextView(this);
        menuInfo.setTextColor(0xFFCFD8DC);
        menuInfo.setTextSize(22);
        menuInfo.setGravity(Gravity.CENTER);
        menuInfo.setPadding(0, dp(16), 0, dp(8));
        menu.addView(menuInfo);

        closeBtn = makeButton("Reprendre la lecture", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeMenu();
            }
        });

        menu.addView(makeButton("Modifier les chaînes ici", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editChannels();
            }
        }));

        menu.addView(closeBtn);

        menu.addView(makeButton("Réglages Android TV (Wi-Fi, etc.)", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent(Settings.ACTION_SETTINGS);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Exception ignored) {
                }
            }
        }));

        homeBtn = makeButton("", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleHomeMode();
            }
        });
        menu.addView(homeBtn);

        menu.addView(makeButton("Changer le code secret", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSetup();
            }
        }));

        menu.addView(makeButton("Quitter l'application", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finishAndRemoveTask();
            }
        }));

        menuBox = new android.widget.ScrollView(this);
        menuBox.setFillViewport(true);
        menuBox.setBackgroundColor(0xFF102027);
        menuBox.setVisibility(View.GONE);
        menu.setBackgroundColor(Color.TRANSPARENT);
        menu.setVisibility(View.VISIBLE);
        menuBox.addView(menu, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(menuBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private android.widget.ScrollView menuBox;

    private void openMenu() {
        mode = MENU;
        hideKeypad();
        keyBuf.setLength(0);
        web.evaluateJavascript("try{pauseAll()}catch(e){}", null);
        String code = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
        String info;
        try {
            server = new ConfigServer(this, prefs, code, new Runnable() {
                @Override
                public void run() {
                    dirty = true;
                }
            });
            int port = server.start();
            info = touch()
                    ? "Touchez « Modifier les chaînes ici ».\n(Depuis un autre appareil du même Wi-Fi : http://"
                    + localIp() + ":" + port + " , code " + code + ")"
                    : "Pour modifier les chaînes, depuis votre téléphone (même Wi-Fi) ouvrez :\n"
                    + "http://" + localIp() + ":" + port + "\n\nCode : " + code;
        } catch (Exception e) {
            server = null;
            info = "Serveur de configuration indisponible : " + e.getMessage();
        }
        menuInfo.setText(info);
        updateHomeBtn();
        hideBanner();
        menuBox.setVisibility(View.VISIBLE);
        menuBox.bringToFront();
        menuBox.scrollTo(0, 0);
        closeBtn.requestFocus();
    }

    private void closeMenu() {
        stopServer();
        menuBox.setVisibility(View.GONE);
        if (dirty) {
            dirty = false;
            startPlayer();
        } else {
            mode = PLAY;
            web.evaluateJavascript("try{resumeAll()}catch(e){}", null);
        }
    }

    private void stopServer() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    private ComponentName homeAlias() {
        return new ComponentName(this, "com.kidtv.safe.HomeAlias");
    }

    private boolean homeModeOn() {
        return getPackageManager().getComponentEnabledSetting(homeAlias())
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    private void toggleHomeMode() {
        boolean on = homeModeOn();
        getPackageManager().setComponentEnabledSetting(homeAlias(),
                on ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP);
        updateHomeBtn();
    }

    private void updateHomeBtn() {
        homeBtn.setText(homeModeOn()
                ? "Mode lanceur : ACTIVÉ (désactiver)"
                : "Mode lanceur : désactivé (activer)");
    }



    // ------------------------------------------------------------------ édition des chaînes sur l'appareil

    private void editChannels() {
        final ConfigServer cs = new ConfigServer(this, prefs, "", new Runnable() {
            @Override
            public void run() {
                dirty = true;
            }
        });
        final android.widget.EditText ed = new android.widget.EditText(this);
        ed.setText(cs.currentText());
        ed.setHint("Nom | @identifiant\n(une chaîne par ligne)");
        ed.setMinLines(5);
        ed.setGravity(Gravity.TOP | Gravity.START);
        ed.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Chaînes autorisées")
                .setMessage("Une ligne par chaîne : Nom | @identifiant (ou lien YouTube, UC…, playlist PL…)")
                .setView(ed)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        final String text = ed.getText().toString();
                        menuInfo.setText("Vérification des chaînes…");
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final String[] r = cs.saveReport(text);
                                ui.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (isFinishing()) return;
                                        menuInfo.setText(r[0]);
                                        closeBtn.requestFocus();
                                    }
                                });
                            }
                        }, "save-channels").start();
                    }
                })
                .show();
    }

    // ------------------------------------------------------------------ clavier tactile (téléphone)

    private LinearLayout keypad;
    private TextView keypadTitle;
    private int keypadCount = 0;

    private boolean touch() {
        return getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
    }

    private void buildKeypad(FrameLayout root) {
        keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setGravity(Gravity.CENTER);
        keypad.setBackgroundColor(0xE6000000);
        keypad.setPadding(dp(12), dp(8), dp(12), dp(8));
        keypad.setVisibility(View.GONE);
        keypad.setClickable(true);

        keypadTitle = new TextView(this);
        keypadTitle.setTextColor(Color.WHITE);
        keypadTitle.setTextSize(18);
        keypadTitle.setGravity(Gravity.CENTER);
        keypad.addView(keypadTitle);

        String[][] rows = {
                {"", "U", "", "1", "2", "3"},
                {"L", "O", "R", "4", "5", "6"},
                {"", "D", "", "7", "8", "9"},
                {"", "", "", "", "0", "X"}};
        for (String[] r : rows) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER);
            for (final String t : r) {
                if (t.isEmpty()) {
                    View sp = new View(this);
                    row.addView(sp, new LinearLayout.LayoutParams(dp(52), dp(40)));
                    continue;
                }
                String label;
                switch (t) {
                    case "U": label = "▲"; break;
                    case "D": label = "▼"; break;
                    case "L": label = "◀"; break;
                    case "R": label = "▶"; break;
                    case "O": label = "OK"; break;
                    case "X": label = "✕"; break;
                    default: label = t;
                }
                Button b = new Button(this);
                b.setText(label);
                b.setAllCaps(false);
                b.setTextSize(16);
                b.setTextColor(Color.WHITE);
                b.setBackground(rect(t.equals("X") ? 0xFF8E2424 : 0xFF37474F));
                b.setPadding(0, 0, 0, 0);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        keypadPress(t);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(38));
                lp.setMargins(dp(2), dp(2), dp(2), dp(2));
                row.addView(b, lp);
            }
            keypad.addView(row);
        }
        root.addView(keypad, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
    }

    private void keypadPress(String t) {
        if (t.equals("X")) {
            if (mode == PLAY) {
                hideKeypad();
                keyBuf.setLength(0);
            }
            return;
        }
        if (mode == SETUP) {
            setupToken(t);
        } else if (mode == PLAY) {
            keypadCount++;
            StringBuilder d = new StringBuilder("Code secret parent\n");
            for (int i = 0; i < keypadCount; i++) d.append("● ");
            keypadTitle.setText(d);
            codeToken(t);
        }
    }

    private void showKeypad(String title) {
        keypadCount = 0;
        keyBuf.setLength(0);
        if (title == null) {
            keypadTitle.setVisibility(View.GONE);
        } else {
            keypadTitle.setVisibility(View.VISIBLE);
            keypadTitle.setText(title);
        }
        keypad.setVisibility(View.VISIBLE);
        keypad.bringToFront();
    }

    private void hideKeypad() {
        if (keypad != null) keypad.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------ utilitaires UI

    private Button makeButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(22);
        b.setTextColor(Color.WHITE);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, rect(0xFF1E88E5));
        d.addState(new int[]{}, rect(0xFF37474F));
        b.setBackground(d);
        b.setFocusable(true);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable rect(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(10));
        return g;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return "adresse-de-la-télé";
    }
}
