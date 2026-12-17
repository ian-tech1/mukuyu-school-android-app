package com.mukuyujuniorschool.portal;

import android.content.Context;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class DownloadBridgeFacadeTest {
    public static final class TestBridge {
        @JavascriptInterface
        public String legacyValue(String value) {
            return "native:" + value;
        }
    }

    @Test
    public void mainFrameCanShadowNativeInterfaceAndForwardLegacyPortalCalls() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AtomicReference<WebView> webViewRef = new AtomicReference<>();
        CountDownLatch loaded = new CountDownLatch(1);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            WebView webView = new WebView(context);
            webView.getSettings().setJavaScriptEnabled(true);
            webView.addJavascriptInterface(new TestBridge(), "MukuyuDownloads");
            webView.setWebViewClient(new WebViewClient() {
                @Override public void onPageFinished(WebView view, String url) { loaded.countDown(); }
            });
            webViewRef.set(webView);
            webView.loadDataWithBaseURL("https://mukuyujs.vercel.app/", "<html><body>bridge</body></html>", "text/html", "UTF-8", null);
        });
        assertTrue("WebView page did not finish loading", loaded.await(10, TimeUnit.SECONDS));

        CountDownLatch evaluated = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> webViewRef.get().evaluateJavascript(
            "(function(){var nativeBridge=window.MukuyuDownloads;var facade={legacyValue:function(){return nativeBridge.legacyValue.apply(nativeBridge,arguments)}};"
                + "Object.defineProperty(window,'MukuyuDownloads',{value:facade,writable:false,configurable:true});"
                + "return window.MukuyuDownloads.legacyValue('portal')})()",
            value -> { result.set(value); evaluated.countDown(); }));
        assertTrue("JavaScript facade evaluation timed out", evaluated.await(10, TimeUnit.SECONDS));
        assertEquals("\"native:portal\"", result.get());
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            WebView webView = webViewRef.get();
            webView.stopLoading();
            webView.destroy();
        });
    }
}
