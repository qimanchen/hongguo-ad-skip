package local.hongguo.adskip;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

public class MainActivity extends Activity {

    static final String PREFS_NAME = "settings";
    static final String KEY_ENABLED = "auto_skip_enabled";
    static final String KEY_DIAG = "diag_enabled";

    private SharedPreferences prefs;
    private TextView serviceStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(24);
        layout.setPadding(padding, padding, padding, padding);

        layout.addView(label(R.string.app_name, 24, true), params(0));
        layout.addView(label(R.string.intro, 15, false), params(8));

        Switch toggle = new Switch(this);
        toggle.setText(R.string.master_switch);
        toggle.setTextSize(18);
        toggle.setChecked(prefs.getBoolean(KEY_ENABLED, false));
        toggle.setOnCheckedChangeListener((button, enabled) ->
                prefs.edit().putBoolean(KEY_ENABLED, enabled).apply());
        layout.addView(toggle, params(24));

        serviceStatus = new TextView(this);
        serviceStatus.setTextSize(15);
        layout.addView(serviceStatus, params(16));

        Button openSettings = new Button(this);
        openSettings.setText(R.string.open_accessibility_settings);
        openSettings.setOnClickListener(view ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        layout.addView(openSettings, params(8));

        Switch diagToggle = new Switch(this);
        diagToggle.setText(R.string.diag_switch);
        diagToggle.setTextSize(15);
        diagToggle.setChecked(prefs.getBoolean(KEY_DIAG, false));
        diagToggle.setOnCheckedChangeListener((button, enabled) ->
                prefs.edit().putBoolean(KEY_DIAG, enabled).apply());
        layout.addView(diagToggle, params(24));

        layout.addView(label(R.string.diag_hint, 13, false), params(0));
        layout.addView(label(R.string.scope, 13, false), params(24));
        setContentView(layout);
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean enabled = isAccessibilityServiceEnabled();
        serviceStatus.setText(enabled ? R.string.service_on : R.string.service_off);
        serviceStatus.setTextColor(getColor(
                enabled ? android.R.color.holo_green_dark : android.R.color.holo_red_dark));
    }

    private boolean isAccessibilityServiceEnabled() {
        AccessibilityManager manager =
                (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
        for (AccessibilityServiceInfo info
                : manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
            if (info.getResolveInfo() != null
                    && getPackageName().contentEquals(info.getResolveInfo().serviceInfo.packageName)) {
                return true;
            }
        }
        return false;
    }

    private TextView label(int textId, int sp, boolean bold) {
        TextView view = new TextView(this);
        view.setText(textId);
        view.setTextSize(sp);
        if (bold) {
            view.setTypeface(view.getTypeface(), Typeface.BOLD);
        }
        return view;
    }

    private LinearLayout.LayoutParams params(int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(topMarginDp);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
