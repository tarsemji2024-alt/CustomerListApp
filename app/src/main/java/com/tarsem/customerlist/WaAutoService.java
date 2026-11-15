package com.tarsem.customerlist;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;
import java.util.Locale;

/**
 * WhatsApp का "भेजें" (Send) बटन अपने-आप दबाता है, लेकिन सिर्फ़ तब जब ऐप ने begin() बुलाकर
 * WhatsApp खोला हो (20 सेकंड तक)। बाक़ी समय यह कुछ नहीं करता।
 *
 * मैसेज जाने के बाद: 2 बार Back दबाकर WhatsApp बंद करता है, फिर ऐप को सामने ले आता है।
 * (Back सिर्फ़ तब दबता है जब WhatsApp स्क्रीन पर हो; हमारा ऐप सामने हो तो Back कभी नहीं दबता।)
 *
 * MainActivity इन्हें इस्तेमाल करती है: isEnabled(), begin(), result, appVisible
 */
public class WaAutoService extends AccessibilityService {

    /** 0 = इंतज़ार, 1 = भेजें दब गया, 2 = भेजें बटन नहीं मिला (समय पूरा), 3 = नंबर WhatsApp पर नहीं है (Cancel दब गया) */
    public static volatile int result = 0;
    /** MainActivity onResume/onPause में सेट करती है: ऐप अभी स्क्रीन पर है या नहीं */
    public static volatile boolean appVisible = false;

    private static volatile WaAutoService instance;
    private static volatile boolean armed = false;
    private static final long WAIT_MS = 20000;

    // भेजने के बाद Back दबाने का समय
    private static final long BEFORE_BACK_MS = 1500;  // मैसेज जाने का इंतज़ार
    private static final long BETWEEN_BACK_MS = 900;  // दो Back के बीच का अंतर

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int backTries = 0;

    /** सेटिंग में सर्विस चालू है? */
    public static boolean isEnabled() {
        return instance != null;
    }

    /** हर कस्टमर का WhatsApp खोलने से ठीक पहले बुलाओ */
    public static void begin() {
        result = 0;
        armed = true;
        final WaAutoService s = instance;
        if (s != null) {
            s.handler.post(s::startWatch);
        }
    }

    /** WhatsApp खुल ही नहीं पाया: निगरानी बंद करो */
    public static void cancel() {
        armed = false;
        result = 0;
        final WaAutoService s = instance;
        if (s != null) {
            s.handler.post(() -> s.handler.removeCallbacksAndMessages(null));
        }
    }

    private void startWatch() {
        handler.removeCallbacksAndMessages(null);
        backTries = 0;
        handler.postDelayed(() -> {
            if (armed && result == 0) {      // भेजें बटन नहीं मिला: ऐप पर लौट जाओ
                armed = false;
                result = 2;
                returnToApp();
            }
        }, WAIT_MS);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (!armed || result != 0) return;
        CharSequence pkg = e.getPackageName();
        if (pkg == null) return;
        String p = pkg.toString();
        if (!p.equals("com.whatsapp") && !p.equals("com.whatsapp.w4b")) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;
        if (handleNotOnWhatsApp(root)) return;       // "यह नंबर WhatsApp पर नहीं है" वाला डायलॉग
        AccessibilityNodeInfo send = findSend(root, p);
        if (send == null) return;

        if (click(send)) {
            armed = false;
            result = 1;
            handler.removeCallbacksAndMessages(null);
            // मैसेज जाने दो, फिर 2 बार Back दबाकर WhatsApp बंद करो, फिर ऐप पर वापस
            handler.postDelayed(this::closeWhatsApp, BEFORE_BACK_MS);
        }
    }

    // "The phone number ... isn't on WhatsApp" डायलॉग: Cancel दबाओ, फिर Back से बाहर निकलकर ऐप पर लौटो
    private boolean handleNotOnWhatsApp(AccessibilityNodeInfo root) {
        if (!hasNotOnWhatsAppText(root, 0)) return false;
        AccessibilityNodeInfo cancel = null;
        List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId("android:id/button2");
        if (l != null && !l.isEmpty()) cancel = l.get(0);
        if (cancel == null) {
            List<AccessibilityNodeInfo> t = root.findAccessibilityNodeInfosByText("Cancel");
            if (t != null && !t.isEmpty()) cancel = t.get(0);
        }
        if (cancel != null) click(cancel);            // न दबे तो भी नीचे के Back डायलॉग हटा देंगे
        armed = false;
        result = 3;
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this::closeWhatsApp, 800);
        return true;
    }

    private boolean hasNotOnWhatsAppText(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 25) return false;
        CharSequence t = n.getText();
        if (t != null) {
            String s = t.toString().toLowerCase(Locale.ROOT);
            if (s.contains("invite to whatsapp")) return true;
            if (s.contains("on whatsapp") && (s.contains("isn") || s.contains("not"))) return true;
            if (s.contains("whatsapp पर नहीं") || s.contains("व्हाट्सएप पर नहीं") || s.contains("व्हाट्सऐप पर नहीं")) return true;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            if (hasNotOnWhatsAppText(n.getChild(i), depth + 1)) return true;
        }
        return false;
    }

    private AccessibilityNodeInfo findSend(AccessibilityNodeInfo root, String pkg) {
        List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(pkg + ":id/send");
        if (l != null && !l.isEmpty()) return l.get(0);
        return findByDesc(root, 0);
    }

    private AccessibilityNodeInfo findByDesc(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 25) return null;
        CharSequence d = n.getContentDescription();
        if (d != null) {
            String s = d.toString().trim();
            if (s.equalsIgnoreCase("Send") || s.equals("भेजें")) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findByDesc(n.getChild(i), depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private boolean click(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo x = n;
        for (int i = 0; i < 4 && x != null; i++) {
            if (x.isClickable() && x.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            x = x.getParent();
        }
        return false;
    }

    // ---------- भेजने के बाद: 2 बार Back, फिर ऐप ----------
    private void closeWhatsApp() {
        pressBackIfWhatsApp();                       // पहला Back (कीबोर्ड / चैट)
        handler.postDelayed(() -> {
            pressBackIfWhatsApp();                   // दूसरा Back (WhatsApp बंद)
            handler.postDelayed(this::returnToApp, BETWEEN_BACK_MS);   // अब ऐप सामने लाओ
        }, BETWEEN_BACK_MS);
    }

    /** Back सिर्फ़ तब दबाओ जब हमारा ऐप सामने न हो, ताकि अपने ऐप में Back न लगे */
    private void pressBackIfWhatsApp() {
        if (!appVisible) {
            performGlobalAction(GLOBAL_ACTION_BACK);
        }
    }

    // ---------- WhatsApp से वापस ऐप पर ----------
    private void returnToApp() {
        backTries = 0;
        tryReturn();
    }

    private void tryReturn() {
        if (appVisible) return;
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                        | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(i);
            }
        } catch (Exception ignored) { }
        // ऐप फिर भी सामने नहीं आया तो बैक दबाओ (ऐप स्क्रीन पर हो तो कभी बैक नहीं दबता)
        handler.postDelayed(() -> {
            if (!appVisible && backTries < 3) {
                backTries++;
                performGlobalAction(GLOBAL_ACTION_BACK);
                handler.postDelayed(this::tryReturn, 900);
            }
        }, 1200);
    }

    @Override
    public void onInterrupt() { }
}
