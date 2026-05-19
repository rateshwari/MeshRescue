package com.example.cnproject; // Apna package name check kar lena

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.NetworkInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;

public class WiFiDirectBroadcastReceiver extends BroadcastReceiver {

    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private MainActivity activity;

    // Constructor
    public WiFiDirectBroadcastReceiver(WifiP2pManager manager, WifiP2pManager.Channel channel, MainActivity activity) {
        super();
        this.manager = manager;
        this.channel = channel;
        this.activity = activity;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        Log.d("BroadcastReceiver", "Action received: " + action);

        if (WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(action)) {
            // Wi-Fi state change check
            int state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1);
            if (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                Toast.makeText(context, "Wi-Fi Direct is ON", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(context, "Wi-Fi Direct is OFF", Toast.LENGTH_SHORT).show();
            }

        } else if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)) {
            // Peer list change check
            Log.d("BroadcastReceiver", "P2P_PEERS_CHANGED_ACTION received.");
            if (manager != null && activity != null) {

                boolean hasPermission = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    hasPermission = ActivityCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED;
                } else {
                    hasPermission = ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
                }

                if (!hasPermission) {
                    Log.w("BroadcastReceiver", "Permission check failed! Cannot request peers.");
                    Toast.makeText(context, "Permission needed to see peers", Toast.LENGTH_SHORT).show();
                    return;
                }

                Log.d("BroadcastReceiver", "Requesting peers...");
                manager.requestPeers(channel, activity);
            } else {
                Log.e("BroadcastReceiver", "Manager or Activity is null in PEERS_CHANGED block!");
            }

        } else if (WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)) {
            // Connection state change check
            Log.d("BroadcastReceiver", "P2P_CONNECTION_CHANGED_ACTION received.");

            if (manager == null || activity == null) {
                Log.e("BroadcastReceiver", "Manager or Activity is null in CONNECTION_CHANGED block!");
                return;
            }

            // --- 500ms DELAY WALA LOGIC ---
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                Log.d("BroadcastReceiver", "Requesting connection info (after 500ms delay)...");
                manager.requestConnectionInfo(channel, activity);
            }, 500); // 500 millisecond delay
            // --- END ---

        } else if (WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION.equals(action)) {
            Log.d("BroadcastReceiver", "P2P_THIS_DEVICE_CHANGED_ACTION received.");
        }
    }
}