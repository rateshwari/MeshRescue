package com.example.cnproject; // Apna package name check kar lena

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pDeviceList;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.net.wifi.p2p.WifiP2pManager.Channel;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements WifiP2pManager.PeerListListener, WifiP2pManager.ConnectionInfoListener {

    private static final int PERMISSIONS_REQUEST_CODE = 1001;

    // --- Class Variables ---
    WifiP2pManager manager;
    Channel channel;
    IntentFilter intentFilter;
    BroadcastReceiver receiver;
    ListView listView;
    ArrayAdapter<String> adapter;
    List<WifiP2pDevice> peers = new ArrayList<>();
    String[] deviceNameArray;
    Handler uiHandler = new Handler(Looper.getMainLooper());

    // --- YEH FLAG ZAROORI HAI ---
    boolean isConnectingAsClient = false;

    // --- Networking Variables ---
    ExecutorService executorService = Executors.newSingleThreadExecutor();
    ServerClass serverClass;
    ClientClass clientClass;
    Socket socket;
    InputStream inputStream;
    OutputStream outputStream;
    static final int MESSAGE_READ = 1;

    // --- Message Handler ---
    Handler messageHandler = new Handler(Looper.getMainLooper(), message -> {
        switch (message.what) {
            case MESSAGE_READ:
                byte[] readBuff = (byte[]) message.obj;
                int length = Math.min(message.arg1, readBuff.length);
                if (length > 0) {
                    String tempMsg = new String(readBuff, 0, length);
                    Log.d("MainActivity", "Message received: " + tempMsg);
                    if (adapter != null) {
                        adapter.add("Peer: " + tempMsg);
                        adapter.notifyDataSetChanged();
                    }
                }
                break;
        }
        return true;
    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        Button sendButton = findViewById(R.id.button_send);
        EditText messageInput = findViewById(R.id.editText_message);
        Button discoverButton = findViewById(R.id.button_discover);
        listView = findViewById(R.id.listView);

        adapter = new ArrayAdapter<>(getApplicationContext(), R.layout.list_item, new ArrayList<>());
        listView.setAdapter(adapter);
        listView.setItemsCanFocus(false);

        manager = (WifiP2pManager) getSystemService(Context.WIFI_P2P_SERVICE);
        channel = manager.initialize(this, getMainLooper(), null);
        receiver = new WiFiDirectBroadcastReceiver(manager, channel, this);

        intentFilter = new IntentFilter();
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        intentFilter.addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION);

        setupButtonClickListeners(sendButton, discoverButton, messageInput);
        requestAppPermissions();
    }

    private void setupButtonClickListeners(Button sendButton, Button discoverButton, EditText messageInput) {
        sendButton.setOnClickListener(v -> {
            String message = messageInput.getText().toString();
            if (!message.isEmpty() && outputStream != null) {
                Log.d("MainActivity", "Send button clicked. Sending: " + message);
                executorService.execute(() -> {
                    try {
                        byte[] messageBytes = message.getBytes();
                        if (outputStream != null) {
                            outputStream.write(messageBytes);
                            outputStream.flush();
                            uiHandler.post(() -> {
                                if (adapter != null) {
                                    adapter.add("You: " + message);
                                    adapter.notifyDataSetChanged();
                                }
                                messageInput.setText("");
                            });
                            Log.d("MainActivity", "Message sent successfully.");
                        } else {
                            Log.w("MainActivity", "Send failed: outputStream became null.");
                            updateUiOnError("Send failed: Connection lost.");
                        }
                    } catch (IOException e) {
                        Log.e("MainActivity", "Send Error: " + e.getMessage(), e);
                        updateUiOnError("Send failed: " + e.getMessage());
                    }
                });
            } else if (outputStream == null) {
                Log.w("MainActivity", "Send failed: outputStream is null (not connected?).");
                Toast.makeText(MainActivity.this, "Not connected", Toast.LENGTH_SHORT).show();
            }
        });

        discoverButton.setOnClickListener(v -> {
            Log.d("MainActivity", "Discover button clicked.");
            closeConnectionResources(); // Nayi discovery se pehle purana connection band karo

            boolean hasPermission = checkDiscoveryPermissions();
            if (!hasPermission) {
                Toast.makeText(MainActivity.this, "Permissions not granted for discovery.", Toast.LENGTH_SHORT).show();
                requestAppPermissions();
                return;
            }

            if (adapter != null) {
                adapter.clear();
                adapter.add("Discovering...");
                adapter.notifyDataSetChanged();
            }
            peers.clear();

            manager.discoverPeers(channel, new WifiP2pManager.ActionListener() {
                @Override
                public void onSuccess() {
                    Toast.makeText(MainActivity.this, "Discovery Started", Toast.LENGTH_SHORT).show();
                    Log.d("MainActivity", "discoverPeers onSuccess.");
                }
                @Override
                public void onFailure(int reasonCode) {
                    handleDiscoveryFailure(reasonCode);
                }
            });
        });

        listView.setOnItemClickListener((parent, view, position, id) -> {
            Log.d("MainActivity", "Item clicked. Position: " + position);
            if (peers != null && position >= 0 && position < peers.size()) {
                connectToPeer(position);
            } else {
                Log.w("MainActivity", "Clicked item (" + position + ") is not a valid peer.");
            }
        });
    }

    private boolean checkDiscoveryPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED;
        } else {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void handleDiscoveryFailure(int reasonCode) {
        String errorMsg = "Discovery Failed. Code: " + reasonCode;
        if(reasonCode == WifiP2pManager.P2P_UNSUPPORTED) { errorMsg = "Discovery Failed: Wi-Fi Direct is not supported."; }
        else if (reasonCode == WifiP2pManager.BUSY) { errorMsg = "Discovery Failed: Framework busy."; }
        else if (reasonCode == WifiP2pManager.ERROR) { errorMsg = "Discovery Failed: Internal error."; }
        Log.e("MainActivity", errorMsg);
        final String finalErrorMsg = errorMsg;
        uiHandler.post(() -> {
            if (adapter != null) {
                adapter.clear();
                adapter.add(finalErrorMsg);
                adapter.notifyDataSetChanged();
            }
            Toast.makeText(MainActivity.this, finalErrorMsg, Toast.LENGTH_LONG).show();
        });
    }

    private void requestAppPermissions() {
        List<String> permissionsNeeded = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                permissionsNeeded.add(Manifest.permission.NEARBY_WIFI_DEVICES);
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                permissionsNeeded.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        }
        if (!permissionsNeeded.isEmpty()) {
            Log.d("MainActivity", "Requesting permissions: " + permissionsNeeded);
            ActivityCompat.requestPermissions(this, permissionsNeeded.toArray(new String[0]), PERMISSIONS_REQUEST_CODE);
        } else {
            Log.d("MainActivity", "All necessary permissions already granted.");
        }
    }


    @Override
    protected void onResume() {
        super.onResume();
        if (receiver != null && intentFilter != null) {
            try {
                registerReceiver(receiver, intentFilter);
                Log.d("MainActivity", "BroadcastReceiver registered.");
            } catch (Exception e) {
                Log.e("MainActivity", "Error registering receiver", e);
            }
        } else {
            Log.e("MainActivity", "Receiver or IntentFilter null in onResume");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (receiver != null) {
            try {
                unregisterReceiver(receiver);
                Log.d("MainActivity", "BroadcastReceiver unregistered.");
            } catch (IllegalArgumentException e) {
                Log.w("MainActivity", "Receiver not registered or already unregistered?", e);
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Log.d("MainActivity", "onDestroy called. Shutting down executor and closing resources.");
        if (manager != null && channel != null) {
            Log.d("MainActivity", "Attempting to cancel connect and remove group.");
            manager.cancelConnect(channel, null);
            manager.removeGroup(channel, null);
        }
        executorService.shutdownNow();
        closeConnectionResources();
    }


    @Override
    public void onPeersAvailable(WifiP2pDeviceList peerList) {
        Log.d("MainActivity", "onPeersAvailable called.");
        if (peerList == null || peerList.getDeviceList() == null) {
            Log.e("MainActivity", "Peer list is null");
            uiHandler.post(() -> updatePeerListUI(new ArrayList<>()));
            return;
        }
        final List<WifiP2pDevice> newPeers = new ArrayList<>(peerList.getDeviceList());
        uiHandler.post(() -> updatePeerListUI(newPeers));
    }

    private void updatePeerListUI(List<WifiP2pDevice> newPeers) {
        if (adapter == null) {
            Log.e("MainActivity", "Adapter is null in updatePeerListUI.");
            return;
        }
        peers.clear();
        peers.addAll(newPeers);
        adapter.clear();
        if (newPeers.isEmpty()) {
            adapter.add("No devices found");
            Log.d("MainActivity", "UI updated: No devices found.");
        } else {
            deviceNameArray = new String[peers.size()];
            for (int i = 0; i < peers.size(); i++) {
                WifiP2pDevice device = peers.get(i);
                if (device != null) {
                    deviceNameArray[i] = ((device.deviceName != null && !device.deviceName.isEmpty()) ? device.deviceName : (device.deviceAddress != null ? device.deviceAddress : "Unknown Device"));
                } else {
                    deviceNameArray[i] = "Invalid Device Data";
                }
            }
            adapter.addAll(deviceNameArray);
            Log.d("MainActivity", "UI updated: " + peers.size() + " devices found.");
        }
        adapter.notifyDataSetChanged();
    }


    // --- YEH METHOD AB SAHI HAI (FLAG CHECK KE SAATH) ---
    @Override
    public void onConnectionInfoAvailable(WifiP2pInfo info) {
        Log.d("MainActivity", "onConnectionInfoAvailable called.");

        final boolean wasInitiator = isConnectingAsClient;
        isConnectingAsClient = false; // Flag ko yahaan reset karo
        Log.d("MainActivity", ">>> onConnectionInfoAvailable: Flag read. wasInitiator = " + wasInitiator + ". Reset isConnectingAsClient = false.");

        final String groupOwnerAddress = (info != null && info.groupOwnerAddress != null) ?
                info.groupOwnerAddress.getHostAddress() : "192.168.49.1";
        final boolean isOwner = (info != null && info.isGroupOwner);
        final boolean groupFormed = (info != null && info.groupFormed);
        Log.d("MainActivity", "Actual WifiP2pInfo received: groupFormed=" + groupFormed + ", isGroupOwner=" + isOwner + ", Address: " + groupOwnerAddress);

        uiHandler.post(() -> {
            if (adapter == null) {
                Log.e("MainActivity", "Adapter is null in onConnectionInfoAvailable UI update.");
                return;
            }

            boolean alreadyShowingStatus = false;
            for (int i = 0; i < adapter.getCount(); i++) {
                String item = adapter.getItem(i);
                if (item != null && item.startsWith("Status: Connected")) {
                    alreadyShowingStatus = true;
                    Log.d("MainActivity", "Status already shown, skipping role update in onConnectionInfoAvailable.");
                    break;
                }
            }

            if (!alreadyShowingStatus) {
                if (wasInitiator) {
                    // Phone 1 (Initiator)
                    Log.d("MainActivity", "onConnectionInfoAvailable: Role = Client (Initiator). UI should already be set.");
                    adapter.add("Status: Connected as Client (Initiator)");
                    adapter.add("Server IP: " + groupOwnerAddress + " (Assumed)");
                    adapter.notifyDataSetChanged();
                } else {
                    // Phone 2 (Acceptor)
                    Log.d("MainActivity", "onConnectionInfoAvailable: Role = Server (Acceptor). Starting Server thread...");
                    adapter.add("Status: Connected as Server (Acceptor)");
                    adapter.notifyDataSetChanged();
                    startServerThread(); // Sirf Server hi yeh call karega
                }
            }
        });
    }

    // --- YEH METHOD BHI AB SAHI HAI (FLAG SET KARNE KE SAATH) ---
    private void connectToPeer(int position) {
        if (peers == null || position < 0 || position >= peers.size()) {
            Log.e("MainActivity", "Invalid peer position: " + position);
            return;
        }
        final WifiP2pDevice device = peers.get(position);
        if (device == null || device.deviceAddress == null) {
            Log.e("MainActivity", "Device or device address is null.");
            return;
        }
        Log.d("MainActivity", "Attempting to connect to device: " + device.deviceName);

        WifiP2pConfig config = new WifiP2pConfig();
        config.deviceAddress = device.deviceAddress;

        boolean hasPermission = checkDiscoveryPermissions();
        if (!hasPermission) {
            Log.w("MainActivity", "connectToPeer: Permissions NOT granted.");
            requestAppPermissions();
            return;
        }

        // --- YAHAN FLAG SET HO RAHA HAI ---
        isConnectingAsClient = true;
        Log.d("MainActivity", ">>> connectToPeer: SETTING isConnectingAsClient = true");

        manager.connect(channel, config, new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                Log.d("MainActivity", "connect.onSuccess: Connection initiated to " + device.deviceName);
                Toast.makeText(MainActivity.this, "Connecting to " + device.deviceName, Toast.LENGTH_SHORT).show();

                Log.d("MainActivity", ">>> connect.onSuccess: isConnectingAsClient = " + isConnectingAsClient);
                Log.d("MainActivity", "Assuming Client role (Initiator). Starting Client thread attempt...");
                String serverIp = "192.168.49.1";
                startClientThread(serverIp);

                uiHandler.post(() -> {
                    if (adapter != null) {
                        boolean alreadyShowingStatus = false;
                        for (int i = 0; i < adapter.getCount(); i++) {
                            String item = adapter.getItem(i);
                            if (item != null && item.startsWith("Status: Connected")) {
                                alreadyShowingStatus = true;
                                break;
                            }
                        }
                        if (!alreadyShowingStatus) {
                            adapter.add("Status: Connected as Client (Initiator)");
                            adapter.notifyDataSetChanged();
                        }
                    }
                });
            }

            @Override
            public void onFailure(int reason) {
                Log.w("MainActivity", "connect.onFailure: Connection failed. Reason: " + reason);
                Toast.makeText(MainActivity.this, "Connection failed. Reason: " + reason, Toast.LENGTH_SHORT).show();
                // --- FLAG YAHAN RESET NAHI HOGA (YAHI FIX HAI) ---
            }
        });
    }


    // --- Server/Client Thread Start Methods (Corrected) ---
    private void startServerThread() {
        Log.d("MainActivity", "Attempting to start Server Thread...");
        if (serverClass != null) {
            Log.w("MainActivity", "Server thread already exists. Closing old one first.");
            closeConnectionResources();
        }
        Log.d("MainActivity", "Starting new Server Thread instance...");
        serverClass = new ServerClass();
        serverClass.start();
        uiHandler.post(() -> {
            if (adapter != null) {
                boolean statusShown = false;
                for (int i = 0; i < adapter.getCount(); i++) { String item = adapter.getItem(i); if (item != null && item.startsWith("Status: Server Started")) { statusShown = true; break; } }
                if (!statusShown) {
                    adapter.add("Status: Server Started, Waiting...");
                    adapter.notifyDataSetChanged();
                }
            }
        });
    }

    private void startClientThread(String serverAddress) {
        Log.d("MainActivity", "Attempting to start Client Thread to connect to: " + serverAddress);
        if (serverAddress == null || serverAddress.isEmpty() || serverAddress.equals("0.0.0.0")) {
            Log.e("MainActivity", "Cannot start client thread, server address is invalid: " + serverAddress);
            updateUiOnError("Server address invalid.");
            return;
        }
        if (clientClass != null) {
            Log.w("MainActivity", "Client thread already exists. Closing old one first.");
            closeConnectionResources();
        }
        try {
            executorService.execute(() -> {
                try {
                    InetAddress address = InetAddress.getByName(serverAddress);
                    Log.d("MainActivity", "Resolved server address: " + address.getHostAddress());
                    clientClass = new ClientClass(address);
                    clientClass.start();
                    uiHandler.post(() -> {
                        if (adapter != null) {
                            adapter.add("Status: Client Started, Connecting...");
                            adapter.notifyDataSetChanged();
                        }
                    });
                } catch (UnknownHostException e) {
                    Log.e("MainActivity", "Unknown host: " + serverAddress, e);
                    updateUiOnError("Unknown server address: " + serverAddress);
                    clientClass = null;
                } catch (Exception e) {
                    Log.e("MainActivity", "Failed to start client thread: " + serverAddress, e);
                    updateUiOnError("Error starting client: " + e.getMessage());
                    clientClass = null;
                }
            });
        } catch (Exception e) {
            Log.e("MainActivity", "Error queueing client thread start: " + e.getMessage(), e);
            updateUiOnError("Error starting client: " + e.getMessage());
            clientClass = null;
        }
    }


    // --- Server/Client Inner Classes ---
    public class ServerClass extends Thread {
        ServerSocket serverSocket;
        private static final int SERVER_PORT = 8888;

        @Override
        public void run() {
            try {
                serverSocket = new ServerSocket();
                serverSocket.setReuseAddress(true);
                serverSocket.bind(new InetSocketAddress(SERVER_PORT));
                Log.d("MainActivity", "Server thread started, waiting for client on port " + SERVER_PORT);

                socket = serverSocket.accept();
                Log.d("MainActivity", "Client connected to Server. Remote IP: " + socket.getInetAddress().getHostAddress());
                inputStream = socket.getInputStream();
                outputStream = socket.getOutputStream();
                try { if(serverSocket != null && !serverSocket.isClosed()) serverSocket.close(); } catch (IOException e) { Log.e("MainActivity", "Error closing server listen socket after accept", e); }

                startReadingMessages();

            } catch (IOException e) {
                if (serverSocket != null && serverSocket.isClosed()) {
                    Log.d("MainActivity", "Server socket closed normally.");
                } else {
                    Log.e("MainActivity", "Server IOException in run(): " + e.getMessage(), e);
                    updateUiOnError("Server Error: " + e.getMessage());
                }
                closeConnectionResources();
            }
        }

        public void close() {
            try {
                if (serverSocket != null && !serverSocket.isClosed()) {
                    serverSocket.close();
                    Log.d("MainActivity", "Server listen socket closed via close().");
                }
            } catch (IOException e) {
                Log.e("MainActivity", "Error closing server listen socket via close()", e);
            }
        }
    }

    public class ClientClass extends Thread {
        String hostAdd;
        private static final int SERVER_PORT = 8888;
        private static final int CONNECTION_TIMEOUT = 10000;

        public ClientClass(InetAddress hostAddress) {
            hostAdd = hostAddress.getHostAddress();
            socket = new Socket();
        }

        @Override
        public void run() {
            try {
                Log.d("MainActivity", "Client thread started, attempting to connect to " + hostAdd + ":" + SERVER_PORT);

                // --- DELAY TO FIX ECONNREFUSED ---
                try {
                    Thread.sleep(1000); // 1 second ka delay
                } catch (InterruptedException e) {
                    e.printStackTrace();
                }
                // --- END DELAY ---

                socket.bind(null);
                socket.connect(new InetSocketAddress(hostAdd, SERVER_PORT), CONNECTION_TIMEOUT);
                Log.d("MainActivity", "Client connected to server. Local Port: " + socket.getLocalPort());
                inputStream = socket.getInputStream();
                outputStream = socket.getOutputStream();
                startReadingMessages();
            } catch (IOException e) {
                Log.e("MainActivity", "Client IOException in run(): " + e.getMessage(), e);
                updateUiOnError("Client Error: " + e.getMessage());
                closeConnectionResources();
            }
        }

        public void close() {
            Log.d("MainActivity", "ClientClass close() called (does nothing directly to main socket).");
        }
    }
    // --- End Inner Classes ---


    // --- Helper Methods ---
    private void startReadingMessages() {
        if (executorService.isShutdown() || socket == null || inputStream == null) {
            Log.w("MainActivity", "Cannot start reading messages. State: ExecutorShutdown=" + executorService.isShutdown() + ", SocketNull=" + (socket == null) + ", InputStreamNull=" + (inputStream == null));
            return;
        }
        executorService.execute(() -> {
            byte[] buffer = new byte[1024];
            int bytes;
            Log.d("MainActivity", "Starting message reading loop...");
            while (socket != null && !socket.isClosed() && socket.isConnected() && inputStream != null) {
                try {
                    bytes = inputStream.read(buffer);
                    if (bytes > 0) {
                        messageHandler.obtainMessage(MESSAGE_READ, bytes, -1, buffer.clone()).sendToTarget();
                    } else if (bytes == -1) {
                        Log.d("MainActivity", "Input stream closed by peer (-1 read).");
                        updateUiOnError("Peer disconnected.");
                        break;
                    }
                } catch (IOException e) {
                    if (socket != null && socket.isClosed()) {
                        Log.d("MainActivity", "Read Exception because socket was closed.");
                    } else {
                        Log.e("MainActivity", "Read Exception: " + e.getMessage(), e);
                        updateUiOnError("Read Error: " + e.getMessage());
                    }
                    break;
                } catch (Exception e) {
                    Log.e("MainActivity", "Unexpected Read Exception: " + e.getMessage(), e);
                    updateUiOnError("Read Error: Unexpected issue.");
                    break;
                }
            }
            Log.d("MainActivity", "Message reading loop finished.");
            closeConnectionResources();
        });
    }

    private void updateUiOnError(String errorMessage) {
        uiHandler.post(() -> {
            if (adapter != null) {
                adapter.add("Error: " + errorMessage);
                adapter.notifyDataSetChanged();
            }
            Toast.makeText(MainActivity.this, errorMessage, Toast.LENGTH_LONG).show();
        });
    }

    private void closeConnectionResources() {
        Log.d("MainActivity", "Closing connection resources...");
        if (inputStream != null) { try { inputStream.close(); Log.d("MainActivity", "Input stream closed."); } catch (IOException e) { Log.e("MainActivity", "Error closing input stream", e); } inputStream = null; }
        if (outputStream != null) { try { outputStream.close(); Log.d("MainActivity", "Output stream closed."); } catch (IOException e) { Log.e("MainActivity", "Error closing output stream", e); } outputStream = null; }
        if (socket != null && !socket.isClosed()) { try { socket.close(); Log.d("MainActivity", "Main socket closed."); } catch (IOException e) { Log.e("MainActivity", "Error closing main socket", e); } socket = null; }

        if (serverClass != null) {
            serverClass.close();
            serverClass = null;
            Log.d("MainActivity", "ServerClass instance closed and nulled.");
        }
        if (clientClass != null) {
            clientClass.close();
            clientClass = null;
            Log.d("MainActivity", "ClientClass instance closed and nulled.");
        }

        uiHandler.post(() -> {
            if (adapter != null) {
                boolean closedShown = false;
                for (int i = 0; i < adapter.getCount(); i++) { String item = adapter.getItem(i); if (item != null && item.equals("Status: Connection closed.")) { closedShown = true; break; } }
                if (!closedShown) { adapter.add("Status: Connection closed."); adapter.notifyDataSetChanged(); Log.d("MainActivity", "UI updated: Status Connection closed."); }
            }
        });
    }

} // --- End of MainActivity Class ---