package com.olexweb.meet.app.call

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.olexweb.meet.app.Meeting
import com.olexweb.meet.app.R

/**
 * Runs while a call is on, like WhatsApp's "ongoing call": a notification that can't be swiped away, so Android keeps
 * the call (its microphone, camera, sound and network) running with the screen off or while another app is open. It
 * also sends the call's sound to the loudspeaker (or to headphones and Bluetooth when they are connected), in call
 * mode, so the volume buttons set the call's volume. The same as the current app's call service.
 */
class CallService : Service() {
    companion object {
        const val CHANNEL = "call"
        const val ID = 7
        /** a call is on (no app update is offered or installed meanwhile) */
        @Volatile var inCall = false; private set
        private var lastTitle: String? = null
        /** told once the call's notification is showing */
        @Volatile var whenUp: (() -> Unit)? = null
        /** the call is put on hold while a phone call rings or goes on (Meeting passes it to the engine) */
        @Volatile var onHold: ((Boolean) -> Unit)? = null
        fun start(c: Context, title: String?, cam: Boolean) {
            val i = Intent(c, CallService::class.java).putExtra("title", title ?: "").putExtra("cam", cam)
            runCatching { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }
        }
        fun stop(c: Context) { runCatching { c.stopService(Intent(c, CallService::class.java)) } }
        /** sharing the screen: Android lets screen capture start only inside a service that says so, after the person agreed */
        fun screen(c: Context, code: Int, data: Intent, ready: (Rtc.Screen?) -> Unit, ended: () -> Unit) {
            onScreen = ready; onScreenEnd = ended
            val i = Intent(c, CallService::class.java).putExtra("screenCode", code).putExtra("screenData", data)
            runCatching { if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i) }.onFailure { ready(null) }
        }
        private var onScreen: ((Rtc.Screen?) -> Unit)? = null
        private var onScreenEnd: (() -> Unit)? = null
        @Volatile private var sharing = false
        private var lastCam = false
        fun screenStopped() { sharing = false }
        fun isPersonal(t: Int) = t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_USB_HEADSET || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET)
    }
    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var audio: AudioManager? = null
    private var devices: AudioDeviceCallback? = null
    private var modeBefore = AudioManager.MODE_NORMAL
    private var started = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        inCall = true
        intent?.getStringExtra("title")?.let { lastTitle = it }
        val title = lastTitle?.ifEmpty { null } ?: "Olexweb Meet"
        val n = notification(title)
        if (intent?.hasExtra("cam") == true) lastCam = intent.getBooleanExtra("cam", false)
        val cam = lastCam
        @Suppress("DEPRECATION") val shot = intent?.takeIf { it.hasExtra("screenData") }?.getParcelableExtra<Intent>("screenData")
        if (shot != null) sharing = true
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                val camOk = cam && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0) or (if (camOk) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0) or
                    (if (sharing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0)
                startForeground(ID, n, type)
            } else if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK or (if (sharing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0))
            else startForeground(ID, n)
        }.onFailure { runCatching { startForeground(ID, n) } }
        whenUp?.invoke(); whenUp = null
        if (!started) { started = true; hold(); route() }
        if (shot != null) {   // after startForeground, as Android requires
            val ready = onScreen; onScreen = null; val end = onScreenEnd
            val sc = runCatching { Rtc.Screen(shot) { sharing = false; end?.invoke() } }.getOrNull()
            if (sc == null) sharing = false
            ready?.invoke(sc)
        }
        return START_NOT_STICKY
    }

    private fun notification(title: String): Notification {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Calls in progress", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows while you are in a call, so the call keeps going"; setShowBadge(false) })
        }
        val open = Intent(this, Meeting::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        val pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setSmallIcon(R.drawable.ic_call).setContentTitle("In a call: $title").setContentText("Tap to go back to the call")
            .setContentIntent(pi).setOngoing(true).setShowWhen(true).setWhen(System.currentTimeMillis()).setUsesChronometer(true)
            .setCategory(Notification.CATEGORY_CALL).setColor(0xFF8FE36A.toInt()).build()
    }

    // the screen may go off, Wi-Fi may want to sleep: keep both awake for the call
    private fun hold() {
        runCatching { cpu = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "olexweb:call").apply { acquire(6 * 60 * 60 * 1000L) } }
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION") val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wifi = wm.createWifiLock(mode, "olexweb:call").apply { acquire() }
        }
    }

    // call mode + where the sound goes: headphones / Bluetooth when connected, else the loudspeaker (not the earpiece)
    private fun route() {
        val a = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return
        audio = a
        runCatching { modeBefore = a.mode; a.mode = AudioManager.MODE_IN_COMMUNICATION }
        pick()
        devices = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(d: Array<out AudioDeviceInfo>?) = pick()
            override fun onAudioDevicesRemoved(d: Array<out AudioDeviceInfo>?) = pick()
        }
        a.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        focus(a)
    }

    // the sound focus: a phone call ringing or going on takes it for a while ("transient"); the call is then on hold, and
    // back when the focus returns. Music or a video another app starts doesn't stop the call, and short sounds only duck.
    private var focusAsk: Any? = null
    private val onFocus = AudioManager.OnAudioFocusChangeListener { f ->
        when (f) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onHold?.invoke(true)
            AudioManager.AUDIOFOCUS_GAIN -> onHold?.invoke(false)
        }
    }
    @Suppress("DEPRECATION")
    private fun focus(a: AudioManager) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                val r = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAcceptsDelayedFocusGain(false).setWillPauseWhenDucked(false).setOnAudioFocusChangeListener(onFocus, Handler(Looper.getMainLooper())).build()
                focusAsk = r; a.requestAudioFocus(r)
            } else a.requestAudioFocus(onFocus, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    @Suppress("DEPRECATION")
    private fun pick() {
        val a = audio ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                val list = a.availableCommunicationDevices
                val want = list.firstOrNull { isPersonal(it.type) } ?: list.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (want != null) a.setCommunicationDevice(want)
            } else {
                val outs = a.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                val personal = outs.any { isPersonal(it.type) }
                if (outs.any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }) { a.startBluetoothSco(); a.isBluetoothScoOn = true }
                a.isSpeakerphoneOn = !personal
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        inCall = false
        runCatching { cpu?.let { if (it.isHeld) it.release() } }
        runCatching { wifi?.let { if (it.isHeld) it.release() } }
        audio?.let { a ->
            runCatching { devices?.let { a.unregisterAudioDeviceCallback(it) } }
            @Suppress("DEPRECATION") runCatching { if (Build.VERSION.SDK_INT >= 26) (focusAsk as? android.media.AudioFocusRequest)?.let { a.abandonAudioFocusRequest(it) } else a.abandonAudioFocus(onFocus) }
            onHold?.invoke(false)
            runCatching {
                if (Build.VERSION.SDK_INT >= 31) a.clearCommunicationDevice()
                else { a.isSpeakerphoneOn = false; if (a.isBluetoothScoOn) { a.isBluetoothScoOn = false; a.stopBluetoothSco() } }
                a.mode = if (modeBefore == AudioManager.MODE_IN_COMMUNICATION) AudioManager.MODE_NORMAL else modeBefore
            }
        }
        super.onDestroy()
    }
}
