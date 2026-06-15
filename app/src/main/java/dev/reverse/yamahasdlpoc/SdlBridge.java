package dev.reverse.yamahasdlpoc;

import android.content.Context;

import com.smartdevicelink.managers.SdlManager;
import com.smartdevicelink.managers.SdlManagerListener;
import com.smartdevicelink.managers.file.filetypes.SdlArtwork;
import com.smartdevicelink.managers.lifecycle.SystemCapabilityManager;
import com.smartdevicelink.managers.video.VideoStreamManager;
import com.smartdevicelink.protocol.enums.FunctionID;
import com.smartdevicelink.proxy.RPCMessage;
import com.smartdevicelink.proxy.rpc.enums.AppHMIType;
import com.smartdevicelink.proxy.rpc.listeners.OnMultipleRequestListener;
import com.smartdevicelink.proxy.rpc.listeners.OnRPCNotificationListener;
import com.smartdevicelink.transport.BaseTransportConfig;

import java.util.List;
import java.util.Vector;

final class SdlBridge {
    private SdlBridge() {
    }

    static SdlManager buildManager(
            Context context,
            String appId,
            String appName,
            SdlManagerListener listener,
            BaseTransportConfig transportConfig,
            Vector<AppHMIType> appTypes,
            SdlArtwork icon
    ) {
        return new SdlManager.Builder(context, appId, appName, listener)
                .setAppTypes(appTypes)
                .setAppIcon(icon)
                .setTransportType(transportConfig)
                .build();
    }

    static void start(SdlManager manager) {
        manager.start();
    }

    static void dispose(SdlManager manager) {
        manager.dispose();
    }

    static VideoStreamManager videoStreamManager(SdlManager manager) {
        return manager.getVideoStreamManager();
    }

    static SystemCapabilityManager systemCapabilityManager(SdlManager manager) {
        return manager.getSystemCapabilityManager();
    }

    static void addOnRPCNotificationListener(
            SdlManager manager,
            FunctionID functionId,
            OnRPCNotificationListener listener
    ) {
        manager.addOnRPCNotificationListener(functionId, listener);
    }

    static void sendRPC(SdlManager manager, RPCMessage message) {
        manager.sendRPC(message);
    }

    static void sendRPCs(
            SdlManager manager,
            List<? extends RPCMessage> messages,
            OnMultipleRequestListener listener
    ) {
        manager.sendRPCs(messages, listener);
    }
}
