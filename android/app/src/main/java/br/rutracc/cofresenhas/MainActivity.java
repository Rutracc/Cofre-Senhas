package br.rutracc.cofresenhas;

import android.Manifest;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.view.View;
import android.view.WindowManager;
import org.json.JSONObject;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyPermanentlyInvalidatedException;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    private static final int ESCOLHER_ARQUIVO = 1;
    private WebView web;
    private ValueCallback<Uri[]> retornoArquivo;
    private long saiuEm = 0;
    private boolean pedindo = false;
    private boolean paginaPronta = false;
    private String googlePendente = null; // login com Google que chegou antes da página abrir

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // App de senhas: bloqueia print de tela e a miniatura na lista de apps recentes
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        web = new WebView(this);
        web.setBackgroundColor(0xFF000000);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);      // guarda a cópia criptografada no celular
        s.setAllowFileAccess(true);
        s.setAllowUniversalAccessFromFileURLs(true); // permite falar com o Firebase (sincronização)
        s.setTextZoom(100);
        s.setSupportZoom(false);           // sem zoom
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                paginaPronta = true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (retornoArquivo != null) retornoArquivo.onReceiveValue(null);
                retornoArquivo = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try {
                    startActivityForResult(Intent.createChooser(i, "Escolha o arquivo"), ESCOLHER_ARQUIVO);
                } catch (Exception e) {
                    retornoArquivo = null;
                    return false;
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Ponte(), "Android");
        web.loadUrl("file:///android_asset/www/index.html");

        receberLinkGoogle(getIntent());
        if (travaAtiva()) { web.setVisibility(View.INVISIBLE); pedirDigital(false); }
    }

    // ---------- Volta do login com Google (link br.rutracc.cofresenhas://login?r=...&e=...) ----------
    private void receberLinkGoogle(Intent it) {
        if (it == null) return;
        Uri u = it.getData();
        if (u == null || !"br.rutracc.cofresenhas".equals(u.getScheme())) return;
        String r = u.getQueryParameter("r");
        String e = u.getQueryParameter("e");
        if (r == null || r.isEmpty()) return;
        if (paginaPronta && web != null) {
            web.evaluateJavascript("window.googleRetorno&&googleRetorno(" + JSONObject.quote(r) + "," + JSONObject.quote(e == null ? "" : e) + ")", null);
        } else {
            try {
                JSONObject o = new JSONObject();
                o.put("r", r);
                o.put("e", e == null ? "" : e);
                googlePendente = o.toString();
            } catch (Exception ignored) { }
        }
        it.setData(null);
    }

    @Override
    protected void onNewIntent(Intent it) {
        super.onNewIntent(it);
        setIntent(it);
        receberLinkGoogle(it);
    }

    // ---------- Trava por digital ----------
    private boolean travaAtiva() { return getSharedPreferences("config", MODE_PRIVATE).getBoolean("trava", false); }
    private void salvarTrava(boolean v) { getSharedPreferences("config", MODE_PRIVATE).edit().putBoolean("trava", v).apply(); }

    @Override
    protected void onStop() { super.onStop(); if (!pedindo) saiuEm = System.currentTimeMillis(); }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Voltou depois de mais de 1 minuto fora: pede a digital de novo
        if (travaAtiva() && !pedindo && saiuEm > 0 && System.currentTimeMillis() - saiuEm > 60000) {
            web.setVisibility(View.INVISIBLE);
            pedirDigital(false);
        }
    }

    private void avisarPagina(boolean ok, String msg) {
        web.evaluateJavascript("window.travaResultado&&travaResultado(" + ok + "," + JSONObject.quote(msg == null ? "" : msg) + ")", null);
    }

    /** ativando=true: o usuário está ligando a trava (não fecha o app se cancelar). */
    private void pedirDigital(final boolean ativando) {
        if (Build.VERSION.SDK_INT < 28) {
            web.setVisibility(View.VISIBLE);
            if (ativando) avisarPagina(false, "este Android é antigo demais para a trava por digital");
            return;
        }
        pedindo = true;
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(this)
                .setTitle("Cofre de Senhas")
                .setSubtitle(ativando ? "Confirme sua digital para ligar a trava" : "Use sua digital para entrar");
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else if (Build.VERSION.SDK_INT == 29) {
            b.setDeviceCredentialAllowed(true);
        } else {
            b.setNegativeButton("Cancelar", getMainExecutor(), (d, w) -> {
                pedindo = false;
                if (ativando) { web.setVisibility(View.VISIBLE); avisarPagina(false, "cancelado"); }
                else finish();
            });
        }
        b.build().authenticate(new CancellationSignal(), getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                pedindo = false; saiuEm = 0;
                web.setVisibility(View.VISIBLE);
                if (ativando) { salvarTrava(true); avisarPagina(true, ""); }
            }

            @Override
            public void onAuthenticationError(int codigo, CharSequence msg) {
                pedindo = false;
                boolean semDigital = codigo == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS
                        || codigo == BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT
                        || codigo == BiometricPrompt.BIOMETRIC_ERROR_HW_UNAVAILABLE
                        || (Build.VERSION.SDK_INT >= 29 && codigo == BiometricPrompt.BIOMETRIC_ERROR_NO_DEVICE_CREDENTIAL);
                if (ativando) {
                    web.setVisibility(View.VISIBLE);
                    avisarPagina(false, semDigital ? "cadastre uma digital ou senha de tela nas configurações do celular" : String.valueOf(msg));
                } else if (semDigital) {
                    // Sem digital/senha cadastrada no celular: não deixa o usuário trancado do lado de fora
                    web.setVisibility(View.VISIBLE);
                } else {
                    finish();
                }
            }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == ESCOLHER_ARQUIVO && retornoArquivo != null) {
            Uri[] r = null;
            if (res == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
            retornoArquivo.onReceiveValue(r);
            retornoArquivo = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    // ---------- Entrar com a digital: a senha mestra fica cifrada com uma chave do chip de segurança ----------
    private static final String KS_NOME = "AndroidKeyStore";
    private static final String KS_ALIAS = "cofre_bio_v1";

    private SecretKey chaveBio(boolean nova) throws Exception {
        KeyStore ks = KeyStore.getInstance(KS_NOME);
        ks.load(null);
        if (nova && ks.containsAlias(KS_ALIAS)) ks.deleteEntry(KS_ALIAS);
        if (!ks.containsAlias(KS_ALIAS)) {
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KS_NOME);
            KeyGenParameterSpec.Builder b = new KeyGenParameterSpec.Builder(KS_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setUserAuthenticationRequired(true)
                    .setInvalidatedByBiometricEnrollment(true);
            if (Build.VERSION.SDK_INT >= 30) {
                b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG);
            }
            kg.init(b.build());
            return kg.generateKey();
        }
        return (SecretKey) ks.getKey(KS_ALIAS, null);
    }

    private void bioLimpar() {
        getSharedPreferences("bio", MODE_PRIVATE).edit().clear().apply();
        try {
            KeyStore ks = KeyStore.getInstance(KS_NOME);
            ks.load(null);
            if (ks.containsAlias(KS_ALIAS)) ks.deleteEntry(KS_ALIAS);
        } catch (Exception ignored) { }
    }

    private void bioAvisar(final String op, final boolean ok, final String dado) {
        runOnUiThread(() -> web.evaluateJavascript("window.bioResultado&&bioResultado("
                + JSONObject.quote(op) + "," + ok + "," + JSONObject.quote(dado == null ? "" : dado) + ")", null));
    }

    /** cifrar=true: guarda a senha (liga a digital). cifrar=false: abre a senha guardada. */
    private void bioPrompt(final boolean cifrar, final String senha) {
        final String op = cifrar ? "ativar" : "entrar";
        if (Build.VERSION.SDK_INT < 28) { bioAvisar(op, false, "este Android é antigo demais para a digital"); return; }
        final SharedPreferences sp = getSharedPreferences("bio", MODE_PRIVATE);
        Cipher preparado = null;
        try {
            preparado = Cipher.getInstance("AES/GCM/NoPadding");
            if (cifrar) {
                preparado.init(Cipher.ENCRYPT_MODE, chaveBio(true));
            } else {
                String iv = sp.getString("iv", null);
                if (iv == null || !sp.contains("ct")) { bioAvisar(op, false, "nao_ativado"); return; }
                preparado.init(Cipher.DECRYPT_MODE, chaveBio(false), new GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)));
            }
        } catch (KeyPermanentlyInvalidatedException e) {
            bioLimpar();
            bioAvisar(op, false, "invalidada");
            return;
        } catch (Exception e) {
            bioAvisar(op, false, String.valueOf(e.getMessage()));
            return;
        }
        final Cipher cifra = preparado;
        pedindo = true;
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(this)
                .setTitle("Cofre de Senhas")
                .setSubtitle(cifrar ? "Confirme sua digital para ligar" : "Use sua digital para abrir o cofre")
                .setNegativeButton("Usar senha mestra", getMainExecutor(), (d, w) -> {
                    pedindo = false;
                    bioAvisar(op, false, "cancelado");
                });
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG);
        }
        b.build().authenticate(new BiometricPrompt.CryptoObject(cifra), new CancellationSignal(), getMainExecutor(),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                        pedindo = false; saiuEm = 0;
                        try {
                            Cipher c = r.getCryptoObject().getCipher();
                            if (cifrar) {
                                byte[] ct = c.doFinal(senha.getBytes(StandardCharsets.UTF_8));
                                sp.edit().putString("iv", Base64.encodeToString(c.getIV(), Base64.NO_WRAP))
                                        .putString("ct", Base64.encodeToString(ct, Base64.NO_WRAP)).apply();
                                bioAvisar("ativar", true, "");
                            } else {
                                byte[] pt = c.doFinal(Base64.decode(sp.getString("ct", ""), Base64.NO_WRAP));
                                bioAvisar("entrar", true, new String(pt, StandardCharsets.UTF_8));
                            }
                        } catch (Exception e) {
                            bioAvisar(op, false, String.valueOf(e.getMessage()));
                        }
                    }

                    @Override
                    public void onAuthenticationError(int codigo, CharSequence msg) {
                        pedindo = false;
                        boolean cancelou = codigo == 10 || codigo == 5; // 10 = cancelado pelo usuário, 5 = cancelado
                        bioAvisar(op, false, cancelou ? "cancelado" : String.valueOf(msg));
                    }
                });
    }

    private static final String NOME_BACKUP = "CofreSenhas-backup.cofre";

    // Android 9 ou anterior precisa de permissão para mexer na pasta Download
    private boolean temPermissao() {
        if (Build.VERSION.SDK_INT >= 29) return true;
        if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return true;
        runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2));
        return false;
    }

    // Procura o backup que este app já salvou na pasta Download (Android 10+)
    @android.annotation.TargetApi(29)
    private Uri acharBackup() {
        ContentResolver cr = getContentResolver();
        Uri col = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        try (Cursor c = cr.query(col, new String[]{MediaStore.Downloads._ID},
                MediaStore.Downloads.DISPLAY_NAME + "=?", new String[]{NOME_BACKUP},
                MediaStore.Downloads.DATE_MODIFIED + " DESC")) {
            if (c != null && c.moveToFirst()) return ContentUris.withAppendedId(col, c.getLong(0));
        } catch (Exception ignored) { }
        return null;
    }

    class Ponte {
        @JavascriptInterface
        public boolean travaDisponivel() { return Build.VERSION.SDK_INT >= 28; }

        @JavascriptInterface
        public boolean travaAtiva() { return MainActivity.this.travaAtiva(); }

        @JavascriptInterface
        public void ativarTrava() { runOnUiThread(() -> pedirDigital(true)); }

        @JavascriptInterface
        public void desativarTrava() { salvarTrava(false); }

        @JavascriptInterface
        public boolean bioDisponivel() {
            if (Build.VERSION.SDK_INT < 28) return false;
            if (Build.VERSION.SDK_INT == 28) return true;
            try {
                BiometricManager bm = getSystemService(BiometricManager.class);
                if (bm == null) return false;
                if (Build.VERSION.SDK_INT >= 30) {
                    return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS;
                }
                return bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
            } catch (Exception e) {
                return false;
            }
        }

        @JavascriptInterface
        public boolean bioAtiva() { return getSharedPreferences("bio", MODE_PRIVATE).contains("ct"); }

        @JavascriptInterface
        public void bioAtivar(String senha) { runOnUiThread(() -> bioPrompt(true, senha)); }

        @JavascriptInterface
        public void bioEntrar() { runOnUiThread(() -> bioPrompt(false, null)); }

        @JavascriptInterface
        public void bioDesativar() { bioLimpar(); }

        /** Abre o navegador para o login com Google (só endereços https). */
        @JavascriptInterface
        public void abrirNavegador(String url) {
            if (url == null || !url.startsWith("https://")) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Nenhum navegador encontrado", Toast.LENGTH_SHORT).show();
                }
            });
        }

        /** Login com Google que chegou antes de a página abrir (devolve uma vez só). */
        @JavascriptInterface
        public String pegarGoogle() {
            String g = googlePendente;
            googlePendente = null;
            return g == null ? "" : g;
        }

        @JavascriptInterface
        public String salvarBackup(String texto) {
            try {
                byte[] dados = texto.getBytes(StandardCharsets.UTF_8);
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentResolver cr = getContentResolver();
                    Uri uri = acharBackup();
                    if (uri == null) {
                        ContentValues v = new ContentValues();
                        v.put(MediaStore.Downloads.DISPLAY_NAME, NOME_BACKUP);
                        v.put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream");
                        v.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                        uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                    }
                    if (uri == null) return "pasta Download indisponível";
                    try (OutputStream os = cr.openOutputStream(uri, "wt")) { os.write(dados); }
                } else {
                    if (!temPermissao()) return "permissao";
                    File pasta = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                    pasta.mkdirs();
                    try (FileOutputStream os = new FileOutputStream(new File(pasta, NOME_BACKUP), false)) { os.write(dados); }
                }
                return "ok";
            } catch (Exception e) {
                return String.valueOf(e.getMessage());
            }
        }

        @JavascriptInterface
        public void copiar(String texto) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData cd = ClipData.newPlainText("Cofre de Senhas", texto);
            if (Build.VERSION.SDK_INT >= 33) {
                // pede ao Android para não mostrar o texto copiado na prévia da área de transferência
                android.os.PersistableBundle pb = new android.os.PersistableBundle();
                pb.putBoolean("android.content.extra.IS_SENSITIVE", true);
                cd.getDescription().setExtras(pb);
            }
            cm.setPrimaryClip(cd);
        }
    }
}
