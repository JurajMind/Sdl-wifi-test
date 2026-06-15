package dev.reverse.yamahasdlpoc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.os.Build
import android.os.IBinder
import com.smartdevicelink.managers.CompletionListener
import com.smartdevicelink.managers.SdlManager
import com.smartdevicelink.managers.SdlManagerListener
import com.smartdevicelink.managers.file.filetypes.SdlArtwork
import com.smartdevicelink.managers.lifecycle.LifecycleConfigurationUpdate
import com.smartdevicelink.managers.lifecycle.OnSystemCapabilityListener
import com.smartdevicelink.protocol.enums.FunctionID
import com.smartdevicelink.proxy.RPCNotification
import com.smartdevicelink.proxy.RPCResponse
import com.smartdevicelink.proxy.rpc.DisplayCapabilities
import com.smartdevicelink.proxy.rpc.ImageResolution
import com.smartdevicelink.proxy.rpc.OnButtonPress
import com.smartdevicelink.proxy.rpc.Show
import com.smartdevicelink.proxy.rpc.SubscribeButton
import com.smartdevicelink.proxy.rpc.VideoStreamingFormat
import com.smartdevicelink.proxy.rpc.enums.AppHMIType
import com.smartdevicelink.proxy.rpc.enums.ButtonName
import com.smartdevicelink.proxy.rpc.enums.FileType
import com.smartdevicelink.proxy.rpc.enums.Language
import com.smartdevicelink.proxy.rpc.enums.SystemCapabilityType
import com.smartdevicelink.proxy.rpc.enums.VideoStreamingCodec
import com.smartdevicelink.proxy.rpc.enums.VideoStreamingProtocol
import com.smartdevicelink.proxy.rpc.listeners.OnMultipleRequestListener
import com.smartdevicelink.proxy.rpc.listeners.OnRPCNotificationListener
import com.smartdevicelink.streaming.video.VideoStreamingParameters
import com.smartdevicelink.transport.BaseTransportConfig
import com.smartdevicelink.transport.MultiplexTransportConfig
import com.smartdevicelink.transport.TCPTransportConfig
import com.smartdevicelink.transport.enums.TransportType
import com.smartdevicelink.util.SystemInfo
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Vector
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class SdlNavService : Service() {
    private var sdlManager: SdlManager? = null
    private var scanThread: Thread? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildNotification("Starting"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopSdl()
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_START_USB -> startSdl(createUsbTransport())
            ACTION_SCAN_TCP -> scanForHeadUnit()
            ACTION_START_FAKE_VIDEO -> startFakeVideoFromButton()
            ACTION_START_TCP -> {
                val ip = intent.getStringExtra(EXTRA_IP_ADDRESS)
                if (ip.isNullOrBlank()) {
                    log("Missing IP address for TCP mode.")
                } else {
                    startSdl(TCPTransportConfig(SDL_TCP_PORT, ip, false))
                }
            }
        }
        return START_STICKY
    }

    private fun startFakeVideoFromButton() {
        if (sdlManager == null) {
            log("Connect SDL first, then start fake video.")
            return
        }
        log("Starting fake diagnostic video stream.")
        startRemoteDisplay()
    }

    override fun onDestroy() {
        stopSdl()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createUsbTransport(): BaseTransportConfig =
        MultiplexTransportConfig(this, GARMIN_APP_ID, 0).apply {
            setPrimaryTransports(listOf(TransportType.USB))
            setRequiresHighBandwidth(true)
        }

    @Synchronized
    private fun scanForHeadUnit() {
        if (scanThread?.isAlive == true) {
            log("Wi-Fi scan already running.")
            return
        }
        scanThread = Thread({
            val candidates = buildScanCandidates()
            if (candidates.isEmpty()) {
                log("No IPv4 Wi-Fi/network address found to scan.")
                return@Thread
            }

            log("Scanning ${candidates.size} candidate IPs for SDL port $SDL_TCP_PORT.")
            val found = findOpenSdlPort(candidates)
            if (found == null) {
                log("No host with TCP port $SDL_TCP_PORT found on active network.")
            } else {
                log("Found SDL TCP endpoint at $found:$SDL_TCP_PORT. Starting stream.")
                startSdl(TCPTransportConfig(SDL_TCP_PORT, found, false))
            }
        }, "SdlWifiScanner").also { it.start() }
    }

    private fun buildScanCandidates(): List<String> {
        val connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork ?: return emptyList()
        val linkProperties = connectivity.getLinkProperties(network) ?: return emptyList()

        val result = LinkedHashSet<String>()
        addGatewayCandidates(linkProperties, result)

        val linkAddress = linkProperties.linkAddresses
            .firstOrNull { it.address is Inet4Address }
            ?: return result.toList()
        val self = linkAddress.address as Inet4Address
        val prefix = linkAddress.prefixLength.coerceIn(0, 32)
        addSubnetCandidates(self, prefix, result)
        result.remove(self.hostAddress)
        return result.toList()
    }

    private fun addGatewayCandidates(linkProperties: LinkProperties, result: MutableSet<String>) {
        linkProperties.routes.forEach { route ->
            val gateway = route.gateway
            if (gateway is Inet4Address && !gateway.isAnyLocalAddress) {
                result.add(gateway.hostAddress ?: return@forEach)
            }
        }
    }

    private fun addSubnetCandidates(address: Inet4Address, prefixLength: Int, result: MutableSet<String>) {
        val ip = ipv4ToLong(address)
        val scanPrefix = prefixLength.coerceAtLeast(24)
        val mask = if (scanPrefix == 0) 0L else (0xffffffffL shl (32 - scanPrefix)) and 0xffffffffL
        val network = ip and mask
        val broadcast = network or (mask.inv() and 0xffffffffL)
        val first = network + 1
        val last = broadcast - 1
        if (first > last) return

        // Cap broad phone networks to a /24. Bike/head-unit Wi-Fi normally fits this.
        val cappedLast = minOf(last, first + 253L)
        for (candidate in first..cappedLast) {
            result.add(intToIpv4(candidate))
        }
    }

    private fun findOpenSdlPort(candidates: List<String>): String? {
        val found = AtomicReference<String?>(null)
        val done = AtomicBoolean(false)
        val pool = Executors.newFixedThreadPool(48)
        val latch = CountDownLatch(candidates.size)
        try {
            for (candidate in candidates) {
                pool.execute {
                    try {
                        if (!done.get() && isPortOpen(candidate, SDL_TCP_PORT, 250)) {
                            if (done.compareAndSet(false, true)) {
                                found.set(candidate)
                            }
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            latch.await(12, TimeUnit.SECONDS)
        } finally {
            pool.shutdownNow()
        }
        return found.get()
    }

    private fun isPortOpen(host: String, port: Int, timeoutMs: Int): Boolean =
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: Exception) {
            false
        }

    private fun ipv4ToLong(address: Inet4Address): Long {
        val bytes = address.address
        return ((bytes[0].toLong() and 0xff) shl 24) or
            ((bytes[1].toLong() and 0xff) shl 16) or
            ((bytes[2].toLong() and 0xff) shl 8) or
            (bytes[3].toLong() and 0xff)
    }

    private fun intToIpv4(value: Long): String =
        "${value ushr 24 and 0xff}.${value ushr 16 and 0xff}.${value ushr 8 and 0xff}.${value and 0xff}"

    @Synchronized
    private fun startSdl(transportConfig: BaseTransportConfig) {
        stopSdl()
        log("Starting SDL with appID $GARMIN_APP_ID")
        log("Transport: $transportConfig")

        val appTypes = Vector<AppHMIType>().apply { add(AppHMIType.NAVIGATION) }
        val icon = SdlArtwork("sdl_test_icon", FileType.GRAPHIC_PNG, R.drawable.ic_stat_sdl, true)

        val listener = object : SdlManagerListener {
            override fun managerShouldUpdateLifecycle(
                language: Language,
                hmiLanguage: Language
            ): LifecycleConfigurationUpdate? = null

            override fun onSystemInfoReceived(systemInfo: SystemInfo): Boolean = true

            override fun onStart() {
                log("SDL manager started. Starting video manager.")
                val manager = sdlManager?.let { SdlBridge.videoStreamManager(it) }
                if (manager == null) {
                    log("No video stream manager exposed by SDL library.")
                    return
                }
                manager.start(CompletionListener { success ->
                    log("Video manager start: $success")
                    if (success) startRemoteDisplay()
                })
            }

            override fun onDestroy() {
                log("SDL manager destroyed.")
            }

            override fun onError(info: String, e: Exception) {
                log("SDL error: $info / ${e.message}")
            }
        }

        sdlManager = SdlBridge.buildManager(
            this,
            GARMIN_APP_ID,
            getString(R.string.app_name),
            listener,
            transportConfig,
            appTypes,
            icon
        ).also { SdlBridge.start(it) }

        startForeground(NOTIFICATION_ID, buildNotification("Running"))
    }

    private fun subscribeButtons() {
        val manager = sdlManager ?: return
        val buttonMap = linkedMapOf(
            ButtonName.PRESET_4 to "UP",
            ButtonName.PRESET_5 to "DOWN",
            ButtonName.PRESET_2 to "LEFT",
            ButtonName.PRESET_3 to "RIGHT",
            ButtonName.PRESET_0 to "BACK",
            ButtonName.PRESET_1 to "RETURN",
            ButtonName.PRESET_6 to "HOME"
        )

        SdlBridge.addOnRPCNotificationListener(
            manager,
            FunctionID.ON_BUTTON_PRESS,
            object : OnRPCNotificationListener() {
                override fun onNotified(notification: RPCNotification) {
                    val press = notification as? OnButtonPress ?: return
                    val logical = buttonMap[press.buttonName] ?: "UNKNOWN"
                    log("Button press: ${press.buttonName} -> $logical mode=${press.buttonPressMode}")
                }
            }
        )

        val requests = buttonMap.keys.map { button ->
            SubscribeButton().apply {
                buttonName = button
            }
        }
        SdlBridge.sendRPCs(
            manager,
            requests,
            object : OnMultipleRequestListener() {
                override fun onResponse(correlationId: Int, response: RPCResponse) {
                    log("Subscribe button response: success=${response.success} result=${response.resultCode}")
                }

                override fun onUpdate(remaining: Int) {
                    log("Subscribe buttons remaining: $remaining")
                }

                override fun onFinished() {
                    log("Subscribe buttons finished.")
                }
            }
        )
    }

    private fun sendNavTopPageShow() {
        val manager = sdlManager ?: return
        SdlBridge.sendRPC(manager, Show().apply {
            mainField1 = "NAV_ON_TOP_PAGE"
        })
        log("Sent Show mainField1=NAV_ON_TOP_PAGE")
    }

    private fun startRemoteDisplay() {
        val format = VideoStreamingFormat().apply {
            protocol = VideoStreamingProtocol.RAW
            codec = VideoStreamingCodec.H264
        }

        val manager = sdlManager ?: return
        SdlBridge.systemCapabilityManager(manager).getCapability(
            SystemCapabilityType.DISPLAY,
            object : OnSystemCapabilityListener {
                override fun onCapabilityRetrieved(capability: Any) {
                    val resolution = extractResolution(capability)
                    val params = VideoStreamingParameters(240, 20, 850000, 10, resolution, format)
                    log("Starting remote display stream: $resolution")
                    sdlManager?.let { SdlBridge.videoStreamManager(it) }?.startRemoteDisplayStream(
                        applicationContext,
                        TestRemoteDisplay::class.java,
                        params,
                        false
                    )
                    subscribeButtons()
                    sendNavTopPageShow()
                }

                override fun onError(info: String) {
                    log("DISPLAY capability error: $info. Using 800x480 fallback.")
                    val params = VideoStreamingParameters(
                        240,
                        20,
                        850000,
                        10,
                        ImageResolution(800, 480),
                        format
                    )
                    sdlManager?.let { SdlBridge.videoStreamManager(it) }?.startRemoteDisplayStream(
                        applicationContext,
                        TestRemoteDisplay::class.java,
                        params,
                        false
                    )
                    subscribeButtons()
                    sendNavTopPageShow()
                }
            },
            false
        )
    }

    private fun extractResolution(capability: Any): ImageResolution {
        if (capability is DisplayCapabilities) {
            capability.screenParams?.imageResolution?.let { return it }
        }
        return ImageResolution(800, 480)
    }

    @Synchronized
    private fun stopSdl() {
        sdlManager?.let {
            log("Stopping SDL.")
            SdlBridge.dispose(it)
            sdlManager = null
        }
    }

    private fun buildNotification(state: String): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }

        val builder =
            if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
            else @Suppress("DEPRECATION") Notification.Builder(this)

        return builder
            .setSmallIcon(R.drawable.ic_stat_sdl)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText("${getString(R.string.notification_text)} - $state")
            .setColor(Color.rgb(0, 120, 90))
            .build()
    }

    private fun log(line: String) {
        sendBroadcast(Intent(ACTION_LOG).apply {
            setPackage(packageName)
            putExtra(EXTRA_LOG_LINE, line)
        })
    }

    companion object {
        const val ACTION_START_TCP = "dev.reverse.yamahasdlpoc.START_TCP"
        const val ACTION_START_USB = "dev.reverse.yamahasdlpoc.START_USB"
        const val ACTION_SCAN_TCP = "dev.reverse.yamahasdlpoc.SCAN_TCP"
        const val ACTION_START_FAKE_VIDEO = "dev.reverse.yamahasdlpoc.START_FAKE_VIDEO"
        const val ACTION_STOP = "dev.reverse.yamahasdlpoc.STOP"
        const val ACTION_LOG = "dev.reverse.yamahasdlpoc.LOG"
        const val EXTRA_IP_ADDRESS = "ipAddress"
        const val EXTRA_LOG_LINE = "line"

        private const val GARMIN_APP_ID = "7a5f3f25-8b82-4e0f-a173-80aefee79897"
        private const val SDL_TCP_PORT = 12345
        private const val NOTIFICATION_ID = 42
        private const val CHANNEL_ID = "sdl_stream"
    }
}
