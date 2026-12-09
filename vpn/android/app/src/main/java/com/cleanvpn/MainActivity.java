package com.cleanvpn;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class MainActivity extends Activity implements VpnController.Listener {
    private static final int REQ_VPN_PERMISSION = 1;
    private static final int REQ_OPEN_FILE = 2;
    private static final int MAX_CONFIG_BYTES = 64 * 1024;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshLiveNumbers();
            handler.postDelayed(this, 1000);
        }
    };

    private VpnController vpn;
    private ServerStore store;

    private ImageButton power;
    private View ring;
    private TextView status, detail, download, upload, serverName, serverEndpoint;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        vpn = VpnController.get(this);
        store = new ServerStore(this);

        power = findViewById(R.id.power);
        ring = findViewById(R.id.ring);
        status = findViewById(R.id.status);
        detail = findViewById(R.id.detail);
        download = findViewById(R.id.download);
        upload = findViewById(R.id.upload);
        serverName = findViewById(R.id.server_name);
        serverEndpoint = findViewById(R.id.server_endpoint);

        power.setOnClickListener(v -> onPowerClicked());
        findViewById(R.id.server_card).setOnClickListener(v -> showServers());
        findViewById(R.id.kill_switch).setOnClickListener(v -> openVpnSettings());
    }

    @Override
    protected void onResume() {
        super.onResume();
        vpn.addListener(this);
        render();
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        vpn.removeListener(this);
        handler.removeCallbacks(ticker);
    }

    @Override
    public void onVpnChanged() {
        render();
    }

    // ---- Connecting ----

    private void onPowerClicked() {
        switch (vpn.status()) {
            case CONNECTED:
            case CONNECTING:
                vpn.disconnect();
                break;
            case DISCONNECTED:
                if (store.selected() == null) showAddServer();
                else requestPermissionThenConnect();
                break;
            case DISCONNECTING:
                break;
        }
    }

    private void requestPermissionThenConnect() {
        Intent consent = VpnService.prepare(this);
        if (consent != null) startActivityForResult(consent, REQ_VPN_PERMISSION);
        else connectSelected();
    }

    private void connectSelected() {
        ServerStore.Server server = store.selected();
        if (server != null) vpn.connect(server);
    }

    private void openVpnSettings() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.kill_switch)
                .setMessage(R.string.kill_switch_help)
                .setPositiveButton(R.string.open_settings, (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_VPN_SETTINGS));
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(this, R.string.no_vpn_settings, Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- Screen ----

    private void render() {
        int color;
        switch (vpn.status()) {
            case CONNECTED:
                color = getColor(R.color.on);
                status.setText(R.string.status_connected);
                break;
            case CONNECTING:
                color = getColor(R.color.busy);
                status.setText(R.string.status_connecting);
                break;
            case DISCONNECTING:
                color = getColor(R.color.busy);
                status.setText(R.string.status_disconnecting);
                break;
            default:
                color = getColor(R.color.off);
                status.setText(R.string.status_disconnected);
                break;
        }
        RippleDrawable ripple = (RippleDrawable) power.getBackground().mutate();
        GradientDrawable circle = (GradientDrawable) ripple.getDrawable(0);
        circle.setColor(color);
        GradientDrawable halo = (GradientDrawable) ring.getBackground().mutate();
        halo.setStroke(getResources().getDimensionPixelSize(R.dimen.ring_width), color);
        ring.setAlpha(vpn.status() == VpnController.Status.CONNECTED ? 0.35f : 0.12f);
        power.setImageTintList(ColorStateList.valueOf(getColor(
                vpn.status() == VpnController.Status.DISCONNECTED ? R.color.text_primary : R.color.background)));
        power.setContentDescription(getString(
                vpn.status() == VpnController.Status.DISCONNECTED ? R.string.connect : R.string.disconnect));

        ServerStore.Server server = store.selected();
        if (server == null) {
            serverName.setText(R.string.add_server);
            serverEndpoint.setText(R.string.add_server_hint);
        } else {
            serverName.setText(server.name);
            String host = ConfigText.host(ConfigText.endpoint(server.config));
            serverEndpoint.setText(host != null ? host : getString(R.string.no_endpoint));
        }
        refreshLiveNumbers();
    }

    private void refreshLiveNumbers() {
        VpnController.Status s = vpn.status();
        if (s == VpnController.Status.CONNECTED) {
            detail.setText(getString(R.string.connected_to, vpn.serverName(), ConfigText.duration(vpn.connectedFor())));
            vpn.fetchStats((rx, tx) -> {
                download.setText(ConfigText.bytes(rx));
                upload.setText(ConfigText.bytes(tx));
            });
            return;
        }
        if (vpn.error() != null) detail.setText(vpn.error());
        else if (s == VpnController.Status.DISCONNECTED) detail.setText(R.string.tap_to_connect);
        else detail.setText("");
        if (s == VpnController.Status.DISCONNECTED) {
            download.setText(R.string.dash);
            upload.setText(R.string.dash);
        }
    }

    // ---- Servers ----

    private void showServers() {
        List<ServerStore.Server> servers = store.all();
        if (servers.isEmpty()) {
            showAddServer();
            return;
        }
        String[] names = new String[servers.size()];
        int checked = 0;
        ServerStore.Server selected = store.selected();
        for (int i = 0; i < names.length; i++) {
            names[i] = servers.get(i).name;
            if (selected != null && names[i].equals(selected.name)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.servers)
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    d.dismiss();
                    chooseServer(servers.get(which));
                })
                .setPositiveButton(R.string.add_server, (d, w) -> showAddServer())
                .setNeutralButton(R.string.remove, (d, w) -> showRemoveServer(names))
                .show();
    }

    private void chooseServer(ServerStore.Server server) {
        store.select(server.name);
        render();
        // Already on? Move the tunnel over to the new server.
        if (vpn.status() == VpnController.Status.CONNECTED && !server.name.equals(vpn.serverName())) {
            vpn.connect(server);
        }
    }

    private void showRemoveServer(String[] names) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.remove_which)
                .setItems(names, (d, which) -> new AlertDialog.Builder(this)
                        .setMessage(getString(R.string.remove_confirm, names[which]))
                        .setPositiveButton(R.string.remove, (d2, w) -> {
                            if (names[which].equals(vpn.serverName())
                                    && vpn.status() != VpnController.Status.DISCONNECTED) {
                                vpn.disconnect();
                            }
                            store.remove(names[which]);
                            render();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show())
                .show();
    }

    private void showAddServer() {
        String[] options = {
                getString(R.string.add_scan), getString(R.string.add_file), getString(R.string.add_paste)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.add_server)
                .setItems(options, (d, which) -> {
                    if (which == 0) scanQr();
                    else if (which == 1) pickFile();
                    else pasteConfig();
                })
                .show();
    }

    // IntentIntegrator is deprecated only in favour of an AndroidX API; this app uses the plain framework Activity.
    @SuppressWarnings("deprecation")
    private void scanQr() {
        new IntentIntegrator(this)
                .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setPrompt(getString(R.string.scan_prompt))
                .setBeepEnabled(false)
                .setOrientationLocked(false)
                .initiateScan();
    }

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        try {
            startActivityForResult(intent, REQ_OPEN_FILE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, R.string.no_file_picker, Toast.LENGTH_LONG).show();
        }
    }

    private void pasteConfig() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(6);
        input.setHint(R.string.paste_hint);
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData clip = clipboard != null ? clipboard.getPrimaryClip() : null;
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence text = clip.getItemAt(0).getText();
            if (text != null && text.toString().contains("[Interface]")) input.setText(text);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.add_paste)
                .setView(padded(input))
                .setPositiveButton(R.string.next, (d, w) -> importConfig(input.getText().toString(), null))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_VPN_PERMISSION) {
            if (resultCode == RESULT_OK) connectSelected();
            else Toast.makeText(this, R.string.error_not_authorized, Toast.LENGTH_LONG).show();
            return;
        }
        if (requestCode == REQ_OPEN_FILE) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) readFile(data.getData());
            return;
        }
        IntentResult scan = IntentIntegrator.parseActivityResult(requestCode, resultCode, data);
        if (scan != null) {
            if (scan.getContents() != null) importConfig(scan.getContents(), null);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void readFile(Uri uri) {
        String fileName = null;
        try (Cursor c = getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME},
                null, null, null)) {
            if (c != null && c.moveToFirst()) fileName = c.getString(0);
        } catch (RuntimeException ignored) {
            // No name; we'll suggest one from the config.
        }
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IOException("empty");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > MAX_CONFIG_BYTES) throw new IOException("too big");
            }
            importConfig(out.toString(StandardCharsets.UTF_8.name()), fileName);
        } catch (IOException | SecurityException e) {
            Toast.makeText(this, R.string.error_read_file, Toast.LENGTH_LONG).show();
        }
    }

    /** Checks the config, then asks for a name and saves it as the selected server. */
    private void importConfig(String text, String fileName) {
        try {
            VpnController.parse(text);
        } catch (Exception e) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.error_bad_config)
                    .setMessage(R.string.error_bad_config_help)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setText(ConfigText.suggestName(fileName, text));
        name.selectAll();
        new AlertDialog.Builder(this)
                .setTitle(R.string.name_server)
                .setView(padded(name))
                .setPositiveButton(R.string.save, (d, w) -> {
                    String chosen = name.getText().toString().trim();
                    if (chosen.isEmpty()) chosen = ConfigText.suggestName(null, text);
                    store.put(new ServerStore.Server(chosen, text));
                    render();
                    Toast.makeText(this, getString(R.string.server_added, chosen), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private View padded(View child) {
        FrameLayout frame = new FrameLayout(this);
        int pad = getResources().getDimensionPixelSize(R.dimen.dialog_padding);
        frame.setPadding(pad, pad / 2, pad, 0);
        frame.addView(child);
        return frame;
    }
}
