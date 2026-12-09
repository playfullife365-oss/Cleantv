package com.cleanvpn;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.wireguard.android.backend.BackendException;
import com.wireguard.android.backend.GoBackend;
import com.wireguard.android.backend.Statistics;
import com.wireguard.android.backend.Tunnel;
import com.wireguard.config.BadConfigException;
import com.wireguard.config.Config;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Owns the one WireGuard tunnel. The backend blocks, so it runs on a single worker thread;
 * listeners are told about changes on the main thread.
 */
final class VpnController {
    enum Status { DISCONNECTED, CONNECTING, CONNECTED, DISCONNECTING }

    interface Listener {
        void onVpnChanged();
    }

    interface StatsCallback {
        void onStats(long rx, long tx);
    }

    private static VpnController instance;

    static synchronized VpnController get(Context context) {
        if (instance == null) instance = new VpnController(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private final Tunnel tunnel = new Tunnel() {
        @Override
        public String getName() {
            return "cleanvpn";
        }

        @Override
        public void onStateChange(State newState) {
            // Called when Android stops the VPN on its own, e.g. another VPN app took over.
            if (newState == State.DOWN) main.post(() -> {
                if (status == Status.CONNECTED) update(Status.DISCONNECTED, null);
            });
        }
    };
    private GoBackend backend;

    private Status status = Status.DISCONNECTED;
    private String serverName;
    private long connectedAt;
    private String error;

    private VpnController(Context context) {
        this.context = context;
    }

    Status status() { return status; }
    String serverName() { return serverName; }
    String error() { return error; }
    long connectedFor() { return SystemClock.elapsedRealtime() - connectedAt; }

    void addListener(Listener l) { listeners.add(l); }
    void removeListener(Listener l) { listeners.remove(l); }

    /** Connects to {@code server}, switching over if already connected elsewhere. Needs VPN permission first. */
    void connect(ServerStore.Server server) {
        serverName = server.name;
        update(Status.CONNECTING, null);
        worker.execute(() -> {
            try {
                Config config = parse(server.config);
                backend().setState(tunnel, Tunnel.State.UP, config);
                main.post(() -> {
                    connectedAt = SystemClock.elapsedRealtime();
                    update(Status.CONNECTED, null);
                });
            } catch (Exception e) {
                try {
                    backend().setState(tunnel, Tunnel.State.DOWN, null);
                } catch (Exception ignored) {
                    // Already down.
                }
                String message = describe(e);
                main.post(() -> update(Status.DISCONNECTED, message));
            }
        });
    }

    void disconnect() {
        update(Status.DISCONNECTING, null);
        worker.execute(() -> {
            String message = null;
            try {
                backend().setState(tunnel, Tunnel.State.DOWN, null);
            } catch (Exception e) {
                message = describe(e);
            }
            String finalMessage = message;
            main.post(() -> update(Status.DISCONNECTED, finalMessage));
        });
    }

    void fetchStats(StatsCallback callback) {
        worker.execute(() -> {
            Statistics stats = backend().getStatistics(tunnel);
            main.post(() -> callback.onStats(stats.totalRx(), stats.totalTx()));
        });
    }

    /** Parses a wg-quick config; throws with a readable message if it isn't one. */
    static Config parse(String text) throws BadConfigException, java.io.IOException {
        return Config.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }

    private synchronized GoBackend backend() {
        if (backend == null) backend = new GoBackend(context);
        return backend;
    }

    private void update(Status newStatus, String newError) {
        status = newStatus;
        error = newError;
        for (Listener l : new ArrayList<>(listeners)) l.onVpnChanged();
    }

    private String describe(Exception e) {
        if (e instanceof BadConfigException) return context.getString(R.string.error_bad_config);
        if (e instanceof BackendException) {
            switch (((BackendException) e).getReason()) {
                case VPN_NOT_AUTHORIZED: return context.getString(R.string.error_not_authorized);
                case DNS_RESOLUTION_FAILURE: return context.getString(R.string.error_dns);
                default: return context.getString(R.string.error_start);
            }
        }
        return e.getMessage() != null ? e.getMessage() : e.toString();
    }
}
