package com.vfs.passport;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private static final int PERMISSION_REQUEST = 100;
    private static final int GALLERY_REQUEST = 101;

    // Callback para o WebView quando o utilizador escolhe ficheiro
    private ValueCallback<Uri[]> filePathCallback;

    // Interface JavaScript → Java para abrir galeria interna
    public class VFSBridge {
        @JavascriptInterface
        public void openGallery() {
            runOnUiThread(() -> showGalleryPicker());
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        webView = findViewById(R.id.webview);
        setupWebView();
        requestPermissions();
    }

    private void setupWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setUserAgentString(
            "Mozilla/5.0 (Linux; Android 12; Mobile) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        );

        // Adicionar interface JavaScript
        webView.addJavascriptInterface(new VFSBridge(), "VFSAndroid");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                // Injectar JS que interceta o "Browse Files" e chama a bridge nativa
                injectInterceptor();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView webView,
                    ValueCallback<Uri[]> filePath,
                    FileChooserParams fileChooserParams) {
                // Interceptar o file chooser nativo — guardar callback e abrir galeria interna
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = filePath;
                showGalleryPicker();
                return true;
            }
        });

        webView.loadUrl("https://visa.vfsglobal.com/ago/en/prt/");
    }

    private void injectInterceptor() {
        String js =
            "(function() {" +
            "  if (window._vfsAndroidDone) return;" +
            "  window._vfsAndroidDone = true;" +
            "  var KEYWORDS = ['browse','procurar','arquivo','ficheiro','upload','carregar','escolher'];" +
            "  function intercept(el) {" +
            "    if (el._vfsDone) return;" +
            "    el._vfsDone = true;" +
            "    var txt = (el.textContent||'').toLowerCase().trim();" +
            "    if (KEYWORDS.some(function(k){return txt.indexOf(k)>=0;}) && txt.length<60) {" +
            "      ['click','touchend'].forEach(function(evt) {" +
            "        el.addEventListener(evt, function(e) {" +
            "          e.preventDefault(); e.stopImmediatePropagation();" +
            "          if (window.VFSAndroid) window.VFSAndroid.openGallery();" +
            "        }, true);" +
            "      });" +
            "    }" +
            "  }" +
            "  document.querySelectorAll('input[type=file]').forEach(function(el){" +
            "    el.style.display='none';" +
            "    el.click=function(){};" +
            "  });" +
            "  document.querySelectorAll('a,button,span,label').forEach(intercept);" +
            "  new MutationObserver(function(){" +
            "    document.querySelectorAll('a,button,span,label').forEach(intercept);" +
            "    document.querySelectorAll('input[type=file]').forEach(function(el){" +
            "      el.style.display='none'; el.click=function(){};" +
            "    });" +
            "  }).observe(document.documentElement,{childList:true,subtree:true});" +
            "})();";
        webView.evaluateJavascript(js, null);
    }

    private void showGalleryPicker() {
        // Verificar permissões primeiro
        if (!hasStoragePermission()) {
            requestPermissions();
            return;
        }
        // Abrir actividade de galeria interna
        android.content.Intent intent = new android.content.Intent(this, GalleryActivity.class);
        startActivityForResult(intent, GALLERY_REQUEST);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == GALLERY_REQUEST && resultCode == RESULT_OK && data != null) {
            String imagePath = data.getStringExtra("image_path");
            if (imagePath != null && filePathCallback != null) {
                // Converter imagem para PNG < 2MB e injectar no WebView
                processAndInjectImage(imagePath);
            } else if (filePathCallback != null) {
                filePathCallback.onReceiveValue(null);
                filePathCallback = null;
            }
        } else if (filePathCallback != null) {
            filePathCallback.onReceiveValue(null);
            filePathCallback = null;
        }
    }

    private void processAndInjectImage(String imagePath) {
        new Thread(() -> {
            try {
                // Descodificar imagem
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(imagePath, opts);

                // Calcular escala para max 1024px
                int maxDim = 1024;
                int scale = 1;
                while (opts.outWidth / scale > maxDim || opts.outHeight / scale > maxDim) {
                    scale *= 2;
                }
                opts.inJustDecodeBounds = false;
                opts.inSampleSize = scale;
                Bitmap bitmap = BitmapFactory.decodeFile(imagePath, opts);

                if (bitmap == null) {
                    runOnUiThread(() -> {
                        Toast.makeText(this, "Erro ao carregar imagem", Toast.LENGTH_SHORT).show();
                        filePathCallback.onReceiveValue(null);
                        filePathCallback = null;
                    });
                    return;
                }

                // Comprimir para PNG até < 1.8MB
                byte[] pngBytes = compressToPNG(bitmap, 1.8 * 1024 * 1024);
                bitmap.recycle();

                // Guardar PNG temporário
                java.io.File tmpFile = new java.io.File(getCacheDir(), "passport_upload.png");
                java.io.FileOutputStream fos = new java.io.FileOutputStream(tmpFile);
                fos.write(pngBytes);
                fos.close();

                Uri fileUri = androidx.core.content.FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".provider",
                    tmpFile
                );

                runOnUiThread(() -> {
                    if (filePathCallback != null) {
                        filePathCallback.onReceiveValue(new Uri[]{fileUri});
                        filePathCallback = null;
                    }
                });

            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(this, "Erro: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    if (filePathCallback != null) {
                        filePathCallback.onReceiveValue(null);
                        filePathCallback = null;
                    }
                });
            }
        }).start();
    }

    private byte[] compressToPNG(Bitmap original, double maxBytes) {
        Bitmap current = original;
        while (true) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            current.compress(Bitmap.CompressFormat.PNG, 100, baos);
            byte[] bytes = baos.toByteArray();
            if (bytes.length <= maxBytes || current.getWidth() < 200) {
                if (current != original) current.recycle();
                return bytes;
            }
            // Reduzir 20%
            int newW = (int)(current.getWidth() * 0.8);
            int newH = (int)(current.getHeight() * 0.8);
            Bitmap smaller = Bitmap.createScaledBitmap(current, newW, newH, true);
            if (current != original) current.recycle();
            current = smaller;
        }
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(this,
                Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
        } else {
            return ContextCompat.checkSelfPermission(this,
                Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void requestPermissions() {
        String perm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            ? Manifest.permission.READ_MEDIA_IMAGES
            : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{perm}, PERMISSION_REQUEST);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public void onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
