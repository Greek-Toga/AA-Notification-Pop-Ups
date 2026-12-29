package com.aanotificationpopups.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;

/** Phone setup screen: notification access, permission to post, Android Auto setup, which apps show. */
public class MainActivity extends Activity {

    private static final int REQ_POST = 7;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        Forwarder.createChannels(this);

        ((Button) findViewById(R.id.btn_access)).setOnClickListener(v -> openAccessSettings());
        ((Button) findViewById(R.id.btn_appinfo)).setOnClickListener(v -> openAppInfo());
        ((Button) findViewById(R.id.btn_post)).setOnClickListener(v -> {
            if (canPost()) return;
            if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                    || !Prefs.file(this).getBoolean("post_asked", false)) {
                Prefs.file(this).edit().putBoolean("post_asked", true).apply();
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST);
            } else {
                // Android won't ask again after two refusals; the switch is in the app's notification settings.
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
            }
        });
        ((Button) findViewById(R.id.btn_apps)).setOnClickListener(v ->
                startActivity(new Intent(this, AppsActivity.class)));
    }

    private boolean canPost() {
        return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean granted = NotifListener.hasAccess(this);
        ((TextView) findViewById(R.id.status)).setText(granted
                ? "✓ Notification access is on"
                : "Notification access is off");
        if (granted) NotifListener.ensureConnected(this);
        boolean post = canPost();
        ((TextView) findViewById(R.id.post_status)).setText(post
                ? "✓ Notifications allowed"
                : "Notifications not allowed yet");
        findViewById(R.id.btn_post).setEnabled(!post);
        Forwarder f = Forwarder.get(this);
        int n = f.forwardedCount();
        ((TextView) findViewById(R.id.car_status)).setText(f.isConnected()
                ? "Connected to Android Auto. " + (n == 1 ? "1 notification" : n + " notifications") + " in the car."
                : "Not connected to Android Auto right now.");
        int hiddenApps = Prefs.hiddenApps(this).size();
        ((TextView) findViewById(R.id.apps_status)).setText(hiddenApps == 0
                ? "No apps are hidden from the car."
                : hiddenApps == 1 ? "1 app is hidden from the car."
                : hiddenApps + " apps are hidden from the car.");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        onResume();
    }

    private void openAppInfo() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)));
    }

    private void openAccessSettings() {
        ComponentName cn = new ComponentName(this, NotifListener.class);
        Intent detail = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, cn.flattenToString());
        try {
            startActivity(detail);
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }
    }
}
