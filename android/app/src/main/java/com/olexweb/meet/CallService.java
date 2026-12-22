package com.olexweb.meet;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.util.List;

/**
 * Runs while a call is on, like WhatsApp's "ongoing call": a notification that can't be swiped away, so Android keeps
 * the app (its microphone, sound and network) running with the screen off or while another app is open. It also sends
 * the call's sound to the loudspeaker (or to headphones and Bluetooth when they are connected), in call mode, so the
 * volume buttons set the call's volume.
 */
public class CallService extends Service {
    static final String CHANNEL = "call";
    static final int ID = 7;
    private PowerManager.WakeLock cpu;
    private WifiManager.WifiLock wifi;
    private AudioManager audio;
    private AudioDeviceCallback devices;
    private int modeBefore = AudioManager.MODE_NORMAL;
    private boolean started;
    private static String lastTitle;

    static void start(Context c, String title) {
        Intent i = new Intent(c, CallService.class).putExtra("title", title == null ? "" : title);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception ignored) { }
    }

    /** sharing the screen: Android lets screen recording start only from a service that says so */
    static void screen(Context c, int code, Intent data) {
        Intent i = new Intent(c, CallService.class).putExtra("screenCode", code).putExtra("screenData", data);
        try { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i); } catch (Exception e) { ScreenShare.stop(true); }
    }

    static void stop(Context c) {
        try { c.stopService(new Intent(c, CallService.class)); } catch (Exception ignored) { }
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Intent shot = intent != null && intent.hasExtra("screenData") ? (Intent) intent.getParcelableExtra("screenData") : null;
        if (intent != null && intent.getStringExtra("title") != null) lastTitle = intent.getStringExtra("title");
        String title = intent != null && intent.getStringExtra("title") != null ? intent.getStringExtra("title") : lastTitle;
        Notification n = notification(title == null || title.isEmpty() ? "Olexweb Meet" : title);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK | (mic ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE : 0)
                    | (shot != null || ScreenShare.on() ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION : 0);
                startForeground(ID, n, type);
            } else startForeground(ID, n);
        } catch (Exception e) {
            try { startForeground(ID, n); } catch (Exception ignored) { }
        }
        if (!started) { started = true; hold(); route(); }
        if (shot != null) ScreenShare.begin(this, intent.getIntExtra("screenCode", 0), shot);   // after startForeground, as Android requires
        return START_NOT_STICKY;
    }

    private Notification notification(String title) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Calls in progress", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shows while you are in a call, so the call keeps going");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, CallScreen.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_call).setContentTitle("In a call: " + title).setContentText("Tap to go back to the call")
            .setContentIntent(pi).setOngoing(true).setShowWhen(true).setWhen(System.currentTimeMillis()).setUsesChronometer(true)
            .setCategory(Notification.CATEGORY_CALL).setColor(0xFF8FE36A);
        return b.build();
    }

    // the screen may go off, Wi-Fi may want to sleep: keep both awake for the call
    private void hold() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "olexweb:call");
            cpu.acquire(6 * 60 * 60 * 1000L);
        } catch (Exception ignored) { }
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int mode = Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifi = wm.createWifiLock(mode, "olexweb:call");
            wifi.acquire();
        } catch (Exception ignored) { }
    }

    // call mode + where the sound goes: headphones / Bluetooth when connected, else the loudspeaker (not the earpiece)
    private void route() {
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        if (audio == null) return;
        try { modeBefore = audio.getMode(); audio.setMode(AudioManager.MODE_IN_COMMUNICATION); } catch (Exception ignored) { }
        pick();
        if (Build.VERSION.SDK_INT >= 23) {
            devices = new AudioDeviceCallback() {
                @Override public void onAudioDevicesAdded(AudioDeviceInfo[] d) { pick(); }
                @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] d) { pick(); }
            };
            audio.registerAudioDeviceCallback(devices, new Handler(Looper.getMainLooper()));
        }
    }

    static boolean isPersonal(int t) {
        return t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_USB_HEADSET || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    private void pick() {
        if (audio == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                List<AudioDeviceInfo> list = audio.getAvailableCommunicationDevices();
                AudioDeviceInfo personal = null, speaker = null;
                for (AudioDeviceInfo d : list) {
                    if (isPersonal(d.getType()) && personal == null) personal = d;
                    if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) speaker = d;
                }
                AudioDeviceInfo want = personal != null ? personal : speaker;
                if (want != null) audio.setCommunicationDevice(want);
            } else {
                boolean personal = false;
                for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (isPersonal(d.getType())) personal = true;
                boolean bt = false;
                for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) bt = true;
                if (bt) { audio.startBluetoothSco(); audio.setBluetoothScoOn(true); }
                audio.setSpeakerphoneOn(!personal);
            }
        } catch (Exception ignored) { }
    }

    @Override public void onDestroy() {
        ScreenShare.stop(true);
        try { if (cpu != null && cpu.isHeld()) cpu.release(); } catch (Exception ignored) { }
        try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (Exception ignored) { }
        if (audio != null) {
            try { if (devices != null) audio.unregisterAudioDeviceCallback(devices); } catch (Exception ignored) { }
            try {
                if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice();
                else { audio.setSpeakerphoneOn(false); if (audio.isBluetoothScoOn()) { audio.setBluetoothScoOn(false); audio.stopBluetoothSco(); } }
                audio.setMode(modeBefore == AudioManager.MODE_IN_COMMUNICATION ? AudioManager.MODE_NORMAL : modeBefore);
            } catch (Exception ignored) { }
        }
        super.onDestroy();
    }
}
