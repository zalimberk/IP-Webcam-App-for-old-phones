package com.zalimberk.ipwebcam;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Control UI: start/stop plus codec, resolution, frame rate, aspect ratio, zoom, mirroring,
 * rotation, camera facing, bitrate/quality and port. Changes apply live where possible,
 * otherwise the stream restarts.
 */
public final class MainActivity extends Activity {

    private static final int[] FPS_CHOICES = {5, 10, 15, 20, 24, 30};
    private static final int[] BITRATE_CHOICES = {256000, 512000, 1000000, 2000000, 4000000};

    private TextView statusView;
    private TextView urlView;
    private Button startButton;
    private Spinner codecSpinner;
    private Spinner resSpinner;
    private Spinner fpsSpinner;
    private Spinner aspectSpinner;
    private Spinner rotationSpinner;
    private Spinner facingSpinner;
    private Spinner bitrateSpinner;
    private SeekBar qualityBar;
    private TextView qualityLabel;
    private SeekBar zoomBar;
    private TextView zoomLabel;
    private CheckBox mirrorBox;
    private CheckBox wakeBox;
    private CheckBox screenBox;
    private EditText portEdit;
    private TextView infoView;

    private StreamService service;
    private boolean bound;
    private boolean uiReady;
    private final Handler handler = new Handler();
    private Settings settings;

