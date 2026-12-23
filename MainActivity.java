package com.noapara.paymentsms;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.print.PrintAttributes;
import android.print.PrintJob;
import android.print.PrintManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.widget.Toast;

public class MainActivity extends Activity {
    private WebView webView;
    private WebView printWebView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService networkExecutor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowUniversalAccessFromFileURLs(true);
        webView.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.loadUrl("file:///android_asset/index.html");
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void fetchUrl(String url, String callbackName) {
            networkExecutor.execute(() -> {
                HttpURLConnection connection = null;
                String body = "";
                boolean ok = false;
                try {
                    URL target = new URL(url);
                    connection = (HttpURLConnection) target.openConnection();
                    connection.setRequestMethod("GET");
                    connection.setConnectTimeout(8000);
                    connection.setReadTimeout(12000);
                    connection.setUseCaches(false);
                    int code = connection.getResponseCode();
                    InputStream stream = (code >= 200 && code < 300) ? connection.getInputStream() : connection.getErrorStream();
                    if (stream != null) {
                        StringBuilder result = new StringBuilder();
                        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                            String line;
                            while ((line = reader.readLine()) != null) result.append(line);
                        }
                        body = result.toString();
                    }
                    ok = code >= 200 && code < 300;
                    if (!ok) body = "HTTP " + code;
                } catch (Exception e) {
                    body = e.getMessage() == null ? "Network error" : e.getMessage();
                } finally {
                    if (connection != null) connection.disconnect();
                }
                final boolean success = ok;
                final String responseBody = body;
                runOnUiThread(() -> {
                    if (webView == null) return;
                    String safeName = callbackName.replaceAll("[^A-Za-z0-9_]", "");
                    String encoded = org.json.JSONObject.quote(responseBody);
                    webView.evaluateJavascript("window['" + safeName + "'] && window['" + safeName + "'](" + success + "," + encoded + ");", null);
                });
            });
        }

        @JavascriptInterface
        public void copyText(String text) {
            runOnUiThread(() -> {
                ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                clipboard.setPrimaryClip(ClipData.newPlainText("Payment SMS", text));
                Toast.makeText(MainActivity.this, "SMS কপি হয়েছে", Toast.LENGTH_SHORT).show();
            });
        }

        @JavascriptInterface
        public void shareText(String text) {
            runOnUiThread(() -> {
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("text/plain");
                intent.putExtra(Intent.EXTRA_TEXT, text);
                startActivity(Intent.createChooser(intent, "SMS শেয়ার করুন"));
            });
        }

        @JavascriptInterface
        public void printHtml(String html, String token) {
            runOnUiThread(() -> {
                printWebView = new WebView(MainActivity.this);
                printWebView.setWebViewClient(new WebViewClient() {
                    @Override
                    public void onPageFinished(WebView view, String url) {
                        PrintManager manager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                        // কাগজের সাইজ জোর করে A4 করা হচ্ছে না।
                        // প্রিন্টার/প্রিন্ট সার্ভিস নিজের উপযুক্ত পেপার সাইজ বেছে নেবে।
                        PrintAttributes attributes = new PrintAttributes.Builder()
                                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                                .build();
                        PrintJob job = manager.print(
                                "Noapara Payment Receipt",
                                printWebView.createPrintDocumentAdapter("Noapara Payment Receipt"),
                                attributes
                        );
                        watchPrintJob(job, token, System.currentTimeMillis());
                    }
                });
                printWebView.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
            });
        }
    }

    private void watchPrintJob(PrintJob job, String token, long startedAt) {
        handler.postDelayed(() -> {
            if (job.isCompleted()) {
                sendPrintResult(token, true);
                cleanupPrintWebView();
            } else if (job.isFailed() || job.isCancelled()) {
                sendPrintResult(token, false);
                cleanupPrintWebView();
            } else if (System.currentTimeMillis() - startedAt > 10 * 60 * 1000L) {
                sendPrintResult(token, false);
                cleanupPrintWebView();
            } else {
                watchPrintJob(job, token, startedAt);
            }
        }, 1000);
    }

    private void cleanupPrintWebView() {
        if (printWebView != null) {
            try {
                printWebView.stopLoading();
                printWebView.destroy();
            } catch (Exception ignored) { }
            printWebView = null;
        }
    }

    private void sendPrintResult(String token, boolean success) {
        if (webView == null) return;
        String safeToken = token == null ? "" : token.replace("\\", "").replace("'", "");
        String js = "window.onNativePrintResult && window.onNativePrintResult('" + safeToken + "'," + success + ");";
        webView.evaluateJavascript(js, null);
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
