package com.educacaomutum.app;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

/**
 * App "Educação Mutum": mostra o app web (app.educacao-mutum.com) e cuida das notificações
 * de forma nativa, pelo Firebase Cloud Messaging, sem depender do Chrome.
 *
 * O app web conversa com esta tela pelo objeto JavaScript "AndroidApp":
 *   AndroidApp.ativarNotificacoes()  -> pede a permissão (se preciso) e devolve o token do aparelho
 *   AndroidApp.obterToken()          -> devolve o token só se a permissão já foi dada (sem perguntar)
 *   AndroidApp.abrirConfiguracoes()  -> abre a tela de notificações do app no Android
 * A resposta volta em window.__respostaNativa(token, situacao), com situacao = ok | pendente | negado | bloqueado | erro.
 */
public class MainActivity extends Activity {

    static final String BASE = "https://app.educacao-mutum.com/";
    static final String HOST = "app.educacao-mutum.com";
    static final String CANAL = "avisos";
    private static final int PEDIDO_NOTIFICACAO = 77;

    private WebView web;

    @Override
    protected void onCreate(Bundle estado) {
        super.onCreate(estado);
        criarCanal(this);

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSupportMultipleWindows(false);
        s.setUserAgentString(s.getUserAgentString() + " EducacaoMutumApp/1");
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        web.addJavascriptInterface(new Ponte(), "AndroidApp");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (HOST.equals(u.getHost())) return false; // páginas do próprio app ficam aqui dentro
                abrirFora(u);                                 // links externos abrem no navegador
                return true;
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError erro) {
                if (req.isForMainFrame()) mostrarSemConexao();
            }
        });

        if (estado != null) web.restoreState(estado);
        else web.loadUrl(urlDoIntent(getIntent()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String id = intent.getStringExtra("avisoId");
        if (id != null && !id.isEmpty()) web.loadUrl(urlDoIntent(intent));
    }

    private String urlDoIntent(Intent intent) {
        String id = intent != null ? intent.getStringExtra("avisoId") : null;
        return (id != null && !id.isEmpty()) ? BASE + "#/avisos/" + Uri.encode(id) : BASE;
    }

    @Override
    protected void onSaveInstanceState(Bundle saida) {
        super.onSaveInstanceState(saida);
        web.saveState(saida);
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
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    private void abrirFora(Uri u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u));
        } catch (Exception ignorado) { /* nenhum app para abrir o link */ }
    }

    private void mostrarSemConexao() {
        String html = "<html><body style='font-family:sans-serif;text-align:center;padding:3rem 1.5rem;color:#1C2333'>"
                + "<h2 style='color:#00339A'>Sem conexão</h2>"
                + "<p>Não foi possível abrir o Educação Mutum. Verifique sua internet.</p>"
                + "<p><a href='" + BASE + "' style='display:inline-block;background:#00339A;color:#fff;padding:.8rem 1.4rem;"
                + "border-radius:10px;text-decoration:none'>Tentar de novo</a></p></body></html>";
        web.loadDataWithBaseURL(BASE, html, "text/html", "utf-8", BASE);
    }

    // ---------------- Notificações ----------------

    static void criarCanal(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel canal = new NotificationChannel(CANAL, "Avisos da Secretaria", NotificationManager.IMPORTANCE_HIGH);
            canal.setDescription("Comunicados da Secretaria Municipal de Educação de Mutum");
            canal.enableVibration(true);
            c.getSystemService(NotificationManager.class).createNotificationChannel(canal);
        }
    }

    private boolean permissaoConcedida() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean notificacoesLigadasNoSistema() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null || !nm.areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel canal = nm.getNotificationChannel(CANAL);
            if (canal != null && canal.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        }
        return true;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("educacao_mutum", MODE_PRIVATE);
    }

    private void prepararNotificacoes(boolean podePerguntar) {
        if (!permissaoConcedida()) {
            if (!podePerguntar) { responder(null, "pendente"); return; }
            boolean jaPerguntou = prefs().getBoolean("perguntou", false);
            // Se o Android já não mostra mais a pergunta (recusada duas vezes), leva direto às configurações.
            if (jaPerguntou && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                responder(null, "bloqueado");
                return;
            }
            prefs().edit().putBoolean("perguntou", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, PEDIDO_NOTIFICACAO);
            return;
        }
        if (!notificacoesLigadasNoSistema()) { responder(null, "bloqueado"); return; }
        buscarToken();
    }

    @Override
    public void onRequestPermissionsResult(int codigo, String[] permissoes, int[] resultados) {
        super.onRequestPermissionsResult(codigo, permissoes, resultados);
        if (codigo != PEDIDO_NOTIFICACAO) return;
        boolean ok = resultados.length > 0 && resultados[0] == PackageManager.PERMISSION_GRANTED;
        if (ok) buscarToken();
        else responder(null, "negado");
    }

    private void buscarToken() {
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(t -> {
            if (t.isSuccessful() && t.getResult() != null) responder(t.getResult(), "ok");
            else responder(null, "erro");
        });
    }

    private void responder(String token, String situacao) {
        String js = "window.__respostaNativa && window.__respostaNativa("
                + JSONObject.quote(token == null ? "" : token) + "," + JSONObject.quote(situacao) + ")";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    private void abrirConfiguracoesNotificacao() {
        try {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        } catch (Exception e) {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
            startActivity(i);
        }
    }

    /** Objeto que o app web enxerga como window.AndroidApp */
    class Ponte {
        @JavascriptInterface
        public boolean nativo() { return true; }

        @JavascriptInterface
        public void ativarNotificacoes() { runOnUiThread(() -> prepararNotificacoes(true)); }

        @JavascriptInterface
        public void obterToken() { runOnUiThread(() -> prepararNotificacoes(false)); }

        @JavascriptInterface
        public void abrirConfiguracoes() { runOnUiThread(MainActivity.this::abrirConfiguracoesNotificacao); }

        @JavascriptInterface
        public String versao() { return "nativo-1"; }
    }
}