    private final ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder b) {
            service = ((StreamService.LocalBinder) b).service();
            bound = true;
            updateStartButton();
        }

        public void onServiceDisconnected(ComponentName name) {
            service = null;
            bound = false;
            updateStartButton();
        }
    };

    private final Runnable statusTicker = new Runnable() {
        public void run() {
            refreshStatus();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        settings = Settings.load(this);
        buildUi();
        writeSettingsToUi();
        refreshResolutions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        bindService(new Intent(this, StreamService.class), conn, Context.BIND_AUTO_CREATE);
        applyKeepScreenOn();
        handler.postDelayed(statusTicker, 500);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(statusTicker);
        if (bound) {
            unbindService(conn);
            bound = false;
            service = null;
        }
    }

    // ---------- UI construction ----------

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("IP Webcam");
        title.setTextSize(24);
        root.addView(title);

        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setPadding(0, dp(8), 0, 0);
        root.addView(statusView);

        urlView = new TextView(this);
        urlView.setTextSize(14);
        root.addView(urlView);

        startButton = new Button(this);
        startButton.setText("Start streaming");
        startButton.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                onStartStop();
            }
        });
        root.addView(startButton);

        root.addView(sectionLabel("Video"));
        codecSpinner = addSpinner(root, new String[]{"MJPEG (any player/OBS)", "H.264 / MPEG-TS (low bandwidth)"});
        resSpinner = addSpinner(root, new String[]{"probing camera..."});
        fpsSpinner = addSpinner(root, labels(FPS_CHOICES, " fps"));
        aspectSpinner = addSpinner(root, new String[]{"Any aspect", "4:3", "16:9"});
        rotationSpinner = addSpinner(root, new String[]{"0\u00b0", "90\u00b0", "180\u00b0", "270\u00b0"});
        facingSpinner = addSpinner(root, new String[]{"Back camera", "Front camera"});
        bitrateSpinner = addSpinner(root, bitrateLabels());

        root.addView(sectionLabel("Quality"));
        LinearLayout qRow = new LinearLayout(this);
        qRow.setOrientation(LinearLayout.HORIZONTAL);
        qualityBar = new SeekBar(this);
        qualityBar.setMax(65); // 30..95
        qualityLabel = new TextView(this);
        qualityLabel.setPadding(dp(8), 0, 0, 0);
        qRow.addView(qualityBar, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        qRow.addView(qualityLabel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(qRow);
        qualityBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                qualityLabel.setText("JPEG quality: " + (progress + 30));
                onLiveChange();
            }

            public void onStartTrackingTouch(SeekBar bar) {
            }

            public void onStopTrackingTouch(SeekBar bar) {
            }
        });

        root.addView(sectionLabel("Zoom"));
        LinearLayout zRow = new LinearLayout(this);
        zRow.setOrientation(LinearLayout.HORIZONTAL);
        zoomBar = new SeekBar(this);
        zoomBar.setMax(100);
        zoomLabel = new TextView(this);
        zoomLabel.setPadding(dp(8), 0, 0, 0);
        zRow.addView(zoomBar, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        zRow.addView(zoomLabel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(zRow);
        zoomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                zoomLabel.setText("Zoom: " + progress + "/" + zoomBar.getMax());
                onLiveChange();
            }

            public void onStartTrackingTouch(SeekBar bar) {
            }

            public void onStopTrackingTouch(SeekBar bar) {
            }
        });

        root.addView(sectionLabel("Options"));
        mirrorBox = addCheck(root, "Mirror (horizontal flip)");
        wakeBox = addCheck(root, "Keep CPU awake while streaming (wake lock)");
        screenBox = addCheck(root, "Keep screen on");

        LinearLayout portRow = new LinearLayout(this);
        portRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView portLabel = new TextView(this);
        portLabel.setText("Port: ");
        portEdit = new EditText(this);
        portEdit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        portRow.addView(portLabel);
        portRow.addView(portEdit, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(portRow);

        infoView = new TextView(this);
        infoView.setTextSize(12);
        infoView.setPadding(0, dp(12), 0, 0);
        root.addView(infoView);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);

        AdapterView.OnItemSelectedListener listener = new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (uiReady) onSettingChanged();
            }

            public void onNothingSelected(AdapterView<?> parent) {
            }
        };
        codecSpinner.setOnItemSelectedListener(listener);
        resSpinner.setOnItemSelectedListener(listener);
        fpsSpinner.setOnItemSelectedListener(listener);
        aspectSpinner.setOnItemSelectedListener(listener);
        rotationSpinner.setOnItemSelectedListener(listener);
        facingSpinner.setOnItemSelectedListener(listener);
        bitrateSpinner.setOnItemSelectedListener(listener);

        CompoundButton.OnCheckedChangeListener checkListener = new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                if (uiReady) onSettingChanged();
            }
        };
        mirrorBox.setOnCheckedChangeListener(checkListener);
        wakeBox.setOnCheckedChangeListener(checkListener);
        screenBox.setOnCheckedChangeListener(checkListener);
    }

    private TextView sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setPadding(0, dp(14), 0, dp(4));
        return t;
    }

    private Spinner addSpinner(LinearLayout root, String[] items) {
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        root.addView(s);
        return s;
    }

    private CheckBox addCheck(LinearLayout root, String text) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        root.addView(c);
        return c;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private static String[] labels(int[] vals, String suffix) {
        String[] out = new String[vals.length];
        for (int i = 0; i < vals.length; i++) out[i] = vals[i] + suffix;
        return out;
    }

    private static String[] bitrateLabels() {
        String[] out = new String[BITRATE_CHOICES.length];
        for (int i = 0; i < BITRATE_CHOICES.length; i++) {
            int b = BITRATE_CHOICES[i];
            out[i] = b >= 1000000 ? (b / 1000000) + " Mbps" : (b / 1000) + " kbps";
        }
        return out;
    }

    // ---------- settings <-> UI ----------

    private void writeSettingsToUi() {
        uiReady = false;
        codecSpinner.setSelection("h264".equals(settings.codec) ? 1 : 0);
        selectFps(settings.fps);
        aspectSpinner.setSelection("43".equals(settings.aspect) ? 1 : "169".equals(settings.aspect) ? 2 : 0);
        rotationSpinner.setSelection(settings.rotation == 90 ? 1 : settings.rotation == 180 ? 2 : settings.rotation == 270 ? 3 : 0);
        facingSpinner.setSelection("front".equals(settings.facing) ? 1 : 0);
        selectBitrate(settings.bitrate);
        qualityBar.setProgress(settings.jpegQuality - 30);
        qualityLabel.setText("JPEG quality: " + settings.jpegQuality);
        zoomBar.setProgress(settings.zoom);
        mirrorBox.setChecked(settings.mirror);
        wakeBox.setChecked(settings.wakeLock);
        screenBox.setChecked(settings.keepScreenOn);
        portEdit.setText(String.valueOf(settings.port));
        uiReady = true;
    }

    private void selectFps(int fps) {
        for (int i = 0; i < FPS_CHOICES.length; i++) {
            if (FPS_CHOICES[i] == fps) {
                fpsSpinner.setSelection(i);
                return;
            }
        }
        fpsSpinner.setSelection(2);
    }

    private void selectBitrate(int bitrate) {
        for (int i = 0; i < BITRATE_CHOICES.length; i++) {
            if (BITRATE_CHOICES[i] == bitrate) {
                bitrateSpinner.setSelection(i);
                return;
            }
        }
        bitrateSpinner.setSelection(2);
    }

    private void readUiIntoSettings() {
        settings.codec = codecSpinner.getSelectedItemPosition() == 1 ? "h264" : "mjpeg";
        Object resItem = resSpinner.getSelectedItem();
        if (resItem != null && resItem.toString().contains("x")) settings.resolution = resItem.toString();
        settings.fps = FPS_CHOICES[fpsSpinner.getSelectedItemPosition()];
        int aspectPos = aspectSpinner.getSelectedItemPosition();
        settings.aspect = aspectPos == 1 ? "43" : aspectPos == 2 ? "169" : "any";
        int rotPos = rotationSpinner.getSelectedItemPosition();
        settings.rotation = rotPos == 1 ? 90 : rotPos == 2 ? 180 : rotPos == 3 ? 270 : 0;
        settings.facing = facingSpinner.getSelectedItemPosition() == 1 ? "front" : "back";
        settings.bitrate = BITRATE_CHOICES[bitrateSpinner.getSelectedItemPosition()];
        settings.jpegQuality = qualityBar.getProgress() + 30;
        settings.zoom = zoomBar.getProgress();
        settings.mirror = mirrorBox.isChecked();
        settings.wakeLock = wakeBox.isChecked();
        settings.keepScreenOn = screenBox.isChecked();
        try {
            int p = Integer.parseInt(portEdit.getText().toString().trim());
            if (p >= 1024 && p <= 65535) settings.port = p;
        } catch (NumberFormatException ignored) {
        }
    }

    // ---------- behavior ----------

    private void onStartStop() {
        readUiIntoSettings();
        settings.save(this);
        if (service != null && service.isRunning()) {
            stopService(new Intent(this, StreamService.class));
        } else {
            startService(new Intent(this, StreamService.class));
        }
        updateStartButton();
    }

    private void onSettingChanged() {
        readUiIntoSettings();
        settings.save(this);
        applyKeepScreenOn();
        if (service != null && service.isRunning()) {
            service.applyLive(settings.zoom, settings.mirror, settings.jpegQuality);
            restartStream();
        }
    }

    private void onLiveChange() {
        if (!uiReady) return;
        readUiIntoSettings();
        settings.save(this);
        if (service != null && service.isRunning()) {
            service.applyLive(settings.zoom, settings.mirror, settings.jpegQuality);
        }
    }

    private void restartStream() {
        stopService(new Intent(this, StreamService.class));
        startService(new Intent(this, StreamService.class));
    }

    private void updateStartButton() {
        boolean r = service != null && service.isRunning();
        startButton.setText(r ? "Stop streaming" : "Start streaming");
    }

    private void refreshStatus() {
        if (service != null) {
            StatusInfo s = service.getStatus();
            statusView.setText(service.getStatusLine());
            urlView.setText(s.running
                ? "Browser GUI: " + s.baseUrl() + "/   |   MJPEG: " + s.baseUrl() + "/video   |   H.264 TS: " + s.baseUrl() + "/stream.ts"
                : "Connect the phone and this PC to the same Wi-Fi network.");
            infoView.setText("Linux desktop: any browser at the GUI URL, or  vlc / mpv / ffplay  with the stream URLs above.\n"
                + "OBS Studio: add a Browser source (GUI URL) or a media source with the raw stream URL.");
            updateStartButton();
        } else {
            statusView.setText("Not streaming");
        }
    }

    private void applyKeepScreenOn() {
        if (screenBox != null && screenBox.isChecked()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void refreshResolutions() {
        final String facing = "front".equals(settings.facing) ? "front" : "back";
        new Thread(new Runnable() {
            public void run() {
                final List<String> res = new ArrayList<String>();
                try {
                    CameraController.CamInfo info = CameraController.probe(facing);
                    for (Camera.Size s : info.sizes) {
                        res.add(s.width + "x" + s.height);
                    }
                    final int maxZoom = info.maxZoom;
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (res.isEmpty()) res.add(settings.resolution);
                            ArrayAdapter<String> a = new ArrayAdapter<String>(MainActivity.this,
                                android.R.layout.simple_spinner_item, res.toArray(new String[0]));
                            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                            resSpinner.setAdapter(a);
                            int sel = res.indexOf(settings.resolution);
                            resSpinner.setSelection(sel >= 0 ? sel : 0);
                            zoomBar.setMax(Math.max(1, maxZoom));
                        }
                    });
                } catch (RuntimeException ignored) {
                }
            }
        }).start();
    }
}
