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
import android.widget.Toast;

public class MainActivity extends Activity {
    private WebView webView;
    private WebView printWebView;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);
        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setDomStorageEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowUniversalAccessFromFileURLs(true);
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient());
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.loadUrl("file:///android_asset/index.html");
    }

    public class AndroidBridge {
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
