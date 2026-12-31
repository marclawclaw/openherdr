import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.PrintWriter;
import java.util.concurrent.TimeoutException;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Answers each connection to the abstract socket "ohv-screen" with the screen's accessibility tree as JSON.
 *
 * Does what `uiautomator dump` does, but stays running. That command starts a new Java process each time, which takes
 * 10 to 25 seconds in an emulator without KVM. drive.py compiles this and runs it with app_process as the shell user.
 */
public class ScreenReader {
    public static void main(String[] args) throws Exception {
        // The platform's own wrapper, from uiautomator.jar, gets a UiAutomation outside an instrumentation test.
        Class<?> type = Class.forName("com.android.uiautomator.core.UiAutomationShellWrapper");
        Object wrapper = type.getConstructor().newInstance();
        type.getMethod("connect").invoke(wrapper);
        UiAutomation automation = (UiAutomation) type.getMethod("getUiAutomation").invoke(wrapper);
        AccessibilityServiceInfo info = automation.getServiceInfo();
        info.flags &= ~AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        automation.setServiceInfo(info);
        LocalServerSocket server = new LocalServerSocket("ohv-screen");
        while (true) {
            try (LocalSocket client = server.accept(); PrintWriter out = new PrintWriter(client.getOutputStream())) {
                try {
                    automation.waitForIdle(300, 3000);
                } catch (TimeoutException busy) {
                    // A screen that keeps moving is read as it is.
                }
                automation.clearCache();
                AccessibilityNodeInfo root = automation.getRootInActiveWindow();
                out.print(root == null ? "null" : describe(root));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    private static JSONObject describe(AccessibilityNodeInfo node) throws Exception {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        CharSequence text = node.getText() == null || node.getText().length() == 0 ? node.getContentDescription() : node.getText();
        JSONArray children = new JSONArray();
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null && child.isVisibleToUser()) children.put(describe(child));
        }
        return new JSONObject()
                .put("label", text == null ? "" : text.toString())
                .put("bounds", new JSONArray(new int[] {bounds.left, bounds.top, bounds.right, bounds.bottom}))
                .put("field", node.isEditable()).put("clickable", node.isClickable()).put("enabled", node.isEnabled())
                .put("focused", node.isFocused()).put("selected", node.isSelected()).put("scrollable", node.isScrollable())
                .put("children", children);
    }
}
